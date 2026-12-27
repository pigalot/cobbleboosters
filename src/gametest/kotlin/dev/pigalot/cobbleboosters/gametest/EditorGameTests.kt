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
            helper.check(EditorService.undo("tester", last) is EditorService.Result.Ok) { "undo" }
            helper.check(probe()?.effects?.singleOrNull()?.value == 0.2) { "after undo: ${probe()?.effects}" }

            val zip = EditorService.export()
            helper.check(zip != null && Files.size(zip) > 0) { "export: $zip" }
            zip?.let(Files::deleteIfExists)
        } finally {
            EditorService.save("tester", "clear", folder, id, null)
        }
        helper.check(probe() == null && EditorLayer.get(folder, id) == null) { "clear left the probe behind" }
        helper.succeed()
    }
}
