package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.economy.EconomyRules
import dev.pigalot.cobbleboosters.economy.Outcome
import dev.pigalot.cobbleboosters.economy.PokemonCard
import dev.pigalot.cobbleboosters.set.SetRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Sets and the economy: merges that would leave a marked card unfit; gate info for clients. */
class SetsStep4Test {
    private fun json(s: String) = JsonParser.parseString(s)

    private val data = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100}"""),
            parseId("uncommon") to json("""{"order":1,"weight":50}"""),
        ),
        effectJson = mapOf(parseId("exp") to json("""{"type":"cobbleboosters:experience","value":0.1,"set":{"id":"s","from":"done","scale":"none"}}""")),
        poolJson = emptyMap(),
        ruleJson = emptyMap(),
        setJson = mapOf(
            parseId("s") to json("""{"slots":[{"species":"pikachu","rarity":"common"},{"species":"eevee"}],"levels":[{"id":"done","count":"all"}]}"""),
        ),
    )
    private val economy = EconomyData.build(
        json("""{"merge": {"keep": "best_effects", "steps": {"common": {"count": 2, "dust": 0}}}}"""),
        emptyMap(),
        emptyMap(),
        emptyMap(),
        data.raritiesById.keys,
    )
    private val rules = EconomyRules(economy, data)
    private val pikachu = SpeciesInfo("cobblemon:pikachu", setOf("electric"), emptySet(), emptySet())
    private val eevee = SpeciesInfo("cobblemon:eevee", setOf("normal"), emptySet(), emptySet())

    private fun card(species: String, set: String?) = PokemonCard(
        CardData(parseId("cobblemon:$species"), parseId("common"), emptyList(), set = set?.let(::parseId))
    )

    @Test
    fun `merging marked cards past the rarities their slot takes is refused, other merges go ahead`() {
        val r = rules.merge(pikachu, listOf(card("pikachu", "s"), card("pikachu", "s")), Random(1))
        assertEquals("set_rarity", (r as Outcome.Fail).reason)
        assertTrue(rules.merge(pikachu, listOf(card("pikachu", null), card("pikachu", null)), Random(1)) is Outcome.Ok, "unmarked cards merge")
        val merged = rules.merge(eevee, listOf(card("eevee", "s"), card("eevee", "s")), Random(1))
        assertEquals(parseId("s"), (merged as Outcome.Ok).value.set, "Eevee's slot takes any rarity, so the mark stays")
    }

    @Test
    fun `a marked card that fits no slot already can still be upgraded`() {
        val pika = parseId("cobblemon:pikachu")
        assertEquals(false, rules.setTakes(pikachu, pika, null, parseId("s"), parseId("common"), parseId("uncommon")))
        assertTrue(rules.setTakes(pikachu, pika, null, parseId("s"), parseId("uncommon"), parseId("uncommon")), "already fits none")
        assertTrue(rules.setTakes(pikachu, pika, null, null, parseId("common"), parseId("uncommon")), "unmarked")
    }

    @Test
    fun `set_level trigger conditions match set, level and count`() {
        fun cond(j: String) = dev.pigalot.cobbleboosters.progress.CardTrigger.Conditions.parse(json(j).asJsonObject)
        val levels = listOf(parseId("a") to "half", parseId("a") to "done", parseId("b") to "half")
        assertTrue(cond("{\"event\":\"set_level\"}").setLevels(levels))
        assertTrue(cond("{\"event\":\"set_level\",\"set\":\"a\",\"level\":\"done\"}").setLevels(levels))
        assertEquals(false, cond("{\"event\":\"set_level\",\"set\":\"b\",\"level\":\"done\"}").setLevels(levels))
        assertTrue(cond("{\"event\":\"set_level\",\"level\":\"half\",\"count\":2}").setLevels(levels))
        assertEquals(false, cond("{\"event\":\"set_level\",\"count\":4}").setLevels(levels))
        assertEquals(false, cond("{\"event\":\"dex\"}").setLevels(levels))
    }

    @Test
    fun `gates go to clients and come back the same`() {
        val (effects, _) = SetRegistry.gatesFromJson(SetRegistry.gatesJson(data).toString())
        assertEquals(data.effects.getValue(parseId("exp")).setGate, effects[parseId("exp")])
    }
}
