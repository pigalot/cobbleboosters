package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.client.CobblemonClient
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.IMAGE_H
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.IMAGE_W
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.INV_X
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.INV_Y
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.LEFT_PAGE_X
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.PAGE_Y
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.PARTY_X
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.RIGHT_PAGE_X
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.SIDE_STEP
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.SIDE_Y
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.STRIP_STEP
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.STRIP_X
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.STRIP_Y
import dev.pigalot.cobbleboosters.binder.BinderMenu.Companion.TRAINER_X
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW

/**
 * The binder screen, drawn to sit next to Cobblemon's PC: dark bevelled panels, white info boxes, teal accent.
 *
 * Binder tab: trainer column | open binder (two 3x3 pages, page arrows) | party item column, then inventory and the
 * equipped-effects box. Collection tab: section switch + filters | card grid with paging | binder strip (left page of
 * the open spread) for dragging cards between the two, then inventory and capacity. Everything is procedural, colours
 * in [Theme].
 */
class BinderScreen(menu: BinderMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BinderMenu>(menu, inventory, title) {

    private object Theme {
        const val OUTLINE = 0xFF1E1F21.toInt()
        const val PANEL = 0xFF3B3D40.toInt()
        const val HIGHLIGHT = 0xFF55585C.toInt()
        const val INSET = 0xFF2B2D30.toInt()
        const val INSET_LIGHT = 0xFF36393C.toInt()
        const val ACCENT = 0xFF3FB7A5.toInt()
        const val ACCENT_TEXT = 0xFF102A26.toInt()
        const val TEXT = 0xFFE8E8E8.toInt()
        const val TEXT_DIM = 0xFFA0A0A0.toInt()
        const val INFO = 0xFFF2F2F2.toInt()
        const val INFO_TEXT = 0xFF222222.toInt()
        const val EFFECT_TEXT = 0xFF1F4F9A.toInt()
        const val COVER = 0xFF5A3A24.toInt()
        const val COVER_EDGE = 0xFF2A1A0E.toInt()
        const val PAGE = 0xFFECE6D8.toInt()
        const val POCKET = 0xFFDCD3BF.toInt()
        const val POCKET_EDGE = 0xFFB9AE96.toInt()
        const val RING = 0xFF8A8F94.toInt()
    }

    private companion object {
        const val GRID_X = 120
        const val GRID_Y = 22
        const val GRID_COLS = 11
        const val GRID_ROWS = 4
        const val GRID_STEP = 19
        const val FILTER_X = 6
        const val FILTER_W = 108
    }

    private lateinit var search: EditBox
    private val tab get() = menu.tab

    init {
        imageWidth = IMAGE_W
        imageHeight = IMAGE_H
    }

    override fun init() {
        super.init()
        search = EditBox(font, leftPos + FILTER_X, topPos + 50, FILTER_W, 12, Component.translatable("screen.cobbleboosters.collection.search"))
        search.setHint(Component.translatable("screen.cobbleboosters.collection.search"))
        search.value = ClientCollection.search
        search.setResponder {
            ClientCollection.search = it
            ClientCollection.page = 0
        }
        addRenderableWidget(search)
        search.visible = tab == BinderMenu.Tab.COLLECTION
    }

    private fun press(button: Int) {
        val player = minecraft!!.player ?: return
        if (menu.clickMenuButton(player, button)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, button)
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
    }

    // ---- drawing helpers --------------------------------------------------------------------------------------------

    private fun bevel(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, fill: Int = Theme.PANEL) {
        g.fill(x, y, x + w, y + h, Theme.OUTLINE)
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
        g.fill(x + 1, y + 1, x + w - 1, y + 2, Theme.HIGHLIGHT)
        g.fill(x + 1, y + 1, x + 2, y + h - 1, Theme.HIGHLIGHT)
    }

    private fun inset(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, fill: Int = Theme.INSET) {
        g.fill(x, y, x + w, y + h, Theme.OUTLINE)
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
    }

    /** A standard 18x18 item slot background around a slot at (x, y). */
    private fun slotBg(g: GuiGraphics, x: Int, y: Int) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF373737.toInt())
        g.fill(x, y, x + 17, y + 17, 0xFFFFFFFF.toInt())
        g.fill(x, y, x + 16, y + 16, 0xFF8B8B8B.toInt())
    }

    /** A card pocket on a binder page. */
    private fun pocket(g: GuiGraphics, x: Int, y: Int) {
        g.fill(x - 2, y - 2, x + 18, y + 18, Theme.POCKET_EDGE)
        g.fill(x - 1, y - 1, x + 17, y + 17, Theme.POCKET)
    }

    private fun small(g: GuiGraphics, text: Component, x: Int, y: Int, color: Int, scale: Float = 0.75f) {
        g.pose().pushPose()
        g.pose().translate(x.toFloat(), y.toFloat(), 0f)
        g.pose().scale(scale, scale, 1f)
        g.drawString(font, text, 0, 0, color, false)
        g.pose().popPose()
    }

    private fun small(g: GuiGraphics, text: String, x: Int, y: Int, color: Int, scale: Float = 0.75f) = small(g, Component.literal(text), x, y, color, scale)

    private fun button(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, label: String, active: Boolean, hovered: Boolean) {
        inset(
            g,
            x,
            y,
            w,
            h,
            if (active) {
                Theme.ACCENT
            } else if (hovered) {
                Theme.HIGHLIGHT
            } else {
                Theme.INSET_LIGHT
            }
        )
        val scale = 0.75f
        val tw = (font.width(label) * scale).toInt()
        small(g, label, x + (w - tw) / 2, y + (h - 6) / 2, if (active) Theme.ACCENT_TEXT else Theme.TEXT, scale)
    }

    private fun inside(mx: Double, my: Double, x: Int, y: Int, w: Int, h: Int) =
        mx >= leftPos + x && mx < leftPos + x + w && my >= topPos + y && my < topPos + y + h

    // ---- layout of clickable bits (relative coordinates) ---------------------------------------------------------

    private val tabBinder = intArrayOf(5, 4, 50, 13)
    private val tabCollection = intArrayOf(57, 4, 62, 13)
    private val tabWorkshop = intArrayOf(121, 4, 56, 13)

    /** The Collection tab is offered: a section is on, and the binder has Collection Link (or this is a cabinet). */
    private val hasCollection get() = (menu.data.personal || menu.data.team) && (menu.data.collectionTab || menu.data.cabinet)
    private val prevPage = intArrayOf(LEFT_PAGE_X, 113, 16, 12)
    private val nextPage = intArrayOf(RIGHT_PAGE_X + 68, 113, 16, 12)
    private val sectionPersonal = intArrayOf(FILTER_X, 20, FILTER_W, 12)
    private val sectionTeam = intArrayOf(FILTER_X, 34, FILTER_W, 12)
    private val kindButton = intArrayOf(FILTER_X, 66, FILTER_W, 11)
    private val rarityButton = intArrayOf(FILTER_X, 79, FILTER_W, 11)
    private val effectButton = intArrayOf(FILTER_X, 92, FILTER_W, 11)
    private val sortButton = intArrayOf(FILTER_X, 105, FILTER_W, 11)
    private val gridPrev = intArrayOf(GRID_X, 99, 14, 11)
    private val gridNext = intArrayOf(GRID_X + GRID_COLS * GRID_STEP - 16, 99, 14, 11)
    private val deposit = intArrayOf(232, 4, 100, 12)

    private fun hit(mx: Double, my: Double, r: IntArray) = inside(mx, my, r[0], r[1], r[2], r[3])

    // ---- background -------------------------------------------------------------------------------------------------

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val x = leftPos
        val y = topPos
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()

        bevel(g, x, y, IMAGE_W, IMAGE_H)
        // Tabs in the header (a Card Cabinet only has its collection).
        if (!menu.data.cabinet) {
            button(g, x + tabBinder[0], y + tabBinder[1], tabBinder[2], tabBinder[3], "Binder", tab == BinderMenu.Tab.BINDER, hit(mx, my, tabBinder))
            if (hasCollection) {
                button(
                    g,
                    x + tabCollection[0],
                    y + tabCollection[1],
                    tabCollection[2],
                    tabCollection[3],
                    "Collection",
                    tab == BinderMenu.Tab.COLLECTION,
                    hit(mx, my, tabCollection)
                )
            }
            if (menu.data.workshop) {
                button(g, x + tabWorkshop[0], y + tabWorkshop[1], tabWorkshop[2], tabWorkshop[3], "Workshop", false, hit(mx, my, tabWorkshop))
            }
        }

        // Inventory (both tabs).
        for (row in 0 until 3) for (col in 0 until 9) slotBg(g, x + INV_X + col * 18, y + INV_Y + row * 18)
        for (col in 0 until 9) slotBg(g, x + INV_X + col * 18, y + INV_Y + 58)

        if (tab == BinderMenu.Tab.BINDER) renderBinderBg(g, x, y, mx, my) else renderCollectionBg(g, x, y, mx, my)
    }

    private fun renderBinderBg(g: GuiGraphics, x: Int, y: Int, mx: Double, my: Double) {
        val data = menu.data
        // Trainer column.
        if (data.trainerSlots > 0) {
            inset(g, x + TRAINER_X - 5, y + SIDE_Y - 10, 26, data.trainerSlots * SIDE_STEP + 12)
            for (i in 0 until data.trainerSlots) slotBg(g, x + TRAINER_X, y + SIDE_Y + i * SIDE_STEP)
        }
        // Binder cover, pages and rings.
        g.fill(x + LEFT_PAGE_X - 4, y + PAGE_Y - 4, x + RIGHT_PAGE_X + 88, y + PAGE_Y + 90, Theme.COVER_EDGE)
        g.fill(x + LEFT_PAGE_X - 3, y + PAGE_Y - 3, x + RIGHT_PAGE_X + 87, y + PAGE_Y + 89, Theme.COVER)
        val leftPage = menu.spread * 2
        for ((px, page) in listOf(LEFT_PAGE_X to leftPage, RIGHT_PAGE_X to leftPage + 1)) {
            if (page >= data.pages) {
                g.fill(x + px, y + PAGE_Y, x + px + 84, y + PAGE_Y + 86, 0xFF4A3020.toInt())
                continue
            }
            g.fill(x + px, y + PAGE_Y, x + px + 84, y + PAGE_Y + 86, Theme.PAGE)
            for (cell in 0 until 9) {
                pocket(
                    g,
                    x + px + BinderMenu.POCKET_X + (cell % 3) * BinderMenu.POCKET_STEP,
                    y + PAGE_Y + BinderMenu.POCKET_Y + (cell / 3) * BinderMenu.POCKET_STEP
                )
            }
        }
        for (i in 0 until 6) {
            val ry = y + PAGE_Y + 6 + i * 14
            g.fill(x + LEFT_PAGE_X + 85, ry, x + RIGHT_PAGE_X - 1, ry + 3, Theme.RING)
        }
        // Party column.
        if (data.itemSlots > 0) {
            inset(g, x + PARTY_X - 5, y + SIDE_Y - 10, IMAGE_W - PARTY_X + 2, data.itemSlots * SIDE_STEP + 12)
            for (i in 0 until data.itemSlots) slotBg(g, x + PARTY_X, y + SIDE_Y + i * SIDE_STEP)
        }
        // Equipped effects box.
        inset(g, x + 206, y + 156, IMAGE_W - 210, 60, Theme.INFO)
        // Page arrows (drawn last, over the cover's edge) under the spread, only where there is a page to turn to.
        if (menu.spread > 0) button(g, x + prevPage[0], y + prevPage[1], prevPage[2], prevPage[3], "<", false, hit(mx, my, prevPage))
        if (menu.spread < menu.spreads - 1) button(g, x + nextPage[0], y + nextPage[1], nextPage[2], nextPage[3], ">", false, hit(mx, my, nextPage))
    }

    private fun renderCollectionBg(g: GuiGraphics, x: Int, y: Int, mx: Double, my: Double) {
        val data = menu.data
        inset(g, x + 3, y + 17, FILTER_W + 6, 102)
        val c = ClientCollection.contents
        if (data.personal) {
            button(
                g,
                x + sectionPersonal[0],
                y + sectionPersonal[1],
                sectionPersonal[2],
                sectionPersonal[3],
                "Personal ${c.personal.size}/${c.limits.getOrElse(0) { 0 }}",
                !menu.teamSection,
                hit(mx, my, sectionPersonal)
            )
        }
        if (data.team) {
            val name = data.teamName.ifEmpty { "Team" }.take(14)
            button(
                g,
                x + sectionTeam[0],
                y + sectionTeam[1],
                sectionTeam[2],
                sectionTeam[3],
                "$name ${c.team.size}/${c.limits.getOrElse(1) { 0 }}",
                menu.teamSection,
                hit(mx, my, sectionTeam)
            )
        }
        button(g, x + kindButton[0], y + kindButton[1], kindButton[2], kindButton[3], "Kind: ${ClientCollection.kind.label}", false, hit(mx, my, kindButton))
        button(
            g,
            x + rarityButton[0],
            y + rarityButton[1],
            rarityButton[2],
            rarityButton[3],
            "Rarity: ${ClientCollection.rarityLabel()}",
            false,
            hit(mx, my, rarityButton)
        )
        button(
            g,
            x + effectButton[0],
            y + effectButton[1],
            effectButton[2],
            effectButton[3],
            "Effect: ${ClientCollection.effect.label}",
            false,
            hit(mx, my, effectButton)
        )
        button(g, x + sortButton[0], y + sortButton[1], sortButton[2], sortButton[3], "Sort: ${ClientCollection.sort.label}", false, hit(mx, my, sortButton))
        button(g, x + deposit[0], y + deposit[1], deposit[2], deposit[3], "Deposit inventory cards", false, hit(mx, my, deposit))

        // Grid.
        inset(g, x + GRID_X - 3, y + GRID_Y - 3, GRID_COLS * GRID_STEP + 4, GRID_ROWS * GRID_STEP + 4)
        for (r in 0 until GRID_ROWS) for (col in 0 until GRID_COLS) slotBg(g, x + GRID_X + col * GRID_STEP, y + GRID_Y + r * GRID_STEP)
        button(g, x + gridPrev[0], y + gridPrev[1], gridPrev[2], gridPrev[3], "<", false, hit(mx, my, gridPrev))
        button(g, x + gridNext[0], y + gridNext[1], gridNext[2], gridNext[3], ">", false, hit(mx, my, gridNext))

        // Strip: the open spread's left page.
        val stripPage = menu.spread * 2
        if (stripPage < data.pages) {
            g.fill(x + STRIP_X - 4, y + STRIP_Y - 4, x + STRIP_X + 8 * STRIP_STEP + 20, y + STRIP_Y + 20, Theme.COVER)
            for (i in 0 until 9) pocket(g, x + STRIP_X + i * STRIP_STEP, y + STRIP_Y)
        }
        inset(g, x + 206, y + 156, IMAGE_W - 210, 60, Theme.INFO)
    }

    // ---- foreground ---------------------------------------------------------------------------------------------------

    override fun renderLabels(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val data = menu.data
        small(g, Component.translatable("container.inventory"), INV_X, INV_Y - 9, Theme.TEXT_DIM)
        val tier = CardDisplayRegistry.binderTier(data.tier)
        if (tab == BinderMenu.Tab.BINDER) {
            g.drawString(font, title, if (data.workshop) 182 else 126, 7, tier?.color?.or(0xFF shl 24) ?: Theme.TEXT, false)
            val info = "${data.pages} page${if (data.pages == 1) "" else "s"} · ${data.pages * 9} pockets"
            small(g, info, IMAGE_W - 6 - (font.width(info) * 0.75f).toInt(), 8, Theme.TEXT_DIM)
            if (data.trainerSlots > 0) small(g, "Trainer", TRAINER_X - 3, SIDE_Y - 8, Theme.TEXT_DIM, 0.6f)
            if (data.itemSlots > 0) small(g, "Party items", PARTY_X - 2, SIDE_Y - 8, Theme.TEXT_DIM, 0.6f)
            // Page labels and navigation.
            val leftPage = menu.spread * 2
            small(g, "Page ${leftPage + 1}", LEFT_PAGE_X + 4, PAGE_Y + 3, 0xFF6B5F4A.toInt(), 0.6f)
            if (leftPage + 1 < data.pages) small(g, "Page ${leftPage + 2}", RIGHT_PAGE_X + 56, PAGE_Y + 3, 0xFF6B5F4A.toInt(), 0.6f)
            if (menu.spreads > 1) {
                val last = minOf(leftPage + 2, data.pages)
                val nav = if (last == leftPage + 1) "Page $last of ${data.pages}" else "Pages ${leftPage + 1}-$last of ${data.pages}"
                small(g, nav, (LEFT_PAGE_X + RIGHT_PAGE_X + 84) / 2 - (font.width(nav) * 0.75f / 2).toInt(), 115, Theme.TEXT)
            }
            // Party Pokémon names beside the item slots.
            val party = CobblemonClient.storage.party
            for (i in 0 until data.itemSlots) {
                val name = party.get(i)?.getDisplayName(false)?.string ?: "—"
                small(g, "${i + 1} ${name.take(12)}", PARTY_X + 20, SIDE_Y + i * SIDE_STEP + 5, Theme.TEXT, 0.7f)
            }
            renderSummary(g)
        } else {
            // A cabinet shows its name. A binder's Collection tab is already labelled, and with the Workshop tab there
            // is no room for a heading before the Deposit button.
            if (data.cabinet) {
                g.drawString(font, title, 6, 7, Theme.TEXT, false)
            } else if (!data.workshop) {
                g.drawString(font, Component.translatable("screen.cobbleboosters.collection"), 126, 7, Theme.TEXT, false)
            }
            val list = ClientCollection.filtered(menu.teamSection)
            val pages = maxOf(1, (list.size + GRID_COLS * GRID_ROWS - 1) / (GRID_COLS * GRID_ROWS))
            ClientCollection.page = ClientCollection.page.coerceIn(0, pages - 1)
            val nav = "Page ${ClientCollection.page + 1}/$pages · ${list.size} cards"
            small(g, nav, GRID_X + GRID_COLS * GRID_STEP / 2 - (font.width(nav) * 0.75f / 2).toInt(), 101, Theme.TEXT)
            if (menu.spread * 2 < data.pages) small(g, "Binder page ${menu.spread * 2 + 1}", 42, STRIP_Y + 5, Theme.TEXT)
            val c = ClientCollection.contents
            var ly = 160
            if (data.personal) {
                small(g, "Personal: ${c.personal.size} / ${c.limits.getOrElse(0) { 0 }}", 210, ly, Theme.INFO_TEXT)
                ly += 9
            }
            if (data.team) {
                small(g, "${data.teamName.ifEmpty { "Team" }}: ${c.team.size} / ${c.limits.getOrElse(1) { 0 }}", 210, ly, Theme.INFO_TEXT)
                ly += 9
            }
            small(g, "Click a card to take it.", 210, ly + 4, 0xFF555555.toInt(), 0.65f)
            small(g, "Click empty space or shift-", 210, ly + 11, 0xFF555555.toInt(), 0.65f)
            small(g, "click a card to store it.", 210, ly + 18, 0xFF555555.toInt(), 0.65f)
        }
    }

    private fun renderSummary(g: GuiGraphics) {
        val s = ClientCollection.summary
        val counts = s.counts
        small(g, "Equipped ${counts[0]} / ${counts[1]} cards", 210, 159, Theme.INFO_TEXT, 0.6f)
        small(g, "Trainer ${counts[2]} / ${counts[3]} · Party ${counts[4]} / ${counts[5]}", 210, 165, Theme.INFO_TEXT, 0.6f)
        val lines = s.effects
        val shown = lines.take(6)
        shown.forEachIndexed { i, e ->
            small(g, CardDisplayRegistry.effectLine(e.effect, e.value), 210, 173 + i * 7, Theme.EFFECT_TEXT, 0.6f)
        }
        if (lines.size > shown.size) small(g, "+${lines.size - shown.size} more", 296, 173 + 5 * 7, 0xFF555555.toInt(), 0.6f)
        if (lines.isEmpty()) small(g, "No effects yet: add cards.", 210, 175, 0xFF555555.toInt(), 0.65f)
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        search.visible = tab == BinderMenu.Tab.COLLECTION
        if (!search.visible) search.isFocused = false
        super.render(g, mouseX, mouseY, partialTick)
        if (tab == BinderMenu.Tab.COLLECTION) {
            val entries = visibleEntries()
            var hovered: ItemStack? = null
            entries.forEachIndexed { i, (_, stack) ->
                val sx = leftPos + GRID_X + (i % GRID_COLS) * GRID_STEP
                val sy = topPos + GRID_Y + (i / GRID_COLS) * GRID_STEP
                g.renderItem(stack, sx, sy)
                if (mouseX >= sx && mouseX < sx + 16 && mouseY >= sy && mouseY < sy + 16) {
                    g.fill(sx, sy, sx + 16, sy + 16, 0x80FFFFFF.toInt())
                    hovered = stack
                }
            }
            if (menu.carried.isEmpty) hovered?.let { g.renderTooltip(font, it, mouseX, mouseY) }
        }
        renderTooltip(g, mouseX, mouseY)
    }

    private fun visibleEntries(): List<Pair<Int, ItemStack>> {
        val per = GRID_COLS * GRID_ROWS
        return ClientCollection.filtered(menu.teamSection).drop(ClientCollection.page * per).take(per)
    }

    // ---- input --------------------------------------------------------------------------------------------------------

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (!menu.data.cabinet) {
            when {
                hit(mx, my, tabBinder) -> {
                    press(BinderMenu.BUTTON_TAB_BINDER)
                    return true
                }
                hit(mx, my, tabCollection) && hasCollection -> {
                    press(BinderMenu.BUTTON_TAB_COLLECTION)
                    return true
                }
                hit(mx, my, tabWorkshop) && menu.data.workshop -> {
                    press(BinderMenu.BUTTON_WORKSHOP)
                    return true
                }
            }
        }
        if (tab == BinderMenu.Tab.BINDER) {
            if (hit(mx, my, prevPage) && menu.spread > 0) {
                press(BinderMenu.BUTTON_PREV)
                return true
            }
            if (hit(mx, my, nextPage) && menu.spread < menu.spreads - 1) {
                press(BinderMenu.BUTTON_NEXT)
                return true
            }
            return super.mouseClicked(mx, my, button)
        }
        if (search.mouseClicked(mx, my, button)) {
            setFocused(search)
            return true
        }
        search.isFocused = false
        when {
            hit(mx, my, sectionPersonal) && menu.data.personal -> press(BinderMenu.BUTTON_SECTION_PERSONAL)
            hit(mx, my, sectionTeam) && menu.data.team -> press(BinderMenu.BUTTON_SECTION_TEAM)
            hit(mx, my, kindButton) ->
                ClientCollection.kind =
                    ClientCollection.Kind.entries[(ClientCollection.kind.ordinal + 1) % ClientCollection.Kind.entries.size]
            hit(mx, my, rarityButton) -> ClientCollection.nextRarity()
            hit(mx, my, effectButton) ->
                ClientCollection.effect =
                    ClientCollection.EffectGroup.entries[(ClientCollection.effect.ordinal + 1) % ClientCollection.EffectGroup.entries.size]
            hit(mx, my, sortButton) ->
                ClientCollection.sort =
                    ClientCollection.Sort.entries[(ClientCollection.sort.ordinal + 1) % ClientCollection.Sort.entries.size]
            hit(mx, my, gridPrev) -> ClientCollection.page = maxOf(0, ClientCollection.page - 1)
            hit(mx, my, gridNext) -> ClientCollection.page++
            hit(mx, my, deposit) -> send(CollectionActionPayload.DEPOSIT_INVENTORY, -1, ItemStack.EMPTY)
            inside(mx, my, GRID_X, GRID_Y, GRID_COLS * GRID_STEP, GRID_ROWS * GRID_STEP) -> {
                val col = ((mx - leftPos - GRID_X) / GRID_STEP).toInt()
                val row = ((my - topPos - GRID_Y) / GRID_STEP).toInt()
                val entry = visibleEntries().getOrNull(row * GRID_COLS + col)
                if (!menu.carried.isEmpty) {
                    send(CollectionActionPayload.STORE_CARRIED, -1, ItemStack.EMPTY)
                } else if (entry != null) {
                    send(CollectionActionPayload.TAKE, entry.first, entry.second)
                }
            }
            else -> return super.mouseClicked(mx, my, button)
        }
        return true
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
