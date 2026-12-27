package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetFill
import dev.pigalot.cobbleboosters.set.SetProgress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Set progress: levels, the rarity score, set gates. */
class SetsStep3Test {
    private fun json(s: String) = JsonParser.parseString(s)

    private val common = parseId("common")
    private val ultra = parseId("ultra")

    private fun data(levels: String = """[{"id":"half","count":0.5},{"id":"species","count":"all_species"},{"id":"complete"}]""") = CardDataSet.build(
        rarityJson = mapOf(
            common to json("""{"order":0,"weight":100,"set_weight":1}"""),
            ultra to json("""{"order":5,"weight":1,"set_weight":3}"""),
        ),
        effectJson = mapOf(parseId("swim") to json("""{"type":"cobbleboosters:experience","value":0.3,"set":"water"}""")),
        poolJson = emptyMap(),
        ruleJson = emptyMap(),
        setJson = mapOf(
            parseId("water") to json(
                """{"slots":[{"species":"squirtle"},{"species":"psyduck"},{"species":"lapras"},{"species":"lapras","rarity":"ultra"}],"levels":$levels}""",
            ),
        ),
    )

    private fun set(d: CardDataSet) = d.sets.getValue(parseId("water")).let { ResolvedSet(it, it.slots) }

    private fun fill(vararg slots: Pair<Int, ResourceLocationOrNull>) = SetFill(slots.toMap())

    @Test
    fun `fractions round up, all_species needs each species once, complete needs every slot`() {
        val d = data()
        val s = set(d)
        val (half, species, complete) = s.def.levels
        assertEquals(2, SetProgress.needed(s, half))
        assertFalse(SetProgress.reached(s, half, fill(0 to common)))
        assertTrue(SetProgress.reached(s, half, fill(0 to common, 1 to common)))
        // Three species: Lapras in either slot counts.
        assertTrue(SetProgress.reached(s, species, fill(0 to common, 1 to common, 3 to ultra)))
        assertFalse(SetProgress.reached(s, complete, fill(0 to common, 1 to common, 3 to ultra)))
        assertEquals(listOf("half", "species"), SetProgress.levelsReached(s, fill(0 to common, 1 to common, 2 to common)))
    }

    @Test
    fun `a set of commons scores less than a set of the best rarity`() {
        val d = data()
        val s = set(d)
        // Slots 0-2 take any rarity (best: the top rarity, weight 3); slot 3 only Ultra.
        val commons = SetProgress.score(s, fill(0 to common, 1 to common, 2 to common, 3 to ultra), d)
        assertEquals((3 + 3) / 12.0, commons, 1e-9)
        val best = SetProgress.score(s, fill(0 to ultra, 1 to ultra, 2 to ultra, 3 to ultra), d)
        assertEquals(1.0, best, 1e-9)
        assertEquals(0.0, SetProgress.score(s, SetFill.EMPTY, d), 1e-9)
    }

    @Test
    fun `a gate is off until its level, then follows its scale`() {
        val d = data()
        val s = set(d)
        val full = fill(0 to common, 1 to common, 2 to common, 3 to ultra)
        val gate = d.effects.getValue(parseId("swim")).setGate!!
        assertEquals(SetGate(parseId("water"), null, GateScale.RARITY), gate)
        assertEquals(0.0, SetProgress.multiplier(gate, s, fill(0 to common), d))
        assertEquals(0.5, SetProgress.multiplier(gate, s, full, d), 1e-9)
        assertEquals(1.0, SetProgress.multiplier(gate.copy(scale = GateScale.NONE), s, full, d))
        val fromHalf = SetGate(parseId("water"), "half", GateScale.COMPLETION)
        assertEquals(0.5, SetProgress.multiplier(fromHalf, s, fill(0 to common, 1 to common), d))
        assertEquals(0.0, SetProgress.multiplier(gate, null, full, d), "a missing set must switch the effect off")
    }

    @Test
    fun `an effect gated on an unknown set is reported`() {
        val errors = mutableListOf<String>()
        CardDataSet.build(
            rarityJson = mapOf(common to json("""{"order":0,"weight":1}""")),
            effectJson = mapOf(parseId("swim") to json("""{"type":"cobbleboosters:experience","value":0.3,"set":{"id":"nope","scale":"none"}}""")),
            poolJson = emptyMap(),
            ruleJson = emptyMap(),
            errors = errors,
        )
        assertTrue(errors.any { "unknown set" in it }, "$errors")
    }
}

private typealias ResourceLocationOrNull = net.minecraft.resources.ResourceLocation?
