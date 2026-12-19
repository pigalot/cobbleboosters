package dev.pigalot.cobbleboosters.display

import com.mojang.serialization.MapCodec
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.registry.ModBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Card Display: a pedestal showing one card above it, facing the way it was placed or slowly turning (sneak-use with
 * an empty hand). Use a card on it to put it in, use it with an empty hand to take it back. Breaking it drops the card.
 * The card is drawn by a block entity renderer (CardDisplayRenderer), only within 32 blocks.
 */
class CardDisplayBlock(properties: Properties) : HorizontalDirectionalBlock(properties), EntityBlock {
    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = CODEC

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CardDisplayBlockEntity(pos, state)

    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): ItemInteractionResult {
        val display = level.getBlockEntity(pos) as? CardDisplayBlockEntity ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        // Only an empty hand takes a card out; anything else is used as normal (placing a block against it, say).
        if (!BinderMenu.isAnyCard(stack) || !display.card.isEmpty) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
        if (!level.isClientSide) {
            // Creative players keep theirs, as with item frames.
            display.put(if (player.abilities.instabuild) stack.copyWithCount(1) else stack.split(1))
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1f, 1f)
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val display = level.getBlockEntity(pos) as? CardDisplayBlockEntity ?: return InteractionResult.PASS
        if (display.card.isEmpty) return InteractionResult.PASS
        if (!level.isClientSide) {
            if (player.isShiftKeyDown) {
                display.toggleSpin()
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, 1f, 1f)
            } else {
                player.giveOrDrop(display.take())
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 1f, 1f)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
        if (!state.`is`(newState.block)) {
            (level.getBlockEntity(pos) as? CardDisplayBlockEntity)?.let {
                if (!it.card.isEmpty) {
                    Containers.dropItemStack(
                        level,
                        pos.x + 0.5,
                        pos.y + 0.5,
                        pos.z + 0.5,
                        it.card
                    )
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    companion object {
        val CODEC: MapCodec<CardDisplayBlock> = simpleCodec(::CardDisplayBlock)
        private val SHAPE: VoxelShape = box(2.0, 0.0, 2.0, 14.0, 4.0, 14.0)
    }
}

class CardDisplayBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ModBlocks.DISPLAY_ENTITY, pos, state) {
    var card: ItemStack = ItemStack.EMPTY
        private set
    var spin = false
        private set

    fun put(stack: ItemStack) {
        card = stack
        changed()
    }

    fun take(): ItemStack = card.also {
        card = ItemStack.EMPTY
        spin = false
        changed()
    }

    fun toggleSpin() {
        spin = !spin
        changed()
    }

    private fun changed() {
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_ALL)
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        if (!card.isEmpty) tag.put("card", card.save(registries))
        if (spin) tag.putBoolean("spin", true)
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        card = if (tag.contains("card")) ItemStack.parse(registries, tag.getCompound("card")).orElse(ItemStack.EMPTY) else ItemStack.EMPTY
        spin = tag.getBoolean("spin")
    }

    // Never empty: the client ignores an empty update, which would leave a taken card showing.
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries).also { it.putBoolean("spin", spin) }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}
