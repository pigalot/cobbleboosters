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

    /**
     * A list of objects, each edited with [fields]: a table, a row per item, with add, copy, move and remove. Fields
     * with a column size ([FieldSpec.col]) or a short kind are columns; the rest open under the selected row. [page]: the
     * list gets a page of its own in the form (set slots, booster slots).
     */
    data class Objects(val fields: List<FieldSpec>, val page: Boolean = false) : FieldKind

    /** Anything else, as compact JSON in one box (selectors, rewards, nested objects). */
    data object Json : FieldKind
}

/** A table column's width: at least [min], [ideal] when there is room, never past [cap]. */
data class Col(val min: Int, val ideal: Int, val cap: Int)

data class FieldSpec(val key: String, val kind: FieldKind, val col: Col? = null) {
    /** Short fields share a form row (two or three to a row); long ones take a row of their own. */
    val short get() = when (kind) {
        FieldKind.Text, FieldKind.Number, FieldKind.Scalar, FieldKind.Int, FieldKind.Bool, is FieldKind.Choice, is FieldKind.Id -> true
        else -> false
    }

    /** The column this field gets in a table, or null: it opens under the selected row instead. */
    val column: Col? get() = col ?: when (kind) {
        is FieldKind.Id -> Col(70, 110, 160)
        FieldKind.Number, FieldKind.Scalar -> Col(36, 46, 60)
        FieldKind.Int -> Col(28, 36, 40)
        FieldKind.Bool -> Col(32, 40, 40)
        is FieldKind.Choice -> Col(48, 60, 80)
        FieldKind.Text -> Col(50, 90, 160)
        else -> null
    }
}

/**
 * The fields each data folder's form shows, in order, from data.md. Fields a file has that aren't listed here are shown
 * after these, typed by their JSON value, so nothing in a file is hidden or lost.
 */
object FormSpecs {
    private fun f(key: String, kind: FieldKind, col: Col? = null) = FieldSpec(key, kind, col)
    private val TEXT = FieldKind.Text
    private val NUM = FieldKind.Number
    private val INT = FieldKind.Int
    private val BOOL = FieldKind.Bool
    private val JSON = FieldKind.Json
    private fun choice(vararg o: String) = FieldKind.Choice(o.toList())
    private fun id(source: String) = FieldKind.Id(source)

    private val DIMENSIONS = listOf(f("dimensions", FieldKind.Ids("dimension")), f("exclude_dimensions", FieldKind.Ids("dimension")))

    private val CARD_EFFECT = listOf(
        f("effect", id("effect"), Col(80, 110, 160)),
        f("value", FieldKind.Scalar, Col(40, 46, 60)),
        f("perk", id("perk"), Col(50, 64, 120)),
        f("level", INT, Col(28, 30, 40)),
        f("set", JSON, Col(50, 60, 200)),
    )

    private val CUSTOM_CARD = listOf(
        f("name", TEXT), f("category", TEXT), f("rarity", id("rarity")), f("description", FieldKind.Lines), f("flavor", FieldKind.Lines),
        f("effects", FieldKind.Objects(CARD_EFFECT)), f("weight", NUM), f("color", TEXT), f("icon", id("item")),
        f("player", TEXT), f("player_art", choice("body", "head")), f("defeat_drop", FieldKind.Scalar), f("team_badge", BOOL),
    )

    private val BOOSTER_SLOT = listOf(
        f("count", INT, Col(24, 36, 40)), f("kind", choice("pokemon", "trainer", "item", "meta"), Col(50, 56, 70)), f("rarity", FieldKind.IdNumbers("rarity")),
        f("min_rarity", id("rarity"), Col(56, 80, 100)), f("max_rarity", id("rarity"), Col(56, 80, 100)), f("chance", NUM, Col(36, 44, 60)),
        f("trainer_cards", FieldKind.Ids("trainer_card")), f("item_cards", FieldKind.Ids("item_card")), f("meta_cards", FieldKind.Ids("meta_card")),
    )

