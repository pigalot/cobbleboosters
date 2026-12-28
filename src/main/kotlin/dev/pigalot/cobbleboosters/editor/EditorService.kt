package dev.pigalot.cobbleboosters.editor

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import net.minecraft.commands.CommandSourceStack
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The data editor's server side: saving entries to the editor layer, checked by the same code the datapack loader
 * uses, then rebuilding CobbleBoosters' data live (no `/reload`) and sending it to every player. Every change is kept
 * in a history with undo, and the layer can be exported as a datapack.
 */
object EditorService {
    sealed interface Result {
        data class Ok(val changedCards: Int) : Result

        data class Refused(val reasons: List<String>) : Result
    }

    /** One history line: who changed what, and the layer file before and after (null: no layer file). */
    data class Change(
        val time: Long,
        val who: String,
        val action: String,
        val folder: String,
        val id: ResourceLocation,
        val before: JsonElement?,
        val after: JsonElement?,
        /** The save this was part of (a `clear all` is one save of many files); undo works on whole saves. */
        val batch: String = "",
        /** For an undo: the save it undid. */
        val undoes: String? = null,
    ) {
        fun toJson(): JsonObject = JsonObject().apply {
            addProperty("batch", batch)
            undoes?.let { addProperty("undoes", it) }
            addProperty("time", time)
            addProperty("who", who)
            addProperty("action", action)
            addProperty("folder", folder)
            addProperty("id", id.toString())
            add("before", before ?: JsonNull.INSTANCE)
            add("after", after ?: JsonNull.INSTANCE)
        }

        companion object {
            fun parse(o: JsonObject): Change? {
                val id = ResourceLocation.tryParse(o.get("id")?.asString ?: return null) ?: return null
                fun json(key: String) = o.get(key)?.takeUnless { it.isJsonNull }
                return Change(
                    o.get("time").asLong,
                    o.get("who").asString,
                    o.get("action").asString,
                    o.get("folder").asString,
                    id,
                    json("before"),
                    json("after"),
                    o.get("batch")?.asString ?: "",
                    o.get("undoes")?.asString,
                )
            }
        }
    }

    @Volatile
    private var server: MinecraftServer? = null

    /** History as read at start plus everything since (oldest first). */
    private val historyCache = mutableListOf<Change>()

    /**
     * The world is open: read its layer and history, and put the layer on top of the data (the first data load comes
     * before the world is known). Also drops a layer left from another world.
     */
    fun start(server: MinecraftServer) {
        this.server = server
        EditorLayer.open(server)
        historyCache.clear()
        historyCache += readHistory(server)
        if (EditorLayer.files.isEmpty() && CardDataManager.currentRaw === CardDataManager.datapackRaw) return
        CardDataManager.install(CardDataManager.rebuild(CardDataManager.datapackRaw, CardDataManager.readErrors, EditorLayer.files))
        if (EditorLayer.files.isNotEmpty()) {
            CobbleBoosters.LOGGER.info("Card data editor: {} edited files applied", EditorLayer.files.values.sumOf { it.size })
        }
    }

    /** Before a `/reload`: read the layer again, so files changed by hand are picked up too. */
    fun beforeReload(server: MinecraftServer) {
        if (this.server === server) EditorLayer.open(server)
    }

    fun stop() {
        server = null
        EditorLayer.close()
        historyCache.clear()
    }

    fun allowed(source: CommandSourceStack): Boolean = source.hasPermission(ModConfig.current.editor.permissionLevel)

