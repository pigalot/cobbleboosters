package dev.pigalot.cobbleboosters.client.ui

import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import org.lwjgl.glfw.GLFW

/**
 * A container screen laid out at a fixed design size that follows the player's GUI Scale, and shrinks only when it
 * doesn't fit: it is drawn at the largest whole number of screen pixels per design pixel that fits the window, never
 * more than the GUI Scale. Whole numbers keep the pixel art and text crisp.
 *
 * Inside the screen everything works in design pixels: [width]/[height] are the window in design pixels, and mouse
 * events are converted before they reach the subclass ([onClick] and friends). Tooltips are drawn unscaled, in
 * [renderOverlay].
 *
 * Also the pieces the mod's screens share: Cobblemon-style buttons, switch rows, a row of tabs, titles with a count,
 * a search box that takes the keyboard while focused, and menu button presses.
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

    // ---- shared pieces ------------------------------------------------------------------------------------------------

    protected fun bold(text: String): Component = Component.literal(text).withStyle(ChatFormatting.BOLD)

    /** Presses menu button [id] the way vanilla does: locally, then on the server. */
    protected fun pressButton(id: Int) {
        val player = minecraft?.player ?: return
        if (menu.clickMenuButton(player, id)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    /**
     * A Cobblemon button with an optional icon and a centred label, cut with "..." to fit. Bold labels on buttons 12 or
     * more pixels high are full size; others small.
     */
    protected fun button(g: GuiGraphics, c: Canvas, r: Area, text: String, icon: String?, kind: Paint.Button, hover: Boolean, bold: Boolean = false) {
        Paint.button(c, r.x, r.y, r.w, r.h, kind, hover && kind != Paint.Button.OFF)
        val color = when (kind) {
            Paint.Button.ON -> Palette.TEAL_TEXT
            Paint.Button.OFF -> Palette.TEXT_OFF
            else -> Palette.WHITE
        }
        val scale = if (r.h >= 12 && bold) 1f else smallText
        val iconW = if (icon != null) 10 else 0
        val fitted = fit(text, r.w - 6 - iconW, scale)
        val label = if (bold) bold(fitted) else Component.literal(fitted)
        val tw = width(label, scale)
        val x = r.x + (r.w - tw - iconW) / 2 + iconW
        val y = r.y + (r.h - (8 * scale).toInt()) / 2 + if (scale < 1f) 1 else 0
        if (icon != null) Paint.icon(c, icon, x - iconW, r.y + (r.h - 7) / 2, color)
        label(g, label, leftPos + x, topPos + y, color, scale, shadow = kind == Paint.Button.RED || kind == Paint.Button.GREY)
    }

    /** A small arrow button ([icon] "left" or "right", [iconDx] in from the left) that greys out when it can't be used. */
    protected fun arrowButton(c: Canvas, r: Area, icon: String, iconDx: Int, enabled: Boolean, hover: Boolean) {
        Paint.button(c, r.x, r.y, r.w, r.h, if (enabled) Paint.Button.GREY else Paint.Button.OFF, hover)
        Paint.icon(c, icon, r.x + iconDx, r.y + 1, if (enabled) Palette.WHITE else Palette.ICON_OFF)
    }

    /** A switch row: a small square (teal when [on]) and [text]; greyed out when not [enabled]. */
    protected fun toggleRow(g: GuiGraphics, c: Canvas, r: Area, text: String, enabled: Boolean, on: Boolean, hover: Boolean) {
        val lit = enabled && hover
        if (enabled) {
            Paint.button(c, r.x, r.y + 2, 7, 7, if (on) Paint.Button.ON else Paint.Button.GREY, lit)
        } else {
            Paint.sunk(c, Shape.box(r.x, r.y + 2, 7, 7))
        }
        val color = when {
            !enabled -> Palette.FAINT
            lit -> Palette.WHITE
            else -> Palette.LIGHT
        }
        label(g, fit(text, r.w - 12, smallText), leftPos + r.x + 11, topPos + r.y + 2, color, smallText, shadow = enabled)
    }

    /** Tab buttons for [labels] in a row centred on [centreX] at [y], each wide enough for its icon and label. */
    protected fun tabRow(labels: List<String>, centreX: Int, y: Int): List<Area> {
        val widths = labels.map { 18 + width(it, smallText) }
        var x = centreX - (widths.sum() + 3 * (widths.size - 1)) / 2
        return widths.map { w -> Area(x, y, w, 10).also { x += w + 3 } }
    }

    /** A bold title at ([x], [y]) and [count] right-aligned to [right]; the count is left out when the two would touch. */
    protected fun titleAndCount(g: GuiGraphics, title: String, x: Int, y: Int, count: String?, right: Int, countY: Int = y, s: Float = smallText) {
        label(g, bold(title), x, y, Palette.WHITE, s)
        if (count == null) return
        val cw = width(count, s)
        if (x + width(bold(title), s) + 4 <= right - cw) label(g, count, right - cw, countY, Palette.LIGHT, s)
    }

    /** The screen's search box, if it has one: while focused and shown it takes the keyboard. */
    protected var searchField: EditBox? = null
        private set

    /** Adds a borderless search box inside [r] (whose left 13 pixels hold the search icon). */
    protected fun addSearch(r: Area, narration: Component, hint: Component, initial: String = "", onChange: (String) -> Unit): EditBox {
        val box = EditBox(font, leftPos + r.x + 13, topPos + r.y + 3, r.w - 16, 9, narration)
        box.setBordered(false)
        box.setTextColor(Palette.WHITE)
        box.setHint(hint.copy().withStyle(ChatFormatting.DARK_GRAY))
        box.value = initial
        box.setResponder(onChange)
        addRenderableWidget(box)
        searchField = box
        return box
    }

    private fun typing() = searchField?.let { it.isFocused && it.visible } == true

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // While typing a search, keys go to the box (so "e" doesn't close the screen); Escape still closes it.
        if (typing() && keyCode != GLFW.GLFW_KEY_ESCAPE) {
            searchField!!.keyPressed(keyCode, scanCode, modifiers)
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean =
        if (typing()) searchField!!.charTyped(codePoint, modifiers) else super.charTyped(codePoint, modifiers)
}
