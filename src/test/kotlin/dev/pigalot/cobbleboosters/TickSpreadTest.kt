package dev.pigalot.cobbleboosters

import dev.pigalot.cobbleboosters.effect.TickSpread
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

class TickSpreadTest {
    @Test
    fun `sixty players are spread over the second`() {
        val players = List(60) { UUID.randomUUID() }
        val perTick = players.groupingBy { TickSpread.turn(it, 20) }.eachCount()
        // Random UUIDs: about 3 per tick. Far from all 60 on one tick, which is what caused the measured freezes.
        assertTrue(perTick.values.max() <= 12) { "most players on one tick: ${perTick.values.max()}" }
        assertTrue(perTick.size >= 12) { "only ${perTick.size} of 20 ticks used" }
        // Each player has exactly one turn per period.
        assertTrue(players.all { TickSpread.turn(it, 20) in 0 until 20 })
    }
}
