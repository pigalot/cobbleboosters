package dev.pigalot.cobbleboosters.collection

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/** Client -> server: take a card out of the collection, store the carried card, or deposit every card in the inventory. */
data class CollectionActionPayload(val action: Int, val team: Boolean, val index: Int, val expect: ItemStack) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val TAKE = 0
        const val STORE_CARRIED = 1
        const val DEPOSIT_INVENTORY = 2

        val TYPE = CustomPacketPayload.Type<CollectionActionPayload>(parseId("collection_action"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CollectionActionPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CollectionActionPayload::action,
            ByteBufCodecs.BOOL, CollectionActionPayload::team,
            ByteBufCodecs.VAR_INT, CollectionActionPayload::index,
            ItemStack.OPTIONAL_STREAM_CODEC, CollectionActionPayload::expect,
            ::CollectionActionPayload,
        )
    }
}

/** Server -> client: the player's collection sections (sent when a binder opens and after every change). */
data class CollectionContentsPayload(
    val personal: List<ItemStack>,
    val team: List<ItemStack>,
    val teamName: String,
    val limits: List<Int>,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<CollectionContentsPayload>(parseId("collection_contents"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CollectionContentsPayload> = StreamCodec.composite(
            ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()), CollectionContentsPayload::personal,
            ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()), CollectionContentsPayload::team,
            ByteBufCodecs.STRING_UTF8, CollectionContentsPayload::teamName,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), CollectionContentsPayload::limits,
            ::CollectionContentsPayload,
        )
    }
}

/** Server -> client: the open binder's equipped totals and counts, for the summary box. */
data class BinderSummaryPayload(val effects: List<CardEffect>, val counts: List<Int>) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<BinderSummaryPayload>(parseId("binder_summary"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, BinderSummaryPayload> = StreamCodec.composite(
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            BinderSummaryPayload::effects,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()),
            BinderSummaryPayload::counts,
            ::BinderSummaryPayload,
        )
    }
}

/**
 * The card collection: a personal section per player and a team section per FTB Teams party team, each with a size
 * limit and an on/off switch in config (`collection`). With both off there is no Collection tab and spare cards stay
 * in inventories. Only reachable through an open binder.
 */
