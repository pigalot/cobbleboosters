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
        val head = card("""{"player": "069a79f4-44e9-4726-a5be-fca90e38aaf5", "player_art": "head"}""")
        assertEquals("069a79f4-44e9-4726-a5be-fca90e38aaf5", head.player)
        assertTrue(head.playerHead)
        assertNull(card("""{"name": "Plain"}""").player)
    }

    @Test
    fun `bad names and art are errors`() {
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "not a name!"}""") }
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "averyveryverylongname"}""") }
        assertThrows(IllegalArgumentException::class.java) { card("""{"player": "pigalot", "player_art": "legs"}""") }
    }
}
