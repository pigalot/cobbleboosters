package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.riding.stats.RidingStat
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import io.netty.buffer.ByteBuf
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents
import net.fabricmc.fabric.api.networking.v1.PlayerLookup
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * `ride_stat` item card effects: a sent-out party Pokémon rides better while its item card is in the binder.
 *
 * Two modes (the effect's `mode`):
 * - `multiply` (default): the finished stat x (1 + total), above what Aprijuice can reach; each stat's total is capped
 *   by the server setting `riding.max_bonus`.
 * - `boost`: extra boost points, as Aprijuice gives, so the stat still stops at the species' maximum.
 *
 * Cobblemon works riding out on the rider's client as well as the server, so the bonus is sent to every player who
 * can see the Pokémon ([RideBonusPayload]); a mixin on `PokemonEntity.getRideStat` applies it on both sides.
 */
object RideBonuses {
    /** Bonus for one Pokémon: multipliers and boost points by stat (ordinal of [RidingStat]). */
    data class Bonus(val multiply: Map<Int, Float> = emptyMap(), val boost: Map<Int, Float> = emptyMap()) {
        val isEmpty get() = multiply.isEmpty() && boost.isEmpty()
    }

    val NONE = Bonus()

    /** Server: by entity id, for entities that have a bonus. */
    private val server = ConcurrentHashMap<Int, Bonus>()

    /** Client: what the server sent, by entity id. */
    val client = ConcurrentHashMap<Int, Bonus>()

    fun forEntity(entity: PokemonEntity): Bonus = (if (entity.level().isClientSide) client[entity.id] else server[entity.id]) ?: NONE

    /** Called by the mixin: boost points to add before Cobblemon caps the stat at the species' maximum. */
    @JvmStatic
    fun boost(entity: PokemonEntity, stat: RidingStat): Float = forEntity(entity).boost[stat.ordinal] ?: 0f

    /** Called by the mixin: the factor for the finished stat. */
    @JvmStatic
    fun multiplier(entity: PokemonEntity, stat: RidingStat): Double = (1.0 + (forEntity(entity).multiply[stat.ordinal] ?: 0f)).coerceAtLeast(0.1)

    fun register() {
        ServerTickEvents.END_SERVER_TICK.register { srv ->
            for (player in srv.playerList.players) {
                if (!TickSpread.isTurn(player, srv.tickCount, 20)) continue
                try {
                    update(player)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Ride bonuses failed for {}: {}", player.scoreboardName, e.toString())
                }
            }
        }
        // A player who starts seeing a Pokémon with a bonus is told about it.
        EntityTrackingEvents.START_TRACKING.register { entity, player ->
            val bonus = server[entity.id] ?: return@register
            ServerPlayNetworking.send(player, RideBonusPayload.of(entity.id, bonus))
        }
        // Entity ids are reused: forget a Pokémon when it leaves the world (recalled, unloaded).
        ServerEntityEvents.ENTITY_UNLOAD.register { entity, _ -> server.remove(entity.id) }
        ServerLifecycleEvents.SERVER_STOPPED.register {
            server.clear()
            byPlayer.clear()
        }
    }

    /** Entities given a bonus, by owner: one that leaves the party loses it on the next update. */
    private val byPlayer = ConcurrentHashMap<UUID, Set<Int>>()

    /** Works out the bonus of each of [player]'s sent-out party Pokémon and sends any change. */
    fun update(player: ServerPlayer) {
        val seen = mutableSetOf<Int>()
        val party = Cobblemon.storage.getParty(player)
        val effects = PartyCardEffects.forPlayer(player)
        val defs = CardDataManager.data.effects
        val cap = ModConfig.current.riding.maxBonus.coerceAtLeast(0.0).toFloat()
        for (slot in 0 until PartyCardEffects.PARTY_SIZE) {
            val entity = party.get(slot)?.entity ?: continue
            val multiply = mutableMapOf<Int, Float>()
            val boost = mutableMapOf<Int, Float>()
            for ((id, value) in effects[slot].orEmpty()) {
                val def = defs[id]?.takeIf { it.type == EffectTypes.RIDE_STAT } ?: continue
                val stat = RidingStat.getByName(def.params.get("stat")?.asString ?: continue) ?: continue
                val into = if (def.params.get("mode")?.asString == "boost") boost else multiply
                into.merge(stat.ordinal, value.toFloat(), Float::plus)
            }
            multiply.replaceAll { _, v -> v.coerceIn(-cap, cap) }
            val bonus = Bonus(multiply.filterValues { it != 0f }, boost.filterValues { it != 0f })
            set(entity, bonus)
            if (!bonus.isEmpty) seen += entity.id
        }
        // No longer in the party, or no longer has a card: clear it.
        for (id in byPlayer[player.uuid].orEmpty() - seen) {
            (player.serverLevel().getEntity(id) as? PokemonEntity)?.let { set(it, NONE) } ?: server.remove(id)
        }
        if (seen.isEmpty()) byPlayer.remove(player.uuid) else byPlayer[player.uuid] = seen
    }

    /** Stores [bonus] for [entity] and tells the players who can see it, if it changed. */
    fun set(entity: PokemonEntity, bonus: Bonus) {
        val old = server[entity.id] ?: NONE
        if (old == bonus) return
        if (bonus.isEmpty) server.remove(entity.id) else server[entity.id] = bonus
        val payload = RideBonusPayload.of(entity.id, bonus)
        (PlayerLookup.tracking(entity) + listOfNotNull(entity.owner as? ServerPlayer)).distinct().forEach { ServerPlayNetworking.send(it, payload) }
    }
}

/** A Pokémon's ride bonus, for clients (empty maps: no bonus). */
data class RideBonusPayload(val entityId: Int, val multiply: Map<Int, Float>, val boost: Map<Int, Float>) : CustomPacketPayload {
    override fun type() = TYPE

    val bonus get() = RideBonuses.Bonus(multiply, boost)

    companion object {
        val TYPE = CustomPacketPayload.Type<RideBonusPayload>(parseId("ride_bonus"))
        private val MAP: StreamCodec<ByteBuf, Map<Int, Float>> = ByteBufCodecs.map({ HashMap(it) }, ByteBufCodecs.VAR_INT, ByteBufCodecs.FLOAT)
        val STREAM_CODEC: StreamCodec<ByteBuf, RideBonusPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            RideBonusPayload::entityId,
            MAP,
            RideBonusPayload::multiply,
            MAP,
            RideBonusPayload::boost,
            ::RideBonusPayload,
        )

        fun of(entityId: Int, bonus: RideBonuses.Bonus) = RideBonusPayload(entityId, bonus.multiply, bonus.boost)
    }
}
