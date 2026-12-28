package dev.pigalot.cobbleboosters.set

import com.mojang.serialization.JsonOps
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.data.SetReward
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import java.util.UUID

/** Client -> server: a Sets tab action on [set]: view it, put the carried card in pocket [slot], take one out, fill it. */
data class SetActionPayload(val action: Int, val set: ResourceLocation, val slot: Int, val confirm: Boolean) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val VIEW = 0
        const val PLACE_CARRIED = 1
        const val TAKE = 2

        /** Every fitting card from the inventory and the personal collection. */
        const val FILL = 3

        val TYPE = CustomPacketPayload.Type<SetActionPayload>(parseId("set_action"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SetActionPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetActionPayload::action,
            ResourceLocation.STREAM_CODEC, SetActionPayload::set,
            ByteBufCodecs.VAR_INT, SetActionPayload::slot,
            ByteBufCodecs.BOOL, SetActionPayload::confirm,
            ::SetActionPayload,
        )
    }
}

/**
 * Server -> client: the player's progress in the set they are looking at ([set]), and a filled count for every set
 * (for the list). [pockets]: slot to card (`slotted` and `locked` sets); [owned]: slot to best rarity ("" for a
 * hand-made card slot). [rewards]: a short description of each level's reward, in level order ("" for none).
 */
data class SetViewPayload(
    val set: ResourceLocation,
    val pockets: Map<Int, ItemStack>,
    val owned: Map<Int, String>,
    val claimed: List<String>,
    val rewards: List<String>,
    val counts: Map<ResourceLocation, Int>,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SetViewPayload>(parseId("set_view"))
        private val STRINGS = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list())
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SetViewPayload> = StreamCodec.of(
            { buf, p ->
                ResourceLocation.STREAM_CODEC.encode(buf, p.set)
                buf.writeVarInt(p.pockets.size)
                p.pockets.forEach { (i, s) ->
                    buf.writeVarInt(i)
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, s)
                }
                buf.writeVarInt(p.owned.size)
                p.owned.forEach { (i, r) ->
                    buf.writeVarInt(i)
                    buf.writeUtf(r)
                }
                STRINGS.encode(buf, p.claimed)
                STRINGS.encode(buf, p.rewards)
                buf.writeVarInt(p.counts.size)
                p.counts.forEach { (id, n) ->
                    ResourceLocation.STREAM_CODEC.encode(buf, id)
                    buf.writeVarInt(n)
                }
            },
            { buf ->
                val set = ResourceLocation.STREAM_CODEC.decode(buf)
                val pockets = (0 until buf.readVarInt()).associate { buf.readVarInt() to ItemStack.OPTIONAL_STREAM_CODEC.decode(buf) }
                val owned = (0 until buf.readVarInt()).associate { buf.readVarInt() to buf.readUtf() }
                val claimed = STRINGS.decode(buf)
                val rewards = STRINGS.decode(buf)
                val counts = (0 until buf.readVarInt()).associate { ResourceLocation.STREAM_CODEC.decode(buf) to buf.readVarInt() }
                SetViewPayload(set, pockets, owned, claimed, rewards, counts)
            },
        )
    }
}

/**
 * Server -> client: the player's progress in every set, for card tooltips (whether a set-gated effect is on, and how
 * strong): JSON `{set: {"levels": [reached ids], "score": rarity score, "completion": share filled}}`.
 */
