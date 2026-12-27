package dev.pigalot.cobbleboosters

import dev.pigalot.cobbleboosters.binder.BinderAccessory
import dev.pigalot.cobbleboosters.binder.OpenBinderPayload
import dev.pigalot.cobbleboosters.booster.BoosterRevealPayload
import dev.pigalot.cobbleboosters.booster.BoosterSources
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CardDrops
import dev.pigalot.cobbleboosters.card.PlayerCardDrops
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.command.CardCommands
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.EconomySyncPayload
import dev.pigalot.cobbleboosters.economy.TraderOffers
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.CobblemonHooks
import dev.pigalot.cobbleboosters.effect.Curses
import dev.pigalot.cobbleboosters.effect.EffectSwitches
import dev.pigalot.cobbleboosters.effect.ItemCardBattles
import dev.pigalot.cobbleboosters.effect.ItemCardHooks
import dev.pigalot.cobbleboosters.effect.Magnet
import dev.pigalot.cobbleboosters.effect.RideBonusPayload
import dev.pigalot.cobbleboosters.effect.RideBonuses
import dev.pigalot.cobbleboosters.effect.SpawnLure
import dev.pigalot.cobbleboosters.effect.WildHooks
import dev.pigalot.cobbleboosters.effect.WildLevel
import dev.pigalot.cobbleboosters.legacy.LegacyConverter
import dev.pigalot.cobbleboosters.legacy.LegacyItems
import dev.pigalot.cobbleboosters.progress.CardDex
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModBlocks
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.registry.ModMenus
import dev.pigalot.cobbleboosters.registry.ModRecipes
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import dev.pigalot.cobbleboosters.set.SetSyncPayload
import io.wispforest.accessories.api.AccessoriesAPI
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.fabricmc.fabric.api.resource.ResourceManagerHelper
import net.minecraft.server.packs.PackType
import org.slf4j.LoggerFactory

object CobbleBoosters : ModInitializer {
    const val MOD_ID = "cobbleboosters"
    val LOGGER = LoggerFactory.getLogger(MOD_ID)

    override fun onInitialize() {
        ModComponents.init()
        ModBlocks.init()
        ModItems.init()
        ModStats.register()
        CardDex.register()
        AccessoriesAPI.registerAccessory(ModItems.BINDER, BinderAccessory)
        ModMenus.init()
        ModRecipes.init()
        CollectionService.register()
        EconomyService.register()
        OpenBinderPayload.register()
        EffectSwitches.register()
        SetService.register()
        dev.pigalot.cobbleboosters.set.SetMenu.register()
        dev.pigalot.cobbleboosters.editor.EditorNet.register()

        ResourceManagerHelper.get(PackType.SERVER_DATA).registerReloadListener(CardDataManager)

        PayloadTypeRegistry.playS2C().register(CardDisplaySyncPayload.TYPE, CardDisplaySyncPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(BoosterRevealPayload.TYPE, BoosterRevealPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(EconomySyncPayload.TYPE, EconomySyncPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(RideBonusPayload.TYPE, RideBonusPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(SetSyncPayload.TYPE, SetSyncPayload.STREAM_CODEC)
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            // Display first: the client parses the economy against the synced rarities.
            ServerPlayNetworking.send(handler.player, CardDisplayRegistry.current)
            ServerPlayNetworking.send(handler.player, CardDataManager.economySync)
            ServerPlayNetworking.send(handler.player, SetRegistry.sync)
        }
        dev.pigalot.cobbleboosters.editor.EditorLayer.register()
        ServerLifecycleEvents.SERVER_STARTING.register { server ->
            ModConfig.load()
            dev.pigalot.cobbleboosters.editor.EditorService.start(server)
        }
        ServerLifecycleEvents.SERVER_STOPPED.register { dev.pigalot.cobbleboosters.editor.EditorService.stop() }
        // Species are loaded by now, so booster covers can be worked out.
        ServerLifecycleEvents.SERVER_STARTED.register { refreshDisplay() }
        ServerLifecycleEvents.START_DATA_PACK_RELOAD.register { server, _ -> dev.pigalot.cobbleboosters.editor.EditorService.beforeReload(server) }
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register { server, _, success ->
            // The config is re-read even when the data packs failed (the old data stays), so clients get the new
            // perk settings either way.
            ModConfig.load()
            afterDataChange(server)
        }

        ActiveCardEffects.register()
        CobblemonHooks.register()
        WildHooks.register()
        WildLevel.register()
        TraderOffers.register()
        LegacyItems.register()
        LegacyConverter.register()
        Curses.register()
        RideBonuses.register()
        Magnet.register()
        PlayerCardDrops.register()
        SpawnLure.register()
        CardDrops.register()
        BoosterSources.register()
        ItemCardBattles.register()
        ItemCardHooks.register()
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ -> CardCommands.register(dispatcher) }
    }

    /**
     * After card data changed (a reload, or a live editor change): caches, display data, set checks, and the new data
     * sent to every player.
     */
    fun afterDataChange(server: net.minecraft.server.MinecraftServer) {
        ActiveCardEffects.invalidateAll()
        CollectionService.forgetSentCopies()
        refreshDisplay()
        server.playerList.players.forEach {
            try {
                SetService.reconcile(it)
            } catch (e: Exception) {
                LOGGER.warn("Card set check failed for {}: {}", it.scoreboardName, e.toString())
            }
        }
        server.playerList.players.forEach {
            ServerPlayNetworking.send(it, CardDisplayRegistry.current)
            ServerPlayNetworking.send(it, CardDataManager.economySync)
            ServerPlayNetworking.send(it, SetRegistry.sync)
        }
    }

    private fun refreshDisplay() {
        SpeciesCatalog.invalidate()
        CardDisplayRegistry.update(CardDisplayRegistry.fromData(CardDataManager.data))
        SetRegistry.rebuild(CardDataManager.data, SpeciesCatalog.all)
        warnCardsWithoutEffects()
    }

    /** Logs species and rarities whose new cards would roll no effects (see CardRoller.cardsWithoutEffects). */
    private fun warnCardsWithoutEffects() {
        val empty = CardDataManager.roller.cardsWithoutEffects(SpeciesCatalog.all.map { it.id to it.info })
        for ((rarity, species) in empty) {
            val shown = species.take(10).joinToString { it.path } + if (species.size > 10) ", ... (${species.size} in all)" else ""
            LOGGER.warn("Card data: {} cards of {} would have no effects (no effect pool offers them anything): {}", rarity, species.size, shown)
        }
    }
}
