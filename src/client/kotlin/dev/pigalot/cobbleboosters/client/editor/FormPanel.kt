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
        else -> server[source].orEmpty()
    }
}

/**
 * The data editor's form: the open entry's JSON as fields ([FormSpecs]), edited in place in [root]. Fields the spec
 * doesn't know are shown after the known ones, typed by their value, so a file round-trips unchanged. Only rows inside
 * the panel get widgets; scrolling or a change of shape (rows added, removed, moved) builds them again.
 */
class FormPanel(private val host: Host) {
    interface Host {
        val font: Font
        fun add(widget: AbstractWidget)
        fun remove(widget: AbstractWidget)
        fun focused(): GuiEventListener?
        fun changed()
    }

    var x = 0
    var y = 0
    var w = 0
    var h = 0
    var folder = ""
    var root = JsonObject()
        private set

    /** Load errors and refusals for the open entry; each is shown at the fields it names. */
    var errors: List<String> = emptyList()
    private var scroll = 0
    private var contentHeight = 0
    private val widgets = mutableListOf<AbstractWidget>()
    private val labels = mutableListOf<Label>()
    private val idBoxes = HashMap<EditBox, Pair<String, Boolean>>()
    private var newKey: EditBox? = null
    private var shown = false

    private class Label(val text: String, val x: Int, val y: Int, val errors: List<String>, val dim: Boolean)

    private val font get() = host.font
    private val rowH = 22
    private val labelW get() = (w / 3).coerceIn(70, 120)

    /** Loads [json]; [keepScroll] for a new copy of the same entry (after a save), so the form stays where it was. */
    fun load(json: String, keepScroll: Boolean = false) {
        root = try {
            JsonParser.parseString(json).takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        } catch (e: Exception) {
            JsonObject()
        }
        if (!keepScroll) scroll = 0
    }

    fun text(): String = GSON.toJson(root)

    /** Shows or hides the form; hidden, it has no widgets. */
    fun show(on: Boolean) {
        shown = on
        rebuild()
    }

    /** Forgets widgets the screen already removed (a resize clears them all). */
    fun forget() {
        widgets.clear()
        idBoxes.clear()
        labels.clear()
    }

