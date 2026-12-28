package dev.pigalot.cobbleboosters.collection

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.PokemonCard
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import java.util.UUID

/** Client -> server: take a card out of the collection, store the carried card, or deposit every card in the inventory. */
data class CollectionActionPayload(val action: Int, val team: Boolean, val index: Int, val expect: ItemStack) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val TAKE = 0
        const val STORE_CARRIED = 1
        const val DEPOSIT_INVENTORY = 2

        /** The client's copy is out of step: send a full copy again. */
        const val RESYNC = 3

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

/**
 * Server -> client: the open binder's equipped totals and counts, for the summary box. [states] goes with [effects]:
 * an ActiveCardEffects.EffectState ordinal each (perks are always active). [counts]: Pokémon cards, pockets, trainer
 * cards, trainer slots, item cards, item slots, effect limit (0: none), effects using the limit.
 */
data class BinderSummaryPayload(val effects: List<CardEffect>, val counts: List<Int>, val states: List<Int> = emptyList()) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<BinderSummaryPayload>(parseId("binder_summary"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, BinderSummaryPayload> = StreamCodec.composite(
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            BinderSummaryPayload::effects,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()),
            BinderSummaryPayload::counts,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()),
            BinderSummaryPayload::states,
            ::BinderSummaryPayload,
        )
    }
}

/**
 * The card collection: a personal section per player and a team section per FTB Teams party team, each with a size
 * limit and an on/off switch in config (`collection`). With both off there is no Collection tab and spare cards stay
 * in inventories. Reached through a binder's Collection tab or a Card Cabinet (both are a [BinderMenu]).
 */
