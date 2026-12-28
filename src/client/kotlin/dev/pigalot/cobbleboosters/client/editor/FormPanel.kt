package dev.pigalot.cobbleboosters.client.editor

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component

/** Ids the form's fields suggest, by source: sent by the server, plus what the client knows itself. */
object Suggestions {
    var server: Map<String, List<String>> = emptyMap()

    private val TYPES = listOf(
        "normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground", "flying", "psychic", "bug", "rock",
        "ghost", "dragon", "dark", "steel", "fairy",
    )

    fun of(source: String): List<String> = when (source) {
        "item" -> BuiltInRegistries.ITEM.keySet().map { it.toString() }.sorted()
        "dimension" -> Minecraft.getInstance().connection?.levels()?.map { it.location().toString() }?.sorted().orEmpty()
        "elemental_type" -> TYPES
        "generation" -> (1..9).map { it.toString() }
        "any_card" -> (server["card"].orEmpty() + server["meta_card"].orEmpty()).sorted()
        else -> server[source].orEmpty()
    }
}

/**
 * The data editor's form: the open entry's JSON as fields ([FormSpecs]), edited in place in [root] (docs/editor-ux.md
 * section 3).
 *
 * - Short fields share a row, two on a form of 280 px or more and three from 600; long ones take a row of their own.
 *   Labels are measured; boxes are capped (200 short, 480 long).
 * - Lists of objects are tables: a drawn row per item, and only the selected row has edit boxes (its other fields open
 *   under it). Big lists (set slots and levels, booster slots, pool entries) get a page of their own.
 * - An error shows as red text under the field it names; table rows it names get a red `!`.
 * - Fields the spec doesn't know are shown after the known ones, typed by their value, so a file round-trips unchanged.
 *
 * Only rows inside the panel get widgets; scrolling or a change of shape builds them again, and the text box that had
 * focus gets it back by its field path.
 */
class FormPanel(val host: Host) {
    interface Host {
        val font: Font
        fun add(widget: AbstractWidget)
        fun remove(widget: AbstractWidget)
        fun focused(): GuiEventListener?
        fun focus(widget: GuiEventListener?)
        fun changed()

        /** Opens a popup over the screen (the JSON and paste popups). */
        fun popup(o: Overlay)
    }

    var x = 0
    var y = 0
    var w = 0
    var h = 0
    var folder = ""

    /** The screen's height in GUI px: groups start open from 480. */
    var screenH = 0
    var root = JsonObject()
        private set

    /** Load errors and refusals for the open entry; each is shown at the fields it names. */
    var errors: List<String> = emptyList()
    private var scroll = 0
    private var contentHeight = 0
    private var contentTop = 0
    private val widgets = mutableListOf<AbstractWidget>()
    private val paths = HashMap<AbstractWidget, String>()
    private val idBoxes = HashMap<EditBox, Pair<String, Boolean>>()

    /** What [render] draws (labels, table rows, error text), with the positions of the last build. */
    private val draws = mutableListOf<(GuiGraphics, Int, Int) -> Unit>()

    /** Drawn things that take a click (table rows, page tabs). */
    private val clicks = mutableListOf<Pair<IntArray, (Double) -> Unit>>()

    /** The full text of a clipped table cell under the mouse, set while drawing. */
    private var hoverText: String? = null

    /** Each table's selected row, by the table's path. */
    private val selected = HashMap<String, Int>()

    /** The other end of a range of rows (Shift-click, Shift+Up/Down), by table path; the selected row is the end that moves. */
    private val rangeAnchor = HashMap<String, Int>()

    /** A field path to focus after the next build (a click on a table cell), and the cursor there (-1: the end). */
    private var pendingFocus: String? = null
    private var pendingCursor = -1

    /** A table row to bring into view on the next build (just selected or added), by table path. */
    private var reveal: String? = null

    /** The scroll that brings it into view, found while building. */
    private var revealTo: Int? = null

    /** Where each field and table row starts, in content px (scroll 0), from the last build: for jumping to errors. */
    private val positions = HashMap<String, Int>()

    /** For each error, the field paths whose value it names. */
    private var errorHits: Map<String, Set<String>> = emptyMap()

    /** Id-to-number rows by field path, so a row just added (no id yet) stays until it gets one. */
    private val rowCache = HashMap<String, MutableList<Row>>()
    private var cachedText: String? = null

    /** The suggestion popup closed with Escape, for this box, until its text changes. */
    private var popupClosed: Pair<EditBox, String>? = null
    private var shown = false

    private class Row(var key: String, var value: JsonElement)

    private val font get() = host.font
    private val rowH = 20
    private val textRowH = 11

    /** Loads [json]; false if it isn't a JSON object (the form can't show it). [keepScroll] for a new copy of the same entry. */
    fun load(json: String, keepScroll: Boolean = false): Boolean {
        val parsed = try {
            JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        }
        root = parsed ?: JsonObject()
        rowCache.clear()
        pendingFocus = null
        hitsFor = null
        lastJump = null
        cachedText = null
        if (!keepScroll) {
            scroll = 0
            selected.clear()
            rangeAnchor.clear()
            filters.clear()
        }
        return parsed != null
    }

    fun text(): String = cachedText ?: GSON.toJson(root).also { cachedText = it }

    private fun changed() {
        cachedText = null
        host.changed()
    }

    /** Shows or hides the form; hidden, it has no widgets. */
    fun show(on: Boolean) {
        shown = on
        rebuild()
    }

    /** Forgets widgets the screen already removed (a resize clears them all). */
    fun forget() {
        widgets.clear()
        paths.clear()
        idBoxes.clear()
        draws.clear()
        backDraws.clear()
        clicks.clear()
        tableOps.clear()
    }

    /** The widget the last build gave focus to (a new row's first box), for the screen to restore after a click. */
    var focusTarget: AbstractWidget? = null
        private set

    /** Fills drawn under the widgets (the selected and hovered table rows). */
    private val backDraws = mutableListOf<(GuiGraphics, Int, Int) -> Unit>()

    fun renderBack(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (shown) for (d in backDraws) d(g, mouseX, mouseY)
    }

    // ---- building -------------------------------------------------------------------------------------------------

    fun rebuild() {
        // The focused text box, to focus its replacement; a focused button just loses focus (it may be gone).
        val focused = host.focused()
        val focusPath = pendingFocus ?: (focused as? EditBox)?.let { paths[it] }
        val cursor = if (pendingFocus != null) pendingCursor else (focused as? EditBox)?.cursorPosition ?: 0
        pendingFocus = null
        pendingCursor = -1
        focusTarget = null
        if (focused is AbstractWidget && focused in widgets) host.focus(null)
        widgets.forEach(host::remove)
        forget()
        positions.clear()
        if (!shown) return
        errorHits = hits()
        val specs = FormSpecs.of(folder)
        val pages = specs.filter { (it.kind as? FieldKind.Objects)?.page == true }
        val page = PAGES[folder]?.takeIf { p -> pages.any { it.key == p } }
        contentTop = if (pages.isEmpty()) y else y + 16
        if (pages.isNotEmpty()) pageStrip(pages, page)
        var cy = contentTop + 2 - scroll
        val inner = w - 8
        if (page == null) {
            val general = specs.filter { it !in pages }
            val unknown = root.keySet().filter { k -> specs.none { it.key == k } }.map { generic(it, root.get(it)) }
            val dim = unknown.map { it.key }.toSet()
            fun groupOf(spec: FieldSpec) = if (spec.key in dim) "other" else FormSpecs.groupOf(folder, spec.key)
            val all = general + unknown
            cy = fields(root, all.filter { groupOf(it) == null }, x + 2, inner, cy, "", dim)
            for (group in FormSpecs.GROUP_ORDER) {
                val members = all.filter { groupOf(it) == group }
                if (members.isEmpty()) continue
                cy = groupHeader(group, members, x + 2, inner, cy)
                if (groupOpen(group, members)) cy = fields(root, members, x + 2, inner, cy, "", dim)
            }
            cy = addFieldRow(cy)
        } else {
            val spec = pages.first { it.key == page }
            cy = table(root, spec.key, (spec.kind as FieldKind.Objects).fields, x + 2, inner, cy, "/${spec.key}")
        }
        contentHeight = cy + scroll - contentTop
        val max = (contentHeight - (y + h - contentTop)).coerceAtLeast(0)
        val target = (revealTo ?: scroll).coerceIn(0, max)
        revealTo = null
        if (target != scroll) {
            // Past the end, or a row to bring into view: build again there, focus and cursor kept.
            scroll = target
            pendingFocus = focusPath
            pendingCursor = cursor
            rebuild()
            return
        }
        if (focusPath != null) {
            // The field itself, else its first box (a line of a list, a cell of an id-number row).
            val prefix = focusPath.trimEnd('/') + "/"
            (
                paths.entries.firstOrNull { it.value == focusPath }
                    ?: paths.entries.filter { it.value.startsWith(prefix) }.minByOrNull { it.key.y * 10000 + it.key.x }
                )
                ?.key?.let { w ->
                    host.focus(w)
                    focusTarget = w
                    if (w is EditBox) w.cursorPosition = if (cursor < 0) w.value.length else cursor.coerceAtMost(w.value.length)
                }
        }
    }

