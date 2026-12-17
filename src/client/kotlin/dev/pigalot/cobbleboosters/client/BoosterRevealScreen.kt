package dev.pigalot.cobbleboosters.client

import com.mojang.blaze3d.platform.Lighting
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.client.card.CardItemRenderer
import dev.pigalot.cobbleboosters.client.card.CardRenderer
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.client.ui.GuiCanvas
import dev.pigalot.cobbleboosters.client.ui.Paint
import dev.pigalot.cobbleboosters.client.ui.Shape
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.RevealStyle
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.ChatFormatting
import net.minecraft.Util
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.LightTexture
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sin

/**
 * Shows the cards (Pokémon and trainer) just pulled from a booster. Cards are laid out and turned over in rising rarity
 * order, the best last, with a short extra pause before each Rare or better; those get a glow in their rarity colour.
 * Click to turn the rest at once, click again (or Esc) to close. The cards are already in the player's inventory, so
 * closing early loses nothing. Hover a card for its tooltip, shown under the row so it doesn't cover the others. The
 * HUD is hidden while the screen is open.
 */
class BoosterRevealScreen(booster: ResourceLocation, pulled: List<ItemStack>, private val godPack: Boolean = false) : Screen(BoosterPackItem.name(booster)) {

    private companion object {
        const val TICKS_PER_CARD = 8
        const val RARE_PAUSE = 10
        const val GAP = 6f
    }

    private val cards: List<ItemStack> = pulled.sortedBy(::rarityOrder)

    /** Tick at which each card turns over. */
    private val revealAt: IntArray = IntArray(cards.size).also { at ->
        var t = 0
        cards.forEachIndexed { i, stack ->
            t += TICKS_PER_CARD + if (reveal(stack) != RevealStyle.NONE) RARE_PAUSE else 0
            at[i] = t
        }
    }

    private var ticks = 0
    private var revealAll = false
    private var hudWasHidden = false

    private fun revealed(index: Int) = revealAll || ticks >= revealAt[index]

    private fun rarityId(stack: ItemStack): ResourceLocation? =
        stack.get(ModComponents.CARD)?.rarity ?: CustomCardKind.entries.firstNotNullOfOrNull { stack.get(it.component)?.rarity }

    private fun rarityOrder(stack: ItemStack): Int = rarityId(stack)?.let { CardDisplayRegistry.rarity(it)?.order } ?: 0

    /** How this card's rarity is revealed (rarity data `reveal`): plainly, or with a pause and a glow. */
    private fun reveal(stack: ItemStack): RevealStyle = rarityId(stack)?.let { CardDisplayRegistry.rarity(it)?.reveal } ?: RevealStyle.NONE

    /** Whether the HUD state has been saved; init() runs again on every resize, when the HUD is already hidden. */
    private var hudSaved = false

    override fun init() {
        super.init()
        val options = minecraft!!.options
        if (!hudSaved) {
            hudWasHidden = options.hideGui
            hudSaved = true
        }
        options.hideGui = true
    }

    override fun removed() {
        super.removed()
        minecraft?.options?.hideGui = hudWasHidden
    }

    override fun tick() {
        ticks++
    }

