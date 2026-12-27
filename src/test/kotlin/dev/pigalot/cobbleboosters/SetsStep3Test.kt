package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetFill
import dev.pigalot.cobbleboosters.set.SetProgress
import dev.pigalot.cobbleboosters.set.SetRules
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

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

    private val rare = parseId("rare")

    private fun rarities() = CardDataSet.build(
        rarityJson = mapOf(
            common to json("""{"order":0,"weight":90}"""),
            rare to json("""{"order":2,"weight":10}"""),
            ultra to json("""{"order":5,"weight":0}"""),
        ),
        effectJson = emptyMap(),
        poolJson = emptyMap(),
        ruleJson = emptyMap(),
        setJson = mapOf(parseId("s") to json("""{"slots":[{"species":"squirtle"},{"species":"lapras","rarity":["rare","ultra"]}]}""")),
    )

    @Test
    fun `a set booster slot with nothing rolled picks by rarity weight, not always the lowest`() {
        val d = rarities()
        val slot = d.sets.getValue(parseId("s")).slots[0]
        val random = Random(1)
        val picks = (1..2000).map { SetRules.slotRarity(slot, null, d, random = random) }
        val rares = picks.count { it == rare }
        assertTrue(rares in 100..350, "about 10% rare, got $rares")
        assertTrue(picks.none { it == ultra }, "weight 0 is never rolled")
    }

    @Test
    fun `a rolled rarity the slot can't have goes to the nearest below, and max_rarity and species limits hold`() {
        val d = rarities()
        val lapras = d.sets.getValue(parseId("s")).slots[1]
        assertEquals(rare, SetRules.slotRarity(lapras, ultra, d, maxRarity = rare))
        // Nothing below Rare in the slot: the lowest option above.
        assertEquals(rare, SetRules.slotRarity(lapras, common, d))
        val squirtle = d.sets.getValue(parseId("s")).slots[0]
        assertEquals(common, SetRules.slotRarity(squirtle, ultra, d, speciesAllows = setOf(common)))
        assertNull(SetRules.slotRarity(lapras, rare, d, speciesAllows = setOf(common)), "no rarity both allow")
    }

    @Test
    fun `a set with no slots reaches no level and gates nothing`() {
        val d = data()
        val empty = ResolvedSet(d.sets.getValue(parseId("water")), emptyList())
        empty.def.levels.forEach { assertFalse(SetProgress.reached(empty, it, SetFill.EMPTY), it.id) }
        assertEquals(0.0, SetProgress.multiplier(SetGate(empty.id, null, GateScale.NONE), empty, SetFill.EMPTY, d))
    }

    @Test
    fun `slot keys stay the same when slots move, and repeats get numbered`() {
        val d = data()
        val slots = d.sets.getValue(parseId("water")).slots
        val keys = SetRules.slotKeys(slots)
        assertEquals(keys.toSet().size, keys.size)
        val moved = SetRules.slotKeys(listOf(slots[2], slots[0], slots[3], slots[1]))
        assertEquals(setOf(keys[0], keys[1], keys[2], keys[3]), moved.toSet())
        assertEquals(keys[2], moved[0])
        val twice = SetRules.slotKeys(listOf(slots[0], slots[0]))
        assertTrue(twice[1].endsWith("#2"), twice.toString())
    }

    @Test
    fun `an unknown gate level is reported, and a level with a reward needs an id`() {
        val errors = mutableListOf<String>()
        CardDataSet.build(
            rarityJson = mapOf(common to json("""{"order":0,"weight":1}""")),
            effectJson = mapOf(parseId("swim") to json("""{"type":"cobbleboosters:experience","value":0.3,"set":{"id":"s","from":"nope"}}""")),
            poolJson = emptyMap(),
            ruleJson = emptyMap(),
            setJson = mapOf(
                parseId("s") to json("""{"slots":[{"species":"squirtle"}]}"""),
                parseId("t") to json("""{"slots":[{"species":"squirtle"}],"levels":[{"count":1,"reward":{"dust":5}}]}"""),
            ),
            errors = errors,
        )
        assertTrue(errors.any { "no level \"nope\"" in it }, "$errors")
        assertTrue(errors.any { "needs an \"id\"" in it }, "$errors")
    }
}

private typealias ResourceLocationOrNull = net.minecraft.resources.ResourceLocation?
