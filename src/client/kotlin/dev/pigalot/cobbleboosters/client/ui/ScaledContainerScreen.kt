package dev.pigalot.cobbleboosters.client.ui

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu

/**
 * A container screen laid out at a fixed design size that follows the player's GUI Scale, and shrinks only when it
 * doesn't fit: it is drawn at the largest whole number of screen pixels per design pixel that fits the window, never
 * more than the GUI Scale. Whole numbers keep the pixel art and text crisp.
 *
 * Inside the screen everything works in design pixels: [width]/[height] are the window in design pixels, and mouse
 * events are converted before they reach the subclass ([onClick] and friends). Tooltips are drawn unscaled, in
 * [renderOverlay].
 */
abstract class ScaledContainerScreen<T : AbstractContainerMenu>(
    menu: T,
    inventory: Inventory,
    title: Component,
    private val designW: Int,
    private val designH: Int,
) : AbstractContainerScreen<T>(menu, inventory, title) {

    /** Screen pixels per design pixel. */
    protected var pixelScale = 1
        private set

    /** Design pixels to GUI pixels (1 unless the screen had to shrink). */
    private var factor = 1.0

    /** A text scale for small labels that still lands on whole screen pixels (3/4 at GUI scale 4). */
    protected val smallText: Float get() = if (pixelScale >= 3) (pixelScale - 1f) / pixelScale else 1f

    override fun init() {
        val window = minecraft!!.window
        val gui = window.guiScale.toInt().coerceAtLeast(1)
        pixelScale = minOf(gui, window.width / designW, window.height / designH).coerceAtLeast(1)
        factor = pixelScale / window.guiScale
        width = window.width / pixelScale
        height = window.height / pixelScale
        imageWidth = designW
        imageHeight = designH
        super.init()
    }

    private fun v(d: Double) = d / factor

    final override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val mx = v(mouseX.toDouble()).toInt()
        val my = v(mouseY.toDouble()).toInt()
        g.pose().pushPose()
        g.pose().scale(factor.toFloat(), factor.toFloat(), 1f)
        super.render(g, mx, my, partialTick)
        renderScaled(g, mx, my, partialTick)
        g.pose().popPose()
        renderOverlay(g, mouseX, mouseY, mx, my)
    }

    /** Drawn after the menu, in design pixels. */
    protected open fun renderScaled(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) = Unit

    /** Drawn last, unscaled ([mouseX]/[mouseY] real; [designX]/[designY] the same point in design pixels): tooltips. */
    protected open fun renderOverlay(g: GuiGraphics, mouseX: Int, mouseY: Int, designX: Int, designY: Int) {
        renderTooltip(g, mouseX, mouseY)
    }

    final override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int) = onClick(v(mouseX), v(mouseY), button)
    final override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int) = onRelease(v(mouseX), v(mouseY), button)
    final override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double) =
        onDrag(v(mouseX), v(mouseY), button, v(dragX), v(dragY))
    final override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double) = onScroll(v(mouseX), v(mouseY), scrollX, scrollY)
    final override fun mouseMoved(mouseX: Double, mouseY: Double) = super.mouseMoved(v(mouseX), v(mouseY))

    protected open fun onClick(x: Double, y: Double, button: Int): Boolean = super.mouseClicked(x, y, button)
    protected open fun onRelease(x: Double, y: Double, button: Int): Boolean = super.mouseReleased(x, y, button)
    protected open fun onDrag(x: Double, y: Double, button: Int, dx: Double, dy: Double): Boolean = super.mouseDragged(x, y, button, dx, dy)
    protected open fun onScroll(x: Double, y: Double, sx: Double, sy: Double): Boolean = super.mouseScrolled(x, y, sx, sy)

    /** Draws [text] at ([x], [y]) at [scale] without a shadow unless asked. */
    protected fun label(g: GuiGraphics, text: Component, x: Int, y: Int, color: Int, scale: Float = 1f, shadow: Boolean = false) {
        if (scale == 1f) {
            g.drawString(font, text, x, y, color, shadow)
            return
        }
        g.pose().pushPose()
        g.pose().translate(x.toFloat(), y.toFloat(), 0f)
        g.pose().scale(scale, scale, 1f)
        g.drawString(font, text, 0, 0, color, shadow)
        g.pose().popPose()
    }

    protected fun label(g: GuiGraphics, text: String, x: Int, y: Int, color: Int, scale: Float = 1f, shadow: Boolean = false) =
        label(g, Component.literal(text), x, y, color, scale, shadow)

    protected fun width(text: String, scale: Float = 1f) = (font.width(text) * scale).toInt()
    protected fun width(text: Component, scale: Float = 1f) = (font.width(text) * scale).toInt()

    /** [text] cut with "..." to fit [maxWidth] at [scale]. */
    protected fun fit(text: String, maxWidth: Int, scale: Float = 1f): String {
        if (width(text, scale) <= maxWidth) return text
        var s = text
        while (s.isNotEmpty() && width("$s...", scale) > maxWidth) s = s.dropLast(1)
        return s.trimEnd() + "..."
    }
}
