package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.booster.pokemonCards
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.LevelCount
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetRules
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Set files, the set mark, set boosters, drop marks and set-only pool entries. */
class SetsStep2Test {
    private fun json(s: String) = JsonParser.parseString(s)

    private fun species(name: String, dex: Int, types: Set<String>) =
        SpeciesEntry(ResourceLocation.parse("cobblemon:$name"), dex, SpeciesInfo("cobblemon:$name", types, emptySet(), emptySet()))

    private val all = listOf(
        species("squirtle", 7, setOf("water")),
        species("psyduck", 54, setOf("water")),
        species("magikarp", 129, setOf("water")),
        species("lapras", 131, setOf("water", "ice")),
        species("charmander", 4, setOf("fire")),
    )

    private val tidal = """{
        "name": "Tidal Shore", "series": "earth", "mode": "locked",
        "slots": [ { "species": "squirtle" }, { "species": "lapras", "rarity": ["rare", "hyper"] } ],
        "fill": { "selector": { "type": "water" }, "rarity": "common" },
        "drop_mark": { "dimensions": "overworld", "chance": 1.0 },
        "levels": [ { "id": "half", "count": 0.5, "reward": { "boosters": { "tidal": 1 }, "dust": 50 } }, { "id": "master" } ]
    }"""

    private fun data(errors: MutableList<String> = mutableListOf(), sets: Map<String, String> = mapOf("tidal" to tidal)) = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100}"""),
            parseId("rare") to json("""{"order":1,"weight":10}"""),
            parseId("hyper") to json("""{"order":2,"weight":1}"""),
        ),
        effectJson = mapOf(
            parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent","value":0.02}"""),
            parseId("tide") to json("""{"type":"cobbleboosters:catch_rate","format":"percent","value":0.02}"""),
        ),
        poolJson = mapOf(
            parseId("all") to json("""{"selector":{"always":true},"entries":[{"effect":"exp"}]}"""),
            parseId("tidal_only") to json("""{"selector":{"always":true},"set":"tidal","entries":[{"effect":"tide","guaranteed":true}]}"""),
        ),
        ruleJson = emptyMap(),
        errors = errors,
        boosterJson = mapOf(
            parseId("tidal") to json("""{"set":"tidal","slots":[{"count":5,"rarity":{"common":1}},{"count":1,"rarity":{"hyper":1}}]}"""),
            parseId("broken") to json("""{"set":"nope","slots":[{"count":1}]}"""),
        ),
        setJson = sets.mapKeys { parseId(it.key) }.mapValues { json(it.value) },
    )

    private fun resolved(set: CardDataSet) = ResolvedSet(set.sets.getValue(parseId("tidal")), set.sets.getValue(parseId("tidal")).resolve(all))

    @Test
    fun `a set file loads with its slots, fill, levels and mode`() {
        val errors = mutableListOf<String>()
        val set = data(errors)
        val def = set.sets.getValue(parseId("tidal"))
        assertEquals(SetMode.LOCKED, def.mode)
        assertEquals("earth", def.series)
        assertEquals(LevelCount.Fraction(0.5), def.levels[0].count)
        assertEquals(LevelCount.All, def.levels[1].count)
        assertEquals(50, def.levels[0].reward!!.dust)
        // Listed slots first, then the fill by Pokédex number, without repeating listed species.
        assertEquals(listOf("squirtle", "lapras", "psyduck", "magikarp"), resolved(set).slots.map { it.species!!.path })
        assertEquals(setOf(parseId("common")), resolved(set).slots[2].rarities)
        // A booster for a set that doesn't exist is left out.
        assertTrue(parseId("broken") !in set.boosters)
        assertTrue(errors.any { "unknown set" in it }, "$errors")
    }

    @Test
    fun `bad set files are reported`() {
        val errors = mutableListOf<String>()
        val set = data(
            errors,
            mapOf(
                "a" to """{"slots":[{"species":"squirtle","rarity":"mythic"}]}""",
                "b" to """{"mode":"forever","slots":[{"species":"squirtle"}]}""",
                "c" to """{"slots":[{"card":"no_such_card"}]}""",
                "d" to """{}""",
                "e" to """{"slots":[{"species":"squirtle"}],"levels":[{"id":"x"},{"id":"x"}]}""",
            ),
        )
        assertTrue(set.sets.isEmpty(), "${set.sets.keys}")
        assertEquals(5, errors.count { it.startsWith("set ") }, "$errors")
    }

    @Test
    fun `cards fit slots by species, form, rarity and mark`() {
        val set = resolved(data())
        val tidal = parseId("tidal")
        val lapras = CardData(parseId("cobblemon:lapras"), parseId("rare"), emptyList(), set = tidal)
        assertEquals(listOf(1), SetRules.slotsFor(set, lapras))
        assertEquals(2, SetRules.number(set, lapras))
        assertTrue(SetRules.slotsFor(set, lapras.copy(rarity = parseId("common"))).isEmpty())
        assertTrue(SetRules.slotsFor(set, lapras.copy(set = null)).isEmpty(), "marked_only set took an unmarked card")
        assertTrue(SetRules.slotsFor(set, lapras.copy(form = "alola")).isEmpty(), "a base-form slot took a form card")
    }

    @Test
    fun `drop marks only in the set's dimensions, for cards it has a slot for`() {
        val set = resolved(data())
        val squirtle = CardData(parseId("cobblemon:squirtle"), parseId("common"), emptyList())
        val charmander = CardData(parseId("cobblemon:charmander"), parseId("common"), emptyList())
        assertEquals(parseId("tidal"), SetRules.dropMark(listOf(set), squirtle, parseId("minecraft:overworld"), Random(1)))
        assertNull(SetRules.dropMark(listOf(set), squirtle, parseId("minecraft:the_nether"), Random(1)))
        assertNull(SetRules.dropMark(listOf(set), charmander, parseId("minecraft:overworld"), Random(1)))
    }

    @Test
    fun `a set booster pulls only set slots, at slot rarities, marked`() {
        val set = data()
        val booster = set.boosters.getValue(parseId("tidal"))
        repeat(30) { seed ->
            val cards = BoosterOpener(set).open(booster, all, Random(seed)).pokemonCards()
            assertEquals(6, cards.size)
            assertTrue(cards.all { it.set == parseId("tidal") })
            assertTrue(cards.none { it.species.path == "charmander" })
            // The Hyper card can only be Lapras or Squirtle (the slots that take Hyper; Squirtle's takes any rarity).
            assertTrue(cards.filter { it.rarity == parseId("hyper") }.all { it.species.path in setOf("lapras", "squirtle") }, "$cards")
            assertEquals(1, cards.count { it.rarity == parseId("hyper") })
            // Filled slots only take Common.
            assertTrue(cards.filter { it.species.path in setOf("psyduck", "magikarp") }.all { it.rarity == parseId("common") })
        }
    }

    @Test
    fun `set-only pool entries count only for marked cards`() {
        val set = data()
        val roller = CardRoller(set)
        val common = set.raritiesById.getValue(parseId("common"))
        val info = all.first().info
        assertTrue(roller.rollEffects(info, common, Random(1)).none { it.effect == parseId("tide") })
        assertTrue(roller.rollEffects(info, common, Random(1), parseId("tidal")).any { it.effect == parseId("tide") })
    }

    @Test
    fun `set sync round-trips what clients need`() {
        val set = resolved(data())
        val back = SetRegistry.fromJson(SetRegistry.toJson(listOf(set)).toString()).getValue(parseId("tidal"))
        assertEquals(set.slots, back.slots)
        assertEquals(set.def.levels.map { it.id to it.count }, back.def.levels.map { it.id to it.count })
        assertEquals(SetMode.LOCKED, back.def.mode)
        assertEquals(50, back.def.levels[0].reward!!.dust)
    }
}
