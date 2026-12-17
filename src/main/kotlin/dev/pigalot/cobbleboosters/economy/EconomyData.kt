package dev.pigalot.cobbleboosters.economy

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.resources.ResourceLocation

/** A card finish: `data/<ns>/cobbleboosters/foil/<name>.json`. */
data class FoilType(
    val id: ResourceLocation,
    val name: String,
    /** Effect values x this. */
    val multiplier: Double,
    val dustMultiplier: Double,
    /** Foil-only effects rolled when a card gets this finish. */
    val foilEffects: Int,
    /** Chance per rarity that a newly made card has this finish. */
    val chance: Map<ResourceLocation, Double>,
    val color: Int,
    /** sweep, reverse, cosmos, etched, gold: how the client draws the shine. */
    val pattern: String,
)

/** A meta card: `data/<ns>/cobbleboosters/meta_card/<name>.json`. Display fields as trainer cards, plus what it does. */
data class MetaCardDefinition(
    val card: TrainerCardDefinition,
    /** rarity_up, foil, grade_up, reroll_effects, make_shiny. */
    val action: String,
    val steps: Int,
    val foil: ResourceLocation?,
    /** Card kinds it works on: pokemon, trainer, item. */
    val targets: Set<String>,
    val minRarity: ResourceLocation?,
    val maxRarity: ResourceLocation?,
    val requiresFoil: Boolean,
    val requiresGrade: Boolean,
    /** Dust to craft one at the Workbench; null = can't be crafted. */
    val dustCost: Int?,
) {
    val id get() = card.id
}

/** A binder add-on: `data/<ns>/cobbleboosters/binder_addon/<name>.json`. */
data class BinderAddon(
    val id: ResourceLocation,
    val name: String,
    val description: String,
    val color: Int,
    /** Workshop actions (and "collection") it unlocks in the binder it is applied to. */
    val unlocks: Set<String>,
    /** Lowest binder tier it can be applied to (null = any). */
    val minTier: String?,
)

data class MergeStep(val count: Int, val dust: Int)

data class GradeUpgrade(val cost: Int, val success: Double)

/**
 * All economy settings: `data/<ns>/cobbleboosters/economy/default.json` (a datapack overrides it with the same path),
 * plus the foil, meta card and binder add-on files. Parsed the same way on server and client.
 */
