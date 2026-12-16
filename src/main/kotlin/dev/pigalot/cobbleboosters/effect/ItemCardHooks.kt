package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.aspect.AspectProvider
import com.cobblemon.mod.common.api.pokemon.experience.BattleExperienceSource
import com.cobblemon.mod.common.api.pokemon.experience.SidemodExperienceSource
import com.cobblemon.mod.common.pokemon.Pokemon
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Item card effects outside battle, for the Pokémon in the card's party slot: EXP, Exp. Share, EVs, friendship
 * and cosmetics (particles, glow outline, aspects).
 */
object ItemCardHooks {
    private val SHARE_SOURCE = "cobbleboosters"

    /** Per player: last cosmetic state, so glow/aspects are only touched when they change. */
    private class Cosmetics(val glowing: MutableSet<UUID> = mutableSetOf(), val aspects: MutableMap<UUID, Set<String>> = mutableMapOf())

    private val cosmetics = WeakHashMap<ServerPlayer, Cosmetics>()

    fun register() {
        CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.subscribe(Priority.NORMAL) { event ->
            safely {
                val bonus = PartyCardEffects.sum(PartyCardEffects.forPokemon(event.pokemon), EffectTypes.POKEMON_EXPERIENCE)
                if (bonus != 0.0) event.experience = (event.experience * (1 + bonus)).roundToInt().coerceAtLeast(0)
            }
        }

        // Exp. Share for one Pokémon: when a party member gains battle EXP, the carded Pokémon gets a share.
        CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST.subscribe(Priority.NORMAL) { event ->
            safely {
                if (event.source !is BattleExperienceSource || event.experience <= 0) return@safely
                val player = event.pokemon.getOwnerPlayer() ?: return@safely
                val party = Cobblemon.storage.getParty(player)
                for ((slot, effects) in PartyCardEffects.forPlayer(player)) {
                    val share = PartyCardEffects.sum(effects, EffectTypes.EXP_SHARE)
                    if (share <= 0) continue
                    val target = party.get(slot) ?: continue
                    if (target.uuid == event.pokemon.uuid || target.isFainted()) continue
                    val amount = (event.experience * share).roundToInt()
                    if (amount > 0) target.addExperienceWithPlayer(player, SidemodExperienceSource(SHARE_SOURCE), amount)
                }
            }
        }

        CobblemonEvents.EV_GAINED_EVENT_PRE.subscribe(Priority.NORMAL) { event ->
            safely {
                val bonus = PartyCardEffects.sum(PartyCardEffects.forPokemon(event.pokemon), EffectTypes.EV_GAIN)
                if (bonus != 0.0 && event.amount > 0) event.amount = (event.amount * (1 + bonus)).roundToInt().coerceAtLeast(0)
            }
        }

        CobblemonEvents.FRIENDSHIP_UPDATED.subscribe(Priority.NORMAL) { event ->
            safely {
                val gain = event.newFriendship - event.pokemon.friendship
                if (gain <= 0) return@safely
                val bonus = PartyCardEffects.sum(PartyCardEffects.forPokemon(event.pokemon), EffectTypes.FRIENDSHIP_GAIN)
                if (bonus != 0.0) event.newFriendship = event.pokemon.friendship + (gain * (1 + bonus)).roundToInt().coerceAtLeast(0)
            }
        }

        AspectProvider.register(object : AspectProvider {
            override fun provide(pokemon: Pokemon): Set<String> = try {
                cosmeticAspects(PartyCardEffects.forPokemon(pokemon))
            } catch (e: Exception) {
                emptySet()
            }

            override fun provide(properties: PokemonProperties): Set<String> = emptySet()
        })

        ServerTickEvents.END_SERVER_TICK.register { server ->
            // Each player on their own tick (TickSpread): particles every 10 ticks, state checks every 20.
            for (player in server.playerList.players) {
                if (!TickSpread.isTurn(player, server.tickCount, 10)) continue
                safely { tickCosmetics(player, TickSpread.isTurn(player, server.tickCount, 20)) }
            }
        }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Item card effect failed", e)
        }
    }

    private fun cosmeticParams(effects: Map<ResourceLocation, Double>) =
        effects.mapNotNull { (id, v) ->
            CardDataManager.data.effects[id]?.takeIf { it.type == EffectTypes.COSMETIC && v > 0 }?.params
        }

    private fun cosmeticAspects(effects: Map<ResourceLocation, Double>): Set<String> =
        cosmeticParams(effects).filter { it.get("kind")?.asString == "aspect" }.mapNotNull { it.get("aspect")?.asString }.toSet()

    /** Particles every 10 ticks; glow and aspects updated when they change. Public so the load test can time it. */
    fun tickCosmetics(player: ServerPlayer, checkState: Boolean) {
        val bySlot = PartyCardEffects.forPlayer(player)
        val state = cosmetics.getOrPut(player) { Cosmetics() }
        if (bySlot.isEmpty() && state.glowing.isEmpty() && state.aspects.isEmpty()) return
        val party = Cobblemon.storage.getParty(player)
        val level = player.serverLevel()
        val glowNow = mutableSetOf<UUID>()

        for (slot in 0 until 6) {
            val pokemon = party.get(slot) ?: continue
            val params = cosmeticParams(bySlot[slot] ?: emptyMap())
            val entity = pokemon.entity
            if (entity != null && entity.isAlive) {
                for (p in params.filter { it.get("kind")?.asString == "particles" }) {
                    val type = BuiltInRegistries.PARTICLE_TYPE.get(ResourceLocation.parse(p.get("particle").asString)) as? SimpleParticleType ?: continue
                    val count = p.get("count")?.asInt ?: 3
                    level.sendParticles(
                        type, entity.x, entity.y + entity.bbHeight * 0.6, entity.z, count, entity.bbWidth * 0.4, entity.bbHeight * 0.3,
                        entity.bbWidth * 0.4, 0.02
                    )
                }
                if (params.any { it.get("kind")?.asString == "glow" }) {
                    glowNow += pokemon.uuid
                    if (!entity.hasGlowingTag()) entity.setGlowingTag(true)
                }
            }
            if (checkState) {
                val aspects = cosmeticAspects(bySlot[slot] ?: emptyMap())
                if (aspects != (state.aspects[pokemon.uuid] ?: emptySet<String>())) {
                    if (aspects.isEmpty()) state.aspects.remove(pokemon.uuid) else state.aspects[pokemon.uuid] = aspects
                    pokemon.updateAspects()
                }
            }
        }
        if (checkState) {
            // A Pokémon that left the party (to the PC, traded, released) loses its card aspects, and we stop tracking it.
            val inParty = (0 until 6).mapNotNull { party.get(it)?.uuid }.toSet()
            for (uuid in state.aspects.keys - inParty) {
                state.aspects.remove(uuid)
                safely { Cobblemon.storage.getPC(player)[uuid]?.updateAspects() }
            }
        }
        // Remove glow we added from Pokémon that lost their glow card.
        for (uuid in state.glowing - glowNow) {
            (0 until 6).mapNotNull { party.get(it) }.firstOrNull { it.uuid == uuid }?.entity?.setGlowingTag(false)
        }
        state.glowing.clear()
        state.glowing += glowNow
    }
}