object CollectionService {
    fun register() {
        PayloadTypeRegistry.playC2S().register(CollectionActionPayload.TYPE, CollectionActionPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(CollectionInfoPayload.TYPE, CollectionInfoPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(CollectionChunkPayload.TYPE, CollectionChunkPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(CollectionDeltaPayload.TYPE, CollectionDeltaPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(BinderSummaryPayload.TYPE, BinderSummaryPayload.STREAM_CODEC)
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> forget(handler.player.uuid) }
        ServerPlayNetworking.registerGlobalReceiver(CollectionActionPayload.TYPE) { payload, context ->
            val player = context.player()
            context.server().execute { handle(player, payload) }
        }
    }

    fun personalEnabled() = ModConfig.current.collection.personal.enabled

    /** The player's party team, if team collections are on and they are in one. */
    fun teamFor(player: ServerPlayer): TeamRef? =
        if (ModConfig.current.collection.team.enabled) TeamLookup.teamOf(player.uuid) else null

    /** The cards in the player's section, to look at (a copy of the list; the stacks are the stored ones). */
    fun cards(player: ServerPlayer, team: Boolean): List<ItemStack> = list(player, team)?.toList().orEmpty()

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

    /**
     * Takes the cards [pick] chooses out of the player's section (in order, one card per stack), telling viewers.
     * [pick] is asked about each card in turn and may change its mind as it goes (it sees each card once).
     */
    fun takeWhere(player: ServerPlayer, team: Boolean, pick: (ItemStack) -> Boolean): List<ItemStack> {
        val list = list(player, team) ?: return emptyList()
        val taken = mutableListOf<ItemStack>()
        var i = 0
        while (i < list.size) {
            if (pick(list[i])) {
                taken += list.removeAt(i)
                changed(player, team, CollectionDeltaPayload.REMOVE, i, ItemStack.EMPTY)
            } else {
                i++
            }
        }
        return taken
    }

    /** Stores [stack] (a card) in the player's section; returns what didn't fit (empty if everything was stored). */
    fun store(player: ServerPlayer, stack: ItemStack, team: Boolean, autoDust: Boolean = true): ItemStack {
        if (!BinderMenu.isAnyCard(stack)) return stack
        val list = list(player, team) ?: return stack
        // Auto-dust: spare plain copies are dusted instead of stored (player setting, if the economy allows it).
        if (autoDust && autoDusts(player, stack, list)) {
            val economy = EconomyService
            val gained = economy.dust(player, listOf(stack))
            if (gained > 0) {
                economy.sendWallet(player, economy.message("auto_dusted", listOf(gained)))
                return ItemStack.EMPTY
            }
        }
        val room = (limit(team) - list.size).coerceAtLeast(0)
        val n = minOf(room, stack.count)
        if (n <= 0) return stack
        repeat(n) {
            val card = stack.copyWithCount(1)
            list += card
            changed(player, team, CollectionDeltaPayload.ADD, list.size - 1, card)
        }
        return stack.copyWithCount(stack.count - n)
    }

    private fun autoDusts(player: ServerPlayer, stack: ItemStack, section: List<ItemStack>): Boolean {
        val economy = EconomyService
        if (!CardDataManager.economy.autoDustAllowed || !economy.wallet(player).autoDust) return false
        val card = stack.get(ModComponents.CARD) ?: return false
        val incoming = PokemonCard(card, CardStatus.of(stack))
        return economy.rules().autoDust(incoming, section.mapNotNull { it.get(ModComponents.CARD) })
    }

    /** A full copy of both sections, at most once a second per player however often a client causes one. */
    private fun throttledResync(player: ServerPlayer) {
        val now = player.server.tickCount
        if (now - (lastResync[player.uuid] ?: Int.MIN_VALUE / 2) < 20) return
        lastResync[player.uuid] = now
        sync(player, force = true)
    }

    /** Applies a collection action from [player] (who must have a binder or cabinet open). Public for game tests. */
    fun handle(player: ServerPlayer, payload: CollectionActionPayload) {
        val menu = player.containerMenu as? BinderMenu ?: return
        if (!menu.data.cabinet && !menu.data.collectionTab) return
        // As vanilla does for clicks and buttons: the menu must still be usable (binder still held, block in reach).
        if (!player.isAlive || !menu.stillValid(player)) return
        when (payload.action) {
            CollectionActionPayload.RESYNC -> throttledResync(player)
            CollectionActionPayload.TAKE -> {
                // A section that is gone (turned off, team left) gets a fresh copy so the client stops showing it.
                val list = list(player, payload.team) ?: return throttledResync(player)
                // The client's index may be stale (a teammate changed the list): fall back to finding the same card.
                var i = payload.index
                if (i !in list.indices || !ItemStack.isSameItemSameComponents(list[i], payload.expect)) {
                    i = list.indexOfFirst { ItemStack.isSameItemSameComponents(it, payload.expect) }
                }
                if (i < 0) return throttledResync(player)
                val card = list.removeAt(i)
                changed(player, payload.team, CollectionDeltaPayload.REMOVE, i, ItemStack.EMPTY)
                if (menu.carried.isEmpty) menu.setCarried(card) else player.giveOrDrop(card)
                menu.broadcastChanges()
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

    /** Revision per section (owner id, team?). In memory only: clients always get a full copy after a restart. */
    private val revisions = HashMap<Pair<UUID, Boolean>, Int>()
    private val lastResync = HashMap<UUID, Int>()

    /**
     * What each online player's client holds, per section (team?): the owner and revision last sent. Opening a binder
     * only sends a section again when this is out of date, so an unchanged collection costs no bandwidth.
     */
    private val sent = HashMap<UUID, MutableMap<Boolean, Pair<UUID, Int>>>()

    private fun owner(player: ServerPlayer, team: Boolean): UUID? = if (team) teamFor(player)?.id else player.uuid

    private fun revision(owner: UUID, team: Boolean) = revisions[owner to team] ?: 0

    /** The current revision of a section. For tests and the pack test tools. */
    fun revisionOf(owner: UUID, team: Boolean) = revision(owner, team)

    /** Records one change and sends it to everyone viewing that section (teammates included). */
    private fun changed(player: ServerPlayer, team: Boolean, op: Int, index: Int, stack: ItemStack) {
        CollectionStore.get(player.server).setDirty()
        val owner = owner(player, team) ?: return
        val revision = revision(owner, team) + 1
        revisions[owner to team] = revision
        val delta = CollectionDeltaPayload(team, owner, revision, op, index, stack.copy())
        val viewers = if (team) teamFor(player)?.members ?: setOf(player.uuid) else setOf(player.uuid)
        for (uuid in viewers) {
            val viewer = player.server.playerList.getPlayer(uuid) ?: continue
            // Not viewing: they get the changes when they next open a binder or cabinet.
            if (viewer.containerMenu !is BinderMenu) continue
            val held = sent.getOrPut(uuid) { HashMap() }
            if (held[team] != owner to revision - 1) {
                // Their copy was already behind: a delta can't fix it, a full copy can.
                sync(viewer, force = true)
                continue
            }
            if (ServerPlayNetworking.canSend(viewer, CollectionDeltaPayload.TYPE)) {
                ServerPlayNetworking.send(viewer, delta)
                held[team] = owner to revision
            }
        }
    }

    /**
     * Brings [player]'s client up to date: a full copy, in chunks, of each section it doesn't already hold at the
     * current revision ([force]: of both). The team name and limits are always sent; they're tiny.
     */
    fun sync(player: ServerPlayer, force: Boolean = false) {
        if (!ServerPlayNetworking.canSend(player, CollectionChunkPayload.TYPE)) return
        val team = teamFor(player)
        val store = CollectionStore.get(player.server)
        ServerPlayNetworking.send(player, CollectionInfoPayload(team?.name ?: "", listOf(limit(false), limit(true))))
        val held = sent.getOrPut(player.uuid) { HashMap() }
        fun section(isTeam: Boolean, owner: UUID, cards: List<ItemStack>) {
            val revision = revision(owner, isTeam)
            if (!force && held[isTeam] == owner to revision) return
            CollectionChunkPayload.chunks(isTeam, owner, revision, cards).forEach { ServerPlayNetworking.send(player, it) }
            held[isTeam] = owner to revision
        }
        section(false, player.uuid, if (personalEnabled()) store.list(player.uuid, false) else emptyList())
        val teamOwner = team?.id ?: NO_TEAM
        section(true, teamOwner, team?.let { store.list(it.id, true) } ?: emptyList())
    }

    /** Copies sent to clients may not match after a reload (a section switched off, say): send fresh ones next time. */
    fun forgetSentCopies() {
        sent.clear()
    }

    /** Forgets per-player bookkeeping when a player leaves. */
    fun forget(player: UUID) {
        lastResync.remove(player)
        sent.remove(player)
    }

    private val NO_TEAM = UUID(0, 0)

    /** Totals and counts for the binder being viewed (whether or not it is worn). */
    fun sendSummary(player: ServerPlayer, binder: ItemStack) {
        if (!ServerPlayNetworking.canSend(player, BinderSummaryPayload.TYPE)) return
        val tier = BinderTiers.of(binder)
        val items = BinderMenu.contents(binder)
        // The worn binder also gets the team badges teammates wear; their count isn't the binder's.
        val own = ActiveCardEffects.trainerCards(binder)
        val (pokemon, trainers) = ActiveCardEffects.counted(player, binder)
        val partyCards = (0 until tier.itemSlots).count { !items[BinderMenu.ITEM_START + it].isEmpty }
        // Perks are listed by name and level (first), then every effect's real total, perks' share included.
        val data = CardDataManager.data
        val breakdown = ActiveCardEffects.breakdown(pokemon, data, trainers)
        val totals = ActiveCardEffects.computeTotals(pokemon, data, ModConfig.current.stacking, trainers)
        val off = CollectionStore.get(player.server).wallet(player.uuid).offEffects
        val limited = ActiveCardEffects.limit(pokemon, trainers, totals, data, ModConfig.current.effectLimit, off)
        ServerPlayNetworking.send(
            player,
            BinderSummaryPayload(
                breakdown.perks.map { (id, level) -> CardEffect(id, level.toDouble()) } + totals.map { (id, v) -> CardEffect(id, v) },
                listOf(pokemon.size, tier.pockets, own.size, tier.trainerSlots, partyCards, tier.itemSlots, limited.max, limited.used),
                breakdown.perks.map { 0 } + totals.keys.map { (limited.states[it] ?: ActiveCardEffects.EffectState.ACTIVE).ordinal },
            ),
        )
    }
}
