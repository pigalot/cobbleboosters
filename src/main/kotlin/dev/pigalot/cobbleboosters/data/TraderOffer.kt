package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * Offers the mod adds to wandering traders. File: `data/<ns>/cobbleboosters/trader_offer/<name>.json`.
 *
 * Each new trader gets the vanilla trades, then for each file `rolls` tries with `chance` each of an offer: what it
 * `sells` for its `price`. Vanilla trades are never replaced. A file with `"rolls": 0` (or `"chance": 0`) adds nothing,
 * so a datapack can turn a shipped file off by replacing it.
 */
data class TraderOffer(
    val id: ResourceLocation,
    val rolls: Int,
    val chance: Double,
    val sells: Sells,
    /** The price for anything, or for a card whose rarity has no entry in [prices]. One or two costs. */
    val price: List<Cost>,
    /** For `card` offers: the price by the card's rarity. */
    val prices: Map<ResourceLocation, List<Cost>>,
    val maxUses: Int,
    val xp: Int,
    val priceMultiplier: Float,
) {
    /** One item of a price: `count` is a fixed number or a `[min, max]` range rolled for each offer. */
    data class Cost(val item: ResourceLocation, val min: Int, val max: Int)

    sealed interface Sells {
        /** A random Pokémon card, its rarity picked by [rarity] (a species that can be that rarity). */
        data class Card(val rarity: RaritySpec) : Sells

        /** A booster picked by weight. */
        data class Booster(val weights: Map<ResourceLocation, Int>) : Sells

        /** A trainer, item or meta card by id. */
        data class Custom(val kind: String, val card: ResourceLocation) : Sells

        /** Any item. */
        data class Item(val item: ResourceLocation, val count: Int) : Sells
    }

    /** The price for a card of [rarity] (or anything else, with null). */
    fun priceFor(rarity: ResourceLocation?): List<Cost> = rarity?.let { prices[it] } ?: price

    companion object {
        /** The custom card kinds a trader can sell, as `sells` keys. */
        val CUSTOM_KINDS = listOf("trainer_card", "item_card", "meta_card")

        fun parse(
            id: ResourceLocation,
            o: JsonObject,
            rarityIds: Set<ResourceLocation>,
            boosterIds: Set<ResourceLocation>,
            customIds: Map<String, Set<ResourceLocation>>,
            itemExists: (ResourceLocation) -> Boolean,
        ): TraderOffer {
            val rolls = o.get("rolls")?.asInt ?: 1
            require(rolls in 0..16) { "rolls must be between 0 and 16" }
            val chance = o.get("chance")?.asDouble ?: 1.0
            require(chance in 0.0..1.0) { "chance must be between 0 and 1" }

            val s = o.getAsJsonObject("sells") ?: throw IllegalArgumentException("missing \"sells\"")
            val keys = s.keySet().filter { it in listOf("card", "booster", "item") + CUSTOM_KINDS }
            require(keys.size == 1) { "\"sells\" needs one of card, booster, item, trainer_card, item_card or meta_card" }
            val sells = when (val key = keys.single()) {
                "card" -> Sells.Card(RaritySpec.parse(s.getAsJsonObject("card") ?: JsonObject(), rarityIds))
                "booster" -> Sells.Booster(BoosterSource.boosterWeights(id, s.getAsJsonObject("booster") ?: JsonObject(), boosterIds))
                "item" -> {
                    val item = parseId(s.get("item").asString)
                    require(itemExists(item)) { "unknown item $item" }
                    Sells.Item(item, (s.get("count")?.asInt ?: 1).also { require(it in 1..64) { "count must be between 1 and 64" } })
                }
                else -> {
                    val card = parseId(s.get(key).asString)
                    // Meta cards come with the economy data, loaded later; an unknown one sells nothing.
                    customIds[key]?.let { known -> require(card in known) { "unknown $key $card" } }
                    Sells.Custom(key, card)
                }
            }

            fun costs(e: JsonElement, where: String): List<Cost> {
                val list = if (e.isJsonArray) e.asJsonArray.map { it.asJsonObject } else listOf(e.asJsonObject)
                require(list.size in 1..2) { "$where: one or two costs" }
                return list.map { c ->
                    val item = parseId(c.get("item")?.asString ?: throw IllegalArgumentException("$where: missing \"item\""))
                    require(itemExists(item)) { "$where: unknown item $item" }
                    val (min, max) = parseRange(c.get("count") ?: throw IllegalArgumentException("$where: missing \"count\"")).let {
                        it.start.toInt() to it.endInclusive.toInt()
                    }
                    require(min in 1..64 && max in min..64) { "$where: count must be between 1 and 64" }
                    Cost(item, min, max)
                }
            }
            val price = o.get("price")?.let { costs(it, "price") } ?: emptyList()
            val prices = o.getAsJsonObject("prices")?.entrySet()?.associate { (k, v) ->
                val rarity = parseId(k)
                require(rarity in rarityIds) { "prices: unknown rarity $rarity" }
                rarity to costs(v, "prices.$k")
            } ?: emptyMap()
            require(prices.isEmpty() || sells is Sells.Card) { "\"prices\" by rarity is only for card offers" }
            require(price.isNotEmpty() || prices.isNotEmpty()) { "missing \"price\"" }
            if (sells is Sells.Card && price.isEmpty()) {
                // Without a fallback price, every rarity the offer can sell needs one: only weights say which those are.
                val weights = sells.rarity.weights ?: throw IllegalArgumentException("a card offer without \"rarity\" weights needs \"price\"")
                weights.keys.firstOrNull { it !in prices }?.let { throw IllegalArgumentException("no price for rarity $it") }
            }

            return TraderOffer(
                id = id,
                rolls = rolls,
                chance = chance,
                sells = sells,
                price = price,
                prices = prices,
                maxUses = (o.get("max_uses")?.asInt ?: 1).coerceIn(1, 64),
                xp = (o.get("xp")?.asInt ?: 1).coerceAtLeast(0),
                priceMultiplier = (o.get("price_multiplier")?.asFloat ?: 0.05f).coerceAtLeast(0f),
            )
        }
    }
}
