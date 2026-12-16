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

    var binder = Binder()

    var itemCards = ItemCards()

    class ItemCards {
        /** Whether item card battle effects apply in player-vs-player battles. Off by default to keep PvP fair. */
        var pvp = false

        /** Whether item card battle effects apply at all (EXP/EV/friendship/cosmetic effects are not affected). */
        var battleEffects = true
    }

    class Binder {
        /** Trainer card slots in each binder (0-9). Cards left in slots beyond this are handed back when opened. */
        var trainerSlots = 3
    }

    class Stacking {
        /** How many cards count towards one effect (best values first). 0 = no limit. */
        var maxCards = 0

        /** Each further card counts this much less: 1st x1, 2nd x falloff, 3rd x falloff², ... 1.0 = plain sum. */
        var falloff = 1.0
    }

    class SpawnLure {
        /** Most lured Pokémon alive at once per player. */
        var maxActive = 3

        /** Seconds between lure attempts per player. */
        var cooldownSeconds = 60

        /** Radius (blocks) around the player that lured Pokémon spawn in. */
        var radius = 16

        /** Lured Pokémon closer than this to the player are not spawned (spawn out of sight-ish). */
        var minDistance = 6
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
            current = try {
                if (Files.exists(path)) {
                    Files.newBufferedReader(path).use { GSON.fromJson(it, ModConfig::class.java) } ?: ModConfig()
                } else {
                    ModConfig()
                }
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Could not read {}, using defaults: {}", path, e.message)
                ModConfig()
            }
            // Write back so new fields appear in the file with their defaults.
            runCatching { Files.writeString(path, GSON.toJson(current)) }
        }
    }
}
