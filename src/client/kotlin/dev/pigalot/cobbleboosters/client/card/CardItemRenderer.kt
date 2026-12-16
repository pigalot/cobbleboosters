package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.client.ClientConfig
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

/**
 * Renders the card item everywhere (inventory, hand, item frames, dropped). The item's model JSON
 * (`builtin/entity` parent) gives the display transforms; this draws the card in the 0..1 item cube.
 */
object CardItemRenderer : BuiltinItemRendererRegistry.DynamicItemRenderer {
    override fun render(stack: ItemStack, mode: ItemDisplayContext, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val card = stack.get(ModComponents.CARD) ?: return
        val style = CardStyle
        pose.pushPose()
        // Card stands upright in the cube's middle plane, full height, centred horizontally.
        val scale = 1f / style.height
        pose.translate((1f - style.width * scale) / 2f, 1f, 0.5f)
        // Squash depth so the layers (and the 3D model) read as one thin card in the world.
        pose.scale(scale, -scale, scale * 0.1f)
        val gui = mode == ItemDisplayContext.GUI
        CardRenderer.render(card, pose, buffers, light, gui, drawModel = !gui || ClientConfig.current.modelsInInventory)
        if (!gui) CardRenderer.renderBack(pose, buffers, light)
        pose.popPose()
    }
}
