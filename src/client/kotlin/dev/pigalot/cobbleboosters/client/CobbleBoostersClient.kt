package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.booster.BoosterRevealPayload
import dev.pigalot.cobbleboosters.card.CardTooltipData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardTooltipData
import net.minecraft.world.item.ItemStack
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
    override fun onInitializeClient() {
        ClientConfig.load()

        ClientPlayNetworking.registerGlobalReceiver(CardDisplaySyncPayload.TYPE) { payload, _ ->
            CardDisplayRegistry.update(payload)
        }

        MenuScreens.register(ModMenus.BINDER, ::BinderScreen)
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.CollectionContentsPayload.TYPE) { payload, _ ->
            ClientCollection.contents = payload
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.collection.BinderSummaryPayload.TYPE) { payload, _ ->
            ClientCollection.summary = payload
        }
        // Binder cover (layer 0) is tinted with its tier colour.
        net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 0) return@register -1
            val tier = stack.get(ModComponents.BINDER_TIER) ?: "leather"
            net.minecraft.util.FastColor.ARGB32.opaque(CardDisplayRegistry.binderTier(tier)?.color ?: 0x8A5A34)
        }, ModItems.BINDER)

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(CardStyle)
        ModelArtBaker.register()
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.POKEMON_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.TRAINER_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.ITEM_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.BOOSTER_PACK, BoosterRenderer)
        ClientPlayNetworking.registerGlobalReceiver(BoosterRevealPayload.TYPE) { payload, context ->
            context.client().setScreen(BoosterRevealScreen(payload.booster, payload.cards))
        }

        TooltipComponentCallback.EVENT.register { data ->
            when (data) {
                is CardTooltipData -> CardPreviewTooltip(ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, data.card) })
                is TrainerCardTooltipData -> CardPreviewTooltip(TrainerCardItem.stack(data.card, data.kind))
                else -> null
            }
        }
        ItemTooltipCallback.EVENT.register { stack, _, _, lines ->
            val isCard = stack.has(ModComponents.CARD) || stack.has(ModComponents.TRAINER_CARD) || stack.has(ModComponents.ITEM_CARD)
            if (isCard && ClientConfig.current.cardPreview == ClientConfig.Preview.SHIFT && !Screen.hasShiftDown()) {
                lines += Component.translatable("tooltip.cobbleboosters.card.preview_hint").withStyle(ChatFormatting.DARK_GRAY)
            }
        }
    }
}
