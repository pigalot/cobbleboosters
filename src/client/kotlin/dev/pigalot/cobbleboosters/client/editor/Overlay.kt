package dev.pigalot.cobbleboosters.client.editor

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component

/**
 * Something drawn over the editor screen (a popup or a dropdown). While one is open it gets every click and key first,
 * and the screen's own widgets get none. Its widgets are its own, not the screen's, so nothing under it can take a
 * click or focus.
 */
abstract class Overlay(protected val font: Font) {
    var closed = false
        private set

    protected val widgets = mutableListOf<AbstractWidget>()
    protected var box: EditBox? = null

    /** Where it is, in GUI px; set by [place] from the screen size. */
    var x = 0
    var y = 0
    var w = 0
    var h = 0

    open val dim = true

    abstract fun place(screenW: Int, screenH: Int)

    fun close() {
        closed = true
    }

    /** Enter: the main action. */
    open fun submit() {}

    protected open fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {}

    fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 500f)
        if (dim) g.fill(0, 0, g.guiWidth(), g.guiHeight(), 0x90000000.toInt())
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF808080.toInt())
        g.fill(x, y, x + w, y + h, 0xF0181818.toInt())
        draw(g, mouseX, mouseY)
        for (widget in widgets) widget.render(g, mouseX, mouseY, partialTick)
        drawOver(g, mouseX, mouseY, partialTick)
        g.pose().popPose()
    }

    /** Drawn over the widgets (suggestion lists, a popup opened from this one). */
    protected open fun drawOver(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {}

    open fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        for (widget in widgets) {
            if (widget.mouseClicked(mx, my, button)) {
                if (widget is EditBox) focus(widget)
                return true
            }
        }
        if (mx < x || mx >= x + w || my < y || my >= y + h) clickedOutside() else clickedInside(mx, my)
        return true
    }

    protected open fun clickedOutside() = close()

    protected open fun clickedInside(mx: Double, my: Double) {}

    open fun mouseScrolled(rows: Int): Boolean = true

    /** Drags and releases go to the widgets (selecting text in a box, its scroll bar). */
    open fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        widgets.forEach { it.mouseDragged(mx, my, button, dx, dy) }
        return true
    }

    open fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        widgets.forEach { it.mouseReleased(mx, my, button) }
        return true
    }

    open fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        when (keyCode) {
            256 -> close()
            257, 335 -> submit()
            else -> box?.keyPressed(keyCode, scanCode, modifiers)
        }
        return true
    }

    open fun charTyped(c: Char, modifiers: Int): Boolean {
        box?.charTyped(c, modifiers)
        return true
    }

    protected fun focus(b: EditBox) {
        box?.isFocused = false
        box = b
        b.isFocused = true
    }

    protected fun button(text: Component, bx: Int, by: Int, bw: Int, action: () -> Unit): Button =
        Button.builder(text) { action() }.bounds(bx, by, bw, 20).build().also { widgets += it }

    protected fun title(g: GuiGraphics, text: Component) {
        g.drawString(font, font.substrByWidth(text, w - 8).string, x + 4, y + 4, 0xFFFFFF, false)
    }
}

/** New or Duplicate: an id box, with the reason under it while the id can't be used. */
class IdPopup(
    font: Font,
    private val heading: Component,
    private val initial: String,
    /** Select from here to the end (Duplicate: the name after the colon), so typing replaces it. */
    private val selectFrom: Int?,
    /** Why an id can't be used, or null if it can. */
    private val check: (String) -> Component?,
    private val onCreate: (String) -> Unit,
) : Overlay(font) {
    private lateinit var input: EditBox
    private var create: Button? = null

    override fun place(screenW: Int, screenH: Int) {
        w = 240.coerceAtMost(screenW - 40)
        h = 64
        x = (screenW - w) / 2
        y = (screenH - h) / 2
        val old = if (this::input.isInitialized) input.value else initial
        widgets.clear()
        input = EditBox(font, x + 4, y + 15, w - 8, 18, heading)
        input.setMaxLength(200)
        input.value = old
        input.setResponder { create?.active = check(it.trim()) == null }
        widgets += input
        focus(input)
        input.moveCursorToEnd(false)
        if (selectFrom != null && old == initial) input.setHighlightPos(selectFrom)
        val bw = 60
        create = button(Component.translatable("screen.cobbleboosters.editor.popup.create"), x + w - 2 * bw - 8, y + h - 22, bw) { submit() }
        button(Component.translatable("screen.cobbleboosters.editor.popup.cancel"), x + w - bw - 4, y + h - 22, bw) { close() }
        create?.active = check(old.trim()) == null
    }

    override fun submit() {
        val id = input.value.trim()
        if (check(id) != null) return
        close()
        onCreate(id)
    }

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        title(g, heading)
        check(input.value.trim())?.let { g.drawString(font, font.substrByWidth(it, w - 8).string, x + 4, y + 36, 0xFF6060, false) }
    }
}

