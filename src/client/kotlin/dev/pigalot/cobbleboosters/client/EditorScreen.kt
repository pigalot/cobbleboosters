package dev.pigalot.cobbleboosters.client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.editor.EditorReplyPayload
import dev.pigalot.cobbleboosters.editor.EditorRequestPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the server last sent the editor screen. */
object ClientEditor {
    data class Entry(val id: String, val pack: Boolean, val edited: Boolean, val off: Boolean)
    data class Change(val batch: String, val time: Long, val who: String, val action: String, val folder: String, val id: String, val undone: Boolean)

    var folders: List<String> = emptyList()
    var boosters: List<String> = emptyList()
    var folder = "trainer_card"
    var entries: List<Entry> = emptyList()

    // The open entry.
    var id: String? = null
    var json = ""
    var fingerprint = ""
    var pack = false
    var edited = false
    var errors: List<String> = emptyList()

    var history: List<Change> = emptyList()
    var ok = true
    var messages: List<String> = emptyList()

    /** Bumped on every reply, so the screen knows to refresh. */
    var revision = 0

    fun register() {
        ClientPlayNetworking.registerGlobalReceiver(EditorReplyPayload.TYPE) { payload, context ->
            context.client().execute { receive(payload) }
        }
    }

    fun send(action: String, folder: String = this.folder, id: String = "", body: String = "") {
        if (ClientPlayNetworking.canSend(EditorRequestPayload.TYPE)) ClientPlayNetworking.send(EditorRequestPayload(action, folder, id, body))
    }

    private fun receive(p: EditorReplyPayload) {
        val o = try {
            JsonParser.parseString(p.body).asJsonObject
        } catch (e: Exception) {
            return
        }
        when (p.kind) {
            "open" -> {
                folders = o.getAsJsonArray("folders").map { it.asString }
                boosters = o.getAsJsonArray("boosters").map { it.asString }
                if (folder !in folders) folder = folders.firstOrNull() ?: folder
                val mc = Minecraft.getInstance()
                if (mc.screen !is EditorScreen) mc.setScreen(EditorScreen())
                send("list")
            }
            "list" -> if (o.get("folder").asString == folder) {
                entries = o.getAsJsonArray("entries").map {
                    val e = it.asJsonObject
                    Entry(e.get("id").asString, e.get("pack").asBoolean, e.get("edited").asBoolean, e.get("off").asBoolean)
                }
            }
            "entry" -> if (o.get("folder").asString == folder) entry(o)
            "history" -> history = o.getAsJsonArray("changes").map {
                val c = it.asJsonObject
                Change(
                    c.get("batch").asString,
                    c.get("time").asLong,
                    c.get("who").asString,
                    c.get("action").asString,
                    c.get("folder").asString,
                    c.get("id").asString,
                    c.get("undone").asBoolean,
                )
            }
            "result" -> {
                ok = o.get("ok").asBoolean
                messages = o.getAsJsonArray("messages").map { it.asString }
            }
        }
        revision++
    }

    private fun entry(o: JsonObject) {
        id = o.get("id").asString
        json = o.get("json").asString
        fingerprint = o.get("fingerprint").asString
        pack = o.get("pack").asBoolean
        edited = o.get("edited").asBoolean
        errors = o.getAsJsonArray("errors").map { it.asString }
        loadedJson = json
    }

    /** The JSON as the server sent it, to tell whether the box was edited. */
    var loadedJson = ""
}

/**
 * The card data editor (`/cobbleboosters editor`): every data folder's entries, edited as JSON and saved live through
 * the server, which checks each save with the data loader. All actions are checked against the editor permission on
 * the server; this screen only asks.
 */
class EditorScreen : Screen(Component.translatable("screen.cobbleboosters.editor")) {
    private lateinit var search: EditBox
    private lateinit var newId: EditBox
    private lateinit var box: MultiLineEditBox
    private lateinit var disable: Button
    private lateinit var clear: Button
    private lateinit var testBooster: Button
    private var seen = -1
    private var scroll = 0
    private var showHistory = false
    private var editingJsonFor: String? = null

    /** The server's JSON the box started from. */
    private var boxBase = ""
    private var saving = false

    private val listX = 6
    private val listTop = 70
    private val listW get() = (width * 0.34).toInt().coerceIn(140, 260)
    private val rowH = 11
    private val rightX get() = listX + listW + 8
    private val rightW get() = width - rightX - 6