    private val SET_SLOT = listOf(
        f("species", id("species"), Col(80, 110, 140)),
        f("form", TEXT, Col(38, 60, 80)),
        f("rarity", FieldKind.Ids("rarity", single = true), Col(72, 150, 200)),
        f("card", id("card"), Col(47, 130, 160)),
        f("weight", NUM, Col(28, 40, 40)),
    )

    private val SET_LEVEL = listOf(
        f("id", TEXT, Col(40, 60, 100)),
        f("name", TEXT, Col(60, 90, 160)),
        f("count", FieldKind.Scalar, Col(36, 50, 60)),
        f("reward", JSON, Col(60, 106, 240)),
    )

    // ---- sub-forms: values opened from … in a popup of their own (docs/editor-ux.md section 3.4) ----------------------

    /** A selector inside a list (a row of any_of / all_of, or of a weights list). */
    private val SELECTOR_ROW = listOf(
        f("type", FieldKind.Ids("elemental_type", single = true), Col(50, 70, 110)),
        f("label", FieldKind.Ids("label", single = true), Col(50, 80, 120)),
        f("generation", FieldKind.Ids("generation", single = true), Col(30, 40, 60)),
        f("egg_group", FieldKind.Ids("egg_group", single = true), Col(50, 70, 100)),
        f("always", BOOL),
        f("species", FieldKind.Ids("species")),
        f("not", JSON),
        f("any_of", JSON),
        f("all_of", JSON),
    )

    private val SELECTOR = listOf(
        f("type", FieldKind.Ids("elemental_type", single = true)),
        f("label", FieldKind.Ids("label", single = true)),
        f("generation", FieldKind.Ids("generation", single = true)),
        f("egg_group", FieldKind.Ids("egg_group", single = true)),
        f("species", FieldKind.Ids("species")),
        f("always", BOOL),
        f("not", JSON),
        f("any_of", FieldKind.Objects(SELECTOR_ROW)),
        f("all_of", FieldKind.Objects(SELECTOR_ROW)),
    )

    private val SUB_SPECS: Map<String, List<FieldSpec>> = mapOf(
        "@selector" to SELECTOR,
        "@selectors" to listOf(f("list", FieldKind.Objects(SELECTOR_ROW))),
        "@weights" to listOf(f("list", FieldKind.Objects(listOf(f("multiplier", NUM, Col(40, 50, 60)), f("selector", JSON, Col(80, 160, 300)))))),
        "@gate" to listOf(f("id", id("set")), f("from", TEXT), f("scale", choice("rarity", "completion", "none"))),
        "@reward" to listOf(
            f("items", FieldKind.Objects(listOf(f("id", id("item"), Col(80, 140, 200)), f("count", INT, Col(28, 36, 40))))),
            f("boosters", FieldKind.IdNumbers("booster")),
            f("cards", FieldKind.Ids("any_card")),
            f("dust", INT),
            f("commands", FieldKind.Lines),
        ),
        "@drop_mark" to listOf(
            f("dimensions", FieldKind.Ids("dimension")),
            f("exclude_dimensions", FieldKind.Ids("dimension")),
            f("chance", NUM),
            f("weight", NUM),
        ),
        "@god_pack" to listOf(
            f("chance", NUM),
            f("shiny", BOOL),
            f("min_rarity", id("rarity")),
            f("max_rarity", id("rarity")),
            f("rarity", FieldKind.IdNumbers("rarity")),
        ),
        "@fill" to listOf(f("selector", JSON), f("rarity", FieldKind.Ids("rarity", single = true))),
    )

    /** Sub-forms whose value is a list: it is edited as the table under this key of the popup's object. */
    private val WRAPS = mapOf("@selectors" to "list", "@weights" to "list")

    private val GATE = mapOf("set" to "@gate")
    private val ROW_SELECTORS = mapOf("selector" to "@selector", "not" to "@selector", "any_of" to "@selectors", "all_of" to "@selectors")

