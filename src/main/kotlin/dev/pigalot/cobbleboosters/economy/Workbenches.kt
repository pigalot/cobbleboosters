package dev.pigalot.cobbleboosters.economy

import com.mojang.serialization.MapCodec
import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerFactory
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.phys.BlockHitResult

/** Opening the Workbench menu (block or binder Workshop) and the Card Cabinet. */
object Workbenches {
    /**
     * [binder]: for a Workshop, the binder it belongs to (add-ons on its Apply tab go on this binder), and [back]
     * reopens it.
     */
    fun open(
        player: ServerPlayer,
        data: WorkbenchOpenData,
        title: Component,
        validator: (Player) -> Boolean,
        binder: ItemStack? = null,
        back: (() -> Unit)? = null,
    ) {
        player.openMenu(object : ExtendedScreenHandlerFactory<WorkbenchOpenData> {
            override fun getScreenOpeningData(player: ServerPlayer) = data
            override fun getDisplayName() = title
            override fun createMenu(syncId: Int, inventory: Inventory, p: Player): AbstractContainerMenu =
                WorkbenchMenu(syncId, inventory, data, validator, binder).also { it.backToBinder = back }
        })
        EconomyService.sendWallet(player)
        CollectionService.sync(player)
    }

    fun inReach(level: Level, pos: BlockPos, block: Block): (Player) -> Boolean = { p ->
        !p.isRemoved && level.getBlockState(pos).`is`(block) && p.distanceToSqr(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5) <= 64.0
    }

    fun openCabinet(player: ServerPlayer, title: Component, validator: (Player) -> Boolean) {
        val team = CollectionService.teamFor(player)
        val data = BinderOpenData(
            BinderItem.WORN, "", 0, 0, 0, CollectionService.personalEnabled(), team != null, team?.name ?: "",
            collectionTab = true, workshop = false, cabinet = true,
        )
        player.openMenu(object : ExtendedScreenHandlerFactory<BinderOpenData> {
            override fun getScreenOpeningData(player: ServerPlayer) = data
            override fun getDisplayName() = title
            override fun createMenu(syncId: Int, inventory: Inventory, p: Player): AbstractContainerMenu {
                val menu = BinderMenu.cabinet(syncId, inventory, data, validator)
                menu.collectionStore = { card, isTeam -> CollectionService.store(player, card, isTeam) }
                return menu
            }
        })
        CollectionService.sync(player)
    }
}

/** Base for our two facing blocks. */
abstract class FacingBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
}

/** Card Workbench: every economy action (each still switchable in the economy data). */
class CardWorkbenchBlock(properties: Properties) : FacingBlock(properties) {
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = CODEC

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (player is ServerPlayer) {
            Workbenches.open(
                player,
                WorkbenchOpenData(WorkbenchOpenData.ALL, BinderItem.WORN, workbench = true),
                name,
                Workbenches.inReach(level, pos, this),
            )
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        val CODEC: MapCodec<CardWorkbenchBlock> = simpleCodec(::CardWorkbenchBlock)
    }
}

/** Card Cabinet: opens the player's (and team's) collection. */
class CardCabinetBlock(properties: Properties) : FacingBlock(properties) {
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = CODEC

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (player is ServerPlayer) {
            if (!CollectionService.personalEnabled() && CollectionService.teamFor(player) == null) {
                player.displayClientMessage(Component.translatable("message.cobbleboosters.collection_off"), true)
            } else {
                Workbenches.openCabinet(player, name, Workbenches.inReach(level, pos, this))
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        val CODEC: MapCodec<CardCabinetBlock> = simpleCodec(::CardCabinetBlock)
    }
}

/** A binder add-on (`cobbleboosters:binder_addon` says which); applied to a binder at the Card Workbench. */
class BinderAddonItem(properties: Properties) : Item(properties) {
    override fun getName(stack: ItemStack): Component {
        val id = stack.get(ModComponents.BINDER_ADDON) ?: return super.getName(stack)
        return name(id)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val id = stack.get(ModComponents.BINDER_ADDON) ?: return
        val addon = CardDataManager.economy.addons[id] ?: return
        if (addon.description.isNotEmpty()) {
            tooltip += Component.translatableWithFallback("cobbleboosters.binder_addon.${id.namespace}.${id.path}.description", addon.description)
                .withStyle(ChatFormatting.GRAY)
        }
        for (u in addon.unlocks.sorted()) {
            tooltip += Component.literal("• ").append(Component.translatable("cobbleboosters.workbench.action.$u")).withStyle(ChatFormatting.BLUE)
        }
        addon.minTier?.let { tooltip += Component.translatable("tooltip.cobbleboosters.addon.min_tier", it).withStyle(ChatFormatting.DARK_GRAY) }
        tooltip += Component.translatable("tooltip.cobbleboosters.addon.hint").withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        fun name(id: ResourceLocation): Component {
            val fallback = CardDataManager.economy.addons[id]?.name ?: id.path
            return Component.translatableWithFallback("cobbleboosters.binder_addon.${id.namespace}.${id.path}", fallback)
        }

        fun stack(id: ResourceLocation): ItemStack =
            ItemStack(ModItems.BINDER_ADDON).also { it.set(ModComponents.BINDER_ADDON, id) }
    }
}
