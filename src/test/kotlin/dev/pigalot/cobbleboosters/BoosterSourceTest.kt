package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.BoosterSource
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Booster sources: which loot tables they cover and which boosters they give. */
class BoosterSourceTest {
    private val boosters = setOf("standard", "generation_1", "generation_2", "type_fire").map(::parseId).toSet()

    private fun source(json: String) = BoosterSource.parse(parseId("test"), JsonParser.parseString(json).asJsonObject, boosters)

    @Test
    fun `table patterns match ids, with exclusions`() {
        val s = source("""{"tables": ["*:chests/*"], "exclude": ["minecraft:chests/spawn_bonus_chest"], "chance": 0.02, "boosters": {"standard": 1}}""")
        assertTrue(s.matchesTable(ResourceLocation.parse("minecraft:chests/simple_dungeon")))
        assertTrue(s.matchesTable(ResourceLocation.parse("somemod:chests/tower/top")))
        assertFalse(s.matchesTable(ResourceLocation.parse("minecraft:chests/spawn_bonus_chest")))
        assertFalse(s.matchesTable(ResourceLocation.parse("minecraft:entities/zombie")))
    }

    @Test
    fun `booster patterns expand to every match`() {
        val s = source("""{"tables": ["minecraft:chests/*"], "chance": 1, "boosters": {"standard": 10, "generation_*": 3}}""")
        assertEquals(mapOf(parseId("standard") to 10, parseId("generation_1") to 3, parseId("generation_2") to 3), s.boosters)
    }

    @Test
    fun `typos are errors`() {
        assertThrows(IllegalArgumentException::class.java) { source("""{"tables": ["x"], "chance": 1, "boosters": {"standrd": 1}}""") }
        assertThrows(IllegalArgumentException::class.java) { source("""{"tables": ["x"], "chance": 1, "boosters": {"gen_*": 1}}""") }
        assertThrows(IllegalArgumentException::class.java) { source("""{"trigger": "npc_win", "chance": 1, "boosters": {"standard": 1}}""") }
        assertThrows(IllegalArgumentException::class.java) { source("""{"chance": 1, "boosters": {"standard": 1}}""") }
        assertThrows(IllegalArgumentException::class.java) { source("""{"tables": ["x"], "chance": 2, "boosters": {"standard": 1}}""") }
    }
}
