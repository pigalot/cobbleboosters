package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level

/**
 * Holds up to [BinderMenu.SIZE] cards. The first binder in a player's inventory is their active binder:
 * its cards' effects apply to them (see ActiveCardEffects).
 */
class BinderItem(properties: Properties) : Item(properties) {

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (player is ServerPlayer) {
            val slot = if (hand == InteractionHand.MAIN_HAND) player.inventory.selected else Inventory.SLOT_OFFHAND
            player.openMenu(object : ExtendedScreenHandlerFactory<BinderOpenData> {
                override fun getScreenOpeningData(player: ServerPlayer) = BinderOpenData(slot, BinderMenu.trainerSlotCount())
                override fun getDisplayName(): Component = stack.hoverName
                override fun createMenu(syncId: Int, inventory: Inventory, p: Player): AbstractContainerMenu =
                    BinderMenu.server(syncId, inventory, stack, slot)
            })
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val items = stack.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.toList() ?: emptyList()
        val pokemon = items.count(BinderMenu::isCard)
        val trainers = items.count(BinderMenu::isTrainerCard)
        tooltip += Component.translatable("tooltip.cobbleboosters.binder.count", pokemon, BinderMenu.SIZE).withStyle(ChatFormatting.GRAY)
        if (trainers > 0) tooltip += Component.translatable("tooltip.cobbleboosters.binder.trainers", trainers).withStyle(ChatFormatting.GRAY)
        tooltip += Component.translatable("tooltip.cobbleboosters.binder.hint").withStyle(ChatFormatting.DARK_GRAY)
    }
}
