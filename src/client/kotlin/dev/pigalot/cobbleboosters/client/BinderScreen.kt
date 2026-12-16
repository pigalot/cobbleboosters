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

        val slots = menu.trainerSlots
        if (slots > 0) {
            // Panel to the left of the main window, in the vanilla container colours.
            val px = x + BinderMenu.TRAINER_X - PANEL_PAD - 1
            val py = y + BinderMenu.TRAINER_Y - 12
            val pw = 18 + PANEL_PAD * 2
            val ph = slots * 18 + 12 + PANEL_PAD
            graphics.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, 0xFF000000.toInt())
            graphics.fill(px, py, px + pw, py + ph, 0xFFC6C6C6.toInt())
            graphics.fill(px, py, px + pw - 1, py + 1, 0xFFFFFFFF.toInt())
            graphics.fill(px, py, px + 1, py + ph - 1, 0xFFFFFFFF.toInt())
            for (i in 0 until slots) {
                graphics.blitSprite(SLOT, x + BinderMenu.TRAINER_X - 1, y + BinderMenu.TRAINER_Y + i * 18 - 1, 18, 18)
            }
        }
    }

    override fun renderLabels(graphics: GuiGraphics, mouseX: Int, mouseY: Int) {
        super.renderLabels(graphics, mouseX, mouseY)
        if (menu.trainerSlots > 0) {
            val label = Component.translatable("container.cobbleboosters.binder.trainers")
            val scale = 0.5f
            graphics.pose().pushPose()
            graphics.pose().translate((BinderMenu.TRAINER_X - 2).toFloat(), (BinderMenu.TRAINER_Y - 8).toFloat(), 0f)
            graphics.pose().scale(scale, scale, 1f)
            graphics.drawString(font, label, 0, 0, 0x404040, false)
            graphics.pose().popPose()
        }
    }

    /** Clicks on the trainer column are inside the menu, even though it is outside the vanilla background. */
    override fun hasClickedOutside(mouseX: Double, mouseY: Double, left: Int, top: Int, button: Int): Boolean {
        val inTrainerColumn = menu.trainerSlots > 0 &&
            mouseX >= left + BinderMenu.TRAINER_X - PANEL_PAD - 1 && mouseX < left + BinderMenu.TRAINER_X + 18 + PANEL_PAD &&
            mouseY >= top + BinderMenu.TRAINER_Y - 12 && mouseY < top + BinderMenu.TRAINER_Y + menu.trainerSlots * 18 + PANEL_PAD
        return !inTrainerColumn && super.hasClickedOutside(mouseX, mouseY, left, top, button)
    }
}
