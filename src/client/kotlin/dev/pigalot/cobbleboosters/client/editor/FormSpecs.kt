package dev.pigalot.cobbleboosters.client.editor

/** What a form field edits, and how. */
sealed interface FieldKind {
    /** A string. */
    data object Text : FieldKind

    /** A list of strings, one box each (description lines); a single string is read as one line. */
    data object Lines : FieldKind
    data object Number : FieldKind

    /** A number, or failing that any JSON value or plain text (`count`: `3`, `0.5` or `"all"`; a `[min, max]` value). */
    data object Scalar : FieldKind
    data object Int : FieldKind
    data object Bool : FieldKind

    /** One of [options] (other values already in the file are kept and shown). */
    data class Choice(val options: List<String>) : FieldKind

    /** An id, with suggestions from [source] (see [Suggestions]). */
    data class Id(val source: String) : FieldKind

    /** Ids, comma separated; [single] writes one id as a string instead of a list. */
    data class Ids(val source: String, val single: Boolean = false) : FieldKind

    /** An object of id to number (`{ "rare": 3 }`), as rows. */
    data class IdNumbers(val source: String) : FieldKind

    /** A list of objects, each edited with [fields], with add, remove and move. */
    data class Objects(val fields: List<FieldSpec>) : FieldKind

    /** Anything else, as compact JSON in one box (selectors, rewards, nested objects). */
    data object Json : FieldKind
}

data class FieldSpec(val key: String, val kind: FieldKind)

/**
 * The fields each data folder's form shows, in order, from data.md. Fields a file has that aren't listed here are shown
 * after these, typed by their JSON value, so nothing in a file is hidden or lost.
 */
object FormSpecs {
    private fun f(key: String, kind: FieldKind) = FieldSpec(key, kind)
    private val TEXT = FieldKind.Text
    private val NUM = FieldKind.Number
    private val INT = FieldKind.Int
    private val BOOL = FieldKind.Bool
    private val JSON = FieldKind.Json
    private fun choice(vararg o: String) = FieldKind.Choice(o.toList())
    private fun id(source: String) = FieldKind.Id(source)

    private val DIMENSIONS = listOf(f("dimensions", FieldKind.Ids("dimension")), f("exclude_dimensions", FieldKind.Ids("dimension")))

    private val CARD_EFFECT = listOf(
        f("effect", id("effect")),
        f("value", FieldKind.Scalar),
        f("perk", id("perk")),
        f("level", INT),
        f("set", JSON),
    )

    private val CUSTOM_CARD = listOf(
        f("name", TEXT), f("category", TEXT), f("rarity", id("rarity")), f("description", FieldKind.Lines), f("flavor", FieldKind.Lines),
        f("effects", FieldKind.Objects(CARD_EFFECT)), f("weight", NUM), f("color", TEXT), f("icon", id("item")),
        f("player", TEXT), f("player_art", choice("body", "head")), f("defeat_drop", FieldKind.Scalar), f("team_badge", BOOL),
    )

    private val BOOSTER_SLOT = listOf(
        f("count", INT), f("kind", choice("pokemon", "trainer", "item", "meta")), f("rarity", FieldKind.IdNumbers("rarity")),
        f("min_rarity", id("rarity")), f("max_rarity", id("rarity")), f("chance", NUM),
        f("trainer_cards", FieldKind.Ids("trainer_card")), f("item_cards", FieldKind.Ids("item_card")), f("meta_cards", FieldKind.Ids("meta_card")),
    )

    private val SET_SLOT = listOf(
        f("species", id("species")),
        f("form", TEXT),
        f("rarity", FieldKind.Ids("rarity", single = true)),
        f("card", id("card")),
        f("weight", NUM),
    )

    private val SET_LEVEL = listOf(f("id", TEXT), f("name", TEXT), f("count", FieldKind.Scalar), f("reward", JSON))