    override fun init() {
        val e = ClientEditor
        addRenderableWidget(
            Button.builder(folderLabel()) { b ->
                val i = e.folders.indexOf(e.folder)
                val next = if (hasShiftDown()) i - 1 else i + 1
                e.folder = e.folders.getOrNull(Math.floorMod(next, e.folders.size.coerceAtLeast(1))) ?: e.folder
                e.entries = emptyList()
                e.id = null
                scroll = 0
                b.message = folderLabel()
                e.send("list")
                updateButtons()
            }.bounds(listX, 22, listW, 20).build(),
        )
        search = EditBox(font, listX, 46, listW, 18, Component.translatable("screen.cobbleboosters.editor.search"))
        search.setHint(Component.translatable("screen.cobbleboosters.editor.search"))
        search.setResponder { scroll = 0 }
        addRenderableWidget(search)

        newId = EditBox(font, listX, height - 48, listW, 18, Component.translatable("screen.cobbleboosters.editor.new_id"))
        newId.setHint(Component.translatable("screen.cobbleboosters.editor.new_id"))
        newId.setMaxLength(200)
        addRenderableWidget(newId)
        val half = (listW - 4) / 2
        addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.new")) { startNew(copy = false) }
                .bounds(listX, height - 26, half, 20).build(),
        )
        addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.duplicate")) { startNew(copy = true) }
                .bounds(listX + half + 4, height - 26, half, 20).build(),
        )

        box = MultiLineEditBox(font, rightX, 46, rightW, height - 46 - 76, Component.empty(), Component.translatable("screen.cobbleboosters.editor.json"))
        box.setCharacterLimit(200_000)
        box.setValue(e.json)
        editingJsonFor = e.id
        boxBase = e.loadedJson
        addRenderableWidget(box)

        val bw = ((rightW - 5 * 4) / 6).coerceAtLeast(40)
        var x = rightX
        val y = height - 26
        fun button(key: String, action: () -> Unit): Button =
            addRenderableWidget(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.$key")) { action() }
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("screen.cobbleboosters.editor.$key.tooltip")))
                    .bounds(x, y, bw, 20).build(),
            ).also { x += bw + 4 }
        button("save") { save() }
        disable = button("disable") { e.id?.let { id -> e.send(if (isOff()) "enable" else "disable", id = id) } }
        clear = button("clear") { e.id?.let { id -> e.send("clear", id = id) } }
        testBooster = button("test_booster") { e.id?.let { id -> e.send("test_booster", id = id, body = "100") } }
        button("history") {
            showHistory = !showHistory
            if (showHistory) e.send("history")
            box.visible = !showHistory
        }
        button("export") { e.send("export") }
        box.visible = !showHistory
        seen = -1
        updateButtons()
    }

    private fun folderLabel(): Component =
        Component.translatable("screen.cobbleboosters.editor.folder", ClientEditor.folder)

    private fun isOff() = ClientEditor.entries.firstOrNull { it.id == ClientEditor.id }?.off == true

    private fun updateButtons() {
        val e = ClientEditor
        val open = e.id != null
        disable.active = open
        disable.message = Component.translatable(if (isOff()) "screen.cobbleboosters.editor.enable" else "screen.cobbleboosters.editor.disable")
        clear.active = open && e.edited
        testBooster.active = open && e.folder == "booster" && e.id in e.boosters
    }

    /** A new entry with the id typed in, empty or a copy of the open one. */
    private fun startNew(copy: Boolean) {
        val e = ClientEditor
        val id = newId.value.trim()
        if (id.isEmpty() || net.minecraft.resources.ResourceLocation.tryParse(id) == null) {
            e.ok = false
            e.messages = listOf(Component.translatable("screen.cobbleboosters.editor.bad_id").string)
            return
        }
        if (e.entries.any { it.id == id }) {
            e.send("get", id = id)
            return
        }
        val json = if (copy && e.id != null) box.value else "{\n}"
        e.id = id
        e.json = json
        e.loadedJson = ""
        e.fingerprint = ""
        e.pack = false
        e.edited = false
        e.errors = emptyList()
        box.setValue(json)
        editingJsonFor = id
        boxBase = ""
        showHistory = false
        box.visible = true
        updateButtons()
    }

    private fun save() {
        val e = ClientEditor
        val id = e.id ?: return
        try {
            JsonParser.parseString(box.value)
        } catch (ex: Exception) {
            e.ok = false
            e.messages = listOf(Component.translatable("screen.cobbleboosters.editor.bad_json", ex.cause?.message ?: ex.message ?: "").string)
            return
        }
        saving = true
        e.send("save", id = id, body = e.fingerprint + "\n" + box.value)
    }

    private fun shown(): List<ClientEditor.Entry> {
        val q = search.value.trim().lowercase()
        return ClientEditor.entries.filter { q.isEmpty() || q in it.id.lowercase() }
    }

    override fun tick() {
        val e = ClientEditor
        if (seen != e.revision) {
            seen = e.revision
            if (editingJsonFor != e.id) {
                // Another entry was opened.
                box.setValue(e.json)
                editingJsonFor = e.id
                boxBase = e.loadedJson
            } else if (e.loadedJson != boxBase) {
                // The entry changed on the server: take it if nothing was typed here, or it is this screen's save.
                if (box.value == boxBase || (saving && e.ok)) box.setValue(e.json)
                boxBase = e.loadedJson
                saving = false
            } else if (!e.ok) {
                saving = false
            }
            updateButtons()
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (super.mouseClicked(mouseX, mouseY, button)) return true
        val list = shown()
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listTop && mouseY < listBottom()) {
            val i = ((mouseY - listTop) / rowH).toInt() + scroll
            list.getOrNull(i)?.let {
                ClientEditor.send("get", id = it.id)
                editingJsonFor = null
                showHistory = false
                box.visible = true
                return true
            }
        }
        if (showHistory) {
            val i = ((mouseY - 50) / rowH).toInt()
            val c = ClientEditor.history.getOrNull(i)
            val undoX = rightX + rightW - font.width(undoText) - 4
            if (c != null && !c.undone && c.action != "undo" && mouseX >= undoX && mouseY >= 50 && mouseY < height - 76) {
                // Shift-click forces it over later edits.
                ClientEditor.send(if (hasShiftDown()) "undo_force" else "undo", id = ClientEditor.id ?: "", body = c.batch)
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX < listX + listW) {
            val max = (shown().size - rows()).coerceAtLeast(0)
            scroll = (scroll - scrollY.toInt()).coerceIn(0, max)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private fun listBottom() = height - 62
    private fun rows() = (listBottom() - listTop) / rowH
    private val undoText get() = Component.translatable("screen.cobbleboosters.editor.undo")

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        val e = ClientEditor
        g.drawCenteredString(font, title, width / 2, 6, 0xFFFFFF)

        // Entry list.
        g.fill(listX, listTop, listX + listW, listBottom(), 0x80000000.toInt())
        val list = shown()
        scroll = scroll.coerceIn(0, (list.size - rows()).coerceAtLeast(0))
        for ((row, entry) in list.drop(scroll).take(rows()).withIndex()) {
            val y = listTop + row * rowH
            if (entry.id == e.id) g.fill(listX, y, listX + listW, y + rowH, 0x60FFFFFF)
            val color = when {
                entry.off -> 0x808080
                !entry.pack -> 0x80FF80
                entry.edited -> 0xFFD050
                else -> 0xFFFFFF
            }
            g.drawString(font, font.plainSubstrByWidth(entry.id, listW - 4), listX + 2, y + 2, color, false)
        }
        g.drawString(font, Component.translatable("screen.cobbleboosters.editor.count", list.size), listX, listBottom() + 2, 0xA0A0A0, false)
        // The full id of a row cut short.
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listTop && mouseY < listBottom()) {
            list.getOrNull((mouseY - listTop) / rowH + scroll)?.let { entry ->
                if (font.width(entry.id) > listW - 4) g.renderTooltip(font, Component.literal(entry.id), mouseX, mouseY)
            }
        }

        // Header for the open entry.
        val header = e.id?.let { id ->
            val state = when {
                isOff() -> "screen.cobbleboosters.editor.state.off"
                !e.pack -> "screen.cobbleboosters.editor.state.new"
                e.edited -> "screen.cobbleboosters.editor.state.edited"
                else -> "screen.cobbleboosters.editor.state.pack"
            }
            Component.literal("$id  ").append(Component.translatable(state))
        } ?: Component.translatable("screen.cobbleboosters.editor.pick")
        g.drawString(font, header, rightX, 30, 0xFFFFFF, false)
        if (e.id != null && box.value != boxBase) {
            g.drawString(font, Component.translatable("screen.cobbleboosters.editor.unsaved"), rightX + rightW - 60, 30, 0xFFD050, false)
        }

        if (showHistory) renderHistory(g)

        // Errors for this entry, then the last result, wrapped; all of them on hover.
        val top = height - 62
        val all = e.errors.map { it to 0xFF6060 } + e.messages.map { it to if (e.ok) 0x80FF80 else 0xFF6060 }
        val wrapped = all.flatMap { (text, color) -> font.split(Component.literal(text), rightW).map { it to color } }
        for ((i, line) in wrapped.take(3).withIndex()) {
            val text = if (i == 2 && wrapped.size > 3) Component.literal(" …") else null
            g.drawString(font, line.first, rightX, top + i * 10, line.second, false)
            if (text != null) g.drawString(font, text, rightX + rightW - font.width(text), top + i * 10, 0xA0A0A0, false)
        }
        if (wrapped.size > 3 && mouseX >= rightX && mouseY >= top && mouseY < top + 30) {
            g.renderComponentTooltip(font, all.map { Component.literal(it.first) }, mouseX, mouseY)
        }
    }

    private fun renderHistory(g: GuiGraphics) {
        g.fill(rightX, 46, rightX + rightW, height - 76, 0xA0000000.toInt())
        var y = 50
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
        if (ClientEditor.history.isEmpty()) {
            g.drawString(
                font,
                Component.translatable("screen.cobbleboosters.editor.no_history"),
                rightX + 4,
                y,
                0xA0A0A0,
                false
            )
        }
        for (c in ClientEditor.history) {
            if (y + rowH > height - 76) break
            val text = "${fmt.format(Instant.ofEpochMilli(c.time))} ${c.who} ${c.action} ${c.folder} ${c.id}"
            val undoW = font.width(undoText) + 8
            g.drawString(font, font.plainSubstrByWidth(text, rightW - undoW - 4), rightX + 4, y, if (c.undone) 0x808080 else 0xFFFFFF, false)
            if (!c.undone && c.action != "undo") g.drawString(font, undoText, rightX + rightW - undoW + 4, y, 0xFFD050, false)
            y += rowH
        }
    }

    override fun isPauseScreen() = false
}