data class SetProgressPayload(val json: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SetProgressPayload>(parseId("set_progress"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SetProgressPayload> =
            StreamCodec.composite(ByteBufCodecs.stringUtf8(SetSyncPayload.MAX_JSON), SetProgressPayload::json, ::SetProgressPayload)
    }
}

/** The Sets tab of the binder and Card Cabinet, server side: actions and what the client is sent. */
object SetMenu {
    private val lastAction = HashMap<Pair<UUID, Int>, Int>()

    fun register() {
        PayloadTypeRegistry.playC2S().register(SetActionPayload.TYPE, SetActionPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(SetViewPayload.TYPE, SetViewPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(SetProgressPayload.TYPE, SetProgressPayload.STREAM_CODEC)
        ServerPlayNetworking.registerGlobalReceiver(SetActionPayload.TYPE) { payload, context ->
            context.server().execute { handle(context.player(), payload) }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { handler, _ -> lastAction.keys.removeIf { it.first == handler.player.uuid } }
        SetService.onChanged = {
            sendProgress(it)
            refresh(it)
        }
    }

    /** Whether the menu offers the Sets tab: sets exist, and it has the Collection tab (or is a cabinet). */
    fun offered(menu: BinderMenu): Boolean = SetRegistry.sets.isNotEmpty() && (menu.data.cabinet || menu.data.collectionTab)

    /** Applies a Sets tab action from [player]. Public for game tests. */
    fun handle(player: ServerPlayer, payload: SetActionPayload) {
        val menu = player.containerMenu as? BinderMenu ?: return
        if (!offered(menu) || !player.isAlive || !menu.stillValid(player)) return
        // A set removed on reload can still give back its cards.
        if (payload.action == SetActionPayload.TAKE && SetRegistry.get(payload.set) == null) {
            val card = SetService.take(player, payload.set, payload.slot) ?: return
            if (menu.carried.isEmpty) menu.setCarried(card) else player.giveOrDrop(card)
            menu.broadcastChanges()
            return
        }
        val set = SetRegistry.get(payload.set) ?: return
        SetService.batch(player) { act(player, menu, set, payload) }
    }

    private fun act(player: ServerPlayer, menu: BinderMenu, set: ResolvedSet, payload: SetActionPayload) {
        // FILL walks the whole collection: twice a second at most.
        // A VIEW of another set is always answered (shift-click goes by it, and the client waits for the pockets);
        // repeats of the same set are throttled.
        val repeat = payload.action == SetActionPayload.VIEW && menu.viewedSet == set.id
        if (payload.action == SetActionPayload.FILL || repeat) {
            val now = player.server.tickCount
            val gap = if (payload.action == SetActionPayload.FILL) 10 else 2
            val key = player.uuid to payload.action
            if (now - (lastAction[key] ?: Int.MIN_VALUE / 2) < gap) return
            lastAction[key] = now
        }
        when (payload.action) {
            SetActionPayload.VIEW -> {
                menu.viewedSet = set.id
                send(player, set)
            }
            SetActionPayload.PLACE_CARRIED -> {
                val carried = menu.carried
                if (carried.isEmpty) return
                if (set.def.mode == SetMode.LOCKED && !payload.confirm) return
                // A locked set only takes the card in the pocket the player confirmed.
                // An open pocket; else a filled one with a weaker card (swapped); else (not locked) any open pocket it fits.
                var back: ItemStack? = null
                val placed = SetService.placeAt(player, carried, set, payload.slot) ||
                    (
                        (payload.confirm || set.def.replacedCard != dev.pigalot.cobbleboosters.data.ReplacedCard.DUST) &&
                            SetService.upgradeAt(player, carried, set, payload.slot)?.also { back = it } != null
                        ) ||
                    (set.def.mode != SetMode.LOCKED && SetService.place(player, carried, set.id) != null)
                if (!placed) {
                    val inPocket = SetService.store(player).pockets[set.id]?.get(payload.slot)
                    val why = if (inPocket != null && payload.slot in SetService.fittingSlots(set, carried)) "set_not_better" else "set_no_fit"
                    player.displayClientMessage(Component.translatable("message.cobbleboosters.$why").withStyle(ChatFormatting.RED), true)
                }
                // The card it replaced goes to the hand if that is now empty, else to the inventory.
                val old = back?.takeIf { !it.isEmpty }
                if (old != null && carried.isEmpty) menu.setCarried(old) else menu.setCarried(carried)
                if (old != null && !carried.isEmpty) player.giveOrDrop(old)
                menu.broadcastChanges()
            }
            SetActionPayload.TAKE -> {
                val card = SetService.take(player, set.id, payload.slot) ?: return
                if (menu.carried.isEmpty) menu.setCarried(card) else player.giveOrDrop(card)
                menu.broadcastChanges()
            }
            SetActionPayload.FILL -> {
                if (set.def.mode == SetMode.LOCKED && !payload.confirm) return
                if (set.def.mode == SetMode.OWNED) return
                var moved = 0
                val inv = player.inventory
                for (i in 0 until inv.items.size) {
                    val stack = inv.items[i]
                    if (!BinderMenu.isAnyCard(stack)) continue
                    while (!stack.isEmpty && SetService.place(player, stack, set.id) != null) moved++
                }
                // From the collection: only cards with an open pocket, each pocket counted once.
                val open = SetService.openSlots(player, set).toMutableSet()
                val taken = CollectionService.takeWhere(player, false) { stack ->
                    if (stack.get(ModComponents.CARD_STATUS)?.locked == true) return@takeWhere false
                    val slot = SetService.fittingSlots(set, stack).firstOrNull { it in open } ?: return@takeWhere false
                    open -= slot
                    true
                }
                for (stack in taken) {
                    if (SetService.place(player, stack, set.id) != null) moved++
                    if (!stack.isEmpty) CollectionService.store(player, stack, false, autoDust = false).takeIf { !it.isEmpty }?.let(player::giveOrDrop)
                }
                // Swaps that dust the old card need the confirmation (the client asks for it).
                val dusts = set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST
                val swapped = if (dusts && !payload.confirm) 0 else upgrade(player, set)
                menu.broadcastChanges()
                player.displayClientMessage(
                    if (swapped > 0) {
                        Component.translatable("message.cobbleboosters.set_filled_swapped", moved, swapped)
                    } else {
                        Component.translatable("message.cobbleboosters.set_filled", moved)
                    },
                    true,
                )
            }
        }
    }

    /**
     * The Fill button's second half: filled pockets of [set] get the best better card the player has, from the
     * inventory, then the personal collection. Replaced cards go to the collection (or are dusted, by the set's
     * `replaced`). Returns how many pockets got a better card.
     */
    private fun upgrade(player: ServerPlayer, set: ResolvedSet): Int {
        val pockets = SetService.store(player).pockets[set.id] ?: return 0
        if (pockets.isEmpty()) return 0
        // The cards on offer: inventory stacks (each can give as many cards as it holds), then the collection's.
        val inv = player.inventory.items.filter { BinderMenu.isAnyCard(it) && it.get(ModComponents.CARD_STATUS)?.locked != true }
        val stored = CollectionService.cards(player, false).filter { it.get(ModComponents.CARD_STATUS)?.locked != true }
        val left = java.util.IdentityHashMap<ItemStack, Int>().apply { (inv + stored).forEach { put(it, it.count) } }
        // First choose one card per pocket, so only the pocket's own card is replaced (a card swapped in and out
        // again in a `dust` set would be lost). A card above what the set's score counts gains nothing: the one that
        // reaches the cap with the lowest rarity is taken, saving better ones.
        val cap = SetService.scoreCap(set)
        fun worth(s: ItemStack) = minOf(SetService.orderOf(s), cap)
        val plan = LinkedHashMap<Int, ItemStack>()
        for (slot in pockets.keys.sorted()) {
            val now = pockets.getValue(slot)
            if (SetService.orderOf(now) >= cap) continue
            val pick = (inv + stored).filter { (left[it] ?: 0) > 0 && slot in SetService.upgradableSlotsFor(player, set, it) }
                .maxWithOrNull(compareBy<ItemStack>({ worth(it) }, { -SetService.orderOf(it) })) ?: continue
            if (worth(pick) <= worth(now)) continue
            plan[slot] = pick
            left[pick] = left.getValue(pick) - 1
        }
        if (plan.isEmpty()) return 0
        val wanted = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ItemStack, Boolean>()).apply { addAll(plan.values.filter { it in stored }) }
        val taken = if (wanted.isEmpty()) emptyList() else CollectionService.takeWhere(player, false) { it in wanted }
        var swapped = 0
        for ((slot, pick) in plan) {
            val stack = if (pick in wanted) taken.firstOrNull { it === pick } ?: continue else pick
            val old = SetService.upgradeAt(player, stack, set, slot) ?: continue
            swapped++
            if (!old.isEmpty) CollectionService.store(player, old, false, autoDust = false).takeIf { !it.isEmpty }?.let(player::giveOrDrop)
        }
        for (stack in taken) {
            if (!stack.isEmpty) CollectionService.store(player, stack, false, autoDust = false).takeIf { !it.isEmpty }?.let(player::giveOrDrop)
        }
        return swapped
    }

    /** Sends [player] their progress in every set (on joining, reloads and every change). */
    fun sendProgress(player: ServerPlayer) {
        if (!ServerPlayNetworking.canSend(player, SetProgressPayload.TYPE)) return
        val p = SetStore.get(player.server).peek(player.uuid)
        val data = CardDataManager.data
        val root = com.google.gson.JsonObject()
        for (set in SetRegistry.sets.values) {
            val fill = p?.let { SetService.fill(it, set) } ?: SetFill.EMPTY
            root.add(
                set.id.toString(),
                com.google.gson.JsonObject().apply {
                    add("levels", com.google.gson.JsonArray().also { a -> SetProgress.levelsReached(set, fill).forEach(a::add) })
                    addProperty("score", SetProgress.score(set, fill, data))
                    addProperty("completion", if (set.size == 0) 0.0 else fill.count.toDouble() / set.size)
                },
            )
        }
        ServerPlayNetworking.send(player, SetProgressPayload(root.toString()))
    }

    /** Sends the viewed set again to [player] if they have the Sets tab open. */
    fun refresh(player: ServerPlayer) {
        val menu = player.containerMenu as? BinderMenu ?: return
        if (menu.tab != BinderMenu.Tab.SETS) return
        val set = SetRegistry.get(menu.viewedSet) ?: SetRegistry.sets.values.firstOrNull() ?: return
        menu.viewedSet = set.id
        send(player, set)
    }

    fun send(player: ServerPlayer, set: ResolvedSet) {
        if (!ServerPlayNetworking.canSend(player, SetViewPayload.TYPE)) return
        val p = SetStore.get(player.server).peek(player.uuid)
        val pockets = if (set.def.mode ==
            SetMode.OWNED
        ) {
            emptyMap()
        } else {
            p?.pockets?.get(set.id).orEmpty().filterKeys { it in set.slots.indices }.mapValues { it.value.copy() }
        }
        val owned = if (set.def.mode == SetMode.OWNED) {
            p?.owned?.get(set.id).orEmpty().mapNotNull { (k, r) -> set.indexOfKey[k]?.let { it to r } }.toMap()
        } else {
            emptyMap()
        }
        val counts = SetRegistry.sets.values.associate { s -> s.id to (p?.let { SetService.fill(it, s).count } ?: 0) }
        val rewards = set.def.levels.map { l -> l.reward?.let { describe(player, it) } ?: "" }
        ServerPlayNetworking.send(player, SetViewPayload(set.id, pockets, owned, p?.claimed?.get(set.id).orEmpty().toList(), rewards, counts))
    }

    /** A reward in a few words: "Tidal Booster, 200 dust, Shore Master". Commands aren't shown. */
    private fun describe(player: ServerPlayer, r: SetReward): String {
        val parts = mutableListOf<String>()
        val ops = player.server.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        r.items.forEach { json ->
            ItemStack.CODEC.parse(ops, json).result().ifPresent { parts += if (it.count > 1) "${it.count}x ${it.hoverName.string}" else it.hoverName.string }
        }
        r.boosters.forEach { (id, n) -> parts += (if (n > 1) "${n}x " else "") + BoosterPackItem.name(id).string }
        val data = CardDataManager.data
        r.cards.forEach { id ->
            val kind = when (id) {
                in data.trainerCards -> CustomCardKind.TRAINER
                in data.itemCards -> CustomCardKind.ITEM
                else -> CustomCardKind.META
            }
            TrainerCardItem.create(id, kind)?.let { parts += it.hoverName.string }
        }
        if (r.dust > 0) parts += "${r.dust} dust"
        return parts.joinToString(", ")
    }
}
