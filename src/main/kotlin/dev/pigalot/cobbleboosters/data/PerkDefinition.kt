package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/** How a perk's levels combine when several worn cards carry it. */
enum class PerkStacking {
    /** Levels add up (Fire Rate Up I + Fire Rate Up II = III), then stop at the perk's `max_level`. */
    SUM,

    /** Only the highest level counts. */
    HIGHEST,
}

/**
 * A perk: a named, levelled bundle of effects, shown on cards as its name and level ("Fire Rate Up II") with a
 * description, rather than as the effects it gives. File: `data/<ns>/cobbleboosters/perk/<name>.json`.
 *
 * A card stores a perk like an effect (the perk's id, with the level as its value). The level comes from the card's
 * rarity: by [levelRarities] if the perk sets them, else the rarity's `perk_level`, capped at [maxLevel]. Grade, finish
 * and shiny don't change a perk's level.
 *
 * @property levels the effects at each level, level 1 first: effect id to value. Values are absolute, not scaled by
 *   rarity, and add to the same effects from plain cards (their `cap` still applies).
 */
data class PerkDefinition(
    val id: ResourceLocation,
    val name: String?,
    val description: String?,
    val maxLevel: Int,
    val stacking: PerkStacking,
    val levels: List<Map<ResourceLocation, Double>>,
    val color: Int?,
    /** The lowest rarity for each level, level 1 first (empty: use each rarity's `perk_level`). */
    val levelRarities: List<ResourceLocation> = emptyList(),
) {
    /** The effects at [level] (clamped to 1..[maxLevel]). */
    fun effectsAt(level: Int): Map<ResourceLocation, Double> = levels[level.coerceIn(1, maxLevel) - 1]

    /** This perk's level on a card of [rarity]; 0 if the rarity is below the first entry of [levelRarities]. */
    fun levelAt(rarity: Rarity, raritiesById: Map<ResourceLocation, Rarity>): Int {
        if (levelRarities.isEmpty()) return rarity.perkLevel.coerceIn(1, maxLevel)
        return levelRarities.take(maxLevel).count { (raritiesById[it]?.order ?: Int.MAX_VALUE) <= rarity.order }
    }

    companion object {
        /**
         * Either `levels` (a list of effect maps, one per level) or `per_level` (one effect map, multiplied by the level)
         * with `max_level`. `max_level` defaults to the number of `levels` and can't be more than that.
         */
        fun parse(
            id: ResourceLocation,
            o: JsonObject,
            effectIds: Set<ResourceLocation>,
            raritiesById: Map<ResourceLocation, Rarity> = emptyMap(),
        ): PerkDefinition {
            fun effects(obj: JsonObject): Map<ResourceLocation, Double> = obj.entrySet().associate { (k, v) ->
                val effect = parseId(k)
                require(effect in effectIds) { "unknown effect $effect" }
                effect to v.asDouble
            }

            val listed = o.getAsJsonArray("levels")?.map { effects(it.asJsonObject) }
            val perLevel = o.getAsJsonObject("per_level")?.let(::effects)
            val levels = when {
                listed != null -> listed
                perLevel != null -> {
                    val max = o.get("max_level")?.asInt ?: throw IllegalArgumentException("\"per_level\" needs \"max_level\"")
                    require(max >= 1) { "max_level must be at least 1" }
                    (1..max).map { n -> perLevel.mapValues { (_, v) -> Math.round(v * n * 1_000_000) / 1_000_000.0 } }
                }
                else -> throw IllegalArgumentException("needs \"levels\" or \"per_level\"")
            }
            require(levels.isNotEmpty()) { "\"levels\" is empty" }
            val maxLevel = o.get("max_level")?.asInt ?: levels.size
            require(maxLevel in 1..levels.size) { "max_level must be between 1 and the number of levels (${levels.size})" }
            // "level_rarities": ["common", "rare", "ultra_rare"]: level I from Common, II from Rare, III from Ultra Rare.
            val levelRarities = o.getAsJsonArray("level_rarities")?.map { parseId(it.asString) } ?: emptyList()
            if (levelRarities.isNotEmpty()) {
                require(levelRarities.size == maxLevel) { "level_rarities needs one rarity per level ($maxLevel)" }
                val orders = levelRarities.map { r -> raritiesById[r]?.order ?: throw IllegalArgumentException("unknown rarity $r") }
                require(orders.zipWithNext().all { (a, b) -> a <= b }) { "level_rarities must go from lower to higher rarities" }
            }
            return PerkDefinition(
                id = id,
                name = o.get("name")?.asString,
                description = o.get("description")?.asString,
                maxLevel = maxLevel,
                stacking = o.get("stacking")?.asString?.let { s ->
                    PerkStacking.entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
                        ?: throw IllegalArgumentException("stacking must be \"sum\" or \"highest\", not \"$s\"")
                } ?: PerkStacking.SUM,
                levels = levels,
                color = o.get("color")?.asString?.removePrefix("#")?.toInt(16),
                levelRarities = levelRarities,
            )
        }
    }
}