    private fun visible(rowY: Int, height: Int = 20) = rowY >= contentTop && rowY + height <= y + h

    private fun add(widget: AbstractWidget, path: String?) {
        widgets += widget
        if (path != null) paths[widget] = path
        host.add(widget)
    }

    private fun draw(d: (GuiGraphics, Int, Int) -> Unit) {
        draws += d
    }

    private fun click(x0: Int, y0: Int, w0: Int, h0: Int, action: (Double) -> Unit) {
        clicks += intArrayOf(x0, y0, w0, h0) to action
    }

    /** The page strip: General, then a page per big list, with a red count where errors are. */
    private fun pageStrip(pages: List<FieldSpec>, page: String?) {
        var px = x + 4
        val tabs = listOf<Pair<String?, String>>(null to Component.translatable("screen.cobbleboosters.editor.form.general").string) +
            pages.map { it.key to "${it.key} (${(root.get(it.key) as? JsonArray)?.size() ?: 0})" }
        for ((key, label) in tabs) {
            val errs = if (key == null) 0 else errors.count { e -> errorHits[e]?.any { it.startsWith("/$key/") } == true }
            val text = if (errs > 0) "$label !$errs" else label
            val tw = font.width(text)
            val on = key == page
            val tx = px
            draw { g, _, _ ->
                g.drawString(
                    font,
                    text,
                    tx,
                    y + 3,
                    if (errs > 0) {
                        0xFF6060
                    } else if (on) {
                        0xFFFFFF
                    } else {
                        0x909090
                    },
                    false
                )
                if (on) g.fill(tx, y + 12, tx + tw, y + 13, 0xFFFFFFFF.toInt())
            }
            if (!on) {
                click(tx - 2, y, tw + 4, 14) {
                    if (key == null) PAGES.remove(folder) else PAGES[folder] = key
                    scroll = 0
                    rebuild()
                }
            }
            px += tw + 12
        }
    }

    /** Errors on [members] (top-level fields), counted for a group's header. */
    private fun groupErrors(members: List<FieldSpec>): Int = errors.count { e ->
        hits()[e].orEmpty().any { h -> members.any { h == "/${it.key}" || h.startsWith("/${it.key}/") } } ||
            members.any { e in errorsFor("/${it.key}", it.key) }
    }

    /** Open: as the user left it; else open when the form is tall (a screen of 480 GUI px or more) or a field has an error. */
    private fun groupOpen(group: String, members: List<FieldSpec>): Boolean =
        groupErrors(members) > 0 || (GROUPS_OPEN["$folder/$group"] ?: (screenH >= 480))

    /** A group's header row: ▾ or ▸, its name, how many fields are set, and a red count of errors. Click to open or close. */
    private fun groupHeader(group: String, members: List<FieldSpec>, x0: Int, width: Int, cy: Int): Int {
        val open = groupOpen(group, members)
        val set = members.count { root.has(it.key) }
        val errs = groupErrors(members)
        if (visible(cy, 14)) {
            val name = Component.translatable("screen.cobbleboosters.editor.form.group.$group").string
            val text = (if (open) "▾ " else "▸ ") + name + (if (set > 0) " ($set)" else "") + (if (errs > 0) " !$errs" else "")
            val gy = cy
            draw { g, mx, my ->
                val over = mx >= x0 && mx < x0 + width && my >= gy && my < gy + 14
                g.drawString(
                    font,
                    text,
                    x0,
                    gy + 3,
                    if (errs > 0) {
                        0xFF6060
                    } else if (over) {
                        0xFFFF80
                    } else {
                        0xC0C0C0
                    },
                    false
                )
                g.fill(x0 + font.width(text) + 6, gy + 7, x0 + width, gy + 8, 0x40FFFFFF)
            }
            if (errs == 0) {
                click(x0, cy, width, 14) {
                    GROUPS_OPEN["$folder/$group"] = !open
                    rebuild()
                }
            }
        }
        return cy + 16
    }

    private fun generic(key: String, value: JsonElement?): FieldSpec = FieldSpec(
        key,
        when {
            value == null || value.isJsonNull -> FieldKind.Json
            value.isJsonPrimitive && value.asJsonPrimitive.isBoolean -> FieldKind.Bool
            value.isJsonPrimitive && value.asJsonPrimitive.isNumber -> FieldKind.Number
            value.isJsonPrimitive -> FieldKind.Text
            else -> FieldKind.Json
        },
    )

    /**
     * Lays out [specs] of [obj] (at [path]) in [width] from [cy0]: short fields packed two or three to a row, long ones
     * on their own. [dim]: keys the spec doesn't know. Returns the next row's y.
     */
    private fun fields(obj: JsonObject, specs: List<FieldSpec>, x0: Int, width: Int, cy0: Int, path: String, dim: Set<String>): Int {
        if (specs.isEmpty()) return cy0
        var cy = cy0
        val labelW = (specs.maxOf { font.width(it.key) } + 8).coerceIn(40, 90)
        val perRow = when {
            width < 280 -> 1
            width < 600 -> 2
            else -> 3
        }
        val cellW = (width - 6 * (perRow - 1)) / perRow
        var i = 0
        while (i < specs.size) {
            val s = specs[i]
            if (s.short && primitiveOk(s, obj.get(s.key))) {
                val row = specs.drop(i).takeWhile { it.short && primitiveOk(it, obj.get(it.key)) }.take(perRow)
                var extra = 0
                for ((j, spec) in row.withIndex()) {
                    extra = maxOf(extra, shortCell(obj, spec, x0 + j * (cellW + 6), cellW, labelW.coerceAtMost(cellW * 45 / 100), cy, path, spec.key in dim))
                }
                cy += rowH + extra
                i += row.size
            } else {
                cy = longField(obj, s, x0, width, labelW, cy, path, s.key in dim)
                i++
            }
        }
        return cy
    }

    /** Bool and choice fields need a plain value; anything else there is edited as JSON (a long field). */
    private fun primitiveOk(s: FieldSpec, value: JsonElement?): Boolean {
        if (value == null || value.isJsonNull) return true
        fun strings(v: JsonElement) = v.isJsonPrimitive || (v.isJsonArray && v.asJsonArray.all { it.isJsonPrimitive })
        return when (s.kind) {
            FieldKind.Bool, is FieldKind.Choice, FieldKind.Text, FieldKind.Number, FieldKind.Int, is FieldKind.Id -> value.isJsonPrimitive
            is FieldKind.Ids, FieldKind.Lines -> strings(value)
            else -> true
        }
    }

    /** A label and its editor in a cell; returns the extra height its error text needs. */
    private fun shortCell(obj: JsonObject, spec: FieldSpec, cx: Int, cw: Int, labelW: Int, cy: Int, path: String, dim: Boolean): Int {
        val here = "$path/${spec.key}"
        val errs = errorsFor(here, spec.key)
        val ex = cx + labelW
        val ew = (cw - labelW).coerceIn(20, 200)
        positions[here] = cy + scroll
        if (visible(cy)) {
            label(spec.key, cx, cy, labelW, errs.isNotEmpty(), dim)
            add(editor(obj, spec, ex, cy, ew), here)
        }
        return errorText(errs, cx, cy + rowH, cw)
    }

    private fun editor(obj: JsonObject, spec: FieldSpec, ex: Int, cy: Int, ew: Int): AbstractWidget = when (val k = spec.kind) {
        FieldKind.Bool -> cycle(obj, spec.key, listOf("true", "false"), ex, cy, ew, bool = true)
        is FieldKind.Choice -> cycle(obj, spec.key, k.options, ex, cy, ew, bool = false)
        else -> box(obj, spec.key, k, ex, cy, ew)
    }

    private fun label(text: String, lx: Int, ly: Int, lw: Int, error: Boolean, dim: Boolean) {
        val color = when {
            error -> 0xFF6060
            dim -> 0xA0A0A0
            else -> 0xFFFFFF
        }
        val shown = font.plainSubstrByWidth(text, lw - 4)
        draw { g, _, _ -> g.drawString(font, shown, lx, ly + 6, color, false) }
    }

