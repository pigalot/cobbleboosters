package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.platform.Lighting
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.client.ClientConfig
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.client.renderer.LightTexture

/** The large card shown inside the item tooltip (always, with Shift, or never: client config). */
class CardPreviewTooltip(private val card: CardData) : ClientTooltipComponent {
    private val shown: Boolean
        get() = when (ClientConfig.current.cardPreview) {
            ClientConfig.Preview.ALWAYS -> true
            ClientConfig.Preview.SHIFT -> Screen.hasShiftDown()
            ClientConfig.Preview.NEVER -> false
        }

    private val scale get() = ClientConfig.current.cardPreviewScale

    override fun getHeight(): Int = if (shown) (CardStyle.height * scale).toInt() + 4 else 0

    override fun getWidth(font: Font): Int = if (shown) (CardStyle.width * scale).toInt() else 0

    override fun renderImage(font: Font, x: Int, y: Int, graphics: GuiGraphics) {
        if (!shown) return
        val pose = graphics.pose()
        pose.pushPose()
        pose.translate(x.toFloat(), y.toFloat() + 2f, 0f)
        pose.scale(scale, scale, scale)
        Lighting.setupForFlatItems()
        CardRenderer.render(card, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT, gui = true)
        graphics.flush()
        Lighting.setupFor3DItems()
        CardRenderer.renderText(card, graphics, font)
        pose.popPose()
    }
}
