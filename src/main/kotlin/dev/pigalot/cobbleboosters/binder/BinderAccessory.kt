package dev.pigalot.cobbleboosters.binder

import io.wispforest.accessories.api.Accessory
import net.minecraft.world.item.ItemStack

/**
 * How Accessories treats the binder. Right-clicking an accessory normally puts it on (or swaps it with the worn
 * one), which would take the click before the binder could open. A binder is put on by placing it in the Card
 * Binder slot of the Accessories screen; right-click always opens it.
 */
object BinderAccessory : Accessory {
    override fun canEquipFromUse(stack: ItemStack): Boolean = false
}
