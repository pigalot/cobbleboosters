package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.properties.HiddenAbilityProperty
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.projectile.FishingHook
import java.util.WeakHashMap
import kotlin.math.floor
import kotlin.random.Random

/**
 * Card effects on wild Pokémon and the player's gear:
 * - On a wild Pokémon spawned for the player: size ([EffectTypes.WILD_SIZE]), hidden ability, perfect IVs.
 * - Extra drop rolls from wild Pokémon the player defeats ([EffectTypes.WILD_DROPS]).
 * - Poké Rod bites come sooner ([EffectTypes.FISHING_LURE]).
 * - Worn and held gear slowly repairs ([EffectTypes.GEAR_REPAIR]).
 *
 * Every chance can take an optional `elemental_type` (of the wild Pokémon). A hook that fails is logged and skipped,
 * never breaking the spawn, drop or cast.
 */
object WildHooks {
    private const val PERFECT_IV = 31

    private val IV_STATS = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)

    /** Repair points owed to each player, carried between checks (repairs happen in whole points). */
    private val repairOwed = WeakHashMap<ServerPlayer, Double>()

    fun register() {
        CobblemonEvents.POKEMON_ENTITY_SPAWN.subscribe(Priority.NORMAL) { event ->
            // The event is shared with other entity spawns, so check the type rather than trust the generic.
            val spawned: Any = event.entity
            val entity = spawned as? PokemonEntity ?: return@subscribe
            val player = playerOf(event.cause.entity) ?: return@subscribe
            safely("spawn") { onWildSpawn(player, entity.pokemon, Random.Default) }
        }

        CobblemonEvents.LOOT_DROPPED.subscribe(Priority.NORMAL) { event ->
            val player = event.player ?: return@subscribe
            val pokemon = (event.entity as? PokemonEntity)?.pokemon ?: return@subscribe
            if (!pokemon.isWild()) return@subscribe
            safely("drops") {
                val bonus = ActiveCardEffects.sum(player, EffectTypes.WILD_DROPS, ActiveCardEffects.typeFilter(types(pokemon)))
                repeat(rolls(bonus, Random.Default)) { event.drops += event.table.getDrops(pokemon = pokemon) }
            }
        }

        CobblemonEvents.POKEROD_CAST_POST.subscribe(Priority.NORMAL) { event ->
            val player = event.bobber.playerOwner as? ServerPlayer ?: return@subscribe
            safely("fishing") {
                val bonus = ActiveCardEffects.sum(player, EffectTypes.FISHING_LURE)
                event.bobber.lureLevel += rolls(bonus, Random.Default)
            }
        }
    }

    /** The player a spawn happened for: the player, or the owner of the Poké Rod bobber that caused it. */
    private fun playerOf(cause: Entity?): ServerPlayer? = when (cause) {
        is ServerPlayer -> cause
        is FishingHook -> cause.playerOwner as? ServerPlayer
        else -> null
    }

    private fun types(pokemon: Pokemon) = pokemon.types.map { it.showdownId }

    /** A whole number of tries from an expected count: 1.3 is 1, plus 1 more 30% of the time. */
    fun rolls(expected: Double, random: Random): Int {
        if (expected <= 0) return 0
        val whole = floor(expected).toInt()
        return whole + if (random.nextDouble() < expected - whole) 1 else 0
    }

    fun onWildSpawn(player: ServerPlayer, pokemon: Pokemon, random: Random) {
        val filter = ActiveCardEffects.typeFilter(types(pokemon))
        val totals = ActiveCardEffects.totals(player)
        if (totals.isEmpty()) return
        val effects = CardDataManager.data.effects

        // Size: each size effect is its own chance; the first that hits sets the scale (alphas keep theirs).
        if (!pokemon.isAlpha) {
            for ((id, chance) in totals) {
                val def = effects[id]?.takeIf { it.type == EffectTypes.WILD_SIZE && filter(it) } ?: continue
                val scale = def.params.get("scale")?.asFloat ?: continue
                if (random.nextDouble() < chance) {
                    pokemon.scaleModifier = scale
                    break
                }
            }
        }

        val hidden = ActiveCardEffects.sum(player, EffectTypes.HIDDEN_ABILITY, filter)
        if (hidden > 0 && random.nextDouble() < hidden) HiddenAbilityProperty(true).apply(pokemon)

        for ((id, chance) in totals) {
            val def = effects[id]?.takeIf { it.type == EffectTypes.PERFECT_IVS && filter(it) } ?: continue
            if (chance <= 0 || random.nextDouble() >= chance) continue
            val count = def.params.get("count")?.asInt ?: 1
            IV_STATS.filter { (pokemon.ivs[it] ?: 0) < PERFECT_IV }.shuffled(random).take(count).forEach { pokemon.setIV(it, PERFECT_IV) }
        }
    }

    /** Once a second per player (from ActiveCardEffects): repairs worn armour and held items by the repair total. */
    fun tickRepair(player: ServerPlayer, seconds: Double) {
        val perMinute = ActiveCardEffects.sum(player, EffectTypes.GEAR_REPAIR)
        if (perMinute <= 0) {
            repairOwed.remove(player)
            return
        }
        var owed = (repairOwed[player] ?: 0.0) + perMinute * seconds / 60.0
        val damaged = EquipmentSlot.entries.map { player.getItemBySlot(it) }.filter { it.isDamageableItem && it.isDamaged }
        if (damaged.isEmpty()) {
            repairOwed.remove(player)
            return
        }
        // One point at a time, to the most damaged piece first.
        while (owed >= 1.0) {
            val item = damaged.filter { it.isDamaged }.maxByOrNull { it.damageValue } ?: break
            item.damageValue = item.damageValue - 1
            owed -= 1.0
        }
        repairOwed[player] = owed.coerceAtMost(1.0)
    }

    private inline fun safely(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Card {} effect failed: {}", what, e.toString())
        }
    }
}
