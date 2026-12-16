package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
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
 * A card binder. Its tier (`cobbleboosters:binder_tier`, config `binder_tiers`) sets how many cards it equips. Only a
 * binder worn in the Accessories `card_binder` slot applies its cards (see ActiveCardEffects).
 */
class BinderItem(properties: Properties) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val tier = stack.get(ModComponents.BINDER_TIER) ?: BinderTiers.DEFAULT
        val display = CardDisplayRegistry.binderTier(tier)
        val fallback = display?.name ?: tier.replaceFirstChar(Char::uppercase) + " Binder"
        return Component.translatableWithFallback("item.cobbleboosters.binder.$tier", fallback)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (player is ServerPlayer) open(player, stack, if (hand == InteractionHand.MAIN_HAND) player.inventory.selected else Inventory.SLOT_OFFHAND)
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val tier = stack.get(ModComponents.BINDER_TIER) ?: BinderTiers.DEFAULT
        val display = CardDisplayRegistry.binderTier(tier)
        val items = stack.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.toList() ?: emptyList()
        val pokemon = items.count(BinderMenu::isCard)
        val trainers = items.count(BinderMenu::isTrainerCard)
        val itemCards = items.count(BinderMenu::isItemCard)
        if (display != null) {
            tooltip += Component.translatable("tooltip.cobbleboosters.binder.tier", display.pages, display.pages * 9).withStyle(ChatFormatting.GRAY)
            tooltip += Component.translatable("tooltip.cobbleboosters.binder.count", pokemon, display.pages * 9).withStyle(ChatFormatting.GRAY)
            tooltip += Component.translatable("tooltip.cobbleboosters.binder.trainers", trainers, display.trainerSlots).withStyle(ChatFormatting.GRAY)
            tooltip += Component.translatable("tooltip.cobbleboosters.binder.items", itemCards, display.itemSlots).withStyle(ChatFormatting.GRAY)
        }
        tooltip += Component.translatable("tooltip.cobbleboosters.binder.hint").withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        fun open(player: ServerPlayer, stack: ItemStack, slot: Int) {
            val tier = BinderTiers.of(stack)
            val team = CollectionService.teamFor(player)
            val data = BinderOpenData(
                slot, tier.id, tier.pages, tier.trainerSlots, tier.itemSlots,
                CollectionService.personalEnabled(), team != null, team?.name ?: "",
            )
            player.openMenu(object : ExtendedScreenHandlerFactory<BinderOpenData> {
                override fun getScreenOpeningData(player: ServerPlayer) = data
                override fun getDisplayName(): Component = stack.hoverName
                override fun createMenu(syncId: Int, inventory: Inventory, p: Player): AbstractContainerMenu {
                    val menu = BinderMenu.server(syncId, inventory, stack, slot, data)
                    menu.collectionStore = { card, isTeam -> CollectionService.store(player, card, isTeam) }
                    menu.onContentsChanged = { CollectionService.sendSummary(player, stack) }
                    return menu
                }
            })
            CollectionService.sync(player)
        }
    }
}
