package dev.pigalot.cobbleboosters

import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack

/** Puts [stack] in the player's inventory; whatever doesn't fit is dropped at their feet. */
fun Player.giveOrDrop(stack: ItemStack) {
    if (!inventory.add(stack)) drop(stack, false)
}
