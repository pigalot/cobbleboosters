package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.properties.HiddenAbilityProperty
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.Weighted
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import java.util.WeakHashMap
import kotlin.math.floor
import kotlin.math.roundToInt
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

    /** Sizes Cobblemon gives wild Pokémon by itself; anything else was set on purpose and is left alone. */
    private val NATURAL_SCALE = 0.949f..1.051f

    private val IV_STATS = listOf(Stats.HP, Stats.ATTACK, Stats.DEFENCE, Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE, Stats.SPEED)

    /** Repair points owed to each player, carried between checks (repairs happen in whole points). */
    private val repairOwed = WeakHashMap<ServerPlayer, Double>()

    fun register() {
        CobblemonEvents.POKEMON_ENTITY_SPAWN.subscribe(Priority.NORMAL) { event ->
            // The event is shared with other entity spawns, so check the type rather than trust the generic.
            val spawned: Any = event.entity
            val entity = spawned as? PokemonEntity ?: return@subscribe
            val player = playerOf(event.cause.entity) ?: return@subscribe
            // Natural spawns only if the server allows it; the player's own lure spawns always.
            if (!SpawnLure.isLureSpawner(event.spawner) && !ModConfig.current.wildEffects.naturalSpawns) return@subscribe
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

    /** The player a spawn happened for (natural spawns, Poké Rods, snacks and habitats all name the player). */
    private fun playerOf(cause: Entity?): ServerPlayer? = cause as? ServerPlayer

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
        if (totals.isEmpty() || PlayerToggle.isOff(player, PlayerToggle.WILD_CHANGES)) return

        // Level: whole levels up (or down), within 1 and Cobblemon's max level.
        val levels = ActiveCardEffects.sum(player, EffectTypes.WILD_LEVEL, filter).roundToInt()
        if (levels != 0) {
            val before = pokemon.level
            pokemon.level = (before + levels).coerceIn(1, Cobblemon.config.maxPokemonLevel)
            // Moves to match the new level, as a Pokémon spawned at that level would have.
            if (pokemon.level != before) pokemon.initializeMovesetFromDefault()
        }
        val effects = CardDataManager.data.effects

        // Size: one roll against all size effects together, then which size by their shares. Alphas, and Pokémon a
        // spawn or data pack already sized (outside Cobblemon's natural 0.95-1.05), keep their size.
        if (!pokemon.isAlpha && pokemon.scaleModifier in NATURAL_SCALE) {
            val sizes = totals.mapNotNull { (id, chance) ->
                val def = effects[id]?.takeIf { it.type == EffectTypes.WILD_SIZE && filter(it) && chance > 0 } ?: return@mapNotNull null
                def.params.get("scale")?.asFloat?.let { it to chance }
            }
            val total = sizes.sumOf { it.second }
            if (total > 0 && random.nextDouble() < total.coerceAtMost(1.0)) {
                Weighted.pick(sizes, random) { it.second }?.let { pokemon.scaleModifier = it.first }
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

    /**
     * Once a second per player (from ActiveCardEffects): repairs gear by the repair total. Worn armour, the off hand
     * (unless in use) and hotbar items other than the one in hand. The held item is left alone: changing it would reset
     * block breaking and replay the equip animation.
     */
    fun tickRepair(player: ServerPlayer, seconds: Double) {
        val perMinute = ActiveCardEffects.sum(player, EffectTypes.GEAR_REPAIR)
        if (perMinute <= 0) {
            repairOwed.remove(player)
            return
        }
        var owed = (repairOwed[player] ?: 0.0) + perMinute * seconds / 60.0
        val armour = EquipmentSlot.entries.filter { it.type == EquipmentSlot.Type.HUMANOID_ARMOR }.map { player.getItemBySlot(it) }
        val offhand = listOfNotNull(player.offhandItem.takeUnless { player.isUsingItem })
        val hotbar = (0 until 9).filter { it != player.inventory.selected }.map { player.inventory.getItem(it) }
        val damaged = (armour + offhand + hotbar).filter { it.isDamageableItem && it.isDamaged }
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
