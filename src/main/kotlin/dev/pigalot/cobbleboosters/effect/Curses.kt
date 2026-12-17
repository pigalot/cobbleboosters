package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.entity.pokeball.EmptyPokeBallEntity
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.EntityType
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

/**
 * Curse effects: options for packs that want cards with a downside, as Cobblemon Cards Plus had. None are in the
 * shipped pools; a pack adds them to pools or cards. (Negative potions and attributes are plain `mob_effect` and
 * `attribute` effects with `"curse": true`.)
 */
object Curses {
    /** A vanilla lightning bolt's damage. */
    private const val LIGHTNING_DAMAGE = 5f

    fun register() {
        // Weak arms: a thrown Poké Ball flies slower and so not as far. Checked as the ball is added to the world.
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            if (entity !is EmptyPokeBallEntity || entity.tickCount > 0) return@register
            val player = entity.owner as? ServerPlayer ?: return@register
            val power = ActiveCardEffects.sum(player, EffectTypes.THROW_POWER)
            if (power != 0.0) entity.deltaMovement = entity.deltaMovement.scale((1 + power).coerceIn(0.1, 3.0))
        }
    }

    /** Whether [stack] is a card that may not be taken out of a binder (a `binder_lock` effect). Works on both sides. */
    fun locksInBinder(stack: ItemStack): Boolean {
        if (stack.isEmpty) return false
        val effects = stack.get(ModComponents.CARD)?.effects
            ?: CustomCardKind.entries.firstNotNullOfOrNull { stack.get(it.component)?.effects }
            ?: return false
        return effects.any { it.value > 0 && CardDisplayRegistry.effect(it.effect)?.type == EffectTypes.BINDER_LOCK }
    }

    /** Once a second per player (from ActiveCardEffects): rain hurts, storms call lightning. */
    fun tick(player: ServerPlayer, seconds: Double, random: Random = Random.Default) {
        if (player.isCreative || player.isSpectator) return
        val level = player.serverLevel()
        // Lightning: the total is the chance per minute during a thunderstorm where the player stands. The bolt is only
        // for show, so it can't set fires or hurt anyone else; the cursed player takes a bolt's damage.
        val storm = ActiveCardEffects.sum(player, EffectTypes.STORM_LIGHTNING)
        if (storm > 0 && level.isThundering && level.isRainingAt(player.blockPosition()) && random.nextDouble() < storm * seconds / 60.0) {
            try {
                EntityType.LIGHTNING_BOLT.create(level)?.let { bolt ->
                    bolt.moveTo(player.position())
                    bolt.setVisualOnly(true)
                    level.addFreshEntity(bolt)
                }
                player.hurt(level.damageSources().lightningBolt(), LIGHTNING_DAMAGE)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Storm lightning curse failed: {}", e.toString())
            }
        }
        // Rain after lightning, so a strike isn't cut short by the rain hit's invulnerability.
        val rain = ActiveCardEffects.sum(player, EffectTypes.RAIN_DAMAGE)
        if (rain > 0 && (level.isRainingAt(player.blockPosition()) || level.isRainingAt(player.blockPosition().above()))) {
            player.hurt(level.damageSources().magic(), (rain * seconds).toFloat())
        }
    }
}
