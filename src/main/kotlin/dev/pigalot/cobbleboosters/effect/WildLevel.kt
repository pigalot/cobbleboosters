package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.spawning.BestSpawner
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnAction
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail
import com.cobblemon.mod.common.api.spawning.detail.SpawnAction
import com.cobblemon.mod.common.api.spawning.influence.SpawningInfluence
import com.cobblemon.mod.common.api.spawning.spawner.PlayerSpawnerFactory
import com.cobblemon.mod.common.api.spawning.spawner.PokeSnackSpawnerFactory
import com.cobblemon.mod.common.util.asIdentifierDefaultingNamespace
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.config.ModConfig
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.level.ServerPlayer
import kotlin.math.roundToInt

/**
 * The `wild_level` effect (Humongo, Teensy): shifts the level of a wild Pokémon spawned for the player.
 *
 * It is a spawning influence, so it acts on the spawn action before the Pokémon is made: Cobblemon then gives it the
 * moves of its new level itself. It runs after Cobblemon's own player level influence and shifts the level that chose.
 * Spawns whose data sets a level, moves or a moveset builder on purpose are left alone.
 *
 * It is added to players' natural spawners, Poké Rod (fishing) spawns, Poké Snacks and the mod's lures. Habitat
 * blocks and spawns by other mods' spawners don't get it.
 */
object WildLevel : SpawningInfluence {
    @Volatile
    private var fishingInstalled = false

    fun register() {
        PlayerSpawnerFactory.influenceBuilders.add { WildLevel }
        PokeSnackSpawnerFactory.influenceBuilders.add { WildLevel }
        // The shared fishing spawner is made when the server starts (after mods register), so add to it on the first tick.
        ServerTickEvents.START_SERVER_TICK.register {
            if (fishingInstalled) return@register
            fishingInstalled = true
            try {
                val influences = BestSpawner.fishingSpawner.influences
                if (WildLevel !in influences) influences += WildLevel
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Couldn't add card level effects to fishing spawns: {}", e.toString())
            }
        }
        ServerLifecycleEvents.SERVER_STOPPED.register { fishingInstalled = false }
    }

    override fun affectAction(action: SpawnAction<*>) {
        if (action !is PokemonSpawnAction) return
        val position = action.spawnablePosition
        val player = position.cause.entity as? ServerPlayer ?: return
        if (!SpawnLure.isLureSpawner(position.spawner) && !ModConfig.current.wildEffects.naturalSpawns) return
        if (PlayerToggle.isOff(player, PlayerToggle.WILD_CHANGES)) return
        // A level, moves or moveset builder set by the spawn's data is on purpose.
        val wanted = (action.detail as? PokemonSpawnDetail)?.pokemon
        if (wanted != null && (wanted.level != null || wanted.moves != null || wanted.movesetBuilders != null)) return
        try {
            val levels = ActiveCardEffects.sum(player, EffectTypes.WILD_LEVEL, ActiveCardEffects.typeFilter(typesOf(action.props))).roundToInt()
            if (levels != 0) shift(action, levels)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Card level effect failed for {}: {}", player.scoreboardName, e.toString())
        }
    }

    /** Moves the action's level (or level range, if none is chosen yet) by [levels], within 1 and Cobblemon's max level. */
    fun shift(action: PokemonSpawnAction, levels: Int) {
        val max = Cobblemon.config.maxPokemonLevel
        val chosen = action.props.level
        if (chosen != null) {
            action.props.level = (chosen + levels).coerceIn(1, max)
        } else {
            val range = action.levelRange
            action.levelRange = (range.first + levels).coerceIn(1, max)..(range.last + levels).coerceIn(1, max)
        }
    }

    /** The elemental types of the Pokémon [props] describe (its form's if it names one), or none if unknown. */
    fun typesOf(props: PokemonProperties): List<String> {
        val species = props.species?.let { PokemonSpecies.getByIdentifier(it.asIdentifierDefaultingNamespace()) } ?: return emptyList()
        val form = props.form?.let { name -> species.forms.firstOrNull { it.formOnlyShowdownId() == name } }
        return (form?.types ?: species.types).map { it.showdownId }
    }
}
