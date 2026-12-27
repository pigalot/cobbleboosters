package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.SpeciesSelector.Companion.selector
import dev.pigalot.cobbleboosters.effect.EffectTypes
import net.minecraft.resources.ResourceLocation
import java.util.concurrent.ConcurrentHashMap

/** Parses an id; a bare name gets the `cobbleboosters` namespace. */
fun parseId(s: String): ResourceLocation =
    if (':' in s) ResourceLocation.parse(s) else ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, s)

/** Parses a hex colour, `"#RRGGBB"` (the `#` is optional). Throws [IllegalArgumentException] on anything else. */
fun parseColor(s: String): Int =
    s.removePrefix("#").toIntOrNull(16) ?: throw IllegalArgumentException("colour must be hex like \"#RRGGBB\", not \"$s\"")

/** A value or value range: `0.05` (fixed) or `[0.02, 0.05]` (either order). */
fun parseRange(el: JsonElement): ClosedFloatingPointRange<Double> =
    if (el.isJsonArray) {
        val a = el.asJsonArray[0].asDouble
        val b = el.asJsonArray[1].asDouble
        minOf(a, b)..maxOf(a, b)
    } else {
        el.asDouble..el.asDouble
    }

/**
 * A card rarity, loaded from `data/<ns>/cobbleboosters/rarity/<name>.json`.
 *
 * @property order rank, lowest first. Gating and `min_rarity` compare this.
 * @property weight relative chance when a card's rarity is rolled. 0 = never rolled (command only).
 * @property effectRolls how many effects a card of this rarity rolls.
 * @property effectScale multiplier on an effect's `value` at this rarity.
 * @property perkLevel the level of a perk on a card of this rarity (capped at the perk's `max_level`).
 * @property reveal how the booster reveal shows a card of this rarity.
 */
data class Rarity(
    val id: ResourceLocation,
    val order: Int,
    val weight: Int,
    val effectRolls: Int,
    val effectScale: Double,
    val color: Int,
    val symbol: String,
    val perkLevel: Int = 1,
    val reveal: RevealStyle = RevealStyle.NONE,
    /** What a card of this rarity scores in a set's rarity score (see SetProgress). */
    val setWeight: Double = 1.0,
) {
    companion object {
        fun parse(id: ResourceLocation, o: JsonObject) = Rarity(
            id = id,
            order = o.get("order")?.asInt ?: throw IllegalArgumentException("missing \"order\""),
            weight = o.get("weight")?.asInt ?: 0,
            effectRolls = o.get("effect_rolls")?.asInt ?: 1,
            effectScale = o.get("effect_scale")?.asDouble ?: 1.0,
            color = o.get("color")?.asString?.let(::parseColor) ?: 0xFFFFFF,
            symbol = o.get("symbol")?.asString ?: "",
            perkLevel = (o.get("perk_level")?.asInt ?: 1).also { require(it >= 1) { "perk_level must be at least 1" } },
            reveal = o.get("reveal")?.asString?.let { r ->
                RevealStyle.entries.firstOrNull { it.name.equals(r, ignoreCase = true) }
                    ?: throw IllegalArgumentException("reveal must be none, glow or pulse, not \"$r\"")
            } ?: RevealStyle.NONE,
            setWeight = (o.get("set_weight")?.asDouble ?: 1.0).also { require(it >= 0) { "set_weight can't be negative" } },
        )
    }
}

/** How the booster reveal shows a card of a rarity: plainly, or with a short pause and a glow (pulsing for the best). */
enum class RevealStyle { NONE, GLOW, PULSE }

enum class ValueFormat { PERCENT, FLAT }

/**
 * An effect a card can carry, loaded from `data/<ns>/cobbleboosters/effect/<name>.json`.
 *
 * `type` picks the handler (see EffectTypes). `params` is the whole JSON object, read by that handler.
 * `cap` limits the total from all cards in a binder (by absolute value).
 *
 * Values are fixed, not rolled: at a rarity the effect is worth [values] for that rarity if listed, else
 * [value] x the rarity's `effect_scale`, rounded to [step]. Two cards with the same effect, rarity, grade and finish
 * always have the same value, and a change here applies to every card already made.
 */