    /** The sub-form for a JSON field, by folder (or sub-form) and key. */
    private val SUB_FORMS: Map<String, Map<String, String>> = mapOf(
        "set" to mapOf("fill" to "@fill", "drop_mark" to "@drop_mark", "reward" to "@reward"),
        "booster" to mapOf("god_pack" to "@god_pack", "species" to "@selector", "weights" to "@weights"),
        "effect_pool" to mapOf("selector" to "@selector"),
        "species_rule" to mapOf("selector" to "@selector"),
        "card_drop" to mapOf("species" to "@selector", "chance_multipliers" to "@weights"),
        "trainer_card" to GATE,
        "item_card" to GATE,
        "meta_card" to GATE,
        "effect" to GATE,
        "@fill" to mapOf("selector" to "@selector"),
        "@selector" to ROW_SELECTORS,
        "@selectors" to ROW_SELECTORS,
        "@weights" to ROW_SELECTORS,
    )

    /** The sub-form (`@reward`, `@selector`, ...) that edits [key] of a [folder] entry, or null (plain JSON). */
    fun subFormOf(folder: String, key: String): String? = SUB_FORMS[folder]?.get(key)

    /** For a sub-form of a list: the key its table is under in the popup. */
    fun wrapOf(sub: String): String? = WRAPS[sub]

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
                        f("effect", id("effect"), Col(80, 110, 160)), f("perk", id("perk"), Col(50, 70, 120)), f("weight", NUM, Col(30, 40, 50)),
                        f("min_rarity", id("rarity"), Col(50, 70, 90)), f("max_rarity", id("rarity"), Col(50, 70, 90)), f("guaranteed", BOOL),
                        f("foil_only", BOOL), f("set", id("set"), Col(50, 70, 120)), f("base", JSON), f("values", FieldKind.IdNumbers("rarity")),
                    ),
                    page = true,
                ),
            ),
        ),
        "species_rule" to listOf(f("selector", JSON), f("min_rarity", id("rarity")), f("max_rarity", id("rarity"))),
        "booster" to listOf(
            f("name", TEXT), f("color", TEXT), f("cover", id("species")), f("set", id("set")), f("species", JSON),
            f("slots", FieldKind.Objects(BOOSTER_SLOT, page = true)), f("weights", JSON), f("duplicates", BOOL), f("god_pack", JSON),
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
            f(
                "name",
                TEXT
            ),
            f("series", TEXT), f("mode", choice("slotted", "locked", "owned")), f("replaced", choice("give_back", "dust")), f("marked_only", BOOL),
            f("color", TEXT), f("max_rarity", id("rarity")), f("fill", JSON), f("drop_mark", JSON),
            f("slots", FieldKind.Objects(SET_SLOT, page = true)), f("levels", FieldKind.Objects(SET_LEVEL, page = true)),
        ),
        "remap" to listOf(f("effects", JSON), f("cards", JSON), f("boosters", JSON)),
    )

    /** Every file can be switched off. */
    private val COMMON = listOf(f("disabled", BOOL))

    fun of(folder: String): List<FieldSpec> = if (folder.startsWith("@")) SUB_SPECS[folder].orEmpty() else SPECS[folder].orEmpty() + COMMON

    private val CARD_GROUPS = mapOf(
        "color" to "art",
        "icon" to "art",
        "player" to "art",
        "player_art" to "art",
        "weight" to "more",
        "defeat_drop" to "more",
        "team_badge" to "more",
    )

    /** Fields that sit in a group that closes (`art`, `more`), by folder; the rest are always shown. */
    private val GROUPS: Map<String, Map<String, String>> = mapOf(
        "trainer_card" to CARD_GROUPS,
        "item_card" to CARD_GROUPS,
        "meta_card" to CARD_GROUPS,
        "booster" to mapOf("color" to "art", "cover" to "art", "species" to "more", "weights" to "more", "duplicates" to "more", "god_pack" to "more"),
        "set" to mapOf("color" to "art", "fill" to "more", "drop_mark" to "more"),
    )

    /** The group [key] is in for [folder]: `art`, `more`, or null (always shown). `disabled` is always under More. */
    fun groupOf(folder: String, key: String): String? = GROUPS[folder]?.get(key) ?: if (key == "disabled") "more" else null

    /** The order groups are shown in; `other` holds fields the spec doesn't know. */
    val GROUP_ORDER = listOf("art", "more", "other")
}