data class EconomyData(
    val dustValue: Map<ResourceLocation, Int> = emptyMap(),
    val kindMultiplier: Map<String, Double> = emptyMap(),
    val gradeBonus: Double = 0.1,
    val shinyDustMultiplier: Double = 3.0,
    /** Dust per Card Dust item (deposit / withdraw); 0 = no dust items. */
    val dustItemValue: Int = 10,
    val craftRandomEnabled: Boolean = false,
    val craftRandomCost: Int = 150,
    val pityAfter: Int = 0,
    val pityMinRarity: ResourceLocation? = null,
    val craftPokedexEnabled: Boolean = false,
    /** "caught" or "seen". */
    val craftPokedexRequires: String = "caught",
    val craftPokedexCost: Map<ResourceLocation, Int> = emptyMap(),
    val mergeEnabled: Boolean = false,
    /** best_effects, reroll or combine. */
    val mergeKeep: String = "best_effects",
    val mergeSteps: Map<ResourceLocation, MergeStep> = emptyMap(),
    val tradeUpEnabled: Boolean = false,
    val tradeUpSteps: Map<ResourceLocation, Int> = emptyMap(),
    val tradeUpDust: Int = 0,
    val gradingEnabled: Boolean = false,
    val gradingCost: Int = 100,
    val gradingOdds: Map<Int, Int> = emptyMap(),
    val gradeMultipliers: Map<Int, Double> = emptyMap(),
    val gradeUpgrades: Map<Int, GradeUpgrade> = emptyMap(),
    val shiny: Shiny = Shiny(),
    val autoDustAllowed: Boolean = false,
    val autoDustKeep: Int = 1,
    val foils: Map<ResourceLocation, FoilType> = emptyMap(),
    val metaCards: Map<ResourceLocation, MetaCardDefinition> = emptyMap(),
    val addons: Map<ResourceLocation, BinderAddon> = emptyMap(),
) {
    data class Shiny(val chance: Double = 0.0, val fromShinyCatch: Boolean = true, val multiplier: Double = 1.0)

    /** Dust for one card: rarity value x kind multiplier x (1 + grade bonus x grade) x foil and shiny multipliers. */
    fun dustValue(kind: String, rarity: ResourceLocation, status: CardStatus): Int {
        val base = dustValue[rarity] ?: return 0
        var v = base * (kindMultiplier[kind] ?: 1.0) * (1 + gradeBonus * status.grade)
        if (status.isFoil) v *= runCatching { parseId(status.foil) }.getOrNull()?.let { foils[it]?.dustMultiplier } ?: 1.0
        if (status.shiny) v *= shinyDustMultiplier
        return kotlin.math.floor(v + 1e-9).toInt().coerceAtLeast(0)
    }

    /** Effect multiplier for a grade: the value for the highest listed grade at or below it (1.0 if none). */
    fun gradeMultiplier(grade: Int): Double =
        gradeMultipliers.filterKeys { it <= grade }.maxByOrNull { it.key }?.value ?: 1.0

    companion object {
        val EMPTY = EconomyData()

        private fun color(s: String?) = s?.removePrefix("#")?.toIntOrNull(16) ?: 0xFFFFFF

        private fun rarityMap(o: JsonObject?, rarities: Set<ResourceLocation>, errors: MutableList<String>, what: String): Map<ResourceLocation, Int> =
            o?.entrySet()?.mapNotNull { (k, v) ->
                val id = parseId(k)
                if (id !in rarities) {
                    errors += "$what: unknown rarity $id"
                    null
                } else {
                    id to v.asInt
                }
            }?.toMap() ?: emptyMap()

        /** Parses `economy/default.json`; [rarities] are the loaded rarity ids (for validation). */
        fun parseSettings(o: JsonObject, rarities: Set<ResourceLocation>, errors: MutableList<String>): EconomyData {
            val dust = o.getAsJsonObject("dust") ?: JsonObject()
            val cr = o.getAsJsonObject("craft_random") ?: JsonObject()
            val pity = cr.getAsJsonObject("pity")
            val cp = o.getAsJsonObject("craft_pokedex") ?: JsonObject()
            val merge = o.getAsJsonObject("merge") ?: JsonObject()
            val trade = o.getAsJsonObject("trade_up") ?: JsonObject()
            val grading = o.getAsJsonObject("grading") ?: JsonObject()
            val shiny = o.getAsJsonObject("shiny") ?: JsonObject()
            val auto = o.getAsJsonObject("auto_dust_duplicates") ?: JsonObject()
            fun enabled(s: JsonObject) = s.get("enabled")?.asBoolean ?: true
            return EconomyData(
                dustValue = rarityMap(dust.getAsJsonObject("value"), rarities, errors, "dust.value"),
                kindMultiplier = dust.getAsJsonObject("kind_multiplier")?.entrySet()?.associate { (k, v) -> k to v.asDouble } ?: emptyMap(),
                gradeBonus = dust.get("grade_bonus")?.asDouble ?: 0.1,
                shinyDustMultiplier = dust.get("shiny_multiplier")?.asDouble ?: 3.0,
                dustItemValue = (dust.get("item_value")?.asInt ?: 10).coerceAtLeast(0),
                craftRandomEnabled = o.has("craft_random") && enabled(cr),
                craftRandomCost = cr.get("cost")?.asInt ?: 150,
                pityAfter = pity?.get("after")?.asInt ?: 0,
                pityMinRarity = pity?.get("min_rarity")?.asString?.let(::parseId)?.takeIf { it in rarities },
                craftPokedexEnabled = o.has("craft_pokedex") && enabled(cp),
                craftPokedexRequires = cp.get("requires")?.asString ?: "caught",
                craftPokedexCost = rarityMap(cp.getAsJsonObject("cost"), rarities, errors, "craft_pokedex.cost"),
                mergeEnabled = o.has("merge") && enabled(merge),
                mergeKeep = merge.get("keep")?.asString ?: "best_effects",
                mergeSteps = merge.getAsJsonObject("steps")?.entrySet()?.mapNotNull { (k, v) ->
                    val id = parseId(k)
                    if (id !in rarities) {
                        errors += "merge.steps: unknown rarity $id"
                        return@mapNotNull null
                    }
                    val s = v.asJsonObject
                    id to MergeStep(s.get("count")?.asInt ?: 2, s.get("dust")?.asInt ?: 0)
                }?.toMap() ?: emptyMap(),
                tradeUpEnabled = o.has("trade_up") && enabled(trade),
                tradeUpSteps = rarityMap(trade.getAsJsonObject("steps"), rarities, errors, "trade_up.steps"),
                tradeUpDust = trade.get("dust")?.asInt ?: 0,
                gradingEnabled = o.has("grading") && enabled(grading),
                gradingCost = grading.get("cost")?.asInt ?: 100,
                gradingOdds = grading.getAsJsonObject("odds")?.entrySet()?.associate { (k, v) -> k.toInt().coerceIn(1, 10) to v.asInt } ?: emptyMap(),
                gradeMultipliers = grading.getAsJsonObject("multiplier")?.entrySet()?.associate { (k, v) -> k.toInt() to v.asDouble } ?: emptyMap(),
                gradeUpgrades = grading.getAsJsonObject("upgrade")?.entrySet()?.associate { (k, v) ->
                    val u = v.asJsonObject
                    k.toInt() to GradeUpgrade(u.get("cost")?.asInt ?: 0, u.get("success")?.asDouble ?: 1.0)
                } ?: emptyMap(),
                shiny = Shiny(
                    chance = shiny.get("chance")?.asDouble ?: 0.0,
                    fromShinyCatch = shiny.get("from_shiny_catch")?.asBoolean ?: true,
                    multiplier = shiny.get("multiplier")?.asDouble ?: 1.0,
                ),
                autoDustAllowed = auto.get("allowed")?.asBoolean ?: false,
                autoDustKeep = (auto.get("keep")?.asInt ?: 1).coerceAtLeast(1),
            )
        }

        fun parseFoil(id: ResourceLocation, o: JsonObject, rarities: Set<ResourceLocation>): FoilType = FoilType(
            id = id,
            name = o.get("name")?.asString ?: id.path,
            multiplier = o.get("multiplier")?.asDouble ?: 1.0,
            dustMultiplier = o.get("dust_multiplier")?.asDouble ?: 1.0,
            foilEffects = o.get("foil_effects")?.asInt ?: 0,
            chance = o.getAsJsonObject("chance")?.entrySet()?.mapNotNull { (k, v) ->
                parseId(k).takeIf { it in rarities }?.let { it to v.asDouble }
            }?.toMap() ?: emptyMap(),
            color = color(o.get("shine")?.asString),
            pattern = o.get("pattern")?.asString ?: "sweep",
        )

        fun parseMeta(id: ResourceLocation, o: JsonObject, rarities: Set<ResourceLocation>, foils: Set<ResourceLocation>): MetaCardDefinition {
            val card = TrainerCardDefinition.parse(id, o, rarities, emptySet(), defaultCategory = "Special")
            val action = o.getAsJsonObject("action") ?: throw IllegalArgumentException("missing \"action\"")
            val type = action.get("type")?.asString ?: throw IllegalArgumentException("action needs \"type\"")
            require(type in setOf("rarity_up", "foil", "grade_up", "reroll_effects", "make_shiny")) { "unknown action type $type" }
            val foil = action.get("foil")?.asString?.let(::parseId)
            if (type == "foil") require(foil != null && foil in foils) { "foil action needs a known \"foil\"" }
            fun rarity(key: String) = action.get(key)?.asString?.let(::parseId)?.also { require(it in rarities) { "unknown rarity $it" } }
            return MetaCardDefinition(
                card = card,
                action = type,
                steps = action.get("steps")?.asInt ?: 1,
                foil = foil,
                targets = action.getAsJsonArray("targets")?.map { it.asString }?.toSet() ?: setOf("pokemon"),
                minRarity = rarity("min_rarity"),
                maxRarity = rarity("max_rarity"),
                requiresFoil = action.get("requires_foil")?.asBoolean ?: false,
                requiresGrade = action.get("requires_grade")?.asBoolean ?: false,
                dustCost = o.get("dust_cost")?.asInt,
            )
        }

        fun parseAddon(id: ResourceLocation, o: JsonObject): BinderAddon = BinderAddon(
            id = id,
            name = o.get("name")?.asString ?: id.path,
            description = o.get("description")?.asString ?: "",
            color = color(o.get("color")?.asString),
            unlocks = o.getAsJsonArray("unlocks")?.map { it.asString }?.toSet() ?: emptySet(),
            minTier = o.get("min_tier")?.asString,
        )

        /** Builds the full economy from raw JSON (server load and client sync use this). */
        fun build(
            settings: JsonElement?,
            foilJson: Map<ResourceLocation, JsonElement>,
            metaJson: Map<ResourceLocation, JsonElement>,
            addonJson: Map<ResourceLocation, JsonElement>,
            rarities: Set<ResourceLocation>,
            errors: MutableList<String> = mutableListOf(),
        ): EconomyData {
            fun <T> each(kind: String, map: Map<ResourceLocation, JsonElement>, f: (ResourceLocation, JsonObject) -> T): Map<ResourceLocation, T> =
                map.mapNotNull { (id, json) ->
                    try {
                        id to f(id, json.asJsonObject)
                    } catch (e: Exception) {
                        errors += "$kind $id: ${e.message}"
                        null
                    }
                }.toMap()
            // A broken settings file turns the economy off (and is reported) rather than failing the whole data load.
            val base = try {
                settings?.takeIf { it.isJsonObject }?.let { parseSettings(it.asJsonObject, rarities, errors) } ?: EMPTY
            } catch (e: Exception) {
                errors += "economy settings: ${e.message}"
                EMPTY
            }
            val foils = each("foil", foilJson) { id, o -> parseFoil(id, o, rarities) }
            val metas = each("meta_card", metaJson) { id, o -> parseMeta(id, o, rarities, foils.keys) }
            val addons = each("binder_addon", addonJson) { id, o -> parseAddon(id, o) }
            return base.copy(foils = foils, metaCards = metas, addons = addons)
        }
    }
}
