package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.booster.BoosterRevealPayload
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.card.CardTooltipData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardTooltipData
import dev.pigalot.cobbleboosters.client.card.BoosterRenderer
import dev.pigalot.cobbleboosters.client.card.CardDisplayRenderer
import dev.pigalot.cobbleboosters.client.card.CardFaceBaker
import dev.pigalot.cobbleboosters.client.card.CardItemRenderer
import dev.pigalot.cobbleboosters.client.card.CardPreviewTooltip
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.client.card.ModelArtBaker
import dev.pigalot.cobbleboosters.client.card.PlayerSkins
import dev.pigalot.cobbleboosters.client.jei.JeiHook
import dev.pigalot.cobbleboosters.collection.BinderSummaryPayload
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.collection.CollectionChunkPayload
import dev.pigalot.cobbleboosters.collection.CollectionDeltaPayload
import dev.pigalot.cobbleboosters.collection.CollectionInfoPayload
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.EconomySyncPayload
import dev.pigalot.cobbleboosters.economy.WalletPayload
import dev.pigalot.cobbleboosters.effect.RideBonusPayload
import dev.pigalot.cobbleboosters.effect.RideBonuses
import dev.pigalot.cobbleboosters.legacy.LegacyItems
import dev.pigalot.cobbleboosters.registry.ModBlocks
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.registry.ModMenus
import dev.pigalot.cobbleboosters.set.SetRules
import dev.pigalot.cobbleboosters.set.SetSyncPayload
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback
import net.fabricmc.fabric.api.resource.ResourceManagerHelper
import net.fabricmc.fabric.api.resource.ResourcePackActivationType
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.ChatFormatting
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.MenuScreens
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.PackType
import net.minecraft.util.FastColor
import net.minecraft.world.item.ItemStack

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
            CollectionActionPayload(
                CollectionActionPayload.RESYNC,
                false,
                -1,
                ItemStack.EMPTY,
            ),
        )
    }

    override fun onInitializeClient() {
        // Names and models for Cobblemon Cards items left in a world, only when that mod isn't here to give its own.
        if (!FabricLoader.getInstance().isModLoaded(LegacyItems.CARDS)) {
            ResourceManagerHelper.registerBuiltinResourcePack(
                ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "legacy_items"),
                FabricLoader.getInstance().getModContainer(CobbleBoosters.MOD_ID).get(),
                Component.literal("Cobblemon Cards items"),
                ResourcePackActivationType.ALWAYS_ENABLED,
            )
        }
        ClientConfig.load()
        CardStatusText.previewShown = { ClientConfig.previewShown() }

        ClientPlayNetworking.registerGlobalReceiver(CardDisplaySyncPayload.TYPE) { payload, _ ->
            CardDisplayRegistry.update(payload)
            CardFaceBaker.clear()
            ClientCollection.dataRevision++
            JeiHook.dataChanged()
        }

        MenuScreens.register(ModMenus.BINDER, ::BinderScreen)
        MenuScreens.register(ModMenus.WORKBENCH, ::WorkbenchScreen)
        BinderKey.register()
        ClientEditor.register()
        ClientPlayNetworking.registerGlobalReceiver(SetSyncPayload.TYPE) { payload, context -> context.client().execute { ClientSets.receive(payload) } }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.set.SetViewPayload.TYPE) { payload, context ->
            context.client().execute { ClientSets.receive(payload) }
        }
        ClientPlayNetworking.registerGlobalReceiver(dev.pigalot.cobbleboosters.set.SetProgressPayload.TYPE) { payload, context ->
            context.client().execute { ClientSets.receive(payload) }
        }
        ClientPlayNetworking.registerGlobalReceiver(EconomySyncPayload.TYPE) { payload, context ->
            // In single player the integrated server already holds the same data; only replace it on remote servers.
            if (context.client().singleplayerServer == null) {
                try {
                    CardDataManager.economy = payload.toEconomy()
                    // Faces bake in finishes and form multipliers.
                    dev.pigalot.cobbleboosters.client.card.CardFaceBaker.clear()
                    ClientCollection.dataRevision++
                    JeiHook.dataChanged()
                } catch (e: Exception) {
                    // Keep playing with the previous data rather than dropping the connection.
                    CobbleBoosters.LOGGER.error("Could not read the server's economy data", e)
                }
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(RideBonusPayload.TYPE) { payload, _ ->
            val bonus = payload.bonus
            if (bonus.isEmpty) RideBonuses.client.remove(payload.entityId) else RideBonuses.client[payload.entityId] = bonus
        }
        ClientEntityEvents.ENTITY_UNLOAD.register { entity, _ -> RideBonuses.client.remove(entity.id) }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> ClientSets.clear() }
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            RideBonuses.client.clear()
            PlayerSkins.clear()
        }
        // Skin lookups belong to the world they were made in.
        ClientPlayConnectionEvents.JOIN.register { _, _, _ -> PlayerSkins.clear() }
        ClientPlayNetworking.registerGlobalReceiver(WalletPayload.TYPE) { payload, _ ->
            ClientWallet.wallet = payload
            if (payload.message.string.isNotEmpty()) ClientWallet.messageAt = Util.getMillis()
        }
        // Binder add-on items are tinted with their add-on colour.
        ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 0) return@register -1
            val id = stack.get(ModComponents.BINDER_ADDON) ?: return@register -1
            FastColor.ARGB32.opaque(spriteTint(CardDataManager.economy.addons[id]?.color ?: 0xFFFFFF))
        }, ModItems.BINDER_ADDON)
        ClientPlayNetworking.registerGlobalReceiver(CollectionInfoPayload.TYPE) { payload, _ ->
            ClientCollection.onInfo(payload)
        }
        ClientPlayNetworking.registerGlobalReceiver(CollectionChunkPayload.TYPE) { payload, _ ->
            if (!ClientCollection.onChunk(payload)) requestResync()
        }
        ClientPlayNetworking.registerGlobalReceiver(CollectionDeltaPayload.TYPE) { payload, _ ->
            if (!ClientCollection.onDelta(payload)) requestResync()
        }
        // Nothing from one server or world may carry over to the next.
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ ->
            ClientCollection.reset()
            ClientWallet.reset()
            // In single player the economy belongs to the integrated server, which may still be shutting down.
            if (Minecraft.getInstance().singleplayerServer == null) {
                CardDataManager.economy = EconomyData.EMPTY
            }
        }
        ClientPlayNetworking.registerGlobalReceiver(BinderSummaryPayload.TYPE) { payload, _ ->
            ClientCollection.summary = payload
        }
        // Binder cover (layer 0) is tinted with its tier colour.
        ColorProviderRegistry.ITEM.register({ stack, layer ->
            if (layer != 0) return@register -1
            val tier = stack.get(ModComponents.BINDER_TIER) ?: "leather"
            FastColor.ARGB32.opaque(spriteTint(CardDisplayRegistry.binderTier(tier)?.color ?: 0x8A5A34))
        }, ModItems.BINDER)

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(CardStyle)
        ModelArtBaker.register()
        CardFaceBaker.register()
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.POKEMON_CARD, CardItemRenderer)
        BlockEntityRenderers.register(
            ModBlocks.DISPLAY_ENTITY,
            ::CardDisplayRenderer
        )
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.TRAINER_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.ITEM_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.META_CARD, CardItemRenderer)
        BuiltinItemRendererRegistry.INSTANCE.register(ModItems.BOOSTER_PACK, BoosterRenderer)
        ClientPlayNetworking.registerGlobalReceiver(BoosterRevealPayload.TYPE) { payload, context ->
            context.client().setScreen(BoosterRevealScreen(payload.booster, payload.cards, payload.godPack))
        }

        TooltipComponentCallback.EVENT.register { data ->
            when (data) {
                is CardTooltipData -> CardPreviewTooltip(
                    EconomyService.pokemonStack(data.card, data.status),
                )
                is TrainerCardTooltipData -> CardPreviewTooltip(
                    TrainerCardItem.stack(data.card, data.kind).also {
                        if (data.status != CardStatus.NONE) it.set(ModComponents.CARD_STATUS, data.status)
                    },
                )
                else -> null
            }
        }
        ItemTooltipCallback.EVENT.register { stack, _, _, lines ->
            // A set card: "Tidal Shore 003/020" under the rarity line.
            stack.get(ModComponents.CARD)?.set?.let { setId ->
                val set = ClientSets.get(setId)
                val number = set?.let { SetRules.number(it, stack.get(ModComponents.CARD)!!) }
                val text = ClientSets.name(setId).copy()
                if (set != null && number != null) text.append(" %03d/%03d".format(number, set.size))
                lines.add(minOf(2, lines.size), text.withStyle { it.withColor(set?.def?.color ?: 0xAAAAAA) })
            }
            setGateLines(stack, lines)
            val isCard = stack.has(ModComponents.CARD) ||
                stack.has(ModComponents.TRAINER_CARD) ||
                stack.has(ModComponents.ITEM_CARD) ||
                stack.has(ModComponents.META_CARD)
            if (isCard && ClientConfig.current.cardPreview == ClientConfig.Preview.SHIFT && !Screen.hasShiftDown()) {
                lines += Component.translatable("tooltip.cobbleboosters.card.preview_hint").withStyle(ChatFormatting.DARK_GRAY)
            }
            if (lines.any { it.string == CardStatusText.DIVIDER }) TooltipDividers.apply(lines)
        }
    }

    /**
     * Under a card's tooltip, one line per effect tied to a set: the set and level it needs, and whether it is on for
     * this player (and how strong) or off until then.
     */
    private fun setGateLines(stack: ItemStack, lines: MutableList<Component>) {
        if (ClientSets.effectGates.isEmpty() && ClientSets.cardGates.isEmpty()) return
        val gated = mutableListOf<Triple<dev.pigalot.cobbleboosters.card.CardEffect, dev.pigalot.cobbleboosters.data.SetGate, ResourceLocation?>>()
        stack.get(ModComponents.CARD)?.let { card ->
            card.effects.forEach { e -> ClientSets.effectGates[e.effect]?.let { gated += Triple(e, it, card.set) } }
        }
        (stack.get(ModComponents.TRAINER_CARD) ?: stack.get(ModComponents.ITEM_CARD))?.let { card ->
            val entries = ClientSets.cardGates[card.trainer]
            card.effects.forEachIndexed { i, e ->
                val entry = entries?.getOrNull(i)?.takeIf { it.first == e.effect } ?: entries?.firstOrNull { it.first == e.effect }
                (entry?.second ?: ClientSets.effectGates[e.effect])?.let { gated += Triple(e, it, null) }
            }
        }
        for ((e, gate, cardSet) in gated) {
            val where = ClientSets.gateLevel(gate, cardSet)
            val setName = where?.let { ClientSets.name(it.first.id).string } ?: if (gate.set == null) "its set" else gate.set.toString()
            val levelName = where?.let { (set, level) -> dev.pigalot.cobbleboosters.set.SetService.levelName(set.def, level).string }
            val m = ClientSets.multiplier(gate, cardSet)
            val effectName = CardDisplayRegistry.effectLine(e.effect, e.value).string
            val needs = if (levelName != null) "$setName: $levelName" else setName
            lines += if (m > 0) {
                // Perks are all or nothing once on, like on the server.
                val strength = if (gate.scale == dev.pigalot.cobbleboosters.data.GateScale.NONE ||
                    e.isPerk
                ) {
                    ""
                } else {
                    " at ${(m * 100).toInt().coerceAtLeast(1)}%"
                }
                Component.literal("◆ $effectName ($needs)$strength").withStyle(ChatFormatting.GOLD)
            } else {
                Component.literal("◇ $effectName: off until $needs").withStyle(ChatFormatting.DARK_GRAY)
            }
        }
    }
}
