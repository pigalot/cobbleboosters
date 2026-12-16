package dev.pigalot.cobbleboosters.effect

import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * Spreads per-player work over the ticks of a period instead of doing every player on the same tick. Each player has
 * a fixed turn (from their UUID), so with 60 players and a 20-tick period about 3 are handled per tick, and the work
 * for one player still happens once per period.
 */
object TickSpread {
    fun turn(player: UUID, period: Int): Int = Math.floorMod(player.hashCode(), period)

    fun isTurn(player: ServerPlayer, tick: Int, period: Int): Boolean = Math.floorMod(tick, period) == turn(player.uuid, period)
}
