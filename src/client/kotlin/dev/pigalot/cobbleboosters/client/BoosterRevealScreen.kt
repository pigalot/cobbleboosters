package dev.pigalot.cobbleboosters.client

import com.mojang.blaze3d.platform.Lighting
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.client.card.CardRenderer
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.LightTexture
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import kotlin.math.ceil
import kotlin.math.min

/**
 * Shows the cards just pulled from a booster. Cards start face down and flip one at a time in pull order; click to
 * flip the rest at once, click again (or Esc) to close. The cards are already in the player's inventory, so closing
 * early loses nothing. Hover a card for its tooltip.
 */
class BoosterRevealScreen(private val booster: ResourceLocation, private val cards: List<CardData>) :
    Screen(BoosterPackItem.name(booster)) {

    private companion object {
        const val TICKS_PER_CARD = 8
        const val GAP = 6f
    }

    private var ticks = 0
    private var revealAll = false
    private val stacks = cards.map { c -> ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, c) } }

    private fun revealed(index: Int) = revealAll || ticks >= (index + 1) * TICKS_PER_CARD

    override fun tick() {
        ticks++
    }

    override fun isPauseScreen() = false

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (cards.indices.all(::revealed)) onClose() else revealAll = true
        return true
    }

    /** Card scale and positions: one row up to 5 cards, then wrap, sized to fit the screen. */
    private fun layout(): Triple<Float, Int, List<Pair<Float, Float>>> {
        val perRow = min(cards.size, 5).coerceAtLeast(1)
        val rows = ceil(cards.size / perRow.toFloat()).toInt()
        val maxW = width * 0.9f
        val maxH = height * 0.75f
        val scale = min(
            (maxW - GAP * (perRow - 1)) / (perRow * CardStyle.width),
            (maxH - GAP * (rows - 1)) / (rows * CardStyle.height),
        ).coerceAtMost(3f)
        val cw = CardStyle.width * scale
        val ch = CardStyle.height * scale
        val top = (height - (rows * ch + (rows - 1) * GAP)) / 2f + 8f
        val positions = cards.indices.map { i ->
            val row = i / perRow
            val inRow = if (row == rows - 1) cards.size - row * perRow else perRow
            val left = (width - (inRow * cw + (inRow - 1) * GAP)) / 2f
            (left + (i % perRow) * (cw + GAP)) to (top + row * (ch + GAP))
        }
        return Triple(scale, perRow, positions)
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        graphics.drawCenteredString(font, title, width / 2, 12, 0xFFFFFF)
        val (scale, _, positions) = layout()
        var hovered: ItemStack? = null
        val pose = graphics.pose()

        cards.forEachIndexed { i, card ->
            val (x, y) = positions[i]
            pose.pushPose()
            pose.translate(x, y, 100f)
            pose.scale(scale, scale, scale)
            Lighting.setupForFlatItems()
            if (revealed(i)) {
                CardRenderer.render(card, pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT, gui = true)
                graphics.flush()
                CardRenderer.renderText(card, graphics, font)
            } else {
                CardRenderer.renderBack(pose, graphics.bufferSource(), LightTexture.FULL_BRIGHT, facingViewer = true)
                graphics.flush()
            }
            Lighting.setupFor3DItems()
            pose.popPose()
            val inside = mouseX >= x && mouseX < x + CardStyle.width * scale && mouseY >= y && mouseY < y + CardStyle.height * scale
            if (inside && revealed(i)) hovered = stacks[i]
        }

        val hint = if (cards.indices.all(::revealed)) "screen.cobbleboosters.reveal.close" else "screen.cobbleboosters.reveal.flip"
        graphics.drawCenteredString(font, Component.translatable(hint), width / 2, height - 16, 0xAAAAAA)
        // Tooltip without the big preview (the card is already shown large).
        hovered?.let { stack ->
            val lines = getTooltipFromItem(minecraft!!, stack)
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY)
        }
    }
}
