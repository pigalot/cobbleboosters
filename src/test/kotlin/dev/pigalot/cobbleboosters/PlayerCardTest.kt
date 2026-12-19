package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Trainer cards about a player: whose skin is the art, and how. */
class PlayerCardTest {
    private val rarities = setOf(parseId("common"))

    private fun card(json: String) = TrainerCardDefinition.parse(parseId("test"), JsonParser.parseString(json).asJsonObject, rarities, emptySet())

    @Test
    fun `a player by name or UUID, as a figure or a head`() {
        val figure = card("""{"name": "Pigalot", "player": "pigalot"}""")
        assertEquals("pigalot", figure.player)
        assertFalse(figure.playerHead)
        val head = card("""{"player": "853c80ef-3c37-49fd-aa49-938b674adae6", "player_art": "head"}""")
        assertEquals("853c80ef-3c37-49fd-aa49-938b674adae6", head.player)
        assertTrue(head.playerHead)
        assertNull(card("""{"name": "Plain"}""").player)
    }

    @Test
    fun `a player card can drop when its player is beaten`() {
        assertEquals(TrainerCardDefinition.DefeatDrop(0.25, 60), card("""{"player": "pigalot", "defeat_drop": 0.25}""").defeatDrop)
        assertEquals(
            TrainerCardDefinition.DefeatDrop(1.0, 5),
            card("""{"player": "pigalot", "defeat_drop": {"chance": 1, "cooldown_minutes": 5}}""").defeatDrop
        )
        assertNull(card("""{"player": "pigalot"}""").defeatDrop)
        assertThrows(IllegalArgumentException::class.java) { card("""{"defeat_drop": 0.5}""") }
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "pigalot", "defeat_drop": 2}""") }
        // Mistakes are named rather than half-read: no chance, not a number, a broken cooldown.
        for (bad in listOf(
            """{"cooldown_minutes": 5}""",
            """{"chance": null}""",
            """{"chance": [0.5]}""",
            "\"0.5\"",
            "[0.5]",
            """{"chance": 0.5, "cooldown_minutes": 1.5}""",
            """{"chance": 0.5, "cooldown_minutes": 1e12}""",
        )) {
            assertThrows(IllegalArgumentException::class.java, { card("""{"player": "pigalot", "defeat_drop": $bad}""") }, bad)
        }
    }

    @Test
    fun `bad names and art are errors`() {
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "not a name!"}""") }
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "averyveryverylongname"}""") }
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "pigalot", "player_art": "legs"}""") }
    }

    @Test
    fun `flavour text and team badges parse`() {
        val badge = card("""{"team_badge": true, "flavor": ["One line", "Two"]}""")
        assertEquals(listOf("One line", "Two"), badge.flavor)
        assertTrue(badge.teamBadge)
        assertEquals("Team Badge", badge.category)
        val plain = card("""{"flavor": "Just one", "category": "Supporter"}""")
        assertEquals(listOf("Just one"), plain.flavor)
        assertFalse(plain.teamBadge)
        assertEquals("Supporter", plain.category)
    }
}
