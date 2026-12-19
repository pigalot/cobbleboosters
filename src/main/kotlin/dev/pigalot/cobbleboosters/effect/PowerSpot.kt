package dev.pigalot.cobbleboosters.effect

import net.minecraft.server.level.ServerPlayer

/**
 * The `power_spot` effect, for Mega Showdown: it lets Pokémon Dynamax only near a Power Spot block, and checks that
 * with `PlayerUtils.isBlockNearby(player, #mega_showdown:power_spot, range)`. A mixin on that method (PowerSpotMixin,
 * applied only when Mega Showdown is installed) asks [nearPowerSpot] first.
 */
object PowerSpot {
    /** Mega Showdown's Power Spot block tag. */
    const val TAG = "mega_showdown:power_spot"

    @JvmStatic
    fun nearPowerSpot(player: ServerPlayer): Boolean = ActiveCardEffects.sum(player, EffectTypes.POWER_SPOT) > 0
}
