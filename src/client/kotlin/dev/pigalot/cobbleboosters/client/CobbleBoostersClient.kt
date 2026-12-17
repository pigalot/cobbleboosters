package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.booster.BoosterRevealPayload
import dev.pigalot.cobbleboosters.card.CardTooltipData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardTooltipData
import dev.pigalot.cobbleboosters.client.card.BoosterRenderer
import dev.pigalot.cobbleboosters.client.card.CardItemRenderer
import dev.pigalot.cobbleboosters.client.card.CardPreviewTooltip
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.client.card.ModelArtBaker
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.registry.ModMenus
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback
import net.fabricmc.fabric.api.resource.ResourceManagerHelper
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.screens.MenuScreens
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.server.packs.PackType

object CobbleBoostersClient : ClientModInitializer {
    /**
     * A tint for the grey item sprites (binder, add-on). Dark colours are lifted to a minimum brightness so the
     * sprite's shading still shows (a netherite binder would otherwise go almost black).
     */
    private fun spriteTint(rgb: Int): Int {
        val r = (rgb shr 16) and 0xFF
        val g = (rgb shr 8) and 0xFF
        val b = rgb and 0xFF
        val lum = (0.3 * r + 0.59 * g + 0.11 * b) / 255
        if (lum >= 0.4) return rgb
        val f = 0.4 / maxOf(lum, 0.05)
        fun ch(c: Int) = minOf(255, (c * f).toInt())
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** Asks the server for a fresh copy of the collection (the server limits how often it answers). */
    private fun requestResync() {
        ClientPlayNetworking.send(
            dev.pigalot.cobbleboosters.collection.CollectionActionPayload(
                dev.pigalot.cobbleboosters.collection.CollectionActionPayload.RESYNC,
                false,
                -1,
                net.minecraft.world.item.ItemStack.EMPTY,
            ),
        )
    }

    override fun onInitializeClient() {
        ClientConfig.load()
        dev.pigalot.cobbleboosters.card.CardStatusText.previewShown = { ClientConfig.previewShown() }

        ClientPlayNetworking.registerGlobalReceiver(CardDisplaySyncPayload.TYPE) { payload, _ ->
            CardDisplayRegistry.update(payload)
            dev.pigalot.cobbleboosters.client.jei.JeiHook.dataChanged()
        }

        MenuScreens.register(ModMenus.BINDER, ::BinderScreen)
        MenuScreens.register(ModMenus.WORKBENCH, ::WorkbenchScreen)
        BinderKey.register()
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.economy.EconomySyncPayload.TYPE) { payload, context ->
            // In single player the integrated server already holds the same data; only replace it on remote servers.
            if (context.client().singleplayerServer == null) {
                try {
                    dev.pigalot.cobbleboosters.data.CardDataManager.economy = payload.toEconomy()
                    dev.pigalot.cobbleboosters.client.jei.JeiHook.dataChanged()
                } catch (e: Exception) {
                    // Keep playing with the previous data rather than dropping the connection.
                    dev.pigalot.cobbleboosters.CobbleBoosters.LOGGER.error("Could not read the server's economy data", e)
                }
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.economy.WalletPayload.TYPE) { payload, _ ->
            ClientWallet.wallet = payload
            if (payload.message.string.isNotEmpty()) ClientWallet.messageAt = net.minecraft.Util.getMillis()
        }
        // Binder add-on items are tinted with their add-on colour.
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 0) return@register -1
            val id = stack.get(ModComponents.BINDER_ADDON) ?: return@register -1
            net.minecraft.util.FastColor.ARGB32.opaque(spriteTint(dev.pigalot.cobbleboosters.data.CardDataManager.economy.addons[id]?.color ?: 0xFFFFFF))
        }, ModItems.BINDER_ADDON)
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.CollectionInfoPayload.TYPE) { payload, _ ->
            ClientCollection.onInfo(payload)
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.CollectionChunkPayload.TYPE) { payload, _ ->
            if (!ClientCollection.onChunk(payload)) requestResync()
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.CollectionDeltaPayload.TYPE) { payload, _ ->
            if (!ClientCollection.onDelta(payload)) requestResync()
        }
        // Nothing from one server or world may carry over to the next.
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            ClientCollection.reset()
            ClientWallet.reset()
            dev.pigalot.cobbleboosters.data.CardDataManager.economy = dev.pigalot.cobbleboosters.economy.EconomyData.EMPTY
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.BinderSummaryPayload.TYPE) { payload, _ ->
            ClientCollection.summary = payload
        }
        // Binder cover (layer 0) is tinted with its tier colour.
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 0) return@register -1
            val tier = stack.get(ModComponents.BINDER_TIER) ?: "leather"
            net.minecraft.util.FastColor.ARGB32.opaque(spriteTint(CardDisplayRegistry.binderTier(tier)?.color ?: 0x8A5A34))
        }, ModItems.BINDER)

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(CardStyle)
        ModelArtBaker.register()
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.POKEMON_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.TRAINER_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.ITEM_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.META_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.BOOSTER_PACK, BoosterRenderer)
        ClientPlayNetworking.registerGlobalReceiver(BoosterRevealPayload.TYPE) { payload, context ->
            context.client().setScreen(BoosterRevealScreen(payload.booster, payload.cards))
        }

        TooltipComponentCallback.EVENT.register { data ->
            when (data) {
                is CardTooltipData -> CardPreviewTooltip(
                    dev.pigalot.cobbleboosters.economy.EconomyService.pokemonStack(data.card, data.status),
                )
                is TrainerCardTooltipData -> CardPreviewTooltip(
                    TrainerCardItem.stack(data.card, data.kind).also {
                        if (data.status != dev.pigalot.cobbleboosters.card.CardStatus.NONE) it.set(ModComponents.CARD_STATUS, data.status)
                    },
                )
                else -> null
            }
        }
        ItemTooltipCallback.EVENT.register { stack, _, _, lines ->
            val isCard = stack.has(ModComponents.CARD) ||
                stack.has(ModComponents.TRAINER_CARD) ||
                stack.has(ModComponents.ITEM_CARD) ||
                stack.has(ModComponents.META_CARD)
            if (isCard && ClientConfig.current.cardPreview == ClientConfig.Preview.SHIFT && !Screen.hasShiftDown()) {
                lines += Component.translatable("tooltip.cobbleboosters.card.preview_hint").withStyle(ChatFormatting.DARK_GRAY)
            }
            if (lines.any { it.string == dev.pigalot.cobbleboosters.card.CardStatusText.DIVIDER }) TooltipDividers.apply(lines)
        }
    }
}
