package dev.pigalot.cobbleboosters

import dev.pigalot.cobbleboosters.data.located
import dev.pigalot.cobbleboosters.data.withoutPositions
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class LocatedTest {
    @Test
    fun `an error in a list item says which, 1-based`() {
        val e = assertThrows(IllegalArgumentException::class.java) { located("slot", 2) { require(false) { "unknown rarity x" } } }
        assertEquals("slot 3: unknown rarity x", e.message)
    }

    @Test
    fun `a bad id is located too`() {
        val e = assertThrows(IllegalArgumentException::class.java) { located("effect", 0) { ResourceLocation.parse("Bad Id") } }
        assertEquals(true, e.message!!.startsWith("effect 1: "))
    }

    @Test
    fun `positions aside, a renumbered error is the same`() {
        assertEquals(withoutPositions("booster a: slot 3: unknown rarity x"), withoutPositions("booster a: slot 4: unknown rarity x"))
        assertEquals("effect_pool p: unknown effect y", withoutPositions("effect_pool p: entry 2: unknown effect y"))
    }
}
