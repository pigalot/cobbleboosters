package dev.pigalot.cobbleboosters.config

import com.google.gson.GsonBuilder
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files

/**
 * Server settings in `config/cobbleboosters.json`. Created with defaults on first start; re-read on
 * server start and on /reload. Unknown or missing fields fall back to the defaults below.
 */
class ModConfig {
    /** Defaults for effects that don't set their own `stacking` in data. */
    var stacking = Stacking()

    var spawnLure = SpawnLure()

    var wildEffects = WildEffects()

    var potionEffects = PotionEffects()

    var riding = Riding()
    var teamBadges = TeamBadges()

    /** Server-wide overrides for perks, for balancing without editing every perk file. */
    var perks = Perks()

    /**
     * Binder tiers, in upgrade order (the first is what the base recipe makes). Each binder page is a 3x3 sheet.
     * Pack makers can change the numbers, names and colours, or add/remove tiers (upgrade recipes are datapack JSON).
     */
    var binderTiers: LinkedHashMap<String, BinderTier> = linkedMapOf(
        "leather" to BinderTier("Leather Binder", "#8A5A34", 1, 1, 2),
        "iron" to BinderTier("Iron Binder", "#C8CCD0", 2, 2, 3),
        "gold" to BinderTier("Gold Binder", "#D4A838", 3, 3, 4),
        "diamond" to BinderTier("Diamond Binder", "#4AD0D0", 4, 4, 5),
        "netherite" to BinderTier("Netherite Binder", "#4A4048", 5, 5, 6),
    )

    var collection = Collection()

    var itemCards = ItemCards()

    var effectLimit = EffectLimit()

    var editor = Editor()

    class Editor {
        /** Permission level needed for the in-game data editor and its commands (2: operators). */
        var permissionLevel = 2
    }

    class EffectLimit {
        /** Most different effects that count at once from a binder (0: no limit). Curses always count, outside it. */
        var max = 0

        /** Which cards' effects the limit covers: `pokemon`, `trainer` (team badges count as trainer cards). */
        var kinds = mutableListOf("pokemon", "trainer")

        /** `player` (attributes, potions, gear repair, magnet, throw power), `cobblemon` (everything else) or `all`. */
        var effects = "player"
    }

    class BinderTier(
        var name: String = "Binder",
        var color: String = "#8A5A34",
        /** 3x3 pages of Pokémon card pockets (1-20). */
        var pages: Int = 1,
        /** Trainer card slots (0-9). */
        var trainerSlots: Int = 1,
        /** Party item card slots (0-6): slot N affects party slot N. */
        var itemSlots: Int = 2,
    )

    class Collection {
        /** Each player's own collection. */
        var personal = Section(true, 500)

        /** Shared by an FTB Teams party team (needs FTB Teams; players not in a party only see their personal one). */
        var team = Section(true, 2000)

        /**
         * Give every binder the Collection tab. Off: a binder needs the Collection Link add-on (or any add-on that
         * unlocks "collection"); the Card Cabinet block always opens the collection.
         */
        var binderTabWithoutAddon = false

        /** Every binder gets the Workshop button with all actions, without add-ons. */
        var workshopWithoutAddons = false

        class Section(var enabled: Boolean = true, var maxCards: Int = 500)
    }

    class ItemCards {
        /** Whether item card battle effects apply in player-vs-player battles. Off by default to keep PvP fair. */
        var pvp = false

        /** Whether item card battle effects apply at all (EXP/EV/friendship/cosmetic effects are not affected). */
        var battleEffects = true
    }

    class Stacking {
        /** How many cards count towards one effect (best values first). 0 = no limit. */
        var maxCards = 0

        /** Each further card counts this much less: 1st x1, 2nd x falloff, 3rd x falloff², ... 1.0 = plain sum. */
        var falloff = 1.0
    }

    class WildEffects {
        /**
         * Whether card effects on wild Pokémon (size, level, hidden ability, IVs) also apply to Cobblemon's natural spawns
         * near the player. Off: only to Pokémon the player's own lure effects spawn.
         */
        var naturalSpawns = true
    }