object CollectionService {
    fun register() {
        PayloadTypeRegistry.playC2S().register(CollectionActionPayload.TYPE, CollectionActionPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(CollectionContentsPayload.TYPE, CollectionContentsPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(BinderSummaryPayload.TYPE, BinderSummaryPayload.STREAM_CODEC)
        ServerPlayNetworking.registerGlobalReceiver(CollectionActionPayload.TYPE) { payload, context ->
            val player = context.player()
            context.server().execute { handle(player, payload) }
        }
    }

    fun personalEnabled() = ModConfig.current.collection.personal.enabled

    /** The player's party team, if team collections are on and they are in one. */
    fun teamFor(player: ServerPlayer): TeamRef? =
        if (ModConfig.current.collection.team.enabled) TeamLookup.teamOf(player.uuid) else null

    private fun list(player: ServerPlayer, team: Boolean): MutableList<ItemStack>? {
        val store = CollectionStore.get(player.server)
        return if (team) {
            teamFor(player)?.let { store.list(it.id, true) }
        } else if (personalEnabled()) {
            store.list(player.uuid, false)
        } else {
            null
        }
    }

    private fun limit(team: Boolean) = with(ModConfig.current.collection) { if (team) this.team.maxCards else personal.maxCards }

    /** Stores [stack] (a card) in the player's section; returns what didn't fit (empty if everything was stored). */
    fun store(player: ServerPlayer, stack: ItemStack, team: Boolean): ItemStack {
        if (!BinderMenu.isAnyCard(stack)) return stack
        val list = list(player, team) ?: return stack
        // Auto-dust: spare plain copies are dusted instead of stored (player setting, if the economy allows it).
        if (autoDusts(player, stack, list)) {
            val economy = dev.pigalot.cobbleboosters.economy.EconomyService
            val gained = economy.dust(player, listOf(stack))
            if (gained > 0) {
                economy.sendWallet(player, economy.message("auto_dusted", listOf(gained)))
                return ItemStack.EMPTY
            }
        }
        val room = (limit(team) - list.size).coerceAtLeast(0)
        val n = minOf(room, stack.count)
        if (n <= 0) return stack
        repeat(n) { list += stack.copyWithCount(1) }
        changed(player, team)
        return stack.copyWithCount(stack.count - n)
    }

    private fun autoDusts(player: ServerPlayer, stack: ItemStack, section: List<ItemStack>): Boolean {
        val economy = dev.pigalot.cobbleboosters.economy.EconomyService
        if (!CardDataManager.economy.autoDustAllowed || !economy.wallet(player).autoDust) return false
        val card = stack.get(ModComponents.CARD) ?: return false
        val incoming = dev.pigalot.cobbleboosters.economy.PokemonCard(card, dev.pigalot.cobbleboosters.card.CardStatus.of(stack))
        return economy.rules().autoDust(incoming, section.mapNotNull { it.get(ModComponents.CARD) })
    }

    /** Applies a collection action from [player] (who must have a binder open). Public for game tests. */
    fun handle(player: ServerPlayer, payload: CollectionActionPayload) {
        val menu = player.containerMenu as? BinderMenu ?: return
        if (!menu.data.cabinet && !menu.data.collectionTab) return
        when (payload.action) {
            CollectionActionPayload.TAKE -> {
                val list = list(player, payload.team) ?: return
                // The client's index may be stale (a teammate changed the list): fall back to finding the same card.
                var i = payload.index
                if (i !in list.indices || !ItemStack.isSameItemSameComponents(list[i], payload.expect)) {
                    i = list.indexOfFirst { ItemStack.isSameItemSameComponents(it, payload.expect) }
                }
                if (i < 0) return sync(player)
                val card = list.removeAt(i)
                if (menu.carried.isEmpty) {
                    menu.setCarried(card)
                } else if (!player.inventory.add(card)) {
                    player.drop(card, false)
                }
                menu.broadcastChanges()
                changed(player, payload.team)
            }
            CollectionActionPayload.STORE_CARRIED -> {
                val carried = menu.carried
                if (carried.isEmpty) return
                menu.setCarried(store(player, carried, payload.team))
                menu.broadcastChanges()
            }
            CollectionActionPayload.DEPOSIT_INVENTORY -> {
                val inv = player.inventory
                for (slot in 0 until inv.items.size) {
                    val stack = inv.items[slot]
                    if (!BinderMenu.isAnyCard(stack)) continue
                    inv.items[slot] = store(player, stack, payload.team)
                }
                menu.broadcastChanges()
            }
        }
    }

    /** Re-sends the section to everyone viewing it (teammates included). */
    private fun changed(player: ServerPlayer, team: Boolean) {
        CollectionStore.get(player.server).setDirty()
        if (!team) return sync(player)
        val members = teamFor(player)?.members ?: return sync(player)
        for (uuid in members) {
            val other = player.server.playerList.getPlayer(uuid) ?: continue
            if (other.containerMenu is BinderMenu || other == player) sync(other)
        }
    }

    fun sync(player: ServerPlayer) {
        if (!ServerPlayNetworking.canSend(player, CollectionContentsPayload.TYPE)) return
        val team = teamFor(player)
        val store = CollectionStore.get(player.server)
        ServerPlayNetworking.send(
            player,
            CollectionContentsPayload(
                personal = if (personalEnabled()) store.list(player.uuid, false).toList() else emptyList(),
                team = team?.let { store.list(it.id, true).toList() } ?: emptyList(),
                teamName = team?.name ?: "",
                limits = listOf(limit(false), limit(true)),
            ),
        )
    }

    /** Totals and counts for the binder being viewed (whether or not it is worn). */
    fun sendSummary(player: ServerPlayer, binder: net.minecraft.world.item.ItemStack) {
        if (!ServerPlayNetworking.canSend(player, BinderSummaryPayload.TYPE)) return
        val tier = BinderTiers.of(binder)
        val items = BinderMenu.contents(binder)
        val pokemon = ActiveCardEffects.cards(binder)
        val trainers = ActiveCardEffects.trainerCards(binder)
        val partyCards = (0 until tier.itemSlots).count { !items[BinderMenu.ITEM_START + it].isEmpty }
        val totals = ActiveCardEffects.computeTotals(pokemon, CardDataManager.data, ModConfig.current.stacking, trainers)
        ServerPlayNetworking.send(
            player,
            BinderSummaryPayload(
                totals.map { (id, v) -> CardEffect(id, v) },
                listOf(pokemon.size, tier.pockets, trainers.size, tier.trainerSlots, partyCards, tier.itemSlots),
            ),
        )
    }
}
