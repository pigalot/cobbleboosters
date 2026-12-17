package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.WorkbenchOpenData
import dev.pigalot.cobbleboosters.economy.Workbenches
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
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
        val addons = dev.pigalot.cobbleboosters.data.CardDataManager.economy.addons
        for (id in stack.getOrDefault(ModComponents.BINDER_ADDONS, emptyList())) {
            val addon = addons[id]
            val name = Component.translatableWithFallback("cobbleboosters.binder_addon.${id.namespace}.${id.path}", addon?.name ?: id.path)
            tooltip += Component.literal("+ ").append(name).withStyle { it.withColor(addon?.color ?: 0xAAAAAA) }
        }
        tooltip += Component.translatable("tooltip.cobbleboosters.binder.hint").withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        /** Workbench actions this binder's Workshop offers (add-on unlocks, or all with the config switch). */
        fun workshopActions(stack: ItemStack): List<String> =
            if (dev.pigalot.cobbleboosters.config.ModConfig.current.collection.workshopWithoutAddons) {
                WorkbenchOpenData.ALL
            } else {
                EconomyService.unlocks(stack).let { u -> WorkbenchOpenData.ALL.filter { it in u } }
            }

        /** Opens the binder worn in the Card Binder accessory slot (the open-binder key). False if none is worn. */
        fun openWorn(player: ServerPlayer): Boolean {
            val binder = ActiveCardEffects.wornBinder(player) ?: return false
            open(player, binder, WORN)
            return true
        }

        /** [open]'s slot for a binder worn in the accessory slot rather than held in the inventory. */
        const val WORN = -1

        /**
         * Opens [stack], which is in inventory slot [slot] or, with [WORN], in the accessory slot. The menu (and its
         * Workshop) closes as soon as that stack is no longer there.
         */
        fun open(player: ServerPlayer, stack: ItemStack, slot: Int) {
            val holds: (Player) -> Boolean = if (slot == WORN) {
                { p -> !p.isRemoved && ActiveCardEffects.wornBinder(p) === stack }
            } else {
                { p -> !p.isRemoved && p.inventory.getItem(slot) === stack }
            }
            val tier = BinderTiers.of(stack)
            val team = CollectionService.teamFor(player)
            val config = dev.pigalot.cobbleboosters.config.ModConfig.current.collection
            val unlocks = EconomyService.unlocks(stack)
            val workshopActions = workshopActions(stack)
            val data = BinderOpenData(
                slot, tier.id, tier.pages, tier.trainerSlots, tier.itemSlots,
                CollectionService.personalEnabled(), team != null, team?.name ?: "",
                collectionTab = config.binderTabWithoutAddon || "collection" in unlocks,
                workshop = workshopActions.isNotEmpty(),
            )
            player.openMenu(object : ExtendedScreenHandlerFactory<BinderOpenData> {
                override fun getScreenOpeningData(player: ServerPlayer) = data
                override fun getDisplayName(): Component = stack.hoverName
                override fun createMenu(syncId: Int, inventory: Inventory, p: Player): AbstractContainerMenu {
                    val menu = BinderMenu.server(syncId, inventory, stack, slot, data, holds)
                    menu.collectionStore = { card, isTeam -> CollectionService.store(player, card, isTeam) }
                    menu.onContentsChanged = { CollectionService.sendSummary(player, stack) }
                    menu.openWorkshop = {
                        Workbenches.open(
                            player,
                            WorkbenchOpenData(workshopActions, slot, workbench = false, tier = tier.id),
                            stack.hoverName,
                            holds,
                            binder = stack
                        ) {
                            // Reopened fresh, so tabs a newly fitted add-on unlocks show up.
                            if (holds(player)) open(player, stack, slot)
                        }
                    }
                    return menu
                }
            })
            CollectionService.sync(player)
        }
    }
}