/** A question with buttons (Save, Discard, Cancel): the first is Enter, Escape is the last. */
class ChoicePopup(font: Font, private val heading: Component, private val choices: List<Pair<Component, () -> Unit>>) : Overlay(font) {
    override fun place(screenW: Int, screenH: Int) {
        w = (font.width(heading) + 12).coerceAtLeast(200).coerceAtMost((screenW - 40).coerceAtLeast(120)).coerceAtMost(screenW - 8)
        h = 44
        x = (screenW - w) / 2
        y = (screenH - h) / 2
        widgets.clear()
        // Wide enough for the longest choice ("Discard all and close"), and the heading.
        val longest = choices.maxOf { font.width(it.first) } + 10
        w = w.coerceAtLeast((longest * choices.size + 4 * (choices.size - 1) + 8).coerceAtMost(screenW - 8))
        x = (screenW - w) / 2
        val bw = ((w - 8 - 4 * (choices.size - 1)) / choices.size).coerceAtMost(longest.coerceAtLeast(70))
        var bx = x + w - 4 - choices.size * bw - (choices.size - 1) * 4
        for ((text, action) in choices) {
            button(text, bx, y + h - 22, bw) {
                close()
                action()
            }
            bx += bw + 4
        }
    }

    override fun submit() {
        close()
        choices.first().second()
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == 256) {
            close()
            choices.last().second()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) = title(g, heading)
}

/** The folder dropdown: folders under group headings, under the folder button. */
class FolderDropdown(
    font: Font,
    private val anchorX: Int,
    private val anchorY: Int,
    private val anchorW: Int,
    private val groups: List<Pair<Component, List<String>>>,
    private val current: String,
    /** The text of a row (the folder name, with counts say). */
    private val label: (String) -> String = { it },
    private val onPick: (String) -> Unit,
) : Overlay(font) {
    private val rowH = 11

    /** Rows: a heading (null folder) or a folder. */
    private val rows = groups.flatMap { (name, folders) -> listOf<Pair<Component, String?>>(name to null) + folders.map { Component.literal(it) to it } }
    private val folders = rows.mapNotNull { it.second }
    private var selected = folders.indexOf(current).coerceAtLeast(0)
    private var scroll = 0

    override val dim = false

    override fun place(screenW: Int, screenH: Int) {
        x = anchorX
        y = anchorY
        w = anchorW
        h = (rows.size * rowH + 2).coerceAtMost(screenH - y - 4)
    }

    private fun visibleRows() = (h - 2) / rowH

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val sel = folders.getOrNull(selected)
        scroll = scroll.coerceIn(0, (rows.size - visibleRows()).coerceAtLeast(0))
        for ((i, row) in rows.drop(scroll).take(visibleRows()).withIndex()) {
            val ry = y + 1 + i * rowH
            val folder = row.second
            if (folder == null) {
                g.drawString(font, row.first.string.uppercase(), x + 3, ry + 2, 0x909090, false)
                continue
            }
            val over = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + rowH
            if (folder == sel || over) g.fill(x, ry, x + w, ry + rowH, if (over) 0x60FFFFFF else 0x40FFFFFF)
            g.drawString(font, font.plainSubstrByWidth(label(folder), w - 14), x + 11, ry + 2, if (folder == current) 0xFFD050 else 0xFFFFFF, false)
        }
    }

    override fun clickedInside(mx: Double, my: Double) {
        val row = ((my - y - 1) / rowH).toInt()
        // The sliver under the last whole row isn't a row.
        if (row >= visibleRows()) return
        rows.getOrNull(row + scroll)?.second?.let { pick(it) }
    }

    private fun pick(folder: String) {
        close()
        onPick(folder)
    }

    override fun mouseScrolled(rows: Int): Boolean {
        scroll -= rows
        return true
    }

    override fun submit() {
        folders.getOrNull(selected)?.let { pick(it) }
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (folders.isEmpty() && (keyCode == 264 || keyCode == 265)) return true
        when (keyCode) {
            264 -> selected = (selected + 1).coerceAtMost(folders.size - 1)
            265 -> selected = (selected - 1).coerceAtLeast(0)
            else -> return super.keyPressed(keyCode, scanCode, modifiers)
        }
        keepInView()
        return true
    }

    /** A letter jumps to the next folder starting with it. */
    override fun charTyped(c: Char, modifiers: Int): Boolean {
        val n = folders.size
        if (n == 0) return true
        for (step in 1..n) {
            val i = (selected + step) % n
            if (folders[i].startsWith(c.lowercaseChar())) {
                selected = i
                keepInView()
                break
            }
        }
        return true
    }

    private fun keepInView() {
        if (selected !in folders.indices) return
        val row = rows.indexOfFirst { it.second == folders[selected] }
        if (row < scroll) scroll = row
        if (row >= scroll + visibleRows()) scroll = row - visibleRows() + 1
    }
}

