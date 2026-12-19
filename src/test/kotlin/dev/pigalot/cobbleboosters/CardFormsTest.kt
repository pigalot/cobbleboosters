package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CardFormsTest {
    private val json = JsonParser.parseString(
        """{ "mega": { "forms": ["mega", "Mega-X"], "chance": 0.16, "min_rarity": "rare", "effect_multiplier": 1.2, "requires": "mega_showdown" } }""",
    ).asJsonObject

    @Test
    fun `a group needing a missing mod rolls nothing but keeps its multiplier`() {
        val errors = mutableListOf<String>()
        val without = CardForms.parse(json, setOf(parseId("rare")), errors) { false }.single()
        val with = CardForms.parse(json, setOf(parseId("rare")), errors) { it == "mega_showdown" }.single()
        assertEquals(emptyList<String>(), errors)
        assertEquals(0.0, without.chance)
        assertEquals(1.2, without.effectMultiplier)
        assertEquals(setOf("mega", "megax"), without.forms)
        assertEquals(0.16, with.chance)
    }

    @Test
    fun `a gated group is still checked`() {
        val errors = mutableListOf<String>()
        CardForms.parse(json, emptySet(), errors) { false }
        assertEquals(1, errors.size, "an unknown min_rarity should be reported even without the mod: $errors")
    }
}
