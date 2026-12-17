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
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.ChatFormatting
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
class BoosterRevealScreen(booster: ResourceLocation, pulled: List<ItemStack>) : Screen(BoosterPackItem.name(booster)) {

    private companion object {
        const val TICKS_PER_CARD = 8
        const val RARE_PAUSE = 10
        const val GAP = 6f

        /** Rarity order from which a card counts as rare (glow, pause). */
        const val RARE_ORDER = 2
    }

    private val cards: List<ItemStack> = pulled.sortedBy(::rarityOrder)

    /** Tick at which each card turns over. */
    private val revealAt: IntArray = IntArray(cards.size).also { at ->
        var t = 0
        cards.forEachIndexed { i, stack ->
            t += TICKS_PER_CARD + if (rarityOrder(stack) >= RARE_ORDER) RARE_PAUSE else 0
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

    override fun init() {
        super.init()
        val options = minecraft!!.options
        hudWasHidden = options.hideGui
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
        val scale = min(
            (width * 0.9f - GAP * (perRow - 1)) / (perRow * CardStyle.width),
            (height * 0.7f - GAP * (rows - 1)) / (rows * CardStyle.height),
        ).coerceAtMost(3f)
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

    /** A soft glow in [rgb] around a card: rings of falling alpha, pulsing slightly. */
    private fun glow(g: GuiGraphics, x: Float, y: Float, w: Float, h: Float, rgb: Int) {
        val pulse = 0.75f + 0.25f * sin(net.minecraft.Util.getMillis() / 300.0).toFloat()
        for (r in 8 downTo 1) {
            val a = ((9 - r) * 14 * pulse).toInt().coerceIn(0, 255)
            g.fill((x - r).toInt(), (y - r).toInt(), (x + w + r).toInt(), (y + h + r).toInt(), (a shl 24) or rgb)
        }
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        val (scale, positions) = layout()
        val cw = CardStyle.width * scale
        val ch = CardStyle.height * scale
        val rowTop = positions.minOf { it.second }
        val rowBottom = positions.maxOf { it.second } + ch
        plateLabel(graphics, title.copy().withStyle(ChatFormatting.BOLD), width / 2, (rowTop - 26).toInt().coerceAtLeast(4), 0xFFFFFF)

        var hovered: Int? = null
        val pose = graphics.pose()
        cards.forEachIndexed { i, stack ->
            val (x, y) = positions[i]
            if (revealed(i) && rarityOrder(stack) >= RARE_ORDER) {
                rarityId(stack)?.let { CardDisplayRegistry.rarity(it) }?.let { glow(graphics, x, y, cw, ch, it.color) }
            }
            pose.pushPose()
            pose.translate(x, y, 100f)
            pose.scale(scale, scale, scale)
            Lighting.setupForFlatItems()
            if (revealed(i)) {
                CardItemRenderer.drawFace(stack, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT)
                graphics.flush()
                CardItemRenderer.drawText(stack, graphics, font)
            } else {
                CardRenderer.renderBack(pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT, facingViewer = true)
                graphics.flush()
            }
            Lighting.setupFor3DItems()
            pose.popPose()
            val inside = mouseX >= x && mouseX < x + cw && mouseY >= y && mouseY < y + ch
            if (inside && revealed(i)) hovered = i
        }

        val hint = if (cards.indices.all(::revealed)) "screen.cobbleboosters.reveal.close" else "screen.cobbleboosters.reveal.flip"
        plateLabel(graphics, Component.translatable(hint), width / 2, (rowBottom + 10).toInt().coerceAtMost(height - 18), 0xC6C6C6)
        // Tooltip text only (the card is already shown large), anchored under the row beside the hovered card.
        hovered?.let { i ->
            val (x, _) = positions[i]
            val lines = getTooltipFromItem(minecraft!!, cards[i])
            graphics.renderComponentTooltip(font, lines, x.toInt() - 12, (rowBottom + 44).toInt().coerceAtMost(height - 40))
        }
    }
}