/**
 * The status strip's full list, growing up from the strip over the form: every line, wrapped, up to 10 rows with a
 * scroll. A line [canJump] says is about a field is yellow on hover; a click on it calls [onPick].
 */
class LinesPopup(
    font: Font,
    private val anchorX: Int,
    private val anchorBottom: Int,
    private val anchorW: Int,
    private val lines: List<Pair<String, Int>>,
    private val canJump: (Int) -> Boolean,
    private val onPick: (Int) -> Unit,
) : Overlay(font) {
    override val dim = false
    private var rows: List<Pair<Int, net.minecraft.util.FormattedCharSequence>> = emptyList()
    private var scroll = 0
    private val rowH = 10

    override fun place(screenW: Int, screenH: Int) {
        w = anchorW
        x = anchorX
        rows = lines.withIndex().flatMap { (i, l) -> font.split(Component.literal(l.first), w - 8).map { i to it } }
        h = minOf(rows.size, 10) * rowH + 4
        y = (anchorBottom - h).coerceAtLeast(0)
    }

    private fun shown() = rows.drop(scroll).take(10)

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val hovered = rowAt(mouseX.toDouble(), mouseY.toDouble())?.first
        for ((n, row) in shown().withIndex()) {
            val (i, text) = row
            val color = if (i == hovered && canJump(i)) 0xFFFF80 else lines[i].second
            g.drawString(font, text, x + 4, y + 2 + n * rowH, color, false)
        }
    }

    private fun rowAt(mx: Double, my: Double): Pair<Int, net.minecraft.util.FormattedCharSequence>? {
        if (mx < x || mx >= x + w || my < y + 2) return null
        return shown().getOrNull(((my - y - 2) / rowH).toInt())
    }

    override fun clickedInside(mx: Double, my: Double) {
        val i = rowAt(mx, my)?.first ?: return
        if (!canJump(i)) return
        close()
        onPick(i)
    }

    override fun mouseScrolled(rows: Int): Boolean {
        scroll = (scroll - rows).coerceIn(0, (this.rows.size - 10).coerceAtLeast(0))
        return true
    }
}

/**
 * A multi-line text popup with Done and Cancel: the base of the JSON and paste popups. Enter adds a line; Ctrl+Enter
 * is Done; Escape is Cancel. [check] says why the text can't be taken (Done is greyed), or null.
 */
abstract class TextPopup(font: Font, private val heading: Component, private val initial: String) : Overlay(font) {
    protected lateinit var editor: net.minecraft.client.gui.components.MultiLineEditBox
    private var done: Button? = null

