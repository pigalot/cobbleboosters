package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetProgressPayload
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetSyncPayload
import dev.pigalot.cobbleboosters.set.SetViewPayload
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/** The sets the server sent (a client's own copy; see SetRegistry). */
object ClientSets {
    @Volatile
    var sets: Map<ResourceLocation, ResolvedSet> = emptyMap()
        private set

    fun get(id: ResourceLocation?): ResolvedSet? = id?.let { sets[it] }

    fun bySeries(): Map<String, List<ResolvedSet>> = sets.values.sortedBy { it.id.toString() }.groupBy { it.def.series ?: "" }

    /** Effects tied to sets: by effect file, and by trainer or item card entry (in entry order). */
    @Volatile
    var effectGates: Map<ResourceLocation, SetGate> = emptyMap()
        private set

    @Volatile
    var cardGates: Map<ResourceLocation, List<Pair<ResourceLocation, SetGate?>>> = emptyMap()
        private set

    /** The player's progress per set: levels reached, rarity score, share filled. */
    class Progress(val levels: Set<String>, val score: Double, val completion: Double)

    @Volatile
    var progress: Map<ResourceLocation, Progress> = emptyMap()
        private set

    fun receive(payload: SetSyncPayload) {
        sets = try {
            SetRegistry.fromJson(payload.json)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Could not read the server's card sets: {}", e.toString())
            emptyMap()
        }
        try {
            val (effects, cards) = SetRegistry.gatesFromJson(payload.gates)
            effectGates = effects
            cardGates = cards
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Could not read the server's set effects: {}", e.toString())
            effectGates = emptyMap()
            cardGates = emptyMap()
        }
    }

    fun receive(payload: SetProgressPayload) {
        progress = try {
            com.google.gson.JsonParser.parseString(payload.json).asJsonObject.entrySet().associate { (k, v) ->
                val o = v.asJsonObject
                ResourceLocation.parse(k) to Progress(
                    o.getAsJsonArray("levels").map { it.asString }.toSet(),
                    o.get("score").asDouble,
                    o.get("completion").asDouble,
                )
            }
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Could not read set progress: {}", e.toString())
            emptyMap()
        }
    }

    /** The level [gate] needs (its `from`, else the set's last), or null if the set or level is unknown. */
    fun gateLevel(gate: SetGate, cardSet: ResourceLocation?): Pair<ResolvedSet, dev.pigalot.cobbleboosters.data.SetLevel>? {
        val set = get(gate.set ?: cardSet) ?: return null
        val level = if (gate.from != null) set.def.levels.firstOrNull { it.id == gate.from } else set.def.levels.lastOrNull()
        return level?.let { set to it }
    }

    /** What [gate] multiplies an effect by for this player now (as the server works it out), 0 when off. */
    fun multiplier(gate: SetGate, cardSet: ResourceLocation?): Double {
        val (set, level) = gateLevel(gate, cardSet) ?: return 0.0
        val p = progress[set.id] ?: return 0.0
        if (level.id !in p.levels) return 0.0
        return when (gate.scale) {
            GateScale.NONE -> 1.0
            GateScale.COMPLETION -> p.completion
            GateScale.RARITY -> p.score
        }
    }

    /** A set's name: lang `cobbleboosters.set.<ns>.<id>`, else its file's `name`, else its id. */
    fun name(id: ResourceLocation): Component =
        Component.translatableWithFallback("cobbleboosters.set.${id.namespace}.${id.path}", get(id)?.def?.name ?: id.path)

    /** A series' name: lang `cobbleboosters.set_series.<series>`, else the series id with capitals. */
    fun seriesName(series: String): Component =
        Component.translatableWithFallback("cobbleboosters.set_series.$series", series.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) })

    /** The player's progress in the set the Sets tab shows (from the server), and filled counts for every set. */
    @Volatile
    var view: SetViewPayload? = null
        private set

    /** The set the Sets tab shows, its grid page, and how far the set list is scrolled. */
    var selected: ResourceLocation? = null
    var page = 0
    var listScroll = 0

    fun receive(payload: SetViewPayload) {
        if (payload.set != view?.set) page = 0
        view = payload
        selected = payload.set
    }

    fun clear() {
        sets = emptyMap()
        effectGates = emptyMap()
        cardGates = emptyMap()
        progress = emptyMap()
        view = null
        selected = null
        page = 0
        listScroll = 0
    }
}
