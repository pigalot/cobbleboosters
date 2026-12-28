package dev.pigalot.cobbleboosters.client

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.client.editor.ChoicePopup
import dev.pigalot.cobbleboosters.client.editor.EntryDropdown
import dev.pigalot.cobbleboosters.client.editor.EntryRow
import dev.pigalot.cobbleboosters.client.editor.FolderDropdown
import dev.pigalot.cobbleboosters.client.editor.FormPanel
import dev.pigalot.cobbleboosters.client.editor.IdPopup
import dev.pigalot.cobbleboosters.client.editor.LinesPopup
import dev.pigalot.cobbleboosters.client.editor.Overlay
import dev.pigalot.cobbleboosters.editor.EditorLayout
import dev.pigalot.cobbleboosters.editor.EditorReplyPayload
import dev.pigalot.cobbleboosters.editor.EditorRequestPayload
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.MultiLineEditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the server last sent the editor screen. */
object ClientEditor {
    data class Entry(val id: String, val pack: Boolean, val edited: Boolean, val off: Boolean, val broken: Boolean = false)

    /** A load error, by the entry it is about. */
    data class Problem(val folder: String, val id: String, val message: String)

    /** Every broken entry's load errors (the Problems panel). */
    var problems: List<Problem> = emptyList()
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

    /** Who changed the open entry last ("" if no one has through the editor). */
    var by = ""

    /** Entries and edits per folder, for the folder dropdown. */
    var counts: Map<String, Pair<Int, Int>> = emptyMap()

    // The draft preview: the card as the unsaved edit would make it, for "<folder>|<id>" and the edit's token.
    var draftKey = ""
    var draftToken = ""
    var draftStack: net.minecraft.world.item.ItemStack = net.minecraft.world.item.ItemStack.EMPTY

    /** Its look (a TrainerDisplay or BoosterDisplay), used in place of the synced one while the preview draws. */
    var draftLook: Any? = null

    /** Why the edit can't be previewed, or null. */
    var draftError: String? = null
    var previewsSent = 0
    var previewsBack = 0

