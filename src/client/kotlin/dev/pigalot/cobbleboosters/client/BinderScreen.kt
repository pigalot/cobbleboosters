package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.binder.BinderMenu
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory

/** Phase 1 binder screen: the vanilla 6-row chest layout. A proper page-flipping binder comes later. */
class BinderScreen(menu: BinderMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BinderMenu>(menu, inventory, title) {

    private companion object {
        val TEXTURE: ResourceLocation = ResourceLocation.withDefaultNamespace("textures/gui/container/generic_54.png")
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
    }
}
