package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * Replacements for retired ids, so cards players already have keep working when a pack changes its data. Files:
 * `data/<ns>/cobbleboosters/remap/<name>.json`, all merged (a later file wins for the same id):
 *
 * ```json
 * { "effects": { "luck": "card_drop_luck", "old_perk": "new_perk", "too_strong": null },
 *   "cards": { "old_trainer": "new_trainer" },
 *   "boosters": { "old_booster": "standard" } }
 * ```
 *
 * - `effects`: an effect or perk on any card becomes another (its value is the new effect's, from data), or with
 *   `null` is taken off.
 * - `cards`: a trainer, item or meta card becomes another card (with that card's effects).
 * - `boosters`: an unopened booster becomes another.
 *
 * Cards and boosters change as they load (from a chest, an inventory, a binder or a collection) and are saved changed.
 * Chains (`a` to `b`, `b` to `c`) are followed.
 */
data class Remap(
    val effects: Map<ResourceLocation, ResourceLocation?> = emptyMap(),
    val cards: Map<ResourceLocation, ResourceLocation?> = emptyMap(),
    val boosters: Map<ResourceLocation, ResourceLocation> = emptyMap(),
) {
    val isEmpty get() = effects.isEmpty() && cards.isEmpty() && boosters.isEmpty()

    /** What [effect] is now: itself, its replacement, or null if it was taken off. */
    fun effect(effect: ResourceLocation): ResourceLocation? = follow(effects, effect)

    /** What custom card [card] is now (null: it has no replacement, so it stays as it is). */
    fun card(card: ResourceLocation): ResourceLocation = follow(cards, card) ?: card

    fun booster(booster: ResourceLocation): ResourceLocation = follow(boosters, booster) ?: booster

    companion object {
        val EMPTY = Remap()

        /** Follows [map] from [id] until an id with no entry; a loop stops where it would repeat. */
        private fun follow(map: Map<ResourceLocation, ResourceLocation?>, id: ResourceLocation): ResourceLocation? {
            var current: ResourceLocation = id
            val seen = mutableSetOf(id)
            while (current in map) {
                val next = map[current] ?: return null
                if (!seen.add(next)) break
                current = next
            }
            return current
        }

        /**
         * Merges [files] (in order) into one remap. Targets must exist: [effectIds] (effects and perks), [cardIds]
         * (null: not checked, as meta cards load later) and [boosterIds]. Bad entries are reported in [errors] and left out.
         */
        fun build(
            files: Map<ResourceLocation, JsonObject>,
            effectIds: Set<ResourceLocation>,
            cardIds: Set<ResourceLocation>?,
            boosterIds: Set<ResourceLocation>,
            errors: MutableList<String>,
        ): Remap {
            val raw = mapOf("effects" to linkedMapOf<ResourceLocation, ResourceLocation?>(), "cards" to linkedMapOf(), "boosters" to linkedMapOf())
            val from = mutableMapOf<Pair<String, ResourceLocation>, ResourceLocation>()
            for ((file, o) in files) {
                for ((key, into) in raw) {
                    o.getAsJsonObject(key)?.entrySet()?.forEach { (k, v) ->
                        val source = parseId(k)
                        if (v.isJsonNull && key != "effects") {
                            errors += "remap $file: $key.$k can't be null"
                            return@forEach
                        }
                        into[source] = if (v.isJsonNull) null else parseId(v.asString)
                        from[key to source] = file
                    }
                }
            }
            // A target must exist, or be retired itself (a chain).
            val known = mapOf("effects" to effectIds, "cards" to cardIds, "boosters" to boosterIds)
            for ((key, map) in raw) {
                val ids = known[key] ?: continue
                map.entries.removeIf { (source, target) ->
                    (target != null && target !in ids && target !in map).also { bad ->
                        if (bad) errors += "remap ${from[key to source]}: $key.${source.path}: unknown $target"
                    }
                }
            }
            @Suppress("UNCHECKED_CAST")
            val boosters = raw.getValue("boosters").filterValues { it != null } as Map<ResourceLocation, ResourceLocation>
            return Remap(raw.getValue("effects"), raw.getValue("cards"), boosters)
        }
    }
}
