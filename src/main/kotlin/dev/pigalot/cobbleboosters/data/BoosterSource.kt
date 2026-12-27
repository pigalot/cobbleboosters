package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * Where boosters come from besides commands, shops and crafting. File: `data/<ns>/cobbleboosters/booster_source/<name>.json`.
 *
 * Two kinds:
 * - loot tables: `tables` (ids, or patterns where `*` matches anything, such as every chest table), less any in `exclude`; each time one of
 *   them is rolled (a chest opened, a gacha capsule opened, ...) there is a `chance` of a booster;
 * - battles: `"trigger": "npc_battle_win"`, a `chance` for each player who wins a battle against an NPC trainer.
 *
 * `boosters` picks which booster by weight; a key with `*` (`"generation_*"`) gives that weight to each booster it
 * matches.
 */
data class BoosterSource(
    val id: ResourceLocation,
    val tables: List<Regex>,
    val exclude: List<Regex>,
    val trigger: Trigger,
    val chance: Double,
    /** Booster id to weight, with patterns already expanded. */
    val boosters: Map<ResourceLocation, Int>,
    /** Dimensions the source works in (`dimensions` / `exclude_dimensions`): where the chest is, or the battle. */
    val dimensions: DimensionFilter = DimensionFilter.ALL,
) {
    enum class Trigger { LOOT, NPC_BATTLE_WIN }

    fun matchesTable(table: ResourceLocation): Boolean {
        val s = table.toString()
        return tables.any { it.matches(s) } && exclude.none { it.matches(s) }
    }

    companion object {
        /** A table pattern (`*` matches anything) to a regex; a pattern without a namespace means `minecraft:`. */
        fun pattern(p: String): Regex {
            val full = if (':' in p) p else "minecraft:$p"
            return Regex(full.split('*').joinToString(".*") { Regex.escape(it) })
        }

        /**
         * Booster id to weight from [weights]; a key with `*` gives that weight to each booster it matches (a key
         * without a namespace is in [id]'s). Unknown boosters, and no positive weight, throw.
         */
        fun boosterWeights(id: ResourceLocation, weights: JsonObject, boosterIds: Set<ResourceLocation>): Map<ResourceLocation, Int> {
            val boosters = linkedMapOf<ResourceLocation, Int>()
            for ((key, value) in weights.entrySet()) {
                val weight = value.asInt
                if ('*' in key) {
                    val regex = pattern(if (':' in key) key else "${id.namespace}:$key")
                    val matched = boosterIds.filter { regex.matches(it.toString()) }
                    require(matched.isNotEmpty()) { "no booster matches \"$key\"" }
                    matched.forEach { boosters[it] = weight }
                } else {
                    val booster = parseId(key)
                    require(booster in boosterIds) { "unknown booster $booster" }
                    boosters[booster] = weight
                }
            }
            require(boosters.values.any { it > 0 }) { "booster weights need a positive weight" }
            return boosters
        }

        fun parse(id: ResourceLocation, o: JsonObject, boosterIds: Set<ResourceLocation>): BoosterSource {
            val trigger = when (val t = o.get("trigger")?.asString ?: "loot") {
                "loot" -> Trigger.LOOT
                "npc_battle_win" -> Trigger.NPC_BATTLE_WIN
                else -> throw IllegalArgumentException("trigger must be loot or npc_battle_win, not \"$t\"")
            }
            val tables = o.getAsJsonArray("tables")?.map { pattern(it.asString) } ?: emptyList()
            require(trigger != Trigger.LOOT || tables.isNotEmpty()) { "a loot booster source needs \"tables\"" }
            val chance = o.get("chance")?.asDouble ?: throw IllegalArgumentException("missing \"chance\"")
            require(chance in 0.0..1.0) { "chance must be between 0 and 1" }
            val boosters = boosterWeights(id, o.getAsJsonObject("boosters") ?: throw IllegalArgumentException("missing \"boosters\""), boosterIds)
            return BoosterSource(
                id = id,
                tables = tables,
                exclude = o.getAsJsonArray("exclude")?.map { pattern(it.asString) } ?: emptyList(),
                trigger = trigger,
                chance = chance,
                boosters = boosters,
                dimensions = DimensionFilter.parse(o),
            )
        }
    }
}