    class Riding {
        /**
         * The most item cards can raise (or lower) a mount's riding stat in `multiply` mode: 0.25 is +25%. Past what
         * Aprijuice allows, so keep it modest: very fast mounts can outrun chunk loading or clip through blocks.
         */
        var maxBonus = 0.25
    }

    class TeamBadges {
        /** Whether team badges reach teammates at all (off: they work for the wearer only). */
        var enabled = true

        /** Most team badges one player gets from teammates (0: no limit; the same badge counts once anyway). */
        var maxShared = 0

        /** Only teammates in the same dimension share their badges. */
        var sameDimension = false
    }

    class PotionEffects {
        /** Whether potion effects from cards show their icon at the top of the screen. */
        var showIcons = false

        /** The same for potion effects from curses. */
        var showCurseIcons = false
    }

    class Perks {
        /**
         * How perk levels from several cards combine: "data" (each perk's own `stacking`), "sum" (levels add up to the
         * perk's `max_level`) or "highest" (only the best card's level counts).
         */
        var stacking = "data"

        /** Highest level any perk can reach on a player (0 = each perk's own `max_level`; never above it). */
        var maxLevel = 0

        /** Multiplier on every perk's effect values (1.0 = as in data, 0 = perks do nothing). */
        var strength = 1.0
    }

    class SpawnLure {
        /** Most lured Pokémon alive at once per player. */
        var maxActive = 3

        /** Seconds between lure attempts per player. */
        var cooldownSeconds = 60

        /**
         * Radius (blocks) around the player that lured Pokémon spawn in, 4 to 16. Each lure attempt searches this area
         * for spawn spots, and the cost grows with its size: 8 is the same area as a Poké Snack.
         */
        var radius = 8

        /** Lured Pokémon closer than this to the player are not spawned (spawn out of sight-ish). */
        var minDistance = 4

        /**
         * Most lured Pokémon alive across the whole server (0 = no limit). Each one is a wild Pokémon the server has to
         * run, so this keeps a busy server from filling up: 60 players at `max_active` 3 would otherwise be 180.
         */
        var maxTotal = 60
    }

