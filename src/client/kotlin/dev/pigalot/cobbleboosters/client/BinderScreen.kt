package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.client.CobblemonClient
import dev.pigalot.cobbleboosters.binder.BinderLayout
import dev.pigalot.cobbleboosters.binder.BinderLayout.CENTRE_W
import dev.pigalot.cobbleboosters.binder.BinderLayout.CENTRE_X
import dev.pigalot.cobbleboosters.binder.BinderLayout.FRAME_BOTTOM
import dev.pigalot.cobbleboosters.binder.BinderLayout.FRAME_Y
import dev.pigalot.cobbleboosters.binder.BinderLayout.H
import dev.pigalot.cobbleboosters.binder.BinderLayout.HEADER_BOTTOM
import dev.pigalot.cobbleboosters.binder.BinderLayout.LEFT_W
import dev.pigalot.cobbleboosters.binder.BinderLayout.LEFT_X
import dev.pigalot.cobbleboosters.binder.BinderLayout.RIGHT_W
import dev.pigalot.cobbleboosters.binder.BinderLayout.RIGHT_X
import dev.pigalot.cobbleboosters.binder.BinderLayout.TOP
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.client.card.ModelArtBaker
import dev.pigalot.cobbleboosters.client.ui.Area
import dev.pigalot.cobbleboosters.client.ui.Canvas
import dev.pigalot.cobbleboosters.client.ui.GuiCanvas
import dev.pigalot.cobbleboosters.client.ui.ImageCanvas
import dev.pigalot.cobbleboosters.client.ui.Paint
import dev.pigalot.cobbleboosters.client.ui.PaintedTexture
import dev.pigalot.cobbleboosters.client.ui.Palette
import dev.pigalot.cobbleboosters.client.ui.ScaledContainerScreen
import dev.pigalot.cobbleboosters.client.ui.Shape
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.economy.BinderAddon
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.Perks
import dev.pigalot.cobbleboosters.effect.PlayerToggle
import dev.pigalot.cobbleboosters.effect.ToggleEffectPayload
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetActionPayload
import dev.pigalot.cobbleboosters.set.SetFill
import dev.pigalot.cobbleboosters.set.SetProgress
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/**
 * The binder screen (and the Card Cabinet), in Cobblemon's style: grey plates with light rims on a dark backing,
 * folder-tab steps, sunken wells, dot fills. Layout in [BinderLayout]; the static background is painted once into a
 * texture ([PaintedTexture]) and repainted only when what it shows changes; buttons and text are drawn every frame.
 *
 * Binder tab: trainer cards and equipped effects (left) | the open binder and inventory (centre) | party rows with their
 * item cards and the binder's add-ons (right). Collection tab: filters (left) | collection grid (centre) | one binder
 * page to move cards to and from, and the stored counts (right).
 */
