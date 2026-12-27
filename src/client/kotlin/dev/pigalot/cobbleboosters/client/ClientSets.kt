package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.set.ResolvedSet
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

    fun receive(payload: SetSyncPayload) {
        sets = try {
            SetRegistry.fromJson(payload.json)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Could not read the server's card sets: {}", e.toString())
            emptyMap()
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
        view = null
        selected = null
        page = 0
        listScroll = 0
    }
}