    protected abstract fun check(text: String): String?

    protected abstract fun take(text: String)

    override fun place(screenW: Int, screenH: Int) {
        w = (screenW - 40).coerceIn(160, 520).let { if (screenW >= 480) it.coerceAtLeast(300) else it }
        h = (screenH - 40).coerceIn(100, 400).let { if (screenH >= 270) it.coerceAtLeast(170) else it }
        x = (screenW - w) / 2
        y = (screenH - h) / 2
        val old = if (this::editor.isInitialized) editor.value else initial
        widgets.clear()
        // Room on the right for its scroll bar, inside the popup.
        editor = net.minecraft.client.gui.components.MultiLineEditBox(font, x + 4, y + 15, w - 16, h - 15 - 36, Component.empty(), heading)
        editor.setCharacterLimit(dev.pigalot.cobbleboosters.editor.EditorNet.MAX_REQUEST - 64)
        editor.setValue(old)
        editor.isFocused = true
        widgets += editor
        val bw = 60
        done = button(Component.translatable("screen.cobbleboosters.editor.popup.done"), x + w - 2 * bw - 8, y + h - 22, bw) { submit() }
        button(Component.translatable("screen.cobbleboosters.editor.popup.cancel"), x + w - bw - 4, y + h - 22, bw) { close() }
    }

    override fun submit() {
        val text = editor.value
        if (check(text) != null) return
        close()
        take(text)
    }

    /** Only Escape or Cancel close it: a stray click outside mustn't throw the text away. */
    override fun clickedOutside() {}

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        title(g, heading)
        val why = check(editor.value)
        done?.active = why == null
        why?.let { g.drawString(font, font.plainSubstrByWidth(it, w - 2 * 60 - 20), x + 4, y + h - 16, 0xFF6060, false) }
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        val r = super.mouseClicked(mx, my, button)
        // The box keeps the keyboard whatever was clicked.
        editor.isFocused = true
        return r
    }

    override fun mouseScrolled(rows: Int): Boolean {
        editor.mouseScrolled(editor.x + 1.0, editor.y + 1.0, 0.0, rows.toDouble())
        return true
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val ctrl = modifiers and 2 != 0
        when {
            keyCode == 256 -> close()
            (keyCode == 257 || keyCode == 335) && ctrl -> submit()
            else -> editor.keyPressed(keyCode, scanCode, modifiers)
        }
        return true
    }

    override fun charTyped(c: Char, modifiers: Int): Boolean {
        editor.charTyped(c, modifiers)
        return true
    }
}

/** A JSON value on several lines; Done is greyed while it doesn't parse. Empty text removes the value (null). */
class JsonPopup(font: Font, heading: Component, initial: String, private val onDone: (com.google.gson.JsonElement?) -> Unit) :
    TextPopup(font, heading, initial) {
    private var lastText: String? = null
    private var lastWhy: String? = null

    override fun check(text: String): String? {
        if (text == lastText) return lastWhy
        lastText = text
        lastWhy = if (text.isBlank()) {
            null
        } else {
            try {
                val e = com.google.gson.JsonParser.parseString(text)
                if (e.isJsonNull && text.trim() != "null") "not JSON" else null
            } catch (e: Exception) {
                (e.cause?.message ?: e.message ?: "not JSON").substringBefore(" See https")
            }
        }
        return lastWhy
    }

    override fun take(text: String) = onDone(if (text.isBlank()) null else com.google.gson.JsonParser.parseString(text))
}

/** Text to add as table rows: a JSON array of objects, or a line each. */
class PastePopup(font: Font, heading: Component, private val onDone: (String) -> Unit) : TextPopup(font, heading, "") {
    override fun check(text: String): String? = null

    override fun take(text: String) = onDone(text)
}

/** A row of the entry dropdown: the entry id (null for a namespace heading), the text drawn, its mark and colour. */
data class EntryRow(val id: String?, val text: String, val mark: String, val color: Int)

/**
 * Under 400 wide, where there is no list column: search and the entry list in a dropdown under the entry button.
 * Type to filter, Up and Down to move, Enter or a click to open.
 */
