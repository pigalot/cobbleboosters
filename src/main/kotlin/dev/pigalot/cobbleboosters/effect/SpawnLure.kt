package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.fishing.SpawnBait
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnRules
import com.cobblemon.mod.common.api.spawning.SpawnCause
import com.cobblemon.mod.common.api.spawning.detail.EntitySpawnResult
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail
import com.cobblemon.mod.common.api.spawning.influence.SpawnBaitInfluence
import com.cobblemon.mod.common.api.spawning.influence.SpawningInfluence
import com.cobblemon.mod.common.api.spawning.position.SpawnablePosition
import com.cobblemon.mod.common.api.spawning.position.calculators.SpawnablePositionCalculator
import com.cobblemon.mod.common.api.spawning.rules.SpawnRule
import com.cobblemon.mod.common.api.spawning.spawner.FixedAreaSpawner
import com.cobblemon.mod.common.api.spawning.spawner.Spawner
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.Weighted
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import java.util.WeakHashMap
import kotlin.random.Random

/**
 * The `spawn_lure` effect: every `cooldown_seconds` (config) each player with lure effects gets one attempt.
 * The chance is the sum of their lure totals (max 100%). On success one wild Pokémon is spawned near them through
 * Cobblemon's own spawner, the same way a Poké Snack does it (world spawn pool, spawn rules, Poké Snack buckets),
 * limited to the chosen lure's type if it has one. A player never has more than `max_active` lured Pokémon alive, and
 * the server never has more than `max_total`.
 *
 * Load: Cobblemon's area spawn search is expensive (hundreds of ms for many players in one tick, measured on the pack
 * test server). So each player is checked on their own tick of the second ([TickSpread]), at most
 * [SEARCHES_PER_TICK] searches run in one tick (the rest wait for their next turn), and each cooldown gets a random
 * extra 0-25% so players who started together drift apart.
 */
object SpawnLure {
    private class State(var nextAttemptTick: Int = 0, val lured: MutableSet<UUID> = mutableSetOf())

    private val states = WeakHashMap<ServerPlayer, State>()

    /** Most Cobblemon area spawn searches started in one server tick. */
    const val SEARCHES_PER_TICK = 1

    private var budgetTick = Int.MIN_VALUE
    private var searchesThisTick = 0

    /** Area spawn searches started since the server started. For tests. */
    var searchesStarted = 0L
        private set

