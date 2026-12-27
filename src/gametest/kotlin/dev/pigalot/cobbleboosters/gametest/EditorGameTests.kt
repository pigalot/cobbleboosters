package dev.pigalot.cobbleboosters.gametest

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.editor.EditorLayer
import dev.pigalot.cobbleboosters.editor.EditorService
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import java.nio.file.Files

/** The data editor's server side: live saves, checks, conflicts, disable, history and undo, export. */
class EditorGameTests : FabricGameTest {
    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun editorSavesLiveChecksConflictsAndUndoes(helper: GameTestHelper) {
        val id = parseId("cbtest:editor_probe")
        val folder = "trainer_card"
        fun probe() = CardDataManager.data.trainerCards[id]
        // Other game tests hold cards with chosen values (data values are off in game tests), so saves here mustn't
        // rewrite their cards: values stay off, and the held card's refresh is checked on its own below.
        try {
            helper.check(probe() == null) { "probe card already exists" }
            val first = JsonParser.parseString("""{"name": "Probe", "rarity": "common", "weight": 0, "effects": [{"effect": "experience", "value": 0.1}]}""")
            val saved = EditorService.save("tester", "save", folder, id, first)
            helper.check(saved is EditorService.Result.Ok) { "first save: $saved" }
            helper.check(probe()?.effects?.singleOrNull()?.value == 0.1) { "live data after save: ${probe()?.effects}" }
            helper.check(EditorLayer.get(folder, id) != null) { "no layer file" }
            @Suppress("DEPRECATION")
            val player = helper.makeMockServerPlayerInLevel()
            player.inventory.clearContent()
            player.inventory.setItem(0, dev.pigalot.cobbleboosters.card.TrainerCardItem.create(id, dev.pigalot.cobbleboosters.card.CustomCardKind.TRAINER)!!)
            fun held() = player.inventory.getItem(0).get(dev.pigalot.cobbleboosters.registry.ModComponents.TRAINER_CARD)?.effects?.singleOrNull()?.value

            // The loader's own checks: an unknown effect is refused and nothing changes.
            val bad = JsonParser.parseString("""{"name": "Probe", "effects": [{"effect": "no_such_effect", "value": 1}]}""")
            val refused = EditorService.save("tester", "save", folder, id, bad)
            helper.check(refused is EditorService.Result.Refused) { "bad save went through: $refused" }
            helper.check(probe()?.effects?.singleOrNull()?.value == 0.1) { "a refused save changed the data" }

            // A save based on an old read is refused.
            val stale = EditorService.fingerprint(first)
            val second = JsonParser.parseString("""{"name": "Probe", "rarity": "common", "weight": 0, "effects": [{"effect": "experience", "value": 0.2}]}""")
            helper.check(EditorService.save("tester", "save", folder, id, second, stale) is EditorService.Result.Ok) { "save with a current fingerprint" }
            dev.pigalot.cobbleboosters.card.CardValues.enabled = true
            try {
                helper.check(dev.pigalot.cobbleboosters.editor.CardWalker.refreshOne(player.inventory.getItem(0))) { "refresh didn't change the card" }
            } finally {
                dev.pigalot.cobbleboosters.card.CardValues.enabled = false
            }
            helper.check(held() == 0.2) { "a held card wasn't updated: ${held()}" }
            val third = JsonParser.parseString("""{"name": "Probe", "rarity": "common", "weight": 0, "effects": [{"effect": "experience", "value": 0.3}]}""")
            val conflict = EditorService.save("other", "save", folder, id, third, stale)
            helper.check(conflict is EditorService.Result.Refused && conflict.reasons.single().contains("tester")) { "stale save: $conflict" }

            // Disable, then undo it.
            helper.check(EditorService.setDisabled("tester", folder, id, true) is EditorService.Result.Ok) { "disable" }
            helper.check(probe() == null) { "disabled card still loaded" }
            val last = EditorService.history().last()
            helper.check(last.action == "disable" && last.who == "tester") { "history: $last" }
            helper.check(EditorService.lastUndoable() == last.batch) { "last undoable: ${EditorService.lastUndoable()} vs ${last.batch}" }
            helper.check(EditorService.undo("tester", last.batch) is EditorService.Result.Ok) { "undo" }
            helper.check(probe()?.effects?.singleOrNull()?.value == 0.2) { "after undo: ${probe()?.effects}" }
            // The next undo goes further back (not undoing the undo): the 0.2 save.
            helper.check(EditorService.lastUndoable() != last.batch && EditorService.history().last().undoes == last.batch) { "undo chain" }

            // Ids that would leave the editor folder are refused.
            for (bad in listOf("minecraft:../../../ops", "cbtest:a/../../b", "cbtest:con")) {
                val r = EditorService.save("tester", "save", folder, net.minecraft.resources.ResourceLocation.parse(bad), first)
                helper.check(r is EditorService.Result.Refused) { "unsafe id $bad was saved" }
            }

            // A new entry (fingerprint "none") is refused when the id exists by now; a save without an id can't be undone.
            val existing = EditorService.save("tester", "save", folder, id, first, "none")
            helper.check(existing is EditorService.Result.Refused) { "a new entry replaced an existing one" }
            helper.check(EditorService.undo("tester", "") is EditorService.Result.Refused) { "empty save id was undone" }

            val zip = EditorService.export()
            helper.check(zip != null && Files.size(zip) > 0) { "export: $zip" }
            zip?.let(Files::deleteIfExists)
            // As a folder: the entry's file in datapack layout, and pack.mcmeta.
            val dir = EditorService.export(folder = true)
            try {
                helper.check(dir != null && Files.exists(dir.resolve("pack.mcmeta"))) { "folder export: $dir" }
                helper.check(dir != null && Files.exists(dir.resolve("data/cbtest/cobbleboosters/$folder/${id.path}.json"))) {
                    "folder export missing the entry"
                }
            } finally {
                dir?.let { d -> Files.walk(d).sorted(Comparator.reverseOrder()).forEach(Files::delete) }
            }
        } finally {
            EditorService.save("tester", "clear", folder, id, null)
        }
        helper.check(probe() == null && EditorLayer.get(folder, id) == null) { "clear left the probe behind" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun editorCommandsParse(helper: GameTestHelper) {
        val server = helper.level.server
        val source = server.createCommandSourceStack().withPermission(4)
        val commands = listOf(
            "cobbleboosters editor list trainer_card",
            "cobbleboosters editor get trainer_card cbtest:shore_master",
            "cobbleboosters editor set trainer_card cbtest:x {\"name\": \"X\", \"effects\": []}",
            "cobbleboosters editor disable set cbtest:slotted",
            "cobbleboosters editor enable set cbtest:slotted",
            "cobbleboosters editor clear set cbtest:slotted",
            "cobbleboosters editor clear all",
            "cobbleboosters editor history 5",
            "cobbleboosters editor undo abc force",
            "cobbleboosters editor export",
            "cobbleboosters editor export folder",
            "cobbleboosters find effect cobbleboosters:experience",
            "cobbleboosters cards refresh",
            "cobbleboosters test_booster cobbleboosters:standard 10",
            "cobbleboosters reroll held confirm",
            "cobbleboosters reroll effect cobbleboosters:experience confirm",
            "cobbleboosters editor retire effect cbtest:old none confirm",
            "cobbleboosters editor retire card cbtest:old cbtest:new",
            "cobbleboosters sets complete @s cbtest:slotted",
        )
        for (cmd in commands) {
            val parse = server.commands.dispatcher.parse(cmd, source)
            helper.check(parse.exceptions.isEmpty() && !parse.reader.canRead() && parse.context.command != null) {
                "doesn't parse to a command: $cmd (${parse.exceptions.values.firstOrNull()?.message})"
            }
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun retireWritesTheRemap(helper: GameTestHelper) {
        val id = EditorService.RETIRE_ID
        try {
            val r = EditorService.retire("tester", "effects", net.minecraft.resources.ResourceLocation.parse("cbtest:old_effect"), null)
            helper.check(r is EditorService.Result.Ok) { "retire: $r" }
            val r2 = EditorService.retire(
                "tester",
                "cards",
                net.minecraft.resources.ResourceLocation.parse("cbtest:old_card"),
                net.minecraft.resources.ResourceLocation.parse("cbtest:shore_master"),
            )
            helper.check(r2 is EditorService.Result.Ok) { "retire card: $r2" }
            val remap = dev.pigalot.cobbleboosters.data.CardDataManager.data.remap
            helper.check(remap.effect(net.minecraft.resources.ResourceLocation.parse("cbtest:old_effect")) == null) { "effect not retired: ${remap.effects}" }
            helper.check(remap.card(net.minecraft.resources.ResourceLocation.parse("cbtest:old_card")).toString() == "cbtest:shore_master") {
                "card: ${remap.cards}"
            }
            // The null (taken off) is kept in the file, so it survives a restart.
            val dir = EditorLayer.dir(helper.level.server)
            val text = java.nio.file.Files.readString(EditorLayer.path(dir, "remap", id))
            helper.check("\"cbtest:old_effect\": null" in text) { "file: $text" }
            helper.check(EditorService.retire("tester", "boosters", id, null) is EditorService.Result.Refused) { "booster retired to nothing" }
            // Still defined: refused (it would keep being rolled); an unknown replacement too; a card can't be taken off.
            helper.check(
                EditorService.retire(
                    "tester",
                    "effects",
                    net.minecraft.resources.ResourceLocation.parse("cobbleboosters:experience"),
                    null
                ) is EditorService.Result.Refused,
            ) { "a live effect was retired" }
            helper.check(
                EditorService.retire(
                    "tester",
                    "cards",
                    net.minecraft.resources.ResourceLocation.parse("cbtest:gone"),
                    net.minecraft.resources.ResourceLocation.parse("cbtest:no_such_card"),
                ) is EditorService.Result.Refused,
            ) { "retired to an unknown card" }
            helper.check(
                EditorService.retire("tester", "cards", net.minecraft.resources.ResourceLocation.parse("cbtest:gone"), null) is EditorService.Result.Refused
            ) {
                "card taken off"
            }
        } finally {
            EditorService.save("tester", "clear", "remap", id, null)
        }
        helper.succeed()
    }
}
