package dev.pigalot.cobbleboosters.editor

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.RawData
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.storage.LevelResource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.relativeTo

/**
 * The editor layer: data files written by the in-game editor, kept in the world at
 * `<world>/cobbleboosters/editor/<namespace>/<folder>/<path>.json` (the layout of a datapack's
 * `data/<namespace>/cobbleboosters/`). It goes on top of the datapacks every time card data loads, so it survives
 * restarts and `/reload`. A file replaces the datapack file with the same id; `"disabled": true` switches an entry off.
 */
object EditorLayer {
    private val GSON = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create()

    @Volatile
    private var root: Path? = null

    /** The layer as last read, folder to id to JSON (read on the data reload thread, so kept in memory). */
    @Volatile
    var files: RawData = emptyMap()
        private set

    fun register() {
        CardDataManager.layer = { files }
    }

    fun dir(server: MinecraftServer): Path = server.getWorldPath(LevelResource.ROOT).resolve("cobbleboosters").resolve("editor")

    /** Reads the layer from [server]'s world. */
    fun open(server: MinecraftServer) {
        root = dir(server)
        files = read(dir(server))
    }

    fun close() {
        root = null
        files = emptyMap()
    }

    fun read(dir: Path): RawData {
        if (!Files.isDirectory(dir)) return emptyMap()
        val out = HashMap<String, HashMap<ResourceLocation, JsonElement>>()
        Files.walk(dir).use { paths ->
            for (path in paths) {
                if (!path.isRegularFile() || path.extension != "json") continue
                val parts = path.relativeTo(dir).map { it.toString() }
                if (parts.size < 3) continue
                val folder = parts[1]
                if (folder !in CardDataManager.FOLDERS) continue
                val id = ResourceLocation.tryBuild(parts[0], parts.drop(2).joinToString("/").removeSuffix(".json"))?.takeIf(::safeId) ?: continue
                try {
                    Files.newBufferedReader(path).use { out.getOrPut(folder) { HashMap() }[id] = JsonParser.parseReader(it) }
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.error("Card data editor: can't read {}: {}", path, e.message)
                }
            }
        }
        return out
    }

    fun get(folder: String, id: ResourceLocation): JsonElement? = files[folder]?.get(id)

    /** Writes (or with null, deletes) one layer file, and updates [files]. */
    fun write(folder: String, id: ResourceLocation, json: JsonElement?) {
        val dir = root ?: error("no world is open")
        val path = path(dir, folder, id)
        if (json == null) {
            Files.deleteIfExists(path)
        } else {
            Files.createDirectories(path.parent)
            val tmp = path.resolveSibling(path.fileName.toString() + ".tmp")
            Files.writeString(tmp, GSON.toJson(json))
            try {
                Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            } catch (e: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(tmp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
        val next = files.mapValues { HashMap(it.value) }.toMutableMap()
        val map = next.getOrPut(folder) { HashMap() }
        if (json == null) map.remove(id) else map[id] = json
        if (map.isEmpty()) next.remove(folder)
        files = next
    }

    private val RESERVED = setOf("con", "prn", "aux", "nul") + (1..9).flatMap { listOf("com$it", "lpt$it") }

    /**
     * Whether [id] is safe as a file path: no empty, `.` or `..` parts (ResourceLocation allows `../x`), and no names
     * Windows can't have as files.
     */
    fun safeId(id: ResourceLocation): Boolean {
        val parts = listOf(id.namespace) + id.path.split('/')
        return parts.all { p -> p.isNotEmpty() && p != "." && p != ".." && !p.endsWith(".") && p.substringBefore('.').lowercase() !in RESERVED }
    }

    fun path(dir: Path, folder: String, id: ResourceLocation): Path {
        require(folder in CardDataManager.FOLDERS && safeId(id)) { "unsafe data id $folder $id" }
        val path = dir.resolve(id.namespace).resolve(folder).resolve(id.path + ".json").normalize()
        require(path.startsWith(dir.normalize())) { "unsafe data id $folder $id" }
        return path
    }

    fun pretty(json: JsonElement): String = GSON.toJson(json)
}
