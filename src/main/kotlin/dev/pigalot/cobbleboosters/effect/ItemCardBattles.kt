package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.battles.model.PokemonBattle
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.battles.BattleRegistry
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.cobblemon.mod.common.battles.runner.ShowdownService
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService
import com.google.gson.Gson
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import org.graalvm.polyglot.Context
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Item card battle effects. A small Showdown rule (`cobbleboosters_showdown/item_cards.js`, rule "CobbleBoosters")
 * acts as an invisible second held item. When a battle starts we put each carded Pokémon's effects into the rule's
 * table (keyed by the Pokémon's Showdown uuid) and add the rule to the battle format; when it ends we remove them.
 *
 * - Off in PvP unless config `item_cards.pvp` is true; all battle effects can be switched off with `battle_effects`.
 * - Only works with Cobblemon's built-in (GraalJS) Showdown; with the debug socket service it does nothing.
 * - All Showdown access is on the server thread, as Cobblemon's own.
 */
object ItemCardBattles {
    const val RULE = "CobbleBoosters"
    private val gson = Gson()
    private val active = ConcurrentHashMap<UUID, List<String>>()
    private var warned = false

    private val script: String by lazy {
        ItemCardBattles::class.java.getResourceAsStream("/cobbleboosters_showdown/item_cards.js")!!.bufferedReader().use { it.readText() }
    }

    fun register() {
        CobblemonEvents.BATTLE_STARTED_PRE.subscribe(Priority.LOW) { event ->
            safely { onStart(event.battle) }
        }
        // Also fires when a player flees (Cobblemon's stop() calls end()); see the fleeingClearsBattleState game test.
        CobblemonEvents.BATTLE_ENDED.subscribe(Priority.NORMAL) { event ->
            safely { onEnd(event.battle.battleId) }
        }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Item card battle effects failed", e)
        }
    }

    private fun context(): Context? {
        val graal = ShowdownService.service as? GraalShowdownService
        if (graal == null) {
            if (!warned) CobbleBoosters.LOGGER.warn("Showdown is not running in GraalJS; item card battle effects are off")
            warned = true
            return null
        }
        return graal.context
    }

    /** Registers the rule in Showdown if it isn't there (first battle, or after Showdown was reloaded). */
    fun ensureRule(ctx: Context): Boolean {
        val check = "!!(typeof Dex !== 'undefined' && Dex.data.Rulesets.cobbleboosters)"
        if (ctx.eval("js", check).asBoolean()) return true
        ctx.eval("js", script)
        return ctx.eval("js", check).asBoolean()
    }

    /** Effects that will be sent to Showdown for [battle]: Showdown uuid -> stat map. Public for tests. */
    fun entriesFor(battle: PokemonBattle): Map<String, Map<String, Double>> {
        val config = ModConfig.current.itemCards
        if (!config.battleEffects || (battle.isPvP && !config.pvp)) return emptyMap()
        val entries = linkedMapOf<String, Map<String, Double>>()
        for (actor in battle.actors) {
            if (actor.type != ActorType.PLAYER) continue
            val player = (actor as? PlayerBattleActor)?.entity ?: continue
            val bySlot = PartyCardEffects.forPlayer(player)
            if (bySlot.isEmpty()) continue
            val party = Cobblemon.storage.getParty(player)
            for (bp in actor.pokemonList) {
                val slot = (0 until 6).firstOrNull { party.get(it)?.uuid == bp.originalPokemon.uuid } ?: continue
                val stats = PartyCardEffects.battleStats(bySlot[slot] ?: continue)
                if (stats.isNotEmpty()) entries[bp.effectedPokemon.uuid.toString()] = stats
            }
        }
        return entries
    }

    private fun onStart(battle: PokemonBattle) {
        purgeFinished()
        val entries = entriesFor(battle)
        val hasRule = RULE in battle.format.ruleSet
        if (entries.isEmpty() && !hasRule) return
        val ctx = context() ?: return
        // Formats can be shared between battles, so the rule may already be listed: it must exist in Showdown.
        // A throw counts as a failure too, so a shared format never keeps a rule Showdown doesn't have.
        if (!runCatching { ensureRule(ctx) }.getOrDefault(false)) {
            CobbleBoosters.LOGGER.error("Could not register the CobbleBoosters Showdown rule; item card battle effects are off")
            if (hasRule) battle.format.ruleSet = battle.format.ruleSet - RULE
            return
        }
        if (entries.isEmpty()) return
        ctx.eval("js", "(function(d){for (const k in d) globalThis.cobbleBoostersCards.set(k, d[k]);})(${gson.toJson(entries)})")
        if (!hasRule) battle.format.ruleSet = battle.format.ruleSet + RULE
        active[battle.battleId] = entries.keys.toList()
    }

    /** Clears battles that ended some other way (crash, server-side stop) so their entries don't pile up. */
    private fun purgeFinished() {
        for (id in active.keys.toList()) {
            if (BattleRegistry.getBattle(id) == null) onEnd(id)
        }
    }

    /** Battles with item card entries in Showdown right now. For tests. */
    fun activeBattles(): Set<UUID> = active.keys.toSet()

    /**
     * Records Showdown entries for a battle id, as [onStart] does. Game tests use it to stand in for a battle that
     * vanished without an end event, since breaking a real battle leaves Cobblemon half cleaned up.
     */
    fun trackForTest(battleId: UUID, entries: Map<String, Map<String, Double>>) {
        val ctx = context() ?: return
        if (!ensureRule(ctx)) return
        ctx.eval("js", "(function(d){for (const k in d) globalThis.cobbleBoostersCards.set(k, d[k]);})(${gson.toJson(entries)})")
        active[battleId] = entries.keys.toList()
    }

    private fun onEnd(battleId: UUID) {
        val keys = active.remove(battleId) ?: return
        val ctx = context() ?: return
        ctx.eval("js", "(function(k){for (const id of k) globalThis.cobbleBoostersCards.delete(id);})(${gson.toJson(keys)})")
    }
}
