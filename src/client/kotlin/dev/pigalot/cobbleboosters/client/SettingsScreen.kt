package dev.pigalot.cobbleboosters.client

import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.toasts.SystemToast
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.CommonComponents
import net.minecraft.network.chat.Component
import java.util.Locale

/**
 * The client settings (`config/cobbleboosters-client.json`) in game, from Mod Menu's Config button. Built from vanilla
 * buttons, so it needs no config library. Changes are saved on Done and apply at once; Cancel or Esc drops them.
 */
class SettingsScreen(private val parent: Screen?) : Screen(Component.translatable("screen.cobbleboosters.settings")) {
    private val edit = ClientConfig.copy()

    override fun init() {
        val w = 260
        val x = (width - w) / 2
        var y = height / 6 + 12
        val gap = 24

        addRenderableWidget(
            CycleButton.builder<ClientConfig.Preview> { Component.translatable("screen.cobbleboosters.settings.preview.${it.name.lowercase()}") }
                .withValues(*ClientConfig.Preview.entries.toTypedArray())
                .withInitialValue(edit.cardPreview)
                .withTooltip { Tooltip.create(Component.translatable("screen.cobbleboosters.settings.preview.tooltip")) }
                .create(x, y, w, 20, Component.translatable("screen.cobbleboosters.settings.preview")) { _, v -> edit.cardPreview = v },
        )
        y += gap
        addRenderableWidget(ScaleSlider(x, y, w))
        y += gap
        addRenderableWidget(
            CycleButton.onOffBuilder(edit.modelsInInventory)
                .withTooltip { Tooltip.create(Component.translatable("screen.cobbleboosters.settings.models.tooltip")) }
                .create(x, y, w, 20, Component.translatable("screen.cobbleboosters.settings.models")) { _, v -> edit.modelsInInventory = v },
        )
        y += gap
        addRenderableWidget(
            CycleButton.onOffBuilder(edit.luredIcon)
                .withTooltip { Tooltip.create(Component.translatable("screen.cobbleboosters.settings.lured.tooltip")) }
                .create(x, y, w, 20, Component.translatable("screen.cobbleboosters.settings.lured")) { _, v -> edit.luredIcon = v },
        )

        val bottom = height - 28
        addRenderableWidget(
            Button.builder(CommonComponents.GUI_DONE) {
                if (!ClientConfig.save(edit)) {
                    // Applied for this session, but not saved: say so.
                    minecraft?.toasts?.addToast(
                        SystemToast.multiline(
                            minecraft!!,
                            SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                            title,
                            Component.translatable("screen.cobbleboosters.settings.save_failed"),
                        ),
                    )
                }
                onClose()
            }.bounds(width / 2 - 154, bottom, 150, 20).build()
        )
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL) { onClose() }.bounds(width / 2 + 4, bottom, 150, 20).build())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        g.drawCenteredString(font, title, width / 2, 15, 0xFFFFFF)
    }

    override fun onClose() {
        minecraft?.setScreen(parent)
    }

    /** Card preview size, 0.5x to 3x. */
    private inner class ScaleSlider(x: Int, y: Int, w: Int) :
        AbstractSliderButton(x, y, w, 20, Component.empty(), ((edit.cardPreviewScale - MIN) / (MAX - MIN)).toDouble().coerceIn(0.0, 1.0)) {
        init {
            updateMessage()
        }

        private fun scale() = (MIN + value * (MAX - MIN)).toFloat().let { Math.round(it * 4) / 4f }

        override fun updateMessage() {
            message = Component.translatable("screen.cobbleboosters.settings.scale", String.format(Locale.ROOT, "%.2f", scale()))
        }

        override fun applyValue() {
            edit.cardPreviewScale = scale()
        }
    }

    private companion object {
        const val MIN = 0.5f
        const val MAX = 3f
    }
}
