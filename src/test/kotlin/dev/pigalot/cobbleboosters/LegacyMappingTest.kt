package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.LegacyMapping
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LegacyMappingTest {
    private fun build(json: String, errors: MutableList<String> = mutableListOf()) =
        LegacyMapping.build(mapOf(parseId("test") to JsonParser.parseString(json).asJsonObject), emptySet(), emptySet(), emptySet(), errors)

    @Test
    fun `unmapped items are kept unless the data says otherwise`() {
        assertEquals(null, build("{}").unmappedDust)
        assertEquals(null, build("""{"unmapped_items": {"action": "keep"}}""").unmappedDust)
        assertEquals(0, build("""{"unmapped_items": {"action": "remove"}}""").unmappedDust)
        assertEquals(5, build("""{"unmapped_items": {"action": "dust", "dust": 5}}""").unmappedDust)
        val errors = mutableListOf<String>()
        assertEquals(null, build("""{"unmapped_items": {"action": "burn"}}""", errors).unmappedDust)
        assertTrue(errors.single().contains("unmapped_items.action"), errors.toString())
    }

    @Test
    fun `an item can be removed`() {
        val mapping = build("""{"items": {"cobblemon-cards:champion_ribbon": {"remove": true}}}""")
        assertEquals(LegacyMapping.Target.Remove, mapping.items[parseId("cobblemon-cards:champion_ribbon")])
    }

    @Test
    fun `blocks and custom card settings parse`() {
        val mapping = build("""{"unmapped_custom_cards": "keep", "blocks": {"cobblemon-cards:card_cabinet": "cobbleboosters:card_cabinet"}}""")
        assertEquals(false, mapping.customCardsToDust)
        assertEquals(parseId("cobbleboosters:card_cabinet"), mapping.blocks[parseId("cobblemon-cards:card_cabinet")])
    }
}