    /**
     * Replaces nulls (Gson writes `"x": null` into fields Kotlin thinks can't be null) and out-of-range numbers with
     * defaults, logging each fix, so a hand-edited file can't break the server later.
     */
    @Suppress("SENSELESS_COMPARISON")
    private fun sanitize(file: String) {
        fun fix(what: String, why: String) = CobbleBoosters.LOGGER.error("{}: {} {}; using the default", file, what, why)
        val defaults = ModConfig()
        if (stacking == null) stacking = defaults.stacking.also { fix("stacking", "is missing") }
        if (stacking.maxCards < 0) stacking.maxCards = 0.also { fix("stacking.max_cards", "is below 0") }
        if (stacking.falloff !in 0.0..1.0) stacking.falloff = 1.0.also { fix("stacking.falloff", "must be between 0 and 1") }
        if (effectLimit == null) effectLimit = defaults.effectLimit.also { fix("effect_limit", "is missing") }
        if (editor == null) editor = defaults.editor.also { fix("editor", "is missing") }
        if (editor.permissionLevel !in 0..4) editor.permissionLevel = 2.also { fix("editor.permission_level", "must be 0 to 4") }
        if (effectLimit.max < 0) effectLimit.max = 0.also { fix("effect_limit.max", "is below 0") }
        if (effectLimit.effects == null || effectLimit.effects.lowercase() !in setOf("player", "cobblemon", "all")) {
            effectLimit.effects = "player".also { fix("effect_limit.effects", "must be \"player\", \"cobblemon\" or \"all\"") }
        }
        if (effectLimit.kinds == null || effectLimit.kinds.any { it.lowercase() !in setOf("pokemon", "trainer") }) {
            effectLimit.kinds = defaults.effectLimit.kinds.also { fix("effect_limit.kinds", "may only list \"pokemon\" and \"trainer\"") }
        }
        if (perks == null) perks = defaults.perks.also { fix("perks", "is missing") }
        if (perks.stacking == null || perks.stacking.lowercase() !in setOf("data", "sum", "highest")) {
            perks.stacking = "data".also { fix("perks.stacking", "must be \"data\", \"sum\" or \"highest\"") }
        }
        if (perks.maxLevel < 0) perks.maxLevel = 0.also { fix("perks.max_level", "is below 0") }
        if (perks.strength < 0) perks.strength = 1.0.also { fix("perks.strength", "is below 0") }
        if (spawnLure == null) spawnLure = defaults.spawnLure.also { fix("spawn_lure", "is missing") }
        with(spawnLure) {
            if (maxActive < 0) maxActive = defaults.spawnLure.maxActive.also { fix("spawn_lure.max_active", "is below 0") }
            if (cooldownSeconds < 1) cooldownSeconds = defaults.spawnLure.cooldownSeconds.also { fix("spawn_lure.cooldown_seconds", "is below 1") }
            if (minDistance < 0) minDistance = defaults.spawnLure.minDistance.also { fix("spawn_lure.min_distance", "is below 0") }
            if (maxTotal < 0) maxTotal = defaults.spawnLure.maxTotal.also { fix("spawn_lure.max_total", "is below 0") }
        }
        if (collection == null) collection = defaults.collection.also { fix("collection", "is missing") }
        if (collection.personal == null) collection.personal = defaults.collection.personal.also { fix("collection.personal", "is missing") }
        if (collection.team == null) collection.team = defaults.collection.team.also { fix("collection.team", "is missing") }
        if (collection.personal.maxCards < 0) collection.personal.maxCards = 0.also { fix("collection.personal.max_cards", "is below 0") }
        if (collection.team.maxCards < 0) collection.team.maxCards = 0.also { fix("collection.team.max_cards", "is below 0") }
        if (itemCards == null) itemCards = defaults.itemCards.also { fix("item_cards", "is missing") }
        if (wildEffects == null) wildEffects = defaults.wildEffects.also { fix("wild_effects", "is missing") }
        if (potionEffects == null) potionEffects = defaults.potionEffects.also { fix("potion_effects", "is missing") }
        if (riding == null) riding = defaults.riding.also { fix("riding", "is missing") }
        if (teamBadges == null) teamBadges = defaults.teamBadges.also { fix("team_badges", "is missing") }
        if (teamBadges.maxShared < 0) teamBadges.maxShared = 0.also { fix("team_badges.max_shared", "is below 0") }
        if (!riding.maxBonus.isFinite() || riding.maxBonus < 0) riding.maxBonus = defaults.riding.maxBonus.also { fix("riding.max_bonus", "must be 0 or more") }
        if (binderTiers == null || binderTiers.values.all { it == null }) {
            binderTiers = defaults.binderTiers.also { fix("binder_tiers", "is missing or empty") }
        }
        binderTiers.entries.removeIf { (id, tier) -> (tier == null).also { if (it) fix("binder_tiers.$id", "is null") } }
        binderTiers.forEach { (id, tier) ->
            if (tier.name == null) tier.name = id.also { fix("binder_tiers.$id.name", "is missing") }
            if (tier.color == null) tier.color = "#8A5A34".also { fix("binder_tiers.$id.color", "is missing") }
        }
    }

    companion object {
        private val GSON = GsonBuilder().setPrettyPrinting().setFieldNamingStrategy { f ->
            f.name.replace(Regex("([A-Z])")) { "_" + it.value.lowercase() }
        }.create()

        @Volatile
        var current = ModConfig()
            private set

        fun load() {
            val path = FabricLoader.getInstance().configDir.resolve("${CobbleBoosters.MOD_ID}.json")
            val read = try {
                if (Files.exists(path)) Files.newBufferedReader(path).use { GSON.fromJson(it, ModConfig::class.java) } ?: ModConfig() else ModConfig()
            } catch (e: Exception) {
                // Keep what was running (defaults on first start) and leave the admin's file alone so it can be fixed.
                CobbleBoosters.LOGGER.error("Could not read {}, keeping the previous settings and not touching the file: {}", path, e.message)
                return
            }
            current = read.also { it.sanitize(path.toString()) }
            // Write back so new fields appear in the file with their defaults.
            runCatching { Files.writeString(path, GSON.toJson(current)) }
                .onFailure { CobbleBoosters.LOGGER.warn("Could not write {}: {}", path, it.message) }
        }
    }
}
