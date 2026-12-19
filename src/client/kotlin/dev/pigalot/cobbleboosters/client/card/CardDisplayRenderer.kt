package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.level.block.HorizontalDirectionalBlock

/**
 * Draws a Card Display's card standing above the pedestal: the same drawing as a card in an item frame (art cached,
 * name and types), with its effect lines only up close. Not drawn past [getViewDistance] blocks.
 */
class CardDisplayRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) : BlockEntityRenderer<CardDisplayBlockEntity> {
    override fun render(display: CardDisplayBlockEntity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val card = display.card
        if (card.isEmpty) return
        val level = display.level ?: return
        pose.pushPose()
        pose.translate(0.5, 0.3, 0.5)
        val facing = display.blockState.getValue(HorizontalDirectionalBlock.FACING)
        val angle = if (display.spin) (level.gameTime % 360 + partialTick) * 2f else 180f - facing.toYRot()
        pose.mulPose(Axis.YP.rotationDegrees(angle))
        pose.scale(SIZE, SIZE, SIZE)
        pose.translate(-0.5, 0.0, -0.5)
        // Full text only where it can be read; further away, name and types like an item frame.
        val camera = Minecraft.getInstance().gameRenderer.mainCamera.position
        val near = display.blockPos.getCenter().distanceToSqr(camera) < NEAR * NEAR
        val cardLight = LevelRenderer.getLightColor(level, display.blockPos.above())
        CardItemRenderer.render(card, if (near) ItemDisplayContext.NONE else ItemDisplayContext.FIXED, pose, buffers, cardLight, overlay)
        pose.popPose()
    }

    override fun getViewDistance(): Int = VIEW_DISTANCE

    companion object {
        private const val SIZE = 0.85f
        private const val NEAR = 6.0
        private const val VIEW_DISTANCE = 32
    }
}
