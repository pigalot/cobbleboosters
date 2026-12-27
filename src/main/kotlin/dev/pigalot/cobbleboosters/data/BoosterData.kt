package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

/**
 * One slot group in a booster: [count] cards of [kind], each appearing with probability [chance].
 *
 * Pokémon slots get a rarity from [rarity]. Hand-made kinds (trainer, item, meta) pick a card by its `weight`, from
 * [cards] if listed (else any of that kind); [rarity] then filters by the card's own rarity.
 */
data class BoosterSlot(
    val count: Int,
    val rarity: RaritySpec = RaritySpec.ANY,
    val kind: Kind = Kind.POKEMON,
    /** Hand-made kinds: the card ids to pick from (null: any card of the kind). */
    val cards: List<ResourceLocation>? = null,
    val chance: Double = 1.0,
) {
    /** `"kind"` in the slot; [listKey] is the key that lists its card ids. */
    enum class Kind(val id: String, val listKey: String?) {
        POKEMON("pokemon", null),
        TRAINER("trainer", "trainer_cards"),
        ITEM("item", "item_cards"),
        META("meta", "meta_cards");

        companion object {
            fun of(s: String) = entries.firstOrNull { it.id == s }
                ?: throw IllegalArgumentException("slot kind must be ${entries.joinToString { it.id }}, not \"$s\"")
        }
    }
}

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
    /** The booster's god pack: a chance that it opens as one. null: only a God Pack Charm makes it one (see [GodPack.DEFAULT]). */
    val godPack: GodPack? = null,
    /** A set booster: its Pokémon cards come from this set's slots and are marked with it. */
    val set: ResourceLocation? = null,
) {
    val cardCount get() = slots.sumOf { it.count }

    companion object {
        /** 3 commons, 1 uncommon, 1 rare or better. */
        val DEFAULT_SLOTS = listOf(
            BoosterSlot(3, RaritySpec(weights = mapOf(parseId("common") to 1))),
            BoosterSlot(1, RaritySpec(weights = mapOf(parseId("uncommon") to 1))),
            BoosterSlot(1, RaritySpec(min = parseId("rare"))),
        )

        /**
         * [cardIds]: the known card ids of each hand-made kind, to check slot lists against. A kind left out is not
         * checked here (meta cards are economy data, loaded later: see [CardDataSet.checkMetaSlots]). [skipped]: ids
         * left out quietly because a mod they need is missing; a slot list drops them without an error.
         */
        fun parse(
            id: ResourceLocation,
            o: JsonObject,
            rarityIds: Set<ResourceLocation>,
            cardIds: Map<BoosterSlot.Kind, Set<ResourceLocation>> = emptyMap(),
            skipped: Map<BoosterSlot.Kind, Set<ResourceLocation>> = emptyMap(),
        ): BoosterDefinition {
            val slots = o.getAsJsonArray("slots")?.mapIndexed { i, el ->
                located("slot", i) {
                    val s = el.asJsonObject
                    val kind = BoosterSlot.Kind.of(s.get("kind")?.asString ?: "pokemon")
                    val chance = s.get("chance")?.asDouble ?: 1.0
                    require(chance in 0.0..1.0) { "slot chance must be between 0 and 1" }
                    for (other in BoosterSlot.Kind.entries) {
                        val key = other.listKey ?: continue
                        require(other == kind || !s.has(key)) { "\"$key\" only goes with \"kind\": \"${other.id}\"" }
                    }
                    val cards = kind.listKey?.let { s.getAsJsonArray(it) }?.map { parseId(it.asString) }?.let { listed ->
                        val known = cardIds[kind] ?: return@let listed
                        val quiet = skipped[kind].orEmpty()
                        listed.filter { card ->
                            require(card in known || card in quiet) { "unknown ${kind.id} card $card" }
                            card !in quiet
                        }
                    }
                    BoosterSlot(
                        count = s.get("count")?.asInt ?: 1,
                        rarity = RaritySpec.parse(s, rarityIds),
                        kind = kind,
                        cards = cards,
                        chance = chance,
                    )
                }
            }
                ?: DEFAULT_SLOTS.filter { slot ->
                    slot.rarity.weights.orEmpty().keys.all { it in rarityIds } &&
                        (slot.rarity.min == null || slot.rarity.min in rarityIds)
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
                color = o.get("color")?.asString?.let(::parseColor) ?: 0x8A8A8A,
                cover = o.get("cover")?.asString?.let { if (':' in it) ResourceLocation.parse(it) else ResourceLocation.fromNamespaceAndPath("cobblemon", it) },
                godPack = o.getAsJsonObject("god_pack")?.let { GodPack.parse(it, rarityIds) },
                set = o.get("set")?.asString?.let(::parseId),
            )
        }
    }
}

/**
 * A god pack: every Pokémon card in the booster gets a rarity from [rarity] (instead of its slot's) and, with [shiny],
 * is shiny. Trainer, item and meta card slots are unchanged. In a booster file: `"god_pack": { "chance": 0.01, "rarity":
 * { "ultra_rare": 3, ... }, "shiny": true }`.
 */
data class GodPack(val chance: Double, val rarity: RaritySpec, val shiny: Boolean) {
    companion object {
        /** Used when a God Pack Charm is put on a booster that has no god pack of its own. */
        val DEFAULT = GodPack(
            chance = 0.0,
            rarity = RaritySpec(
                weights = mapOf(
                    parseId("double_rare") to 30,
                    parseId("ultra_rare") to 30,
                    parseId("illustration_rare") to 20,
                    parseId("special_illustration_rare") to 15,
                    parseId("hyper_rare") to 5,
                ),
            ),
            shiny = true,
        )

        fun parse(o: JsonObject, rarityIds: Set<ResourceLocation>): GodPack {
            val chance = o.get("chance")?.asDouble ?: 0.0
            require(chance in 0.0..1.0) { "god_pack chance must be between 0 and 1" }
            val rarity = RaritySpec.parse(o, rarityIds)
            require(!rarity.isAny) { "god_pack needs \"rarity\" weights or a \"min_rarity\"" }
            return GodPack(chance, rarity, o.get("shiny")?.asBoolean ?: true)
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
