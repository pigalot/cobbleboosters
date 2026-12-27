package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * Which dimensions something works in: `"dimensions"` (ids or `*` patterns; without it, every dimension) less
 * `"exclude_dimensions"`. A pattern without a namespace means `minecraft:` (`"the_nether"`). Used by card drops,
 * booster sources and set drop marks, so each planet of a pack can drop its own cards.
 */
data class DimensionFilter(val include: List<Regex>?, val exclude: List<Regex>) {
    fun test(dimension: ResourceLocation): Boolean {
        val s = dimension.toString()
        return (include == null || include.any { it.matches(s) }) && exclude.none { it.matches(s) }
    }

    val isAll: Boolean get() = include == null && exclude.isEmpty()

    companion object {
        val ALL = DimensionFilter(null, emptyList())

        fun parse(o: JsonObject, key: String = "dimensions", excludeKey: String = "exclude_dimensions"): DimensionFilter {
            fun list(k: String): List<Regex>? = o.get(k)?.let { el ->
                val items = if (el.isJsonArray) el.asJsonArray.map { it.asString } else listOf(el.asString)
                require(items.isNotEmpty()) { "\"$k\" is empty" }
                items.map(BoosterSource::pattern)
            }
            return DimensionFilter(list(key), list(excludeKey).orEmpty())
        }
    }
}
