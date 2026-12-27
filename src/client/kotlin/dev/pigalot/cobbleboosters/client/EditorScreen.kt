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

    /** The open entry is the result of this player's own Save. */
    var saved = false

    var history: List<Change> = emptyList()

    /** The open entry as a card stack (trainer, item, meta cards and boosters), for the preview. */
    var preview: net.minecraft.world.item.ItemStack = net.minecraft.world.item.ItemStack.EMPTY

    /** The last Tools command's output. */
    var toolLines: List<String> = emptyList()
    var toolOk = true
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
                if (mc.screen !is EditorScreen) {
                    // A fresh start: nothing left from an earlier world or server.
                    clearEntry()
                    entries = emptyList()
                    history = emptyList()
                    messages = emptyList()
                    ok = true
                    mc.setScreen(EditorScreen())
                }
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
            "lists" ->
                dev.pigalot.cobbleboosters.client.editor.Suggestions.server =
                    o.entrySet().associate { (k, v) -> k to v.asJsonArray.map { it.asString } }
            "tool" -> {
                toolOk = o.get("ok").asBoolean
                toolLines = listOf("> " + o.get("command").asString) + o.getAsJsonArray("lines").map { it.asString }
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
        saved = o.get("saved")?.asBoolean == true
        preview = o.get("preview")?.asString?.let(::decodeStack) ?: net.minecraft.world.item.ItemStack.EMPTY
        loadedJson = json
    }

    private fun decodeStack(text: String): net.minecraft.world.item.ItemStack? {
        val registries = Minecraft.getInstance().connection?.registryAccess() ?: return null
        return try {
            val ops = registries.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE)
            net.minecraft.world.item.ItemStack.CODEC.parse(ops, JsonParser.parseString(text)).result().orElse(null)
        } catch (e: Exception) {
            null
        }
    }

    fun clearEntry() {
        preview = net.minecraft.world.item.ItemStack.EMPTY
        id = null
        json = ""
        loadedJson = ""
        fingerprint = ""
        pack = false
        edited = false
        saved = false
        errors = emptyList()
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
    private enum class View { JSON, HISTORY, TOOLS }

    private var view = View.JSON
    private var historyScroll = 0
    private var toolScroll = 0
    private lateinit var toolBox: EditBox
    private val toolWidgets = mutableListOf<net.minecraft.client.gui.components.AbstractWidget>()
    private var editingJsonFor: String? = null

    /** The entry as fields; the JSON box is the other way to edit it. */
    private val form = dev.pigalot.cobbleboosters.client.editor.FormPanel(
        object : dev.pigalot.cobbleboosters.client.editor.FormPanel.Host {
            override val font get() = this@EditorScreen.font
            override fun add(widget: net.minecraft.client.gui.components.AbstractWidget) {
                addRenderableWidget(widget)
            }
            override fun remove(widget: net.minecraft.client.gui.components.AbstractWidget) {
                removeWidget(widget)
            }
            override fun focused() = this@EditorScreen.focused
            override fun focus(widget: net.minecraft.client.gui.components.events.GuiEventListener?) {
                this@EditorScreen.focused = widget
            }
            override fun changed() {}
        },
    )
    private lateinit var modeButton: Button
    private var formErrors: List<String> = emptyList()

    /** The open entry can be shown as a form (it is a JSON object). */
    private var formUsable = true
    private val formOn get() = formMode && formUsable

    /** The entry as edited now: the form's or the box's. */
    private fun current(): String = if (formOn) form.text() else box.value

    private var unsavedCache: Triple<String, String, Boolean>? = null

    /** Whether the edit differs from the server's copy (cached: it parses both). */
    private fun unsaved(): Boolean {
        val text = current()
        unsavedCache?.let { (t, b, r) -> if (t == text && b == boxBase) return r }
        return (!same(text, boxBase)).also { unsavedCache = Triple(text, boxBase, it) }
    }

    /** Same JSON (formatting aside). */
    private fun same(a: String?, b: String?): Boolean {
        if (a == null || b == null) return a == b
        if (a == b) return true
        return try {
            JsonParser.parseString(a) == JsonParser.parseString(b)
        } catch (e: Exception) {
            false
        }
    }

    /** The server's JSON the box started from, and its fingerprint (sent with Save, so a stale box is refused). */
    private var boxBase = ""
    private var boxFingerprint = ""

    /** The text last sent with Save. */
    private var sentText: String? = null

    /** The entry changed on the server while the box held unsaved typing. */
    private var serverMoved = false

    private val listX = 6
    private val listTop = 70
    private val listW get() = (width * 0.34).toInt().coerceIn(140, 260)
    private val rowH = 11
    private val rightX get() = listX + listW + 8
    private val rightW get() = width - rightX - 6

    override fun init() {
        val e = ClientEditor
        form.forget()
        form.x = rightX
        form.y = 46
        form.w = rightW
        form.h = height - 46 - 76
        form.folder = e.folder
        addRenderableWidget(
            Button.builder(folderLabel()) { b ->
                val i = e.folders.indexOf(e.folder)
                val next = if (hasShiftDown()) i - 1 else i + 1
                e.folder = e.folders.getOrNull(Math.floorMod(next, e.folders.size.coerceAtLeast(1))) ?: e.folder
                e.entries = emptyList()
                e.clearEntry()
                scroll = 0
                b.message = folderLabel()
                applyView()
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
        box.setCharacterLimit(dev.pigalot.cobbleboosters.editor.EditorNet.MAX_REQUEST - 64)
        val draft = drafts
        if (draft != null) {
            // A resize rebuilds the widgets: keep what was typed.
            box.setValue(draft.first)
            form.load(draft.first, keepScroll = true)
            search.value = draft.second
            newId.value = draft.third
            drafts = null
        } else {
            take(e)
        }
        addRenderableWidget(box)

        // Form or JSON.
        modeButton = addRenderableWidget(
            Button.builder(modeLabel()) { switchMode() }
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("screen.cobbleboosters.editor.mode.tooltip")))
                .bounds(rightX + rightW - 24 - 44, 23, 44, 20).build(),
        )

        val bw = ((rightW - 6 * 4) / 7).coerceAtLeast(36)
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
            view = if (view == View.HISTORY) View.JSON else View.HISTORY
            historyScroll = 0
            if (view == View.HISTORY) e.send("history")
            applyView()
        }
        button("tools") {
            view = if (view == View.TOOLS) View.JSON else View.TOOLS
            applyView()
        }
        button("export") { e.send("export") }

        // The Tools view: a CobbleBoosters command (presets fill it in), Run, and its output.
        toolWidgets.clear()
        toolBox = EditBox(font, rightX, 46, rightW - 54, 18, Component.translatable("screen.cobbleboosters.editor.tool"))
        toolBox.setMaxLength(500)
        toolBox.setHint(Component.translatable("screen.cobbleboosters.editor.tool"))
        toolDraft?.let { toolBox.value = it }
        toolDraft = null
        toolWidgets += addRenderableWidget(toolBox)
        toolWidgets += addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.run")) { runTool() }.bounds(rightX + rightW - 50, 45, 50, 20).build(),
        )
        var px = rightX
        var py = 68
        for (preset in PRESETS) {
            val w = font.width(preset.first) + 10
            if (px + w > rightX + rightW) {
                px = rightX
                py += 22
            }
            toolWidgets += addRenderableWidget(
                Button.builder(Component.literal(preset.first)) {
                    toolBox.value = preset.second.replace("<id>", ClientEditor.id ?: "<id>")
                    // Enter then runs it, instead of pressing the preset again.
                    setFocused(toolBox)
                }
                    .bounds(px, py, w, 20).build(),
            )
            px += w + 4
        }
        toolTop = py + 26
        applyView()
        seen = -1
        updateButtons()
    }

    private var toolTop = 120

    private fun applyView() {
        box.visible = view == View.JSON && !formOn
        // A hidden MultiLineEditBox still takes clicks and focus (vanilla doesn't check visible), so it leaves the screen while hidden.
        if (box.visible && box !in children()) {
            addRenderableWidget(box)
        } else if (!box.visible && box in children()) {
            if (focused === box) focused = null
            removeWidget(box)
        }
        modeButton.visible = view == View.JSON && ClientEditor.id != null && formUsable
        toolWidgets.forEach { it.visible = view == View.TOOLS }
        form.show(view == View.JSON && formOn && ClientEditor.id != null)
    }

    private fun modeLabel(): Component = Component.translatable(
        if (formMode) "screen.cobbleboosters.editor.mode.json" else "screen.cobbleboosters.editor.mode.form"
    )

    /** Between the form and the JSON box, carrying the edit across. */
    private fun switchMode() {
        if (formMode) {
            box.setValue(form.text())
        } else {
            val ok = try {
                JsonParser.parseString(box.value).isJsonObject
            } catch (e: Exception) {
                false
            }
            if (!ok || !form.load(box.value, keepScroll = true)) {
                ClientEditor.ok = false
                ClientEditor.messages = listOf(Component.translatable("screen.cobbleboosters.editor.mode.bad").string)
                return
            }
        }
        formMode = !formMode
        modeButton.message = modeLabel()
        applyView()
    }

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        if (view == View.JSON && formOn && ClientEditor.id != null) g.fill(form.x, form.y, form.x + form.w, form.y + form.h, 0x80000000.toInt())
    }

    private fun runTool() {
        val cmd = toolBox.value.trim()
        if (cmd.isEmpty()) return
        toolScroll = 0
        ClientEditor.send("tool", body = cmd)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // Tab takes the first suggestion in a form id field.
        if (keyCode == 258 && view == View.JSON && formOn && form.tab()) return true
        // Escape closes the suggestions first.
        if (keyCode == 256 && view == View.JSON && formOn && form.escape()) return true
        if (view == View.TOOLS && toolBox.isFocused && (keyCode == 257 || keyCode == 335)) {
            runTool()
            return true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    private var drafts: Triple<String, String, String>? = null
    private var toolDraft: String? = null

    override fun resize(minecraft: Minecraft, width: Int, height: Int) {
        drafts = Triple(current(), search.value, newId.value)
        toolDraft = toolBox.value
        super.resize(minecraft, width, height)
    }

    /** Puts the server's copy of the open entry in the box. */
    private fun take(e: ClientEditor) {
        box.setValue(e.json)
        form.folder = e.folder
        // A file that isn't a JSON object (or no file) opens as JSON only.
        formUsable = form.load(e.json, keepScroll = editingJsonFor == e.id && e.id != null)
        editingJsonFor = e.id
        boxBase = e.loadedJson
        boxFingerprint = e.fingerprint
        serverMoved = false
        if (this::modeButton.isInitialized) applyView()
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
        val id = newId.value.trim().takeIf { it.isNotEmpty() }?.let { net.minecraft.resources.ResourceLocation.tryParse(it) }?.toString()
        if (id == null) {
            e.ok = false
            e.messages = listOf(Component.translatable("screen.cobbleboosters.editor.bad_id").string)
            return
        }
        if (e.entries.any { it.id == id }) {
            e.send("get", id = id)
            return
        }
        val json = if (copy && e.id != null) current() else "{\n}"
        e.id = id
        e.json = json
        e.loadedJson = ""
        e.preview = net.minecraft.world.item.ItemStack.EMPTY
        // "none" is the fingerprint of no entry: the save is refused if someone made it meanwhile.
        e.fingerprint = "none"
        e.pack = false
        e.edited = false
        e.saved = false
        e.errors = emptyList()
        take(e)
        view = View.JSON
        applyView()
        updateButtons()
    }

    private fun save() {
        val e = ClientEditor
        val id = e.id ?: return
        val text = current()
        try {
            JsonParser.parseString(text)
        } catch (ex: Exception) {
            e.ok = false
            e.messages = listOf(Component.translatable("screen.cobbleboosters.editor.bad_json", ex.cause?.message ?: ex.message ?: "").string)
            return
        }
        sentText = text
        e.send("save", id = id, body = boxFingerprint + "\n" + text)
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
                take(e)
            } else if (e.saved) {
                // This screen's save went through: take the server's copy unless more was typed since.
                e.saved = false
                if (same(current(), sentText)) {
                    take(e)
                } else {
                    boxBase = e.loadedJson
                    boxFingerprint = e.fingerprint
                    serverMoved = false
                }
                sentText = null
            } else if (e.loadedJson != boxBase || e.fingerprint != boxFingerprint) {
                // Changed on the server by something else: take it if nothing was typed here; otherwise keep the typing
                // and the old fingerprint, so Save is refused instead of overwriting the change unseen.
                if (same(current(), boxBase)) take(e) else serverMoved = true
            }
            // The form marks the fields that errors name.
            val errs = e.errors + if (e.ok) emptyList() else e.messages
            if (errs != formErrors) {
                formErrors = errs
                form.errors = errs
                form.rebuild()
            }
            updateButtons()
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (view == View.JSON && formOn && form.clickSuggestion(mouseX, mouseY)) return true
        if (super.mouseClicked(mouseX, mouseY, button)) {
            // A click that rebuilt the form (remove, move, add) mustn't leave focus on a widget that's gone.
            if (focused != null && focused !in children()) focused = null
            return true
        }
        val list = shown()
        if (mouseX >= listX && mouseX < listX + listW && mouseY >= listTop && mouseY < listTop + rows() * rowH) {
            val i = ((mouseY - listTop) / rowH).toInt() + scroll
            list.getOrNull(i)?.let {
                // Another entry: the last save's messages were about the old one.
                if (it.id != ClientEditor.id) {
                    ClientEditor.ok = true
                    ClientEditor.messages = emptyList()
                }
                ClientEditor.send("get", id = it.id)
                editingJsonFor = null
                view = View.JSON
                applyView()
                return true
            }
        }
        if (view == View.HISTORY) {
            val i = ((mouseY - 50) / rowH).toInt()
            val c = ClientEditor.history.getOrNull(i + historyScroll)?.takeIf { i < historyRows() }
            val undoX = rightX + rightW - font.width(undoText) - 4
            if (c != null && !c.undone && c.action != "undo" && mouseX >= undoX && mouseY >= 50) {
                // Shift-click forces it over later edits.
                ClientEditor.send(if (hasShiftDown()) "undo_force" else "undo", id = ClientEditor.id ?: "", body = c.batch)
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        // At least a row per notch, also for smooth scrolling.
        val rows = if (scrollY > 0) {
            maxOf(1, scrollY.toInt())
        } else if (scrollY < 0) {
            minOf(-1, scrollY.toInt())
        } else {
            0
        }
        if (view == View.JSON && formOn && form.contains(mouseX, mouseY)) {
            form.scroll(rows)
            return true
        }
        if (mouseX < listX + listW) {
            val max = (shown().size - rows()).coerceAtLeast(0)
            scroll = (scroll - rows).coerceIn(0, max)
            return true
        }
        if (view == View.HISTORY) {
            historyScroll = (historyScroll - rows).coerceIn(0, (ClientEditor.history.size - historyRows()).coerceAtLeast(0))
            return true
        }
        if (view == View.TOOLS) {
            toolScroll = (toolScroll - rows).coerceAtLeast(0)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private fun listBottom() = height - 62
    private fun historyRows() = (height - 76 - 50) / rowH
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
        if (e.id != null && (serverMoved || unsaved())) {
            val note = Component.translatable(if (serverMoved) "screen.cobbleboosters.editor.moved" else "screen.cobbleboosters.editor.unsaved")
            val right = rightX + rightW - 24 - (if (modeButton.visible) 48 else 0)
            g.drawString(font, note, right - font.width(note), 30, if (serverMoved) 0xFF6060 else 0xFFD050, false)
        }

        if (view == View.HISTORY) renderHistory(g)
        if (view == View.TOOLS) renderTools(g)

        // The card as players get it; hover for the full card.
        val stack = e.preview
        if (!stack.isEmpty && e.id != null) {
            val px = rightX + rightW - 18
            g.renderItem(stack, px, 25)
            if (mouseX >= px && mouseX < px + 16 && mouseY >= 25 && mouseY < 41) {
                g.renderTooltip(font, stack, mouseX, mouseY)
            }
        }

        if (view == View.JSON && formOn) {
            form.render(g, mouseX, mouseY)
            form.renderSuggestions(g, mouseX, mouseY)
        }

        // Errors for this entry, then the last result, wrapped; all of them on hover.
        if (view == View.TOOLS) return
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
        historyScroll = historyScroll.coerceIn(0, (ClientEditor.history.size - historyRows()).coerceAtLeast(0))
        for (c in ClientEditor.history.drop(historyScroll).take(historyRows())) {
            val text = "${fmt.format(Instant.ofEpochMilli(c.time))} ${c.who} ${c.action} ${c.folder} ${c.id}"
            val undoW = font.width(undoText) + 8
            g.drawString(font, font.plainSubstrByWidth(text, rightW - undoW - 4), rightX + 4, y, if (c.undone) 0x808080 else 0xFFFFFF, false)
            if (!c.undone && c.action != "undo") g.drawString(font, undoText, rightX + rightW - undoW + 4, y, 0xFFD050, false)
            y += rowH
        }
    }

    private fun renderTools(g: GuiGraphics) {
        // The output takes the message lines' space too.
        val bottom = height - 32
        g.fill(rightX, toolTop - 2, rightX + rightW, bottom, 0xA0000000.toInt())
        val lines = ClientEditor.toolLines.flatMap { font.split(Component.literal(it), rightW - 8) }
        val fit = ((bottom - toolTop) / 10).coerceAtLeast(0)
        toolScroll = toolScroll.coerceIn(0, (lines.size - fit).coerceAtLeast(0))
        for ((i, line) in lines.drop(toolScroll).take(fit).withIndex()) {
            val color = if (i == 0 && toolScroll == 0) {
                0xA0A0A0
            } else if (ClientEditor.toolOk) {
                0xFFFFFF
            } else {
                0xFF6060
            }
            g.drawString(font, line, rightX + 4, toolTop + i * 10, color, false)
        }
    }

    override fun isPauseScreen() = false

    companion object {
        /** Fields or JSON; kept while the game runs. */
        private var formMode = true

        /** Tools presets: label and the command they fill in (`<id>` becomes the open entry). */
        private val PRESETS = listOf(
            "Find effect" to "find effect <id>",
            "Find card" to "find card <id>",
            "Find set" to "find set <id>",
            "Retire effect" to "editor retire effect <id> none",
            "Apply remaps" to "cards refresh",
            "Reroll effect" to "reroll effect <id>",
            "Test booster" to "test_booster <id> 100",
            "Pool check" to "pools <id>",
            "Player sets" to "sets <player>",
            "Complete set" to "sets complete <player> <id>",
            "Reset set" to "sets reset <player> <id>",
            "Give trainer" to "trainer <player> <id>",
            "Give booster" to "booster <player> <id>",
        )
    }
}