    /** A short fingerprint of an entry's current JSON, so an editor can tell if it changed since it was read. */
    fun fingerprint(json: JsonElement?): String {
        if (json == null) return "none"
        val digest = MessageDigest.getInstance("SHA-1").digest(json.toString().toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }

    /** The entry as it is now (datapacks and layer), or null. */
    fun current(folder: String, id: ResourceLocation): JsonElement? = CardDataManager.currentRaw[folder]?.get(id)

    fun datapack(folder: String, id: ResourceLocation): JsonElement? = CardDataManager.datapackRaw[folder]?.get(id)

    /** Ids in [folder], from datapacks and the layer. */
    fun ids(folder: String): List<ResourceLocation> =
        (CardDataManager.datapackRaw[folder].orEmpty().keys + EditorLayer.files[folder].orEmpty().keys).distinct().sortedBy { it.toString() }

    /**
     * Saves [json] as the layer file for [folder]/[id] (null: removes the layer file, back to the datapack version).
     * [expected]: the fingerprint the editor read; a different current entry refuses the save. Refused, too, when the
     * new data would have load errors it doesn't have now.
     */
    fun save(who: String, action: String, folder: String, id: ResourceLocation, json: JsonElement?, expected: String? = null): Result =
        apply(who, action, listOf(Triple(folder, id, json)), if (expected == null) emptyMap() else mapOf((folder to id) to expected))

    /** Switches [folder]/[id] off (`"disabled": true` on a copy of it) or back on. */
    fun setDisabled(who: String, folder: String, id: ResourceLocation, disabled: Boolean): Result {
        val now = current(folder, id)?.takeIf { it.isJsonObject }?.asJsonObject ?: return Result.Refused(listOf("no entry $folder $id"))
        val copy = now.deepCopy()
        if (disabled) copy.addProperty("disabled", true) else copy.remove("disabled")
        // Back to no layer file when that is the datapack's own version.
        val layer = if (copy == datapack(folder, id)) null else copy
        return save(who, if (disabled) "disable" else "enable", folder, id, layer)
    }

    /** The remap file the editor writes retirements to. */
    val RETIRE_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath("cobbleboosters", "editor_retired")

    /**
     * Retires [old] (in remap section `effects`, `cards` or `boosters`): cards with it get [replacement] instead, or
     * lose it (effects and cards only) with null. Saved in the editor layer's remap file, so it goes live, and every
     * reachable card is updated straight away.
     */
    fun retire(who: String, section: String, old: ResourceLocation, replacement: ResourceLocation?): Result {
        val data = CardDataManager.data
        val defined: Set<ResourceLocation> = when (section) {
            "effects" -> data.effects.keys + data.perks.keys
            "cards" -> data.trainerCards.keys + data.itemCards.keys + dev.pigalot.cobbleboosters.card.CustomCardKind.META.definitions().keys
            "boosters" -> data.boosters.keys
            else -> return Result.Refused(listOf("unknown remap section $section"))
        }
        if (replacement == null && section != "effects") return Result.Refused(listOf("a card or booster needs a replacement (only effects can be taken off)"))
        // Still defined, it would still be rolled and given, then changed as it loads: switch it off first.
        if (old in defined) return Result.Refused(listOf("$old is still in the data: disable it first, then retire it"))
        if (replacement != null && replacement !in defined) return Result.Refused(listOf("unknown replacement $replacement"))
        // From the file as it is now (a datapack may ship it, e.g. an exported editor layer), not the layer alone.
        val now = current("remap", RETIRE_ID)
        if (now != null && (now !is JsonObject || now.get(section)?.let { it !is JsonObject } == true || now.get("disabled")?.asBoolean == true)) {
            return Result.Refused(listOf("remap $RETIRE_ID isn't a plain remap file (or is disabled): edit it in the editor instead"))
        }
        val json = now?.deepCopy() ?: JsonObject()
        val part = (json.get(section) as? JsonObject) ?: JsonObject().also { json.add(section, it) }
        if (replacement == null) part.add(old.toString(), com.google.gson.JsonNull.INSTANCE) else part.addProperty(old.toString(), replacement.toString())
        return save(who, "retire", "remap", RETIRE_ID, json)
    }

    /** Removes every layer file (or those of [folder]): the data goes back to the datapacks. */
    fun clearAll(who: String, folder: String? = null): Result {
        val files = EditorLayer.files.filterKeys { folder == null || it == folder }.flatMap { (f, m) -> m.keys.map { Triple(f, it, null as JsonElement?) } }
        if (files.isEmpty()) return Result.Ok(0)
        return apply(who, "clear", files, emptyMap())
    }

    /** The newest save that isn't an undo and hasn't been undone, or null. */
    fun lastUndoable(): String? {
        val undone = historyCache.mapNotNull { it.undoes }.toSet()
        return historyCache.lastOrNull { it.action != "undo" && it.batch.isNotEmpty() && it.batch !in undone }?.batch
    }

    /**
     * Undoes save [batch]: its files go back to how they were before it. Refused when a file has changed again since
     * (undo the later save first), unless [force].
     */
    fun undo(who: String, batch: String, force: Boolean = false): Result {
        // Entries without a save id can't be told apart, so they can't be undone.
        val changes = if (batch.isEmpty()) emptyList() else historyCache.filter { it.batch == batch }
        if (changes.isEmpty()) return Result.Refused(listOf("no saved change $batch"))
        if (!force) {
            val moved = changes.filter { EditorLayer.get(it.folder, it.id) != it.after }
            if (moved.isNotEmpty()) {
                return Result.Refused(moved.map { "${it.folder} ${it.id} changed again since; undo that first" })
            }
        }
        return apply(who, "undo", changes.map { Triple(it.folder, it.id, it.before) }, emptyMap(), undoes = batch)
    }

    /**
     * The data as it would be with [json] as [folder] entry [id] (nothing saved or checked), for the screen's draft
     * preview; null if it can't be built.
     */
    fun preview(folder: String, id: ResourceLocation, json: JsonElement): CardDataManager.Loaded? {
        if (folder !in CardDataManager.FOLDERS || !json.isJsonObject || !EditorLayer.safeId(id)) return null
        val layer = EditorLayer.files.mapValues { HashMap(it.value) }.toMutableMap()
        layer.getOrPut(folder) { HashMap() }[id] = json
        return try {
            CardDataManager.rebuild(CardDataManager.datapackRaw, CardDataManager.readErrors, layer.filterValues { it.isNotEmpty() }, log = false)
        } catch (e: Exception) {
            null
        }
    }

    private fun apply(
        who: String,
        action: String,
        changes: List<Triple<String, ResourceLocation, JsonElement?>>,
        expected: Map<Pair<String, ResourceLocation>, String>,
        undoes: String? = null,
    ): Result {
        val server = server ?: return Result.Refused(listOf("no world is open"))
        for ((folder, id, json) in changes) {
            if (folder !in CardDataManager.FOLDERS) return Result.Refused(listOf("unknown folder $folder"))
            if (!EditorLayer.safeId(id)) return Result.Refused(listOf("$id can't be a data file name (no empty, . or .. parts)"))
            if (json != null && !json.isJsonObject) return Result.Refused(listOf("$folder $id: must be a JSON object"))
            val want = expected[folder to id] ?: continue
            val now = fingerprint(current(folder, id))
            if (want != now) {
                val by = lastChange(folder, id)?.who ?: "a datapack reload"
                return Result.Refused(listOf("$folder $id was changed by $by since you opened it; open it again"))
            }
        }
        // The layer as it would be, built and checked like a datapack load.
        val layer = EditorLayer.files.mapValues { HashMap(it.value) }.toMutableMap()
        for ((folder, id, json) in changes) {
            val map = layer.getOrPut(folder) { HashMap() }
            if (json == null) map.remove(id) else map[id] = json
        }
        val candidate = try {
            CardDataManager.rebuild(CardDataManager.datapackRaw, CardDataManager.readErrors, layer.filterValues { it.isNotEmpty() }, log = false)
        } catch (e: Exception) {
            return Result.Refused(listOf("the data can't be built: $e"))
        }
        // Errors the data doesn't have now (counted, so a second copy of an existing message counts too).
        // Positions aside: adding a row above an old broken one renumbers it, which isn't a new error.
        val left = CardDataManager.loadErrors.groupingBy { dev.pigalot.cobbleboosters.data.withoutPositions(it) }.eachCount().toMutableMap()
        val newErrors = candidate.errors.filter { e ->
            val key = dev.pigalot.cobbleboosters.data.withoutPositions(e)
            val n = left[key] ?: 0
            if (n > 0) left[key] = n - 1
            n == 0
        }
        if (newErrors.isNotEmpty()) return Result.Refused(newErrors)

        val history = mutableListOf<Change>()
        val now = System.currentTimeMillis()
        val batch = java.lang.Long.toString(now, 36) + java.lang.Integer.toString((Math.random() * 1296).toInt(), 36)
        try {
            for ((folder, id, json) in changes) {
                val old = EditorLayer.get(folder, id)
                if (old == json) continue
                EditorLayer.write(folder, id, json)
                history += Change(now, who, action, folder, id, old, json, batch, undoes)
            }
        } catch (e: Exception) {
            // Put back what was written, so the files and the live data stay the same.
            for (c in history.asReversed()) {
                try {
                    EditorLayer.write(c.folder, c.id, c.before)
                } catch (e2: Exception) {
                    CobbleBoosters.LOGGER.error("Card data editor: can't put back {} {}", c.folder, c.id, e2)
                }
            }
            CobbleBoosters.LOGGER.error("Card data editor: save failed", e)
            return Result.Refused(listOf("couldn't write the editor files: $e"))
        }
        if (history.isEmpty()) return Result.Ok(0)
        try {
            appendHistory(server, history)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card data editor: can't write the history", e)
        }
        historyCache += history
        CardDataManager.install(candidate)
        // Cards first (a remapped card then still fits its set pocket), then caches, sets and the sync.
        val cards = CardWalker.refresh(server)
        CobbleBoosters.afterDataChange(server)
        CobbleBoosters.LOGGER.info("Card data editor: {} {} by {} ({} cards updated)", action, history.joinToString { "${it.folder} ${it.id}" }, who, cards)
        return Result.Ok(cards)
    }

    // ---- history ------------------------------------------------------------------------------------------------------

    private fun historyFile(server: MinecraftServer): Path = EditorLayer.dir(server).resolveSibling("editor_history.jsonl")

    private fun appendHistory(server: MinecraftServer, changes: List<Change>) {
        val file = historyFile(server)
        Files.createDirectories(file.parent)
        Files.writeString(
            file,
            changes.joinToString("") { it.toJson().toString() + "\n" },
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.APPEND,
        )
    }

    /** The history, oldest first (the last [limit] entries). */
    fun history(limit: Int = 1000): List<Change> = historyCache.takeLast(limit)

    private fun readHistory(server: MinecraftServer): List<Change> {
        val file = historyFile(server)
        if (!Files.exists(file)) return emptyList()
        val lines = try {
            Files.readAllLines(file)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card data editor: can't read the history", e)
            return emptyList()
        }
        return lines.takeLast(5000).mapNotNull { line ->
            try {
                Change.parse(JsonParser.parseString(line).asJsonObject)
            } catch (e: Exception) {
                null
            }
        }
    }

    fun lastChange(folder: String, id: ResourceLocation): Change? = history().lastOrNull { it.folder == folder && it.id == id }

    // ---- export -------------------------------------------------------------------------------------------------------

    /** Writes the layer as a datapack zip in `<world>/cobbleboosters/editor_exports/`; returns its path, or null if empty. */
    /** Exports the layer as a datapack: a zip, or with [folder] a plain datapack folder. Null if there is nothing to export. */
    fun export(folder: Boolean = false): Path? {
        val server = server ?: return null
        val files = EditorLayer.files
        if (files.isEmpty()) return null
        val dir = EditorLayer.dir(server).resolveSibling("editor_exports")
        Files.createDirectories(dir)
        val name = "cobbleboosters-editor-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))}"
        val mcmeta = """{"pack": {"pack_format": 48, "description": "CobbleBoosters data editor export"}}"""
        val entries = files.toSortedMap().flatMap { (f, map) ->
            map.toSortedMap(compareBy { it.toString() }).map { (id, json) ->
                "data/${id.namespace}/${CobbleBoosters.MOD_ID}/$f/${id.path}.json" to
                    EditorLayer.pretty(json)
            }
        }
        if (folder) {
            val out = dir.resolve(name)
            Files.createDirectories(out)
            Files.writeString(out.resolve("pack.mcmeta"), mcmeta)
            for ((path, text) in entries) {
                val file = out.resolve(path)
                Files.createDirectories(file.parent)
                Files.writeString(file, text)
            }
            return out
        }
        val zip = dir.resolve("$name.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { out ->
            out.putNextEntry(ZipEntry("pack.mcmeta"))
            out.write(mcmeta.toByteArray())
            out.closeEntry()
            for ((path, text) in entries) {
                out.putNextEntry(ZipEntry(path))
                out.write(text.toByteArray())
                out.closeEntry()
            }
        }
        return zip
    }
}