    fun register() {
        // Caught: it is the player's Pokémon now, not a card spawn (the tag and UUID stay for other mods).
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL) { event ->
            if (ASPECT in event.pokemon.forcedAspects) event.pokemon.forcedAspects = event.pokemon.forcedAspects - ASPECT
        }
        ServerTickEvents.END_SERVER_TICK.register { server ->
            for (player in server.playerList.players) {
                if (!TickSpread.isTurn(player, server.tickCount, 20)) continue
                try {
                    tick(player, server.tickCount)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.error("Spawn lure failed for {}", player.scoreboardName, e)
                }
            }
        }
    }

    /** Lured Pokémon alive across the server (approximate: pruned when each player is checked). */
    private fun totalLured() = states.values.sumOf { it.lured.size }

    /** Lured Pokémon of this player still alive and wild (caught or fainted ones stop counting). */
    fun activeCount(player: ServerPlayer): Int = states[player]?.let { prune(player, it) } ?: 0

    private fun prune(player: ServerPlayer, state: State): Int {
        val level = player.serverLevel()
        state.lured.removeIf { uuid ->
            val entity = level.getEntity(uuid) as? PokemonEntity
            entity == null || !entity.isAlive || !entity.pokemon.isWild()
        }
        return state.lured.size
    }

    /** The name prefix of the lure's spawners, so other code can tell a lure spawn from a natural one. */
    private const val SPAWNER_PREFIX = "cobbleboosters_lure_"

    /** Whether [spawner] is one of the lure's (a spawn caused by a player's lure effect). */
    fun isLureSpawner(spawner: Spawner): Boolean = spawner.name.startsWith(SPAWNER_PREFIX)

    /** Entity tag on every Pokémon a lure spawned, for commands and other mods (`@e[tag=cobbleboosters_lured]`). */
    const val TAG = "cobbleboosters_lured"

    /** Key in the Pokémon's persistent data holding the UUID of the player whose lure spawned it. */
    const val LURED_FOR = "cobbleboosters_lured_for"

    /** Aspect on a lured Pokémon until it is caught (clients see aspects; the name tag shows a card icon). */
    const val ASPECT = "cobbleboosters_lured"

    /** Cobblemon's spawn buckets by how many steps above common they are. */
    private val RARER_BUCKETS = mapOf("uncommon" to 1, "rare" to 2, "ultra-rare" to 3, "ultra_rare" to 3)

    /** Rare lure effects: each spawn bucket above common gets its weight x (1 + [rarity]) per step up. */
    fun applyRarity(bucketWeights: MutableMap<String, Float>, rarity: Double) {
        if (rarity <= 0) return
        for (entry in bucketWeights.entries) {
            val steps = RARER_BUCKETS[entry.key.lowercase()] ?: continue
            entry.setValue((entry.value * Math.pow(1 + rarity, steps.toDouble())).toFloat())
        }
    }

    /** One lure check for [player] at server tick [now]. Public so game tests can drive it directly. */
    fun tick(player: ServerPlayer, now: Int) {
        val config = ModConfig.current.spawnLure
        val state = states.getOrPut(player) { State() }
        if (now < state.nextAttemptTick) return
        if (PlayerToggle.isOff(player, PlayerToggle.CARD_SPAWNS)) return

        val effects = CardDataManager.data.effects
        val lures = ActiveCardEffects.totals(player).mapNotNull { (id, value) ->
            val def = effects[id]?.takeIf { it.type == EffectTypes.SPAWN_LURE } ?: return@mapNotNull null
            if (value > 0) def.elementalType to value else null
        }
        if (lures.isEmpty()) return

        if (player.isSpectator || prune(player, state) >= config.maxActive) return
        if (config.maxTotal > 0 && totalLured() >= config.maxTotal) return
        // Out of search budget this tick: try again on this player's next turn, without using up the cooldown.
        if (budgetTick != now) {
            budgetTick = now
            searchesThisTick = 0
        }
        if (searchesThisTick >= SEARCHES_PER_TICK) return
        searchesThisTick++
        searchesStarted++
        val cooldown = config.cooldownSeconds.coerceAtLeast(1) * 20
        state.nextAttemptTick = now + cooldown + Random.nextInt(cooldown / 4 + 1)

        val chance = lures.sumOf { it.second }.coerceAtMost(1.0)
        if (Random.nextDouble() >= chance) return

        // Pick which lure fired, weighted by its value. null type = any Pokémon.
        val type = Weighted.pick(lures, Random.Default) { it.second }?.first
        // Rare lure effects that count for it: untyped ones, and ones of the fired lure's type.
        // Together they are capped at 1 (x2 per bucket step), however many typed and untyped cards add up.
        val rarity = ActiveCardEffects.sum(player, EffectTypes.LURE_RARITY) { it.elementalType == null || it.elementalType == type }.coerceAtMost(1.0)

        spawnFor(player, type, rarity, config)?.let { state.lured += it }
    }

    private fun spawnFor(player: ServerPlayer, type: String?, rarity: Double, config: ModConfig.SpawnLure): UUID? {
        val level = player.serverLevel()
        val radius = config.radius.coerceIn(4, 16)
        val spawner = FixedAreaSpawner(
            name = "$SPAWNER_PREFIX${player.stringUUID}",
            spawnPool = CobblemonSpawnPools.WORLD_SPAWN_POOL,
            buckets = Cobblemon.bestSpawner.config.pokeSnackBuckets,
            world = level,
            position = player.blockPosition(),
            horizontalRadius = radius,
            verticalRadius = minOf(radius, 8),
            maxPokemonPerChunk = Cobblemon.config.pokeSnackPokemonPerChunk,
        )
        spawner.influences += LureInfluence(type, player.blockPosition(), config.minDistance, rarity)
        spawner.influences += WildLevel
        // Poké Snack effects from cards, done by Cobblemon's own bait code (an EV bait only spawns Pokémon giving that EV).
        val bait = baitEffects(player)
        if (bait.isNotEmpty()) spawner.influences += SpawnBaitInfluence(bait)
        spawner.influences += CobblemonSpawnRules.rules.values.filter(SpawnRule::enabled).flatMap(SpawnRule::components)

        val cause = SpawnCause(spawner = spawner, entity = player)
        // Filters (an EV lure) can leave a search with nothing to spawn: try a few spots before giving up.
        val tries = if (bait.isEmpty()) 1 else 3
        val action = (1..tries).firstNotNullOfOrNull { spawner.calculateSpawnActionsForArea(spawner.getZoneInput(cause), 1).firstOrNull() } ?: return null
        val result = action.complete() as? EntitySpawnResult ?: return null
        val entity = result.entities.firstOrNull() as? PokemonEntity ?: return null
        entity.addTag(TAG)
        entity.pokemon.persistentData.putUUID(LURED_FOR, player.uuid)
        // An aspect, because Cobblemon syncs aspects to every client: their name tag shows a card icon.
        entity.pokemon.forcedAspects = entity.pokemon.forcedAspects + ASPECT
        return entity.uuid
    }

    /** The player's `bait` card effects as Cobblemon bait effects, the card's value as their chance or value. */
    fun baitEffects(player: ServerPlayer): List<SpawnBait.Effect> {
        // Cobblemon's bait code uses only the first EV and the first typing effect: keep the strongest of each, so which
        // one counts doesn't depend on map order.
        val entries = ActiveCardEffects.byType(player, EffectTypes.BAIT)
            .filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<EffectDefinition, Double>> { it.second }.thenBy { it.first.id.toString() })
        val single = setOf("ev", "typing")
        val taken = mutableSetOf<String>()
        return entries.mapNotNull { (def, value) ->
            val kind = def.params.get("bait")?.asString?.substringAfter(':') ?: return@mapNotNull null
            if (kind in single && !taken.add(kind)) return@mapNotNull null
            val bait = def.params.get("bait")?.asString?.let(ResourceLocation::tryParse) ?: return@mapNotNull null
            val sub = def.params.get("subcategory")?.asString?.let(ResourceLocation::tryParse)
            if (def.params.get("card_value")?.asString == "value") {
                SpawnBait.Effect(bait, sub, def.params.get("chance")?.asDouble ?: 1.0, value)
            } else {
                SpawnBait.Effect(bait, sub, value.coerceIn(0.0, 1.0), def.params.get("amount")?.asDouble ?: 0.0)
            }
        }
    }

    /**
     * Types of each spawn entry, worked out once: a typed lure asks for every entry at every spot it searches. Entries
     * are fixed objects of the loaded spawn pool (weak keys: a reload's new entries replace them).
     */
    private val detailTypes = java.util.WeakHashMap<SpawnDetail, List<String>>()

    /** Keeps lured spawns to single (non-herd) Pokémon of the lure's type, not right on top of the player. */
    private class LureInfluence(private val type: String?, private val center: BlockPos, minDistance: Int, private val rarity: Double) : SpawningInfluence {
        private val minDistanceSq = minDistance.toDouble() * minDistance

        override fun affectBucketWeights(bucketWeights: MutableMap<String, Float>) = applyRarity(bucketWeights, rarity)

        override fun affectSpawnable(detail: SpawnDetail, spawnablePosition: SpawnablePosition): Boolean {
            // Herd spawns are their own SpawnDetail type, so this also rules them out.
            if (detail !is PokemonSpawnDetail) return false
            return type == null || type in detailTypes.getOrPut(detail) { WildLevel.typesOf(detail.pokemon) }
        }

        override fun isAllowedPosition(world: ServerLevel, pos: BlockPos, spawnablePositionCalculator: SpawnablePositionCalculator<*, *>): Boolean =
            pos.distSqr(center) >= minDistanceSq
    }
}
