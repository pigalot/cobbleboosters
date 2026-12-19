package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardFormGroup
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.EffectTypes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CardRollerTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val charmander = SpeciesInfo("cobblemon:charmander", setOf("fire"), setOf("gen1"), setOf("monster", "dragon"))
    private val mewtwo = SpeciesInfo("cobblemon:mewtwo", setOf("psychic"), setOf("legendary"), setOf("undiscovered"))

    private fun dataSet(errors: MutableList<String> = mutableListOf()) = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":1,"effect_scale":1.0}"""),
            parseId("rare") to json("""{"order":1,"weight":10,"effect_rolls":2,"effect_scale":2.0}"""),
            parseId("hyper") to json("""{"order":2,"weight":0,"effect_rolls":3,"effect_scale":4.0}"""),
        ),
        effectJson = mapOf(
            parseId("fire_catch") to json("""{"type":"cobbleboosters:catch_rate","format":"percent","cap":0.5}"""),
            parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent"}"""),
            parseId("shiny") to json("""{"type":"cobbleboosters:shiny_chance","format":"percent"}"""),
            parseId("bad") to json("""{"type":"cobbleboosters:nope"}"""),
        ),
        poolJson = mapOf(
            parseId("fire") to json(
                """{"selector":{"type":"fire"},"entries":[
                    {"effect":"fire_catch","weight":5,"base":[0.02,0.04]},
                    {"effect":"exp","weight":1,"base":0.1,"min_rarity":"rare"}
                ]}""",
            ),
            parseId("legend") to json(
                """{"selector":{"any_of":[{"label":"legendary"},{"species":"mew"}]},"entries":[
                    {"effect":"shiny","values":{"hyper":[0.5,0.6]}}
                ]}""",
            ),
        ),
        ruleJson = mapOf(
            parseId("legendary") to json("""{"selector":{"label":"legendary"},"min_rarity":"rare"}"""),
        ),
        validateEffect = EffectTypes::validate,
        errors = errors,
    )

    @Test
    fun `forms roll by group, within rarity limits, with the form's types`() {
        val vulpix = SpeciesInfo("cobblemon:vulpix", setOf("fire"), emptySet(), emptySet(), forms = mapOf("alola" to setOf("ice")))
        val id = parseId("cobblemon:vulpix")
        val set = dataSet()
        val common = set.raritiesById.getValue(parseId("common"))
        val rare = set.raritiesById.getValue(parseId("rare"))
        val always = CardRoller(set) { listOf(CardFormGroup("regional", setOf("alola"), 1.0)) }
        val alolan = always.roll(vulpix, id, Random(1), common)!!
        assertEquals("alola", alolan.form)
        // An Alolan Vulpix is Ice: the Fire pool doesn't apply to it.
        assertTrue(alolan.effects.none { it.effect == parseId("fire_catch") }, "form card rolled from the base form's pools")

        val rareUp = CardRoller(set) { listOf(CardFormGroup("regional", setOf("alola"), 1.0, minRarity = parseId("rare"))) }
        assertEquals(null, rareUp.roll(vulpix, id, Random(1), common)!!.form)
        assertEquals("alola", rareUp.roll(vulpix, id, Random(1), rare)!!.form)
        assertEquals(null, CardRoller(set) { listOf(CardFormGroup("regional", setOf("alola"), 0.0)) }.roll(vulpix, id, Random(1), common)!!.form)

        // A dropped card keeps the Pokémon's form, and only a form the species has.
        assertEquals(null, always.roll(vulpix, id, Random(1), common, form = null, rollForm = false)!!.form)
        assertEquals("alola", always.roll(vulpix, id, Random(1), common, form = "alola", rollForm = false)!!.form)
        assertEquals(null, always.roll(vulpix, id, Random(1), common, form = "galar", rollForm = false)!!.form)
        // ...but only within its group's rarity bounds: a Common card from a Rare-up form is of the base form.
        assertEquals(null, rareUp.roll(vulpix, id, Random(1), common, form = "alola", rollForm = false)!!.form)
        assertEquals("alola", rareUp.roll(vulpix, id, Random(1), rare, form = "alola", rollForm = false)!!.form)
    }

    @Test
    fun `bad effect type is reported and skipped`() {
        val errors = mutableListOf<String>()
        val set = dataSet(errors)
        assertEquals(3, set.effects.size)
        assertTrue(errors.single().contains("unknown effect type"))
    }

    @Test
    fun `base ranges scale by rarity and respect min_rarity`() {
        val roller = CardRoller(dataSet())
        val common = roller.candidates(charmander, parseId("common"))
        assertEquals(listOf(parseId("fire_catch")), common.map { it.first.effect })
        assertEquals(0.02..0.04, common.single().second)

        val rare = roller.candidates(charmander, parseId("rare")).associate { it.first.effect to it.second }
        assertEquals(0.04..0.08, rare[parseId("fire_catch")])
        assertEquals(0.2..0.2, rare[parseId("exp")])
    }

    @Test
    fun `explicit values gate by rarity`() {
        val roller = CardRoller(dataSet())
        assertTrue(roller.candidates(mewtwo, parseId("rare")).isEmpty())
        assertEquals(1, roller.candidates(mewtwo, parseId("hyper")).size)
    }

    @Test
    fun `species rules set a minimum rarity`() {
        val roller = CardRoller(dataSet())
        assertEquals(listOf("rare", "hyper"), roller.allowedRarities(mewtwo).map { it.id.path })
        // weight 0 rarities are never rolled, so legendaries always come out rare here
        repeat(50) { assertEquals("rare", roller.rollRarity(mewtwo, Random(it))!!.id.path) }
    }

    @Test
    fun `effects are distinct and within range`() {
        val set = dataSet()
        val roller = CardRoller(set)
        val rare = set.raritiesById[parseId("rare")]!!
        repeat(100) { seed ->
            val effects = roller.rollEffects(charmander, rare, Random(seed))
            assertEquals(2, effects.size)
            assertEquals(2, effects.map { it.effect }.toSet().size)
            val catch = effects.first { it.effect == parseId("fire_catch") }
            assertTrue(catch.value in 0.04..0.08)
        }
    }

    @Test
    fun `binder totals keep best duplicate and apply caps`() {
        val set = dataSet()
        val fire = parseId("fire_catch")
        fun card(species: String, rarity: String, value: Double) =
            CardData(
                parseId("cobblemon:$species"),
                parseId(rarity),
                listOf(CardEffect(fire, value)),
            )
        val plain = ModConfig.Stacking()
        val totals = ActiveCardEffects.computeTotals(
            listOf(card("charmander", "common", 0.03), card("charmander", "rare", 0.07), card("vulpix", "common", 0.02)),
            set,
            plain,
        )
        assertEquals(0.09, totals[fire]!!, 1e-9)

        val capped = ActiveCardEffects.computeTotals(
            (1..20).map { card("mon$it", "rare", 0.08) },
            set,
            plain,
        )
        assertEquals(0.5, capped[fire]!!, 1e-9)
    }

    @Test
    fun `stacking keeps best cards, applies falloff, then cap`() {
        val stack = ActiveCardEffects::stack
        // best two only: 0.4 + 0.3
        assertEquals(0.7, stack(listOf(0.1, 0.4, 0.3), 2, 1.0, null), 1e-9)
        // falloff 0.5: 0.4 + 0.3*0.5 + 0.1*0.25
        assertEquals(0.575, stack(listOf(0.1, 0.4, 0.3), 0, 0.5, null), 1e-9)
        // negative values are ranked by size and capped by absolute value
        assertEquals(-0.25, stack(listOf(-0.2, -0.1), 0, 1.0, 0.25), 1e-9)
    }

    @Test
    fun `stacking settings are read from effect data`() {
        val errors = mutableListOf<String>()
        val set = CardDataSet.build(
            rarityJson = mapOf(parseId("common") to json("""{"order":0,"weight":1}""")),
            effectJson = mapOf(
                parseId("lure") to json("""{"type":"cobbleboosters:spawn_lure","stacking":{"max_cards":3,"falloff":0.8}}"""),
                parseId("bad") to json("""{"type":"cobbleboosters:spawn_lure","stacking":{"falloff":2}}"""),
            ),
            poolJson = emptyMap(),
            ruleJson = emptyMap(),
            errors = errors,
        )
        val lure = set.effects.getValue(parseId("lure"))
        assertEquals(3, lure.maxCards)
        assertEquals(0.8, lure.falloff!!, 1e-9)
        assertEquals(1, errors.size)
    }
}
