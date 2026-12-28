package dev.pigalot.cobbleboosters.gametest

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.RawData
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.editor.AdminTools
import dev.pigalot.cobbleboosters.editor.EditorLayer
import dev.pigalot.cobbleboosters.editor.EditorNet
import dev.pigalot.cobbleboosters.editor.EditorRequestPayload
import dev.pigalot.cobbleboosters.editor.EditorService
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetRules
import dev.pigalot.cobbleboosters.set.SetService
import dev.pigalot.cobbleboosters.set.SetStore
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.packs.PackLocationInfo
import net.minecraft.server.packs.PackType
import net.minecraft.server.packs.PathPackResources
import net.minecraft.server.packs.repository.PackSource
import net.minecraft.server.packs.resources.MultiPackResourceManager
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import java.nio.file.Files
import java.nio.file.Path
import java.util.Optional
import java.util.zip.ZipFile

/**
 * More of the data editor's server side: permissions, undo edge cases, the layer and history across a restart, save
 * rules, whole-server card rewrites, draft previews and export contents. Every test puts the editor layer back as it
 * found it, and any config or player state it changed.
 */
class EditorGameTests2 : FabricGameTest {
    private val probeId = parseId("cbtest:ed2_probe")
    private val slotted = parseId("cbtest:slotted")

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel().also { it.inventory.clearContent() }

    /** A trainer card that is never rolled (weight 0), with one experience effect of [value]. */
    private fun probe(value: Double): JsonElement =
        JsonParser.parseString("""{"name": "Probe", "rarity": "common", "weight": 0, "effects": [{"effect": "experience", "value": $value}]}""")

    private fun probeValue(id: ResourceLocation = probeId) = CardDataManager.data.trainerCards[id]?.effects?.singleOrNull()?.value