data class EffectDefinition(
    val id: ResourceLocation,
    val type: ResourceLocation,
    val cap: Double?,
    val format: ValueFormat,
    val params: JsonObject,
    /** How many cards count (null = config default, 0 = no limit). */
    val maxCards: Int? = null,
    /** Weight of each further card (null = config default). */
    val falloff: Double? = null,
    /** Value at a rarity with `effect_scale` 1 (null: only the rarities in [values], or legacy pool ranges). */
    val value: Double? = null,
    /** Fixed values for particular rarities, overriding [value]. */
    val values: Map<ResourceLocation, Double> = emptyMap(),
    /** Rounding step (null: 0.25% for percent effects, 0.05 for flat ones). */
    val step: Double? = null,
    /** Optional `elemental_type` (lower case): the effect only counts for Pokémon of that type. */
    val elementalType: String? = null,
    /** A downside (`"curse": true`): shown in red. */
    val curse: Boolean = false,
    /** Tied to a set (`"set"`): off until the player reaches its level, then scaled (see SetGate). */
    val setGate: SetGate? = null,
) {
    /** Whether the definition gives values (rather than leaving them to legacy pool ranges). */
    val hasValues: Boolean get() = value != null || values.isNotEmpty()

    /** This effect's value on a card of [rarity], or null if it has none there. */
    fun valueAt(rarity: Rarity): Double? {
        values[rarity.id]?.let { return it }
        val base = value ?: return null
        val s = step ?: if (format == ValueFormat.PERCENT) 0.0025 else 0.05
        val steps = Math.round(base * rarity.effectScale / s)
        // Clean up float error (0.0025 * 3 = 0.007500000000000001).
        return Math.round(steps * s * 1_000_000) / 1_000_000.0
    }

    companion object {
        fun parse(id: ResourceLocation, o: JsonObject): EffectDefinition {
            val stacking = o.getAsJsonObject("stacking")
            val falloff = stacking?.get("falloff")?.asDouble
            require(falloff == null || falloff in 0.0..1.0) { "stacking.falloff must be between 0 and 1" }
            return EffectDefinition(
                id = id,
                type = parseId(o.get("type")?.asString ?: throw IllegalArgumentException("missing \"type\"")),
                cap = o.get("cap")?.asDouble,
                format = o.get("format")?.asString?.let { ValueFormat.valueOf(it.uppercase()) } ?: ValueFormat.FLAT,
                params = o,
                maxCards = stacking?.get("max_cards")?.asInt,
                falloff = falloff,
                value = o.get("value")?.asDouble,
                values = o.getAsJsonObject("values")?.entrySet()?.associate { (k, v) -> parseId(k) to v.asDouble } ?: emptyMap(),
                step = o.get("step")?.asDouble?.also { require(it > 0) { "step must be above 0" } },
                curse = o.get("curse")?.asBoolean ?: false,
                setGate = o.get("set")?.let(SetGate::parse),
                elementalType = o.get("elemental_type")?.let { t ->
                    require(t.isJsonPrimitive && t.asJsonPrimitive.isString) { "elemental_type must be one type name, like \"fire\"" }
                    t.asString.lowercase()
                },
            )
        }
    }
}

/** Limits which rarities a species can roll. File: `data/<ns>/cobbleboosters/species_rule/<name>.json`. */
data class SpeciesRule(
    val id: ResourceLocation,
    val selector: SpeciesSelector,
    val minRarity: ResourceLocation?,
    val maxRarity: ResourceLocation?,
) {
    companion object {
        fun parse(id: ResourceLocation, o: JsonObject) = SpeciesRule(
            id = id,
            selector = o.selector(),
            minRarity = o.get("min_rarity")?.asString?.let(::parseId),
            maxRarity = o.get("max_rarity")?.asString?.let(::parseId),
        )
    }
}

