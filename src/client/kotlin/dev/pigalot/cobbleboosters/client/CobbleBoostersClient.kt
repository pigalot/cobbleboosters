package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.registry.ModMenus
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry
import net.minecraft.client.gui.screens.MenuScreens
import net.minecraft.util.FastColor

object CobbleBoostersClient : ClientModInitializer {
    override fun onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(CardDisplaySyncPayload.TYPE) { payload, _ ->
            CardDisplayRegistry.update(payload)
        }

        MenuScreens.register(ModMenus.BINDER, ::BinderScreen)

        // Layer 1 of the card model is the frame, tinted with the rarity colour.
        ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 1) return@register -1
            val rarity = stack.get(ModComponents.CARD)?.rarity ?: return@register -1
            FastColor.ARGB32.opaque(CardDisplayRegistry.rarity(rarity)?.color ?: 0xFFFFFF)
        }, ModItems.POKEMON_CARD)
    }
}
