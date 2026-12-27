package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.Curses
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.effect.PlayerToggle
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModMenus
import dev.pigalot.cobbleboosters.set.SetMenu
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import io.netty.buffer.ByteBuf
import net.minecraft.core.NonNullList
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents

/** Sent to the client when a binder (or the Card Cabinet) opens. */
data class BinderOpenData(
    /** Inventory slot of the open binder (locked in place), or [BinderItem.WORN]: a worn binder, or the Card Cabinet. */
    val lockedSlot: Int,
    val tier: String,
    val pages: Int,
    val trainerSlots: Int,
    val itemSlots: Int,
    /** Collection sections this player can use: personal enabled, team available (enabled + in a party team). */
    val personal: Boolean,
    val team: Boolean,
    val teamName: String,
    /** The binder has the Collection tab (Collection Link add-on or config). */
    val collectionTab: Boolean = true,
    /** The binder has a Workshop (some add-on unlocks a Workbench action). */
    val workshop: Boolean = false,
    /** Opened from a Card Cabinet: collection only, no binder. */
    val cabinet: Boolean = false,
) {
    companion object {
        private val SIZES: StreamCodec<ByteBuf, List<Int>> = ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list())
        val STREAM_CODEC: StreamCodec<ByteBuf, BinderOpenData> = StreamCodec.composite(
            SIZES,
            {
                val flags = (if (it.personal) 1 else 0) or (if (it.team) 2 else 0) or (if (it.collectionTab) 4 else 0) or
                    (if (it.workshop) 8 else 0) or (if (it.cabinet) 16 else 0)
                listOf(it.lockedSlot, it.pages, it.trainerSlots, it.itemSlots, flags)
            },
            ByteBufCodecs.STRING_UTF8,
            BinderOpenData::tier,
            ByteBufCodecs.STRING_UTF8,
            BinderOpenData::teamName,
        ) { s, tier, teamName ->
            val f = s[4]
            BinderOpenData(s[0], tier, s[1], s[2], s[3], f and 1 != 0, f and 2 != 0, teamName, f and 4 != 0, f and 8 != 0, f and 16 != 0)
        }
    }
}

/**
 * The binder screen's menu. A binder holds only *equipped* cards:
 * - Pokémon cards in 3x3 pages (tier `pages`), shown two pages at a time like an open binder;
 * - trainer cards (tier `trainer_slots`) in the left column;
 * - item cards (tier `item_slots`) in the right column, slot N for party slot N.
 * Spare cards live in the Collection tab (CollectionService) or in inventories.
 *
 * The binder being viewed is locked in place so the menu always writes back to the right stack. A worn binder (opened
 * with the open-binder key) has no inventory slot to lock; the menu closes if it is taken off.
 *
 * Storage layout in the binder item ([STORAGE] = 195 positions, under ItemContainerContents' 256 limit):
 * 0-8 trainer cards, 9-14 item cards (party 1-6), 15-194 Pokémon card pockets (up to [MAX_PAGES] pages).
 *
 * Menu slots: 0-17 the open spread, 18-26 trainer, 27-32 party items, 33-41 the collection tab's binder strip
 * (one page, turned with its own buttons), 42-77 player inventory. Slots outside the tier or the current tab are
 * inactive. Positions come from [BinderLayout]; card slots are drawn and hit-tested at card size by the screen.
 */
