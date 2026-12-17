package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Perks: levelled bundles of effects, stored on cards by level. */
class PerkTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val fire = SpeciesInfo("cobblemon:charmander", setOf("fire"), setOf("gen1"), setOf("monster"))

    private val errors = mutableListOf<String>()

    private val data = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":1,"perk_level":1}"""),
            parseId("rare") to json("""{"order":2,"weight":10,"effect_rolls":1,"perk_level":2}"""),
            parseId("hyper") to json("""{"order":7,"weight":1,"effect_rolls":1,"perk_level":5}"""),
        ),
        effectJson = mapOf(
            parseId("fire_catch") to json("""{"type":"cobbleboosters:catch_rate","format":"percent","value":0.03,"cap":0.2}"""),
            parseId("fire_lure") to json("""{"type":"cobbleboosters:spawn_lure","format":"percent","value":0.04}"""),
            parseId("bond") to json("""{"type":"cobbleboosters:friendship_gain","format":"percent","value":0.1}"""),
        ),
        perkJson = mapOf(
            parseId("fire_rate_up") to json(
                """{"name":"Fire Rate Up","max_level":3,"levels":[
                    {"fire_catch":0.03,"fire_lure":0.02},
                    {"fire_catch":0.05,"fire_lure":0.04},
                    {"fire_catch":0.08,"fire_lure":0.06}
                ]}""",
            ),
            parseId("ember") to json("""{"stacking":"highest","max_level":4,"per_level":{"fire_lure":0.01}}"""),
            parseId("fire_catch") to json("""{"levels":[{"fire_lure":0.01}]}"""),
            parseId("broken") to json("""{"levels":[{"nope":0.01}]}"""),
            parseId("best_friends") to json("""{"levels":[{"bond":0.1}]}"""),
            parseId("spark") to json("""{"max_level":2,"per_level":{"fire_lure":0.01},"level_rarities":["rare","hyper"]}"""),
            parseId("backwards") to json("""{"max_level":2,"per_level":{"fire_lure":0.01},"level_rarities":["hyper","rare"]}"""),
        ),
        poolJson = mapOf(
            parseId("fire") to json("""{"selector":{"type":"fire"},"entries":[{"perk":"fire_rate_up","weight":1}]}"""),
            parseId("friends") to json("""{"selector":{"type":"fire"},"entries":[{"perk":"best_friends","weight":1}]}"""),
        ),
        ruleJson = emptyMap(),
        errors = errors,
    )

    private val stacking = ModConfig.Stacking()
    private val perkId = parseId("fire_rate_up")

    private fun card(species: String, rarity: String, vararg effects: CardEffect) = CardData(parseId("cobblemon:$species"), parseId(rarity), effects.toList())

    @Test
    fun `bad perks are skipped and reported`() {
        assertEquals(setOf(parseId("fire_rate_up"), parseId("ember"), parseId("best_friends"), parseId("spark")), data.perks.keys)
        assertTrue(errors.any { "backwards" in it && "lower to higher" in it }, errors.toString())
        assertTrue(errors.any { "fire_catch" in it && "same id" in it }, errors.toString())
        assertTrue(errors.any { "broken" in it && "unknown effect" in it }, errors.toString())
    }

    @Test
    fun `a perk of Pokémon effects can't go on Pokémon cards, where nothing would read them`() {
        assertTrue(errors.any { "friends" in it && "can't be used on" in it }, errors.toString())
        assertTrue(data.pools.first { it.id == parseId("friends") }.entries.isEmpty())
    }

    @Test
    fun `a perk's level comes from the rarity, capped at max_level`() {
        assertEquals(1.0, data.effectValue(perkId, parseId("common")))
        assertEquals(2.0, data.effectValue(perkId, parseId("rare")))
        assertEquals(3.0, data.effectValue(perkId, parseId("hyper")))
        val roller = CardRoller(data)
        val rare = data.raritiesById.getValue(parseId("rare"))
        val rolled = roller.roll(fire, parseId("cobblemon:charmander"), Random(1), rare)!!
        assertEquals(listOf(CardEffect(perkId, 2.0)), rolled.effects)
    }

    @Test
    fun `level_rarities set the rarity each level starts at`() {
        val spark = parseId("spark")
        assertEquals(null, data.effectValue(spark, parseId("common")))
        assertEquals(1.0, data.effectValue(spark, parseId("rare")))
        assertEquals(2.0, data.effectValue(spark, parseId("hyper")))
    }

    @Test
    fun `an expected count of rolls averages out`() {
        val random = Random(7)
        assertEquals(0, dev.pigalot.cobbleboosters.effect.WildHooks.rolls(0.0, random))
        assertEquals(2, dev.pigalot.cobbleboosters.effect.WildHooks.rolls(2.0, random))
        val mean = (1..10_000).sumOf { dev.pigalot.cobbleboosters.effect.WildHooks.rolls(1.3, random) } / 10_000.0
        assertEquals(1.3, mean, 0.03)
    }

    @Test
    fun `per_level multiplies one set of effects`() {
        val ember = data.perks.getValue(parseId("ember"))
        assertEquals(4, ember.maxLevel)
        assertEquals(0.03, ember.effectsAt(3).getValue(parseId("fire_lure")))
    }

    @Test
    fun `levels add up to max_level and add to plain effects, whose cap still applies`() {
        val cards = listOf(
            card("charmander", "common", CardEffect(perkId, 1.0)),
            card("vulpix", "rare", CardEffect(perkId, 2.0), CardEffect(parseId("fire_catch"), 0.15)),
            card("growlithe", "common", CardEffect(perkId, 1.0)),
        )
        val b = ActiveCardEffects.breakdown(cards, data, perkConfig = ModConfig.Perks())
        assertEquals(mapOf(perkId to 3), b.perks)
        val totals = ActiveCardEffects.computeTotals(cards, data, stacking, perkConfig = ModConfig.Perks())
        // Level III: 0.08 catch (+0.15 from the card = 0.23, capped at 0.2) and 0.06 lure.
        assertEquals(0.2, totals.getValue(parseId("fire_catch")), 1e-9)
        assertEquals(0.06, totals.getValue(parseId("fire_lure")), 1e-9)
    }

    @Test
    fun `highest stacking keeps the best level`() {
        val ember = parseId("ember")
        val cards = listOf(card("charmander", "common", CardEffect(ember, 2.0)), card("vulpix", "common", CardEffect(ember, 3.0)))
        assertEquals(mapOf(ember to 3), ActiveCardEffects.breakdown(cards, data, perkConfig = ModConfig.Perks()).perks)
    }

    @Test
    fun `the server config overrides stacking, max level and strength`() {
        val ember = parseId("ember")
        val cards = listOf(
            card("charmander", "common", CardEffect(ember, 1.0), CardEffect(perkId, 1.0)),
            card("vulpix", "common", CardEffect(ember, 1.0), CardEffect(perkId, 1.0)),
        )
        val sum = ModConfig.Perks().apply { stacking = "sum" }
        assertEquals(2, ActiveCardEffects.breakdown(cards, data, perkConfig = sum).perks[ember])
        val highest = ModConfig.Perks().apply { stacking = "highest" }
        assertEquals(1, ActiveCardEffects.breakdown(cards, data, perkConfig = highest).perks[perkId])
        val capped = ModConfig.Perks().apply { maxLevel = 1 }
        assertEquals(1, ActiveCardEffects.breakdown(cards, data, perkConfig = capped).perks[perkId])
        val half = ModConfig.Perks().apply { strength = 0.5 }
        val totals = ActiveCardEffects.computeTotals(cards, data, stacking, perkConfig = half)
        // Fire Rate Up II (0.05 catch) at half strength.
        assertEquals(0.025, totals.getValue(parseId("fire_catch")), 1e-9)
    }
}
