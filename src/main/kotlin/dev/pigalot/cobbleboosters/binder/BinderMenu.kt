package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModMenus
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents

/**
 * A 6x9 page of card slots over the player inventory. The binder being viewed is locked in place
 * (it can't be picked up, swapped or quick-moved) so the menu always writes back to the right stack.
 */
class BinderMenu private constructor(
    syncId: Int,
    playerInventory: Inventory,
    private val container: Container,
    private val lockedSlot: Int,
    private val binder: ItemStack?,
) : AbstractContainerMenu(ModMenus.BINDER, syncId) {

    companion object {
        const val ROWS = 6
        const val SIZE = ROWS * 9

        fun server(syncId: Int, inventory: Inventory, binder: ItemStack, lockedSlot: Int) =
            BinderMenu(syncId, inventory, BinderContainer(binder), lockedSlot, binder)

        fun client(syncId: Int, inventory: Inventory, lockedSlot: Int) =
            BinderMenu(syncId, inventory, SimpleContainer(SIZE), lockedSlot, null)

        fun isCard(stack: ItemStack) = stack.item is PokemonCardItem && stack.has(ModComponents.CARD)
    }

    init {
        container.startOpen(playerInventory.player)
        for (row in 0 until ROWS) for (col in 0 until 9) {
            addSlot(CardSlot(container, col + row * 9, 8 + col * 18, 18 + row * 18))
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
        val moved = if (index < SIZE) {
            moveItemStackTo(stack, SIZE, slots.size, true)
        } else {
            isCard(stack) && moveItemStackTo(stack, 0, SIZE, false)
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

    private class CardSlot(container: Container, index: Int, x: Int, y: Int) : Slot(container, index, x, y) {
        override fun mayPlace(stack: ItemStack) = isCard(stack)
    }

    private class LockedSlot(inventory: Inventory, index: Int, x: Int, y: Int) : Slot(inventory, index, x, y) {
        override fun mayPickup(player: Player) = false
        override fun mayPlace(stack: ItemStack) = false
    }

    /** Reads cards from the binder stack and writes every change straight back to it. */
    private class BinderContainer(private val binder: ItemStack) : SimpleContainer(SIZE) {
        init {
            binder.getOrDefault(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY).copyInto(items)
        }

        override fun canPlaceItem(slot: Int, stack: ItemStack) = isCard(stack)

        override fun setChanged() {
            super.setChanged()
            binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }
}