    fun rebuild() {
        widgets.forEach(host::remove)
        forget()
        if (!shown) return
        var cy = y + 2 - scroll
        for (spec in FormSpecs.of(folder)) cy = field(root, spec, x + 2, cy)
        val extra = root.keySet().filter { k -> FormSpecs.of(folder).none { it.key == k } }
        for (k in extra) cy = field(root, generic(k, root.get(k)), x + 2, cy, dim = true)
        // A new field by name.
        if (visible(cy)) {
            val box = EditBox(font, x + 2, cy + 1, labelW - 4, 18, Component.literal("field"))
            box.setHint(Component.translatable("screen.cobbleboosters.editor.form.new_field"))
            newKey = box
            add(box)
            add(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.form.add_field")) {
                    val k = box.value.trim()
                    if (k.isNotEmpty() && !root.has(k)) {
                        root.addProperty(k, "")
                        host.changed()
                        rebuild()
                    }
                }.bounds(x + labelW, cy, 80, 20).build(),
            )
        }
        cy += rowH
        contentHeight = cy + scroll - y
        val max = (contentHeight - h).coerceAtLeast(0)
        if (scroll > max) {
            scroll = max
            rebuild()
        }
    }

    private fun visible(rowY: Int) = rowY >= y && rowY + 20 <= y + h

    private fun add(widget: AbstractWidget) {
        widgets += widget
        host.add(widget)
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

    private fun errorsFor(key: String, value: JsonElement?): List<String> {
        val word = Regex("(^|[\\s.:\\[])" + Regex.escape(key) + "($|[\\s.:\\]=])")
        val values = strings(value).filter { it.length >= 3 }
        return errors.filter { e -> word.containsMatchIn(e) || values.any { v -> e.contains(v) || e.contains("cobbleboosters:$v") } }
    }

    private fun strings(value: JsonElement?): List<String> = when {
        value == null || value.isJsonNull -> emptyList()
        value.isJsonPrimitive -> listOf(value.asString)
        value.isJsonArray -> value.asJsonArray.flatMap { if (it.isJsonPrimitive) listOf(it.asString) else emptyList() }
        else -> emptyList()
    }

    private fun label(text: String, lx: Int, ly: Int, errors: List<String> = emptyList(), dim: Boolean = false) {
        if (visible(ly)) labels += Label(text, lx, ly + 6, errors, dim)
    }

    /** Lays out [spec] of [obj] from [cy]; returns the next row's y. */
    private fun field(obj: JsonObject, spec: FieldSpec, fx: Int, cy0: Int, dim: Boolean = false): Int {
        var cy = cy0
        val key = spec.key
        val value = obj.get(key)
        val ex = x + labelW + (fx - x - 2)
        val ew = (x + w - 4 - ex).coerceAtLeast(40)
        label(key, fx, cy, errorsFor(key, value), dim)
        when (val kind = spec.kind) {
            FieldKind.Text, FieldKind.Number, FieldKind.Int, FieldKind.Json, is FieldKind.Id, is FieldKind.Ids -> {
                if (visible(cy)) add(box(obj, key, kind, ex, cy, ew))
                cy += rowH
            }
            FieldKind.Bool -> {
                if (visible(cy)) add(cycle(obj, key, listOf("true", "false"), ex, cy, ew, bool = true))
                cy += rowH
            }
            is FieldKind.Choice -> {
                if (visible(cy)) add(cycle(obj, key, kind.options, ex, cy, ew, bool = false))
                cy += rowH
            }
            FieldKind.Lines -> cy = lines(obj, key, ex, cy, ew)
            is FieldKind.IdNumbers -> cy = idNumbers(obj, key, kind.source, ex, cy, ew)
            is FieldKind.Objects -> cy = objects(obj, key, kind.fields, fx, cy, ew)
        }
        return cy
    }

    private fun box(obj: JsonObject, key: String, kind: FieldKind, bx: Int, by: Int, bw: Int): EditBox {
        val value = obj.get(key)
        val box = EditBox(font, bx, by + 1, bw, 18, Component.literal(key))
        box.setMaxLength(20000)
        box.value = when {
            value == null || value.isJsonNull -> ""
            kind is FieldKind.Ids && value.isJsonArray -> value.asJsonArray.joinToString(", ") { if (it.isJsonPrimitive) it.asString else it.toString() }
            kind == FieldKind.Json -> value.toString()
            value.isJsonPrimitive -> value.asString
            else -> value.toString()
        }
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
                    FieldKind.Number -> t.toDoubleOrNull()?.let { obj.add(key, number(t, it)) } ?: run { ok = false }
                    FieldKind.Int -> t.toLongOrNull()?.let { obj.addProperty(key, it) } ?: run { ok = false }
                    FieldKind.Json -> try {
                        obj.add(key, JsonParser.parseString(t))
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
            if (ok) host.changed()
        }
        return box
    }

    /** A whole number stays one (no ".0" in the file). */
    private fun number(text: String, v: Double): JsonPrimitive = text.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(v)

    private fun cycle(obj: JsonObject, key: String, options: List<String>, bx: Int, by: Int, bw: Int, bool: Boolean): Button {
        val now = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asString
        // Unset, the options, and a value already there that isn't one of them.
        val values = listOf<String?>(null) + options + listOfNotNull(now?.takeIf { it !in options })
        var i = values.indexOf(now).coerceAtLeast(0)
        fun text(v: String?) = Component.literal(v ?: "—")
        return Button.builder(text(values[i])) { b ->
            i = (i + 1) % values.size
            val v = values[i]
            when {
                v == null -> obj.remove(key)
                bool -> obj.addProperty(key, v == "true")
                else -> obj.addProperty(key, v)
            }
            b.message = text(v)
            host.changed()
        }.bounds(bx, by, bw, 20).build()
    }

    private fun small(text: String, bx: Int, by: Int, action: () -> Unit): Button =
        Button.builder(Component.literal(text)) { action() }.bounds(bx, by, 20, 20).build()

    private fun lines(obj: JsonObject, key: String, bx: Int, cy0: Int, bw: Int): Int {
        var cy = cy0
        val value = obj.get(key)
        val list = when {
            value == null || value.isJsonNull -> mutableListOf()
            value.isJsonArray -> value.asJsonArray.map { if (it.isJsonPrimitive) it.asString else it.toString() }.toMutableList()
            else -> mutableListOf(value.asString)
        }
        fun write() {
            if (list.isEmpty()) obj.remove(key) else obj.add(key, JsonArray().also { a -> list.forEach(a::add) })
            host.changed()
        }
        for (i in list.indices) {
            if (visible(cy)) {
                val box = EditBox(font, bx, cy + 1, bw - 24, 18, Component.literal(key))
                box.setMaxLength(2000)
                box.value = list[i]
                box.moveCursorToStart(false)
                box.setResponder {
                    list[i] = it
                    write()
                }
                add(box)
                add(
                    small("✕", bx + bw - 20, cy) {
                        list.removeAt(i)
                        write()
                        rebuild()
                    },
                )
            }
            cy += rowH
        }
        if (visible(cy)) {
            add(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.form.add_line")) {
                    list += ""
                    write()
                    rebuild()
                }.bounds(bx, cy, 80, 20).build(),
            )
        }
        return cy + rowH
    }

    private fun idNumbers(obj: JsonObject, key: String, source: String, bx: Int, cy0: Int, bw: Int): Int {
        var cy = cy0
        val value = obj.get(key)?.takeIf { it.isJsonObject }?.asJsonObject
        if (obj.has(key) && value == null) {
            // Not an object (a single id, say): edit it as JSON.
            if (visible(cy)) add(box(obj, key, FieldKind.Json, bx, cy, bw))
            return cy + rowH
        }
        val rows = value?.entrySet()?.map { it.key to it.value.toString() }?.toMutableList() ?: mutableListOf()
        fun write() {
            val o = JsonObject()
            for ((k, v) in rows) {
                if (k.isBlank()) continue
                val t = v.trim()
                o.add(k.trim(), t.toDoubleOrNull()?.let { number(t, it) } ?: JsonPrimitive(t))
            }
            if (o.size() == 0) obj.remove(key) else obj.add(key, o)
            host.changed()
        }
        val idW = (bw - 24) * 2 / 3
        for (i in rows.indices) {
            if (visible(cy)) {
                val idBox = EditBox(font, bx, cy + 1, idW - 2, 18, Component.literal(key))
                idBox.setMaxLength(200)
                idBox.value = rows[i].first
                idBox.moveCursorToStart(false)
                idBox.setResponder {
                    rows[i] = it to rows[i].second
                    write()
                }
                idBoxes[idBox] = source to false
                val numBox = EditBox(font, bx + idW, cy + 1, bw - idW - 24, 18, Component.literal(key))
                numBox.value = rows[i].second
                numBox.setResponder {
                    numBox.setTextColor(if (it.trim().toDoubleOrNull() != null) 0xE0E0E0 else 0xFF6060)
                    rows[i] = rows[i].first to it
                    write()
                }
                add(idBox)
                add(numBox)
                add(
                    small("✕", bx + bw - 20, cy) {
                        rows.removeAt(i)
                        write()
                        rebuild()
                    },
                )
            }
            cy += rowH
        }
        if (visible(cy)) {
            add(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.form.add_row")) {
                    rows += "" to "1"
                    write()
                    rebuild()
                }.bounds(bx, cy, 80, 20).build(),
            )
        }
        return cy + rowH
    }

    private fun objects(obj: JsonObject, key: String, fields: List<FieldSpec>, fx: Int, cy0: Int, bw: Int): Int {
        var cy = cy0
        val value = obj.get(key)
        if (value != null && !value.isJsonArray) {
            if (visible(cy)) add(box(obj, key, FieldKind.Json, x + labelW + (fx - x - 2), cy, bw))
            return cy + rowH
        }
        val list = value?.asJsonArray ?: JsonArray()
        val ex = x + labelW + (fx - x - 2)
        if (visible(cy)) {
            add(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.form.add_item", list.size())) {
                    list.add(JsonObject())
                    obj.add(key, list)
                    host.changed()
                    rebuild()
                }.bounds(ex, cy, 120, 20).build(),
            )
        }
        cy += rowH
        for (i in 0 until list.size()) {
            val item = list[i]
            // The item's header: its number, and move and remove.
            label("#${i + 1}", fx + 10, cy)
            if (visible(cy)) {
                var bx = ex
                if (i > 0) {
                    add(small("↑", bx, cy) { swap(list, i, i - 1) })
                }
                bx += 22
                if (i < list.size() - 1) {
                    add(small("↓", bx, cy) { swap(list, i, i + 1) })
                }
                bx += 22
                add(
                    small("✕", bx, cy) {
                        list.remove(i)
                        if (list.isEmpty) obj.remove(key)
                        host.changed()
                        rebuild()
                    },
                )
            }
            cy += rowH
            if (item.isJsonObject) {
                val o = item.asJsonObject
                for (spec in fields) cy = field(o, spec, fx + 12, cy)
                for (k in o.keySet().filter { k -> fields.none { it.key == k } }) cy = field(o, generic(k, o.get(k)), fx + 12, cy, dim = true)
            } else {
                // Not an object: as JSON in place.
                if (visible(cy)) {
                    val box = EditBox(font, ex, cy + 1, bw, 18, Component.literal(key))
                    box.setMaxLength(20000)
                    box.value = item.toString()
                    box.setResponder { t ->
                        try {
                            list.set(i, JsonParser.parseString(t))
                            box.setTextColor(0xE0E0E0)
                            host.changed()
                        } catch (e: Exception) {
                            box.setTextColor(0xFF6060)
                        }
                    }
                    add(box)
                }
                cy += rowH
            }
        }
        return cy
    }

    private fun swap(list: JsonArray, a: Int, b: Int) {
        val t = list[a]
        list.set(a, list[b])
        list.set(b, t)
        host.changed()
        rebuild()
    }

    fun contains(mx: Double, my: Double) = shown && mx >= x && mx < x + w && my >= y && my < y + h

    fun scroll(rows: Int) {
        val max = (contentHeight - h).coerceAtLeast(0)
        val next = (scroll - rows * rowH).coerceIn(0, max)
        if (next != scroll) {
            scroll = next
            rebuild()
        }
    }

    fun render(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        if (!shown) return
        g.fill(x, y, x + w, y + h, 0x80000000.toInt())
        var hover: Label? = null
        for (l in labels) {
            val color = when {
                l.errors.isNotEmpty() -> 0xFF6060
                l.dim -> 0xA0A0A0
                else -> 0xFFFFFF
            }
            g.drawString(font, font.plainSubstrByWidth(l.text, labelW - 6), l.x, l.y, color, false)
            if (l.errors.isNotEmpty() && mouseX >= l.x && mouseX < l.x + labelW - 6 && mouseY >= l.y - 4 && mouseY < l.y + 12) hover = l
        }
        // Scroll bar.
        if (contentHeight > h) {
            val barH = (h * h / contentHeight).coerceAtLeast(10)
            val barY = y + (h - barH) * scroll / (contentHeight - h).coerceAtLeast(1)
            g.fill(x + w - 2, barY, x + w, barY + barH, 0x80FFFFFF.toInt())
        }
        hover?.let { l -> g.renderComponentTooltip(font, l.errors.map { Component.literal(it) }, mouseX, mouseY) }
    }

    // ---- suggestions ---------------------------------------------------------------------------------------------

    private fun suggestionBox(): EditBox? = (host.focused() as? EditBox)?.takeIf { it in idBoxes && it.visible }

    private fun matches(box: EditBox): List<String> {
        val (source, multi) = idBoxes[box] ?: return emptyList()
        val token = (if (multi) box.value.substringAfterLast(',') else box.value).trim().lowercase()
        val all = Suggestions.of(source)
        if (token.isNotEmpty() && all.any { it == token || it.substringAfter(':') == token }) return emptyList()
        val starts = all.filter { it.startsWith(token) || it.substringAfter(':').startsWith(token) }
        val rest = if (token.isEmpty()) emptyList() else all.filter { token in it && it !in starts }
        return (starts + rest).take(8)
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
        val top = box.y + box.height
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 400f)
        g.fill(box.x, top, box.x + box.width, top + list.size * 10 + 2, 0xF0101010.toInt())
        for ((i, id) in list.withIndex()) {
            val ry = top + 1 + i * 10
            val over = mouseX >= box.x && mouseX < box.x + box.width && mouseY >= ry && mouseY < ry + 10
            g.drawString(
                font,
                font.plainSubstrByWidth(id, box.width - 4),
                box.x + 2,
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
        val top = box.y + box.height + 1
        if (mx < box.x || mx >= box.x + box.width || my < top || my >= top + list.size * 10) return false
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

    companion object {
        val GSON = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create()!!
    }
}
