package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.DimensionFilter
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects.EffectState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Guaranteed pool entries, dimension filters, the effect limit and the no-effect check. */
class SetsStep1Test {
    private fun json(s: String) = JsonParser.parseString(s)

    private val squirtle = SpeciesInfo("cobblemon:squirtle", setOf("water"), emptySet(), emptySet())
    private val rattata = SpeciesInfo("cobblemon:rattata", setOf("normal"), emptySet(), emptySet())

    private fun dataSet(rolls: Int = 1, errors: MutableList<String> = mutableListOf()) = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":$rolls,"effect_scale":1.0}"""),
            parseId("rare") to json("""{"order":1,"weight":10,"effect_rolls":$rolls,"effect_scale":2.0}"""),
        ),
        effectJson = mapOf(
            parseId("lure_water") to json("""{"type":"cobbleboosters:spawn_lure","format":"percent","value":0.01,"cap":0.05}"""),
            parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent","value":0.02}"""),
            parseId("shiny") to json("""{"type":"cobbleboosters:shiny_chance","format":"percent","value":0.02}"""),
            parseId("speed") to json(
                """{"type":"cobbleboosters:attribute","attribute":"minecraft:generic.movement_speed","operation":"add_multiplied_base","format":"percent","value":0.02}""",
            ),
            parseId("jump") to json(
                """{"type":"cobbleboosters:attribute","attribute":"minecraft:generic.jump_strength","operation":"add_multiplied_base","format":"percent","value":0.02}""",
            ),
            parseId("hunger") to json("""{"type":"cobbleboosters:mob_effect","effect":"minecraft:hunger","value":1,"curse":true}"""),
        ),
        poolJson = mapOf(
            parseId("water") to json(
                """{"selector":{"type":"water"},"entries":[
                    {"effect":"lure_water","guaranteed":true},
                    {"effect":"exp","weight":1},
                    {"effect":"shiny","weight":1,"min_rarity":"rare"}
                ]}""",
            ),
        ),
        ruleJson = emptyMap(),
        errors = errors,
    )

    @Test
    fun `guaranteed entries are always given and don't use an effect roll`() {
        val set = dataSet(rolls = 1)
        val roller = CardRoller(set)
        val common = set.raritiesById.getValue(parseId("common"))
        repeat(50) { seed ->
            val effects = roller.rollEffects(squirtle, common, Random(seed)).map { it.effect }
            assertEquals(listOf(parseId("lure_water"), parseId("exp")), effects)
        }
    }

    @Test
    fun `with no effect rolls only the guaranteed effects are given`() {
        val set = dataSet(rolls = 0)
        val roller = CardRoller(set)
        val rare = set.raritiesById.getValue(parseId("rare"))
        val effects = roller.rollEffects(squirtle, rare, Random(3))
        assertEquals(listOf(CardEffect(parseId("lure_water"), 0.02)), effects)
    }

    @Test
    fun `rescaling to a rarer card keeps guaranteed effects out of the roll count`() {
        val set = dataSet(rolls = 1)
        val roller = CardRoller(set)
        val common = set.raritiesById.getValue(parseId("common"))
        val rare = set.raritiesById.getValue(parseId("rare"))
        val before = listOf(CardEffect(parseId("lure_water"), 0.01), CardEffect(parseId("exp"), 0.02))
        val after = roller.rescale(squirtle, before, common, rare, Random(1))
        assertEquals(2, after.size, "a guaranteed effect took the only roll: $after")
        // From a card that had lost its guaranteed effect, the rarer card gets it back.
        val healed = roller.rescale(squirtle, listOf(CardEffect(parseId("exp"), 0.02)), common, rare, Random(1)).map { it.effect }
        assertTrue(parseId("lure_water") in healed && parseId("exp") in healed, "$healed")
    }

    @Test
    fun `guaranteed and foil_only together is an error`() {
        val errors = mutableListOf<String>()
        CardDataSet.build(
            rarityJson = mapOf(parseId("common") to json("""{"order":0,"weight":1}""")),
            effectJson = mapOf(parseId("exp") to json("""{"type":"cobbleboosters:experience","value":0.02}""")),
            poolJson = mapOf(parseId("p") to json("""{"selector":{"always":true},"entries":[{"effect":"exp","guaranteed":true,"foil_only":true}]}""")),
            ruleJson = emptyMap(),
            errors = errors,
        )
        assertTrue(errors.any { "guaranteed" in it }, "$errors")
    }

    @Test
    fun `species with nothing to roll are reported, but not rarities with no rolls`() {
        val withRolls = CardRoller(dataSet(rolls = 1))
        val ids = listOf(parseId("cobblemon:squirtle") to squirtle, parseId("cobblemon:rattata") to rattata)
        val empty = withRolls.cardsWithoutEffects(ids)
        assertEquals(setOf(parseId("common"), parseId("rare")), empty.keys)
        assertEquals(listOf(parseId("cobblemon:rattata")), empty.getValue(parseId("common")))
        assertTrue(CardRoller(dataSet(rolls = 0)).cardsWithoutEffects(ids).isEmpty())
    }

    @Test
    fun `dimension filters match ids and patterns, less exclusions`() {
        val f = DimensionFilter.parse(json("""{"dimensions":["the_nether","ad_astra:*"],"exclude_dimensions":"ad_astra:moon"}""").asJsonObject)
        assertTrue(f.test(parseId("minecraft:the_nether")))
        assertTrue(f.test(parseId("ad_astra:mars")))
        assertFalse(f.test(parseId("ad_astra:moon")))
        assertFalse(f.test(parseId("minecraft:overworld")))
        assertTrue(DimensionFilter.parse(json("{}").asJsonObject).test(parseId("minecraft:overworld")))
    }

    @Test
    fun `card drop rules and booster sources read dimensions`() {
        val set = CardDataSet.build(
            rarityJson = mapOf(parseId("common") to json("""{"order":0,"weight":1}""")),
            effectJson = emptyMap(),
            poolJson = emptyMap(),
            ruleJson = emptyMap(),
            boosterJson = mapOf(parseId("b") to json("""{"slots":[{"count":1}]}""")),
            cardDropJson = mapOf(parseId("d") to json("""{"trigger":"capture","chance":0.1,"dimensions":"the_end"}""")),
            boosterSourceJson = mapOf(parseId("s") to json("""{"trigger":"npc_battle_win","chance":0.1,"boosters":{"b":1},"dimensions":["the_end"]}""")),
        )
        assertFalse(set.cardDrops.single().dimensions.test(parseId("minecraft:overworld")))
        assertTrue(set.cardDrops.single().dimensions.test(parseId("minecraft:the_end")))
        assertTrue(set.boosterSources.single().dimensions.test(parseId("minecraft:the_end")))
    }

    private fun card(species: String, vararg effects: Pair<String, Double>) =
        CardData(parseId("cobblemon:$species"), parseId("common"), effects.map { CardEffect(parseId(it.first), it.second) })

    private fun trainer(id: String, vararg effects: Pair<String, Double>) =
        TrainerCardData(parseId(id), parseId("common"), effects.map { CardEffect(parseId(it.first), it.second) })

    private fun limit(max: Int, kinds: List<String> = listOf("pokemon", "trainer"), effects: String = "player") =
        ModConfig.EffectLimit().also {
            it.max = max
            it.kinds = kinds.toMutableList()
            it.effects = effects
        }

    @Test
    fun `the effect limit keeps the first effects in binder order, and curses and other kinds stay on`() {
        val set = dataSet()
        val pokemon = listOf(card("squirtle", "speed" to 0.02, "exp" to 0.02), card("pikachu", "jump" to 0.02, "hunger" to 1.0))
        val trainers = listOf(trainer("t", "shiny" to 0.02))
        val totals = ActiveCardEffects.computeTotals(pokemon, set, ModConfig.Stacking(), trainers)
        val limited = ActiveCardEffects.limit(pokemon, trainers, totals, set, limit(1), emptySet())
        assertEquals(EffectState.ACTIVE, limited.states[parseId("speed")])
        assertEquals(EffectState.WAITING, limited.states[parseId("jump")])
        // Cobblemon-side effects aren't covered by a `player` limit, and curses always count.
        assertEquals(EffectState.ACTIVE, limited.states[parseId("exp")])
        assertEquals(EffectState.ACTIVE, limited.states[parseId("shiny")])
        assertEquals(EffectState.ACTIVE, limited.states[parseId("hunger")])
        assertFalse(parseId("jump") in limited.active)
        assertEquals(1, limited.used)
    }

    @Test
    fun `switching an effect off frees its place, and no limit means only switches apply`() {
        val set = dataSet()
        val pokemon = listOf(card("squirtle", "speed" to 0.02), card("pikachu", "jump" to 0.02))
        val totals = ActiveCardEffects.computeTotals(pokemon, set, ModConfig.Stacking())
        val off = setOf(parseId("speed"))
        val limited = ActiveCardEffects.limit(pokemon, emptyList(), totals, set, limit(1), off)
        assertEquals(EffectState.OFF, limited.states[parseId("speed")])
        assertEquals(EffectState.ACTIVE, limited.states[parseId("jump")])
        val unlimited = ActiveCardEffects.limit(pokemon, emptyList(), totals, set, limit(0), off)
        assertEquals(setOf(parseId("jump")), unlimited.active.keys)
    }

    @Test
    fun `a limit on trainer cards only leaves Pokémon card effects alone`() {
        val set = dataSet()
        val pokemon = listOf(card("squirtle", "speed" to 0.02))
        val trainers = listOf(trainer("a", "jump" to 0.02), trainer("b", "exp" to 0.02))
        val totals = ActiveCardEffects.computeTotals(pokemon, set, ModConfig.Stacking(), trainers)
        val limited = ActiveCardEffects.limit(pokemon, trainers, totals, set, limit(1, listOf("trainer"), "all"), emptySet())
        assertEquals(EffectState.ACTIVE, limited.states[parseId("speed")])
        assertEquals(1, limited.used)
        assertEquals(1, limited.states.count { it.value == EffectState.WAITING })
    }
}