class BinderMenu private constructor(
    syncId: Int,
    private val playerInventory: Inventory,
    private val container: Container,
    val data: BinderOpenData,
    /** Server side: the binder is still where it was opened from, or the cabinet is still in reach. */
    private val validator: ((Player) -> Boolean)? = null,
) : AbstractContainerMenu(ModMenus.BINDER, syncId) {

    enum class Tab { BINDER, COLLECTION, SETS }

    companion object {
        const val MAX_PAGES = 20
        const val TRAINER_MAX = 9

        /** Item card slots: one per party slot. */
        const val ITEM_SLOTS = PartyCardEffects.PARTY_SIZE
        const val TRAINER_START = 0
        const val ITEM_START = TRAINER_START + TRAINER_MAX
        const val POCKET_START = ITEM_START + ITEM_SLOTS
        const val STORAGE = POCKET_START + MAX_PAGES * 9

        const val SPREAD_SLOTS = 18
        const val MENU_TRAINER = SPREAD_SLOTS
        const val MENU_ITEMS = MENU_TRAINER + TRAINER_MAX
        const val MENU_STRIP = MENU_ITEMS + ITEM_SLOTS
        const val PLAYER_START = MENU_STRIP + 9

        // Menu buttons (clickMenuButton ids).
        const val BUTTON_PREV = 0
        const val BUTTON_NEXT = 1
        const val BUTTON_TAB_BINDER = 2
        const val BUTTON_TAB_COLLECTION = 3
        const val BUTTON_SECTION_PERSONAL = 4
        const val BUTTON_SECTION_TEAM = 5
        const val BUTTON_WORKSHOP = 6

        const val BUTTON_STRIP_PREV = 7
        const val BUTTON_STRIP_NEXT = 8
        const val BUTTON_TAB_SETS = 9

        /** Switches PlayerToggle n on or off: button [BUTTON_TOGGLE] + n. */
        const val BUTTON_TOGGLE = 20

        /** [holds]: the player still has [binder] where it was opened from (by default, inventory slot [lockedSlot]). */
        fun server(
            syncId: Int,
            inventory: Inventory,
            binder: ItemStack,
            lockedSlot: Int,
            data: BinderOpenData,
            holds: (Player) -> Boolean = { p -> !p.isRemoved && !binder.isEmpty && p.inventory.getItem(lockedSlot) === binder },
        ): BinderMenu {
            returnOverflow(inventory.player, binder, BinderTiers.of(binder))
            return BinderMenu(syncId, inventory, BinderContainer(binder), data.copy(lockedSlot = lockedSlot), holds)
        }

        /** The Card Cabinet: the collection with no binder (pages and side slots are all off). */
        fun cabinet(syncId: Int, inventory: Inventory, data: BinderOpenData, validator: (Player) -> Boolean): BinderMenu =
            BinderMenu(syncId, inventory, SimpleContainer(STORAGE), data, validator)

        fun client(syncId: Int, inventory: Inventory, data: BinderOpenData) =
            BinderMenu(syncId, inventory, SimpleContainer(STORAGE), data)

        fun isCard(stack: ItemStack) = stack.item is PokemonCardItem && stack.has(ModComponents.CARD)
        fun isTrainerCard(stack: ItemStack) = stack.item is TrainerCardItem && stack.has(ModComponents.TRAINER_CARD)
        fun isItemCard(stack: ItemStack) = stack.item is TrainerCardItem && stack.has(ModComponents.ITEM_CARD)
        fun isAnyCard(stack: ItemStack) = isCard(stack) || isTrainerCard(stack) || isItemCard(stack)

        /** All binder positions as a list (empty stacks where nothing is stored). */
        fun contents(binder: ItemStack): NonNullList<ItemStack> {
            val items = NonNullList.withSize(STORAGE, ItemStack.EMPTY)
            binder.getOrDefault(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY).copyInto(items)
            return items
        }

        /** Cards in positions the binder's tier doesn't have (after the config shrank a tier) go back to the player. */
        private fun returnOverflow(player: Player, binder: ItemStack, tier: TierInfo) {
            val items = contents(binder)
            var changed = false
            for (i in 0 until STORAGE) {
                val inTier = when {
                    i < ITEM_START -> i - TRAINER_START < tier.trainerSlots
                    i < POCKET_START -> i - ITEM_START < tier.itemSlots
                    else -> i - POCKET_START < tier.pockets
                }
                if (inTier || items[i].isEmpty) continue
                player.giveOrDrop(items[i].copy())
                items[i] = ItemStack.EMPTY
                changed = true
            }
            if (changed) binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }

    var tab = if (data.cabinet) Tab.COLLECTION else Tab.BINDER
        private set

    /** The set open on the Sets tab (server: set by the client's view action; client: the one shown). */
    var viewedSet: ResourceLocation? = null

    /** Index of the open spread (two pages). */
    var spread = 0
        private set

    val spreads get() = (data.pages + 1) / 2

    /** The binder page the Collection tab's strip shows. */
    var stripPage = 0
        private set

    /** Collection section the Collection tab shows: false = personal, true = team. */
    var teamSection = !data.personal && data.team
        private set

    /** Server side: stores a card in the open collection section; returns what's left (empty if all stored). */
    var collectionStore: ((ItemStack, Boolean) -> ItemStack)? = null

    /** Server side: opens the binder's Workshop (replaces this menu). */
    var openWorkshop: (() -> Unit)? = null

    /** Server side: the binder item this menu shows (null for the Card Cabinet and on the client). */
    var binderStack: ItemStack? = null

    /** Server side: called after the binder's contents change (effect summary refresh). */
    var onContentsChanged: (() -> Unit)? = null

    /** Set when the binder's cards change; the next [broadcastChanges] runs [onContentsChanged] (summary refresh). */
    private var contentsDirty = true

    init {
        container.startOpen(playerInventory.player)
        for (i in 0 until SPREAD_SLOTS) {
            addSlot(PageSlot(BinderLayout.pocketX(i / 9, i % 9), BinderLayout.pocketY(i % 9), Tab.BINDER) { pocketIndex(i) })
        }
        val trainers = maxOf(1, data.trainerSlots)
        for (i in 0 until TRAINER_MAX) {
            val x = BinderLayout.trainerX(minOf(i, trainers - 1), trainers)
            val y = BinderLayout.trainerY(minOf(i, trainers - 1))
            addSlot(TieredSlot(TRAINER_START + i, x, y, ::isTrainerCard) { tab == Tab.BINDER && i < data.trainerSlots })
        }
        for (i in 0 until ITEM_SLOTS) {
            addSlot(TieredSlot(ITEM_START + i, BinderLayout.itemCardX(), BinderLayout.itemCardY(i), ::isItemCard) { tab == Tab.BINDER && i < data.itemSlots })
        }
        for (i in 0 until 9) {
            addSlot(PageSlot(BinderLayout.stripX(i), BinderLayout.stripY(i), Tab.COLLECTION) { stripPage * 9 + i })
        }
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlot(playerSlot(col + row * 9 + 9, BinderLayout.INV_X + col * 18, BinderLayout.INV_Y + row * 18))
            }
        }
        for (col in 0 until 9) addSlot(playerSlot(col, BinderLayout.INV_X + col * 18, BinderLayout.INV_Y + 58))
    }

    private fun pocketIndex(spreadSlot: Int) = spread * SPREAD_SLOTS + spreadSlot

    private fun playerSlot(index: Int, x: Int, y: Int): Slot =
        if (index == data.lockedSlot) LockedSlot(playerInventory, index, x, y) else Slot(playerInventory, index, x, y)

    override fun clickMenuButton(player: Player, id: Int): Boolean {
        when (id) {
            BUTTON_PREV -> if (spread > 0) spread-- else return false
            BUTTON_NEXT -> if (spread < spreads - 1) spread++ else return false
            BUTTON_TAB_BINDER -> if (!data.cabinet) tab = Tab.BINDER else return false
            BUTTON_TAB_COLLECTION -> if ((data.personal || data.team) && (data.collectionTab || data.cabinet)) tab = Tab.COLLECTION else return false
            // The client can't check that sets exist the same way; the server refuses the tab when there are none.
            BUTTON_TAB_SETS -> if (data.collectionTab || data.cabinet) {
                if (player is ServerPlayer && !SetMenu.offered(this)) return false
                tab = Tab.SETS
                if (player is ServerPlayer) SetMenu.refresh(player)
            } else {
                return false
            }
            BUTTON_WORKSHOP -> {
                if (!data.workshop || data.cabinet) return false
                openWorkshop?.invoke()
            }
            BUTTON_STRIP_PREV -> if (stripPage > 0) stripPage-- else return false
            BUTTON_STRIP_NEXT -> if (stripPage < data.pages - 1) stripPage++ else return false
            BUTTON_SECTION_PERSONAL -> if (data.personal) teamSection = false else return false
            BUTTON_SECTION_TEAM -> if (data.team) teamSection = true else return false
            in BUTTON_TOGGLE until BUTTON_TOGGLE + PlayerToggle.entries.size -> {
                // Only the server keeps these; the client learns the new state from the wallet it is sent.
                val server = player as? ServerPlayer ?: return true
                val toggle = PlayerToggle.entries[id - BUTTON_TOGGLE]
                val wallet = CollectionStore.get(server.server).wallet(server.uuid)
                wallet.disabled = wallet.disabled xor toggle.bit
                CollectionStore.get(server.server).setDirty()
                ActiveCardEffects.update(server)
                EconomyService.sendWallet(server)
            }
            else -> return false
        }
        return true
    }

    override fun clicked(slotId: Int, button: Int, clickType: ClickType, player: Player) {
        // Number keys / F swap the hovered slot with a hotbar or offhand slot: never move the open binder that way.
        if (clickType == ClickType.SWAP && button == data.lockedSlot) return
        super.clicked(slotId, button, clickType, player)
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem() || !slot.mayPickup(player) || !slot.isActive) return ItemStack.EMPTY
        val stack = slot.item
        val original = stack.copy()

        if (index < PLAYER_START) {
            // Out of the binder: into the open collection section on the Collection tab, else the inventory.
            val store = collectionStore
            if (tab == Tab.COLLECTION && store != null) {
                val left = store(stack.copy(), teamSection)
                if (left.count == stack.count) return ItemStack.EMPTY
                slot.setByPlayer(left)
                return original
            }
            if (!moveItemStackTo(stack, PLAYER_START, slots.size, true)) return ItemStack.EMPTY
        } else {
            // Sets tab: into the open set (any set but locked ones if none is open). A locked set takes cards one at a
            // time, with the client's confirmation, never by shift-click.
            if (tab == Tab.SETS && isAnyCard(stack)) {
                if (player !is ServerPlayer) return ItemStack.EMPTY
                val set = SetRegistry.get(viewedSet)
                if (set?.def?.mode == SetMode.LOCKED) return ItemStack.EMPTY
                // One card at a time, out of the slot before it goes in: a level reward given during place() can use the
                // freed slot and is never wiped by clearing it afterwards. A card that doesn't fit goes back.
                var moved = 0
                SetService.batch(player) {
                    while (slot.hasItem() && ItemStack.isSameItemSameComponents(slot.item, stack)) {
                        val one = slot.remove(1)
                        if (SetService.place(player, one, set?.id) != null) {
                            moved++
                            continue
                        }
                        if (!slot.hasItem()) {
                            slot.set(one)
                        } else if (ItemStack.isSameItemSameComponents(slot.item, one)) {
                            slot.item.grow(1)
                        } else {
                            player.giveOrDrop(one)
                        }
                        break
                    }
                }
                if (moved == 0) return ItemStack.EMPTY
                slot.setChanged()
                // Not the original: vanilla repeats the move while it returns a stack that matches the slot.
                return ItemStack.EMPTY
            }
            val store = collectionStore
            if (tab == Tab.COLLECTION && store != null && isAnyCard(stack)) {
                val left = store(stack.copy(), teamSection)
                if (left.count == stack.count) return ItemStack.EMPTY
                slot.setByPlayer(left)
                return original
            }
            if (!insertIntoBinder(stack)) return ItemStack.EMPTY
        }
        if (stack.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    /** Puts a card from the inventory into the first free binder position of its kind (any page). */
    private fun insertIntoBinder(stack: ItemStack): Boolean {
        val range = when {
            isCard(stack) -> POCKET_START until POCKET_START + data.pages * 9
            isTrainerCard(stack) -> TRAINER_START until TRAINER_START + data.trainerSlots
            isItemCard(stack) -> ITEM_START until ITEM_START + data.itemSlots
            else -> return false
        }
        val free = range.firstOrNull { container.getItem(it).isEmpty } ?: return false
        container.setItem(free, stack.split(1))
        container.setChanged()
        contentsDirty = true
        return true
    }

    override fun stillValid(player: Player): Boolean = validator?.invoke(player) ?: true

    override fun broadcastChanges() {
        super.broadcastChanges()
        if (contentsDirty) {
            contentsDirty = false
            onContentsChanged?.invoke()
        }
    }

    override fun removed(player: Player) {
        super.removed(player)
        container.stopOpen(player)
    }

    // ---- slots ---------------------------------------------------------------------------------------------------

    /**
     * A Pokémon card pocket whose binder position follows a page: the open spread's pockets (on the Binder tab,
     * following [spread]) and the Collection tab's strip (one page, [stripPage], so cards can be moved between the
     * binder and the collection). [pocket] is the pocket index (0 = the first pocket of the first page).
     */
    private inner class PageSlot(x: Int, y: Int, private val shownOn: Tab, private val pocket: () -> Int) : Slot(container, 0, x, y) {
        private val pos get() = POCKET_START + pocket()
        private val inTier get() = pocket() < data.pages * 9
        override fun getItem(): ItemStack = if (inTier) container.getItem(pos) else ItemStack.EMPTY
        override fun set(stack: ItemStack) {
            if (!inTier) return
            container.setItem(pos, stack)
            setChanged()
        }
        override fun remove(amount: Int): ItemStack = if (inTier) container.removeItem(pos, amount) else ItemStack.EMPTY
        override fun getContainerSlot() = pos
        override fun mayPlace(stack: ItemStack) = inTier && isCard(stack)

        // A cursed card (binder_lock) stays in the binder.
        override fun mayPickup(player: Player) = !Curses.locksInBinder(item)
        override fun isActive() = tab == shownOn && inTier
        override fun isHighlightable() = false
        override fun setChanged() {
            container.setChanged()
            contentsDirty = true
        }
    }

    private inner class TieredSlot(index: Int, x: Int, y: Int, private val accepts: (ItemStack) -> Boolean, private val active: () -> Boolean) :
        Slot(container, index, x, y) {
        override fun mayPlace(stack: ItemStack) = active() && accepts(stack)
        override fun mayPickup(player: Player) = !Curses.locksInBinder(item)
        override fun isActive() = active()
        override fun isHighlightable() = false
        override fun setChanged() {
            super.setChanged()
            contentsDirty = true
        }
    }

    private class LockedSlot(inventory: Inventory, index: Int, x: Int, y: Int) : Slot(inventory, index, x, y) {
        override fun mayPickup(player: Player) = false
        override fun mayPlace(stack: ItemStack) = false
    }

    /** Reads cards from the binder stack and writes every change straight back to it. */
    private class BinderContainer(private val binder: ItemStack) : SimpleContainer(STORAGE) {
        init {
            binder.getOrDefault(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY).copyInto(items)
        }

        override fun canPlaceItem(slot: Int, stack: ItemStack) = when {
            slot < ITEM_START -> isTrainerCard(stack)
            slot < POCKET_START -> isItemCard(stack)
            else -> isCard(stack)
        }

        override fun setChanged() {
            super.setChanged()
            binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }
}