    override fun isPauseScreen() = false

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (cards.indices.all(::revealed)) onClose() else revealAll = true
        return true
    }

    /** Card scale and positions: one row up to 5 cards, then wrap, sized to fit the screen. */
    private fun layout(): Pair<Float, List<Pair<Float, Float>>> {
        val perRow = min(cards.size, 5).coerceAtLeast(1)
        val rows = ceil(cards.size / perRow.toFloat()).toInt().coerceAtLeast(1)
        val fit = min(
            (width * 0.9f - GAP * (perRow - 1)) / (perRow * CardStyle.width),
            (height * 0.6f - GAP * (rows - 1)) / (rows * CardStyle.height),
        ).coerceAtMost(2f)
        // Whole screen pixels per card pixel, so the card's textures stay crisp.
        val gui = minecraft!!.window.guiScale.toFloat()
        val scale = (kotlin.math.floor(fit * gui) / gui).coerceAtLeast(1f / gui)
        val cw = CardStyle.width * scale
        val ch = CardStyle.height * scale
        val top = (height - (rows * ch + (rows - 1) * GAP)) / 2f
        val positions = cards.indices.map { i ->
            val row = i / perRow
            val inRow = if (row == rows - 1) cards.size - row * perRow else perRow
            val left = (width - (inRow * cw + (inRow - 1) * GAP)) / 2f
            (left + (i % perRow) * (cw + GAP)) to (top + row * (ch + GAP))
        }
        return scale to positions
    }

    /** A Cobblemon plate behind a line of text, centred on [cx]. */
    private fun plateLabel(g: GuiGraphics, text: Component, cx: Int, y: Int, color: Int) {
        val w = font.width(text) + 16
        val x = cx - w / 2
        Paint.plate(GuiCanvas(g), Shape.box(x, y, w, 14, 3))
        g.drawString(font, text, cx - font.width(text) / 2, y + 3, color, true)
    }

    /**
     * A pixel glow behind a card: a dark 1 px outline, then hard bands in the rarity colour. A `glow` rarity gets two
     * bands; a `pulse` rarity three, the outer one pulsing.
     */
    private fun glow(g: GuiGraphics, x: Float, y: Float, w: Float, h: Float, rgb: Int, style: RevealStyle) {
        val bands = if (style == RevealStyle.PULSE) 3 else 2
        val alphas = intArrayOf(0x90, 0x58, 0x28)
        val pulse = if (bands == 3) 0.6f + 0.4f * ((sin(Util.getMillis() / 300.0).toFloat() + 1f) / 2f) else 1f
        for (b in bands downTo 1) {
            val r = 1 + b * 2
            val a = (alphas[b - 1] * if (b == bands) pulse else 1f).toInt()
            g.fill((x - r).toInt(), (y - r).toInt(), (x + w + r).toInt(), (y + h + r).toInt(), (a shl 24) or rgb)
        }
        g.fill((x - 1).toInt(), (y - 1).toInt(), (x + w + 1).toInt(), (y + h + 1).toInt(), 0xFF1A1C20.toInt())
    }

    /** The tooltip for a card in the reveal: its effects only (the card itself is already on screen). */
    private fun revealTooltip(stack: ItemStack): List<Component> {
        val lines = getTooltipFromItem(minecraft!!, stack)
        val rule = lines.indexOfFirst { it.string.isNotEmpty() && it.string.isBlank() }
        return if (rule >= 0 && rule + 1 < lines.size) lines.drop(rule + 1) else lines
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        if (cards.isEmpty()) return
        val (scale, positions) = layout()
        val cw = CardStyle.width * scale
        val ch = CardStyle.height * scale
        val rowTop = positions.minOf { it.second }
        val rowBottom = positions.maxOf { it.second } + ch
        // A god pack says so in gold above the booster's name.
        val titleY = (rowTop - 26).toInt().coerceAtLeast(if (godPack) 22 else 4)
        if (godPack) {
            plateLabel(
                graphics,
                Component.translatable("screen.cobbleboosters.reveal.god_pack").withStyle(ChatFormatting.BOLD),
                width / 2,
                titleY - 18,
                0xFFD54A
            )
        }
        plateLabel(graphics, title.copy().withStyle(ChatFormatting.BOLD), width / 2, titleY, 0xFFFFFF)

        var hovered: Int? = null
        val pose = graphics.pose()
        cards.forEachIndexed { i, stack ->
            val (x, y) = positions[i]
            val style = reveal(stack)
            if (revealed(i) && style != RevealStyle.NONE) {
                rarityId(stack)?.let { CardDisplayRegistry.rarity(it) }?.let { glow(graphics, x, y, cw, ch, it.color, style) }
            }
            pose.pushPose()
            pose.translate(x, y, 100f)
            pose.scale(scale, scale, scale)
            Lighting.setupForFlatItems()
            if (revealed(i)) {
                CardItemRenderer.drawFace(stack, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT)
                graphics.flush()
                CardItemRenderer.drawText(stack, graphics)
            } else {
                CardRenderer.renderBack(pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT, facingViewer = true)
                graphics.flush()
            }
            Lighting.setupFor3DItems()
            pose.popPose()
            val inside = mouseX >= x && mouseX < x + cw && mouseY >= y && mouseY < y + ch
            if (inside && revealed(i)) hovered = i
        }

        // Tooltip (effects only) under the row, or above it if there is no room; the hint gives way to it.
        val tip = hovered?.let { revealTooltip(cards[it]) }
        if (tip == null) {
            val hint = if (cards.indices.all(::revealed)) "screen.cobbleboosters.reveal.close" else "screen.cobbleboosters.reveal.flip"
            plateLabel(graphics, Component.translatable(hint), width / 2, (rowBottom + 10).toInt().coerceAtMost(height - 18), 0xFFFFFF)
        } else {
            val (x, _) = positions[hovered]
            val tipH = tip.size * 10 + 6
            // renderComponentTooltip draws 12 px above the point it is given.
            val below = rowBottom + 6 + 12
            val y = if (below + tipH <= height) below else rowTop - 6 - tipH + 12
            graphics.renderComponentTooltip(font, tip, x.toInt() - 12, y.toInt())
        }
    }
}
