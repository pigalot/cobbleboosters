package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.phys.Vec3
import java.util.UUID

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
            // Everyone with an active magnet this tick, so an item between two of them goes to the nearer one.
            val magnets = server.playerList.players.mapNotNull { p -> radius(p).takeIf { it > 0 }?.let { p to it } }
            for ((player, radius) in magnets) {
                try {
                    pull(player, radius, magnets)
                } catch (e: Exception) {
                    if (warned.add(player.uuid)) CobbleBoosters.LOGGER.warn("Magnet failed for {}: {}", player.scoreboardName, e.toString())
                }
            }
        }
    }

    private val warned = mutableSetOf<UUID>()

    /** The player's magnet radius right now (0: none, or paused by sneaking). */
    fun radius(player: ServerPlayer): Double {
        if (player.isShiftKeyDown || player.isSpectator || !player.isAlive) return 0.0
        val radius = ActiveCardEffects.sum(player, EffectTypes.MAGNET).coerceAtMost(MAX_RADIUS)
        return if (radius < 1.0) 0.0 else radius
    }

    fun pull(player: ServerPlayer, radius: Double = radius(player), magnets: List<Pair<ServerPlayer, Double>> = emptyList()) {
        if (radius <= 0.0) return
        fun nearerMagnet(e: Entity): Boolean {
            val mine = e.distanceToSqr(player)
            return magnets.any { (other, r) -> other !== player && other.level() === player.level() && e.distanceToSqr(other).let { it < mine && it <= r * r } }
        }
        val area = player.boundingBox.inflate(radius)
        val center = player.position().add(0.0, player.bbHeight * 0.5, 0.0)
        val level = player.serverLevel()
        for (item in level.getEntitiesOfClass(ItemEntity::class.java, area)) {
            if (item.hasPickUpDelay()) continue
            val thrower = item.owner
            if (thrower != null && thrower != player) continue
            if (nearerMagnet(item)) continue
            towards(item, center, radius)
        }
        for (orb in level.getEntitiesOfClass(ExperienceOrb::class.java, area)) if (!nearerMagnet(orb)) towards(orb, center, radius)
    }

    private fun towards(entity: Entity, center: Vec3, radius: Double) {
        val to = center.subtract(entity.position())
        val distance = to.length()
        if (distance < 1.0 || distance > radius + 1) return
        entity.deltaMovement = to.normalize().scale(PULL)
        entity.hasImpulse = true
    }
}
