package dev.pigalot.cobbleboosters.client.editor

import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.client.ClientEditor
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.network.chat.Component

/**
 * A value with a form of its own (a reward, a set gate, a selector...), opened from … beside it: a second [FormPanel]
 * on [sub]'s fields ([FormSpecs.of]), editing a copy of [value]. **Done** gives the edited object back, **Cancel** or
 * Escape drops it, **JSON** edits it as text. Values in it with forms of their own open over it the same way.
 */
class ObjectPopup(
    font: Font,
    private val heading: Component,
    private val sub: String,
    value: JsonObject,
    private val onDone: (JsonObject) -> Unit,
) : Overlay(font) {
    private var focusedWidget: GuiEventListener? = null

    /** A popup opened from this one (a nested selector, the JSON view); it gets everything while open. */
    private var child: Overlay? = null
    private var screenW = 0
    private var screenH = 0
    private val buttons = mutableListOf<AbstractWidget>()

    private val form = FormPanel(
        object : FormPanel.Host {
            override val font get() = this@ObjectPopup.font
            override fun add(widget: AbstractWidget) {
                widgets += widget
            }
            override fun remove(widget: AbstractWidget) {
                widgets -= widget
            }
            override fun focused() = focusedWidget
            override fun focus(widget: GuiEventListener?) = setFocus(widget)
            override fun changed() {}
            override fun popup(o: Overlay) {
                o.place(screenW, screenH)
                child = o
            }
        },
    ).also {
        it.folder = sub
        it.load(FormPanel.GSON.toJson(value))
    }

    private fun setFocus(widget: GuiEventListener?) {
        if (focusedWidget === widget) return
        focusedWidget?.isFocused = false
        focusedWidget = widget
        widget?.isFocused = true
    }

    override fun place(screenW: Int, screenH: Int) {
        this.screenW = screenW
        this.screenH = screenH
        w = (screenW - 40).coerceIn(200, 480).coerceAtMost(screenW - 8)
        h = (screenH - 40).coerceIn(140, 360).coerceAtMost(screenH - 8)
        x = (screenW - w) / 2
        y = (screenH - h) / 2
        widgets.removeAll(buttons)
        buttons.clear()
        val countLine = if (sub == "@selector") 11 else 0
        form.x = x + 4
        form.y = y + 15
        form.w = w - 8
        form.h = h - 15 - 26 - countLine
        form.screenH = screenH
        form.show(true)
        val bw = 60
        fun add(text: Component, bx: Int, action: () -> Unit) {
            buttons += Button.builder(text) { action() }.bounds(bx, y + h - 22, bw, 20).build().also { widgets += it }
        }
        add(Component.translatable("screen.cobbleboosters.editor.form.json_view"), x + 4) { openJson() }
        add(Component.translatable("screen.cobbleboosters.editor.popup.done"), x + w - 2 * bw - 8) { submit() }
        add(Component.translatable("screen.cobbleboosters.editor.popup.cancel"), x + w - bw - 4) { cancel() }
        child?.place(screenW, screenH)
    }

    /** The value as text, to edit there; Done puts it back in the form. */
    private fun openJson() {
        form.host.popup(
            JsonPopup(font, heading, FormPanel.GSON.toJson(form.root)) { v ->
                if (v != null && v.isJsonObject) {
                    form.load(FormPanel.GSON.toJson(v), keepScroll = true)
                    form.rebuild()
                }
            },
        )
    }

    override fun submit() {
        close()
        onDone(form.root.deepCopy())
    }

    /** Routes an event to the open child, dropping it once it closes; false if there is none. */
    private inline fun toChild(event: (Overlay) -> Unit): Boolean {
        val c = child ?: return false
        event(c)
        if (c.closed) {
            child = null
            focusedWidget?.isFocused = true
        }
        return true
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (toChild { it.mouseClicked(mx, my, button) }) return true
        if (form.clickSuggestion(mx, my)) return true
        for (widget in widgets.toList()) {
            if (widget.mouseClicked(mx, my, button)) {
                // A press may have built the form again: focus the box it names, or the widget if it is still there.
                setFocus(if (widget in widgets) widget else form.focusTarget?.takeIf { it in widgets })
                return true
            }
        }
        if (button == 0 && form.click(mx, my)) {
            form.focusTarget?.takeIf { it in widgets }?.let(::setFocus)
            return true
        }
        // A click outside doesn't close it (only Done, Cancel or Escape), so an edit isn't lost by a stray click.
        return true
    }

    override fun mouseScrolled(rows: Int): Boolean {
        if (toChild { it.mouseScrolled(rows) }) return true
        form.scroll(rows)
        return true
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (toChild { it.mouseDragged(mx, my, button, dx, dy) }) return true
        return super.mouseDragged(mx, my, button, dx, dy)
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (toChild { it.mouseReleased(mx, my, button) }) return true
        return super.mouseReleased(mx, my, button)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        skipChar = false
        if (toChild { it.keyPressed(keyCode, scanCode, modifiers) }) return true
        val ctrl = modifiers and 2 != 0
        when {
            keyCode == 256 -> if (!form.escape()) cancel()
            keyCode == 258 && form.tab() -> {}
            (keyCode == 257 || keyCode == 335) && ctrl -> submit()
            form.key(keyCode, modifiers) -> {}
            else -> focusedWidget?.keyPressed(keyCode, scanCode, modifiers)
        }
        // A key that opened a popup (Space or Enter on …) mustn't also type into it.
        if (child != null) skipChar = true
        return true
    }

    private var skipChar = false

    /** The value as it opened, to tell whether Escape would lose an edit. */
    private val startText = form.text()

    /** Escape: closes, after asking if something was changed. */
    private fun cancel() {
        if (form.text() == startText) {
            close()
            return
        }
        form.host.popup(
            ChoicePopup(
                font,
                Component.translatable("screen.cobbleboosters.editor.popup.sub_discard"),
                // Escape on the question keeps editing (the last choice), as Escape there shouldn't lose the edit.
                listOf(
                    Component.translatable("screen.cobbleboosters.editor.popup.discard") to { close() },
                    Component.translatable("screen.cobbleboosters.editor.popup.keep_editing") to {},
                ),
            ),
        )
    }

    override fun charTyped(c: Char, modifiers: Int): Boolean {
        if (skipChar) {
            skipChar = false
            return true
        }
        if (toChild { it.charTyped(c, modifiers) }) return true
        focusedWidget?.charTyped(c, modifiers)
        return true
    }

    // The selector form's count, asked for once the selector has been still for a moment.
    private var countText = ""
    private var countChangedAt = 0L
    private var countAsked = ""

    private fun selectorLine(): Pair<String, Boolean> {
        val text = form.text()
        val now = System.currentTimeMillis()
        if (text != countText) {
            countText = text
            countChangedAt = now
        }
        val token = Integer.toHexString(text.hashCode()) + ":" + text.length
        ClientEditor.selectorLines[token]?.let { return it }
        if (form.root.size() == 0) return Component.translatable("screen.cobbleboosters.editor.selector.empty").string to true
        if (now - countChangedAt > 400 && countAsked != token && ClientEditor.send("selector", body = "$token\n$text")) countAsked = token
        return "…" to false
    }

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        title(g, heading)
        val mx = if (child == null) mouseX else -1
        val my = if (child == null) mouseY else -1
        form.renderBack(g, mx, my)
        form.render(g, mx, my)
        if (sub == "@selector" && child == null) {
            val (line, bad) = selectorLine()
            g.drawString(font, font.plainSubstrByWidth(line, w - 8), x + 4, y + h - 34, if (bad) 0xFF6060 else 0x80FF80, false)
        }
    }

    override fun drawOver(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val c = child
        if (c == null) {
            form.renderSuggestions(g, mouseX, mouseY)
        } else {
            c.render(g, mouseX, mouseY, partialTick)
        }
    }

    companion object {
        /** For tests: whether [o] is an ObjectPopup on [sub]. */
        fun isOn(o: Overlay?, sub: String) = o is ObjectPopup && o.sub == sub

        /** The value it is editing now; for tests. */
        fun valueOf(o: Overlay?): JsonObject? = (o as? ObjectPopup)?.form?.root
    }
}
