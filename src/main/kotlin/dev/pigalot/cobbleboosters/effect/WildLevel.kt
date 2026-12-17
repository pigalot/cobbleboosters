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
 * It is a spawning influence, so it acts on the spawn action before the Pokémon is made: it shifts the level range
 * the level is picked from, and Cobblemon then gives the Pokémon the moves of its level itself. Spawns whose data sets
 * a single level, moves or a moveset builder are left alone.
 *
 * It is added to players' natural spawners (habitat blocks included), Poké Rod (fishing) spawns, Poké Snacks and the
 * mod's lures. Spawns by other mods' spawners don't get it.
 */
object WildLevel : SpawningInfluence {
    private var fishingInstalled = false

    fun register() {
        PlayerSpawnerFactory.influenceBuilders.add { WildLevel }
        PokeSnackSpawnerFactory.influenceBuilders.add { WildLevel }
        // The shared fishing spawner is made when the server starts (after mods register), so add to it on the first tick.
        ServerTickEvents.START_SERVER_TICK.register {
            if (fishingInstalled) return@register
            try {
                val influences = BestSpawner.fishingSpawner.influences
                if (WildLevel !in influences) influences += WildLevel
                fishingInstalled = true
            } catch (e: UninitializedPropertyAccessException) {
                // Not made yet: try again next tick.
            } catch (e: Exception) {
                fishingInstalled = true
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
        // Moves or a moveset builder set by the spawn's data, or a single level, are on purpose. (The detail's own
        // properties are shared by every spawn of it, and Cobblemon's player influence writes a level into them, so
        // their level says nothing.)
        if (action.props.moves != null || action.props.movesetBuilders != null) return
        // Herd members are built at one level each (the leader's, or an offset), so only plain spawns skip one level.
        if (action.detail is PokemonSpawnDetail && action.levelRange.first >= action.levelRange.last) return
        try {
            val levels = ActiveCardEffects.sum(player, EffectTypes.WILD_LEVEL, ActiveCardEffects.typeFilter(typesOf(action.props))).roundToInt()
            if (levels != 0) shift(action, levels)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Card level effect failed for {}: {}", player.scoreboardName, e.toString())
        }
    }

    /**
     * Moves the action's level range by [levels], within 1 and Cobblemon's max level. Cobblemon picks the level from
     * this range when it makes the Pokémon (it ignores a level in the action's properties).
     */
    fun shift(action: PokemonSpawnAction, levels: Int) {
        val max = Cobblemon.config.maxPokemonLevel
        val range = action.levelRange
        action.updateLevelRange((range.first + levels).coerceIn(1, max)..(range.last + levels).coerceIn(1, max))
    }

    /** The elemental types of the Pokémon [props] describe (its form's if it names one), or none if unknown. */
    fun typesOf(props: PokemonProperties): List<String> {
        val species = props.species?.let { PokemonSpecies.getByIdentifier(it.asIdentifierDefaultingNamespace()) } ?: return emptyList()
        // A form named in the properties, or the one their aspects (`alolan`) pick.
        val form = props.form?.let { name -> species.forms.firstOrNull { it.formOnlyShowdownId().equals(name, ignoreCase = true) } }
            ?: species.getForm(props.aspects)
        return form.types.map { it.showdownId }
    }
}
