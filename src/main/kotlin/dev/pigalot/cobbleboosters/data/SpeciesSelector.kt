package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** The parts of a Cobblemon species that card data can select on. Kept plain so it can be unit tested. */
data class SpeciesInfo(
    val id: String,
    val types: Set<String>,
    val labels: Set<String>,
    val eggGroups: Set<String>,
    /** The species' Cobblemon forms (Showdown form id) and each form's types. */
    val forms: Map<String, Set<String>> = emptyMap(),
) {
    /** This species as its form [form] (that form's types), or as it is for the base form or an unknown one. */
    fun withForm(form: String?): SpeciesInfo = form?.let { forms[it] }?.let { copy(types = it) } ?: this
}

/**
 * Picks which species a pool or rule applies to.
 *
 * JSON forms (an object; several keys in one object must all match):
 * - `{"always": true}`
 * - `{"type": "fire"}` or `{"type": ["fire", "dragon"]}` (any of)
 * - `{"label": "legendary"}` (Cobblemon species labels)
 * - `{"generation": 1}` or `{"generation": [1, 2]}` (same as label `gen1`, `gen2`)
 * - `{"egg_group": "dragon"}` (Cobblemon egg groups, lower case: `water_1`, `human_like`, ...)
 * - `{"species": "charizard"}` or a list (namespace defaults to `cobblemon`)
 * - `{"any_of": [...]}`, `{"all_of": [...]}`, `{"not": {...}}`
 */
sealed interface SpeciesSelector {
    fun test(s: SpeciesInfo): Boolean

    data object Always : SpeciesSelector {
        override fun test(s: SpeciesInfo) = true
    }

    data class Type(val types: Set<String>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = s.types.any { it in types }
    }

    data class Label(val labels: Set<String>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = s.labels.any { it in labels }
    }

    data class EggGroup(val groups: Set<String>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = s.eggGroups.any { it in groups }
    }

    data class Species(val ids: Set<String>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = s.id in ids
    }

    data class AnyOf(val selectors: List<SpeciesSelector>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = selectors.any { it.test(s) }
    }

    data class AllOf(val selectors: List<SpeciesSelector>) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = selectors.all { it.test(s) }
    }

    data class Not(val selector: SpeciesSelector) : SpeciesSelector {
        override fun test(s: SpeciesInfo) = !selector.test(s)
    }

    companion object {
        fun parse(json: JsonElement): SpeciesSelector {
            require(json.isJsonObject) { "selector must be an object, got $json" }
            val obj = json.asJsonObject
            require(obj.size() > 0) { "selector is empty" }
            val parts = obj.entrySet().map { (key, value) -> parseKey(key, value) }
            return parts.singleOrNull() ?: AllOf(parts)
        }

        private fun parseKey(key: String, value: JsonElement): SpeciesSelector = when (key) {
            "always" -> {
                require(value.asBoolean) { "\"always\" must be true" }
                Always
            }
            "type" -> Type(strings(value))
            "label" -> Label(strings(value))
            // Cobblemon labels every species with its generation: gen1 .. gen9.
            "generation" -> Label(strings(value).map { "gen$it" }.toSet())
            "egg_group" -> EggGroup(strings(value))
            "species" -> Species(strings(value).map { if (':' in it) it else "cobblemon:$it" }.toSet())
            "any_of" -> AnyOf(value.asJsonArray.map(::parse))
            "all_of" -> AllOf(value.asJsonArray.map(::parse))
            "not" -> Not(parse(value))
            else -> throw IllegalArgumentException("unknown selector key \"$key\"")
        }

        private fun strings(value: JsonElement): Set<String> =
            if (value.isJsonArray) {
                value.asJsonArray.map { it.asString.lowercase() }.toSet()
            } else {
                setOf(value.asString.lowercase())
            }

        fun JsonObject.selector(key: String = "selector"): SpeciesSelector =
            get(key)?.let(::parse) ?: throw IllegalArgumentException("missing \"$key\"")
    }
}
