package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.TraderOffer
import dev.pigalot.cobbleboosters.data.parseId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** Wandering trader offers: what they sell and what they cost. */
class TraderOfferTest {
    private val rarities = setOf("common", "rare").map(::parseId).toSet()
    private val boosters = setOf("standard", "generation_1").map(::parseId).toSet()
    private val items = setOf("cobbleboosters:card_dust", "minecraft:emerald", "minecraft:diamond").map(::parseId).toSet()
    private val custom = mapOf("trainer_card" to setOf(parseId("lucky_charm")), "item_card" to emptySet())

    private fun offer(json: String) =
        TraderOffer.parse(parseId("test"), JsonParser.parseString(json).asJsonObject, rarities, boosters, custom) { it in items }

    @Test
    fun `card offers are priced by rarity`() {
        val o = offer(
            """{"rolls": 2, "chance": 0.5, "sells": {"card": {"rarity": {"common": 3, "rare": 1}}},
               "prices": {"common": {"item": "card_dust", "count": [1, 2]},
                          "rare": [{"item": "card_dust", "count": 64}, {"item": "minecraft:emerald", "count": 4}]}}""",
        )
        assertEquals(listOf(TraderOffer.Cost(parseId("card_dust"), 1, 2)), o.priceFor(parseId("common")))
        assertEquals(2, o.priceFor(parseId("rare")).size)
        assertEquals(2, o.rolls)
    }

    @Test
    fun `other offers use one price`() {
        val b = offer("""{"sells": {"booster": {"generation_*": 1}}, "price": {"item": "minecraft:emerald", "count": 8}}""")
        assertEquals(TraderOffer.Sells.Booster(mapOf(parseId("generation_1") to 1)), b.sells)
        val i = offer("""{"sells": {"item": "minecraft:diamond", "count": 2}, "price": {"item": "minecraft:emerald", "count": 8}}""")
        assertEquals(TraderOffer.Sells.Item(parseId("minecraft:diamond"), 2), i.sells)
        val t = offer("""{"sells": {"trainer_card": "lucky_charm"}, "price": {"item": "minecraft:emerald", "count": 8}}""")
        assertEquals(TraderOffer.Sells.Custom("trainer_card", parseId("lucky_charm")), t.sells)
    }

    @Test
    fun `mistakes are errors`() {
        val price = """"price": {"item": "minecraft:emerald", "count": 1}"""
        // A rarity with no price, an unknown item, a count over a stack, two things sold, nothing sold.
        assertThrows(IllegalArgumentException::class.java) {
            offer("""{"sells": {"card": {"rarity": {"common": 1, "rare": 1}}}, "prices": {"common": {"item": "card_dust", "count": 1}}}""")
        }
        assertThrows(IllegalArgumentException::class.java) { offer("""{"sells": {"item": "minecraft:dirt"}, $price}""") }
        assertThrows(IllegalArgumentException::class.java) {
            offer("""{"sells": {"item": "minecraft:diamond"}, "price": {"item": "minecraft:emerald", "count": 65}}""")
        }
        assertThrows(IllegalArgumentException::class.java) { offer("""{"sells": {"item": "minecraft:diamond", "booster": {"standard": 1}}, $price}""") }
        assertThrows(IllegalArgumentException::class.java) { offer("""{"sells": {}, $price}""") }
        assertThrows(IllegalArgumentException::class.java) { offer("""{"sells": {"trainer_card": "nope"}, $price}""") }
        assertThrows(IllegalArgumentException::class.java) { offer("""{"sells": {"booster": {"standard": 1}}}""") }
        // Prices by rarity only, but the rarity isn't given by weights: some rarities would have no price.
        assertThrows(IllegalArgumentException::class.java) {
            offer("""{"sells": {"card": {"min_rarity": "common"}}, "prices": {"common": {"item": "card_dust", "count": 1}}}""")
        }
    }
}