/** One effect (or perk) a pool can give, with its value range for each rarity that allows it (a perk's: its level). */
data class PoolEntry(
    val effect: ResourceLocation,
    val weight: Int,
    val ranges: Map<ResourceLocation, ClosedFloatingPointRange<Double>>,
    /** Only rolled as a foil effect (when a card gets a foil finish); never as a normal effect. */
    val foilOnly: Boolean = false,
    /** Given to every matching card that can have it at its rarity, on top of the `effect_rolls` picks. */
    val guaranteed: Boolean = false,
    /** Only for cards marked with this set (`"set"` on the entry). */
    val set: ResourceLocation? = null,
)

/** A pool of effects for the species its selector matches. File: `data/<ns>/cobbleboosters/effect_pool/<name>.json`. */
data class EffectPool(
    val id: ResourceLocation,
    val selector: SpeciesSelector,
    val entries: List<PoolEntry>,
    /** Only for cards marked with this set (`"set"` on the pool). */
    val set: ResourceLocation? = null,
)

/** Everything loaded from data, cross-checked. Immutable; replaced as a whole on /reload. */
class CardDataSet(
    rarities: List<Rarity>,
    val effects: Map<ResourceLocation, EffectDefinition>,
    val pools: List<EffectPool>,
    val rules: List<SpeciesRule>,
    val boosters: Map<ResourceLocation, BoosterDefinition> = emptyMap(),
    val cardDrops: List<CardDropRule> = emptyList(),
    val trainerCards: Map<ResourceLocation, TrainerCardDefinition> = emptyMap(),
    val itemCards: Map<ResourceLocation, TrainerCardDefinition> = emptyMap(),
    val perks: Map<ResourceLocation, PerkDefinition> = emptyMap(),
    /** Files left out because a mod they need (`requires`) isn't installed, as "kind id". Not errors. */
    val skipped: List<String> = emptyList(),
    val boosterSources: List<BoosterSource> = emptyList(),
    val traderOffers: List<TraderOffer> = emptyList(),
    val remap: Remap = Remap.EMPTY,
    val legacy: LegacyMapping = LegacyMapping.EMPTY,
    val sets: Map<ResourceLocation, SetDefinition> = emptyMap(),
) {
    val rarities: List<Rarity> = rarities.sortedBy { it.order }
    val raritiesById: Map<ResourceLocation, Rarity> = this.rarities.associateBy { it.id }

    /**
     * The fixed value of [effect] on a card of [rarity] (see [EffectDefinition.valueAt]), or null if it has none. For a
     * perk, its level at that rarity.
     */
    fun effectValue(effect: ResourceLocation, rarity: ResourceLocation): Double? {
        val r = raritiesById[rarity] ?: return null
        perks[effect]?.let { p -> return perkLevel(p, r).takeIf { it >= 1 }?.toDouble() }
        val def = effects[effect] ?: return null
        return def.valueAt(r)
    }

    private val sourcesByTable = ConcurrentHashMap<ResourceLocation, List<BoosterSource>>()

    /** Loot booster sources for loot table [table] (worked out once per table; loot is rolled often). */
    fun boosterSourcesFor(table: ResourceLocation): List<BoosterSource> = sourcesByTable.getOrPut(table) {
        boosterSources.filter { it.trigger == BoosterSource.Trigger.LOOT && it.matchesTable(table) }
    }

    /** A perk's level on a card of [rarity] (0: the perk doesn't come at that rarity). */
    fun perkLevel(perk: PerkDefinition, rarity: Rarity): Int = perk.levelAt(rarity, raritiesById)

    /**
     * Checks the `meta_cards` lists of booster slots against [metaCardIds], which come with the economy data and so
     * aren't known while [build] runs. A booster that lists an unknown meta card is reported in [errors] and left out,
     * as [build] does for unknown trainer and item cards. Returns this set, or a copy without those boosters.
     */
    fun checkMetaSlots(metaCardIds: Set<ResourceLocation>, errors: MutableList<String>): CardDataSet {
        val bad = boosters.values.mapNotNull { b ->
            val unknown = b.slots.filter { it.kind == BoosterSlot.Kind.META }.flatMap { it.cards.orEmpty() }.firstOrNull { it !in metaCardIds }
            unknown?.let { b.id to it }
        }
        // Set rewards: cards must exist now that meta cards are known, and boosters must have loaded.
        for (s in sets.values) {
            for (level in s.levels) {
                val r = level.reward ?: continue
                r.cards.filter { it !in trainerCards && it !in itemCards && it !in metaCardIds }.forEach {
                    errors +=
                        "set ${s.id} level ${level.id}: unknown reward card $it"
                }
                r.boosters.keys.filter { it !in boosters }.forEach { errors += "set ${s.id} level ${level.id}: unknown reward booster $it" }
            }
        }
        if (bad.isEmpty()) return this
        bad.forEach { (id, meta) -> errors += "booster $id: unknown meta card $meta" }
        val kept = boosters - bad.map { it.first }.toSet()
        return CardDataSet(
            rarities, effects, pools, rules, kept, cardDrops, trainerCards, itemCards, perks, skipped, boosterSources, traderOffers, remap, legacy, sets,
        )
    }

    companion object {
        val EMPTY = CardDataSet(emptyList(), emptyMap(), emptyList(), emptyList())

        /**
         * Builds a data set from raw JSON keyed by file id. Bad files are skipped and reported in [errors],
         * so one typo doesn't take the whole system down.
         */
        fun build(
            rarityJson: Map<ResourceLocation, JsonElement>,
            effectJson: Map<ResourceLocation, JsonElement>,
            poolJson: Map<ResourceLocation, JsonElement>,
            ruleJson: Map<ResourceLocation, JsonElement>,
            validateEffect: (EffectDefinition) -> String? = { null },
            errors: MutableList<String> = mutableListOf(),
            boosterJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            generatorJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            eggGroups: List<String> = emptyList(),
            cardDropJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            boosterSourceJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            trainerJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            itemCardJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            perkJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            modLoaded: (String) -> Boolean = { true },
            traderOfferJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            /** Whether an item id exists (trader offers); the default trusts every id, for tests without the game. */
            itemExists: (ResourceLocation) -> Boolean = { true },
            /** Whether a block id exists (legacy block mapping); the default trusts every id. */
            blockExists: (ResourceLocation) -> Boolean = { true },
            remapJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            legacyJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            /** Binder tier ids (legacy binders); null: not checked. */
            binderTiers: Set<String>? = null,
            setJson: Map<ResourceLocation, JsonElement> = emptyMap(),
            /** Whether a meta card id exists (set rewards); meta cards come with the economy data, loaded later. */
            metaCardExists: (ResourceLocation) -> Boolean = { true },
        ): CardDataSet {
            val skipped = mutableListOf<String>()
            // Ids left out for a missing mod, by kind: things that use them are left out quietly too.
            val skippedByKind = mutableMapOf<String, MutableSet<ResourceLocation>>()
            // Effects and perks share one id space on cards.
            val skippedIds = mutableSetOf<ResourceLocation>()

            fun <T> each(kind: String, map: Map<ResourceLocation, JsonElement>, f: (ResourceLocation, JsonObject) -> T?): List<T> =
                map.mapNotNull { (id, json) ->
                    try {
                        val o = json.asJsonObject
                        if (!requirementsMet(o, modLoaded)) throw Skipped()
                        f(id, o)
                    } catch (e: Skipped) {
                        skipped += "$kind $id"
                        skippedByKind.getOrPut(kind) { mutableSetOf() } += id
                        if (kind == "effect" || kind == "perk") skippedIds += id
                        null
                    } catch (e: Exception) {
                        errors += "$kind $id: ${e.message}"
                        null
                    }
                }

            val rarities = each("rarity", rarityJson, Rarity::parse)
            val rarityIds = rarities.map { it.id }.toSet()
            val sorted = rarities.sortedBy { it.order }

            val effects = each("effect", effectJson) { id, o ->
                val def = EffectDefinition.parse(id, o)
                validateEffect(def)?.let { throw IllegalArgumentException(it) }
                def
            }.associateBy { it.id }

            // Perks share the effect id space on cards, so an id can't be both.
            val perks = each("perk", perkJson) { id, o ->
                require(id !in effects) { "an effect has the same id" }
                if (usesSkipped(o.getAsJsonArray("levels")?.flatMap { it.asJsonObject.keySet() }.orEmpty(), skippedIds)) throw Skipped()
                if (usesSkipped(o.getAsJsonObject("per_level")?.keySet().orEmpty(), skippedIds)) throw Skipped()
                PerkDefinition.parse(id, o, effects.keys, rarities.associateBy { it.id })
            }.associateBy { it.id }

            // Player effects only work from binder pockets and trainer slots, Pokémon effects only from item cards.
            fun perkFits(id: ResourceLocation, pokemon: Boolean): String? {
                val perk = perks[id] ?: return null
                val wrong = perk.levels.flatMap { it.keys }.toSet().filter { e ->
                    effects[e]?.let { EffectTypes.isPokemonEffect(it.type) } != pokemon
                }
                if (wrong.isEmpty()) return null
                val kind = if (pokemon) "item cards (Pokémon effects only)" else "Pokémon and trainer cards (player effects only)"
                return "perk $id can't be used on $kind: it gives $wrong"
            }

            val rules = each("species_rule", ruleJson) { id, o ->
                val rule = SpeciesRule.parse(id, o)
                listOfNotNull(rule.minRarity, rule.maxRarity).forEach {
                    require(it in rarityIds) { "unknown rarity $it" }
                }
                rule
            }

            val pools = each("effect_pool", poolJson) { id, o ->
                val selector = o.selector()
                val entries = o.getAsJsonArray("entries")?.mapIndexedNotNull { i, el ->
                    try {
                        val entry = el.asJsonObject
                        val ref = (entry.get("effect") ?: entry.get("perk"))?.asString
                        // An entry for a missing mod's effect, or with its own unmet `requires`, is left out quietly.
                        if (!requirementsMet(entry, modLoaded) || usesSkipped(listOfNotNull(ref), skippedIds)) {
                            null
                        } else {
                            parseEntry(entry, sorted, effects, perks).also { e ->
                                perkFits(e.effect, pokemon = false)?.let { throw IllegalArgumentException(it) }
                            }
                        }
                    } catch (e: Exception) {
                        errors += "effect_pool $id entry ${i + 1}: ${e.message}"
                        null
                    }
                } ?: throw IllegalArgumentException("missing \"entries\"")
                EffectPool(id, selector, entries, o.get("set")?.asString?.let(::parseId))
            }

            fun checkPerks(card: TrainerCardDefinition, pokemon: Boolean) =
                card.effects.forEach { e -> perkFits(e.effect, pokemon)?.let { throw IllegalArgumentException(it) } }

            // A card that uses an effect or perk left out for a missing mod is left out quietly too.
            fun usesSkippedEffect(o: JsonObject) = o.getAsJsonArray("effects")?.any { el ->
                val e = el.asJsonObject
                usesSkipped(listOfNotNull((e.get("effect") ?: e.get("perk"))?.asString), skippedIds)
            } ?: false
            val trainerCards = each("trainer_card", trainerJson) { id, o ->
                if (usesSkippedEffect(o)) throw Skipped()
                TrainerCardDefinition.parse(id, o, rarityIds, effects.keys, perks).also { checkPerks(it, pokemon = false) }
            }.associateBy { it.id }
            val itemCards = each("item_card", itemCardJson) { id, o ->
                if (usesSkippedEffect(o)) throw Skipped()
                TrainerCardDefinition.parse(id, o, rarityIds, effects.keys, perks, defaultCategory = "Held Item").also {
                    checkPerks(it, pokemon = true)
                    require(it.defeatDrop == null) { "defeat_drop is only for trainer cards" }
                    require(!it.teamBadge) { "team_badge is only for trainer cards" }
                }
            }.associateBy { it.id }

            // Generated boosters first, so a hand-written booster with the same id replaces a generated one.
            val boosterFiles = linkedMapOf<ResourceLocation, JsonObject>()
            each("booster_generator", generatorJson) { id, o ->
                BoosterGenerator.expand(id, o, eggGroups).forEach { (bid, json) -> boosterFiles[bid] = json }
            }
            boosterJson.forEach { (id, json) ->
                if (json.isJsonObject) boosterFiles[id] = json.asJsonObject else errors += "booster $id: not an object"
            }
            // Meta card ids in boosters are checked once the economy is loaded (checkMetaSlots).
            val cardIds = mapOf(BoosterSlot.Kind.TRAINER to trainerCards.keys, BoosterSlot.Kind.ITEM to itemCards.keys)
            val skippedCards = mapOf(
                BoosterSlot.Kind.TRAINER to skippedByKind["trainer_card"].orEmpty(),
                BoosterSlot.Kind.ITEM to skippedByKind["item_card"].orEmpty(),
            )
            val parsedBoosters = each("booster", boosterFiles) { id, o -> BoosterDefinition.parse(id, o, rarityIds, cardIds, skippedCards) }
                .associateBy { it.id }

            val customCards = trainerCards.keys + itemCards.keys
            val sets = each("set", setJson) { id, o ->
                SetDefinition.parse(id, o, rarityIds, customCards, parsedBoosters.keys) { it in customCards || metaCardExists(it) }
            }.associateBy { it.id }

            // Set gates must name a set that exists (an effect gated on an unknown set would never work).
            fun checkGate(gate: SetGate?, what: String) {
                val set = gate?.set?.let { id -> sets[id] ?: null.also { errors += "$what: unknown set $id" } } ?: return
                gate.from?.let { from -> if (set.levels.none { it.id == from }) errors += "$what: set ${set.id} has no level \"$from\"" }
            }
            effects.values.forEach { e -> checkGate(e.setGate, "effect ${e.id}") }
            // Named by folder, so the editor can tell which entry it is about.
            trainerCards.values.forEach { c -> c.effects.forEach { e -> checkGate(e.gate, "trainer_card ${c.id}: effect ${e.effect}") } }
            itemCards.values.forEach { c -> c.effects.forEach { e -> checkGate(e.gate, "item_card ${c.id}: effect ${e.effect}") } }
            // A set booster needs its set.
            val boosters = parsedBoosters.filterValues { b ->
                (b.set == null || b.set in sets).also { ok -> if (!ok) errors += "booster ${b.id}: unknown set ${b.set}" }
            }

            val cardDrops = each("card_drop", cardDropJson) { id, o -> CardDropRule.parse(id, o, rarityIds) }
            val boosterSources = each("booster_source", boosterSourceJson) { id, o -> BoosterSource.parse(id, o, boosters.keys) }
            val customIds = mapOf("trainer_card" to trainerCards.keys, "item_card" to itemCards.keys)
            val traderOffers = each("trader_offer", traderOfferJson) { id, o -> TraderOffer.parse(id, o, rarityIds, boosters.keys, customIds, itemExists) }

            // Meta card ids come with the economy, so card targets aren't checked here.
            val remapFiles = remapJson.mapNotNull { (id, json) ->
                if (json.isJsonObject && requirementsMet(json.asJsonObject, modLoaded)) id to json.asJsonObject else null
            }.toMap()
            val remap = Remap.build(remapFiles, effects.keys + perks.keys, null, boosters.keys, errors)
            val legacyFiles = legacyJson.mapNotNull { (id, json) ->
                if (json.isJsonObject && requirementsMet(json.asJsonObject, modLoaded)) id to json.asJsonObject else null
            }.toMap()
            val legacy = LegacyMapping.build(legacyFiles, rarityIds, effects.keys, boosters.keys, errors, itemExists, binderTiers, blockExists)

            return CardDataSet(
                rarities, effects, pools, rules, boosters, cardDrops, trainerCards, itemCards, perks, skipped, boosterSources, traderOffers, remap, legacy,
                sets,
            )
        }

        /**
         * An entry picks an effect, a weight and the rarities that can roll it (`min_rarity` / `max_rarity`). The value
         * comes from the effect's definition. For effects whose definition gives no value, a legacy entry can still give
         * `values` per rarity or a `base` range scaled by `effect_scale`.
         *
         * An entry can give `perk` instead of `effect`; its "value" at each rarity is the perk's level there.
         */
        private fun parseEntry(
            o: JsonObject,
            rarities: List<Rarity>,
            effects: Map<ResourceLocation, EffectDefinition>,
            perks: Map<ResourceLocation, PerkDefinition> = emptyMap(),
        ): PoolEntry {
            val weight = o.get("weight")?.asInt ?: 1
            val byId = rarities.associateBy { it.id }
            fun bound(key: String) = o.get(key)?.asString?.let { byId[parseId(it)] ?: throw IllegalArgumentException("unknown rarity $it") }

            o.get("perk")?.asString?.let { name ->
                val perk = perks[parseId(name)] ?: throw IllegalArgumentException("unknown perk ${parseId(name)}")
                val min = bound("min_rarity")
                val max = bound("max_rarity")
                val ranges = linkedMapOf<ResourceLocation, ClosedFloatingPointRange<Double>>()
                for (r in rarities) {
                    if (min != null && r.order < min.order) continue
                    if (max != null && r.order > max.order) continue
                    // Rarities below the perk's first level_rarities entry don't roll it.
                    val level = perk.levelAt(r, byId).takeIf { it >= 1 }?.toDouble() ?: continue
                    ranges[r.id] = level..level
                }
                return PoolEntry(perk.id, weight, ranges, foilOnly(o), guaranteed(o), entrySet(o))
            }

            val effect = parseId(o.get("effect")?.asString ?: throw IllegalArgumentException("missing \"effect\" or \"perk\""))
            require(effect in effects) { "unknown effect $effect" }

            val ranges = linkedMapOf<ResourceLocation, ClosedFloatingPointRange<Double>>()
            val def = effects.getValue(effect)
            val explicit = o.getAsJsonObject("values")
            if (def.hasValues) {
                // Fixed values from the definition; the entry only limits which rarities roll it.
                val min = bound("min_rarity")
                val max = bound("max_rarity")
                for (r in rarities) {
                    if (min != null && r.order < min.order) continue
                    if (max != null && r.order > max.order) continue
                    val v = def.valueAt(r) ?: continue
                    ranges[r.id] = v..v
                }
            } else if (explicit != null) {
                for ((key, value) in explicit.entrySet()) {
                    val rid = parseId(key)
                    require(rid in byId) { "unknown rarity $rid" }
                    ranges[rid] = parseRange(value)
                }
            } else {
                val base = parseRange(o.get("base") ?: throw IllegalArgumentException("needs \"values\" or \"base\""))
                val min = bound("min_rarity")
                val max = bound("max_rarity")
                for (r in rarities) {
                    if (min != null && r.order < min.order) continue
                    if (max != null && r.order > max.order) continue
                    val a = base.start * r.effectScale
                    val b = base.endInclusive * r.effectScale
                    ranges[r.id] = minOf(a, b)..maxOf(a, b)
                }
            }
            return PoolEntry(effect, weight, ranges, foilOnly(o), guaranteed(o), entrySet(o))
        }

        private fun entrySet(o: JsonObject) = o.get("set")?.asString?.let(::parseId)

        private fun foilOnly(o: JsonObject) = o.get("foil_only")?.asBoolean ?: false

        private fun guaranteed(o: JsonObject): Boolean = (o.get("guaranteed")?.asBoolean ?: false).also {
            require(!it || !foilOnly(o)) { "an entry can't be both guaranteed and foil_only" }
        }

        /** Thrown to leave a file out quietly (a mod it needs is missing). */
        private class Skipped : Exception()

        /** `"requires": ["farmersdelight"]` (or one string): every listed mod must be installed. */
        /** False for a file with `"disabled": true` (a datapack switching a shipped file off) or a `requires` mod missing. */
        private fun requirementsMet(o: JsonObject, modLoaded: (String) -> Boolean): Boolean {
            if (o.get("disabled")?.asBoolean == true) return false
            val req = o.get("requires") ?: return true
            val mods = if (req.isJsonArray) req.asJsonArray.map { it.asString } else listOf(req.asString)
            return mods.all(modLoaded)
        }

        private fun usesSkipped(ids: Collection<String>, skippedIds: Set<ResourceLocation>) = ids.any { parseId(it) in skippedIds }
    }
}
