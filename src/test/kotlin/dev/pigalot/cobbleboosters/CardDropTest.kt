package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardDropRoller
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.DropDelivery
import dev.pigalot.cobbleboosters.data.DropTrigger
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CardDropTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val pikachu = SpeciesInfo("cobblemon:pikachu", setOf("electric"), setOf("gen1"), emptySet())
    private val mewtwo = SpeciesInfo("cobblemon:mewtwo", setOf("psychic"), setOf("gen1", "legendary"), emptySet())

    private fun data(drops: Map<String, String>, errors: MutableList<String> = mutableListOf()) = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100}"""),
            parseId("rare") to json("""{"order":1,"weight":10}"""),
            parseId("hyper") to json("""{"order":2,"weight":1}"""),
        ),
        effectJson = emptyMap(),
        poolJson = emptyMap(),
        ruleJson = mapOf(parseId("legendary") to json("""{"selector":{"label":"legendary"},"min_rarity":"rare"}""")),
        errors = errors,
        cardDropJson = drops.mapKeys { parseId(it.key) }.mapValues { json(it.value) },
    )

    /** Always rolls 0: every chance succeeds and the first weighted option is picked. */
    private val lucky = object : Random() {
        override fun nextBits(bitCount: Int) = 0
    }

    @Test
    fun `chance combines base, species, shiny and card bonus`() {
        val set = data(
            mapOf(
                "c" to """{"trigger":"capture","chance":0.02,"shiny_multiplier":5,"chance_multipliers":[{"selector":{"label":"legendary"},"multiplier":3}]}"""
            )
        )
        val rule = set.cardDrops.single()
        val r = CardDropRoller(set)
        assertEquals(0.02, r.chance(rule, pikachu, false, 0.0), 1e-9)
        assertEquals(0.06, r.chance(rule, mewtwo, false, 0.0), 1e-9)
        assertEquals(0.3, r.chance(rule, mewtwo, true, 0.0), 1e-9)
        assertEquals(0.04, r.chance(rule, pikachu, false, 1.0), 1e-9)
        assertEquals(1.0, r.chance(rule, pikachu, true, 100.0), 1e-9)
    }

    @Test
    fun `defaults - kill drops on the ground, others to inventory`() {
        val set = data(mapOf("k" to """{"trigger":"kill","chance":0.1}""", "d" to """{"trigger":"defeat","chance":0.1}"""))
        assertEquals(DropDelivery.GROUND, set.cardDrops.first { it.trigger == DropTrigger.KILL }.delivery)
        assertEquals(DropDelivery.INVENTORY, set.cardDrops.first { it.trigger == DropTrigger.DEFEAT }.delivery)
    }

    @Test
    fun `species selector and rarity rules apply`() {
        val set = data(mapOf("c" to """{"trigger":"capture","chance":1,"species":{"label":"legendary"}}"""))
        val rule = set.cardDrops.single()
        val r = CardDropRoller(set)
        assertNull(r.roll(rule, pikachu, ResourceLocation.parse("cobblemon:pikachu"), false, 0.0, 0.0, lucky))
        repeat(100) { seed ->
            val card = r.roll(rule, mewtwo, ResourceLocation.parse("cobblemon:mewtwo"), false, 0.0, 0.0, Random(seed))!!
            assertTrue(card.rarity.path != "common", "legendary dropped as common")
        }
    }

    @Test
    fun `luck shifts drops towards rarer`() {
        val set = data(mapOf("c" to """{"trigger":"capture","chance":1}"""))
        val rule = set.cardDrops.single()
        val r = CardDropRoller(set)
        fun rareShare(luck: Double) = (0 until 4000).count { seed -> r.rarity(rule, pikachu, luck, Random(seed))!!.id.path != "common" } / 4000.0
        val none = rareShare(0.0)
        val lots = rareShare(4.0)
        assertTrue(none in 0.07..0.12, "base rare share $none")
        assertTrue(lots > none * 3, "luck should raise rare share: $none -> $lots")
    }

    @Test
    fun `bad rules are reported`() {
        val errors = mutableListOf<String>()
        val set = data(mapOf("a" to """{"trigger":"fish","chance":0.1}""", "b" to """{"trigger":"capture","chance":2}"""), errors)
        assertTrue(set.cardDrops.isEmpty())
        assertEquals(2, errors.size)
    }
}
