package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModMenus
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents

/** Sent to the client when a binder opens: which inventory slot holds it, and how many trainer slots there are. */
data class BinderOpenData(val lockedSlot: Int, val trainerSlots: Int) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, BinderOpenData> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BinderOpenData::lockedSlot,
            ByteBufCodecs.VAR_INT, BinderOpenData::trainerSlots,
            ::BinderOpenData,
        )
    }
}

/**
 * A 6x9 page of Pokémon card slots, a column of trainer card slots (config `binder.trainer_slots`), and the player
 * inventory. The binder being viewed is locked in place (it can't be picked up, swapped or quick-moved) so the menu
 * always writes back to the right stack.
 *
 * Storage layout in the binder item: indices 0-53 Pokémon cards, 54-62 trainer cards, 63-68 item cards (party 1-6).
 * Item cards sit in a column on the right; slot N applies to whoever is in party slot N.
 */
class BinderMenu private constructor(
    syncId: Int,
    playerInventory: Inventory,
    private val container: Container,
    private val lockedSlot: Int,
    val trainerSlots: Int,
    private val binder: ItemStack?,
) : AbstractContainerMenu(ModMenus.BINDER, syncId) {

    companion object {
        const val ROWS = 6
        const val SIZE = ROWS * 9
        const val TRAINER_MAX = 9

        /** Item card slots: one per party slot (1-6). */
        const val ITEM_SLOTS = 6
        const val ITEM_START = SIZE + TRAINER_MAX
        const val STORAGE = ITEM_START + ITEM_SLOTS

        /** Trainer column position (left of the main grid, outside the vanilla background). */
        const val TRAINER_X = -22
        const val TRAINER_Y = 18

        /** Item card column position (right of the main grid). */
        const val ITEM_X = 184
        const val ITEM_Y = 18

        fun server(syncId: Int, inventory: Inventory, binder: ItemStack, lockedSlot: Int): BinderMenu {
            val trainerSlots = trainerSlotCount()
            returnOverflow(inventory.player, binder, trainerSlots)
            return BinderMenu(syncId, inventory, BinderContainer(binder), lockedSlot, trainerSlots, binder)
        }

        fun client(syncId: Int, inventory: Inventory, data: BinderOpenData) =
            BinderMenu(syncId, inventory, SimpleContainer(STORAGE), data.lockedSlot, data.trainerSlots, null)

        fun trainerSlotCount() = ModConfig.current.binder.trainerSlots.coerceIn(0, TRAINER_MAX)

        fun isCard(stack: ItemStack) = stack.item is PokemonCardItem && stack.has(ModComponents.CARD)
        fun isTrainerCard(stack: ItemStack) = stack.item is TrainerCardItem && stack.has(ModComponents.TRAINER_CARD)
        fun isItemCard(stack: ItemStack) = stack.item is TrainerCardItem && stack.has(ModComponents.ITEM_CARD)

        /** If the server lowered `trainer_slots`, hand cards in now-hidden trainer slots back to the player. */
        private fun returnOverflow(player: Player, binder: ItemStack, trainerSlots: Int) {
            val items = net.minecraft.core.NonNullList.withSize(STORAGE, ItemStack.EMPTY)
            binder.getOrDefault(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY).copyInto(items)
            var changed = false
            for (i in SIZE + trainerSlots until ITEM_START) {
                val stack = items[i]
                if (stack.isEmpty) continue
                if (!player.inventory.add(stack.copy())) player.drop(stack.copy(), false)
                items[i] = ItemStack.EMPTY
                changed = true
            }
            if (changed) binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }

    private val binderSlotCount = SIZE + trainerSlots + ITEM_SLOTS

    /** Menu slot index of the first item card slot (party slot 1). */
    val itemSlotsStart get() = SIZE + trainerSlots

    init {
        container.startOpen(playerInventory.player)
        for (row in 0 until ROWS) for (col in 0 until 9) {
            addSlot(FilteredSlot(container, col + row * 9, 8 + col * 18, 18 + row * 18, ::isCard))
        }
        for (i in 0 until trainerSlots) {
            addSlot(FilteredSlot(container, SIZE + i, TRAINER_X, TRAINER_Y + i * 18, ::isTrainerCard))
        }
        for (i in 0 until ITEM_SLOTS) {
            addSlot(FilteredSlot(container, ITEM_START + i, ITEM_X, ITEM_Y + i * 18, ::isItemCard))
        }
        val offset = (ROWS - 4) * 18
        for (row in 0 until 3) for (col in 0 until 9) {
            val index = col + row * 9 + 9
            addSlot(playerSlot(playerInventory, index, 8 + col * 18, 103 + row * 18 + offset))
        }
        for (col in 0 until 9) {
            addSlot(playerSlot(playerInventory, col, 8 + col * 18, 161 + offset))
        }
    }

    /** Menu slot index of the first player inventory slot. */
    val playerSlotsStart get() = binderSlotCount

    private fun playerSlot(inventory: Inventory, index: Int, x: Int, y: Int): Slot =
        if (index == lockedSlot) LockedSlot(inventory, index, x, y) else Slot(inventory, index, x, y)

    override fun clicked(slotId: Int, button: Int, clickType: ClickType, player: Player) {
        // Number keys / F swap the hovered slot with a hotbar or offhand slot: never move the open binder that way.
        if (clickType == ClickType.SWAP && button == lockedSlot) return
        super.clicked(slotId, button, clickType, player)
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY
        val stack = slot.item
        val original = stack.copy()
        val moved = when {
            index < binderSlotCount -> moveItemStackTo(stack, binderSlotCount, slots.size, true)
            isCard(stack) -> moveItemStackTo(stack, 0, SIZE, false)
            isTrainerCard(stack) -> trainerSlots > 0 && moveItemStackTo(stack, SIZE, SIZE + trainerSlots, false)
            isItemCard(stack) -> moveItemStackTo(stack, itemSlotsStart, binderSlotCount, false)
            else -> false
        }
        if (!moved) return ItemStack.EMPTY
        if (stack.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player): Boolean {
        if (binder == null) return true
        val held = player.inventory.getItem(lockedSlot)
        return held === binder && !player.isRemoved
    }

    override fun removed(player: Player) {
        super.removed(player)
        container.stopOpen(player)
    }

    private class FilteredSlot(container: Container, index: Int, x: Int, y: Int, private val accepts: (ItemStack) -> Boolean) :
        Slot(container, index, x, y) {
        override fun mayPlace(stack: ItemStack) = accepts(stack)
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
            slot < SIZE -> isCard(stack)
            slot < ITEM_START -> isTrainerCard(stack)
            else -> isItemCard(stack)
        }

        override fun setChanged() {
            super.setChanged()
            binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }
}
