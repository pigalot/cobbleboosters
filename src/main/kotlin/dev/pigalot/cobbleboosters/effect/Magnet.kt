package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.phys.Vec3

/**
 * The `magnet` effect: items and experience orbs within the total (blocks) drift to the player. Sneaking pauses it,
 * so things can still be dropped. Items another player threw, or that can't be picked up yet, are left alone.
 */
object Magnet {
    /** Pull every few ticks: smooth enough, and only players with a magnet look for items at all. */
    private const val EVERY_TICKS = 4
    private const val MAX_RADIUS = 16.0
    private const val PULL = 0.3

    fun register() {
        ServerTickEvents.END_SERVER_TICK.register { server ->
            if (server.tickCount % EVERY_TICKS != 0) return@register
            for (player in server.playerList.players) {
                try {
                    pull(player)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Magnet failed for {}: {}", player.scoreboardName, e.toString())
                }
            }
        }
    }

    fun pull(player: ServerPlayer) {
        if (player.isShiftKeyDown || player.isSpectator || !player.isAlive) return
        val radius = ActiveCardEffects.sum(player, EffectTypes.MAGNET).coerceAtMost(MAX_RADIUS)
        if (radius < 1.0) return
        val area = player.boundingBox.inflate(radius)
        val center = player.position().add(0.0, player.bbHeight * 0.5, 0.0)
        val level = player.serverLevel()
        for (item in level.getEntitiesOfClass(ItemEntity::class.java, area)) {
            if (item.hasPickUpDelay()) continue
            val thrower = item.owner
            if (thrower != null && thrower != player) continue
            towards(item, center, radius)
        }
        for (orb in level.getEntitiesOfClass(ExperienceOrb::class.java, area)) towards(orb, center, radius)
    }

    private fun towards(entity: Entity, center: Vec3, radius: Double) {
        val to = center.subtract(entity.position())
        val distance = to.length()
        if (distance < 1.0 || distance > radius + 1) return
        entity.deltaMovement = to.normalize().scale(PULL)
        entity.hasImpulse = true
    }
}