    /** Errors as red text under a field, at most two lines each; returns the height used. */
    private fun errorText(errs: List<String>, ex: Int, ey: Int, ew: Int): Int {
        if (errs.isEmpty()) return 0
        val lines = errs.flatMap { font.split(Component.literal(it), ew - 4).take(2) }
        for ((i, line) in lines.withIndex()) {
            val ly = ey + i * 10
            if (visible(ly, 9)) draw { g, _, _ -> g.drawString(font, line, ex, ly, 0xFF6060, false) }
        }
        return lines.size * 10 + 2
    }

    /** A long field (lines, JSON, id lists, id tables, item tables) on rows of its own. */
    private fun longField(obj: JsonObject, s: FieldSpec, x0: Int, width: Int, labelW: Int, cy0: Int, path: String, dim: Boolean): Int {
        val key = s.key
        val here = "$path/$key"
        val value = obj.get(key)
        val ex = x0 + labelW
        val ew = (width - labelW).coerceIn(40, 480)
        val errs = errorsFor(here, key)
        positions[here] = cy0 + scroll
        val kind = when {
            !primitiveOk(s, value) -> FieldKind.Json
            else -> s.kind
        }
        if (kind is FieldKind.Objects) return table(obj, key, kind.fields, x0, width, cy0, here)
        if (visible(cy0)) label(key, x0, cy0, labelW, errs.isNotEmpty(), dim)
        var cy = when (kind) {
            FieldKind.Lines -> lines(obj, key, ex, cy0, ew, here)
            is FieldKind.IdNumbers -> idNumbers(obj, key, kind.source, ex, cy0, ew, here)
            else -> {
                if (visible(cy0)) {
                    if (kind == FieldKind.Json) {
                        // The one-line box for quick fixes, and … for the whole value on several lines.
                        add(editor(obj, FieldSpec(key, kind), ex, cy0, ew - 22), here)
                        add(jsonButton(path, key, ex + ew - 20, cy0), null)
                    } else {
                        add(editor(obj, FieldSpec(key, kind), ex, cy0, ew), here)
                    }
                }
                cy0 + rowH
            }
        }
        cy += errorText(errs, ex, cy, ew)
        return cy
    }