    /** The selector forms' counts by token: the line to show, and whether it is an error (a few kept, for nested forms). */
    val selectorLines = object : LinkedHashMap<String, Pair<String, Boolean>>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Boolean>>?) = size > 32
    }

    /** The latest count's line; for tests. */
    var selectorLine = ""

    /** The last Tools command's output. */
    var toolLines: List<String> = emptyList()
    var toolOk = true
    var ok = true
    var messages: List<String> = emptyList()

    /** Bumped on every reply, so the screen knows to refresh. */
    var revision = 0

    /** Bumped on every result (save, disable, revert, undo...), so the screen can act on the outcome. */
    var results = 0

    /** Saves sent, and results of saves received; the server answers in order, so the nth result is the nth save's. */
    var savesSent = 0

    /** The request the last result answered (save, disable, find...). */
    var lastAction = ""

    /** The id the last result was about. */
    var lastId = ""

    /** A result for a change (save, disable, undo...) came in since the screen last asked for the problems list. */
    var changedSince = false

    private val CHANGE_ACTIONS = setOf("save", "clear", "disable", "enable", "undo", "undo_force")
    var saveResults = 0

    fun register() {
        ClientPlayNetworking.registerGlobalReceiver(EditorReplyPayload.TYPE) { payload, context ->
            context.client().execute { receive(payload) }
        }
    }

    /** Sends a request; false if the server can't take it. */
    fun send(action: String, folder: String = this.folder, id: String = "", body: String = ""): Boolean {
        if (!ClientPlayNetworking.canSend(EditorRequestPayload.TYPE)) return false
        ClientPlayNetworking.send(EditorRequestPayload(action, folder, id, body))
        if (action == "save") savesSent++
        return true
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
                    previewsSent = 0
                    previewsBack = 0
                    selectorLines.clear()
                    draftKey = ""
                    entries = emptyList()
                    history = emptyList()
                    problems = emptyList()
                    messages = emptyList()
                    ok = true
                    mc.setScreen(EditorScreen())
                }
                send("list")
                send("problems")
            }
            "list" -> if (o.get("folder").asString == folder) {
                entries = o.getAsJsonArray("entries").map {
                    val e = it.asJsonObject
                    Entry(e.get("id").asString, e.get("pack").asBoolean, e.get("edited").asBoolean, e.get("off").asBoolean, e.get("broken")?.asBoolean == true)
                }
                o.getAsJsonObject("counts")?.let { c ->
                    counts = c.entrySet().associate { (k, v) -> k to (v.asJsonArray[0].asInt to v.asJsonArray[1].asInt) }
                }
            }
            "selector" -> {
                selectorLine = o.get("error")?.asString ?: run {
                    val some = o.getAsJsonArray("some").map { it.asString }
                    val n = o.get("count").asInt
                    Component.translatable("screen.cobbleboosters.editor.selector.count", n).string +
                        if (some.isEmpty()) "" else ": " + some.joinToString(", ") + if (n > some.size) ", …" else ""
                }
                selectorLines[o.get("token").asString] = selectorLine to o.has("error")
            }
            "preview" -> {
                previewsBack = minOf(previewsBack + 1, previewsSent)
                if (o.get("folder").asString == folder && o.get("id").asString == id) {
                    draftKey = "$folder|$id"
                    draftToken = o.get("token").asString
                    draftError = o.get("error")?.asString
                    draftStack = o.get("stack")?.asString?.let(::decodeStack) ?: net.minecraft.world.item.ItemStack.EMPTY
                    draftLook = try {
                        val buf = io.netty.buffer.Unpooled.wrappedBuffer(java.util.Base64.getDecoder().decode(o.get("display")?.asString ?: ""))
                        when (o.get("look")?.asString) {
                            "trainer" -> dev.pigalot.cobbleboosters.data.TrainerDisplay.STREAM_CODEC.decode(buf)
                            "booster" -> dev.pigalot.cobbleboosters.data.BoosterDisplay.STREAM_CODEC.decode(buf)
                            else -> null
                        }
                    } catch (e: Exception) {
                        null
                    }
                    if (draftError == null && draftStack.isEmpty) draftError = "can't be shown"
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
            "problems" -> problems = o.getAsJsonArray("problems").map {
                val p = it.asJsonObject
                Problem(p.get("folder").asString, p.get("id").asString, p.get("message").asString)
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
                lastAction = o.get("action")?.asString.orEmpty()
                lastId = o.get("id")?.asString.orEmpty()
                if (lastAction in CHANGE_ACTIONS) changedSince = true
                if (lastAction == "save") saveResults++
                results++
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
        by = o.get("by")?.asString.orEmpty()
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
        by = ""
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
 * The card data editor (`/cobbleboosters editor`): every data folder's entries, edited as a form or as JSON and saved
 * live through the server, which checks each save with the data loader. All actions are checked against the editor
 * permission on the server; this screen only asks.
 *
 * The layout comes from [EditorLayout] (docs/editor-ux.md): list, form, and from 840 GUI px wide a dock beside the form
 * with the preview, problems, Tools and History.
 */
class EditorScreen : Screen(Component.translatable("screen.cobbleboosters.editor")) {
    private var layout = EditorLayout.of(320, 240, preview = false, folded = false)

    private enum class View { FORM, JSON, TOOLS, HISTORY }

    private var view = if (formMode) View.FORM else View.JSON

    private lateinit var search: EditBox
    private lateinit var box: MultiLineEditBox
    private lateinit var saveButton: Button
    private lateinit var disable: Button
    private lateinit var clear: Button
    private lateinit var testBooster: Button
    private lateinit var duplicate: Button
    private lateinit var formTab: Button
    private var toolBox: EditBox? = null
    private var seen = -1
    private var resultsSeen = ClientEditor.results
    private var scroll = 0
    private var historyScroll = 0
    private var toolScroll = 0
    private var editingJsonFor: String? = null
    private var overlay: Overlay? = null

    /** Run when the save numbered [afterSaveTicket] is accepted (the unsaved popup's Save). */
    private var afterSave: (() -> Unit)? = null
    private var afterSaveTicket = 0

    /** Click targets drawn this frame (section tabs, Undo, the fold button), checked after the widgets. */
    private val hits = mutableListOf<Pair<EditorLayout.Rect, () -> Unit>>()

    /** The entry as fields; the JSON box is the other way to edit it. */
    private val form = FormPanel(
        object : FormPanel.Host {
            override val font get() = this@EditorScreen.font
            override fun add(widget: AbstractWidget) {
                addRenderableWidget(widget)
            }
            override fun remove(widget: AbstractWidget) {
                removeWidget(widget)
            }
            override fun focused() = this@EditorScreen.focused
            override fun focus(widget: GuiEventListener?) {
                this@EditorScreen.focused = widget
            }
            override fun changed() {}
            override fun popup(o: Overlay) = open(o)
        },
    )
    private var formErrors: List<String> = emptyList()

    /** The open entry can be shown as a form (it is a JSON object). */
    private var formUsable = true
    private val formOn get() = formMode && formUsable

    /** What the form area shows now: the form falls back to JSON for an entry that isn't an object. */
    private val shownView get() = if (view == View.FORM && !formUsable) View.JSON else view

    /** The entry as edited now: the form's or the box's. */
    private fun current(): String = if (formOn) form.text() else box.value

    private var unsavedCache: Triple<String, String, Boolean>? = null

    /** Whether the edit differs from the server's copy (cached: it parses both). */
    private fun unsaved(): Boolean {
        if (ClientEditor.id == null) return false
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

    /** The server's JSON the edit started from, and its fingerprint (sent with Save, so a stale edit is refused). */
    private var boxBase = ""
    private var boxFingerprint = ""

    /** The text last sent with Save. */
    private var sentText: String? = null

    /** The entry changed on the server while this screen held unsaved changes. */
    private var serverMoved = false

    /** An unsaved edit left for another entry: kept while the screen is open, put back on coming back. */
    private data class EntryDraft(val folder: String, val id: String, val text: String, val base: String, val fingerprint: String)

    /** By "<folder>|<id>". */
    private val entryDrafts = LinkedHashMap<String, EntryDraft>()

    /** The folder and id of the entry in the form ([editingJsonFor] is cleared while another is on its way). */
    private var editingFolder = ""
    private var editingId: String? = null

    /** The open entry has an edit that isn't saved (or a conflict). */
    private fun dirty() = ClientEditor.id != null && (unsaved() || serverMoved)

    /** [id] in the open folder has an unsaved edit (kept, or open now). */
    private fun drafted(id: String) = entryDrafts.containsKey("${ClientEditor.folder}|$id") || (id == ClientEditor.id && dirty())

    private val rowH = 11

    private fun hasPreview() = ClientEditor.folder in PREVIEW_FOLDERS

    // ---- building -------------------------------------------------------------------------------------------------

    override fun init() {
        val e = ClientEditor
        layout = EditorLayout.of(width, height, hasPreview(), dockFolded)
        if (layout.dock && (view == View.TOOLS || view == View.HISTORY)) view = if (formMode) View.FORM else View.JSON
        hits.clear()
        // A new size: dropdowns hang off buttons that moved, so close them; popups stay.
        if (width to height != placedSize && (overlay is EntryDropdown || overlay is FolderDropdown)) overlay = null
        placedSize = width to height
        overlay?.place(width, height)

        // Left column.
        val l = layout
        addRenderableWidget(
            Button.builder(folderLabel()) { openFolders() }.bounds(l.folder.x, l.folder.y, l.folder.w, 20).build(),
        )
        search = EditBox(font, l.search.x, l.search.y, l.search.w, 18, Component.translatable("screen.cobbleboosters.editor.search"))
        search.setHint(Component.translatable("screen.cobbleboosters.editor.search"))
        // Narrow: search lives in the entry dropdown, which writes this box (kept off the screen).
        if (!l.narrow) addRenderableWidget(search)
        entryButton = if (l.narrow) {
            addRenderableWidget(
                Button.builder(entryLabel()) { openEntries() }.bounds(l.entryButton.x, l.entryButton.y, l.entryButton.w, 20).build(),
            )
        } else {
            null
        }
        val half = (l.newDup.w - 4) / 2
        addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.new")) { askNew() }
                .bounds(l.newDup.x, l.newDup.y, half, 20).build(),
        )
        duplicate = addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.duplicate")) { askDuplicate() }
                .bounds(l.newDup.x + half + 4, l.newDup.y, l.newDup.w - half - 4, 20).build(),
        )

        // Tabs.
        var tx = l.tabs.x
        fun tab(key: String, w: Int, v: View, action: () -> Unit): Button {
            val b = addRenderableWidget(Button.builder(Component.translatable(key)) { action() }.bounds(tx, l.tabs.y, w, 20).build())
            tabButtons += b to v
            tx += w + 2
            return b
        }
        tabButtons.clear()
        formTab = tab("screen.cobbleboosters.editor.tab.form", 40, View.FORM) { showEdit(true) }
        tab("screen.cobbleboosters.editor.tab.json", 40, View.JSON) { showEdit(false) }
        if (!l.dock) {
            tx += 10
            tab("screen.cobbleboosters.editor.tools", 44, View.TOOLS) { showSide(View.TOOLS) }
            tab("screen.cobbleboosters.editor.history", 52, View.HISTORY) { showSide(View.HISTORY) }
        }
        if (l.dockPossible && dockFolded) {
            addRenderableWidget(
                Button.builder(Component.literal("«")) { fold(false) }
                    .tooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.unfold")))
                    .bounds(l.tabs.right - 20, l.tabs.y, 20, 20).build(),
            )
        }

        // The edit: the form, or the JSON box (only on the screen while shown: a hidden one still takes clicks).
        form.forget()
        form.x = l.form.x
        form.y = l.form.y
        form.w = l.form.w
        form.h = l.form.h
        form.screenH = height
        form.folder = e.folder
        val draft = drafts
        val old = if (this::box.isInitialized) box else null
        // The same box when it stays where it was (a section tab, the history): its cursor and scroll stay too.
        val keep = old != null &&
            draft != null &&
            old.x == l.form.x &&
            old.y == l.form.y &&
            old.width == l.form.w &&
            old.height == l.form.h &&
            old.value == draft.first
        if (!keep) {
            box = MultiLineEditBox(font, l.form.x, l.form.y, l.form.w, l.form.h, Component.empty(), Component.translatable("screen.cobbleboosters.editor.json"))
            box.setCharacterLimit(dev.pigalot.cobbleboosters.editor.EditorNet.MAX_REQUEST - 64)
        }
        if (draft != null) {
            // A rebuild (resize, tab, panel): keep what was typed.
            if (!keep) box.setValue(draft.first)
            form.load(draft.first, keepScroll = true)
            search.value = draft.second
            drafts = null
        } else {
            take(e)
        }
        // After the draft, so restoring it doesn't send the list back to the top.
        search.setResponder { scroll = 0 }

        // Entry actions.
        val widths = fit(listOf(80, 60, 60, 70), l.actions.w)
        var ax = l.actions.x
        fun action(key: String, w: Int, run: () -> Unit): Button = addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.$key")) { run() }
                .tooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.$key.tooltip")))
                .bounds(ax, l.actions.y, w, 20).build(),
        ).also { ax += w + 4 }
        saveButton = action("save", widths[0]) { save() }
        clear = action("clear", widths[1]) { e.id?.let { id -> e.send("clear", id = id) } }
        disable = action("disable", widths[2]) { e.id?.let { id -> e.send(if (isOff()) "enable" else "disable", id = id) } }
        testBooster = action("test_booster", widths[3]) { testBooster() }

        // Tools and History, wherever they are shown.
        toolsWidgets.clear()
        historyWidgets.clear()
        toolBox?.let { toolDraft = it.value }
        toolBox = null
        panelRect(EditorLayout.Panel.TOOLS)?.let { buildTools(it, toolDraft) }
        panelRect(EditorLayout.Panel.HISTORY)?.let { r ->
            historyWidgets += addRenderableWidget(
                Button.builder(Component.translatable("screen.cobbleboosters.editor.export")) { e.send("export") }
                    .tooltip(Tooltip.create(Component.translatable("screen.cobbleboosters.editor.export.tooltip")))
                    .bounds(r.right - 70, r.y, 70, 20).build(),
            )
            if (!historyAsked) {
                historyAsked = true
                e.send("history")
            }
        }
        applyView()
        seen = -1
        updateButtons()
    }

    private var historyAsked = false

    /** Narrow only: the entry button (id and state), opening the entry dropdown. */
    private var entryButton: Button? = null

    /** Under 640 wide: the preview pinned in place of the entry list. */
    private var previewPinned = false

    /** The size init last laid out for. */
    private var placedSize = 0 to 0

    private val tabButtons = mutableListOf<Pair<Button, View>>()
    private val toolsWidgets = mutableListOf<AbstractWidget>()
    private val historyWidgets = mutableListOf<AbstractWidget>()

    /** Shrinks [widths] (with 4 px gaps) to fit [room], keeping their proportions. */
    private fun fit(widths: List<Int>, room: Int): List<Int> {
        val need = widths.sum() + 4 * (widths.size - 1)
        if (need <= room) return widths
        val f = (room - 4 * (widths.size - 1)).toDouble() / widths.sum()
        return widths.map { (it * f).toInt().coerceAtLeast(16) }
    }

    private fun buildTools(r: EditorLayout.Rect, draft: String?) {
        val tb = EditBox(font, r.x, r.y, r.w - 54, 18, Component.translatable("screen.cobbleboosters.editor.tool"))
        tb.setMaxLength(500)
        tb.setHint(Component.translatable("screen.cobbleboosters.editor.tool"))
        draft?.let { tb.value = it }
        toolBox = tb
        toolsWidgets += addRenderableWidget(tb)
        toolsWidgets += addRenderableWidget(
            Button.builder(Component.translatable("screen.cobbleboosters.editor.run")) { runTool() }.bounds(r.right - 50, r.y - 1, 50, 20).build(),
        )
        var px = r.x
        var py = r.y + 22
        fun fill(command: String) {
            // The box as it is at the pick (a relayout may have replaced it).
            val box = toolBox ?: return
            box.value = command.replace("<id>", ClientEditor.id ?: "<id>")
            // Enter then runs it, instead of pressing the preset again.
            setFocused(box)
        }
        val allLabel = Component.translatable("screen.cobbleboosters.editor.tools.all")
        val allW = font.width(allLabel) + 10
        for (preset in presets()) {
            val w = (font.width(preset.first) + 10).coerceAtMost(r.w)
            if (px + w > r.right - allW - 4 && px > r.x) {
                px = r.x
                py += 22
            }
            toolsWidgets += addRenderableWidget(Button.builder(Component.literal(preset.first)) { fill(preset.second) }.bounds(px, py, w, 20).build())
            px += w + 4
        }
        // Every preset, by folder, as a dropdown.
        val allX = r.right - allW
        toolsWidgets += addRenderableWidget(
            Button.builder(allLabel) { openAllPresets(allX, allW, py + 20, ::fill) }.bounds(allX, py, allW, 20).build(),
        )
        toolTop = py + 24
    }

    private var toolTop = 0

    /** The presets that fit the open folder (the common ones for folders with none). */
    private fun presets(): List<Pair<String, String>> = FOLDER_PRESETS[ClientEditor.folder] ?: COMMON_PRESETS

    /** All ▾: every preset under its folder; picking one fills the box. */
    private fun openAllPresets(ax: Int, aw: Int, ay: Int, fill: (String) -> Unit) {
        val groups = FOLDER_PRESETS.map { (folder, list) -> Component.literal(folder) to list.map { it.second } } +
            listOf(Component.translatable("screen.cobbleboosters.editor.tools.common") to COMMON_PRESETS.map { it.second })
        val w = (groups.flatMap { it.second }.maxOf { font.width(it) } + 20).coerceAtMost(width - 8)
        open(FolderDropdown(font, (ax + aw - w).coerceIn(4, (width - 4 - w).coerceAtLeast(4)), ay, w, groups, "") { fill(it) })
    }

    /** Commands run from Tools, newest last; Up and Down in the box walk them. */
    private var toolHistoryAt = -1

    /** What was typed before Up went into the history; Down past the newest brings it back. */
    private var toolDraftBeforeHistory = ""

    /** Where [panel] shows now (its content, under a section's strip), or null when it isn't in view. */
    private fun panelRect(panel: EditorLayout.Panel): EditorLayout.Rect? {
        if (!layout.dock) {
            val asTab = (panel == EditorLayout.Panel.TOOLS && view == View.TOOLS) || (panel == EditorLayout.Panel.HISTORY && view == View.HISTORY)
            if (asTab) return layout.formTall.let { EditorLayout.Rect(it.x, it.y, it.w, it.h) }
        }
        for (s in layout.sections) if (shownPanel(s) == panel) return content(s)
        return null
    }

    private fun shownPanel(s: EditorLayout.Section): EditorLayout.Panel {
        val chosen = sectionChoice[s.panels.toString()]
        return if (chosen != null && chosen in s.panels) chosen else s.panels.first()
    }

    /** A section's content: under its 14 px strip. */
    private fun content(s: EditorLayout.Section) = EditorLayout.Rect(s.rect.x + 2, s.rect.y + 16, s.rect.w - 4, s.rect.h - 18)

    /** Rebuilds the widgets (a tab, a panel or the fold changed), keeping the edit. */
    private fun relayout() {
        drafts = Pair(current(), search.value)
        toolBox?.let { toolDraft = it.value }
        val boxFocused = focused === box
        rebuildWidgets()
        if (boxFocused && box in children()) focused = box
    }

    private fun applyView() {
        val v = shownView
        // No entry open: nothing to edit.
        box.visible = v == View.JSON && ClientEditor.id != null
        if (box.visible && box !in children()) {
            addRenderableWidget(box)
        } else if (!box.visible && box in children()) {
            if (focused === box) focused = null
            removeWidget(box)
        }
        form.show(v == View.FORM && ClientEditor.id != null)
        val editing = v == View.FORM || v == View.JSON
        for (b in listOf(saveButton, clear, disable, testBooster)) b.visible = editing
        testBooster.visible = editing && ClientEditor.folder == "booster"
        formTab.active = formUsable || ClientEditor.id == null
        formTab.setTooltip(if (formUsable || ClientEditor.id == null) null else Tooltip.create(Component.translatable("screen.cobbleboosters.editor.mode.bad")))
    }

    // ---- views ----------------------------------------------------------------------------------------------------

    /** The Form or JSON tab, carrying the edit across. */
    private fun showEdit(wantForm: Boolean) {
        if (wantForm != formMode && !switchMode()) return
        view = if (formMode) View.FORM else View.JSON
        relayout()
    }

    /** Between the form and the JSON box, carrying the edit across; false if the JSON can't be a form. */
    private fun switchMode(): Boolean {
        if (formMode && !formUsable) {
            // The box is showing already (the entry can't be a form): keep what's in it.
            formMode = false
            return true
        }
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
                return false
            }
        }
        formMode = !formMode
        return true
    }

    /** Tools or History: a tab without a dock, otherwise the panel comes to the front of its section. */
    private fun showSide(v: View) {
        val panel = if (v == View.TOOLS) EditorLayout.Panel.TOOLS else EditorLayout.Panel.HISTORY
        if (v == View.HISTORY) {
            historyScroll = 0
            ClientEditor.send("history")
        }
        if (!layout.dock) {
            // The edit stays as it is under the tab; drafts carry it through the rebuild.
            view = v
        } else {
            layout.sections.firstOrNull { panel in it.panels }?.let { sectionChoice[it.panels.toString()] = panel }
        }
        relayout()
    }

    private fun fold(on: Boolean) {
        dockFolded = on
        relayout()
    }

    private fun testBooster() {
        val id = ClientEditor.id ?: return
        ClientEditor.toolLines = emptyList()
        toolScroll = 0
        ClientEditor.send("tool", body = "test_booster $id 100")
        showSide(View.TOOLS)
    }

    private fun runTool() {
        val cmd = toolBox?.value?.trim().orEmpty()
        if (cmd.isEmpty()) return
        runCommand(cmd)
    }

    private fun runCommand(cmd: String) {
        toolScroll = 0
        TOOL_HISTORY.remove(cmd)
        TOOL_HISTORY += cmd
        while (TOOL_HISTORY.size > 10) TOOL_HISTORY.removeAt(0)
        toolHistoryAt = -1
        // Shown until the reply comes; it ends the dry-run state, so Run with confirm can't be pressed twice.
        ClientEditor.toolLines = listOf("> $cmd")
        ClientEditor.send("tool", body = cmd)
    }

    /** The last command, if it is one that only changes things when run again with `confirm` (retire, reroll). */
    private fun needsConfirm(): String? {
        val first = ClientEditor.toolLines.firstOrNull()?.removePrefix("> ")?.trim() ?: return null
        if (!ClientEditor.toolOk || first.endsWith(" confirm")) return null
        return first.takeIf { c -> CONFIRMABLE.any { c.startsWith(it) } }
    }

    // ---- entries --------------------------------------------------------------------------------------------------

    /** Runs [action] now, or after asking when it would drop unsaved changes. */
    private fun guard(action: () -> Unit) {
        val id = ClientEditor.id
        if (id == null || (!unsaved() && !serverMoved)) {
            action()
            return
        }
        open(
            ChoicePopup(
                font,
                Component.translatable("screen.cobbleboosters.editor.popup.unsaved", id),
                listOf(
                    Component.translatable("screen.cobbleboosters.editor.save") to { saveThen(action) },
                    Component.translatable("screen.cobbleboosters.editor.popup.discard") to action,
                    Component.translatable("screen.cobbleboosters.editor.popup.cancel") to {},
                ),
            ),
        )
    }

    /** Saves, then runs [action] once that save is accepted; a save already on its way with this text counts. */
    private fun saveThen(action: () -> Unit) {
        val e = ClientEditor
        val inFlight = e.savesSent > e.saveResults && same(current(), sentText)
        if (!inFlight && !save()) {
            // Not sent: show why, in the edit view.
            if (view == View.TOOLS || view == View.HISTORY) {
                view = if (formMode) View.FORM else View.JSON
                relayout()
            }
            return
        }
        afterSave = action
        afterSaveTicket = e.savesSent
    }

    private fun open(o: Overlay) {
        // A new choice drops one still waiting on a save.
        afterSave = null
        o.place(width, height)
        overlay = o
        // Nothing under it keeps focus.
        focused = null
    }

    private fun openEntry(id: String) {
        val e = ClientEditor
        if (id != e.id) {
            // Another entry: the last save's messages were about the old one.
            e.ok = true
            e.messages = emptyList()
        }
        e.send("get", id = id)
        editingJsonFor = null
        if (view == View.TOOLS || view == View.HISTORY) {
            // The tab's widgets go with it.
            view = if (formMode) View.FORM else View.JSON
            relayout()
        } else {
            applyView()
        }
    }

    /** The narrow entry button's label: state mark, id (or "pick"), and unsaved or conflict. */
    private fun entryLabel(): Component {
        val e = ClientEditor
        val id = e.id ?: return Component.translatable("screen.cobbleboosters.editor.pick_short")
        val entry = e.entries.firstOrNull { it.id == id }
        val mark = entry?.let { mark(it).first } ?: if (!e.pack) "+" else "·"
        val tail = if (serverMoved) {
            " ⚠"
        } else if (unsaved()) {
            " ●"
        } else {
            ""
        }
        return Component.literal("$mark ${id.substringAfter(':')}$tail ▾")
    }

    /** Narrow: the entry dropdown (search and list) under the entry button. */
    private fun openEntries() {
        val l = layout
        open(
            EntryDropdown(
                font,
                l.folder.x,
                l.entryButton.bottom + 2,
                l.width - 2 * EditorLayout.MARGIN,
                search.value,
                { q ->
                    if (search.value != q) search.value = q
                    rows().map { r ->
                        r.entry?.let { EntryRow(it.id, r.text + if (drafted(it.id)) " ●" else "", mark(it).first, mark(it).second) }
                            ?: EntryRow(null, r.text, "", 0x909090)
                    }
                },
                ClientEditor.id,
                { q -> search.value = q },
            ) { id -> if (id != ClientEditor.id) leave { openEntry(id) } },
        )
    }

    private fun openFolders() {
        val l = layout
        val all = ClientEditor.folders
        val groups = FOLDER_GROUPS.map { (key, list) -> Component.translatable(key) to list.filter { it in all } }.filter { it.second.isNotEmpty() }
        val rest = all.filter { f -> FOLDER_GROUPS.none { f in it.second } }
        open(
            FolderDropdown(
                font,
                l.folder.x,
                l.folder.bottom,
                (
                    all.maxOfOrNull {
                        font.width(folderRowLabel(it)) + 20
                    } ?: 0
                    ).coerceAtLeast(l.folder.w).coerceAtLeast(132).coerceAtMost(width - l.folder.x - 4),
                groups + if (rest.isEmpty()) emptyList() else listOf(Component.translatable("screen.cobbleboosters.editor.folder.group.other") to rest),
                ClientEditor.folder,
                ::folderRowLabel,
            ) { f -> if (f != ClientEditor.folder) leave { setFolder(f) } },
        )
    }

    private fun setFolder(f: String) {
        previewPinned = false
        val e = ClientEditor
        e.folder = f
        e.entries = emptyList()
        e.clearEntry()
        e.ok = true
        e.messages = emptyList()
        scroll = 0
        search.value = ""
        e.send("list")
        take(e)
        relayout()
    }

    private fun idCheck(id: String): Component? {
        val rl = net.minecraft.resources.ResourceLocation.tryParse(id)
        return when {
            rl == null || ':' !in id || id.endsWith(":") -> Component.translatable("screen.cobbleboosters.editor.popup.bad_id")
            ClientEditor.entries.any { it.id == rl.toString() } -> Component.translatable("screen.cobbleboosters.editor.popup.exists")
            else -> null
        }
    }

    private fun askNew() = leave {
        val e = ClientEditor
        val ns = (e.id ?: e.entries.firstOrNull()?.id)?.substringBefore(':', "") ?: ""
        open(
            IdPopup(
                font,
                Component.translatable("screen.cobbleboosters.editor.popup.new", e.folder),
                "${ns.ifEmpty {
                    "mypack"
                }}:",
                null,
                ::idCheck
            ) { startNew(it, copy = false) }
        )
    }

    private fun askDuplicate() {
        val id = ClientEditor.id ?: return
        val start = "${id}_copy"
        open(
            IdPopup(font, Component.translatable("screen.cobbleboosters.editor.popup.duplicate", id), start, id.indexOf(':') + 1, ::idCheck) {
                startNew(it, copy = true)
            }
        )
    }

    /** A new entry with [id], empty or a copy of the edit open now. Nothing is sent until Save. */
    private fun startNew(id: String, copy: Boolean) {
        val e = ClientEditor
        // An edit kept for an entry of this id (since removed) isn't this new one's.
        entryDrafts.remove("${e.folder}|$id")
        val json = if (copy && e.id != null) current() else "{\n}"
        e.id = net.minecraft.resources.ResourceLocation.tryParse(id)?.toString() ?: return
        e.json = json
        e.loadedJson = ""
        e.preview = net.minecraft.world.item.ItemStack.EMPTY
        // "none" is the fingerprint of no entry: the save is refused if someone made it meanwhile.
        e.fingerprint = "none"
        e.pack = false
        e.edited = false
        e.saved = false
        e.errors = emptyList()
        e.ok = true
        e.messages = emptyList()
        take(e)
        if (view == View.TOOLS || view == View.HISTORY) view = if (formMode) View.FORM else View.JSON
        relayout()
    }

    /** Puts the server's copy of the open entry in the form and the box. */
    private fun take(e: ClientEditor) {
        // Leaving an entry with an unsaved edit: keep it to come back to (a new entry is asked about before this).
        val leaving = editingId
        // (Not unsaved(): a folder change has already cleared the open id.)
        if (leaving != null && (leaving != e.id || editingFolder != e.folder) && boxFingerprint != "none" && (serverMoved || !same(current(), boxBase))) {
            entryDrafts["$editingFolder|$leaving"] = EntryDraft(editingFolder, leaving, current(), boxBase, boxFingerprint)
        }
        box.setValue(e.json)
        form.folder = e.folder
        // A file that isn't a JSON object (or no file) opens as JSON only.
        formUsable = form.load(e.json, keepScroll = editingJsonFor == e.id && e.id != null)
        editingJsonFor = e.id
        if (e.id != editingId || e.folder != editingFolder) {
            e.draftKey = ""
            // A value popup still open edits by path: it would write into the entry arriving now.
            if (overlay is dev.pigalot.cobbleboosters.client.editor.ObjectPopup || overlay is dev.pigalot.cobbleboosters.client.editor.TextPopup) overlay = null
        }
        editingFolder = e.folder
        editingId = e.id
        boxBase = e.loadedJson
        boxFingerprint = e.fingerprint
        serverMoved = false
        // Back to an entry with a kept edit: put it back, against the copy it started from (a conflict if that moved).
        // A kept edit that is the server's copy now (its save went through meanwhile) is nothing to put back.
        e.id?.let { entryDrafts.remove("${e.folder}|$it") }?.takeUnless { same(it.text, e.loadedJson) }?.let { d ->
            box.setValue(d.text)
            formUsable = form.load(d.text, keepScroll = false)
            boxBase = d.base
            boxFingerprint = d.fingerprint
            serverMoved = d.fingerprint != e.fingerprint
        }
        if (this::saveButton.isInitialized) applyView()
    }

    /**
     * Runs [action], which opens another entry or folder. The open entry's unsaved edit is kept (see [take]), so this
     * only asks for a new entry, which has no server copy to come back to.
     */
    private fun leave(action: () -> Unit) {
        if (ClientEditor.id != null && boxFingerprint == "none" && unsaved()) guard(action) else action()
    }

    /** Sends the edit; false if it wasn't sent (no entry, or not JSON). */
    private fun save(): Boolean {
        val e = ClientEditor
        val id = e.id ?: return false
        val text = current()
        try {
            JsonParser.parseString(text)
        } catch (ex: Exception) {
            e.ok = false
            e.messages = listOf(Component.translatable("screen.cobbleboosters.editor.bad_json", ex.cause?.message ?: ex.message ?: "").string)
            return false
        }
        if (!e.send("save", id = id, body = boxFingerprint + "\n" + text)) return false
        sentText = text
        return true
    }

    private fun folderLabel(): Component =
        Component.translatable("screen.cobbleboosters.editor.folder", ClientEditor.folder, ClientEditor.entries.size)

    private fun isOff() = ClientEditor.entries.firstOrNull { it.id == ClientEditor.id }?.off == true

    private fun updateButtons() {
        val e = ClientEditor
        val open = e.id != null
        saveButton.active = open && (unsaved() || serverMoved)
        disable.active = open && e.entries.any { it.id == e.id }
        disable.message = Component.translatable(if (isOff()) "screen.cobbleboosters.editor.enable" else "screen.cobbleboosters.editor.disable")
        clear.active = open && e.edited
        clear.setTooltip(
            Tooltip.create(
                Component.translatable(if (!e.pack) "screen.cobbleboosters.editor.clear.tooltip_new" else "screen.cobbleboosters.editor.clear.tooltip")
            ),
        )
        testBooster.active = open && e.id in e.boosters
        duplicate.active = open
        duplicate.setTooltip(if (open) null else Tooltip.create(Component.translatable("screen.cobbleboosters.editor.duplicate.none")))
        (children().firstOrNull { it is Button && it.x == layout.folder.x && it.y == layout.folder.y } as? Button)?.message = folderLabel()
        entryButton?.message = entryLabel()
    }

    /** The list's rows: entries, under namespace headings while the list is too narrow for whole ids. */
    private data class Row(val entry: ClientEditor.Entry?, val text: String)

    private fun rows(): List<Row> {
        val q = search.value.trim().lowercase()
        val list = ClientEditor.entries.filter { q.isEmpty() || q in it.id.lowercase() }
        val spaces = list.map { it.id.substringBefore(':') }.distinct()
        if (layout.list.w >= EditorLayout.LIST_CAP ||
            spaces.size < 2
        ) {
            return list.map { Row(it, if (spaces.size < 2 && layout.list.w < EditorLayout.LIST_CAP) it.id.substringAfter(':') else it.id) }
        }
        return list.groupBy { it.id.substringBefore(':') }.flatMap { (ns, es) -> listOf(Row(null, ns)) + es.map { Row(it, it.id.substringAfter(':')) } }
    }

    private fun listRows() = layout.list.h / rowH

    // ---- input ----------------------------------------------------------------------------------------------------

    private fun closeOverlayIfDone() {
        if (overlay?.closed == true) overlay = null
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        skipChar = false
        overlay?.let {
            it.keyPressed(keyCode, scanCode, modifiers)
            closeOverlayIfDone()
            return true
        }
        val v = shownView
        // Tab takes the first suggestion in a form id field; Escape closes the suggestions first.
        if (keyCode == 258 && v == View.FORM && form.tab()) return true
        if (keyCode == 256 && v == View.FORM && form.escape()) return true
        // Keys in a table row: move the selection or the row, copy it, add one.
        if (v == View.FORM && form.key(keyCode, modifiers)) return true
        if (hasControlDown() && !hasAltDown() && keyCode == 83) {
            if (saveButton.active && saveButton.visible) save()
            return true
        }
        if (hasControlDown() && !hasAltDown() && keyCode == 70) {
            if (layout.narrow) openEntries() else setFocused(search)
            return true
        }
        val tb = toolBox
        if (tb != null && tb.isFocused && (keyCode == 257 || keyCode == 335)) {
            runTool()
            return true
        }
        if (tb != null && tb.isFocused && (keyCode == 265 || keyCode == 264) && TOOL_HISTORY.isNotEmpty()) {
            // Up: older; Down: newer, then an empty box.
            if (keyCode == 264 && toolHistoryAt < 0) return true
            if (toolHistoryAt < 0) toolDraftBeforeHistory = tb.value
            val at = if (toolHistoryAt < 0) TOOL_HISTORY.size else toolHistoryAt
            val next = if (keyCode == 265) (at - 1).coerceAtLeast(0) else at + 1
            toolHistoryAt = if (next >= TOOL_HISTORY.size) -1 else next
            tb.value = if (toolHistoryAt < 0) toolDraftBeforeHistory else TOOL_HISTORY[toolHistoryAt]
            return true
        }
        val handled = super.keyPressed(keyCode, scanCode, modifiers)
        // A key that opened a popup (Space or Enter on New) mustn't also type into it.
        if (overlay != null) skipChar = true
        return handled
    }

    /** Drop the character of the key press that opened a popup. */
    private var skipChar = false

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean {
        if (skipChar) {
            skipChar = false
            return true
        }
        overlay?.let {
            it.charTyped(codePoint, modifiers)
            closeOverlayIfDone()
            return true
        }
        return super.charTyped(codePoint, modifiers)
    }

    override fun onClose() {
        val kept = entryDrafts.values.toList()
        if (kept.isEmpty()) return guard { super.onClose() }
        // Edits kept for other entries (and maybe this one): go to one, or drop them all.
        val names = (listOfNotNull(ClientEditor.id?.takeIf { dirty() }) + kept.map { it.id }).map { it.substringAfter(':') }
        val list = names.take(4).joinToString(", ") + if (names.size > 4) ", …" else ""
        open(
            ChoicePopup(
                font,
                Component.translatable("screen.cobbleboosters.editor.popup.drafts", names.size, list),
                listOf(
                    Component.translatable("screen.cobbleboosters.editor.popup.review") to {
                        // A folder this server doesn't have: drop those, they can't be opened.
                        entryDrafts.values.removeIf { it.folder !in ClientEditor.folders }
                        entryDrafts.values.firstOrNull()?.let { d -> leave { openElsewhere(d.folder, d.id) } }
                    },
                    Component.translatable("screen.cobbleboosters.editor.popup.discard_all") to {
                        entryDrafts.clear()
                        super.onClose()
                    },
                    Component.translatable("screen.cobbleboosters.editor.popup.cancel") to {},
                ),
            ),
        )
    }

    /** A folder dropdown row: name, entries, edits, and unsaved edits here. */
    private fun folderRowLabel(f: String): String {
        val (n, edits) = ClientEditor.counts[f] ?: return f
        val drafts = entryDrafts.values.count { it.folder == f } + if (f == ClientEditor.folder && dirty()) 1 else 0
        return "$f  $n" + (if (edits > 0) " · ✎$edits" else "") + if (drafts > 0) " · ●$drafts" else ""
    }

    private var drafts: Pair<String, String>? = null
    private var toolDraft: String? = null

    override fun resize(minecraft: Minecraft, width: Int, height: Int) {
        drafts = Pair(current(), search.value)
        toolBox?.let { toolDraft = it.value }
        super.resize(minecraft, width, height)
    }

    override fun tick() {
        val e = ClientEditor
        ticks++
        if (resultsSeen != e.results) {
            resultsSeen = e.results
            // The unsaved popup's Save: go on once that save's own result is in, and only if it was accepted.
            afterSave?.let { a ->
                if (e.saveResults >= afterSaveTicket) {
                    afterSave = null
                    if (e.ok && e.saveResults == afterSaveTicket) a()
                }
            }
            // Opening an entry that is gone: an edit kept for it can't go back, so drop it (and say so).
            if (e.lastAction == "get" && !e.ok && entryDrafts.remove("${e.folder}|${e.lastId}") != null) {
                e.messages = e.messages + Component.translatable("screen.cobbleboosters.editor.draft_dropped", e.lastId).string
            }
            if (panelRect(EditorLayout.Panel.HISTORY) != null) e.send("history")
            // A change may have fixed or broken something (not a find, a test or an export).
            if (e.changedSince) {
                e.changedSince = false
                e.send("problems")
            }
        }
        if (seen != e.revision) {
            seen = e.revision
            if (e.id != editingId || e.folder != editingFolder) {
                // Another entry was opened (not just any reply while it is on its way: that would wipe the edit).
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
            // The preview column comes and goes with the folder; the dock's panels change with it.
            if (EditorLayout.of(width, height, hasPreview(), dockFolded).sections != layout.sections) relayout()
        }
        // After the replies: the form holds the open entry's edit, not the one being left.
        if (e.id == editingId && e.folder == editingFolder) askDraftPreview()
        updateButtons()
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        overlay?.let {
            it.mouseClicked(mouseX, mouseY, button)
            closeOverlayIfDone()
            return true
        }
        if (shownView == View.FORM && form.clickSuggestion(mouseX, mouseY)) return true
        if (super.mouseClicked(mouseX, mouseY, button)) {
            // A click that rebuilt the form (remove, move, add) mustn't leave focus on a widget that's gone.
            // A + in the form puts the cursor in the row or line it added.
            if (focused != null && focused !in children()) focused = form.focusTarget?.takeIf { it in children() }
            return true
        }
        // Table rows and page tabs in the form.
        if (button == 0 && shownView == View.FORM && form.click(mouseX, mouseY)) return true
        if (button != 0) return false
        for ((r, action) in hits.toList()) {
            if (r.contains(mouseX, mouseY)) {
                action()
                return true
            }
        }
        val l = layout.list
        if (l.contains(mouseX, mouseY) && !(previewPinned && previewIcon() != null)) {
            val i = ((mouseY - l.y) / rowH).toInt() + scroll
            rows().getOrNull(i)?.entry?.let { entry ->
                if (entry.id != ClientEditor.id) leave { openEntry(entry.id) }
                return true
            }
        }
        return false
    }

    override fun mouseDragged(mouseX: Double, mouseY: Double, button: Int, dragX: Double, dragY: Double): Boolean {
        overlay?.let { return it.mouseDragged(mouseX, mouseY, button, dragX, dragY) }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY)
    }

    override fun mouseReleased(mouseX: Double, mouseY: Double, button: Int): Boolean {
        overlay?.let { return it.mouseReleased(mouseX, mouseY, button) }
        return super.mouseReleased(mouseX, mouseY, button)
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
        overlay?.let { return it.mouseScrolled(rows) }
        if (shownView == View.FORM && form.contains(mouseX, mouseY)) {
            form.scroll(rows)
            return true
        }
        if (layout.list.contains(mouseX, mouseY)) {
            scroll = (scroll - rows).coerceIn(0, (rows().size - listRows()).coerceAtLeast(0))
            return true
        }
        panelRect(EditorLayout.Panel.PROBLEMS)?.takeIf { it.contains(mouseX, mouseY) }?.let {
            problemsScroll = (problemsScroll - rows).coerceAtLeast(0)
            return true
        }
        panelRect(EditorLayout.Panel.HISTORY)?.takeIf { it.contains(mouseX, mouseY) }?.let {
            historyScroll = (historyScroll - rows).coerceAtLeast(0)
            return true
        }
        panelRect(EditorLayout.Panel.TOOLS)?.takeIf { it.contains(mouseX, mouseY) }?.let {
            toolScroll = (toolScroll - rows).coerceAtLeast(0)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    // ---- drawing --------------------------------------------------------------------------------------------------

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.renderBackground(g, mouseX, mouseY, partialTick)
        val l = layout
        if (l.list.w > 0) g.fill(l.list.x, l.list.y, l.list.right, l.list.bottom, 0x80000000.toInt())
        if (shownView == View.FORM && ClientEditor.id != null) {
            g.fill(l.form.x, l.form.y, l.form.right, l.form.bottom, 0x80000000.toInt())
            form.renderBack(g, mouseX, mouseY)
        }
        for (s in l.sections) g.fill(s.rect.x, s.rect.y, s.rect.right, s.rect.bottom, 0x80000000.toInt())
        if (!l.dock && (view == View.TOOLS || view == View.HISTORY)) {
            val r = l.formTall
            g.fill(r.x, r.y, r.right, r.bottom, 0x80000000.toInt())
        }
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        // Under a popup, nothing below shows hover states or tooltips.
        val mx = if (overlay != null) -1 else mouseX
        val my = if (overlay != null) -1 else mouseY
        super.render(g, mx, my, partialTick)
        hits.clear()
        val e = ClientEditor
        if (previewPinned && previewIcon() != null && !layout.narrow) {
            renderPinned(g, mx, my)
        } else if (layout.list.w > 0) {
            renderList(g, mx, my)
        }
        renderTabs(g)
        if (layout.entryLine.h > 0) renderEntryLine(g)
        val v = shownView
        if (v == View.FORM || v == View.JSON) renderStatus(g, mx, my)
        for (s in layout.sections) renderSection(g, s, mx, my)
        if (!layout.dock) {
            if (view == View.TOOLS) renderTools(g, layout.formTall, mx, my)
            if (view == View.HISTORY) renderHistory(g, layout.formTall, mx, my)
        }
        // Under 640 wide the preview is an icon in the tab row; hover for the card.
        previewIcon()?.let { (px, py) ->
            val shown = shownPreview()
            val pinned = previewPinned && !layout.narrow
            val over = mx >= px && mx < px + 16 && my >= py && my < py + 16
            withLook(shown.look) {
                g.renderItem(shown.stack, px, py)
                if (over && !pinned) g.renderTooltip(font, shown.stack, mx, my)
            }
            if (pinned) g.fill(px - 1, py + 16, px + 17, py + 17, 0xFFFFFFFF.toInt())
            // Click pins it in place of the list (not narrow: there is no list); again to bring the list back.
            if (!layout.narrow) hits += EditorLayout.Rect(px, py, 16, 16) to { previewPinned = !previewPinned }
        }
        if (v == View.FORM) {
            form.render(g, mx, my)
            form.renderSuggestions(g, mx, my)
        }
        overlay?.render(g, mouseX, mouseY, partialTick)
    }

    /** Opens a page of the form (null: General); for tests. */
    fun formPage(key: String?) = form.page(key)

    /** Narrow: opens the entry dropdown; for tests. */
    fun openEntriesForTest() = openEntries()

    /** Opens [id] in this folder as a list click does; for tests. */
    fun openForTest(id: String) = leave { openEntry(id) }

    /** The edit as JSON text; for tests. */
    fun editTextForTest() = current()

    /** Drops the edit for the server's copy; for tests. */
    fun dropEditForTest() = takeTheirs()

    /** The open popup or dropdown; for tests. */
    fun overlayObjectForTest() = overlay

    /** Opens [id] in [folder]; for tests. */
    fun openElsewhereForTest(folder: String, id: String) = leave { openElsewhere(folder, id) }

    /** Whether a popup or dropdown is open; for tests. */
    fun overlayForTest() = overlay != null

    /** Whether [id] has an unsaved edit kept or open; for tests. */
    fun draftedForTest(id: String) = drafted(id)

    /** The preview's caption ("" for none); for tests. */
    fun previewCaptionForTest() = shownPreview().caption?.string ?: ""

    /** Clicks the preview icon (pins the preview over the list); for tests. False if there is no icon. */
    fun pinPreviewForTest(): Boolean {
        previewIcon() ?: return false
        previewPinned = !previewPinned
        return true
    }

    /** Whether the open entry is in conflict with the server's copy (Take theirs / Keep mine shown); for tests. */
    fun conflictForTest() = serverMoved

    /** Keep mine in the conflict strip; for tests. */
    fun keepMineForTest() = keepMine()

    /** Whether the open entry has an unsaved edit; for tests. */
    fun unsavedForTest() = unsaved()

    /** Whether the edit shows as a form (not the JSON box); for tests. */
    fun formShownForTest() = formOn && shownView == View.FORM

    /** Why [id] can't be a new entry's id ("" if it can); for tests. */
    fun idCheckForTest(id: String) = idCheck(id)?.string ?: ""

    /**
     * Where the Undo of History row [row] (newest first, as drawn) is, for [mouseClicked], or null when History isn't
     * shown or the row has no Undo; for tests. Mirrors [renderHistory]'s layout.
     */
    fun historyUndoPointForTest(row: Int): Pair<Double, Double>? {
        val r = panelRect(EditorLayout.Panel.HISTORY) ?: return null
        val e = ClientEditor
        val history = e.history.filter { !historyThisOnly || e.id == null || (it.folder == e.folder && it.id == e.id) }
        val c = history.getOrNull(row) ?: return null
        if (c.undone || c.action == "undo") return null
        val pitch = if (r.w < 300) 2 * rowH + 2 else rowH
        val y = r.y + 24 + (row - historyScroll) * pitch
        val undoW = font.width(undoText) + 6
        return (r.right - undoW + 2 + undoW / 2.0) to (y + rowH / 2.0)
    }

    /** Next ▸ in the status strip; for tests. True if it jumped. */
    fun formNext(): Boolean = form.next().also { if (it) focusForm() }

    /** Brings a dock panel to the front of its section; for tests. */
    fun showPanel(name: String) {
        val p = EditorLayout.Panel.valueOf(name)
        layout.sections.firstOrNull { p in it.panels }?.let { sectionChoice[it.panels.toString()] = p }
        relayout()
    }

    /** Selects a table row in the form; for tests. */
    fun formSelect(path: String, index: Int) = form.select(path, index)

    /** Where the preview icon is drawn (under 640 wide, with a preview), for hover; null when it isn't shown. */
    fun previewIcon(): Pair<Int, Int>? {
        if (layout.sections.any { EditorLayout.Panel.PREVIEW in it.panels }) return null
        if (ClientEditor.id == null || shownPreview().stack.isEmpty) return null
        val right = layout.tabs.right - (if (layout.dockPossible && dockFolded) 24 else 0)
        return Pair(right - 18, layout.tabs.y + 2)
    }

    private fun renderList(g: GuiGraphics, mx: Int, my: Int) {
        val l = layout.list
        val list = rows()
        scroll = scroll.coerceIn(0, (list.size - listRows()).coerceAtLeast(0))
        var hover: String? = null
        for ((row, r) in list.drop(scroll).take(listRows()).withIndex()) {
            val y = l.y + row * rowH
            val entry = r.entry
            if (entry == null) {
                g.drawString(font, font.plainSubstrByWidth(r.text, l.w - 4), l.x + 2, y + 2, 0x909090, false)
                continue
            }
            if (entry.id == ClientEditor.id) g.fill(l.x, y, l.right, y + rowH, 0x60FFFFFF)
            val (mark, color) = mark(entry)
            g.drawString(font, mark, l.x + 2, y + 2, color, false)
            val kept = drafted(entry.id)
            val room = l.w - 14 - if (kept) 8 else 0
            g.drawString(font, font.plainSubstrByWidth(r.text, room), l.x + 12, y + 2, color, false)
            if (kept) g.drawString(font, "●", l.right - 8, y + 2, 0xFFD050, false)
            if (mx >= l.x && mx < l.right && my >= y && my < y + rowH && font.width(r.text) > room) hover = entry.id
        }
        if (list.isEmpty()) g.drawString(font, "…", l.x + 4, l.y + 2, 0x909090, false)
        hover?.let { g.renderTooltip(font, Component.literal(it), mx, my) }
    }

    /** The state mark and colour, so state is not colour alone. */
    private fun mark(entry: ClientEditor.Entry): Pair<String, Int> = when {
        entry.off -> "○" to 0x909090
        entry.broken -> "!" to 0xFF6060
        !entry.pack -> "+" to 0x80FF80
        entry.edited -> "✎" to 0xFFD050
        else -> "·" to 0xFFFFFF
    }

    private fun renderTabs(g: GuiGraphics) {
        val open = shownView
        for ((b, v) in tabButtons) {
            if (v == open ||
                (v == View.FORM && open == View.FORM)
            ) {
                g.fill(b.x + 2, b.bottom - 2, b.right - 2, b.bottom, 0xFFFFFFFF.toInt())
            }
        }
    }

    private fun renderEntryLine(g: GuiGraphics) {
        val e = ClientEditor
        val r = layout.entryLine
        val id = e.id
        if (id == null) {
            g.drawString(font, Component.translatable("screen.cobbleboosters.editor.pick"), r.x, r.y + 2, 0xA0A0A0, false)
            return
        }
        val (stateKey, color) = when {
            isOff() -> "screen.cobbleboosters.editor.state.off" to 0x909090
            !e.pack -> "screen.cobbleboosters.editor.state.new" to 0x80FF80
            e.edited -> "screen.cobbleboosters.editor.state.edited" to 0xFFD050
            else -> "screen.cobbleboosters.editor.state.pack" to 0xC0C0C0
        }
        val chips = mutableListOf(Component.translatable(stateKey) to color)
        if (serverMoved) {
            chips += Component.translatable("screen.cobbleboosters.editor.moved") to 0xFF6060
        } else if (unsaved()) {
            chips += Component.translatable("screen.cobbleboosters.editor.unsaved") to 0xFFD050
        }
        val chipW = chips.sumOf { font.width(it.first) + 8 }
        val idText = font.plainSubstrByWidth(id, (r.w - chipW).coerceAtLeast(40))
        g.drawString(font, idText, r.x, r.y + 2, 0xFFFFFF, false)
        var x = r.x + font.width(idText) + 8
        for ((text, c) in chips) {
            g.drawString(font, text, x, r.y + 2, c, false)
            x += font.width(text) + 8
        }
    }

    /** The open entry's errors, then the last result. */
    private fun statusLines(): List<Pair<String, Int>> {
        val e = ClientEditor
        return e.messages.map { it to if (e.ok) 0x80FF80 else 0xFF6060 } + e.errors.map { it to 0xFF6060 }
    }

    private fun renderStatus(g: GuiGraphics, mx: Int, my: Int) {
        val r = layout.status
        if (serverMoved) {
            renderConflict(g, r, mx, my)
            return
        }
        val lines = statusLines()
        if (lines.isEmpty()) return
        // Errors the form can show: "Next ▸" goes from one to the next.
        val fieldErrs = formErrors.count { form.jumpable(it) }
        val next = if (fieldErrs > 0 && shownView == View.FORM) Component.translatable("screen.cobbleboosters.editor.next") else null
        val more = if (lines.size > 1) Component.translatable("screen.cobbleboosters.editor.more", lines.size - 1) else null
        var right = r.right
        next?.let {
            val w = font.width(it)
            val nx = right - w
            val over = mx >= nx - 2 && mx < right && my >= r.y && my < r.bottom
            g.drawString(font, it, nx, r.y + 2, if (over) 0xFFFF80 else 0xFFD050, false)
            hits += EditorLayout.Rect(nx - 2, r.y, w + 4, r.h) to { if (form.next()) focusForm() }
            right = nx - 8
        }
        // Clicking the line (or "+N more") opens the full list.
        val lineRight = right
        more?.let {
            g.drawString(font, it, right - font.width(it), r.y + 2, 0xA0A0A0, false)
            right -= font.width(it) + 6
        }
        val first = font.plainSubstrByWidth(lines[0].first, right - r.x)
        g.drawString(font, first, r.x, r.y + 2, lines[0].second, false)
        if (lines.size > 1 || first.length < lines[0].first.length) {
            val over = mx >= r.x && mx < lineRight && my >= r.y && my < r.bottom
            if (over) g.fill(r.x, r.bottom - 1, lineRight, r.bottom, 0x60FFFFFF)
            hits += EditorLayout.Rect(r.x, r.y, lineRight - r.x, r.h) to { openLines(lines) }
        }
    }

    /** The status strip's list over the form; a line about a field jumps to it. */
    private fun openLines(lines: List<Pair<String, Int>>) {
        val r = layout.status
        val canJump = { i: Int -> shownView == View.FORM && lines[i].first in formErrors && form.jumpable(lines[i].first) }
        open(
            LinesPopup(font, r.x, r.y, r.w, lines, canJump) { i -> if (form.jump(lines[i].first)) focusForm() },
        )
    }

    /** After a jump: the form's box gets focus (the popup or the click took it). */
    private fun focusForm() {
        form.focusTarget?.takeIf { it in children() }?.let { focused = it }
    }

    /** Someone else saved this entry while it had unsaved edits here. */
    private fun renderConflict(g: GuiGraphics, r: EditorLayout.Rect, mx: Int, my: Int) {
        val theirs = Component.translatable("screen.cobbleboosters.editor.conflict.theirs")
        val mine = Component.translatable("screen.cobbleboosters.editor.conflict.mine")
        var right = r.right
        for ((text, action) in listOf(mine to ::keepMine, theirs to ::takeTheirs)) {
            val w = font.width(text) + 6
            val bx = right - w
            val over = mx >= bx && mx < right && my >= r.y && my < r.bottom
            g.fill(bx, r.y, right, r.bottom, if (over) 0x80FFFFFF.toInt() else 0x40FFFFFF)
            g.drawString(font, text, bx + 3, r.y + 2, 0xFFFFFF, false)
            hits += EditorLayout.Rect(bx, r.y, w, r.h) to { action() }
            right = bx - 4
        }
        // Not yourself (your own disable or undo): then the conflict came from a reload, say.
        val by = ClientEditor.by.takeUnless { it == minecraft?.user?.name }.orEmpty()
        val text = (
            if (by.isNotEmpty()) {
                Component.translatable(
                    "screen.cobbleboosters.editor.conflict.by",
                    by
                )
            } else {
                Component.translatable("screen.cobbleboosters.editor.conflict")
            }
            ).string
        g.drawString(font, font.plainSubstrByWidth(text, right - r.x - 2), r.x, r.y + 2, 0xFF6060, false)
    }

    /** Drops the edit for the server's copy. */
    private fun takeTheirs() {
        ClientEditor.ok = true
        ClientEditor.messages = emptyList()
        take(ClientEditor)
        relayout()
    }

    /** Keeps the edit and takes the server's new fingerprint, so the next Save goes through over their change. */
    private fun keepMine() {
        val e = ClientEditor
        e.ok = true
        e.messages = emptyList()
        val base = boxBase
        boxBase = e.loadedJson
        boxFingerprint = e.fingerprint
        serverMoved = false
        // Disabled or enabled meanwhile (by your own button, say) while your edit left it alone: keep that, so the next
        // Save doesn't quietly undo it. A change to it in your edit wins.
        try {
            fun obj(t: String) = JsonParser.parseString(t).takeIf { it.isJsonObject }?.asJsonObject
            val theirs = obj(e.loadedJson)
            val mine = obj(current())
            val was = obj(base)
            if (theirs != null && mine != null && theirs.get("disabled") != was?.get("disabled") && mine.get("disabled") == was?.get("disabled")) {
                if (theirs.has("disabled")) mine.add("disabled", theirs.get("disabled")) else mine.remove("disabled")
                val text = FormPanel.GSON.toJson(mine)
                if (formOn) form.load(text, keepScroll = true) else box.setValue(text)
                relayout()
            }
        } catch (ex: Exception) {
            // Not JSON yet: nothing to carry over.
        }
    }

    private fun panelName(p: EditorLayout.Panel): Component = Component.translatable(
        when (p) {
            EditorLayout.Panel.PREVIEW -> "screen.cobbleboosters.editor.panel.preview"
            EditorLayout.Panel.PROBLEMS -> "screen.cobbleboosters.editor.panel.problems"
            EditorLayout.Panel.TOOLS -> "screen.cobbleboosters.editor.tools"
            EditorLayout.Panel.HISTORY -> "screen.cobbleboosters.editor.history"
        },
    )

    private fun renderSection(g: GuiGraphics, s: EditorLayout.Section, mx: Int, my: Int) {
        val shown = shownPanel(s)
        // The strip: a tab per panel (a title when there is one).
        var x = s.rect.x + 4
        for (p in s.panels) {
            val name = panelName(p)
            val w = font.width(name)
            val on = p == shown
            g.drawString(font, name, x, s.rect.y + 3, if (on) 0xFFFFFF else 0x909090, false)
            if (on && s.panels.size > 1) g.fill(x, s.rect.y + 12, x + w, s.rect.y + 13, 0xFFFFFFFF.toInt())
            if (!on) {
                hits += EditorLayout.Rect(x - 2, s.rect.y, w + 4, 14) to {
                    sectionChoice[s.panels.toString()] = p
                    if (p == EditorLayout.Panel.HISTORY) ClientEditor.send("history")
                    relayout()
                }
            }
            x += w + 10
        }
        // The fold button, on the dock's first section.
        if (layout.dock &&
            s ==
            layout.sections.firstOrNull {
                it.rect.y == layout.sections.minOf { o -> o.rect.y } &&
                    it.rect.right == layout.sections.maxOf { o -> o.rect.right }
            }
        ) {
            val fx = s.rect.right - 12
            val over = mx >= fx && mx < fx + 10 && my >= s.rect.y && my < s.rect.y + 14
            g.drawString(font, "»", fx, s.rect.y + 3, if (over) 0xFFFF80 else 0xA0A0A0, false)
            if (over) g.renderTooltip(font, Component.translatable("screen.cobbleboosters.editor.fold"), mx, my)
            hits += EditorLayout.Rect(fx - 2, s.rect.y, 14, 14) to { fold(true) }
        }
        val c = content(s)
        when (shown) {
            EditorLayout.Panel.PREVIEW -> renderPreview(g, c, mx, my)
            EditorLayout.Panel.PROBLEMS -> renderProblems(g, c, mx, my)
            EditorLayout.Panel.TOOLS -> renderTools(g, c, mx, my)
            EditorLayout.Panel.HISTORY -> renderHistory(g, c, mx, my)
        }
    }

    /** The preview pinned over the list, with ✕ to bring the list back. */
    private fun renderPinned(g: GuiGraphics, mx: Int, my: Int) {
        val l = layout.list
        renderPreview(g, l, mx, my)
        val cx = l.right - 10
        val over = mx >= cx - 2 && mx < l.right && my >= l.y && my < l.y + 12
        g.drawString(font, "✕", cx, l.y + 2, if (over) 0xFFFF80 else 0xA0A0A0, false)
        hits += EditorLayout.Rect(cx - 2, l.y, 12, 12) to { previewPinned = false }
    }

    /** The card as players see it, drawn in place and clipped to its panel. */
    /** What the preview shows: the stack, the look to draw it with (a draft's), and a caption. */
    private data class Shown(val stack: net.minecraft.world.item.ItemStack, val look: Any?, val caption: Component?, val error: String? = null)

    /** The edit's token for the draft preview. */
    private fun tokenOf(text: String): String {
        tokenCache?.let { (t, k) -> if (t === text || t == text) return k }
        return (Integer.toHexString(text.hashCode()) + ":" + text.length).also { tokenCache = text to it }
    }

    private var tokenCache: Pair<String, String>? = null

    /**
     * The saved card when nothing is edited; otherwise the card as the edit makes it (from the server's draft preview),
     * an older draft while a new one is on its way, or the saved card with why the edit can't be shown.
     */
    private fun shownPreview(): Shown {
        val e = ClientEditor
        if (!unsaved()) return Shown(e.preview, null, null)
        val mine = e.draftKey == "${e.folder}|${e.id}"
        val fresh = mine && e.draftToken == tokenOf(current())
        return when {
            fresh && e.draftError != null ->
                Shown(e.preview, null, Component.translatable("screen.cobbleboosters.editor.preview.saved"), e.draftError)
            fresh -> Shown(e.draftStack, e.draftLook, Component.translatable("screen.cobbleboosters.editor.preview.draft"))
            mine && !e.draftStack.isEmpty -> Shown(e.draftStack, e.draftLook, Component.translatable("screen.cobbleboosters.editor.preview.updating"))
            else -> Shown(e.preview, null, Component.translatable("screen.cobbleboosters.editor.preview.saved"))
        }
    }

    /** Draws with a draft's look in place of the synced one (cards and boosters are drawn from it by id). */
    private inline fun <T> withLook(look: Any?, draw: () -> T): T {
        dev.pigalot.cobbleboosters.data.CardDisplayRegistry.draft = look
        return try {
            draw()
        } finally {
            dev.pigalot.cobbleboosters.data.CardDisplayRegistry.draft = null
        }
    }

    // The draft preview's requests: sent once the edit has been still for a moment, one at a time.
    private var ticks = 0
    private var previewText = ""
    private var previewChangedAt = 0
    private var previewAsked = ""
    private var previewSentAt = 0

    private fun askDraftPreview() {
        val e = ClientEditor
        val id = e.id ?: return
        if (!hasPreview() || !unsaved()) return
        val text = current()
        if (text != previewText) {
            previewText = text
            previewChangedAt = ticks
            return
        }
        // One at a time; a reply that never came (an error on the server, a lost connection) stops waiting after 5 s.
        if (e.previewsSent > e.previewsBack && ticks - previewSentAt > 100) e.previewsBack = e.previewsSent
        if (ticks - previewChangedAt < 8 || e.previewsSent > e.previewsBack || text.length > MAX_PREVIEW) return
        val token = tokenOf(text)
        val ask = "${e.folder}|$id|$token"
        if (ask == previewAsked || (e.draftKey == "${e.folder}|$id" && e.draftToken == token)) return
        if (e.send("preview", id = id, body = "$token\n$text")) {
            previewAsked = ask
            previewSentAt = ticks
            e.previewsSent++
        }
    }

    private fun renderPreview(g: GuiGraphics, r: EditorLayout.Rect, mx: Int, my: Int) {
        val e = ClientEditor
        val shown = shownPreview()
        if (shown.stack.isEmpty || e.id == null) {
            g.drawString(font, "—", r.x + 2, r.y + 2, 0x909090, false)
            return
        }
        withLook(shown.look) { g.renderItem(shown.stack, r.x + 2, r.y) }
        shown.caption?.let { g.drawString(font, font.substrByWidth(it, r.w - 22).string, r.x + 22, r.y + 4, 0xA0A0A0, false) }
        var top = r.y + 26
        // Why the edit can't be shown, over the saved card.
        shown.error?.let { err ->
            for (line in font.split(Component.literal(err), r.w - 6).take(3)) {
                g.drawString(font, line, r.x + 2, top - 6, 0xFF6060, false)
                top += 10
            }
        }
        val availW = (r.w - 12).coerceAtLeast(40)
        val availH = (r.bottom - top - 2).coerceAtLeast(20)
        val key = listOf(e.revision, r.w, availH, System.identityHashCode(shown.stack), shown.look)
        val (scale, lines) = previewLines?.takeIf { it.first == key }?.second ?: withLook(shown.look) {
            // Scaled to fit, wrapping wider as it shrinks, never under half size; past that it clips.
            val raw = getTooltipFromItem(minecraft!!, shown.stack)
            var fit = 1f to emptyList<net.minecraft.util.FormattedCharSequence>()
            for (s in PREVIEW_SCALES) {
                val split = raw.flatMap { font.split(it, (availW / s).toInt()) }
                fit = s to split
                if ((split.size * 10 + 8) * s <= availH) break
            }
            fit
        }.also { previewLines = key to it }
        val tx = r.x + 6
        g.enableScissor(r.x, top - 8, r.right, r.bottom)
        g.pose().pushPose()
        g.pose().translate(tx.toFloat(), top.toFloat(), 0f)
        g.pose().scale(scale, scale, 1f)
        withLook(shown.look) { g.renderTooltip(font, lines, { _, _, _, _, _, _ -> org.joml.Vector2i(0, 0) }, 0, 0) }
        g.pose().popPose()
        g.disableScissor()
        // Clipped: hover for the whole card.
        if (r.contains(mx.toDouble(), my.toDouble()) && (scale < 1f || (lines.size * 10 + 8) * scale > availH)) {
            withLook(shown.look) { g.renderTooltip(font, shown.stack, mx, my) }
        }
    }

    /** The preview card's lines and scale, by reply, size and what is shown (building them every frame is wasteful). */
    private var previewLines: Pair<List<Any?>, Pair<Float, List<net.minecraft.util.FormattedCharSequence>>>? = null

    private var problemsScroll = 0

    /** This entry's errors, then every broken entry's (click one to open it). */
    /** The Problems panel's lines, by reply revision, width and edit (built once, not every frame). */
    private var problemRows: Pair<List<Any?>, List<Triple<net.minecraft.util.FormattedCharSequence, Int, (() -> Unit)?>>>? = null

    private fun renderProblems(g: GuiGraphics, r: EditorLayout.Rect, mx: Int, my: Int) {
        val e = ClientEditor
        // Everything the lines depend on (a refusal's lines are clickable once tick has passed them to the form).
        val key = listOf(e.revision, r.w, current().hashCode(), formErrors, e.ok, e.messages, e.id, e.folder, e.problems)
        val rows = problemRows?.takeIf { it.first == key }?.second ?: buildProblemRows(r).also { problemRows = key to it }
        val fit = (r.h - 4) / 10
        problemsScroll = problemsScroll.coerceIn(0, (rows.size - fit).coerceAtLeast(0))
        for ((n, row) in rows.drop(problemsScroll).take(fit).withIndex()) {
            val (text, color, action) = row
            val ly = r.y + 2 + n * 10
            val over = action != null && mx >= r.x && mx < r.right && my >= ly && my < ly + 10
            g.drawString(font, text, r.x + 2, ly, if (over) 0xFFFF80 else color, false)
            if (action != null) hits += EditorLayout.Rect(r.x, ly, r.w, 10) to action
        }
    }

    private fun buildProblemRows(r: EditorLayout.Rect): List<Triple<net.minecraft.util.FormattedCharSequence, Int, (() -> Unit)?>> {
        val e = ClientEditor
        val here = e.errors + if (e.ok) emptyList() else e.messages
        // Lines: text, colour, and what a click does.
        val rows = mutableListOf<Triple<net.minecraft.util.FormattedCharSequence, Int, (() -> Unit)?>>()
        fun add(text: String, color: Int, action: (() -> Unit)? = null) {
            font.split(Component.literal(text), r.w - 6).forEach { rows += Triple(it, color, action) }
        }
        if (e.id != null) {
            if (here.isEmpty()) {
                add(Component.translatable("screen.cobbleboosters.editor.problems.none").string, 0x909090)
            } else {
                for (p in here) add(p, 0xFF6060, if (p in formErrors && form.jumpable(p)) ({ if (showFormFor(p)) focusForm() }) else null)
            }
        }
        val others = e.problems.filter { it.id.isNotEmpty() && (it.folder != e.folder || it.id != e.id) }
        if (others.isNotEmpty()) {
            add(Component.translatable("screen.cobbleboosters.editor.problems.all", others.map { it.folder to it.id }.distinct().size).string, 0xFFFFFF)
            for ((key, ps) in others.groupBy { it.folder to it.id }) {
                add("${key.first} ${key.second}", 0xFFD050) { leave { openElsewhere(key.first, key.second) } }
                // The message without the "<folder> <id>" it starts with (kept: "level gold: ...").
                for (p in ps.take(3)) add("  " + p.message.removePrefix("${key.first} ${key.second}").removePrefix(":").trim(), 0xC08080)
            }
        }
        // Errors not about one entry (a file that isn't JSON, economy settings).
        val loose = e.problems.filter { it.id.isEmpty() }
        if (loose.isNotEmpty()) {
            add(Component.translatable("screen.cobbleboosters.editor.problems.loose").string, 0xFFFFFF)
            for (p in loose.take(20)) add("  " + p.message, 0xC08080)
        }
        return rows
    }

    /** Jumps the form to [error], switching to the Form view first. */
    private fun showFormFor(error: String): Boolean {
        if (shownView != View.FORM && formUsable) showEdit(true)
        return form.jump(error)
    }

    /** Opens [id] in [folder] (the Problems list, History). */
    private fun openElsewhere(folder: String, id: String) {
        if (folder != ClientEditor.folder) {
            if (folder !in ClientEditor.folders) return
            setFolder(folder)
        }
        openEntry(id)
    }

    private fun renderTools(g: GuiGraphics, r: EditorLayout.Rect, mx: Int, my: Int) {
        val top = toolTop.coerceAtLeast(r.y + 22)
        val lines = ClientEditor.toolLines.flatMap { font.split(Component.literal(it), r.w - 8) }
        // A dry run (retire, reroll): a button to run it for real, under the output.
        val confirm = needsConfirm()
        val bottom = if (confirm != null) r.bottom - 22 else r.bottom
        if (confirm != null) {
            val label = Component.translatable("screen.cobbleboosters.editor.tools.confirm")
            val bw = font.width(label) + 12
            val by = r.bottom - 20
            val over = mx >= r.x && mx < r.x + bw && my >= by && my < by + 18
            g.fill(r.x, by, r.x + bw, by + 18, if (over) 0xC0A03030.toInt() else 0x80A03030.toInt())
            g.drawString(font, label, r.x + 6, by + 5, 0xFFFFFF, false)
            if (over) g.renderTooltip(font, Component.literal("$confirm confirm"), mx, my)
            hits += EditorLayout.Rect(r.x, by, bw, 18) to { runCommand("$confirm confirm") }
        }
        val fit = ((bottom - top) / 10).coerceAtLeast(0)
        toolScroll = toolScroll.coerceIn(0, (lines.size - fit).coerceAtLeast(0))
        for ((i, line) in lines.drop(toolScroll).take(fit).withIndex()) {
            val color = if (i == 0 && toolScroll == 0) {
                0xA0A0A0
            } else if (ClientEditor.toolOk) {
                0xFFFFFF
            } else {
                0xFF6060
            }
            g.drawString(font, line, r.x + 2, top + i * 10, color, false)
        }
    }

    private val undoText get() = Component.translatable("screen.cobbleboosters.editor.undo")

    /** History shows only the open entry's changes. */
    private var historyThisOnly = false

    private fun renderHistory(g: GuiGraphics, r: EditorLayout.Rect, mx: Int, my: Int) {
        val e = ClientEditor
        // The "This entry only" toggle, left of Export.
        val toggle = Component.translatable("screen.cobbleboosters.editor.history.this", if (historyThisOnly) "☑" else "☐")
        val tw = font.width(toggle)
        val toggleW = (tw + 4).coerceAtMost(r.w - 76)
        val overToggle = e.id != null && mx >= r.x && mx < r.x + toggleW && my >= r.y && my < r.y + 20
        g.drawString(
            font,
            font.plainSubstrByWidth(toggle.string, r.w - 76),
            r.x + 2,
            r.y + 6,
            if (e.id ==
                null
            ) {
                0x606060
            } else if (overToggle) {
                0xFFFF80
            } else {
                0xC0C0C0
            },
            false
        )
        if (e.id != null) {
            hits += EditorLayout.Rect(r.x, r.y, toggleW, 20) to {
                historyThisOnly = !historyThisOnly
                historyScroll = 0
            }
        }
        val history = e.history.filter { !historyThisOnly || e.id == null || (it.folder == e.folder && it.id == e.id) }
        val top = r.y + 24
        if (history.isEmpty()) {
            g.drawString(font, Component.translatable("screen.cobbleboosters.editor.no_history"), r.x + 2, top, 0xA0A0A0, false)
            return
        }
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
        // Narrow panels: two lines a change (when and who, then what).
        val two = r.w < 300
        val pitch = if (two) 2 * rowH + 2 else rowH
        val fit = ((r.bottom - top) / pitch).coerceAtLeast(1)
        historyScroll = historyScroll.coerceIn(0, (history.size - fit).coerceAtLeast(0))
        val undoW = font.width(undoText) + 6
        // Aligned columns: time, who, action, then folder and id.
        val timeW = font.width("00-00 00:00") + 6
        val whoW = (history.maxOf { font.width(it.who) } + 6).coerceAtMost(90)
        val actW = (history.maxOf { font.width(it.action) } + 6).coerceAtMost(60)
        var y = top
        for (c in history.drop(historyScroll).take(fit)) {
            val time = fmt.format(Instant.ofEpochMilli(c.time))
            val color = if (c.undone) 0x808080 else 0xFFFFFF
            val rowRight = r.right - undoW - 2
            val overRow = mx >= r.x && mx < rowRight && my >= y - 1 && my < y + pitch - 1
            if (overRow) g.fill(r.x, y - 1, rowRight, y + pitch - 2, 0x20FFFFFF)
            if (two) {
                g.drawString(font, time, r.x + 2, y, 0xA0A0A0, false)
                g.drawString(font, font.plainSubstrByWidth(c.who, rowRight - r.x - timeW - 2), r.x + 2 + timeW, y, color, false)
                g.drawString(font, font.plainSubstrByWidth("${c.action} ${c.folder} ${c.id}", r.w - 4), r.x + 2, y + rowH, 0xC0C0C0, false)
            } else {
                var x = r.x + 2
                g.drawString(font, time, x, y, 0xA0A0A0, false)
                x += timeW
                g.drawString(font, font.plainSubstrByWidth(c.who, whoW - 6), x, y, color, false)
                x += whoW
                g.drawString(font, font.plainSubstrByWidth(c.action, actW - 6), x, y, color, false)
                x += actW
                g.drawString(font, font.plainSubstrByWidth("${c.folder} ${c.id}", rowRight - x), x, y, if (c.undone) 0x808080 else 0xC0C0C0, false)
            }
            if (!c.undone && c.action != "undo") {
                val ux = r.right - undoW + 2
                val over = mx >= ux && mx < r.right && my >= y - 1 && my < y + rowH
                g.drawString(font, undoText, ux, y, if (over) 0xFFFF80 else 0xFFD050, false)
                if (over) g.renderTooltip(font, Component.translatable("screen.cobbleboosters.editor.history.tooltip"), mx, my)
                hits += EditorLayout.Rect(ux, y - 1, undoW, rowH) to {
                    // Shift-click forces it over later edits.
                    ClientEditor.send(if (hasShiftDown()) "undo_force" else "undo", id = ClientEditor.id ?: "", body = c.batch)
                }
            }
            // Click the row to open the entry it changed.
            if (c.id.isNotEmpty() && !(c.folder == e.folder && c.id == e.id)) {
                hits += EditorLayout.Rect(r.x, y - 1, rowRight - r.x, pitch) to { leave { openElsewhere(c.folder, c.id) } }
                if (overRow) g.renderTooltip(font, Component.translatable("screen.cobbleboosters.editor.history.open"), mx, my)
            }
            y += pitch
        }
    }

    override fun isPauseScreen() = false

    companion object {
        /** Kept while the game runs: fields or JSON, the dock folded, and which panel each dock section shows. */
        private var formMode = true
        private var dockFolded = false
        private val sectionChoice = HashMap<String, EditorLayout.Panel>()

        /** Folders whose entries have a card or booster preview. */
        private val PREVIEW_FOLDERS = setOf("trainer_card", "item_card", "meta_card", "booster")

        /** The folder dropdown's groups. */
        private val FOLDER_GROUPS = listOf(
            "screen.cobbleboosters.editor.folder.group.cards" to listOf("trainer_card", "item_card", "meta_card"),
            "screen.cobbleboosters.editor.folder.group.boosters" to listOf("booster", "booster_generator", "booster_source", "card_drop", "trader_offer"),
            "screen.cobbleboosters.editor.folder.group.effects" to listOf("rarity", "effect", "perk", "effect_pool", "species_rule"),
            "screen.cobbleboosters.editor.folder.group.sets" to listOf("set", "remap"),
        )

        /** Tools presets for the open folder: label and the command they fill in (`<id>` becomes the open entry). */
        private val FOLDER_PRESETS = mapOf(
            "effect" to
                listOf("Find effect" to "find effect <id>", "Retire effect" to "editor retire effect <id> none", "Reroll effect" to "reroll effect <id>"),
            "trainer_card" to listOf("Find card" to "find card <id>", "Give card" to "trainer <player> <id>", "Retire card" to "editor retire card <id> none"),
            "item_card" to listOf("Find card" to "find card <id>", "Give card" to "item_card <player> <id>", "Retire card" to "editor retire card <id> none"),
            "meta_card" to listOf("Find card" to "find card <id>", "Give card" to "meta <player> <id>", "Retire card" to "editor retire card <id> none"),
            "booster" to
                listOf(
                    "Test booster" to "test_booster <id> 100",
                    "Give booster" to "booster <player> <id>",
                    "Retire booster" to "editor retire booster <id> none"
                ),
            "set" to
                listOf(
                    "Find set" to "find set <id>",
                    "Player sets" to "sets <player>",
                    "Complete set" to "sets complete <player> <id>",
                    "Reset set" to "sets reset <player> <id>"
                ),
        )

        /** Commands that are a dry run without `confirm`. */
        /** Preview scales tried, largest first. */
        private val PREVIEW_SCALES = listOf(1f, 0.9f, 0.8f, 0.7f, 0.6f, 0.5f)

        /** Edits longer than this aren't sent for a draft preview. */
        private const val MAX_PREVIEW = 200_000

        private val CONFIRMABLE = listOf("editor retire ", "reroll ")

        /** The last 10 commands run from Tools, while the game runs. */
        private val TOOL_HISTORY = mutableListOf<String>()

        private val COMMON_PRESETS = listOf("Pool check" to "pools <species>", "Apply remaps" to "cards refresh", "Export folder" to "editor export folder")
    }
}