class EntryDropdown(
    font: Font,
    private val anchorX: Int,
    private val anchorY: Int,
    private val anchorW: Int,
    private val query: String,
    private val rowsFor: (String) -> List<EntryRow>,
    private val current: String?,
    private val onQuery: (String) -> Unit,
    private val onPick: (String) -> Unit,
) : Overlay(font) {
    override val dim = false
    private lateinit var input: EditBox
    private var rows: List<EntryRow> = emptyList()
    private var scroll = 0
    private var selected = -1
    private val rowH = 11

    override fun place(screenW: Int, screenH: Int) {
        w = anchorW
        x = anchorX
        y = anchorY
        h = (screenH - y - 4).coerceAtMost(190)
        val old = if (this::input.isInitialized) input.value else query
        widgets.clear()
        input = EditBox(font, x + 2, y + 2, w - 4, 16, Component.translatable("screen.cobbleboosters.editor.search"))
        input.setHint(Component.translatable("screen.cobbleboosters.editor.search"))
        input.value = old
        input.setResponder {
            onQuery(it)
            // A new query: start from the top, at its first entry.
            scroll = 0
            selected = -1
            refresh()
            keepInView()
        }
        widgets += input
        focus(input)
        refresh()
        selected = rows.indexOfFirst { it.id == current }.takeIf { it >= 0 } ?: rows.indexOfFirst { it.id != null }
        keepInView()
    }

    private fun refresh() {
        rows = rowsFor(input.value)
        scroll = scroll.coerceIn(0, (rows.size - visibleRows()).coerceAtLeast(0))
        if (selected >= rows.size || rows.getOrNull(selected)?.id == null) selected = rows.indexOfFirst { it.id != null }
    }

    private fun visibleRows() = ((h - 22) / rowH).coerceAtLeast(1)

    override fun draw(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        // The list may have arrived (or marks changed after a save) since it opened.
        refresh()
        for ((n, row) in rows.drop(scroll).take(visibleRows()).withIndex()) {
            val ry = y + 20 + n * rowH
            val i = n + scroll
            if (row.id == null) {
                g.drawString(font, font.plainSubstrByWidth(row.text, w - 6), x + 3, ry + 2, 0x909090, false)
                continue
            }
            val over = mouseX >= x && mouseX < x + w && mouseY >= ry && mouseY < ry + rowH
            if (i == selected || over) g.fill(x, ry, x + w, ry + rowH, if (over) 0x60FFFFFF else 0x40FFFFFF)
            g.drawString(font, row.mark, x + 3, ry + 2, row.color, false)
            g.drawString(font, font.plainSubstrByWidth(row.text, w - 16), x + 13, ry + 2, if (row.id == current) 0xFFD050 else row.color, false)
        }
        if (rows.isEmpty()) g.drawString(font, "…", x + 4, y + 22, 0x909090, false)
    }

    override fun clickedInside(mx: Double, my: Double) {
        if (my < y + 20) return
        val n = ((my - y - 20) / rowH).toInt()
        if (n >= visibleRows()) return
        rows.getOrNull(n + scroll)?.id?.let { pick(it) }
    }

    private fun pick(id: String) {
        close()
        onPick(id)
    }

    override fun mouseScrolled(rows: Int): Boolean {
        scroll = (scroll - rows).coerceIn(0, (this.rows.size - visibleRows()).coerceAtLeast(0))
        return true
    }

    override fun submit() {
        rows.getOrNull(selected)?.id?.let { pick(it) }
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        val step = when (keyCode) {
            264 -> 1
            265 -> -1
            else -> return super.keyPressed(keyCode, scanCode, modifiers)
        }
        // The next row with an entry (headings are skipped).
        var i = selected
        do {
            i += step
        } while (i in rows.indices && rows[i].id == null)
        if (i in rows.indices) selected = i
        keepInView()
        return true
    }

    private fun keepInView() {
        if (selected < 0) return
        if (selected < scroll) scroll = selected
        if (selected >= scroll + visibleRows()) scroll = selected - visibleRows() + 1
    }
}
