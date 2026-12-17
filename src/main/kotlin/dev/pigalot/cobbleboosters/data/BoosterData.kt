package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * One slot group in a booster: [count] cards, each with a rarity picked from [rarityWeights] (explicit), or from the
 * normal rarity weights limited to [minRarity]..[maxRarity].
 *
 * A `"kind": "trainer"` slot gives trainer cards instead (picked by their `weight`, optionally only from
 * [trainerCards]; the rarity fields then filter by the trainer card's own rarity). Each card in the slot appears
 * with probability [chance].
 */
data class BoosterSlot(
    val count: Int,
    val rarityWeights: Map<ResourceLocation, Int>?,
    val minRarity: ResourceLocation?,
    val maxRarity: ResourceLocation?,
    val trainer: Boolean = false,
    val trainerCards: List<ResourceLocation>? = null,
    val chance: Double = 1.0,
    /** `"kind": "item"`: like trainer slots, but item cards (`trainer_cards` then lists item card ids). */
    val itemCard: Boolean = false,
    /** `"kind": "meta"`: meta cards (`meta_cards` lists ids). */
    val metaCard: Boolean = false,
)

/** Multiplies the pick weight of species matching [selector] (e.g. make legendaries rarer in a pack). */
data class SpeciesWeight(val selector: SpeciesSelector, val multiplier: Double)

/**
 * A booster pack, from `data/<ns>/cobbleboosters/booster/<name>.json` or expanded from a booster generator.
 *
 * @property name English display name when there is no lang entry `cobbleboosters.booster.<ns>.<name>`.
 * @property cover species shown on the default pack art (null: picked from the pack's species).
 */
data class BoosterDefinition(
    val id: ResourceLocation,
    val name: String?,
    val selector: SpeciesSelector,
    val slots: List<BoosterSlot>,
    val weights: List<SpeciesWeight>,
    val duplicates: Boolean,
    val color: Int,
    val cover: ResourceLocation?,
) {
    val cardCount get() = slots.sumOf { it.count }

    companion object {
        /** 3 commons, 1 uncommon, 1 rare or better. */
        val DEFAULT_SLOTS = listOf(
            BoosterSlot(3, mapOf(parseId("common") to 1), null, null),
            BoosterSlot(1, mapOf(parseId("uncommon") to 1), null, null),
            BoosterSlot(1, null, parseId("rare"), null),
        )

        fun parse(id: ResourceLocation, o: JsonObject, rarityIds: Set<ResourceLocation>): BoosterDefinition {
            fun rarity(s: String) = parseId(s).also { require(it in rarityIds) { "unknown rarity $it" } }
            val slots = o.getAsJsonArray("slots")?.map { el ->
                val s = el.asJsonObject
                val kind = s.get("kind")?.asString ?: "pokemon"
                require(kind in setOf("pokemon", "trainer", "item", "meta")) { "slot kind must be pokemon, trainer, item or meta" }
                val chance = s.get("chance")?.asDouble ?: 1.0
                require(chance in 0.0..1.0) { "slot chance must be between 0 and 1" }
                BoosterSlot(
                    count = s.get("count")?.asInt ?: 1,
                    rarityWeights = s.getAsJsonObject("rarity")?.entrySet()?.associate { (k, v) -> rarity(k) to v.asInt },
                    minRarity = s.get("min_rarity")?.asString?.let(::rarity),
                    maxRarity = s.get("max_rarity")?.asString?.let(::rarity),
                    trainer = kind == "trainer",
                    trainerCards = (s.getAsJsonArray("trainer_cards") ?: s.getAsJsonArray("item_cards") ?: s.getAsJsonArray("meta_cards"))
                        ?.map { parseId(it.asString) },
                    chance = chance,
                    itemCard = kind == "item",
                    metaCard = kind == "meta",
                )
            }
                ?: DEFAULT_SLOTS.filter { slot ->
                    slot.rarityWeights.orEmpty().keys.all { it in rarityIds } &&
                        (slot.minRarity == null || slot.minRarity in rarityIds)
                }
            require(slots.isNotEmpty() && slots.all { it.count > 0 }) { "a booster needs at least one slot with count > 0" }
            return BoosterDefinition(
                id = id,
                name = o.get("name")?.asString,
                selector = o.get("species")?.let(SpeciesSelector::parse) ?: SpeciesSelector.Always,
                slots = slots,
                weights = o.getAsJsonArray("weights")?.map { w ->
                    val wo = w.asJsonObject
                    SpeciesWeight(SpeciesSelector.parse(wo.get("selector")), wo.get("multiplier")?.asDouble ?: 1.0)
                } ?: emptyList(),
                duplicates = o.get("duplicates")?.asBoolean ?: false,
                color = o.get("color")?.asString?.removePrefix("#")?.toInt(16) ?: 0x8A8A8A,
                cover = o.get("cover")?.asString?.let { if (':' in it) ResourceLocation.parse(it) else ResourceLocation.fromNamespaceAndPath("cobblemon", it) },
            )
        }
    }
}

/**
 * Expands one template into many boosters: `data/<ns>/cobbleboosters/booster_generator/<name>.json`.
 *
 * ```json
 * { "for_each": "type", "id_format": "type_%s", "name_format": "%s Booster", "template": { ... booster fields ... } }
 * ```
 * - `for_each`: `type`, `generation`, `egg_group` or `label`.
 * - `values`: optional list; default is every known value (all types, generations 1-9, all egg groups). Required for `label`.
 * - The species selector of each generated booster is `{<key>: value}`, combined (all of) with the template's `species`.
 * - `colors`: optional value -> colour map; types default to their usual colours.
 * - `covers`: optional value -> cover species map.
 */
object BoosterGenerator {
    val TYPE_COLORS = mapOf(
        "normal" to "#A8A77A", "fire" to "#EE8130", "water" to "#6390F0", "grass" to "#7AC74C", "electric" to "#F7D02C",
        "ice" to "#96D9D6", "fighting" to "#C22E28", "poison" to "#A33EA1", "ground" to "#E2BF65", "flying" to "#A98FF3",
        "psychic" to "#F95587", "bug" to "#A6B91A", "rock" to "#B6A136", "ghost" to "#735797", "dragon" to "#6F35FC",
        "dark" to "#705746", "steel" to "#B7B7CE", "fairy" to "#D685AD",
    )

    /** Values for `for_each` when the file doesn't list them. Egg groups are filled in from Cobblemon at runtime. */
    fun defaultValues(kind: String, eggGroups: List<String>): List<String> = when (kind) {
        "type" -> TYPE_COLORS.keys.toList()
        "generation" -> (1..9).map(Int::toString)
        "egg_group" -> eggGroups
        else -> throw IllegalArgumentException("for_each \"$kind\" needs a \"values\" list")
    }

    private fun display(kind: String, value: String) = when (kind) {
        "generation" -> "Generation $value"
        else -> value.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    }

    /** Returns (booster id, booster JSON) pairs ready for [BoosterDefinition.parse]. */
    fun expand(id: ResourceLocation, o: JsonObject, eggGroups: List<String>): List<Pair<ResourceLocation, JsonObject>> {
        val kind = o.get("for_each")?.asString ?: throw IllegalArgumentException("missing \"for_each\"")
        require(kind in setOf("type", "generation", "egg_group", "label")) { "for_each must be type, generation, egg_group or label" }
        val values = o.getAsJsonArray("values")?.map { it.asString.lowercase() } ?: defaultValues(kind, eggGroups)
        val template = o.getAsJsonObject("template") ?: JsonObject()
        val idFormat = o.get("id_format")?.asString ?: "${id.path}_%s"
        val nameFormat = o.get("name_format")?.asString ?: "%s Booster"
        val colors = o.getAsJsonObject("colors")?.entrySet()?.associate { (k, v) -> k.lowercase() to v.asString }.orEmpty()
        val covers = o.getAsJsonObject("covers")?.entrySet()?.associate { (k, v) -> k.lowercase() to v.asString }.orEmpty()

        return values.map { value ->
            val booster = template.deepCopy()
            // Built as JSON objects, not text, so any value (quotes, backslashes) stays a plain string.
            val own = JsonObject()
            if (kind == "generation") {
                own.addProperty(kind, value.toIntOrNull() ?: throw IllegalArgumentException("generation \"$value\" is not a number"))
            } else {
                own.addProperty(kind, value)
            }
            val base: JsonElement? = template.get("species")
            val species = if (base == null) {
                own
            } else {
                JsonObject().also { all ->
                    all.add(
                        "all_of",
                        JsonArray().also {
                            it.add(own)
                            it.add(base)
                        }
                    )
                }
            }
            booster.add("species", species)
            if (!booster.has("name")) booster.addProperty("name", nameFormat.format(display(kind, value)))
            val color = colors[value] ?: if (kind == "type") TYPE_COLORS[value] else null
            if (color != null && !booster.has("color")) booster.addProperty("color", color)
            covers[value]?.let { booster.addProperty("cover", it) }
            ResourceLocation.fromNamespaceAndPath(id.namespace, idFormat.format(value)) to booster
        }
    }
}
