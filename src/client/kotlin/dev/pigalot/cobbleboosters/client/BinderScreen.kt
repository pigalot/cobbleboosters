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
import dev.pigalot.cobbleboosters.client.card.CardStyle
import dev.pigalot.cobbleboosters.client.card.ModelArtBaker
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
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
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
import org.lwjgl.glfw.GLFW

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
        val LOWER = BinderLayout.LOWER_RIGHT_Y
    }

    private val background = PaintedTexture("binder")
    private lateinit var search: EditBox
    private val tab get() = menu.tab
    private val data get() = menu.data

    /** The Collection tab is offered: a section is on, and the binder has Collection Link (or this is a cabinet). */
    private val hasCollection get() = (data.personal || data.team) && (data.collectionTab || data.cabinet)

    // ---- rectangles (relative to the screen's top-left) ----------------------------------------------------------------

    private class R(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun has(mx: Double, my: Double) = mx >= x && mx < x + w && my >= y && my < y + h
    }

    private enum class TabId(val label: String, val icon: String) { BINDER("Binder", "card"), COLLECTION("Collection", "ball"), WORKSHOP("Workshop", "wrench") }

    private fun tabs(): List<TabId> = if (data.cabinet) {
        emptyList()
    } else {
        buildList {
            add(TabId.BINDER)
            if (hasCollection) add(TabId.COLLECTION)
            if (data.workshop) add(TabId.WORKSHOP)
        }
    }

    private fun tabRects(): List<Pair<TabId, R>> {
        val list = tabs()
        val widths = list.map { 18 + width(it.label, smallText) }
        val total = widths.sum() + 3 * (list.size - 1)
        var x = CENTRE_X + CENTRE_W / 2 - total / 2
        return list.mapIndexed { i, t -> (t to R(x, TOP + 7, widths[i], 10)).also { x += widths[i] + 3 } }
    }

    /** The dark recess in the centre header (holds the tabs, or the cabinet's title). */
    private fun recess(): R {
        val rects = tabRects()
        val w = if (rects.isEmpty()) width(title, smallText) + 16 else rects.last().second.let { it.x + it.w } - rects.first().second.x + 8
        return R(CENTRE_X + CENTRE_W / 2 - w / 2, TOP + 5, w, HEADER_BOTTOM - TOP - 4)
    }

    private val prevPage = R(CENTRE_X + 36, FRAME_BOTTOM + 1, 16, 9)
    private val nextPage = R(CENTRE_X + CENTRE_W - 52, FRAME_BOTTOM + 1, 16, 9)
    private val workshopButton = R(RIGHT_X + 4, H - 3 - 17, RIGHT_W - 8, 13)
    private val depositButton = R(RIGHT_X + 4, H - 3 - 17, RIGHT_W - 8, 13)
    private val stripPrev = R(RIGHT_X + RIGHT_W - 23, TOP + 6, 10, 9)
    private val stripNext = R(RIGHT_X + RIGHT_W - 12, TOP + 6, 10, 9)
    private val sectionPersonal = R(LEFT_X + 4, BODY + 17, LEFT_W - 8, 12)
    private val sectionTeam = R(LEFT_X + 4, BODY + 31, LEFT_W - 8, 12)
    private val searchBox = R(LEFT_X + 4, BODY + 47, LEFT_W - 8, 13)
    private val filterButtons = (0 until 4).map { R(LEFT_X + 4, BODY + 79 + it * 14, LEFT_W - 8, 12) }

    // ---- setup ----------------------------------------------------------------------------------------------------------

    override fun init() {
        super.init()
        search =
            EditBox(
                font,
                leftPos + searchBox.x + 13,
                topPos + searchBox.y + 3,
                searchBox.w - 16,
                9,
                Component.translatable("screen.cobbleboosters.collection.search")
            )
        search.setBordered(false)
        search.setTextColor(Palette.WHITE)
        search.setHint(Component.translatable("screen.cobbleboosters.collection.search").withStyle(ChatFormatting.DARK_GRAY))
        search.value = ClientCollection.search
        search.setResponder {
            ClientCollection.search = it
            ClientCollection.page = 0
        }
        addRenderableWidget(search)
        search.visible = tab == BinderMenu.Tab.COLLECTION
    }

    override fun removed() {
        super.removed()
        background.release()
    }

    private fun press(button: Int) {
        val player = minecraft!!.player ?: return
        if (menu.clickMenuButton(player, button)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, button)
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
    }

    // ---- what the binder is -----------------------------------------------------------------------------------------

    private val tierColor: Int get() = (CardDisplayRegistry.binderTier(data.tier)?.color ?: 0x6A5A70) or (0xFF shl 24)

    /** The binder stack being viewed (client copy): in its inventory slot, or worn. */
    private fun binderStack(): ItemStack? {
        val player = minecraft?.player ?: return null
        return if (data.lockedSlot >= 0) player.inventory.getItem(data.lockedSlot) else ActiveCardEffects.wornBinder(player)
    }

    /** Every add-on, cheapest binder tier first, then by name. */
    private fun addonsInOrder(): List<dev.pigalot.cobbleboosters.economy.BinderAddon> {
        val tiers = dev.pigalot.cobbleboosters.binder.BinderTiers.all().map { it.id }
        return CardDataManager.economy.addons.values.sortedWith(compareBy({ a -> a.minTier?.let { tiers.indexOf(it) } ?: -1 }, { it.name }))
    }

    private fun fittedAddons(): List<ResourceLocation> = binderStack()?.getOrDefault(ModComponents.BINDER_ADDONS, emptyList()) ?: emptyList()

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
        val addons: List<ResourceLocation>,
        val stripPage: Int,
        val title: String,
        val pixelScale: Int,
    )

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val key = BgKey(
            tab, data.tier, data.pages, menu.spread, data.trainerSlots, data.itemSlots, data.workshop, data.cabinet, tabs(),
            partyFilled(), fittedAddons(), menu.stripPage, title.string, pixelScale,
        )
        background.draw(g, leftPos, topPos, key, BinderLayout.W, BinderLayout.H) { paintBackground(it) }

        val c = GuiCanvas(g, leftPos, topPos)
        val mx = (mouseX - leftPos).toDouble()
        val my = (mouseY - topPos).toDouble()
        for ((t, r) in tabRects()) {
            val on = (t == TabId.BINDER && tab == BinderMenu.Tab.BINDER) || (t == TabId.COLLECTION && tab == BinderMenu.Tab.COLLECTION)
            button(g, c, r, t.label, t.icon, if (on) Paint.Button.ON else Paint.Button.GREY, r.has(mx, my))
        }
        if (tab == BinderMenu.Tab.BINDER) binderButtons(g, c, mx, my) else collectionButtons(g, c, mx, my)
    }

    /** A Cobblemon button with an optional icon and a centred label. */
    private fun button(g: GuiGraphics, c: Canvas, r: R, text: String, icon: String?, kind: Paint.Button, hover: Boolean, bold: Boolean = false) {
        Paint.button(c, r.x, r.y, r.w, r.h, kind, hover && kind != Paint.Button.OFF)
        val color = when (kind) {
            Paint.Button.ON -> Palette.TEAL_TEXT
            Paint.Button.OFF -> 0xFF7A7A7A.toInt()
            else -> Palette.WHITE
        }
        val scale = if (r.h >= 12 && bold) 1f else smallText
        val label = Component.literal(text).let { if (bold) it.withStyle(ChatFormatting.BOLD) else it }
        val tw = width(label, scale)
        val iconW = if (icon != null) 9 else 0
        val x = r.x + (r.w - tw - iconW) / 2 + iconW
        val y = r.y + (r.h - (8 * scale).toInt()) / 2 + if (scale < 1f) 1 else 0
        if (icon != null) Paint.icon(c, icon, x - iconW, r.y + (r.h - 7) / 2, color)
        label(g, label, leftPos + x, topPos + y, color, scale, shadow = kind == Paint.Button.RED || kind == Paint.Button.GREY)
    }

    private fun binderButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val canPrev = menu.spread > 0
        val canNext = menu.spread < menu.spreads - 1
        navButtons(g, c, mx, my, canPrev, canNext)
        // Page dots: one per spread, the open one teal.
        val n = menu.spreads
        if (n > 1) {
            val x0 = CENTRE_X + CENTRE_W / 2 - (n * 6 - 2) / 2
            for (i in 0 until n) c.rect(x0 + i * 6, FRAME_BOTTOM + 10, 4, 1, if (i == menu.spread) Palette.TEAL else 0xFF505050.toInt())
        }
        if (data.workshop) button(g, c, workshopButton, "Workshop", "wrench", Paint.Button.RED, workshopButton.has(mx, my), bold = true)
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
            Paint.button(
                c,
                stripPrev.x,
                stripPrev.y,
                stripPrev.w,
                stripPrev.h,
                if (menu.stripPage >
                    0
                ) {
                    Paint.Button.GREY
                } else {
                    Paint.Button.OFF
                },
                stripPrev.has(mx, my)
            )
            Paint.icon(c, "left", stripPrev.x + 3, stripPrev.y + 1, if (menu.stripPage > 0) Palette.WHITE else 0xFF6A6A6A.toInt())
            val more = menu.stripPage < data.pages - 1
            Paint.button(c, stripNext.x, stripNext.y, stripNext.w, stripNext.h, if (more) Paint.Button.GREY else Paint.Button.OFF, stripNext.has(mx, my))
            Paint.icon(c, "right", stripNext.x + 3, stripNext.y + 1, if (more) Palette.WHITE else 0xFF6A6A6A.toInt())
        }
        button(g, c, depositButton, "Deposit cards", "box", Paint.Button.RED, depositButton.has(mx, my))
    }

    private fun navButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double, canPrev: Boolean, canNext: Boolean) {
        Paint.button(c, prevPage.x, prevPage.y, prevPage.w, prevPage.h, if (canPrev) Paint.Button.GREY else Paint.Button.OFF, prevPage.has(mx, my))
        Paint.icon(c, "left", prevPage.x + 6, prevPage.y + 1, if (canPrev) Palette.WHITE else 0xFF6A6A6A.toInt())
        Paint.button(c, nextPage.x, nextPage.y, nextPage.w, nextPage.h, if (canNext) Paint.Button.GREY else Paint.Button.OFF, nextPage.has(mx, my))
        Paint.icon(c, "right", nextPage.x + 6, nextPage.y + 1, if (canNext) Palette.WHITE else 0xFF6A6A6A.toInt())
    }

    // ---- static background ------------------------------------------------------------------------------------------

    private fun paintBackground(c: ImageCanvas) {
        val extra = mutableListOf<Shape>()
        paintTitleTab(c, extra)
        paintHeader(c)
        paintCentre(c, extra)
        if (tab == BinderMenu.Tab.BINDER) {
            paintTrainerAndEffects(c)
            paintParty(c, extra)
            paintAddons(c, extra)
        } else {
            paintFilters(c)
            paintStrip(c, extra)
            paintStored(c, extra)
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
        Paint.icon(c, if (data.cabinet) "box" else "book", LEFT_X + 5, TOP + 3, if (data.cabinet) Palette.LIGHT else Palette.shade(tierColor, 1.3f))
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
            Palette.shade(tier, 1.15f),
            Palette.shade(tier, 0.7f),
            Palette.shade(tier, 1.6f),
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
                    Palette.shade(tier, 0.45f),
                    Palette.shade(tier, 0.55f)
                )
                Paint.watermark(c, x + BinderLayout.PAGE_W / 2, BinderLayout.PAGE_Y + BinderLayout.PAGE_H / 2, 24, Palette.shade(tier, 0.68f))
            }
        }
        val sx = BinderLayout.pageX(0) + BinderLayout.PAGE_W
        c.rect(sx, BinderLayout.PAGE_Y, BinderLayout.SPINE_W, BinderLayout.PAGE_H, Palette.shade(tier, 0.45f))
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
        Paint.sunk(c, Shape.box(LEFT_X, ty, LEFT_W, th), 0xFF222222.toInt(), 0xFF303030.toInt())
        Paint.plate(
            c,
            Shape.polygon(LEFT_X + 2 to ty + 2, LEFT_X + 60 to ty + 2, LEFT_X + 56 to ty + 12, LEFT_X + 2 to ty + 12),
            0xFF7A7A7A.toInt(),
            0xFF666666.toInt()
        )
        Paint.icon(c, "person", LEFT_X + 5, ty + 4, Palette.WHITE)
        for (i in 0 until n) {
            Paint.sleeve(c, BinderLayout.trainerX(i, n), BinderLayout.trainerY(i), BinderLayout.TRAINER_CARD_W, BinderLayout.TRAINER_CARD_H)
        }
        // Dead space beside a short last row: dots.
        if (n > 0 && n % BinderLayout.TRAINER_PER_ROW != 0) {
            val last = n - 1
            val first = last - (n - 1) % BinderLayout.TRAINER_PER_ROW
            val y = BinderLayout.trainerY(last)
            val x0 = BinderLayout.trainerX(first, n) - 2
            val x1 = BinderLayout.trainerX(last, n) + BinderLayout.TRAINER_CARD_W + 2
            Paint.dots(c, LEFT_X + 6, y, x0 - 4 - (LEFT_X + 6), BinderLayout.TRAINER_CARD_H, 0xFF3A3A3A.toInt())
            Paint.dots(c, x1 + 4, y, LEFT_X + LEFT_W - 6 - (x1 + 4), BinderLayout.TRAINER_CARD_H, 0xFF3A3A3A.toInt())
        }
        // Separator band (Cobblemon's strip under the portrait).
        val by = ty + th + BinderLayout.GAP
        c.rect(LEFT_X, by, LEFT_W, 8, 0xFF242424.toInt())
        Paint.button(c, LEFT_X + 2, by + 1, 8, 7, Paint.Button.GREY)
        Paint.dots(c, LEFT_X + 14, by + 3, LEFT_W - 18, 3, 0xFF3C3C3C.toInt())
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
        Paint.watermark(c, LEFT_X + LEFT_W / 2 + 4, H - 30, 18, 0xFF3A3A3A.toInt())
    }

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
    private fun partyPlate(c: Canvas, extra: MutableList<Shape>) {
        val fb = FRAME_BOTTOM
        extra += Shape.box(RIGHT_X - 2, TOP, RIGHT_W - 24, HEADER_BOTTOM - TOP)
        Paint.plate(
            c,
            Shape.polygon(
                RIGHT_X to HEADER_BOTTOM - 3,
                RIGHT_X + RIGHT_W - 30 to HEADER_BOTTOM - 3,
                RIGHT_X + RIGHT_W - 24 to TOP + 3,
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
        val bottom = if (data.workshop) workshopButton.y - 4 else H - 7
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
        partyPlate(c, extra)
        if (data.cabinet) {
            Paint.dots(c, RIGHT_X + 6, BODY + 2, RIGHT_W - 12, FRAME_BOTTOM - BODY - 14, Palette.DOTS_ON_PLATE)
            return
        }
        Paint.sunk(c, Shape.box(RIGHT_X + 4, BODY + 2, RIGHT_W - 8, BinderLayout.POCKET_STEP_Y * 3 + 12, 1))
        if (menu.stripPage < data.pages) {
            for (cell in 0 until 9) Paint.sleeve(c, BinderLayout.stripX(cell), BinderLayout.stripY(cell), BinderLayout.CARD_W, BinderLayout.CARD_H)
        }
    }

    private fun paintStored(c: Canvas, extra: MutableList<Shape>) {
        val y = LOWER
        Paint.plate(c, Shape.box(RIGHT_X, y, RIGHT_W, H - 3 - y))
        Paint.titleBar(c, RIGHT_X + 3, y + 3, RIGHT_W - 6, "box")
        val listEnd = y + 17 + 2 * 9 + 2
        val bottom = depositButton.y - 4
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

        val tierText = if (data.cabinet) Palette.WHITE else Palette.shade(tierColor, 1.5f) or (0xFF shl 24)
        label(g, titleText(), LEFT_X + 15, TOP + 3, tierText, shadow = true)
        val sub = if (data.cabinet) "Collection storage" else "${data.pages} page${if (data.pages == 1) "" else "s"} · ${data.pages * 9} pockets"
        label(g, fit(sub, LEFT_W - 10, s), LEFT_X + 6, TOP + 13, Palette.TEXT_DARK, s)
        if (data.cabinet) {
            val r = recess()
            label(g, title, r.x + (r.w - width(title, s)) / 2, r.y + 5, Palette.WHITE, s)
        }
        if (tab == BinderMenu.Tab.BINDER) binderLabels(g, s) else collectionLabels(g, s)
    }

    private fun bold(text: String): Component = Component.literal(text).withStyle(ChatFormatting.BOLD)

    private fun binderLabels(g: GuiGraphics, s: Float) {
        val summary = ClientCollection.summary
        val counts = summary.counts
        val ty = BinderLayout.TRAINER_Y
        label(g, bold("Trainer"), LEFT_X + 14, ty + 3, Palette.WHITE, s)
        val trainers = "${counts[2]}/${counts[3]}"
        label(g, trainers, LEFT_X + LEFT_W - 5 - width(trainers, s), ty + 4, Palette.LIGHT, s)

        val by = ty + BinderLayout.trainerWellH(data.trainerSlots) + BinderLayout.GAP
        val py = by + 10
        label(g, bold("Equipped"), LEFT_X + 17, py + 6, Palette.WHITE, s)
        val eq = "${counts[0]} / ${counts[1]}"
        label(g, eq, LEFT_X + LEFT_W - 8 - width(eq, s), py + 6, Palette.LIGHT, s)
        val listTop = py + 21
        val lineH = if (s < 1f) 9 else 10
        val room = (H - 3 - 6 - listTop) / lineH
        val lines = summary.effects
        val shown = if (lines.size > room) lines.take(room - 1) else lines
        shown.forEachIndexed { i, e ->
            val color = effectColor(e.effect)
            val y = listTop + i * lineH
            g.fill(LEFT_X + 13, y + 2, LEFT_X + 15, y + 4, color)
            label(g, fit(CardDisplayRegistry.effectLine(e.effect, e.value).string, LEFT_W - 26, s), LEFT_X + 17, y, color, s)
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
        label(g, bold("Add-ons"), RIGHT_X + 15, ay + 5, Palette.WHITE, s)
        val count = "${all.count { it.id in fitted }}/${all.size}"
        label(g, count, RIGHT_X + RIGHT_W - 6 - width(count, s), ay + 5, Palette.LIGHT, s)
        all.forEachIndexed { i, a ->
            val name = dev.pigalot.cobbleboosters.economy.BinderAddonItem.name(a.id).string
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

    private fun effectColor(id: ResourceLocation): Int {
        val type = CardDisplayRegistry.effect(id)?.type?.path ?: id.path
        return when {
            type.contains("catch") || type.contains("shiny") -> 0xFF7FE0A0.toInt()
            type == "mob_effect" -> 0xFFFF8ADF.toInt()
            type == "attribute" -> 0xFF8FD3FF.toInt()
            type.contains("lure") -> 0xFFFFB86B.toInt()
            type.contains("card_drop") -> 0xFFF2D06B.toInt()
            type.contains("exp") || type.contains("friendship") || type.contains("ev_") -> 0xFFC9A8FF.toInt()
            else -> 0xFFB8E8E0.toInt()
        }
    }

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
            label(g, bold("Cabinet"), RIGHT_X + 14, TOP + 5, Palette.WHITE)
        }
        val cc = ClientCollection.contents
        val ay = LOWER
        label(g, bold("Stored"), RIGHT_X + 15, ay + 5, Palette.WHITE, s)
        var ly = ay + 17
        if (data.personal) {
            label(g, fit("Personal ${cc.personal.size}/${cc.limits.getOrElse(0) { 0 }}", RIGHT_W - 12, s), RIGHT_X + 6, ly, Palette.WHITE, s, shadow = true)
            ly += 9
        }
        if (data.team) {
            val name = data.teamName.ifEmpty { "Team" }
            label(g, fit("$name ${cc.team.size}/${cc.limits.getOrElse(1) { 0 }}", RIGHT_W - 12, s), RIGHT_X + 6, ly, Palette.WHITE, s, shadow = true)
        }
    }

    override fun renderScaled(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
        if (tab != BinderMenu.Tab.COLLECTION) return
        visibleEntries().forEachIndexed { i, (_, stack) ->
            val sx = leftPos + GRID_X + (i % GRID_COLS) * GRID_STEP
            val sy = topPos + GRID_Y + (i / GRID_COLS) * GRID_STEP
            g.renderItem(stack, sx, sy)
            if (mouseX >= sx && mouseX < sx + 16 && mouseY >= sy && mouseY < sy + 16) g.fill(RenderType.guiOverlay(), sx, sy, sx + 16, sy + 16, 0x60FFFFFF)
        }
    }

    override fun renderOverlay(g: GuiGraphics, mouseX: Int, mouseY: Int, designX: Int, designY: Int) {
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
        return ClientCollection.filtered(menu.teamSection).drop(ClientCollection.page * per).take(per)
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
                TabId.WORKSHOP -> press(BinderMenu.BUTTON_WORKSHOP)
            }
            return true
        }
        if (tab == BinderMenu.Tab.BINDER) {
            when {
                prevPage.has(mx, my) && menu.spread > 0 -> press(BinderMenu.BUTTON_PREV)
                nextPage.has(mx, my) && menu.spread < menu.spreads - 1 -> press(BinderMenu.BUTTON_NEXT)
                data.workshop && workshopButton.has(mx, my) -> press(BinderMenu.BUTTON_WORKSHOP)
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
            depositButton.has(mx, my) -> send(CollectionActionPayload.DEPOSIT_INVENTORY, -1, ItemStack.EMPTY)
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
            ClientCollection.page = maxOf(0, ClientCollection.page - sy.toInt().coerceIn(-1, 1))
            return true
        }
        if (tab == BinderMenu.Tab.BINDER && mx >= CENTRE_X && mx < CENTRE_X + CENTRE_W && my >= FRAME_Y && my < FRAME_BOTTOM) {
            if (sy > 0 && menu.spread > 0) press(BinderMenu.BUTTON_PREV)
            if (sy < 0 && menu.spread < menu.spreads - 1) press(BinderMenu.BUTTON_NEXT)
            return true
        }
        return super.onScroll(x, y, sx, sy)
    }

    private fun send(action: Int, index: Int, expect: ItemStack) {
        ClientPlayNetworking.send(CollectionActionPayload(action, menu.teamSection, index, expect))
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        // While typing a search, keys go to the box (so "e" doesn't close the screen).
        if (search.isFocused && search.visible && keyCode != GLFW.GLFW_KEY_ESCAPE) {
            return search.keyPressed(keyCode, scanCode, modifiers) || true
        }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean =
        if (search.isFocused && search.visible) search.charTyped(codePoint, modifiers) else super.charTyped(codePoint, modifiers)
}
