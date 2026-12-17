package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation
import kotlin.random.Random

/**
 * Which rarity a card gets: picked from [weights] when they are set, else from the normal rarity weights limited to
 * [min]..[max]. With none of them, the species rolls its own rarity. Booster slots and card drop rules use it.
 */
data class RaritySpec(
    val weights: Map<ResourceLocation, Int>? = null,
    val min: ResourceLocation? = null,
    val max: ResourceLocation? = null,
) {
    /** True when the spec picks nothing (the species rolls its own rarity). */
    val isAny get() = weights == null && min == null && max == null

    /** A rarity from this spec, or null to let the species roll its own (or when its rarities are all unknown). */
    fun pick(data: CardDataSet, random: Random): Rarity? {
        weights?.let { w ->
            val options = w.mapNotNull { (id, weight) -> data.raritiesById[id]?.let { it to weight.toDouble() } }
            return Weighted.pick(options, random) { it.second }?.first
        }
        if (isAny) return null
        val lo = min?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        val hi = max?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        return Weighted.pick(data.rarities.filter { it.order in lo..hi && it.weight > 0 }, random) { it.weight.toDouble() }
    }

    companion object {
        val ANY = RaritySpec()

        /** Reads `rarity` (weights), `min_rarity` and `max_rarity` from [o]. An unknown rarity throws. */
        fun parse(o: JsonObject, rarityIds: Set<ResourceLocation>): RaritySpec {
            fun rarity(s: String) = parseId(s).also { require(it in rarityIds) { "unknown rarity $it" } }
            return RaritySpec(
                weights = o.getAsJsonObject("rarity")?.entrySet()?.associate { (k, v) -> rarity(k) to v.asInt },
                min = o.get("min_rarity")?.asString?.let(::rarity),
                max = o.get("max_rarity")?.asString?.let(::rarity),
            )
        }
    }
}
