package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.client.ClientConfig
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

/**
 * Renders Pokémon and trainer card items everywhere (inventory, hand, item frames, dropped). The item model JSON
 * (`builtin/entity` parent) gives the display transforms; this draws the card in the 0..1 item cube.
 */
object CardItemRenderer : BuiltinItemRendererRegistry.DynamicItemRenderer {
    /** Card pixel space inside the item cube: upright in the middle plane, full height, centred; thin layers. */
    private fun toCardSpace(pose: PoseStack) {
        val scale = 1f / CardStyle.height
        pose.translate((1f - CardStyle.width * scale) / 2f, 1f, 0.5f)
        pose.scale(scale, -scale, scale * 0.1f)
    }

    /**
     * A card in the world drawn by a block entity (Card Display), in the item cube: the baked face from the atlas, or
     * drawn live ([live]: up close, so the foil moves and everything is sharp) with the effect lines if [detail].
     */
    fun renderWorld(stack: ItemStack, pose: PoseStack, buffers: MultiBufferSource, light: Int, detail: Boolean, live: Boolean) {
        pose.pushPose()
        toCardSpace(pose)
        if ((live || !CardFaceBaker.draw(stack, detail, pose, buffers, light)) && drawFace(stack, pose, buffers, light)) {
            CardRenderer.renderStackText(stack, pose, buffers, light, detail)
            CardRenderer.renderBack(pose, buffers, light)
        }
        pose.popPose()
    }

    override fun render(stack: ItemStack, mode: ItemDisplayContext, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        pose.pushPose()
        toCardSpace(pose)
        if (mode == ItemDisplayContext.GUI) {
            // Inventory icon: a simpler layout that reads at 16 px.
            val status = CardStatus.of(stack)
            val custom = CustomCardKind.entries.firstNotNullOfOrNull { k -> stack.get(k.component)?.let { it to k } }
            CardRenderer.renderIcon(stack.get(ModComponents.CARD), custom, pose, buffers, light, ClientConfig.current.modelsInInventory, status)
        } else if (mode == ItemDisplayContext.FIXED || mode == ItemDisplayContext.GROUND) {
            // In the world (item frames, dropped): the baked face and back from the atlas.
            if (!CardFaceBaker.draw(stack, detail = false, pose, buffers, light) && drawFace(stack, pose, buffers, light)) {
                CardRenderer.renderStackText(stack, pose, buffers, light, detail = false)
                CardRenderer.renderBack(pose, buffers, light)
            }
        } else if (drawFace(stack, pose, buffers, light)) {
            // In an item frame the card is too small for effect lines; name and types only.
            CardRenderer.renderStackText(stack, pose, buffers, light, detail = mode != ItemDisplayContext.FIXED)
            CardRenderer.renderBack(pose, buffers, light)
        }
        pose.popPose()
    }

    /** Draws the face of a Pokémon or trainer card stack in card pixel space. Returns false if it is neither. */
    fun drawFace(stack: ItemStack, pose: PoseStack, buffers: MultiBufferSource, light: Int, drawArt: Boolean = true): Boolean {
        val status = CardStatus.of(stack)
        stack.get(ModComponents.CARD)?.let {
            CardRenderer.render(it, pose, buffers, light, gui = true, drawModel = drawArt, status = status)
            return true
        }
        for (kind in CustomCardKind.entries) {
            stack.get(kind.component)?.let {
                CardRenderer.renderTrainer(it, pose, buffers, light, drawArt, kind, status)
                return true
            }
        }
        return false
    }

    /** Text layer for GUI views of any card kind (tooltip preview, reveal screen), drawn through the GUI's buffers. */
    fun drawText(stack: ItemStack, graphics: GuiGraphics) {
        CardRenderer.renderStackText(stack, graphics.pose(), graphics.bufferSource(), LightTexture.FULL_BRIGHT)
        graphics.flush()
    }
}
