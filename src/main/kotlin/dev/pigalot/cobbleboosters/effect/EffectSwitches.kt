package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/** Client -> server: switch one effect in the open binder's Equipped list off or back on. */
data class ToggleEffectPayload(val effect: ResourceLocation) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<ToggleEffectPayload>(parseId("toggle_effect"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, ToggleEffectPayload> =
            StreamCodec.composite(ResourceLocation.STREAM_CODEC, ToggleEffectPayload::effect, ::ToggleEffectPayload)
    }
}

/**
 * Per-effect switches in the binder's Equipped list, saved in the player's wallet (`offEffects`). With the
 * `effect_limit` config they also choose which effects use the limit's places.
 */
object EffectSwitches {
    private val lastToggle = java.util.concurrent.ConcurrentHashMap<java.util.UUID, Int>()

    fun register() {
        PayloadTypeRegistry.playC2S().register(ToggleEffectPayload.TYPE, ToggleEffectPayload.STREAM_CODEC)
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register { h, _ -> lastToggle.remove(h.player.uuid) }
        ServerPlayNetworking.registerGlobalReceiver(ToggleEffectPayload.TYPE) { payload, context ->
            val player = context.player()
            context.server().execute {
                // Only from an open binder (not the cabinet), for an effect that binder shows.
                val menu = player.containerMenu as? BinderMenu ?: return@execute
                // At most one switch every few ticks: each one works out the binder's totals again.
                val now = player.server.tickCount
                if (now - (lastToggle[player.uuid] ?: Int.MIN_VALUE / 2) < 4) return@execute
                lastToggle[player.uuid] = now
                val binder = menu.binderStack ?: return@execute
                toggle(player, binder, payload.effect)?.let { player.displayClientMessage(it, true) }
                menu.onContentsChanged?.invoke()
            }
        }
    }

    /**
     * Switches [effect] of [binder] off, or back on if there is room under the limit. Returns a message when nothing
     * changed (a curse, or the limit is full), else null.
     */
    fun toggle(player: ServerPlayer, binder: ItemStack, effect: ResourceLocation): Component? {
        val data = CardDataManager.data
        val pokemon = ActiveCardEffects.cards(binder)
        val trainers = ActiveCardEffects.trainerCards(binder) +
            if (ActiveCardEffects.wornBinder(player)?.let { ItemStack.matches(it, binder) } == true) ActiveCardEffects.teamBadges(player) else emptyList()
        val totals = ActiveCardEffects.computeTotals(pokemon, data, ModConfig.current.stacking, trainers)
        if (effect !in totals) return null
        if (data.effects[effect]?.curse == true) return Component.translatable("message.cobbleboosters.effect_curse")
        val store = CollectionStore.get(player.server)
        val off = store.wallet(player.uuid).offEffects
        val config = ModConfig.current.effectLimit
        val limited = ActiveCardEffects.limit(pokemon, trainers, totals, data, config, off)
        when (limited.states[effect]) {
            ActiveCardEffects.EffectState.ACTIVE -> off += effect
            ActiveCardEffects.EffectState.OFF -> {
                // Back on: it must fit under the limit (if the limit covers it), else it would only wait.
                // Nor may it push an effect that is on now out of its place.
                val after = ActiveCardEffects.limit(pokemon, trainers, totals, data, config, off - effect)
                val bumped = limited.states.any { (id, st) ->
                    st == ActiveCardEffects.EffectState.ACTIVE &&
                        after.states[id] != ActiveCardEffects.EffectState.ACTIVE
                }
                if (after.states[effect] != ActiveCardEffects.EffectState.ACTIVE || bumped) return full(config.max)
                off -= effect
            }
            ActiveCardEffects.EffectState.WAITING -> return full(config.max)
            null -> return null
        }
        store.setDirty()
        ActiveCardEffects.update(player)
        return null
    }

    private fun full(max: Int) = Component.translatable("message.cobbleboosters.effect_limit", max)
}
