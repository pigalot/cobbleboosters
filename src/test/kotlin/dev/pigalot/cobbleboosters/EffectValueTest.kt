package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Effect values are fixed by data: the same effect at the same rarity is always worth the same. */
class EffectValueTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val fire = SpeciesInfo("cobblemon:charmander", setOf("fire"), setOf("gen1"), setOf("monster"))

    private val data = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":2,"effect_scale":1.0}"""),
            parseId("uncommon") to json("""{"order":1,"weight":50,"effect_rolls":2,"effect_scale":1.25}"""),
            parseId("rare") to json("""{"order":2,"weight":10,"effect_rolls":2,"effect_scale":1.5}"""),
        ),
        effectJson = mapOf(
            parseId("fire_catch") to json("""{"type":"cobbleboosters:catch_rate","format":"percent","value":0.03}"""),
            parseId("armor") to json("""{"type":"cobbleboosters:attribute","attribute":"minecraft:generic.armor","value":1.0}"""),
            parseId("step") to json("""{"type":"cobbleboosters:experience","format":"percent","values":{"rare":0.5}}"""),
        ),
        poolJson = mapOf(
            parseId("fire") to json(
                """{"selector":{"type":"fire"},"entries":[
                    {"effect":"fire_catch","weight":5,"base":[0.01,0.09]},
                    {"effect":"armor","weight":5},
                    {"effect":"step","weight":5}
                ]}""",
            ),
        ),
        ruleJson = emptyMap(),
    )

    @Test
    fun `value is base times effect_scale, rounded to the step`() {
        assertEquals(0.03, data.effectValue(parseId("fire_catch"), parseId("common")))
        assertEquals(0.0375, data.effectValue(parseId("fire_catch"), parseId("uncommon")))
        assertEquals(0.045, data.effectValue(parseId("fire_catch"), parseId("rare")))
        // Flat effects round to 0.05: 1.0 x 1.25 = 1.25.
        assertEquals(1.25, data.effectValue(parseId("armor"), parseId("uncommon")))
    }

    @Test
    fun `values per rarity override, and other rarities have none`() {
        assertEquals(0.5, data.effectValue(parseId("step"), parseId("rare")))
        assertNull(data.effectValue(parseId("step"), parseId("common")))
    }

    @Test
    fun `rolled cards always get the fixed value, whatever the pool's legacy range or the seed`() {
        val roller = CardRoller(data)
        val rare = data.raritiesById.getValue(parseId("rare"))
        for (seed in 0 until 200) {
            val card = roller.roll(fire, parseId("cobblemon:charmander"), Random(seed), rare)!!
            for (e in card.effects) assertEquals(data.effectValue(e.effect, card.rarity), e.value, "seed $seed ${e.effect}")
        }
    }
}