    /** A common Pokémon card of [species] with [effect] (value 0.1). */
    private fun card(species: String, effect: ResourceLocation): ItemStack = ItemStack(ModItems.POKEMON_CARD).also {
        it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId("common"), listOf(CardEffect(effect, 0.1))))
    }

    /** Builds the live data again from the datapacks and the layer as it is now (no checks, no history). */
    private fun rebuild(server: MinecraftServer) {
        CardDataManager.install(CardDataManager.rebuild(CardDataManager.datapackRaw, CardDataManager.readErrors, EditorLayer.files, log = false))
        CobbleBoosters.afterDataChange(server)
    }

    /**
     * Puts every layer file back as it was in [snapshot] (writing straight to the layer, so nothing can refuse it and
     * no history is written), then rebuilds the data if anything changed.
     */
    private fun restore(server: MinecraftServer, snapshot: RawData) {
        fun keys(files: RawData) = files.flatMap { (folder, map) -> map.keys.map { folder to it } }
        var any = false
        for ((folder, id) in (keys(snapshot) + keys(EditorLayer.files)).toSet()) {
            val want = snapshot[folder]?.get(id)
            if (EditorLayer.get(folder, id) != want) {
                EditorLayer.write(folder, id, want)
                any = true
            }
        }
        if (any) rebuild(server)
    }

    private fun deleteTree(dir: Path?) {
        if (dir == null || !Files.exists(dir)) return
        Files.walk(dir).use { paths -> paths.sorted(Comparator.reverseOrder()).toList() }.forEach(Files::delete)
    }

    // ---- permissions ------------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun editorPacketsFromANonOperatorChangeNothing(helper: GameTestHelper) {
        val server = helper.level.server
        val player = helper.player()
        val snapshot = EditorLayer.files
        try {
            helper.check(!EditorService.allowed(player.createCommandSourceStack())) { "the mock player is allowed to edit; this test needs one that isn't" }
            val data = CardDataManager.data
            val files = EditorLayer.files
            val history = EditorService.history().size
            val shore = "cbtest:shore_master"
            val requests = listOf(
                EditorRequestPayload("save", "trainer_card", probeId.toString(), "\n" + probe(0.4)),
                EditorRequestPayload("save", "trainer_card", shore, "\n" + probe(0.4)),
                EditorRequestPayload("disable", "trainer_card", shore, ""),
                EditorRequestPayload("clear", "trainer_card", shore, ""),
                EditorRequestPayload("undo_force", "trainer_card", "", EditorService.lastUndoable() ?: ""),
                EditorRequestPayload("refresh_cards", "", "", ""),
                EditorRequestPayload("tool", "", "", "editor export"),
            )
            for (request in requests) {
                EditorNet.handle(player, request)
                // The very same objects: nothing was rebuilt, written or added.
                helper.check(CardDataManager.data === data) { "${request.action} from a non-operator rebuilt the data" }
                helper.check(EditorLayer.files === files) { "${request.action} from a non-operator wrote the layer" }
                helper.check(EditorService.history().size == history) { "${request.action} from a non-operator wrote history" }
            }
            helper.check(probeValue() == null) { "the probe was saved" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun editorCommandsNeedTheEditorPermission(helper: GameTestHelper) {
        val server = helper.level.server
        val commands = listOf(
            "cobbleboosters editor",
            "cobbleboosters editor list trainer_card",
            "cobbleboosters editor set trainer_card cbtest:ed2_x {\"name\": \"X\"}",
            "cobbleboosters editor undo abc force",
            "cobbleboosters find effect cobbleboosters:experience",
            "cobbleboosters cards refresh",
            "cobbleboosters reroll held confirm",
            "cobbleboosters reroll effect cobbleboosters:experience confirm",
            "cobbleboosters test_booster cobbleboosters:standard 10",
        )

        // Parsing only (nothing runs): the permission checks are part of parsing.
        fun runs(level: Int, cmd: String): Boolean {
            val source = server.createCommandSourceStack().withPermission(level).withSuppressedOutput()
            val parse = server.commands.dispatcher.parse(cmd, source)
            return parse.exceptions.isEmpty() && !parse.reader.canRead() && parse.context.command != null
        }
        val config = ModConfig.current.editor
        val saved = config.permissionLevel
        try {
            config.permissionLevel = 2
            for (cmd in commands) {
                helper.check(!runs(0, cmd)) { "a permission 0 source can run: $cmd" }
                helper.check(runs(2, cmd)) { "an operator (level 2) can't run, with permission_level 2: $cmd" }
            }
            config.permissionLevel = 3
            for (cmd in commands) {
                helper.check(!runs(2, cmd)) { "a level 2 source can run, with permission_level 3: $cmd" }
                helper.check(runs(3, cmd)) { "a level 3 source can't run, with permission_level 3: $cmd" }
            }
        } finally {
            config.permissionLevel = saved
        }
        helper.succeed()
    }

    // ---- undo -------------------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun undoOfAFileChangedSinceIsRefusedUnlessForced(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        try {
            helper.check(EditorLayer.get("trainer_card", probeId) == null) { "probe already in the layer" }
            helper.check(EditorService.save("tester", "save", "trainer_card", probeId, probe(0.1)) is EditorService.Result.Ok) { "first save" }
            val first = EditorService.history().last().batch
            helper.check(EditorService.save("tester", "save", "trainer_card", probeId, probe(0.2)) is EditorService.Result.Ok) { "second save" }

            val refused = EditorService.undo("tester", first)
            helper.check(refused is EditorService.Result.Refused) { "undo of a file changed since went through: $refused" }
            helper.check(probeValue() == 0.2 && EditorLayer.get("trainer_card", probeId) == probe(0.2)) { "a refused undo changed the probe" }

            val forced = EditorService.undo("tester", first, force = true)
            helper.check(forced is EditorService.Result.Ok) { "forced undo: $forced" }
            // Back to before the first save: no layer file, no card.
            val left = EditorLayer.get("trainer_card", probeId)
            helper.check(left == null && probeValue() == null) { "forced undo left $left" }
            helper.check(EditorService.history().last().undoes == first) { "history: ${EditorService.history().last()}" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun clearingOneFolderOrAllIsOneUndoableSave(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        val remapId = parseId("cbtest:ed2_remap")
        val remap = JsonParser.parseString("""{"effects": {"cbtest:ed2_none": null}}""")
        try {
            helper.check(EditorService.save("tester", "save", "trainer_card", probeId, probe(0.1)) is EditorService.Result.Ok) { "probe save" }
            helper.check(EditorService.save("tester", "save", "remap", remapId, remap) is EditorService.Result.Ok) { "remap save" }

            // One folder: only that folder's files go.
            helper.check(EditorService.clearAll("tester", "trainer_card") is EditorService.Result.Ok) { "clear trainer_card" }
            helper.check(EditorLayer.files["trainer_card"].isNullOrEmpty()) { "trainer_card files left: ${EditorLayer.files["trainer_card"]?.keys}" }
            helper.check(EditorLayer.get("remap", remapId) == remap) { "clearing trainer_card removed the remap file" }

            // Everything: one save over every file, and one undo brings them all back.
            helper.check(EditorService.save("tester", "save", "trainer_card", probeId, probe(0.1)) is EditorService.Result.Ok) { "probe save again" }
            val before = EditorLayer.files
            val fileCount = before.values.sumOf { it.size }
            helper.check(fileCount >= 2) { "expected at least two layer files, found $fileCount" }
            val historyBefore = EditorService.history().size
            helper.check(EditorService.clearAll("tester") is EditorService.Result.Ok) { "clear all" }
            helper.check(EditorLayer.files.isEmpty()) { "clear all left ${EditorLayer.files}" }
            val cleared = EditorService.history().drop(historyBefore)
            helper.check(cleared.size == fileCount && cleared.all { it.action == "clear" }) { "clear all history: $cleared" }
            val batches = cleared.map { it.batch }.toSet()
            helper.check(batches.size == 1 && batches.single().isNotEmpty()) { "clear all was more than one save: $batches" }
            helper.check(EditorService.lastUndoable() == batches.single()) { "last undoable ${EditorService.lastUndoable()}, clear was $batches" }

            helper.check(EditorService.undo("tester", batches.single()) is EditorService.Result.Ok) { "undo clear all" }
            helper.check(EditorLayer.files == before) { "undo didn't bring every file back" }
            helper.check(probeValue() == 0.1) { "probe not live after the undo" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    // ---- persistence ------------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun layerAndHistorySurviveARestart(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        try {
            helper.check(EditorService.save("tester", "save", "trainer_card", probeId, probe(0.15)) is EditorService.Result.Ok) { "save" }
            // What is on disk is what is in memory.
            helper.check(EditorLayer.read(EditorLayer.dir(server)) == EditorLayer.files) { "the layer on disk differs from memory" }

            val files = EditorLayer.files
            val history = EditorService.history()
            val last = EditorService.lastUndoable()
            try {
                EditorService.stop()
            } finally {
                EditorService.start(server)
            }
            helper.check(EditorLayer.files == files) { "layer after restart: ${EditorLayer.files}" }
            helper.check(probeValue() == 0.15) { "saved entry not live after restart: ${probeValue()}" }
            helper.check(EditorService.history() == history) { "history after restart differs (${EditorService.history().size} vs ${history.size} lines)" }
            helper.check(EditorService.lastUndoable() == last) { "last undoable after restart ${EditorService.lastUndoable()}, was $last" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun handWrittenLayerFilesThatCantLoadAreSkipped(helper: GameTestHelper) {
        // A separate folder laid out like the layer, so the live layer is never touched.
        val dir = EditorLayer.dir(helper.level.server).resolveSibling("ed2_hand_written")
        try {
            deleteTree(dir)
            fun put(path: String, text: String) {
                val file = dir.resolve(path)
                Files.createDirectories(file.parent)
                Files.writeString(file, text)
            }
            val good = JsonParser.parseString("""{"name": "Good"}""")
            put("cbtest/trainer_card/ed2_good.json", good.toString())
            put("cbtest/trainer_card/ed2_bad.json", """{"name": """)
            put("cbtest/no_such_folder/ed2_other.json", """{"name": "Other"}""")
            put("cbtest/ed2_shallow.json", """{"name": "Shallow"}""")
            // An id ending in a dot (Windows would drop it); "con" itself only off Windows, where it's a device name.
            put("cbtest/trainer_card/x..json", """{"name": "Dot"}""")
            if (!System.getProperty("os.name").startsWith("Windows")) put("cbtest/trainer_card/con.json", """{"name": "Con"}""")

            val read = EditorLayer.read(dir)
            val expected = mapOf("trainer_card" to mapOf(parseId("cbtest:ed2_good") to good))
            helper.check(read == expected) { "read ${read.mapValues { it.value.keys }}" }
        } finally {
            deleteTree(dir)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun historyLinesRoundTrip(helper: GameTestHelper) {
        val before = JsonParser.parseString("""{"name": "Before", "values": [1, 2.5, null], "nested": {"a": true}}""")
        val changes = listOf(
            EditorService.Change(1234567890123L, "tester", "undo", "trainer_card", probeId, before, null, "abc", "xyz"),
            EditorService.Change(5L, "other", "save", "remap", parseId("cbtest:a/b/c"), null, before, "def", null),
            EditorService.Change(6L, "other", "save", "remap", parseId("cbtest:old"), before, before, "", null),
        )
        for (c in changes) {
            // Through text, as the history file stores it.
            val back = EditorService.Change.parse(JsonParser.parseString(c.toJson().toString()).asJsonObject)
            helper.check(back == c) { "round trip: $c became $back" }
        }
        helper.succeed()
    }

    // ---- save rules -------------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun savesAreCheckedAgainstTheErrorsThereAreNow(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        val pool = parseId("cbtest:ed2_pool")

        // A pool for one species only, so it doesn't change other rolls while it exists.
        fun poolJson(badEntries: Int) = JsonObject().apply {
            add("selector", JsonParser.parseString("""{"species": ["squirtle"]}"""))
            add("entries", JsonArray().also { a -> repeat(badEntries) { a.add(JsonParser.parseString("""{"effect": "cbtest:ed2_nope", "weight": 1}""")) } })
        }
        try {
            // An existing load error, put in past the checks (as a hand-edited datapack would).
            EditorLayer.write("effect_pool", pool, poolJson(1))
            rebuild(server)
            helper.check(CardDataManager.loadErrors.any { "cbtest:ed2_pool" in it }) { "no load error for the broken pool: ${CardDataManager.loadErrors}" }

            // An unrelated save goes through.
            val ok = EditorService.save("tester", "save", "trainer_card", probeId, probe(0.1))
            helper.check(ok is EditorService.Result.Ok) { "save refused over an unrelated error: $ok" }

            // A second copy of the same error (positions aside) is new: refused.
            val twice = EditorService.save("tester", "save", "effect_pool", pool, poolJson(2))
            helper.check(twice is EditorService.Result.Refused) { "a second copy of an error was saved: $twice" }
            helper.check(EditorLayer.get("effect_pool", pool) == poolJson(1)) { "a refused save changed the pool file" }

            // Not objects, and an unknown folder.
            val history = EditorService.history().size
            for (bad in listOf<JsonElement>(JsonPrimitive(3), JsonArray(), JsonPrimitive("text"))) {
                val r = EditorService.save("tester", "save", "trainer_card", probeId, bad)
                helper.check(r is EditorService.Result.Refused) { "non-object $bad was saved" }
            }
            val folder = EditorService.save("tester", "save", "no_such_folder", probeId, probe(0.1))
            helper.check(folder is EditorService.Result.Refused) { "unknown folder was saved" }
            helper.check(EditorService.history().size == history && probeValue() == 0.1) { "a refused save changed something" }

            // The same JSON again: nothing written, no history line.
            val same = EditorService.save("tester", "save", "trainer_card", probeId, probe(0.1))
            helper.check(same is EditorService.Result.Ok && EditorService.history().size == history) { "an identical save wrote history: $same" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun disablingThenEnablingADatapackEntryLeavesNoLayerFile(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        // A card nothing refers to (disabling shore_master would break the sets that use it).
        val shore = parseId("cbtest:ed2_spare")
        try {
            helper.check(EditorLayer.get("trainer_card", shore) == null) { "shore_master already has a layer file" }
            helper.check(EditorService.setDisabled("tester", "trainer_card", shore, true) is EditorService.Result.Ok) { "disable" }
            helper.check(EditorLayer.get("trainer_card", shore) != null) { "disable wrote no layer file" }
            helper.check(CardDataManager.data.trainerCards[shore] == null) { "disabled card still loaded" }
            helper.check(EditorService.setDisabled("tester", "trainer_card", shore, false) is EditorService.Result.Ok) { "enable" }
            helper.check(EditorLayer.get("trainer_card", shore) == null) { "enable left a layer file: ${EditorLayer.get("trainer_card", shore)}" }
            helper.check(CardDataManager.data.trainerCards[shore] != null) { "card not back after enable" }
            helper.check(!Files.exists(EditorLayer.path(EditorLayer.dir(server), "trainer_card", shore))) { "layer file still on disk" }
        } finally {
            restore(server, snapshot)
        }
        helper.succeed()
    }

    // ---- whole-server card rewrites ---------------------------------------------------------------------------------

    /**
     * Puts a card with [effect] in four places (a binder in the inventory, the ender chest, the personal collection and
     * a set pocket), checks find counts all four, runs [change], then checks all four lost the effect, the binder's other
     * card is the same, and the pocket card still fits its slot. Cleans up everything after.
     */
    private fun everywhere(helper: GameTestHelper, effect: ResourceLocation, change: (MinecraftServer) -> Unit) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        val player = helper.player()
        val collection = CollectionStore.get(server).list(player.uuid, false)
        val stored = card("bulbasaur", effect)
        val store = SetService.store(player)
        try {
            val other = card("ivysaur", parseId("experience"))
            val otherBefore = other.copy()
            val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
            items[BinderMenu.POCKET_START] = card("charmander", effect)
            items[BinderMenu.POCKET_START + 2] = other
            player.inventory.setItem(
                0,
                ItemStack(ModItems.BINDER).also {
                    it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
                    it.set(ModComponents.BINDER_TIER, "netherite")
                },
            )
            player.enderChestInventory.setItem(0, card("pikachu", effect))
            collection += stored
            helper.check(SetService.place(player, card("squirtle", effect), slotted) == slotted) { "the Squirtle card didn't go in its pocket" }
            val version = store.version

            val found = AdminTools.find(server, AdminTools.FindBy.EFFECT, effect)
            helper.check(found == 4) { "find counted $found cards with $effect, expected 4" }

            change(server)

            fun has(s: ItemStack) = s.get(ModComponents.CARD)?.effects?.any { it.effect == effect } == true
            val contents: List<ItemStack> = player.inventory.getItem(0).get(ModComponents.BINDER_CONTENTS)?.let { c -> c.stream().toList() } ?: emptyList()
            val inBinder = contents.getOrNull(BinderMenu.POCKET_START) ?: ItemStack.EMPTY
            val binderCard = inBinder.get(ModComponents.CARD)
            helper.check(binderCard?.species?.path == "charmander" && !has(inBinder)) { "binder card: $binderCard" }
            val otherNow = contents.getOrNull(BinderMenu.POCKET_START + 2) ?: ItemStack.EMPTY
            helper.check(ItemStack.matches(otherNow, otherBefore)) { "the binder's other card changed: ${otherNow.get(ModComponents.CARD)}" }
            helper.check(contents.count { !it.isEmpty } == 2) { "binder now holds ${contents.count { !it.isEmpty }} cards" }
            val ender = player.enderChestInventory.getItem(0)
            helper.check(ender.get(ModComponents.CARD)?.species?.path == "pikachu" && !has(ender)) { "ender chest card: ${ender.get(ModComponents.CARD)}" }
            helper.check(collection.any { it === stored } && !has(stored)) { "collection card: ${stored.get(ModComponents.CARD)}" }

            val pocket = store.pockets[slotted]?.get(0)
            helper.check(pocket != null && !has(pocket)) { "pocket card: ${pocket?.get(ModComponents.CARD)}" }
            helper.check(store.version > version) { "set store version didn't go up ($version, now ${store.version})" }
            val set = SetRegistry.get(slotted)
            val data = pocket?.get(ModComponents.CARD)
            helper.check(set != null && data != null && SetRules.fits(set, set.slots[0], data)) { "pocket card no longer fits: $data" }
            helper.check(store.returns.isEmpty()) { "cards sent back: ${store.returns}" }
            helper.check(AdminTools.find(server, AdminTools.FindBy.EFFECT, effect) == 0) { "cards with $effect left" }
        } finally {
            player.inventory.clearContent()
            player.enderChestInventory.clearContent()
            collection.removeIf { it === stored }
            store.pockets.remove(slotted)
            store.claimed.remove(slotted)
            store.returns.clear()
            SetStore.get(server).changed(store)
            restore(server, snapshot)
        }
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun retiringAnEffectRewritesEveryReachableCard(helper: GameTestHelper) {
        // Not defined anywhere, so it can be retired straight away.
        val effect = parseId("cbtest:ed2_gone_retire")
        everywhere(helper, effect) {
            val r = EditorService.retire("tester", "effects", effect, null)
            helper.check(r is EditorService.Result.Ok && r.changedCards >= 4) { "retire: $r" }
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun rerollingAnEffectRewritesEveryReachableCard(helper: GameTestHelper) {
        val effect = parseId("cbtest:ed2_gone_reroll")
        everywhere(helper, effect) { server ->
            val source = server.createCommandSourceStack().withPermission(4).withSuppressedOutput()
            val n = server.commands.dispatcher.execute("cobbleboosters reroll effect $effect confirm", source)
            helper.check(n == 4) { "rerolled $n cards, expected 4" }
        }
        helper.succeed()
    }

    // ---- draft preview ----------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun draftPreviewsAndSelectorCountsSaveNothing(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        val config = ModConfig.current.editor
        val level = config.permissionLevel
        val id = parseId("cbtest:ed2_preview")
        try {
            val data = CardDataManager.data
            val raw = CardDataManager.currentRaw
            val files = EditorLayer.files
            val history = EditorService.history().size
            fun unchanged(what: String) {
                helper.check(CardDataManager.data === data && CardDataManager.currentRaw === raw) { "$what changed the live data" }
                helper.check(EditorLayer.files === files) { "$what wrote the layer" }
                helper.check(EditorService.history().size == history) { "$what wrote history" }
            }

            val built = EditorService.preview("trainer_card", id, probe(0.25))
            helper.check(built?.set?.trainerCards?.get(id)?.effects?.singleOrNull()?.value == 0.25) { "preview data: ${built?.set?.trainerCards?.get(id)}" }
            helper.check(probeValue(id) == null) { "the draft is live" }
            unchanged("preview")

            helper.check(EditorService.preview("no_such_folder", id, probe(0.25)) == null) { "preview of an unknown folder" }
            helper.check(EditorService.preview("trainer_card", ResourceLocation.parse("cbtest:a/../b"), probe(0.25)) == null) { "preview of an unsafe id" }
            helper.check(EditorService.preview("trainer_card", id, JsonArray()) == null) { "preview of a non-object" }
            unchanged("bad previews")

            // Through the screen's packets, as a player allowed to edit (level 0 lets the mock player in).
            config.permissionLevel = 0
            val player = helper.player()
            EditorNet.handle(player, EditorRequestPayload("preview", "trainer_card", id.toString(), "t1\n" + probe(0.25)))
            unchanged("a preview packet")
            EditorNet.handle(player, EditorRequestPayload("selector", "", "", "t2\n{\"type\": \"water\"}"))
            unchanged("a selector count packet")
            helper.check(probeValue(id) == null) { "the draft is live after the packets" }
        } finally {
            config.permissionLevel = level
            restore(server, snapshot)
        }
        helper.succeed()
    }

    // ---- export -----------------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun exportsHoldTheLayerAsTheLoaderReadsIt(helper: GameTestHelper) {
        val server = helper.level.server
        val snapshot = EditorLayer.files
        val nested = parseId("cbtest:ed2/nested/probe")
        val remapId = parseId("cbtest:ed2_remap")
        val remap = JsonParser.parseString("""{"effects": {"cbtest:ed2_none": null}}""")
        var zip: Path? = null
        var dir: Path? = null
        try {
            helper.check(EditorService.save("tester", "save", "trainer_card", nested, probe(0.1)) is EditorService.Result.Ok) { "nested save" }
            helper.check(EditorService.save("tester", "save", "remap", remapId, remap) is EditorService.Result.Ok) { "remap save" }
            zip = EditorService.export()
            dir = EditorService.export(folder = true)
            helper.check(zip != null && dir != null) { "export: $zip, $dir" }

            // The zip and the folder hold the same files, byte for byte.
            val inZip = ZipFile(zip!!.toFile()).use { z ->
                z.entries().asSequence().filter { !it.isDirectory }.associate { it.name to z.getInputStream(it).readBytes().toString(Charsets.UTF_8) }
            }
            val root = dir!!
            val inFolder = Files.walk(root).use { paths -> paths.filter { Files.isRegularFile(it) }.toList() }
                .associate { root.relativize(it).toString().replace('\\', '/') to Files.readString(it) }
            helper.check(inZip == inFolder) { "zip ${inZip.keys.sorted()} vs folder ${inFolder.keys.sorted()}" }
            val nestedPath = "data/cbtest/cobbleboosters/trainer_card/ed2/nested/probe.json"
            helper.check(nestedPath in inFolder) { "nested id missing: ${inFolder.keys.sorted()}" }
            val remapText = inFolder["data/cbtest/cobbleboosters/remap/ed2_remap.json"]
            helper.check(remapText != null && "\"cbtest:ed2_none\": null" in remapText) { "remap null lost: $remapText" }

            // Read back the way the loader reads datapacks: the same ids and JSON as the layer.
            val pack = PathPackResources(PackLocationInfo("ed2_export", Component.literal("ed2"), PackSource.DEFAULT, Optional.empty()), root)
            val loaded = MultiPackResourceManager(PackType.SERVER_DATA, listOf(pack)).use { manager ->
                CardDataManager.FOLDERS.associateWith { folder ->
                    val converter = FileToIdConverter.json("${CobbleBoosters.MOD_ID}/$folder")
                    converter.listMatchingResources(manager).map { (file, resource) ->
                        converter.fileToId(file) to resource.openAsReader().use { JsonParser.parseReader(it) }
                    }.toMap()
                }.filterValues { it.isNotEmpty() }
            }
            helper.check(loaded == EditorLayer.files) {
                "loader read ${loaded.mapValues { it.value.keys }}, layer ${EditorLayer.files.mapValues { it.value.keys }}"
            }
            val back = loaded["remap"]?.get(remapId)?.asJsonObject?.getAsJsonObject("effects")
            helper.check(back != null && back.has("cbtest:ed2_none") && back.get("cbtest:ed2_none").isJsonNull) { "remap null after loading: $back" }
        } finally {
            zip?.let(Files::deleteIfExists)
            deleteTree(dir)
            restore(server, snapshot)
        }
        helper.succeed()
    }
}