    private val SPECS: Map<String, List<FieldSpec>> = mapOf(
        "rarity" to listOf(
            f("order", INT), f("weight", NUM), f("effect_rolls", INT), f("effect_scale", NUM), f("perk_level", INT),
            f("color", TEXT), f("symbol", TEXT), f("set_weight", NUM), f("reveal", choice("none", "glow", "pulse")),
        ),
        "effect" to listOf(
            f("type", id("effect_type")), f("format", choice("percent", "flat")), f("value", NUM), f("values", FieldKind.IdNumbers("rarity")),
            f("step", NUM), f("cap", NUM), f("stacking", JSON), f("elemental_type", id("elemental_type")), f("set", JSON), f("curse", BOOL),
        ),
        "perk" to listOf(
            f("name", TEXT),
            f("description", TEXT),
            f("levels", JSON),
            f("per_level", JSON),
            f("max_level", INT),
            f("level_rarities", FieldKind.Ids("rarity")),
            f("stacking", choice("sum", "highest")),
            f("color", TEXT),
        ),
        "effect_pool" to listOf(
            f("selector", JSON),
            f("set", id("set")),
            f(
                "entries",
                FieldKind.Objects(
                    listOf(
                        f("effect", id("effect")), f("perk", id("perk")), f("weight", NUM), f("min_rarity", id("rarity")),
                        f("max_rarity", id("rarity")), f("guaranteed", BOOL), f("foil_only", BOOL), f("set", id("set")),
                        f("base", JSON), f("values", FieldKind.IdNumbers("rarity")),
                    ),
                ),
            ),
        ),
        "species_rule" to listOf(f("selector", JSON), f("min_rarity", id("rarity")), f("max_rarity", id("rarity"))),
        "booster" to listOf(
            f("name", TEXT), f("color", TEXT), f("cover", id("species")), f("set", id("set")), f("species", JSON),
            f("slots", FieldKind.Objects(BOOSTER_SLOT)), f("weights", JSON), f("duplicates", BOOL), f("god_pack", JSON),
        ),
        "booster_generator" to listOf(
            f("for_each", choice("type", "generation", "egg_group", "label")),
            f("values", FieldKind.Lines),
            f("id_format", TEXT),
            f("name_format", TEXT),
            f("template", JSON),
            f("colors", JSON),
            f("covers", JSON),
        ),
        "card_drop" to listOf(
            f("trigger", choice("capture", "defeat", "kill")), f("chance", NUM), f("species", JSON), f("chance_multipliers", JSON),
            f("shiny_multiplier", NUM), f("rarity", FieldKind.IdNumbers("rarity")), f("min_rarity", id("rarity")), f("max_rarity", id("rarity")),
            f("include_npc", BOOL), f("deliver", choice("inventory", "ground")),
        ) + DIMENSIONS,
        "booster_source" to listOf(
            f("trigger", choice("loot", "npc_battle_win")),
            f("tables", FieldKind.Lines),
            f("exclude", FieldKind.Lines),
            f("chance", NUM),
            f("boosters", FieldKind.IdNumbers("booster")),
        ) + DIMENSIONS,
        "trainer_card" to CUSTOM_CARD,
        "item_card" to CUSTOM_CARD,
        "meta_card" to CUSTOM_CARD,
        "trader_offer" to listOf(
            f("rolls", INT),
            f("chance", NUM),
            f("sells", JSON),
            f("price", JSON),
            f("prices", JSON),
            f("max_uses", INT),
            f("xp", INT),
            f("price_multiplier", NUM),
        ),
        "set" to listOf(
            f("name", TEXT), f("series", TEXT), f("mode", choice("slotted", "locked", "owned")), f("marked_only", BOOL),
            f("slots", FieldKind.Objects(SET_SLOT)), f("fill", JSON), f("max_rarity", id("rarity")), f("drop_mark", JSON),
            f("levels", FieldKind.Objects(SET_LEVEL)),
        ),
        "remap" to listOf(f("effects", JSON), f("cards", JSON), f("boosters", JSON)),
    )

    /** Every file can be switched off. */
    private val COMMON = listOf(f("disabled", BOOL))

    fun of(folder: String): List<FieldSpec> = SPECS[folder].orEmpty() + COMMON
}
