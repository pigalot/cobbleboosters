package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.Remap
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Remap files: retired ids and what they became. */
class RemapTest {
    private val effects = setOf("luck", "card_drop_luck", "new_perk").map(::parseId).toSet()
    private val boosters = setOf("standard").map(::parseId).toSet()

    private fun build(vararg files: String, errors: MutableList<String> = mutableListOf()) = Remap.build(
        files.withIndex().associate { (i, s) -> parseId("file$i") to JsonParser.parseString(s).asJsonObject },
        effects,
        setOf(parseId("new_trainer")),
        boosters,
        errors,
    )

    @Test
    fun `ids follow chains, null takes an effect off, unknown ids stay`() {
        val r = build("""{"effects": {"a": "b", "b": "luck", "gone": null}, "cards": {"old_trainer": "new_trainer"}, "boosters": {"old": "standard"}}""")
        assertEquals(parseId("luck"), r.effect(parseId("a")))
        assertNull(r.effect(parseId("gone")))
        assertEquals(parseId("other"), r.effect(parseId("other")))
        assertEquals(parseId("new_trainer"), r.card(parseId("old_trainer")))
        assertEquals(parseId("standard"), r.booster(parseId("old")))
        assertEquals(parseId("nope"), r.booster(parseId("nope")))
    }

    @Test
    fun `later files win, loops stop, bad targets are errors`() {
        val errors = mutableListOf<String>()
        val r = build(
            """{"effects": {"x": "luck", "loop1": "loop2", "loop2": "loop1"}}""",
            """{"effects": {"x": "card_drop_luck", "typo": "lukc"}, "boosters": {"b": "nope"}, "cards": {"c": "nope"}}""",
            errors = errors,
        )
        assertEquals(parseId("card_drop_luck"), r.effect(parseId("x")))
        // A loop is dropped: both its ids stay as they are.
        assertEquals(parseId("loop1"), r.effect(parseId("loop1")))
        assertEquals(parseId("loop2"), r.effect(parseId("loop2")))
        assertEquals(5, errors.size, errors.toString())
        assertEquals(parseId("typo"), r.effect(parseId("typo")))
    }
}