    private fun addFieldRow(cy: Int): Int {
        if (visible(cy)) {
            val box = EditBox(font, x + 2, cy + 1, 86, 18, Component.literal("field"))
            box.setHint(Component.translatable("screen.cobbleboosters.editor.form.new_field"))
            add(box, "+field")
            add(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.form.add_field")) {
                    val k = box.value.trim()
                    if (k.isNotEmpty() && !root.has(k)) {
                        root.addProperty(k, "")
                        changed()
                        rebuild()
                    }
                }.bounds(x + 92, cy, 80, 20).build(),
                null,
            )
        }
        return cy + rowH
    }

    // ---- tables ---------------------------------------------------------------------------------------------------

    /** Columns for a table [room] px wide: `#`, then fields with a column size, dropped from the right when they don't fit. */
    private fun columns(specs: List<FieldSpec>, room: Int): List<Pair<FieldSpec, Int>> {
        var cols = specs.filter { it.column != null }
        while (cols.isNotEmpty() && NUM_COL + cols.sumOf { it.column!!.min } > room) cols = cols.dropLast(1)
        val widths = cols.map { it.column!!.min }.toIntArray()
        var extra = room - NUM_COL - widths.sum()
        extra = grow(widths, cols.map { it.column!!.ideal }, extra)
        grow(widths, cols.map { it.column!!.cap }, extra)
        return cols.zip(widths.toList())
    }

    /** Grows [widths] toward [targets] in step, sharing [extra]; returns what is left. */
    private fun grow(widths: IntArray, targets: List<Int>, extra0: Int): Int {
        var extra = extra0
        while (extra > 0) {
            val open = widths.indices.filter { widths[it] < targets[it] }
            if (open.isEmpty()) break
            val share = maxOf(1, extra / open.size)
            for (i in open) {
                val d = minOf(share, targets[i] - widths[i], extra)
                widths[i] += d
                extra -= d
                if (extra == 0) break
            }
        }
        return extra
    }

    private fun cellText(value: JsonElement?): String = when {
        value == null || value.isJsonNull -> ""
        value.isJsonPrimitive -> value.asString
        value.isJsonArray && value.asJsonArray.all { it.isJsonPrimitive } -> value.asJsonArray.joinToString(", ") { it.asString }
        else -> value.toString()
    }

    /**
     * A list of objects as a table: a toolbar (name, count, add, copy, move, remove), column names, and a row per item.
     * The selected row has edit boxes; its fields without a column open under it.
     */
    private fun table(obj: JsonObject, key: String, specs: List<FieldSpec>, x0: Int, width: Int, cy0: Int, path: String): Int {
        var cy = cy0
        val value = obj.get(key)
        if (value != null && !value.isJsonNull && !value.isJsonArray) {
            // Not a list: as JSON.
            if (visible(cy)) {
                label(key, x0, cy, 90, errorsFor(path, key).isNotEmpty(), false)
                add(box(obj, key, FieldKind.Json, x0 + 90, cy, (width - 90).coerceAtMost(480)), path)
            }
            return cy + rowH
        }
        val list = (value as? JsonArray) ?: JsonArray()
        val sel = (selected[path] ?: -1).takeIf { it in 0 until list.size() } ?: -1
        // A range: from the anchor to the selected row.
        // Not while a filter hides rows: a range would take rows that can't be seen.
        val anchor = rangeAnchor[path]?.takeIf { sel >= 0 && it in 0 until list.size() && it != sel && filters[path].isNullOrBlank() }
        val lo = if (anchor != null) minOf(anchor, sel) else sel
        val hi = if (anchor != null) maxOf(anchor, sel) else sel
        fun put(items: List<JsonElement>, select: Int, newAnchor: Int? = null) {
            if (newAnchor != null) rangeAnchor[path] = newAnchor else rangeAnchor.remove(path)
            // Tables inside these rows: their selections were by the old row numbers.
            selected.keys.removeIf { it.startsWith("$path/") }
            rangeAnchor.keys.removeIf { it.startsWith("$path/") }
            if (items.isEmpty()) {
                obj.remove(key)
            } else {
                obj.add(key, JsonArray().also { a -> items.forEach(a::add) })
            }
            if (select >= 0) {
                selected[path] = select
                reveal = path
            } else {
                selected.remove(path)
            }
            // Rows moved: id-number rows cached by path would land on the wrong item.
            rowCache.clear()
            changed()
            rebuild()
        }

        // Read at the press: a non-object row's box edits the list in place.
        fun items() = list.toList()
        val firstCol = specs.firstOrNull { it.column != null }?.key ?: specs.firstOrNull()?.key
        val bigTable = (obj === root) && FormSpecs.of(folder).any { it.key == key && (it.kind as? FieldKind.Objects)?.page == true }
        // The filter, on big tables only (its box is there); the selected row always shows.
        val filter = filters[path]?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && bigTable }
        fun shownRow(i: Int): Boolean {
            if (filter == null || i == sel) return true
            val item = list[i]
            return filter in ((item as? JsonObject)?.entrySet()?.joinToString(" ") { cellText(it.value) } ?: item.toString()).lowercase()
        }
        fun step(d: Int): Int {
            var i = sel + d
            while (i in 0 until list.size() && !shownRow(i)) i += d
            return if (i in 0 until list.size()) i else -1
        }
        val ops = TableOps(
            add = {
                val items = items()
                val at = if (sel >= 0) sel + 1 else items.size
                pendingFocus = "$path/$at/$firstCol"
                put(items.take(at) + JsonObject() + items.drop(at), at)
            },
            duplicate = {
                if (sel >= 0) {
                    // The row, or the range, copied after itself; the copy is selected.
                    val items = items()
                    val block = items.subList(lo, hi + 1).map { it.deepCopy() }
                    put(items.take(hi + 1) + block + items.drop(hi + 1), hi + 1 + (sel - lo), anchor?.let { hi + 1 + (it - lo) })
                }
            },
            move = { d ->
                // Past rows the filter hides, to the next one shown; a range moves by one row as a block.
                val to = step(d)
                if (anchor != null) {
                    if ((d < 0 && lo > 0) || (d > 0 && hi < list.size() - 1)) {
                        val m = items().toMutableList()
                        val block = m.subList(lo, hi + 1).toList()
                        repeat(block.size) { m.removeAt(lo) }
                        m.addAll(lo + d, block)
                        put(m, sel + d, anchor + d)
                    }
                } else if (sel >= 0 && to >= 0) {
                    val items = items()
                    val m = items.toMutableList()
                    m[sel] = items[to]
                    m[to] = items[sel]
                    put(m, to)
                }
            },
            remove = {
                if (sel >= 0) {
                    val items = items()
                    val left = items.filterIndexed { i, _ -> i !in lo..hi }
                    put(left, lo.coerceAtMost(left.size - 1))
                }
            },
            paste = { added ->
                val items = items()
                val at = if (sel >= 0) sel + 1 else items.size
                put(items.take(at) + added + items.drop(at), at + added.size - 1)
            },
            select = { i, col ->
                if (i in 0 until list.size()) {
                    selected[path] = i
                    reveal = path
                    pendingFocus = if (list[i] is JsonObject) "$path/$i/${col ?: firstCol}" else "$path/$i"
                    rebuild()
                }
            },
            step = ::step,
            rows = { if (sel >= 0) items().subList(lo, hi + 1) else emptyList() },
            selected = sel,
            size = list.size(),
            lastColumn = null,
            plain = list.size() > 0 && list.all { it !is JsonObject },
        )
        tableOps[path] = ops

        // Toolbar: name and count, a filter on big tables, then the row buttons.
        if (visible(cy)) {
            val count = if (filter != null) "${(0 until list.size()).count { shownRow(it) }}/${list.size()}" else "${list.size()}"
            val title = "$key ($count)" + if (anchor != null) " · ${hi - lo + 1} ✓" else ""
            val ty = cy
            draw { g, _, _ -> g.drawString(font, title, x0, ty + 6, 0xFFFFFF, false) }
            val tools = 6
            var bx = x0 + width - tools * 22 + 2
            if (bigTable) {
                val fx = x0 + font.width(title) + 8
                val fw = (bx - 4 - fx).coerceAtMost(160)
                if (fw >= 40) {
                    val fb = EditBox(font, fx, cy + 1, fw, 18, Component.literal("filter"))
                    fb.setHint(Component.translatable("screen.cobbleboosters.editor.form.filter"))
                    fb.value = filters[path].orEmpty()
                    fb.setResponder {
                        if (it != filters[path].orEmpty()) {
                            if (it.isBlank()) filters.remove(path) else filters[path] = it
                            scroll = 0
                            rebuild()
                        }
                    }
                    add(fb, "$path#filter")
                }
            }
            fun tool(text: String, tip: String, on: Boolean, action: () -> Unit) {
                val b = small(text, bx, cy, action)
                b.active = on
                b.setTooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.form.$tip")))
                add(b, null)
                bx += 22
            }
            tool("+", "row_add", true) { ops.add() }
            tool("⧉", "row_copy", sel >= 0) { ops.duplicate() }
            tool("↑", "row_up", if (anchor != null) lo > 0 else step(-1) >= 0) { ops.move(-1) }
            tool("↓", "row_down", if (anchor != null) hi < list.size() - 1 else sel >= 0 && step(1) >= 0) { ops.move(1) }
            tool("✕", "row_remove", sel >= 0) { ops.remove() }
            tool("⎘", "row_paste", true) { pasteInto(path, specs.firstOrNull { it.key == firstCol }) }
        }
        cy += 22

        val cols = columns(specs, width - 4)
        val rest = specs.filter { s -> cols.none { it.first == s } }
        tableOps[path] = ops.copy(lastColumn = cols.lastOrNull()?.first?.key, columns = cols.map { it.first.key }.toSet())
        // Column names.
        if (visible(cy, 10)) {
            val hy = cy
            draw { g, _, _ ->
                g.drawString(font, "#", x0 + 2, hy + 1, 0x909090, false)
                var cx = x0 + NUM_COL
                for ((s, cw) in cols) {
                    g.drawString(font, font.plainSubstrByWidth(s.key, cw - 4), cx + 2, hy + 1, 0x909090, false)
                    cx += cw
                }
            }
        }
        cy += 10
        if (list.size() == 0 && visible(cy, textRowH)) {
            val ey = cy
            draw { g, _, _ -> g.drawString(font, Component.translatable("screen.cobbleboosters.editor.form.empty"), x0 + 2, ey + 2, 0x909090, false) }
        }
        if (list.size() == 0) cy += textRowH
        positions[path] = cy0 + scroll
        for (i in 0 until list.size()) {
            positions["$path/$i/"] = cy + scroll
            val item = list[i]
            val o = item as? JsonObject
            // Filtered out (the selected row always shows).
            if (!shownRow(i)) continue
            val rowErrs = errors.filter { e -> errorHits[e]?.any { it.startsWith("$path/$i/") } == true }
            if (i == sel) {
                if (reveal == path) {
                    // Bring the row (and the start of its fields) into view.
                    reveal = null
                    val top = cy + scroll
                    val want = top + 22 + 20 - (y + h)
                    revealTo = when {
                        cy < contentTop -> top - contentTop - 2
                        cy + 42 > y + h -> want.coerceAtMost(top - contentTop - 2)
                        else -> null
                    }
                }
                if (visible(cy)) {
                    val ry = cy
                    backDraws += { g, _, _ -> g.fill(x0, ry, x0 + width, ry + 20, 0x30FFFFFF) }
                    draw { g, _, _ ->
                        g.drawString(font, if (rowErrs.isEmpty()) "${i + 1}" else "!", x0 + 2, ry + 6, if (rowErrs.isEmpty()) 0xFFFFFF else 0xFF6060, false)
                    }
                    if (o == null) {
                        // Not an object: as JSON in place.
                        val b = EditBox(font, x0 + NUM_COL, cy + 1, (width - NUM_COL).coerceAtMost(480), 18, Component.literal(key))
                        b.setMaxLength(20000)
                        b.value = item.toString()
                        b.setResponder { t ->
                            try {
                                list.set(i, strict(t))
                                b.setTextColor(0xE0E0E0)
                                changed()
                            } catch (e: Exception) {
                                b.setTextColor(0xFF6060)
                            }
                        }
                        add(b, "$path/$i")
                    } else {
                        var cx = x0 + NUM_COL
                        for ((s, cw) in cols) {
                            val spec = if (primitiveOk(s, o.get(s.key))) s else FieldSpec(s.key, FieldKind.Json)
                            if (spec.kind == FieldKind.Json && cw >= 60) {
                                add(editor(o, spec, cx, cy, cw - 24), "$path/$i/${s.key}")
                                add(jsonButton("$path/$i", s.key, cx + cw - 22, cy), null)
                            } else {
                                add(editor(o, spec, cx, cy, cw - 2), "$path/$i/${s.key}")
                            }
                            cx += cw
                        }
                    }
                }
                cy += 22
                if (o != null) {
                    // The fields without a column, and any the spec doesn't know.
                    val unknown = o.keySet().filter { k -> specs.none { it.key == k } }.map { generic(it, o.get(it)) }
                    val sub = rest + unknown
                    if (sub.isNotEmpty()) cy = fields(o, sub, x0 + NUM_COL, width - NUM_COL, cy, "$path/$i", unknown.map { it.key }.toSet()) + 2
                }
                // Errors on the row's column cells (the fields under it show their own).
                val colErrs = rowErrs.filter { e -> errorHits[e].orEmpty().none { h -> rest.any { h.startsWith("$path/$i/${it.key}") } } }
                cy += errorText(colErrs, x0 + NUM_COL, cy, width - NUM_COL)
            } else {
                if (visible(cy, textRowH)) {
                    val ry = cy
                    val texts = if (o == null) listOf(item.toString()) else cols.map { (s, _) -> cellText(o.get(s.key)) }
                    val more = o != null && (rest.any { o.has(it.key) } || o.keySet().any { k -> specs.none { it.key == k } })
                    val color = if (rowErrs.isEmpty()) 0xE0E0E0 else 0xFF6060
                    val ranged = anchor != null && i in lo..hi
                    backDraws += { g, mx, my ->
                        if (ranged) g.fill(x0, ry, x0 + width, ry + textRowH, 0x30FFFFFF)
                        if (mx >= x0 && mx < x0 + width && my >= ry && my < ry + textRowH) g.fill(x0, ry, x0 + width, ry + textRowH, 0x20FFFFFF)
                    }
                    draw { g, mx, my ->
                        val over = mx >= x0 && mx < x0 + width && my >= ry && my < ry + textRowH
                        g.drawString(font, if (rowErrs.isEmpty()) "${i + 1}" else "!", x0 + 2, ry + 2, if (rowErrs.isEmpty()) 0x909090 else 0xFF6060, false)
                        var cx = x0 + NUM_COL
                        if (o == null) {
                            g.drawString(font, font.plainSubstrByWidth(texts[0], width - NUM_COL - 4), cx + 2, ry + 2, color, false)
                        } else {
                            for ((j, col) in cols.withIndex()) {
                                val cw = col.second
                                val t = texts[j]
                                val clipped = font.plainSubstrByWidth(t, cw - 4)
                                g.drawString(font, clipped, cx + 2, ry + 2, color, false)
                                if (over && clipped.length < t.length && mx >= cx && mx < cx + cw) hoverText = t
                                cx += cw
                            }
                        }
                        if (more) g.drawString(font, "…", x0 + width - 8, ry + 2, 0x909090, false)
                    }
                    click(x0, ry, width, textRowH) { mx ->
                        // Select the row, with the cursor in the cell clicked.
                        var cx = x0 + NUM_COL
                        var focusKey = cols.firstOrNull()?.first?.key
                        for ((s, cw) in cols) {
                            if (mx >= cx && mx < cx + cw) focusKey = s.key
                            cx += cw
                        }
                        // Shift-click: a range from the row selected before.
                        if (net.minecraft.client.gui.screens.Screen.hasShiftDown() && sel >= 0 && filters[path].isNullOrBlank()) {
                            rangeAnchor[path] = anchor ?: sel
                        } else {
                            rangeAnchor.remove(path)
                        }
                        selected[path] = i
                        reveal = path
                        pendingFocus = if (o == null) "$path/$i" else "$path/$i/$focusKey"
                        rebuild()
                    }
                }
                cy += textRowH
            }
        }
        return cy + 4
    }

    /** A table's row actions, for its toolbar and its keys. */
    private data class TableOps(
        val add: () -> Unit,
        val duplicate: () -> Unit,
        val move: (Int) -> Unit,
        val remove: () -> Unit,
        val paste: (List<JsonElement>) -> Unit,
        val select: (Int, String?) -> Unit,
        /** The next row shown (the filter aside) from the selected one, in direction -1 or 1; -1 if none. */
        val step: (Int) -> Int,
        /** The selected rows (the range, or the one row). */
        val rows: () -> List<JsonElement> = { emptyList() },
        val selected: Int,
        val size: Int,
        val lastColumn: String?,
        /** The table's rows are plain values, not objects. */
        val plain: Boolean = false,
        val columns: Set<String> = emptySet(),
    )

    /** Each table's actions, by path, from the last build. */
    private val tableOps = HashMap<String, TableOps>()

    /** Each big table's filter text, by path. */
    private val filters = HashMap<String, String>()

    /** The object at [path] (`""` the root, `/slots/2` a row) in the form as it is now, or null if it's gone. */
    private fun objectAt(path: String): JsonObject? {
        var e: JsonElement = root
        for (seg in path.split('/').filter { it.isNotEmpty() }) {
            e = when {
                e is JsonObject -> e.get(seg) ?: return null
                e is JsonArray -> seg.toIntOrNull()?.takeIf { it in 0 until e.size() }?.let { e.get(it) } ?: return null
                else -> return null
            }
        }
        return e as? JsonObject
    }

    /**
     * … beside a JSON value: its own form in a popup when it has one ([FormSpecs.subFormOf]: a reward, a gate, a
     * selector...), else the value on several lines. Done looks the field up again by its path, since the form may have
     * reloaded while the popup was open (a resize, a save's reply).
     */
    private fun jsonButton(parent: String, key: String, bx: Int, by: Int): Button = small("…", bx, by) {
        val value = objectAt(parent)?.get(key)?.takeUnless { it.isJsonNull }
        val sub = FormSpecs.subFormOf(folder, key)
        val wrap = sub?.let { FormSpecs.wrapOf(it) }
        // The value as the sub-form's object: a list under its key, a gate's set id as {id}, nothing as {}.
        val start: JsonObject? = when {
            sub == null -> null
            wrap != null -> if (value == null || value.isJsonArray) JsonObject().apply { add(wrap, value ?: JsonArray()) } else null
            value == null -> JsonObject()
            value.isJsonObject -> value.asJsonObject.deepCopy()
            sub == "@gate" && value.isJsonPrimitive -> JsonObject().apply { add("id", value) }
            else -> null
        }
        val title = Component.literal(if (folder.startsWith("@")) "$key" else "${folder.removePrefix("@")} › $key")
        if (sub != null && start != null) {
            host.popup(
                ObjectPopup(font, title, sub, start) { result ->
                    val obj = objectAt(parent) ?: return@ObjectPopup
                    val out: JsonElement? = when {
                        wrap != null -> result.get(wrap)?.takeIf { it.isJsonArray && it.asJsonArray.size() > 0 }
                        // Just a set id: the short form.
                        sub == "@gate" && result.size() == 1 && result.get("id")?.isJsonPrimitive == true -> result.get("id")
                        // Left empty: nothing (an empty gate, selector or fill doesn't load). An empty drop_mark means
                        // "everywhere", so one that was there stays.
                        result.size() == 0 && (value == null || sub != "@drop_mark") -> null
                        else -> result
                    }
                    if (out == null) obj.remove(key) else obj.add(key, out)
                    changed()
                    rebuild()
                },
            )
            return@small
        }
        host.popup(
            JsonPopup(font, Component.literal(key), value?.let { GSON.toJson(it) } ?: "") { v ->
                val obj = objectAt(parent) ?: return@JsonPopup
                if (v == null) obj.remove(key) else obj.add(key, v)
                changed()
                rebuild()
            },
        )
    }.also {
        val sub = FormSpecs.subFormOf(folder, key)
        it.setTooltip(
            Tooltip.create(
                Component.translatable(
                    if (sub !=
                        null
                    ) {
                        "screen.cobbleboosters.editor.form.sub_popup"
                    } else {
                        "screen.cobbleboosters.editor.form.json_popup"
                    }
                )
            )
        )
    }

    /**
     * Rows from pasted text: a JSON array (or one object), else a line each, put in the first column (a number when
     * that column is one). In a list of plain values, lines are values. The table is looked up when Done is pressed.
     */
    private fun pasteInto(path: String, firstCol: FieldSpec?) {
        host.popup(
            PastePopup(font, Component.translatable("screen.cobbleboosters.editor.form.paste_title", path.substringAfterLast('/'))) { text ->
                val ops = tableOps[path] ?: return@PastePopup
                val parsed = try {
                    JsonParser.parseString(text).takeIf { it.isJsonArray || it.isJsonObject }
                } catch (e: Exception) {
                    null
                }
                fun value(line: String): JsonElement = when (firstCol?.kind) {
                    FieldKind.Number, FieldKind.Int, FieldKind.Scalar -> finite(line)?.let { number(line, it) } ?: JsonPrimitive(line)
                    else -> JsonPrimitive(line)
                }
                val rows: List<JsonElement> = when {
                    parsed is JsonArray -> parsed.toList()
                    parsed is JsonObject -> listOf(parsed)
                    ops.plain -> text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { scalar(it) }
                    else -> text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
                        JsonObject().also { o -> if (firstCol != null) o.add(firstCol.key, value(line)) }
                    }
                }
                if (rows.isNotEmpty()) ops.paste(rows)
            },
        )
    }

    /**
     * Keys in a table row's box: Up and Down move the selection (same column), Alt+Up and Alt+Down move the row,
     * Ctrl+D copies it, Enter in the last column adds a row below. True if it took the key.
     */
    fun key(keyCode: Int, modifiers: Int): Boolean {
        if (!shown) return false
        val focused = host.focused() as? AbstractWidget ?: return false
        val path = paths[focused] ?: return false
        val m = ROW_CELL.matchEntire(path) ?: return false
        val ops = tableOps[m.groupValues[1]] ?: return false
        val row = m.groupValues[2].toInt()
        val col = m.groupValues[3].ifEmpty { null }
        val alt = modifiers and 4 != 0
        val ctrl = modifiers and 2 != 0
        if (row != ops.selected) return false
        val table = m.groupValues[1]
        val cursor = (focused as? EditBox)?.cursorPosition ?: -1

        // The cursor follows the row to where it goes (a move or copy renumbers it).
        fun followTo(newRow: Int) {
            pendingFocus = if (col == null) "$table/$newRow" else "$table/$newRow/$col"
            pendingCursor = cursor
        }
        // Up and Down keep the column when it is one; from a field under the row, the first column.
        val keepCol = col?.takeIf { it in ops.columns }
        val shift = modifiers and 1 != 0
        val ranged = rangeAnchor[table]?.takeIf { it != row && it in 0 until ops.size }
        // Up and Down with Shift grow or shrink a range; without, they leave it.
        // (Only when there is a row to go to: at the edge nothing is built again, so nothing may change.)
        if ((keyCode == 265 || keyCode == 264) && !alt && !ctrl && ops.step(if (keyCode == 265) -1 else 1) >= 0) {
            if (shift && filters[table].isNullOrBlank()) rangeAnchor[table] = ranged ?: row else rangeAnchor.remove(table)
        }
        // Ctrl+Shift+C: the selected rows as JSON, to paste elsewhere (⎘ takes a JSON list).
        if (keyCode == 67 && ctrl && shift && !alt) {
            val rows = ops.rows()
            if (rows.isNotEmpty()) Minecraft.getInstance().keyboardHandler.clipboard = GSON.toJson(JsonArray().also { a -> rows.forEach(a::add) })
            return true
        }
        if ((keyCode == 265 || keyCode == 264) && alt && ranged != null) {
            // A range moves as a block; the cursor goes with its row.
            val d = if (keyCode == 265) -1 else 1
            val lo = minOf(ranged, row)
            val hi = maxOf(ranged, row)
            if ((d < 0 && lo > 0) || (d > 0 && hi < ops.size - 1)) {
                followTo(row + d)
                ops.move(d)
            }
            return true
        }
        val noSuggestions = suggestionBox()?.let { matches(it).isEmpty() } ?: true
        when {
            keyCode == 265 && alt -> ops.step(-1).takeIf { it >= 0 }?.let {
                followTo(it)
                ops.move(-1)
            }
            keyCode == 264 && alt -> ops.step(1).takeIf { it >= 0 }?.let {
                followTo(it)
                ops.move(1)
            }
            keyCode == 265 && !ctrl -> ops.step(-1).takeIf { it >= 0 }?.let { ops.select(it, keepCol) }
            keyCode == 264 && !ctrl -> ops.step(1).takeIf { it >= 0 }?.let { ops.select(it, keepCol) }
            keyCode == 68 && ctrl && !alt -> {
                // After the range, at the same place in the copy.
                val lo = ranged?.let { minOf(it, row) } ?: row
                val hi = ranged?.let { maxOf(it, row) } ?: row
                followTo(hi + 1 + (row - lo))
                ops.duplicate()
            }
            (keyCode == 257 || keyCode == 335) && focused is EditBox && (col == ops.lastColumn || col == null) && noSuggestions && !ops.plain -> ops.add()
            else -> return false
        }
        return true
    }

    // ---- errors ---------------------------------------------------------------------------------------------------

    private var hitsFor: Pair<List<String>, String>? = null

    /** [findHits], again only when the errors or the entry changed. */
    private fun hits(): Map<String, Set<String>> {
        val key = errors to text()
        if (hitsFor != key) {
            errorHits = findHits()
            hitsFor = key
        }
        return errorHits
    }

    /**
     * For each error, the paths of the fields whose value it names: id fields (by the spec), id-number keys, and any
     * value with a namespace (`mypack:thing`). Common words in text fields don't count.
     */
    private fun findHits(): Map<String, Set<String>> {
        if (errors.isEmpty()) return emptyMap()
        val values = mutableListOf<Pair<String, String>>()
        fun prims(v: JsonElement, path: String, all: Boolean) {
            when {
                v.isJsonPrimitive -> if (all || ':' in v.asString) values += path to v.asString
                v.isJsonArray -> v.asJsonArray.forEach { if (it.isJsonPrimitive) prims(it, path, all) }
            }
        }
        fun walk(o: JsonObject, specs: List<FieldSpec>, path: String) {
            for ((k, v) in o.entrySet()) {
                val here = "$path/$k"
                when (val kind = specs.firstOrNull { it.key == k }?.kind) {
                    is FieldKind.Id, is FieldKind.Ids -> prims(v, here, true)
                    is FieldKind.IdNumbers -> if (v.isJsonObject) v.asJsonObject.keySet().forEach { values += here to it }
                    is FieldKind.Objects -> if (v.isJsonArray) {
                        v.asJsonArray.forEachIndexed { i, item -> if (item.isJsonObject) walk(item.asJsonObject, kind.fields, "$here/$i") }
                    }
                    else -> prims(v, here, false)
                }
            }
        }
        walk(root, FormSpecs.of(folder), "")
        val ids = values.filter { (_, v) -> v.length >= 3 }
        val topKeys = FormSpecs.of(folder).map { it.key }
        return errors.associateWith { full ->
            val rows = located(full)
            // Inside the row the error names, when it names one (slot 7 and slot 41 may hold the same species).
            val all = valueHits(full, ids)
            // A load error's row number is about the saved copy: if no match lies in that row, keep them all.
            val values = all.filter { v -> rows.isEmpty() || rows.any { v.startsWith(it) } }.toSet().ifEmpty { all }
            val keys = if (rows.isEmpty() && values.isEmpty()) topKeys.filter { "\"$it\"" in full }.map { "/$it" } else emptyList()
            rows + values + keys
        }
    }

    /**
     * Rows an error points at by position: `slot 3:`, `effect 2:`, `entry 4:` (1-based, as the server writes them), and
     * a set's `level <id>` or `level 2 has`. Paths end in `/`: the row, not a field in it.
     */
    private fun located(e: String): Set<String> {
        val out = mutableSetOf<String>()
        for (m in LOCATOR.findAll(e)) {
            val key = TABLE_OF[m.groupValues[1]] ?: continue
            val n = m.groupValues[2].toInt() - 1
            if ((root.get(key) as? JsonArray)?.let { n in 0 until it.size() } == true) out += "/$key/$n/"
        }
        val levels = root.get("levels") as? JsonArray
        if (levels != null) {
            for (m in LEVEL.findAll(e)) {
                val token = m.groupValues[1]
                val byId = levels.indexOfFirst { (it as? JsonObject)?.get("id")?.takeIf { v -> v.isJsonPrimitive }?.asString == token }
                val i = if (byId >= 0) byId else token.toIntOrNull()?.minus(1)?.takeIf { it in 0 until levels.size() } ?: continue
                out += "/levels/$i/"
            }
        }
        return out
    }

    /** Fields whose value [full] names, whole (not the "<folder> <id>: " the server starts with: that's the file's own id). */
    private fun valueHits(full: String, ids: List<Pair<String, String>>): Set<String> {
        val e = full.replaceFirst(Regex("^\\S+ \\S+: "), "")
        return ids.filter { (_, v) -> valueRegex(v).containsMatchIn(e) }.map { it.first }.toSet()
    }

    /** Compiled once per value while the game runs (a big set has hundreds; each error is tested against all). */
    private fun valueRegex(v: String): Regex = VALUE_REGEX.getOrPut(v) {
        val name = v.substringAfter(':')
        Regex("(^|[^A-Za-z0-9_:/.])([a-z0-9_.-]+:)?" + Regex.escape(if (':' in v) v else name) + "($|[^A-Za-z0-9_/.]|\\.($|\\s))")
    }

    /**
     * The errors for the field at [path]: those naming its value; failing any value match, those naming a top-level
     * field's key (`missing "name"`).
     */
    private fun errorsFor(path: String, key: String): List<String> {
        if (errors.isEmpty()) return emptyList()
        val topLevel = path.count { it == '/' } == 1
        val word = Regex("(^|[\\s.:\\[\"])" + Regex.escape(key) + "($|[\\s.:\\]=\"])")
        return errors.filter { e ->
            val hits = errorHits[e].orEmpty()
            path in hits || (hits.isEmpty() && topLevel && word.containsMatchIn(e))
        }
    }

    // ---- editors --------------------------------------------------------------------------------------------------

    /** A finite number, or null. */
    private fun finite(t: String): Double? = t.toDoubleOrNull()?.takeIf { it.isFinite() && t.none { c -> c.isLetter() && c != 'e' && c != 'E' } }

    /** [t] as a JSON value: a number, else any JSON, else plain text. */
    private fun scalar(t: String): JsonElement = finite(t)?.let { number(t, it) } ?: try {
        JsonParser.parseString(t).takeUnless { it.isJsonNull && t != "null" } ?: JsonPrimitive(t)
    } catch (e: Exception) {
        JsonPrimitive(t)
    }

    private fun shown(value: JsonElement?, kind: FieldKind): String = when {
        value == null || value.isJsonNull -> if (kind == FieldKind.Json && value != null) "null" else ""
        kind is FieldKind.Ids && value.isJsonArray -> value.asJsonArray.joinToString(", ") { if (it.isJsonPrimitive) it.asString else it.toString() }
        kind == FieldKind.Json -> value.toString()
        value.isJsonPrimitive -> value.asString
        else -> value.toString()
    }

    private fun box(obj: JsonObject, key: String, kind: FieldKind, bx: Int, by: Int, bw: Int): EditBox {
        val box = EditBox(font, bx, by + 1, bw, 18, Component.literal(key))
        box.setMaxLength(20000)
        box.value = shown(obj.get(key), kind)
        box.moveCursorToStart(false)
        when (kind) {
            is FieldKind.Id -> idBoxes[box] = kind.source to false
            is FieldKind.Ids -> idBoxes[box] = kind.source to true
            else -> {}
        }
        box.setResponder { text ->
            val t = text.trim()
            var ok = true
            if (t.isEmpty()) {
                obj.remove(key)
            } else {
                when (kind) {
                    FieldKind.Number -> finite(t)?.let { obj.add(key, number(t, it)) } ?: run { ok = false }
                    FieldKind.Int -> t.toLongOrNull()?.let { obj.addProperty(key, it) } ?: run { ok = false }
                    FieldKind.Scalar -> obj.add(key, scalar(t))
                    FieldKind.Json -> try {
                        obj.add(key, strict(t))
                    } catch (e: Exception) {
                        ok = false
                    }
                    is FieldKind.Ids -> {
                        val ids = t.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                        if (kind.single && ids.size == 1) obj.addProperty(key, ids[0]) else obj.add(key, JsonArray().also { a -> ids.forEach(a::add) })
                    }
                    else -> obj.addProperty(key, text)
                }
            }
            box.setTextColor(if (ok) 0xE0E0E0 else 0xFF6060)
            if (ok) changed()
        }
        return box
    }

    /** JSON from typed text; text that only parses as nothing (a comment, say) is refused unless it says `null`. */
    private fun strict(t: String): JsonElement {
        val e = JsonParser.parseString(t)
        if (e.isJsonNull && t.trim() != "null") throw IllegalArgumentException("not JSON")
        return e
    }

    /** A whole number stays one (no ".0" in the file). */
    private fun number(text: String, v: Double): JsonPrimitive = text.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(v)

    private fun cycle(obj: JsonObject, key: String, options: List<String>, bx: Int, by: Int, bw: Int, bool: Boolean): Button {
        val now = obj.get(key)?.takeIf { it.isJsonPrimitive }
        val nowText = now?.asString
        // Unset, the options, and a value already there that isn't one of them (kept as it was, number or text).
        val values = listOf<String?>(null) + options + listOfNotNull(nowText?.takeIf { it !in options })
        var i = values.indexOf(nowText).coerceAtLeast(0)
        fun text(v: String?) = Component.literal(v ?: "—")
        return Button.builder(text(values[i])) { b ->
            i = (i + 1) % values.size
            val v = values[i]
            when {
                v == null -> obj.remove(key)
                v == nowText && v !in options -> obj.add(key, now)
                bool -> obj.addProperty(key, v == "true")
                else -> obj.addProperty(key, v)
            }
            b.message = text(v)
            changed()
        }.bounds(bx, by, bw, 20).build()
    }

    private fun small(text: String, bx: Int, by: Int, action: () -> Unit): Button =
        Button.builder(Component.literal(text)) { action() }.bounds(bx, by, 20, 20).build()

    /** Lines of text (description, flavor): a box each with ✕, and + at the end of the last one. */
    private fun lines(obj: JsonObject, key: String, bx: Int, cy0: Int, bw: Int, path: String): Int {
        var cy = cy0
        val value = obj.get(key)
        val list = when {
            value == null || value.isJsonNull -> mutableListOf()
            value.isJsonArray -> value.asJsonArray.map { if (it.isJsonPrimitive) it.asString else it.toString() }.toMutableList()
            else -> mutableListOf(value.asString)
        }
        fun write() {
            if (list.isEmpty()) obj.remove(key) else obj.add(key, JsonArray().also { a -> list.forEach(a::add) })
            changed()
        }
        fun plus(px: Int, py: Int) = small("+", px, py) {
            list += ""
            write()
            pendingFocus = "$path/${list.size - 1}"
            rebuild()
        }.also { it.setTooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.form.add_line"))) }
        if (list.isEmpty()) {
            if (visible(cy)) add(plus(bx, cy), null)
            return cy + rowH
        }
        for (i in list.indices) {
            if (visible(cy)) {
                val box = EditBox(font, bx, cy + 1, bw - 46, 18, Component.literal(key))
                box.setMaxLength(2000)
                box.value = list[i]
                box.moveCursorToStart(false)
                box.setResponder {
                    list[i] = it
                    write()
                }
                add(box, "$path/$i")
                add(
                    small("✕", bx + bw - 44, cy) {
                        list.removeAt(i)
                        write()
                        rebuild()
                    },
                    null,
                )
                if (i == list.size - 1) add(plus(bx + bw - 22, cy), null)
            }
            cy += rowH
        }
        return cy
    }

    /** An object of id to number (`{ "rare": 3 }`) as rows of two boxes, + to add one. */
    private fun idNumbers(obj: JsonObject, key: String, source: String, bx: Int, cy0: Int, bw: Int, path: String): Int {
        var cy = cy0
        val value = obj.get(key)?.takeIf { it.isJsonObject }?.asJsonObject
        if (obj.has(key) && value == null) {
            // Not an object (a single id, say): edit it as JSON.
            if (visible(cy)) add(box(obj, key, FieldKind.Json, bx, cy, bw), path)
            return cy + rowH
        }
        // The rows as last shown, if they still match the file (they may hold a row with no id yet).
        val fromFile = value?.entrySet()?.map { Row(it.key, it.value) }.orEmpty()
        val cached = rowCache[path]?.takeIf { c ->
            val named = c.filter { it.key.isNotBlank() }
            named.size == fromFile.size && named.zip(fromFile).all { (a, b) -> a.key == b.key && a.value == b.value }
        }
        val rows = cached ?: fromFile.toMutableList()
        rowCache[path] = rows
        fun write() {
            val o = JsonObject()
            for (r in rows) if (r.key.isNotBlank()) o.add(r.key.trim(), r.value)
            if (o.size() == 0) obj.remove(key) else obj.add(key, o)
            changed()
        }
        fun plus(px: Int, py: Int) = small("+", px, py) {
            rows += Row("", JsonPrimitive(1))
            pendingFocus = "$path/${rows.size - 1}/k"
            rebuild()
        }.also { it.setTooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.form.add_row"))) }
        if (rows.isEmpty()) {
            if (visible(cy)) add(plus(bx, cy), null)
            return cy + rowH
        }
        val idW = (bw - 46) * 2 / 3
        for ((i, row) in rows.withIndex()) {
            if (visible(cy)) {
                val idBox = EditBox(font, bx, cy + 1, idW - 2, 18, Component.literal(key))
                idBox.setMaxLength(200)
                idBox.value = row.key
                idBox.moveCursorToStart(false)
                idBox.setResponder {
                    row.key = it
                    write()
                }
                idBoxes[idBox] = source to false
                val numBox = EditBox(font, bx + idW, cy + 1, bw - idW - 46, 18, Component.literal(key))
                numBox.setMaxLength(2000)
                numBox.value = if (row.value.isJsonPrimitive) row.value.asString else row.value.toString()
                numBox.moveCursorToStart(false)
                numBox.setResponder {
                    // A number, or any JSON (a [min, max] range); only this row changes.
                    row.value = scalar(it.trim())
                    numBox.setTextColor(if (row.value.isJsonPrimitive && row.value.asJsonPrimitive.isString) 0xFF6060 else 0xE0E0E0)
                    write()
                }
                add(idBox, "$path/$i/k")
                add(numBox, "$path/$i/v")
                add(
                    small("✕", bx + bw - 44, cy) {
                        rows.remove(row)
                        write()
                        rebuild()
                    },
                    null,
                )
                if (i == rows.size - 1) add(plus(bx + bw - 22, cy), null)
            }
            cy += rowH
        }
        return cy
    }

    // ---- input and drawing ----------------------------------------------------------------------------------------

    /** Errors that point at something in the form. */
    fun jumpable(error: String): Boolean = hits()[error].orEmpty().isNotEmpty()

    /** The error last jumped to (Next goes on from it). */
    private var lastJump: String? = null

    /** Jumps to the next error that points at a field or row, in order, wrapping; false if none does. */
    fun next(): Boolean {
        val list = errors.filter { jumpable(it) }
        if (list.isEmpty()) return false
        val after = lastJump?.let { errors.indexOf(it) } ?: -1
        // The first jumpable error after the last one (by place in the full list, so a fixed one isn't skipped over).
        val nextErr = list.firstOrNull { errors.indexOf(it) > after } ?: list.first()
        return jump(nextErr)
    }

    /**
     * Shows the field or row [error] is about: its page, its table row selected, scrolled into view, the cursor in its
     * box. False if it names nothing here.
     */
    fun jump(error: String): Boolean {
        lastJump = error
        // Going to an error's row is a selection of its own, not the end of a range.
        rangeAnchor.clear()
        val hit = hits()[error].orEmpty()
        // A field if one is named, else the row.
        val rowHits = hit.filter { it.endsWith("/") }
        // A field in the row named, else the row, else any field named.
        val inRow = hit.filter { h -> !h.endsWith("/") && (rowHits.isEmpty() || rowHits.any { h.startsWith(it) }) }
        val target = inRow.minByOrNull { it.length } ?: rowHits.firstOrNull() ?: hit.firstOrNull() ?: return false
        val segs = target.trim('/').split('/')
        val pages = FormSpecs.of(folder).filter { (it.kind as? FieldKind.Objects)?.page == true }.map { it.key }
        if (segs[0] in pages) PAGES[folder] = segs[0] else PAGES.remove(folder)
        val row = segs.getOrNull(1)?.toIntOrNull()?.takeIf { root.get(segs[0]) is JsonArray }
        scroll = 0
        if (row != null) {
            // Select the row; the build brings it into view.
            selected["/${segs[0]}"] = row
            reveal = "/${segs[0]}"
            pendingFocus = if (target.endsWith("/")) "/${segs[0]}/$row/" else target
        } else {
            rebuild()
            positions[target]?.let { scroll = (it - contentTop - 20).coerceAtLeast(0) }
            pendingFocus = target
        }
        pendingCursor = -1
        rebuild()
        if (row != null && !target.endsWith("/")) {
            // A field under the row (not a column): bring it into view too.
            positions[target]?.let { at ->
                if (at - scroll < contentTop || at - scroll + 20 > y + h) {
                    scroll = (at - contentTop - 20).coerceAtLeast(0)
                    pendingFocus = target
                    pendingCursor = -1
                    rebuild()
                }
            }
        }
        if (target.endsWith("/") && row != null) {
            // The row's first box.
            paths.entries.filter { it.value.startsWith(target) }.minByOrNull { it.key.x }?.key?.let { w ->
                host.focus(w)
                focusTarget = w
            }
        }
        return true
    }

    /** Opens [key]'s page (null: General). */
    fun page(key: String?) {
        if (key == null) PAGES.remove(folder) else PAGES[folder] = key
        scroll = 0
        rebuild()
    }

    /** Selects row [index] of the table at [path] (`/effects`, `/slots`). */
    fun select(path: String, index: Int) {
        rangeAnchor.remove(path)
        selected[path] = index
        rebuild()
    }

    fun contains(mx: Double, my: Double) = shown && mx >= x && mx < x + w && my >= y && my < y + h

    /** A click on something drawn (a table row, a page tab); true if it took it. */
    fun click(mx: Double, my: Double): Boolean {
        if (!shown) return false
        for ((r, action) in clicks.toList()) {
            if (mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + r[3]) {
                action(mx)
                return true
            }
        }
        return false
    }

    fun scroll(rows: Int) {
        val max = (contentHeight - (y + h - contentTop)).coerceAtLeast(0)
        val next = (scroll - rows * rowH).coerceIn(0, max)
        if (next != scroll) {
            scroll = next
            rebuild()
        }
    }

    /** Labels, table rows, error text and the scroll bar; the panel's background is drawn under the widgets. */
    fun render(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (!shown) return
        hoverText = null
        for (d in draws) d(g, mouseX, mouseY)
        val view = y + h - contentTop
        if (contentHeight > view) {
            val barH = (view * view / contentHeight).coerceAtLeast(10)
            val barY = contentTop + (view - barH) * scroll / (contentHeight - view).coerceAtLeast(1)
            g.fill(x + w - 2, barY, x + w, barY + barH, 0x80FFFFFF.toInt())
        }
        hoverText?.let { g.renderTooltip(font, Component.literal(it), mouseX, mouseY) }
    }

    // ---- suggestions ---------------------------------------------------------------------------------------------

    private fun suggestionBox(): EditBox? {
        val box = (host.focused() as? EditBox)?.takeIf { it in idBoxes && it.visible && it in widgets } ?: return null
        popupClosed?.let { (b, text) -> if (b === box && text == box.value) return null }
        return box
    }

    private fun token(box: EditBox): String {
        val multi = idBoxes[box]?.second == true
        return (if (multi) box.value.substringAfterLast(',') else box.value).trim().lowercase()
    }

    /** Ids for what's typed so far; nothing for an empty box or an id already complete. */
    private fun matches(box: EditBox): List<String> {
        val source = idBoxes[box]?.first ?: return emptyList()
        val token = token(box)
        if (token.isEmpty()) return emptyList()
        val all = Suggestions.of(source)
        if (all.any { it == token || it.substringAfter(':') == token }) return emptyList()
        val starts = all.filter { it.startsWith(token) || it.substringAfter(':').startsWith(token) }
        val rest = all.filter { token in it && it !in starts }
        return (starts + rest).take(8)
    }

    /** The popup's width: the box's, at least wide enough for ids in a narrow table cell. */
    private fun popupW(box: EditBox) = box.width.coerceAtLeast(140).coerceAtMost(w)

    /** The popup's left edge: the box's, moved left so it stays inside the panel. */
    private fun popupX(box: EditBox) = minOf(box.x, x + w - popupW(box))

    /** Where the popup goes: under the box, or above it when it would run past the panel. */
    private fun popupTop(box: EditBox, count: Int): Int {
        val below = box.y + box.height
        return if (below + count * 10 + 2 > y + h) box.y - count * 10 - 2 else below
    }

    private fun pick(box: EditBox, id: String) {
        val multi = idBoxes[box]?.second == true
        box.value = if (multi && ',' in box.value) box.value.substringBeforeLast(',') + ", " + id else id
        box.moveCursorToEnd(false)
    }

    fun renderSuggestions(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val box = suggestionBox() ?: return
        val list = matches(box)
        if (list.isEmpty()) return
        val top = popupTop(box, list.size)
        val pw = popupW(box)
        val px = popupX(box)
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 400f)
        g.fill(px, top, px + pw, top + list.size * 10 + 2, 0xF0101010.toInt())
        for ((i, id) in list.withIndex()) {
            val ry = top + 1 + i * 10
            val over = mouseX >= px && mouseX < px + pw && mouseY >= ry && mouseY < ry + 10
            g.drawString(
                font,
                font.plainSubstrByWidth(id, pw - 4),
                px + 2,
                ry + 1,
                if (over) {
                    0xFFFF80
                } else if (i == 0) {
                    0xFFFFFF
                } else {
                    0xC0C0C0
                },
                false
            )
        }
        g.pose().popPose()
    }

    /** A click on a suggestion; true if it took one. */
    fun clickSuggestion(mx: Double, my: Double): Boolean {
        val box = suggestionBox() ?: return false
        val list = matches(box)
        if (list.isEmpty()) return false
        val top = popupTop(box, list.size) + 1
        val px = popupX(box)
        if (mx < px || mx >= px + popupW(box) || my < top || my >= top + list.size * 10) return false
        list.getOrNull(((my - top) / 10).toInt())?.let { pick(box, it) }
        return true
    }

    /** Tab takes the first suggestion. */
    fun tab(): Boolean {
        val box = suggestionBox() ?: return false
        val first = matches(box).firstOrNull() ?: return false
        pick(box, first)
        return true
    }

    /** Escape closes an open popup (true), instead of the screen. */
    fun escape(): Boolean {
        val box = suggestionBox() ?: return false
        if (matches(box).isEmpty()) return false
        popupClosed = box to box.value
        return true
    }

    companion object {
        val GSON = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create()!!

        /** The `#` column. */
        private const val NUM_COL = 24

        /** A table row's box: the table, the row, and the column (none for a non-object row). */
        private val ROW_CELL = Regex("(/[^/]+(?:/\\d+/[^/]+)?)/(\\d+)(?:/([^/]+))?")

        /** `slot 3:`, `effect 2:`, `entry 4:` in an error, and the table each names. */
        private val LOCATOR = Regex("\\b(slot|effect|entry) (\\d+):")
        private val TABLE_OF = mapOf("slot" to "slots", "effect" to "effects", "entry" to "entries")

        /** `level <id>` (a set level, by id or number). */
        private val LEVEL = Regex("\\blevel ([A-Za-z0-9_.-]+)")

        private val VALUE_REGEX = object : LinkedHashMap<String, Regex>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Regex>?) = size > 4000
        }

        /** Groups opened or closed by hand, by `<folder>/<group>`, while the game runs. */
        private val GROUPS_OPEN = HashMap<String, Boolean>()

        /** The page last used, per folder, while the game runs (null: General). */
        private val PAGES = HashMap<String, String>()
    }
}
