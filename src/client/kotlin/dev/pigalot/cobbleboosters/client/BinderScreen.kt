package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.binder.BinderMenu
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory

/**
 * Binder screen: the vanilla 6-row chest layout for Pokémon cards, plus a "Trainer" column on the left for the
 * trainer card slots. A proper page-flipping binder comes later.
 */
class BinderScreen(menu: BinderMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BinderMenu>(menu, inventory, title) {

    private companion object {
        val TEXTURE: ResourceLocation = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png")
        val SLOT: ResourceLocation = ResourceLocation.withDefaultNamespace("container/slot")
        const val PANEL_PAD = 4
    }

    init {
        imageHeight = 114 + BinderMenu.ROWS * 18
        inventoryLabelY = imageHeight - 94
    }

    override fun render(graphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(graphics, mouseX, mouseY, partialTick)
        renderTooltip(graphics, mouseX, mouseY)
    }

    override fun renderBg(graphics: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val x = (width - imageWidth) / 2
        val y = (height - imageHeight) / 2
        graphics.blit(TEXTURE, x, y, 0, 0, imageWidth, BinderMenu.ROWS * 18 + 17)
        graphics.blit(TEXTURE, x, y + BinderMenu.ROWS * 18 + 17, 0, 126, imageWidth, 96)

        if (menu.trainerSlots > 0) column(graphics, x + BinderMenu.TRAINER_X, y + BinderMenu.TRAINER_Y, menu.trainerSlots)
        column(graphics, x + BinderMenu.ITEM_X, y + BinderMenu.ITEM_Y, BinderMenu.ITEM_SLOTS)
    }

    /** A side panel of [slots] slots in the vanilla container colours, slot area starting at ([sx], [sy]). */
    private fun column(graphics: GuiGraphics, sx: Int, sy: Int, slots: Int) {
        val px = sx - PANEL_PAD - 1
        val py = sy - 12
        val pw = 18 + PANEL_PAD * 2
        val ph = slots * 18 + 12 + PANEL_PAD
        graphics.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, 0xFF000000.toInt())
        graphics.fill(px, py, px + pw, py + ph, 0xFFC6C6C6.toInt())
        graphics.fill(px, py, px + pw - 1, py + 1, 0xFFFFFFFF.toInt())
        graphics.fill(px, py, px + 1, py + ph - 1, 0xFFFFFFFF.toInt())
        for (i in 0 until slots) graphics.blitSprite(SLOT, sx - 1, sy + i * 18 - 1, 18, 18)
    }

    private fun smallText(graphics: GuiGraphics, text: Component, x: Int, y: Int) {
        graphics.pose().pushPose()
        graphics.pose().translate(x.toFloat(), y.toFloat(), 0f)
        graphics.pose().scale(0.5f, 0.5f, 1f)
        graphics.drawString(font, text, 0, 0, 0x404040, false)
        graphics.pose().popPose()
    }

    override fun renderLabels(graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        super.renderLabels(graphics, mouseX, mouseY)
        if (menu.trainerSlots > 0) {
            smallText(graphics, Component.translatable("container.cobbleboosters.binder.trainers"), BinderMenu.TRAINER_X - 2, BinderMenu.TRAINER_Y - 8)
        }
        smallText(graphics, Component.translatable("container.cobbleboosters.binder.party"), BinderMenu.ITEM_X - 2, BinderMenu.ITEM_Y - 8)
        // Party slot numbers beside each item card slot.
        for (i in 0 until BinderMenu.ITEM_SLOTS) {
            smallText(graphics, Component.literal("${i + 1}"), BinderMenu.ITEM_X + 18, BinderMenu.ITEM_Y + i * 18 + 6)
        }
    }

    private fun inColumn(mouseX: Double, mouseY: Double, sx: Int, sy: Int, slots: Int) =
        mouseX >= sx - PANEL_PAD - 1 && mouseX < sx + 18 + PANEL_PAD && mouseY >= sy - 12 && mouseY < sy + slots * 18 + PANEL_PAD

    /** Clicks on the side columns are inside the menu, even though they are outside the vanilla background. */
    override fun hasClickedOutside(mouseX: Double, mouseY: Double, left: Int, top: Int, button: Int): Boolean {
        val inside = (menu.trainerSlots > 0 && inColumn(mouseX, mouseY, left + BinderMenu.TRAINER_X, top + BinderMenu.TRAINER_Y, menu.trainerSlots)) ||
            inColumn(mouseX, mouseY, left + BinderMenu.ITEM_X, top + BinderMenu.ITEM_Y, BinderMenu.ITEM_SLOTS)
        return !inside && super.hasClickedOutside(mouseX, mouseY, left, top, button)
    }
}