class BinderScreen(menu: BinderMenu, inventory: Inventory, title: Component) :
    ScaledContainerScreen<BinderMenu>(menu, inventory, title, BinderLayout.W, BinderLayout.H) {

    private companion object {
        const val GRID_X = CENTRE_X + 8
        const val GRID_Y = FRAME_Y + 6
        const val GRID_COLS = 11
        const val GRID_ROWS = 7
        const val GRID_STEP = 18
        const val BODY = BinderLayout.BODY_TOP
        const val CABINET_RECESS = "Your cards"
        const val PREVIEW_SCALE = 6f

        /** Row height of the player's switches. */
        const val TOGGLE_PITCH = 11
        val LOWER = BinderLayout.LOWER_RIGHT_Y
    }

    private val background = PaintedTexture("binder")
    private lateinit var search: EditBox
    private val tab get() = menu.tab
    private val data get() = menu.data

    /** The Collection tab is offered: a section is on, and the binder has Collection Link (or this is a cabinet). */
    private val hasCollection get() = (data.personal || data.team) && (data.collectionTab || data.cabinet)

    // ---- rectangles (relative to the screen's top-left) ----------------------------------------------------------------

    private enum class TabId(val label: String, val icon: String) {
        BINDER("Binder", "card"),
        COLLECTION("Collection", "ball"),
        SETS("Sets", "star"),
        WORKSHOP("Workshop", "wrench"),
    }

    /** The Sets tab is offered: the server sent sets, and the binder has the Collection tab (or this is a cabinet). */
    private val hasSets get() = ClientSets.sets.isNotEmpty() && (data.collectionTab || data.cabinet)

    private fun tabs(): List<TabId> = if (data.cabinet) {
        // A cabinet is the collection alone, unless it has sets to show too.
        if (hasSets) listOfNotNull(TabId.COLLECTION.takeIf { hasCollection }, TabId.SETS) else emptyList()
    } else {
        buildList {
            add(TabId.BINDER)
            if (hasCollection) add(TabId.COLLECTION)
            if (hasSets) add(TabId.SETS)
            if (data.workshop) add(TabId.WORKSHOP)
        }
    }

    private fun tabRects(): List<Pair<TabId, Area>> {
        val list = tabs()
        return list.zip(tabRow(list.map { it.label }, CENTRE_X + CENTRE_W / 2, TOP + 7))
    }

    /** The dark recess in the centre header (holds the tabs, or the cabinet's title). */
    private fun recess(): Area {
        val rects = tabRects()
        val w = if (rects.isEmpty()) width(CABINET_RECESS, smallText) + 16 else rects.last().second.let { it.x + it.w } - rects.first().second.x + 8
        return Area(CENTRE_X + CENTRE_W / 2 - w / 2, TOP + 5, w, HEADER_BOTTOM - TOP - 4)
    }

    private val prevPage = Area(CENTRE_X + 36, FRAME_BOTTOM + 1, 16, 9)
    private val nextPage = Area(CENTRE_X + CENTRE_W - 52, FRAME_BOTTOM + 1, 16, 9)

    /** The red button in the bottom-right corner: Workshop on the Binder tab, Deposit cards on the Collection tab. */
    private val cornerButton = Area(RIGHT_X + 4, H - 3 - 4 - 13, RIGHT_W - 8, 13)
    private val stripPrev = Area(RIGHT_X + RIGHT_W - 31, TOP + 6, 13, 9)
    private val stripNext = Area(RIGHT_X + RIGHT_W - 16, TOP + 6, 13, 9)
    private val sectionPersonal = Area(LEFT_X + 4, BODY + 17, LEFT_W - 8, 12)
    private val sectionTeam = Area(LEFT_X + 4, BODY + 31, LEFT_W - 8, 12)
    private val searchBox = Area(LEFT_X + 4, BODY + 47, LEFT_W - 8, 13)
    private val filterButtons = (0 until 4).map { Area(LEFT_X + 4, BODY + 79 + it * 14, LEFT_W - 8, 12) }

    // ---- setup ----------------------------------------------------------------------------------------------------------

    override fun init() {
        super.init()
        val searchText = Component.translatable("screen.cobbleboosters.collection.search")
        search = addSearch(searchBox, searchText, searchText, ClientCollection.search) {
            ClientCollection.search = it
            ClientCollection.page = 0
        }
        search.visible = tab == BinderMenu.Tab.COLLECTION
    }

    override fun removed() {
        super.removed()
        background.release()
    }

    private fun press(button: Int) {
        pressButton(button)
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
    }

    // ---- what the binder is -----------------------------------------------------------------------------------------

    private val tierColor: Int get() = (CardDisplayRegistry.binderTier(data.tier)?.color ?: 0x6A5A70) or (0xFF shl 24)

    /** The tier colour toned towards light grey, for the title text and book icon. */
    private val tierText: Int get() = Palette.shade(Palette.lerp(tierColor, Palette.LIGHT, 0.3f), 0.95f)

    /** The binder stack being viewed (client copy): in its inventory slot, or worn. */
    private fun binderStack(): ItemStack? {
        val player = minecraft?.player ?: return null
        return if (data.lockedSlot >= 0) player.inventory.getItem(data.lockedSlot) else ActiveCardEffects.wornBinder(player)
    }

    /** The binder stack, looked up once per frame (in [renderBg], which runs first) rather than at every use. */
    private var viewed: ItemStack? = null

    private var addonCache: Pair<Int, List<BinderAddon>>? = null

    /** Every add-on, cheapest binder tier first, then by name. Cached until the server sends new data. */
    private fun addonsInOrder(): List<BinderAddon> {
        addonCache?.let { (rev, list) -> if (rev == ClientCollection.dataRevision) return list }
        val tiers = BinderTiers.all().map { it.id }
        val list = CardDataManager.economy.addons.values.sortedWith(compareBy({ a -> a.minTier?.let { tiers.indexOf(it) } ?: -1 }, { it.name }))
        addonCache = ClientCollection.dataRevision to list
        return list
    }

    private fun fittedAddons(): List<ResourceLocation> = viewed?.getOrDefault(ModComponents.BINDER_ADDONS, emptyList()) ?: emptyList()

    /** The Equipped list's rows (text cut to fit, colour), worked out again only when the summary or text size changes. */
    private var effectRows: Triple<Any, Float, List<Pair<String, Int>>>? = null

    private fun effectRows(s: Float): List<Pair<String, Int>> {
        val summary = ClientCollection.summary
        effectRows?.let { (key, scale, rows) -> if (key === summary && scale == s) return rows }
        val rows = summary.effects.mapIndexed { i, e ->
            // Switched off, or waiting for room under the effect limit: greyed out.
            val color = if (effectState(i) != 0) 0xFF6E6E6E.toInt() else effectColor(e.effect)
            fit(CardDisplayRegistry.effectLine(e.effect, e.value).string, LEFT_W - 26, s) to color
        }
        effectRows = Triple(summary, s, rows)
        return rows
    }

    /** The Equipped line [i]'s state: 0 active, 1 switched off, 2 waiting under the effect limit. */
    private fun effectState(i: Int): Int = ClientCollection.summary.states.getOrElse(i) { 0 }

    /** The Equipped line under ([x], [y]) in screen-local coordinates, if it is an effect (not "+N more"). */
    private fun effectLineAt(x: Double, y: Double): Int? {
        val lines = ClientCollection.summary.effects
        if (x < LEFT_X + 9 || x >= LEFT_X + LEFT_W - 4 || y < effectsTop()) return null
        val i = ((y - effectsTop()) / effectsPitch()).toInt()
        val shownCount = if (lines.size > effectsRoom()) effectsRoom() - 1 else lines.size
        return i.takeIf { it < shownCount }
    }

    private fun partyFilled(): List<Boolean> = (0 until 6).map { CobblemonClient.storage.party.get(it) != null }

    // ---- background ---------------------------------------------------------------------------------------------------

    private data class BgKey(
        val tab: BinderMenu.Tab,
        val tier: String,
        val pages: Int,
        val spread: Int,
        val trainers: Int,
        val items: Int,
        val workshop: Boolean,
        val cabinet: Boolean,
        val tabs: List<TabId>,
        val party: List<Boolean>,
        val effectsEnd: Int,
        val addons: List<ResourceLocation>,
        val stripPage: Int,
        val title: String,
        val pixelScale: Int,
        val tierColor: Int,
        val dataRevision: Int,
    )

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        viewed = binderStack()
        val key = BgKey(
            tab, data.tier, data.pages, menu.spread, data.trainerSlots, data.itemSlots, data.workshop, data.cabinet, tabs(),
            partyFilled(), effectsEnd(), fittedAddons(), menu.stripPage, title.string, pixelScale, tierColor, ClientCollection.dataRevision,
        )
        background.draw(g, leftPos, topPos, key, BinderLayout.W, BinderLayout.H) { paintBackground(it) }

        val c = GuiCanvas(g, leftPos, topPos)
        val mx = (mouseX - leftPos).toDouble()
        val my = (mouseY - topPos).toDouble()
        for ((t, r) in tabRects()) {
            val on = (t == TabId.BINDER && tab == BinderMenu.Tab.BINDER) ||
                (t == TabId.COLLECTION && tab == BinderMenu.Tab.COLLECTION) ||
                (t == TabId.SETS && tab == BinderMenu.Tab.SETS)
            button(g, c, r, t.label, t.icon, if (on) Paint.Button.ON else Paint.Button.GREY, r.has(mx, my))
        }
        when (tab) {
            BinderMenu.Tab.BINDER -> binderButtons(g, c, mx, my)
            BinderMenu.Tab.COLLECTION -> collectionButtons(g, c, mx, my)
            BinderMenu.Tab.SETS -> setsButtons(g, c, mx, my)
        }
    }

    private fun binderButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val canPrev = menu.spread > 0
        val canNext = menu.spread < menu.spreads - 1
        navButtons(g, c, mx, my, canPrev, canNext)
        if (data.workshop) button(g, c, cornerButton, "Workshop", "wrench", Paint.Button.RED, cornerButton.has(mx, my), bold = true)
        // The player's switches: everything on unless they turned it off.
        val disabled = ClientWallet.wallet.disabled
        for ((t, r) in toggleRows()) {
            val on = !t.isOff(disabled)
            toggleRow(g, c, r, "${t.label}: ${if (on) "On" else "Off"}", true, on, r.has(mx, my))
        }
    }

    private fun collectionButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val list = ClientCollection.filtered(menu.teamSection)
        val pages = maxOf(1, (list.size + GRID_COLS * GRID_ROWS - 1) / (GRID_COLS * GRID_ROWS))
        ClientCollection.page = ClientCollection.page.coerceIn(0, pages - 1)
        navButtons(g, c, mx, my, ClientCollection.page > 0, ClientCollection.page < pages - 1)
        val cc = ClientCollection.contents
        if (data.personal) {
            val label = "Personal ${cc.personal.size}/${cc.limits.getOrElse(0) { 0 }}"
            button(g, c, sectionPersonal, label, null, if (!menu.teamSection) Paint.Button.ON else Paint.Button.GREY, sectionPersonal.has(mx, my))
        }
        if (data.team) {
            val name = fit(data.teamName.ifEmpty { "Team" }, 60, smallText)
            val label = "$name ${cc.team.size}/${cc.limits.getOrElse(1) { 0 }}"
            button(g, c, sectionTeam, label, null, if (menu.teamSection) Paint.Button.ON else Paint.Button.GREY, sectionTeam.has(mx, my))
        }
        val labels = listOf(
            "Kind: ${ClientCollection.kind.label}",
            "Rarity: ${ClientCollection.rarityLabel()}",
            "Effect: ${ClientCollection.effect.label}",
            "Sort: ${ClientCollection.sort.label}",
        )
        filterButtons.forEachIndexed { i, r -> button(g, c, r, fit(labels[i], r.w - 6, smallText), null, Paint.Button.GREY, r.has(mx, my)) }
        if (!data.cabinet) {
            arrowButton(c, stripPrev, "left", 4, menu.stripPage > 0, stripPrev.has(mx, my))
            arrowButton(c, stripNext, "right", 5, menu.stripPage < data.pages - 1, stripNext.has(mx, my))
        }
        button(g, c, cornerButton, "Deposit cards", "box", Paint.Button.RED, cornerButton.has(mx, my))
    }

    private fun navButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double, canPrev: Boolean, canNext: Boolean) {
        arrowButton(c, prevPage, "left", 6, canPrev, prevPage.has(mx, my))
        arrowButton(c, nextPage, "right", 6, canNext, nextPage.has(mx, my))
    }

    // ---- static background ------------------------------------------------------------------------------------------

    private fun paintBackground(c: ImageCanvas) {
        val extra = mutableListOf<Shape>()
        paintTitleTab(c, extra)
        paintHeader(c)
        paintCentre(c, extra)
        when (tab) {
            BinderMenu.Tab.BINDER -> {
                paintTrainerAndEffects(c)
                paintParty(c, extra)
                paintAddons(c, extra)
            }
            BinderMenu.Tab.COLLECTION -> {
                paintFilters(c)
                paintStrip(c, extra)
                paintStored(c, extra)
            }
            BinderMenu.Tab.SETS -> paintSets(c, extra)
        }
        Paint.backing(c, 2, extra)
    }

    private fun titleText(): Component = if (data.cabinet) title else Component.literal(title.string)

    private fun paintTitleTab(c: Canvas, extra: MutableList<Shape>) {
        val tw = 15 + width(titleText()) + 5
        // The backing rises behind the tab as its own longer dark tab, then steps down.
        extra += Shape.polygon(
            LEFT_X + tw - 4 to TOP + 1,
            LEFT_X + tw + 16 to TOP + 1,
            LEFT_X + tw + 19 to TOP + 6,
            LEFT_X + LEFT_W + 2 to TOP + 6,
            LEFT_X + LEFT_W + 2 to HEADER_BOTTOM,
            LEFT_X + tw - 4 to HEADER_BOTTOM,
        )
        Paint.plate(
            c,
            Shape.polygon(
                LEFT_X to TOP,
                LEFT_X + tw to TOP,
                LEFT_X + tw + 3 to TOP + 5,
                LEFT_X + LEFT_W to TOP + 5,
                LEFT_X + LEFT_W to HEADER_BOTTOM,
                LEFT_X to HEADER_BOTTOM,
            ),
            0xFF828282.toInt(),
            0xFF6E6E6E.toInt(),
        )
        Paint.icon(c, if (data.cabinet) "box" else "book", LEFT_X + 5, TOP + 3, if (data.cabinet) Palette.LIGHT else tierText)
    }

    private fun paintHeader(c: Canvas) {
        Paint.plate(
            c,
            Shape.polygon(
                CENTRE_X + 4 to TOP + 2,
                CENTRE_X + CENTRE_W - 4 to TOP + 2,
                CENTRE_X + CENTRE_W to TOP + 6,
                CENTRE_X + CENTRE_W to HEADER_BOTTOM,
                CENTRE_X to HEADER_BOTTOM,
                CENTRE_X to TOP + 6,
            ),
            0xFF838383.toInt(),
            0xFF6C6C6C.toInt(),
        )
        val r = recess()
        Shape.polygon(r.x to r.y, r.x + r.w to r.y, r.x + r.w + 5 to HEADER_BOTTOM + 1, r.x - 5 to HEADER_BOTTOM + 1).fill(c, Palette.BACK)
        Shape.polygon(r.x + 1 to r.y + 1, r.x + r.w - 1 to r.y + 1, r.x + r.w + 3 to HEADER_BOTTOM + 1, r.x - 3 to HEADER_BOTTOM + 1)
            .gradient(c, 0xFF242424.toInt(), 0xFF2C2C2C.toInt())
        Paint.dots(c, CENTRE_X + 6, TOP + 8, r.x - 8 - (CENTRE_X + 6) - 4, 9, 0xFF5C5C5C.toInt())
        val rx = r.x + r.w + 9
        Paint.dots(c, rx, TOP + 8, CENTRE_X + CENTRE_W - 6 - rx, 9, 0xFF5C5C5C.toInt())
    }

    private fun paintCentre(c: Canvas, extra: MutableList<Shape>) {
        val fb = FRAME_BOTTOM
        Paint.plate(
            c,
            Shape.polygon(
                CENTRE_X to FRAME_Y,
                CENTRE_X + CENTRE_W to FRAME_Y,
                CENTRE_X + CENTRE_W to fb - 8,
                CENTRE_X + CENTRE_W - 8 to fb,
                CENTRE_X + 8 to fb,
                CENTRE_X to fb - 8,
            ),
        )
        if (tab == BinderMenu.Tab.BINDER) paintBinder(c) else paintGrid(c)

        // Lower plate (behind the page tab and the inventory), backing in the frame's notches, the page tab.
        val lo = fb + 2
        extra += Shape.box(CENTRE_X - 2, fb - 10, CENTRE_W + 4, 18)
        Paint.plate(
            c,
            Shape.polygon(
                CENTRE_X to lo + 6,
                CENTRE_X + 6 to lo,
                CENTRE_X + CENTRE_W - 6 to lo,
                CENTRE_X + CENTRE_W to lo + 6,
                CENTRE_X + CENTRE_W to H - 3,
                CENTRE_X to H - 3,
            ),
        )
        Paint.plate(
            c,
            Shape.polygon(CENTRE_X + 26 to fb - 1, CENTRE_X + CENTRE_W - 26 to fb - 1, CENTRE_X + CENTRE_W - 32 to fb + 12, CENTRE_X + 32 to fb + 12),
            0xFF747474.toInt(),
            0xFF5E5E5E.toInt(),
        )
        // Inventory: Cobblemon's light container panel, dots either side on the lower plate.
        val px = BinderLayout.INV_PANEL_X
        val py = BinderLayout.INV_PANEL_Y
        Paint.plate(c, Shape.box(px, py, BinderLayout.INV_PANEL_W, H - 3 - py, 2), 0xFFD6D6D6.toInt(), 0xFFBABABA.toInt(), Palette.WHITE)
        for (row in 0 until 3) for (col in 0 until 9) Paint.slot(c, BinderLayout.INV_X + col * 18, BinderLayout.INV_Y + row * 18)
        for (col in 0 until 9) Paint.slot(c, BinderLayout.INV_X + col * 18, BinderLayout.INV_Y + 58)
        Paint.dots(c, CENTRE_X + 4, py + 2, px - 4 - (CENTRE_X + 4), H - 9 - py, Palette.DOTS_ON_PLATE)
        val rx = px + BinderLayout.INV_PANEL_W + 4
        Paint.dots(c, rx, py + 2, CENTRE_X + CENTRE_W - 4 - rx, H - 9 - py, Palette.DOTS_ON_PLATE)
    }

    private fun paintBinder(c: Canvas) {
        val tier = tierColor
        Paint.plate(
            c,
            Shape.box(BinderLayout.COVER_X, BinderLayout.COVER_Y, BinderLayout.COVER_W, BinderLayout.COVER_H, 3),
            Palette.shade(tier, 0.62f),
            Palette.shade(tier, 0.45f),
            tier,
        )
        for (p in 0..1) {
            val page = menu.spread * 2 + p
            val x = BinderLayout.pageX(p)
            if (page < data.pages) {
                Paint.sunk(c, Shape.box(x, BinderLayout.PAGE_Y, BinderLayout.PAGE_W, BinderLayout.PAGE_H, 1))
                for (cell in 0 until 9) Paint.sleeve(c, BinderLayout.pocketX(p, cell), BinderLayout.pocketY(cell), BinderLayout.CARD_W, BinderLayout.CARD_H)
            } else {
                // No page here (odd page count): the inside of the cover, with a watermark.
                Paint.sunk(
                    c,
                    Shape.box(x, BinderLayout.PAGE_Y, BinderLayout.PAGE_W, BinderLayout.PAGE_H, 1),
                    Palette.shade(tier, 0.26f),
                    Palette.shade(tier, 0.42f),
                )
                Paint.watermark(c, x + BinderLayout.PAGE_W / 2, BinderLayout.PAGE_Y + BinderLayout.PAGE_H / 2, 24, Palette.shade(tier, 0.5f))
            }
        }
        val sx = BinderLayout.pageX(0) + BinderLayout.PAGE_W
        c.rect(sx, BinderLayout.PAGE_Y, BinderLayout.SPINE_W, BinderLayout.PAGE_H, Palette.shade(tier, 0.3f))
        for (i in 0 until 4) {
            Paint.plate(
                c,
                Shape.box(sx + 1, BinderLayout.PAGE_Y + 12 + i * 30, BinderLayout.SPINE_W - 2, 6, 2),
                0xFFDCDCDC.toInt(),
                0xFF969696.toInt(),
                Palette.WHITE
            )
        }
    }

    private fun paintGrid(c: Canvas) {
        Paint.sunk(c, Shape.box(GRID_X - 2, GRID_Y - 2, GRID_COLS * GRID_STEP + 2, GRID_ROWS * GRID_STEP + 2, 1))
        for (r in 0 until GRID_ROWS) {
            for (col in 0 until GRID_COLS) {
                val x = GRID_X + col * GRID_STEP
                val y = GRID_Y + r * GRID_STEP
                c.rect(x, y, 16, 16, 0xFF343434.toInt())
                c.rect(x, y + 15, 16, 1, 0xFF3E3E3E.toInt())
                c.rect(x, y, 16, 1, 0xFF2C2C2C.toInt())
            }
        }
    }

    private fun paintTrainerAndEffects(c: Canvas) {
        val n = data.trainerSlots
        val ty = BinderLayout.TRAINER_Y
        val th = BinderLayout.trainerWellH(n)
        Paint.plate(c, Shape.box(LEFT_X, ty, LEFT_W, th, 3, "tl tr"))
        Paint.titleBar(c, LEFT_X + 4, ty + 3, LEFT_W - 8, "person")
        Paint.sunk(c, Shape.box(LEFT_X + 4, ty + 15, LEFT_W - 8, th - 18, 1))
        for (i in 0 until n) {
            Paint.sleeve(c, BinderLayout.trainerX(i, n), BinderLayout.trainerY(i), BinderLayout.TRAINER_CARD_W, BinderLayout.TRAINER_CARD_H)
        }
        // Separator band: the backing cutting between the two plates, with Cobblemon's chip and dots.
        val by = ty + th + BinderLayout.GAP
        c.rect(LEFT_X, by, LEFT_W, 8, 0xFF242424.toInt())
        Paint.button(c, LEFT_X + 2, by + 1, 8, 7, Paint.Button.GREY)
        Paint.dots(c, LEFT_X + 14, by + 3, LEFT_W - 18, 2, 0xFF3C3C3C.toInt())
        // Equipped effects: plate with a stepped left edge, title bar, list well.
        val py = by + 10
        Paint.plate(
            c,
            Shape.polygon(
                LEFT_X to py,
                LEFT_X + LEFT_W to py,
                LEFT_X + LEFT_W to H - 9,
                LEFT_X + LEFT_W - 6 to H - 3,
                LEFT_X + 6 to H - 3,
                LEFT_X + 6 to H - 36,
                LEFT_X to H - 48,
            ),
        )
        Paint.titleBar(c, LEFT_X + 4, py + 4, LEFT_W - 8, "spark")
        Paint.sunk(c, Shape.box(LEFT_X + 9, py + 18, LEFT_W - 13, H - 3 - py - 22, 2))
        // A rule above the switches at the foot of the well.
        c.rect(LEFT_X + 12, togglesTop() - 3, LEFT_W - 19, 1, 0xFF3A3A3A.toInt())
        // The watermark goes only where the list leaves dead space.
        val markY = togglesTop() - 22
        if (effectsEnd() < markY - 20) Paint.watermark(c, LEFT_X + LEFT_W / 2 + 4, markY, 18, 0xFF3A3A3A.toInt())
    }

    /** Where the player's switches (card spawns, potion effects, wild changes) start, at the foot of the Equipped well. */
    private fun togglesTop(): Int = H - 7 - 2 - PlayerToggle.entries.size * TOGGLE_PITCH

    private fun toggleRows(): List<Pair<PlayerToggle, Area>> =
        PlayerToggle.entries.map { it to Area(LEFT_X + 13, togglesTop() + it.ordinal * TOGGLE_PITCH, LEFT_W - 20, TOGGLE_PITCH) }

    /** Where the equipped-effects list starts, its line pitch, how many lines fit, and where the shown lines end. */
    private fun effectsTop(): Int = BinderLayout.TRAINER_Y + BinderLayout.trainerWellH(data.trainerSlots) + BinderLayout.GAP + 10 + 21
    private fun effectsPitch(): Int = if (smallText < 1f) 9 else 10
    private fun effectsRoom(): Int = (togglesTop() - 5 - effectsTop()) / effectsPitch()
    private fun effectsEnd(): Int = effectsTop() + minOf(ClientCollection.summary.effects.size, effectsRoom()) * effectsPitch()

    private fun paintParty(c: Canvas, extra: MutableList<Shape>) {
        partyPlate(c, extra)
        val filled = partyFilled()
        for (i in 0 until 6) {
            val y = BinderLayout.partyY(i)
            val row = Shape.polygon(
                RIGHT_X + 4 to y + 2,
                RIGHT_X + 6 to y,
                RIGHT_X + RIGHT_W - 22 to y,
                RIGHT_X + RIGHT_W - 22 to y + BinderLayout.PARTY_ROW_H,
                RIGHT_X + 6 to y + BinderLayout.PARTY_ROW_H,
                RIGHT_X + 4 to y + BinderLayout.PARTY_ROW_H - 2,
            )
            if (filled[i]) {
                Paint.plate(c, row, 0xFF7C7C7C.toInt(), 0xFF626262.toInt())
                Paint.sunk(c, Shape.box(RIGHT_X + 6, y + 2, 19, 16, 1))
            } else {
                Paint.sunk(c, row, 0xFF383838.toInt(), 0xFF3E3E3E.toInt())
                Paint.watermark(c, RIGHT_X + 15, y + 10, 6, 0xFF4A4A4A.toInt())
            }
            if (i < data.itemSlots) {
                Paint.sleeve(c, BinderLayout.itemCardX(), BinderLayout.itemCardY(i), BinderLayout.ITEM_CARD_W, BinderLayout.ITEM_CARD_H)
            } else {
                Paint.sunk(
                    c,
                    Shape.box(BinderLayout.itemCardX() - 2, BinderLayout.itemCardY(i) - 2, BinderLayout.ITEM_CARD_W + 4, BinderLayout.ITEM_CARD_H + 4, 1),
                    0xFF3A3A3A.toInt(),
                    0xFF3A3A3A.toInt()
                )
            }
        }
    }

    /** The right column's upper plate: low on the left where the title sits on the backing, raised on the right. */
    private fun partyPlate(c: Canvas, extra: MutableList<Shape>, raised: Int = 24) {
        val fb = FRAME_BOTTOM
        extra += Shape.box(RIGHT_X - 2, TOP, RIGHT_W - raised, HEADER_BOTTOM - TOP)
        Paint.plate(
            c,
            Shape.polygon(
                RIGHT_X to HEADER_BOTTOM - 3,
                RIGHT_X + RIGHT_W - raised - 6 to HEADER_BOTTOM - 3,
                RIGHT_X + RIGHT_W - raised to TOP + 3,
                RIGHT_X + RIGHT_W to TOP + 3,
                RIGHT_X + RIGHT_W to fb,
                RIGHT_X + 12 to fb,
                RIGHT_X + 8 to fb - 8,
                RIGHT_X to fb - 8,
            ),
        )
        Paint.icon(c, if (tab == BinderMenu.Tab.BINDER) "ball" else "card", RIGHT_X + 4, TOP + 6, Palette.LIGHT)
        extra += Shape.box(RIGHT_X - 4, fb - 10, 20, LOWER - fb + 12)
    }

    private fun paintAddons(c: Canvas, extra: MutableList<Shape>) {
        val y = LOWER
        Paint.plate(c, Shape.box(RIGHT_X, y, RIGHT_W, H - 3 - y))
        Paint.titleBar(c, RIGHT_X + 3, y + 3, RIGHT_W - 6, "plug")
        val all = addonsInOrder()
        val fitted = fittedAddons().toSet()
        all.forEachIndexed { i, a ->
            val ly = y + 17 + i * 9
            if (a.id in fitted) {
                Paint.button(c, RIGHT_X + 6, ly, 6, 6, Paint.Button.GREY)
                c.rect(RIGHT_X + 7, ly + 1, 4, 3, a.color or (0xFF shl 24))
            } else {
                Paint.sunk(c, Shape.box(RIGHT_X + 6, ly, 6, 6), 0xFF505050.toInt(), 0xFF555555.toInt())
            }
        }
        val listEnd = y + 17 + all.size * 9 + 2
        val bottom = if (data.workshop) cornerButton.y - 4 else H - 7
        if (bottom - listEnd > 3) Paint.dots(c, RIGHT_X + 6, listEnd, RIGHT_W - 12, bottom - listEnd, Palette.DOTS_ON_PLATE)
    }

    private fun paintFilters(c: Canvas) {
        Paint.plate(
            c,
            Shape.polygon(
                LEFT_X to BODY,
                LEFT_X + LEFT_W to BODY,
                LEFT_X + LEFT_W to H - 9,
                LEFT_X + LEFT_W - 6 to H - 3,
                LEFT_X + 6 to H - 3,
                LEFT_X + 6 to H - 36,
                LEFT_X to H - 48,
            ),
        )
        Paint.titleBar(c, LEFT_X + 4, BODY + 3, LEFT_W - 8, "ball")
        Paint.sunk(c, Shape.box(searchBox.x, searchBox.y, searchBox.w, searchBox.h, 1), 0xFF1E1E1E.toInt(), 0xFF2A2A2A.toInt())
        Paint.icon(c, "search", searchBox.x + 3, searchBox.y + 3, Palette.LIGHT)
        Paint.titleBar(c, LEFT_X + 4, BODY + 65, LEFT_W - 8, "spark")
        val hintsY = filterButtons.last().y + 18
        Paint.sunk(c, Shape.box(LEFT_X + 9, hintsY, LEFT_W - 13, H - 3 - hintsY - 4, 2))
        Paint.watermark(c, LEFT_X + LEFT_W / 2 + 4, H - 30, 18, 0xFF3A3A3A.toInt())
    }

    private fun paintStrip(c: Canvas, extra: MutableList<Shape>) {
        partyPlate(c, extra, if (data.cabinet) 24 else 34)
        val well = previewWell()
        Paint.sunk(c, Shape.box(well.x, well.y, well.w, well.h, 1))
        if (data.cabinet) {
            Paint.watermark(c, well.x + well.w / 2, well.y + well.h / 2, 26, 0xFF3A3A3A.toInt())
            return
        }
        if (menu.stripPage < data.pages) {
            for (cell in 0 until 9) Paint.sleeve(c, BinderLayout.stripX(cell), BinderLayout.stripY(cell), BinderLayout.CARD_W, BinderLayout.CARD_H)
        }
    }

    /** The right column's well: the strip's page, or the Cabinet's card preview. */
    private fun previewWell(): Area = if (data.cabinet) {
        Area(RIGHT_X + 4, BODY + 2, RIGHT_W - 8, FRAME_BOTTOM - 12 - (BODY + 2))
    } else {
        Area(RIGHT_X + 4, BODY + 2, RIGHT_W - 8, BinderLayout.POCKET_STEP_Y * 2 + BinderLayout.CARD_H + 16)
    }

    private fun paintStored(c: Canvas, extra: MutableList<Shape>) {
        val y = LOWER
        Paint.plate(c, Shape.box(RIGHT_X, y, RIGHT_W, H - 3 - y))
        Paint.titleBar(c, RIGHT_X + 3, y + 3, RIGHT_W - 6, "box")
        val listEnd = y + 17 + 2 * 10 + 2
        val bottom = cornerButton.y - 4
        if (bottom - listEnd > 3) Paint.dots(c, RIGHT_X + 6, listEnd, RIGHT_W - 12, bottom - listEnd, Palette.DOTS_ON_PLATE)
    }

    // ---- card slots: drawn and hit-tested at card size --------------------------------------------------------------

    private class CardRect(val x: Int, val y: Int, val w: Int, val h: Int, val scale: Float)

    private fun cardRect(slot: Slot): CardRect? = when (slot.index) {
        in 0 until BinderMenu.SPREAD_SLOTS, in BinderMenu.MENU_STRIP until BinderMenu.MENU_STRIP + 9 ->
            CardRect(slot.x, slot.y, BinderLayout.CARD_W, BinderLayout.CARD_H, BinderLayout.CARD_SCALE)
        in BinderMenu.MENU_TRAINER until BinderMenu.MENU_TRAINER + BinderMenu.TRAINER_MAX ->
            CardRect(slot.x, slot.y, BinderLayout.TRAINER_CARD_W, BinderLayout.TRAINER_CARD_H, BinderLayout.TRAINER_SCALE)
        in BinderMenu.MENU_ITEMS until BinderMenu.MENU_ITEMS + BinderMenu.ITEM_SLOTS ->
            CardRect(slot.x, slot.y, BinderLayout.ITEM_CARD_W, BinderLayout.ITEM_CARD_H, 1f)
        else -> null
    }

    override fun renderSlot(g: GuiGraphics, slot: Slot) {
        val r = cardRect(slot) ?: return super.renderSlot(g, slot)
        val stack = slot.item
        if (stack.isEmpty) return
        val size = 16 * r.scale
        g.pose().pushPose()
        g.pose().translate(r.x + (r.w - size) / 2f, r.y + (r.h - size) / 2f, 0f)
        g.pose().scale(r.scale, r.scale, 1f)
        g.renderItem(stack, 0, 0)
        g.pose().popPose()
    }

    override fun isHovering(x: Int, y: Int, w: Int, h: Int, mouseX: Double, mouseY: Double): Boolean {
        if (w == 16 && h == 16) {
            val slot = menu.slots.firstOrNull { it.x == x && it.y == y && it.isActive && cardRect(it) != null }
            if (slot != null) {
                val r = cardRect(slot)!!
                return super.isHovering(r.x - 1, r.y - 1, r.w + 2, r.h + 2, mouseX, mouseY)
            }
        }
        return super.isHovering(x, y, w, h, mouseX, mouseY)
    }

    // ---- text and per-frame bits ------------------------------------------------------------------------------------

    override fun renderLabels(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val s = smallText
        // Hover highlight over card slots (vanilla's is off for them).
        hoveredSlot?.let { slot -> cardRect(slot)?.let { r -> g.fill(RenderType.guiOverlay(), r.x, r.y, r.x + r.w, r.y + r.h, 0x60FFFFFF) } }

        val tierTitle = if (data.cabinet) Palette.WHITE else tierText
        label(g, titleText(), LEFT_X + 15, TOP + 2, tierTitle, shadow = true)
        val sub = if (data.cabinet) "Card storage" else "${data.pages} page${if (data.pages == 1) "" else "s"} · ${data.pages * 9} pockets"
        label(g, fit(sub, LEFT_W - 10, s), LEFT_X + 6, TOP + 11, Palette.TEXT_DARK, s)
        if (tabRects().isEmpty()) {
            val r = recess()
            label(g, CABINET_RECESS, r.x + (r.w - width(CABINET_RECESS, s)) / 2, r.y + 5, Palette.LIGHT, s)
        }
        when (tab) {
            BinderMenu.Tab.BINDER -> binderLabels(g, s)
            BinderMenu.Tab.COLLECTION -> collectionLabels(g, s)
            BinderMenu.Tab.SETS -> setsLabels(g, s)
        }
    }

    private fun binderLabels(g: GuiGraphics, s: Float) {
        val summary = ClientCollection.summary
        val counts = summary.counts
        val ty = BinderLayout.TRAINER_Y
        titleAndCount(g, "Trainer", LEFT_X + 17, ty + 5, "${counts[2]}/${counts[3]}", LEFT_X + LEFT_W - 8, ty + 5, s)

        val by = ty + BinderLayout.trainerWellH(data.trainerSlots) + BinderLayout.GAP
        val py = by + 10
        titleAndCount(g, "Equipped", LEFT_X + 17, py + 6, "${counts[0]}/${counts[1]}", LEFT_X + LEFT_W - 8, py + 6, s)
        val listTop = effectsTop()
        val lineH = effectsPitch()
        val room = effectsRoom()
        val lines = effectRows(s)
        val shown = if (lines.size > room) lines.take(room - 1) else lines
        shown.forEachIndexed { i, (text, color) ->
            val y = listTop + i * lineH
            g.fill(LEFT_X + 13, y + 2, LEFT_X + 15, y + 4, color)
            label(g, text, LEFT_X + 17, y, color, s)
        }
        if (lines.size > shown.size) label(g, "+${lines.size - shown.size} more", LEFT_X + 17, listTop + shown.size * lineH, Palette.LIGHT, s)
        if (lines.isEmpty()) label(g, "Add cards to see", LEFT_X + 14, listTop, 0xFF8A8A8A.toInt(), s)

        // Page labels.
        for (p in 0..1) {
            val page = menu.spread * 2 + p
            if (page < data.pages) label(g, "Page ${page + 1}", BinderLayout.pageX(p) + 4, BinderLayout.PAGE_Y + 3, 0xFF8C8C8C.toInt(), s)
        }
        val left = menu.spread * 2 + 1
        val last = minOf(left + 1, data.pages)
        val nav = if (last == left) "Page $left of ${data.pages}" else "Pages $left-$last of ${data.pages}"
        label(g, nav, CENTRE_X + CENTRE_W / 2 - width(nav, s) / 2, FRAME_BOTTOM + 2, Palette.WHITE, s, shadow = true)

        // Party: title on the backing, names and levels, portraits.
        label(g, bold("Party"), RIGHT_X + 14, TOP + 5, Palette.WHITE)
        val party = CobblemonClient.storage.party
        val size = (0 until 6).count { party.get(it) != null }
        label(g, "$size/6", RIGHT_X + RIGHT_W - 20, TOP + 8, Palette.TEXT_DARK, s)
        for (i in 0 until 6) {
            val mon = party.get(i) ?: continue
            val y = BinderLayout.partyY(i)
            label(g, fit(mon.getDisplayName(false).string, RIGHT_W - 52, s), RIGHT_X + 28, y + 3, Palette.WHITE, s, shadow = true)
            label(g, "Lv.${mon.level}", RIGHT_X + 28, y + 12, Palette.TEXT_DARK, s)
            portrait(g, mon.species.resourceIdentifier, mon.shiny, RIGHT_X + 7, y + 3, 17, 14)
        }

        // Add-ons.
        val ay = LOWER
        val all = addonsInOrder()
        val fitted = fittedAddons().toSet()
        titleAndCount(g, "Add-ons", RIGHT_X + 15, ay + 5, "${all.count { it.id in fitted }}/${all.size}", RIGHT_X + RIGHT_W - 6, ay + 5, s)
        all.forEachIndexed { i, a ->
            val name = BinderAddonItem.name(a.id).string
            val have = a.id in fitted
            label(g, fit(name, RIGHT_W - 20, s), RIGHT_X + 15, ay + 17 + i * 9, if (have) Palette.WHITE else 0xFF4E4E4E.toInt(), s, shadow = have)
        }
    }

    /** Baked art of a party Pokémon, fitted into a portrait box (render-target images are upside down). */
    private fun portrait(g: GuiGraphics, species: ResourceLocation, shiny: Boolean, x: Int, y: Int, w: Int, h: Int) {
        val art = ModelArtBaker.art(species, shiny) ?: return
        val aspect = CardStyle.art.w / CardStyle.art.h
        val dw = minOf(w.toFloat(), h * aspect)
        val dh = dw / aspect
        g.pose().pushPose()
        g.pose().translate(x + (w - dw) / 2f, y + (h + dh) / 2f, 0f)
        g.pose().scale(dw, -dh, 1f)
        g.blit(art, 0, 0, 1, 1, 0f, 0f, 1, 1, 1, 1)
        g.pose().popPose()
    }

    private fun effectColor(id: ResourceLocation): Int = CardStatusText.effectColor(id) or (0xFF shl 24)

    private fun collectionLabels(g: GuiGraphics, s: Float) {
        label(g, bold("Collection"), LEFT_X + 17, BODY + 6, Palette.WHITE, s)
        label(g, bold("Filters"), LEFT_X + 17, BODY + 68, Palette.WHITE, s)
        val hintsY = filterButtons.last().y + 18
        val hints = listOf("Click a card to take it.", "Click empty space to", "store what you carry.", "Shift-click stores too.")
        hints.forEachIndexed { i, h -> label(g, fit(h, LEFT_W - 20, s), LEFT_X + 13, hintsY + 4 + i * 9, 0xFF9A9A9A.toInt(), s) }

        val list = ClientCollection.filtered(menu.teamSection)
        val pages = maxOf(1, (list.size + GRID_COLS * GRID_ROWS - 1) / (GRID_COLS * GRID_ROWS))
        val nav = "Page ${ClientCollection.page + 1}/$pages · ${list.size} cards"
        label(g, nav, CENTRE_X + CENTRE_W / 2 - width(nav, s) / 2, FRAME_BOTTOM + 2, Palette.WHITE, s, shadow = true)

        if (!data.cabinet) {
            label(g, bold("Page ${menu.stripPage + 1}"), RIGHT_X + 14, TOP + 5, Palette.WHITE)
        } else {
            label(g, bold("Preview"), RIGHT_X + 14, TOP + 5, Palette.WHITE)
        }
        val cc = ClientCollection.contents
        val ay = LOWER
        label(g, bold("Stored"), RIGHT_X + 15, ay + 5, Palette.WHITE, s)
        var ly = ay + 17
        if (data.personal) {
            nameAndCount(g, "Personal", "${cc.personal.size}/${cc.limits.getOrElse(0) { 0 }}", ly, s)
            ly += 10
        }
        if (data.team) nameAndCount(g, data.teamName.ifEmpty { "Team" }, "${cc.team.size}/${cc.limits.getOrElse(1) { 0 }}", ly, s)
    }

    /** One line of the Stored panel: the section's name on the left, its count on the right. */
    private fun nameAndCount(g: GuiGraphics, name: String, count: String, y: Int, s: Float) {
        val right = RIGHT_X + RIGHT_W - 6
        val cw = width(count, s)
        label(g, count, right - cw, y, Palette.LIGHT, s)
        label(g, fit(name, right - cw - 4 - (RIGHT_X + 6), s), RIGHT_X + 6, y, Palette.WHITE, s, shadow = true)
    }

    override fun renderScaled(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
        // Sets gone on a reload: back to a tab that still exists.
        if (tab == BinderMenu.Tab.SETS && !hasSets) {
            press(if (hasCollection) BinderMenu.BUTTON_TAB_COLLECTION else BinderMenu.BUTTON_TAB_BINDER)
            return
        }
        if (tab == BinderMenu.Tab.SETS) return renderSets(g, mouseX, mouseY)
        if (tab != BinderMenu.Tab.COLLECTION) return
        if (data.cabinet) {
            previewCard(mouseX, mouseY)?.let { stack ->
                val w = previewWell()
                val size = 16 * PREVIEW_SCALE
                g.pose().pushPose()
                g.pose().translate(leftPos + w.x + (w.w - size) / 2f, topPos + w.y + (w.h - size) / 2f, 0f)
                g.pose().scale(PREVIEW_SCALE, PREVIEW_SCALE, 1f)
                g.renderItem(stack, 0, 0)
                g.pose().popPose()
            }
        }
        visibleEntries().forEachIndexed { i, (_, stack) ->
            val sx = leftPos + GRID_X + (i % GRID_COLS) * GRID_STEP
            val sy = topPos + GRID_Y + (i / GRID_COLS) * GRID_STEP
            g.renderItem(stack, sx, sy)
            if (mouseX >= sx && mouseX < sx + 16 && mouseY >= sy && mouseY < sy + 16) g.fill(RenderType.guiOverlay(), sx, sy, sx + 16, sy + 16, 0x60FFFFFF)
        }
    }

    /** The card under the mouse (collection grid or a slot), for the Cabinet's preview. */
    private fun previewCard(mouseX: Int, mouseY: Int): ItemStack? {
        val col = (mouseX - leftPos - GRID_X) / GRID_STEP
        val row = (mouseY - topPos - GRID_Y) / GRID_STEP
        if (mouseX >= leftPos + GRID_X && mouseY >= topPos + GRID_Y && col < GRID_COLS && row < GRID_ROWS) {
            visibleEntries().getOrNull(row * GRID_COLS + col)?.let { return it.second }
        }
        return hoveredSlot?.item?.takeIf { BinderMenu.isAnyCard(it) }
    }

    override fun renderOverlay(g: GuiGraphics, mouseX: Int, mouseY: Int, designX: Int, designY: Int) {
        // A shortened effect line shows its full text.
        if (tab == BinderMenu.Tab.BINDER && menu.carried.isEmpty) {
            val x = designX - leftPos
            val y = designY - topPos
            val lines = ClientCollection.summary.effects
            val i = (y - effectsTop()) / effectsPitch()
            // With more lines than room, the last row is "+N more", not an effect.
            val shownCount = if (lines.size > effectsRoom()) effectsRoom() - 1 else lines.size
            if (x in LEFT_X + 9 until LEFT_X + LEFT_W - 4 && y >= effectsTop() && i < shownCount) {
                val e = lines[i]
                val text = CardDisplayRegistry.effectLine(e.effect, e.value)
                // A perk shows its description and what it gives at this level.
                CardDisplayRegistry.perk(e.effect)?.let { perk ->
                    val tip = mutableListOf<Component>(text.copy().withStyle { it.withColor(perk.color) })
                    CardDisplayRegistry.perkDescription(e.effect)?.let { tip += it.withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC) }
                    perk.effectsAt(Perks.level(e.value)).forEach { x ->
                        tip +=
                            Component.literal("✦ ").append(CardDisplayRegistry.effectLine(x.effect, x.value)).withStyle { it.withColor(effectColor(x.effect)) }
                    }
                    tip += Component.literal("Already counted in the totals below").withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)
                    g.renderComponentTooltip(font, tip, mouseX, mouseY)
                    return
                }
                // A plain effect: its full text, and how to switch it.
                if (CardDisplayRegistry.perk(e.effect) == null) {
                    val counts = ClientCollection.summary.counts
                    val limit = counts.getOrElse(6) { 0 }
                    val tip = mutableListOf<Component>(text.copy().withStyle { it.withColor(effectColor(e.effect)) })
                    tip += when (effectState(i)) {
                        1 -> Component.literal("Off: click to switch on").withStyle(ChatFormatting.GRAY)
                        2 -> Component.literal("Waiting: the effect limit ($limit) is full").withStyle(ChatFormatting.GOLD)
                        else -> if (CardDisplayRegistry.effect(e.effect)?.curse == true) {
                            Component.literal("Curses can't be switched off").withStyle(ChatFormatting.DARK_RED)
                        } else {
                            Component.literal("Click to switch off").withStyle(ChatFormatting.DARK_GRAY)
                        }
                    }
                    if (limit > 0) tip += Component.literal("Effects in use: ${counts.getOrElse(7) { 0 }}/$limit").withStyle(ChatFormatting.DARK_GRAY)
                    g.renderComponentTooltip(font, tip, mouseX, mouseY)
                    return
                }
                if (width(text.string, smallText) > LEFT_W - 26) {
                    g.renderTooltip(font, text, mouseX, mouseY)
                    return
                }
            }
        }
        if (tab == BinderMenu.Tab.SETS && setsTooltip(g, mouseX, mouseY, designX - leftPos, designY - topPos)) return
        if (tab == BinderMenu.Tab.COLLECTION && menu.carried.isEmpty) {
            val col = (designX - leftPos - GRID_X) / GRID_STEP
            val row = (designY - topPos - GRID_Y) / GRID_STEP
            if (designX >= leftPos + GRID_X && designY >= topPos + GRID_Y && col < GRID_COLS && row < GRID_ROWS) {
                visibleEntries().getOrNull(row * GRID_COLS + col)?.let {
                    g.renderTooltip(font, it.second, mouseX, mouseY)
                    return
                }
            }
        }
        super.renderOverlay(g, mouseX, mouseY, designX, designY)
    }

    private fun visibleEntries(): List<Pair<Int, ItemStack>> {
        val per = GRID_COLS * GRID_ROWS
        val all = ClientCollection.filtered(menu.teamSection)
        val from = (ClientCollection.page * per).coerceIn(0, all.size)
        return all.subList(from, minOf(all.size, from + per))
    }

    // ---- input --------------------------------------------------------------------------------------------------------

    override fun onClick(x: Double, y: Double, button: Int): Boolean {
        val mx = x - leftPos
        val my = y - topPos
        for ((t, r) in tabRects()) {
            if (!r.has(mx, my)) continue
            when (t) {
                TabId.BINDER -> press(BinderMenu.BUTTON_TAB_BINDER)
                TabId.COLLECTION -> press(BinderMenu.BUTTON_TAB_COLLECTION)
                TabId.SETS -> {
                    press(BinderMenu.BUTTON_TAB_SETS)
                    shownSet()?.let { viewSet(it.id) }
                }
                TabId.WORKSHOP -> press(BinderMenu.BUTTON_WORKSHOP)
            }
            return true
        }
        if (tab == BinderMenu.Tab.SETS) return setsClick(mx, my, button) || super.onClick(x, y, button)
        if (tab == BinderMenu.Tab.BINDER) {
            when {
                prevPage.has(mx, my) && menu.spread > 0 -> press(BinderMenu.BUTTON_PREV)
                nextPage.has(mx, my) && menu.spread < menu.spreads - 1 -> press(BinderMenu.BUTTON_NEXT)
                data.workshop && cornerButton.has(mx, my) -> press(BinderMenu.BUTTON_WORKSHOP)
                toggleRows().any { it.second.has(mx, my) } ->
                    press(BinderMenu.BUTTON_TOGGLE + toggleRows().first { it.second.has(mx, my) }.first.ordinal)
                button == 0 &&
                    menu.carried.isEmpty &&
                    effectLineAt(mx, my)?.let { CardDisplayRegistry.perk(ClientCollection.summary.effects[it].effect) == null } == true -> {
                    ClientPlayNetworking.send(ToggleEffectPayload(ClientCollection.summary.effects[effectLineAt(mx, my)!!].effect))
                }
                else -> return super.onClick(x, y, button)
            }
            return true
        }
        if (search.mouseClicked(x, y, button)) {
            setFocused(search)
            return true
        }
        search.isFocused = false
        when {
            sectionPersonal.has(mx, my) && data.personal -> press(BinderMenu.BUTTON_SECTION_PERSONAL)
            sectionTeam.has(mx, my) && data.team -> press(BinderMenu.BUTTON_SECTION_TEAM)
            filterButtons[0].has(mx, my) ->
                ClientCollection.kind = ClientCollection.Kind.entries[(ClientCollection.kind.ordinal + 1) % ClientCollection.Kind.entries.size]
            filterButtons[1].has(mx, my) -> ClientCollection.nextRarity()
            filterButtons[2].has(mx, my) ->
                ClientCollection.effect =
                    ClientCollection.EffectGroup.entries[(ClientCollection.effect.ordinal + 1) % ClientCollection.EffectGroup.entries.size]
            filterButtons[3].has(mx, my) ->
                ClientCollection.sort = ClientCollection.Sort.entries[(ClientCollection.sort.ordinal + 1) % ClientCollection.Sort.entries.size]
            prevPage.has(mx, my) -> ClientCollection.page = maxOf(0, ClientCollection.page - 1)
            nextPage.has(mx, my) -> ClientCollection.page++
            !data.cabinet && stripPrev.has(mx, my) -> press(BinderMenu.BUTTON_STRIP_PREV)
            !data.cabinet && stripNext.has(mx, my) -> press(BinderMenu.BUTTON_STRIP_NEXT)
            cornerButton.has(mx, my) -> send(CollectionActionPayload.DEPOSIT_INVENTORY, -1, ItemStack.EMPTY)
            mx >= GRID_X && my >= GRID_Y && mx < GRID_X + GRID_COLS * GRID_STEP && my < GRID_Y + GRID_ROWS * GRID_STEP -> {
                val col = ((mx - GRID_X) / GRID_STEP).toInt()
                val row = ((my - GRID_Y) / GRID_STEP).toInt()
                val entry = visibleEntries().getOrNull(row * GRID_COLS + col)
                if (!menu.carried.isEmpty) {
                    send(CollectionActionPayload.STORE_CARRIED, -1, ItemStack.EMPTY)
                } else if (entry != null) {
                    send(CollectionActionPayload.TAKE, entry.first, entry.second)
                }
            }
            else -> return super.onClick(x, y, button)
        }
        return true
    }

    override fun onScroll(x: Double, y: Double, sx: Double, sy: Double): Boolean {
        val mx = x - leftPos
        val my = y - topPos
        if (tab == BinderMenu.Tab.COLLECTION && mx >= CENTRE_X && mx < CENTRE_X + CENTRE_W && my >= FRAME_Y && my < FRAME_BOTTOM) {
            ClientCollection.page = maxOf(0, ClientCollection.page - kotlin.math.sign(sy).toInt())
            return true
        }
        if (tab == BinderMenu.Tab.SETS && mx >= CENTRE_X && mx < CENTRE_X + CENTRE_W && my >= FRAME_Y && my < FRAME_BOTTOM) {
            ClientSets.page = (ClientSets.page - kotlin.math.sign(sy).toInt()).coerceIn(0, setPages() - 1)
            return true
        }
        if (tab == BinderMenu.Tab.SETS && mx >= LEFT_X && mx < LEFT_X + LEFT_W && my >= BODY) {
            ClientSets.listScroll = maxOf(0, ClientSets.listScroll - kotlin.math.sign(sy).toInt())
            return true
        }
        if (tab == BinderMenu.Tab.BINDER && mx >= CENTRE_X && mx < CENTRE_X + CENTRE_W && my >= FRAME_Y && my < FRAME_BOTTOM) {
            if (sy > 0 && menu.spread > 0) press(BinderMenu.BUTTON_PREV)
            if (sy < 0 && menu.spread < menu.spreads - 1) press(BinderMenu.BUTTON_NEXT)
            return true
        }
        return super.onScroll(x, y, sx, sy)
    }

    // ---- Sets tab ---------------------------------------------------------------------------------------------------
    // Sets list (left) | the set's numbered pockets (centre) | the hovered card, and the set's levels (right).

    private val setsPer get() = GRID_COLS * GRID_ROWS

    private fun shownSet(): ResolvedSet? = ClientSets.get(ClientSets.selected) ?: ClientSets.sets.values.firstOrNull()

    /** The server's view of [set], if it is the one it last sent. */
    private fun viewOf(set: ResolvedSet) = ClientSets.view?.takeIf { it.set == set.id }

    private fun setPages(): Int = maxOf(1, ((shownSet()?.size ?: 0) + setsPer - 1) / setsPer)

    /** A pocket waiting for a second click to lock a card in for good (-2: the Fill button), else -1. */
    private var pendingLock = -1

    /** The card and set [pendingLock] was armed for: a different carried card or set needs a fresh first click. */
    private var lockArmed: Pair<ItemStack, ResourceLocation?>? = null

    private fun lockStillArmed(set: ResolvedSet): Boolean {
        val armed = lockArmed ?: return false
        return armed.second == set.id && ItemStack.isSameItemSameComponents(armed.first, menu.carried)
    }

    private fun armLock(i: Int, set: ResolvedSet) {
        pendingLock = i
        lockArmed = menu.carried.copy() to set.id
    }

    private fun viewSet(id: ResourceLocation) {
        if (ClientSets.selected != id) ClientSets.page = 0
        ClientSets.selected = id
        pendingLock = -1
        ClientPlayNetworking.send(SetActionPayload(SetActionPayload.VIEW, id, -1, false))
    }

    /** A row of the set list: a series heading, or a set. */
    private class SetRow(val series: String?, val set: ResolvedSet?)

    private fun setRows(): List<SetRow> = buildList {
        val groups = ClientSets.bySeries().toSortedMap()
        for ((series, sets) in groups) {
            if (series.isNotEmpty()) add(SetRow(series, null))
            sets.forEach { add(SetRow(null, it)) }
        }
    }

    private val setHintsY get() = H - 3 - 4 - 40
    private val setRowTop get() = BODY + 17

    private fun visibleSetRows(): List<Pair<SetRow, Area>> {
        val rows = setRows()
        val fit = maxOf(1, (setHintsY - 4 - setRowTop) / 13)
        ClientSets.listScroll = ClientSets.listScroll.coerceIn(0, maxOf(0, rows.size - fit))
        return rows.drop(ClientSets.listScroll).take(fit).mapIndexed { i, r -> r to Area(LEFT_X + 4, setRowTop + i * 13, LEFT_W - 8, 12) }
    }

    private val setsWell get() = Area(RIGHT_X + 4, BODY + 2, RIGHT_W - 8, FRAME_BOTTOM - 12 - (BODY + 2))
    private val levelsTop get() = LOWER + 17

    private fun paintSets(c: Canvas, extra: MutableList<Shape>) {
        // Left: the list on the same plate as the collection's filters.
        Paint.plate(
            c,
            Shape.polygon(
                LEFT_X to BODY,
                LEFT_X + LEFT_W to BODY,
                LEFT_X + LEFT_W to H - 9,
                LEFT_X + LEFT_W - 6 to H - 3,
                LEFT_X + 6 to H - 3,
                LEFT_X + 6 to H - 36,
                LEFT_X to H - 48,
            ),
        )
        Paint.titleBar(c, LEFT_X + 4, BODY + 3, LEFT_W - 8, "star")
        Paint.sunk(c, Shape.box(LEFT_X + 9, setHintsY, LEFT_W - 13, H - 3 - setHintsY - 4, 2))
        // Right: the preview well, and the levels below.
        partyPlate(c, extra, 24)
        val w = setsWell
        Paint.sunk(c, Shape.box(w.x, w.y, w.w, w.h, 1))
        Paint.watermark(c, w.x + w.w / 2, w.y + w.h / 2, 26, 0xFF3A3A3A.toInt())
        Paint.plate(c, Shape.box(RIGHT_X, LOWER, RIGHT_W, H - 3 - LOWER))
        Paint.titleBar(c, RIGHT_X + 3, LOWER + 3, RIGHT_W - 6, "star")
    }

    private fun setsButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val set = shownSet()
        ClientSets.page = ClientSets.page.coerceIn(0, setPages() - 1)
        navButtons(g, c, mx, my, ClientSets.page > 0, ClientSets.page < setPages() - 1)
        val counts = ClientSets.view?.counts.orEmpty()
        for ((row, r) in visibleSetRows()) {
            val s = row.set ?: continue
            val done = counts[s.id] ?: 0
            val text = "${ClientSets.name(s.id).string} $done/${s.size}"
            button(g, c, r, fit(text, r.w - 6, smallText), null, if (s.id == set?.id) Paint.Button.ON else Paint.Button.GREY, r.has(mx, my))
        }
        if (set != null && set.def.mode != SetMode.OWNED) {
            val dusts = set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST
            val label = when {
                pendingLock != -2 -> "Fill from collection"
                dusts -> "Again: swaps dust old cards"
                else -> "Click again to lock in"
            }
            button(g, c, cornerButton, label, "box", Paint.Button.RED, cornerButton.has(mx, my))
        }
    }

    private fun setsLabels(g: GuiGraphics, s: Float) {
        label(g, bold("Sets"), LEFT_X + 17, BODY + 6, Palette.WHITE, s)
        for ((row, r) in visibleSetRows()) {
            val series = row.series ?: continue
            label(g, fit(ClientSets.seriesName(series).string, r.w - 4, s), r.x + 2, r.y + 3, Palette.LIGHT, s, shadow = true)
        }
        val set = shownSet()
        val hints = when (set?.def?.mode) {
            SetMode.OWNED -> listOf("Owned set: a card counts", "the first time you have", "it. Nothing goes in.")
            SetMode.LOCKED -> listOf("Locked set: cards that go", "in never come out.", "Click a pocket to add.")
            else -> listOf("Click a pocket to put the", "card you carry in, or to", "take one out.")
        }
        hints.forEachIndexed { i, h -> label(g, fit(h, LEFT_W - 20, s), LEFT_X + 13, setHintsY + 4 + i * 9, 0xFF9A9A9A.toInt(), s) }
        label(g, bold("Card"), RIGHT_X + 14, TOP + 5, Palette.WHITE)
        if (set == null) return
        val view = viewOf(set)
        val filled = (view?.pockets?.size ?: 0) + (view?.owned?.size ?: 0)
        val nav = "Page ${ClientSets.page + 1}/${setPages()} · $filled/${set.size} cards"
        label(g, nav, CENTRE_X + CENTRE_W / 2 - width(nav, s) / 2, FRAME_BOTTOM + 2, Palette.WHITE, s, shadow = true)
        // Levels: name and slots needed; done ones in gold, the reward in grey.
        label(g, bold(fit(ClientSets.name(set.id).string, RIGHT_W - 22, s)), RIGHT_X + 15, LOWER + 5, Palette.WHITE, s)
        var y = levelsTop
        val bottom = cornerButton.y - 4
        val fill = SetFill(
            view?.let { v ->
                v.pockets.mapValues { (_, st) -> st.get(ModComponents.CARD)?.rarity } +
                    v.owned.mapValues { (_, r) -> ResourceLocation.tryParse(r) }
            }.orEmpty()
        )
        set.def.levels.forEachIndexed { i, level ->
            if (y + 9 > bottom) return
            val done = level.id in view?.claimed.orEmpty() || SetProgress.reached(set, level, fill)
            val name = dev.pigalot.cobbleboosters.set.SetService.levelName(set.def, level).string
            val need = "${minOf(fill.count, SetProgress.needed(set, level))}/${SetProgress.needed(set, level)}"
            val right = RIGHT_X + RIGHT_W - 6
            label(g, need, right - width(need, s), y, if (done) 0xFFE8C547.toInt() else Palette.LIGHT, s)
            label(
                g,
                fit((if (done) "✔ " else "") + name, right - width(need, s) - 4 - (RIGHT_X + 6), s),
                RIGHT_X + 6,
                y,
                if (done) 0xFFE8C547.toInt() else Palette.WHITE,
                s,
                shadow = true
            )
            y += 9
            val reward = view?.rewards?.getOrNull(i).orEmpty()
            if (reward.isNotEmpty() && y + 9 <= bottom) {
                label(g, fit(reward, RIGHT_W - 16, s), RIGHT_X + 10, y, 0xFF9A9A9A.toInt(), s)
                y += 9
            }
        }
    }

    /** The pocket under the design point ([x], [y] relative to the screen), as a slot index of the shown set. */
    private fun pocketAt(x: Double, y: Double): Int? {
        val set = shownSet() ?: return null
        if (x < GRID_X || y < GRID_Y || x >= GRID_X + GRID_COLS * GRID_STEP || y >= GRID_Y + GRID_ROWS * GRID_STEP) return null
        val i = ClientSets.page * setsPer + ((y - GRID_Y) / GRID_STEP).toInt() * GRID_COLS + ((x - GRID_X) / GRID_STEP).toInt()
        return i.takeIf { it < set.size }
    }

    private fun renderSets(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val set = shownSet() ?: return
        val view = viewOf(set)
        val hovered = pocketAt((mouseX - leftPos).toDouble(), (mouseY - topPos).toDouble())
        val canvas = GuiCanvas(g)
        for (cell in 0 until setsPer) {
            val i = ClientSets.page * setsPer + cell
            if (i >= set.size) break
            val sx = leftPos + GRID_X + (cell % GRID_COLS) * GRID_STEP
            val sy = topPos + GRID_Y + (cell / GRID_COLS) * GRID_STEP
            val slot = set.slots[i]
            val stack = view?.pockets?.get(i)
            val owned = view?.owned?.get(i)
            when {
                stack != null -> g.renderItem(stack, sx, sy)
                slot.species != null -> faded(g, slot.species!!, sx, sy, 16, 16, if (owned != null) 1f else 0.28f)
                else -> Paint.icon(canvas, "card", sx + 5, sy + 4, if (owned != null) Palette.WHITE else 0xFF5A5A5A.toInt())
            }
            // An owned slot's best rarity, as a coloured bar.
            owned?.let(ResourceLocation::tryParse)?.let(CardDisplayRegistry::rarity)?.let { r ->
                g.fill(RenderType.guiOverlay(), sx, sy + 15, sx + 16, sy + 16, r.color or (0xFF shl 24))
            }
            if (stack == null) label(g, "${i + 1}", sx + 1, sy + 1, 0xFFB0B0B0.toInt(), 0.5f, shadow = true)
            if (i == pendingLock) g.fill(RenderType.guiOverlay(), sx, sy, sx + 16, sy + 16, 0x60E85050)
            if (i == hovered) g.fill(RenderType.guiOverlay(), sx, sy, sx + 16, sy + 16, 0x60FFFFFF)
        }
        // The hovered pocket, large.
        val i = hovered ?: return
        val w = setsWell
        val stack = view?.pockets?.get(i)
        if (stack != null) {
            val size = 16 * PREVIEW_SCALE
            g.pose().pushPose()
            g.pose().translate(leftPos + w.x + (w.w - size) / 2f, topPos + w.y + (w.h - size) / 2f, 0f)
            g.pose().scale(PREVIEW_SCALE, PREVIEW_SCALE, 1f)
            g.renderItem(stack, 0, 0)
            g.pose().popPose()
        } else {
            set.slots[i].species?.let {
                faded(
                    g,
                    it,
                    leftPos + w.x + 4,
                    topPos + w.y + 4,
                    w.w - 8,
                    w.h - 8,
                    if (view?.owned?.containsKey(i) ==
                        true
                    ) {
                        1f
                    } else {
                        0.35f
                    }
                )
            }
        }
    }

    /** [portrait] drawn at [alpha] (an empty pocket shows its Pokémon faded). */
    private fun faded(g: GuiGraphics, species: ResourceLocation, x: Int, y: Int, w: Int, h: Int, alpha: Float) {
        // Above the painted background (drawn later in the same batch).
        g.flush()
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 50f)
        com.mojang.blaze3d.systems.RenderSystem.enableBlend()
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, alpha)
        try {
            // Flipped by its texture coordinates (render-target images are upside down), not a negative scale.
            ModelArtBaker.art(species)?.let { art ->
                val aspect = CardStyle.art.w / CardStyle.art.h
                val dw = minOf(w.toFloat(), h * aspect).toInt().coerceAtLeast(1)
                val dh = (dw / aspect).toInt().coerceAtLeast(1)
                g.blit(art, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, 0f, 1f, 1, -1, 1, 1)
            }
            g.flush()
        } finally {
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            com.mojang.blaze3d.systems.RenderSystem.disableBlend()
            g.pose().popPose()
        }
    }

    /** The tooltip for a pocket: the card in it, or what it takes. */
    private fun setsTooltip(g: GuiGraphics, mouseX: Int, mouseY: Int, x: Int, y: Int): Boolean {
        val set = shownSet() ?: return false
        val i = pocketAt(x.toDouble(), y.toDouble()) ?: return false
        val view = viewOf(set)
        val stack = view?.pockets?.get(i)
        if (stack != null) {
            val tip = getTooltipFromContainerItem(stack).toMutableList()
            val dust = set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST
            when {
                dev.pigalot.cobbleboosters.binder.BinderMenu.isAnyCard(menu.carried) &&
                    (set.def.mode == SetMode.LOCKED || dust) &&
                    pendingLock == i &&
                    lockStillArmed(set) ->
                    tip += Component.literal("Click again: yours goes in for good" + if (dust) ", this one turns to dust" else "").withStyle(ChatFormatting.RED)
                dev.pigalot.cobbleboosters.binder.BinderMenu.isAnyCard(menu.carried) -> tip += Component.literal(
                    "Click to swap in yours if it's a higher rarity (this one " + (if (dust) "turns to dust)" else "comes back)"),
                ).withStyle(ChatFormatting.GOLD)
                set.def.mode == SetMode.SLOTTED -> tip += Component.literal("Click to take it out").withStyle(ChatFormatting.DARK_GRAY)
            }
            g.renderComponentTooltip(font, tip, mouseX, mouseY)
            return true
        }
        val slot = set.slots[i]
        val tip = mutableListOf<Component>()
        val name = slot.species?.let { com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByIdentifier(it)?.translatedName?.string ?: it.path }
            ?: slot.card?.let { CardDisplayRegistry.trainer(it)?.name ?: CardDisplayRegistry.itemCard(it)?.name ?: it.path } ?: "?"
        tip += Component.literal("#${"%03d".format(i + 1)} $name").withStyle(ChatFormatting.WHITE)
        slot.form?.takeIf { it != "any" }?.let { tip += Component.literal("Form: $it").withStyle(ChatFormatting.GRAY) }
        slot.rarities?.let { r ->
            tip +=
                Component.literal("Rarity: ").append(
                    Component.literal(
                        r.joinToString(", ") {
                            CardDisplayRegistry.rarityName(it).string
                        }
                    )
                ).withStyle(ChatFormatting.GRAY)
        }
        if (set.def.markedOnly && slot.species != null) tip += Component.literal("Only cards marked with this set").withStyle(ChatFormatting.GRAY)
        view?.owned?.get(i)?.let { r ->
            val rarity = ResourceLocation.tryParse(r)
            tip += Component.literal(if (rarity != null) "Had: ${CardDisplayRegistry.rarityName(rarity).string}" else "Had").withStyle(ChatFormatting.GOLD)
        }
        if (!menu.carried.isEmpty) {
            tip += when {
                set.def.mode == SetMode.OWNED -> Component.literal("Owned sets fill by themselves").withStyle(ChatFormatting.DARK_GRAY)
                set.def.mode == SetMode.LOCKED &&
                    pendingLock == i &&
                    lockStillArmed(
                        set
                    ) -> Component.literal("Click again: it can never come out").withStyle(ChatFormatting.RED)
                set.def.mode == SetMode.LOCKED -> Component.literal("Click to lock the card in").withStyle(ChatFormatting.GOLD)
                else -> Component.literal("Click to put the card in").withStyle(ChatFormatting.DARK_GRAY)
            }
        }
        g.renderComponentTooltip(font, tip, mouseX, mouseY)
        return true
    }

    private fun setsClick(mx: Double, my: Double, button: Int): Boolean {
        for ((row, r) in visibleSetRows()) {
            if (row.set != null && r.has(mx, my)) {
                viewSet(row.set.id)
                return true
            }
        }
        val set = shownSet() ?: return false
        when {
            prevPage.has(mx, my) -> ClientSets.page = maxOf(0, ClientSets.page - 1)
            nextPage.has(mx, my) -> ClientSets.page = minOf(setPages() - 1, ClientSets.page + 1)
            cornerButton.has(mx, my) && set.def.mode != SetMode.OWNED -> {
                val dusts = set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST
                if ((set.def.mode == SetMode.LOCKED || dusts) && (pendingLock != -2 || lockArmed?.second != set.id)) {
                    armLock(-2, set)
                } else {
                    ClientPlayNetworking.send(SetActionPayload(SetActionPayload.FILL, set.id, -1, true))
                    pendingLock = -1
                }
            }
            else -> {
                val i = pocketAt(mx, my) ?: return false
                if (button != 0) return true
                val filled = viewOf(set)?.pockets?.containsKey(i) == true
                when {
                    // An open pocket, or a filled one (the server swaps in a better card).
                    !menu.carried.isEmpty && set.def.mode != SetMode.OWNED -> {
                        // Locked sets, and a swap that dusts the old card: two clicks.
                        val dusts = filled && set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST
                        if ((set.def.mode == SetMode.LOCKED || dusts) && (pendingLock != i || !lockStillArmed(set))) {
                            armLock(i, set)
                        } else {
                            ClientPlayNetworking.send(SetActionPayload(SetActionPayload.PLACE_CARRIED, set.id, i, true))
                            pendingLock = -1
                        }
                    }
                    filled && set.def.mode == SetMode.SLOTTED -> ClientPlayNetworking.send(SetActionPayload(SetActionPayload.TAKE, set.id, i, false))
                }
            }
        }
        return true
    }

    private fun send(action: Int, index: Int, expect: ItemStack) {
        ClientPlayNetworking.send(CollectionActionPayload(action, menu.teamSection, index, expect))
    }

    /** A design point of the screen as [mouseClicked] takes it (GUI px); for tests. */
    private fun pointForTest(x: Int, y: Int): Pair<Double, Double> {
        val f = pixelScale / minecraft!!.window.guiScale
        return (leftPos + x) * f to (topPos + y) * f
    }

    /** The centre of pocket [i] of the shown set, for [mouseClicked]; turns the grid to its page first. For tests. */
    fun pocketPointForTest(i: Int): Pair<Double, Double> {
        ClientSets.page = i / setsPer
        val cell = i % setsPer
        return pointForTest(GRID_X + (cell % GRID_COLS) * GRID_STEP + 8, GRID_Y + (cell / GRID_COLS) * GRID_STEP + 8)
    }

    /** The centre of [set]'s row in the set list, for [mouseClicked], or null when it isn't in view; for tests. */
    fun setRowPointForTest(set: ResourceLocation): Pair<Double, Double>? =
        visibleSetRows().firstOrNull { it.first.set?.id == set }?.second?.let { pointForTest(it.x + it.w / 2, it.y + it.h / 2) }

    /** The centre of the Sets tab's Fill button, for [mouseClicked]; for tests. */
    fun fillPointForTest(): Pair<Double, Double> = pointForTest(cornerButton.x + cornerButton.w / 2, cornerButton.y + cornerButton.h / 2)

    /** The pocket waiting for a second click (-2: Fill, -1: none); for tests. */
    fun pendingLockForTest() = pendingLock
}
