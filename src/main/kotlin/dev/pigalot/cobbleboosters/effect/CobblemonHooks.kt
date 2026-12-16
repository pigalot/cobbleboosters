package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.pokemon.Pokemon
import net.minecraft.server.level.ServerPlayer
import kotlin.math.roundToInt

/** Card effects that act through Cobblemon's events: catch rate, shiny chance and Pokémon EXP. */
object CobblemonHooks {
    private fun types(pokemon: Pokemon) = pokemon.types.map { it.showdownId }

    fun register() {
        CobblemonEvents.POKEMON_CATCH_RATE.subscribe(Priority.NORMAL) { event ->
            val player = event.thrower as? ServerPlayer ?: return@subscribe
            val bonus = ActiveCardEffects.sum(player, EffectTypes.CATCH_RATE, ActiveCardEffects.typeFilter(types(event.pokemonEntity.pokemon)))
            if (bonus != 0.0) event.catchRate = (event.catchRate * (1 + bonus)).toFloat().coerceAtLeast(0f)
        }

        // Cobblemon's shiny rate is "1 in N"; a +50% chance divides N by 1.5. The player is the one the
        // Pokémon was generated for (natural spawns: the player the spawn happened around).
        CobblemonEvents.SHINY_CHANCE_CALCULATION.subscribe(Priority.NORMAL) { event ->
            event.addModificationFunction { rate, player, pokemon ->
                if (player == null) return@addModificationFunction rate
                val bonus = ActiveCardEffects.sum(player, EffectTypes.SHINY_CHANCE, ActiveCardEffects.typeFilter(types(pokemon)))
                if (bonus > 0) rate / (1 + bonus).toFloat() else rate
            }
        }

        CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.subscribe(Priority.NORMAL) { event ->
            val player = event.pokemon.getOwnerPlayer() ?: return@subscribe
            val bonus = ActiveCardEffects.sum(player, EffectTypes.EXPERIENCE, ActiveCardEffects.typeFilter(types(event.pokemon)))
            if (bonus != 0.0) event.experience = (event.experience * (1 + bonus)).roundToInt().coerceAtLeast(0)
        }
    }
}
