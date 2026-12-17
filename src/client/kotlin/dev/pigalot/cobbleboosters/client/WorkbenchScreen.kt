package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.CobblemonClient
import com.cobblemon.mod.common.pokemon.Species
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.client.ui.Canvas
import dev.pigalot.cobbleboosters.client.ui.GuiCanvas
import dev.pigalot.cobbleboosters.client.ui.ImageCanvas
import dev.pigalot.cobbleboosters.client.ui.Paint
import dev.pigalot.cobbleboosters.client.ui.PaintedTexture
import dev.pigalot.cobbleboosters.client.ui.Palette
import dev.pigalot.cobbleboosters.client.ui.ScaledContainerScreen
import dev.pigalot.cobbleboosters.client.ui.Shape
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.WalletPayload
import dev.pigalot.cobbleboosters.economy.WorkbenchCraftPayload
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.IMAGE_H
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.IMAGE_W
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Tab
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.Util
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW

/** Latest wallet state from the server (dust, pity, auto-dust and the last action's message). */
object ClientWallet {
    var wallet = WalletPayload(0, 0, false, Component.empty(), true)
    var messageAt = 0L

    fun reset() {
        wallet = WalletPayload(0, 0, false, Component.empty(), true)
        messageAt = 0L
    }
}

/**
 * The Card Workbench / binder Workshop screen, in the binder screen's Cobblemon style ([Paint], [PaintedTexture]).
 *
 * Header: name tab, dust total on the backing, the back button (Workshop). One frame holds the tab bar (Dust, Craft,
 * Merge, Trade-up, Grade, Apply; locked ones show a lock and say what unlocks them) and three zones: inputs (left),
 * live values (middle), result and the tab's one action (right). Under it hangs a recess with the last message, or the
 * tab's rule when nothing has happened. Beside the inventory: the wallet (deposit / withdraw dust items) and the
 * auto-dust switch. Costs and previews come from the synced economy data; the server has the final say.
 */
class WorkbenchScreen(menu: WorkbenchMenu, inventory: Inventory, title: Component) :
    ScaledContainerScreen<WorkbenchMenu>(menu, inventory, title, IMAGE_W, IMAGE_H) {

    private companion object {
        const val W = IMAGE_W
        const val H = IMAGE_H
        const val TOP = 3
        const val HB = 22
        const val FY = 25
        const val FB = 150
        const val BAR_B = 41

        // Zones inside the frame.
        const val LX = 8
        const val LW = 124
        const val MX = 136
        const val MW = 112
        const val RX = 252
        const val RW = 80
        const val ZT = 44
        const val ZB = 146

        const val CARD_W = 23
        const val CARD_H = 32

        /** Right edge of the header's name plate. */
        const val NAME_RIGHT = 214

        const val DUST = 0xFFC9A8FF.toInt()
        const val GOOD = 0xFF7FE0A0.toInt()
        const val BAD = 0xFFFF8080.toInt()
        const val FAINT = 0xFF8A8A8A.toInt()
    }

    private class R(val x: Int, val y: Int, val w: Int, val h: Int) {
        fun has(mx: Double, my: Double) = mx >= x && mx < x + w && my >= y && my < y + h
    }

    private val background = PaintedTexture("workbench")
    private lateinit var search: EditBox
    private var speciesScroll = 0
    private var selectedSpecies: ResourceLocation? = null
    private var rarityIndex = 0
    private var metaIndex = 0

    private val economy get() = CardDataManager.economy
    private val tab get() = menu.tab
    private val workshop get() = !menu.data.workbench

    // ---- rectangles (relative) ------------------------------------------------------------------------------------------

    private val backButton = R(W - 4 - 27, TOP + 6, 24, 12)

    /** The tab's one action, under the result well. */
    private val action = R(RX + 2, 102, RW - 4, 13)
    private val resultWell = R(RX, ZT, RW, 54)
    private val lockRow = R(LX + 4, 100, LW - 8, 11)
    private val searchBox = R(LX + 4, ZT + 15, LW - 8, 13)
    private val speciesList = R(LX + 4, ZT + 31, LW - 8, 70)

    // Craft: three groups, each a title bar then a row of field + button.
    private fun groupY(i: Int) = ZT + i * 34
    private val randomBar = R(MX + 2, groupY(0) + 15, MW - 50, 13)
    private val randomButton = R(MX + MW - 46, groupY(0) + 15, 44, 13)
    private val raritySelect = R(MX + 2, groupY(1) + 15, MW - 50, 13)
    private val pokedexButton = R(MX + MW - 46, groupY(1) + 15, 44, 13)
    private val metaSelect = R(MX + 2, groupY(2) + 15, MW - 50, 13)
    private val metaButton = R(MX + MW - 46, groupY(2) + 15, 44, 13)

    // Beside the inventory.
    private val flankL = R(4, WorkbenchMenu.INV_PANEL_Y, WorkbenchMenu.INV_PANEL_X - 8, H - 3 - WorkbenchMenu.INV_PANEL_Y)
    private val flankR = R(
        WorkbenchMenu.INV_PANEL_X + 180,
        WorkbenchMenu.INV_PANEL_Y,
        W - 4 - (WorkbenchMenu.INV_PANEL_X + 180),
        H - 3 - WorkbenchMenu.INV_PANEL_Y
    )
    private val depositButton = R(flankL.x + 4, flankL.y + 17, flankL.w - 8, 13)
    private val withdrawButton = R(flankL.x + 4, flankL.y + 33, flankL.w - 8, 13)
    private val autoDustRow = R(flankR.x + 4, flankR.y + 17, flankR.w - 8, 11)

    override fun init() {
        super.init()
        search =
            EditBox(
                font,
                leftPos + searchBox.x + 13,
                topPos + searchBox.y + 3,
                searchBox.w - 16,
                9,
                Component.translatable("screen.cobbleboosters.workbench.search")
            )
        search.setBordered(false)
        search.setTextColor(Palette.WHITE)
        search.setHint(Component.literal("Search...").withStyle(ChatFormatting.DARK_GRAY))
        search.setResponder { speciesScroll = 0 }
        addRenderableWidget(search)
    }

    override fun removed() {
        super.removed()
        background.release()
    }

    // ---- what is on -------------------------------------------------------------------------------------------------

    private fun turnedOn(t: Tab): Boolean = when (t) {
        Tab.DUST -> true
        Tab.CRAFT -> economy.craftRandomEnabled || economy.craftPokedexEnabled || economy.metaCards.values.any { it.dustCost != null }
        Tab.MERGE -> economy.mergeEnabled
        Tab.TRADE -> economy.tradeUpEnabled
        Tab.GRADE -> economy.gradingEnabled
        Tab.APPLY -> true
    }

    private fun enabled(t: Tab): Boolean = menu.allowed(t) && turnedOn(t)

    /** Why a tab is locked, for its tooltip. */
    private fun lockedReason(t: Tab): String {
        if (!turnedOn(t)) return "Turned off on this server"
        val addon = economy.addons.values.firstOrNull { t.action in it.unlocks }
        return if (addon != null) "Needs the ${dev.pigalot.cobbleboosters.economy.BinderAddonItem.name(addon.id).string} add-on" else "Not in this Workshop"
    }

    private val dustAllowed get() = menu.allowed(Tab.DUST)

    private val tabLabels = mapOf(
        Tab.DUST to "Dust",
        Tab.CRAFT to "Craft",
        Tab.MERGE to "Merge",
        Tab.TRADE to "Trade-up",
        Tab.GRADE to "Grade",
        Tab.APPLY to "Apply"
    )
    private val tabIcons = mapOf(Tab.DUST to "gem", Tab.CRAFT to "card", Tab.MERGE to "merge", Tab.TRADE to "up", Tab.GRADE to "star", Tab.APPLY to "plug")

    private fun tabRects(): List<Pair<Tab, R>> {
        val widths = Tab.entries.map { 18 + width(tabLabels.getValue(it), smallText) }
        val total = widths.sum() + 3 * (widths.size - 1)
        var x = W / 2 - total / 2
        return Tab.entries.mapIndexed { i, t -> (t to R(x, FY + 4, widths[i], 10)).also { x += widths[i] + 3 } }
    }

    private fun recess(): R {
        val rects = tabRects()
        val x0 = rects.first().second.x - 4
        val x1 = rects.last().second.let { it.x + it.w } + 4
        return R(x0, FY + 2, x1 - x0, BAR_B - FY - 1)
    }

    private val hasOutput get() = tab == Tab.CRAFT || tab == Tab.MERGE || tab == Tab.TRADE

    private val tierColor: Int get() = (CardDisplayRegistry.binderTier(menu.data.tier)?.color ?: 0xC6C6C6) or (0xFF shl 24)
    private val titleColor: Int get() = if (workshop) Palette.shade(Palette.lerp(tierColor, Palette.LIGHT, 0.3f), 0.95f) else Palette.WHITE

    // ---- background ---------------------------------------------------------------------------------------------------

    private data class BgKey(
        val tab: Tab,
        val workbench: Boolean,
        val enabled: List<Boolean>,
        val title: String,
        val pixelScale: Int,
        val pokedex: Boolean,
        val tier: String,
    )

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        search.visible = tab == Tab.CRAFT && economy.craftPokedexEnabled && enabled(Tab.CRAFT)
        if (!search.visible) search.isFocused = false
        val key = BgKey(tab, menu.data.workbench, Tab.entries.map(::enabled), title.string, pixelScale, economy.craftPokedexEnabled, menu.data.tier)
        background.draw(g, leftPos, topPos, key, W, H) { paintBackground(it) }

        val c = GuiCanvas(g, leftPos, topPos)
        val mx = (mouseX - leftPos).toDouble()
        val my = (mouseY - topPos).toDouble()
        for ((t, r) in tabRects()) {
            val kind = when {
                t == tab -> Paint.Button.ON
                enabled(t) -> Paint.Button.GREY
                else -> Paint.Button.OFF
            }
            button(g, c, r, tabLabels.getValue(t), if (enabled(t)) tabIcons.getValue(t) else "lock", kind, r.has(mx, my))
        }
        if (workshop) {
            val hover = backButton.has(mx, my)
            Paint.button(c, backButton.x, backButton.y, backButton.w, backButton.h, if (hover) Paint.Button.RED else Paint.Button.GREY, hover)
            Paint.icon(c, "back", backButton.x + 9, backButton.y + 3, Palette.WHITE)
        }
        // Wallet and auto-dust beside the inventory.
        val canDeposit = dustAllowed && economy.dustItemValue > 0
        button(g, c, depositButton, "Deposit", null, if (canDeposit) Paint.Button.GREY else Paint.Button.OFF, depositButton.has(mx, my))
        val canWithdraw = canDeposit && ClientWallet.wallet.dust >= economy.dustItemValue
        button(g, c, withdrawButton, "Withdraw 64", null, if (canWithdraw) Paint.Button.GREY else Paint.Button.OFF, withdrawButton.has(mx, my))
        toggleRow(g, c, autoDustRow, "Spares", economy.autoDustAllowed && dustAllowed, ClientWallet.wallet.autoDust, mx, my)

        when (tab) {
            Tab.DUST -> primary(g, c, "Dust", dustValue() > 0, mx, my)
            Tab.CRAFT -> craftControls(g, c, mx, my)
            Tab.MERGE -> primary(g, c, "Merge", mergeReady(), mx, my)
            Tab.TRADE -> primary(g, c, "Trade up", tradeReady(), mx, my)
            Tab.GRADE -> gradeControls(g, c, mx, my)
            Tab.APPLY -> {
                primary(g, c, "Apply", applyReady(), mx, my)
                lockToggle(g, c, mx, my)
            }
        }
    }

    private fun button(g: GuiGraphics, c: Canvas, r: R, text: String, icon: String?, kind: Paint.Button, hover: Boolean) {
        Paint.button(c, r.x, r.y, r.w, r.h, kind, hover && kind != Paint.Button.OFF)
        val color = when (kind) {
            Paint.Button.ON -> Palette.TEAL_TEXT
            Paint.Button.OFF -> 0xFF7A7A7A.toInt()
            else -> Palette.WHITE
        }
        val s = smallText
        val iconW = if (icon != null) 10 else 0
        val label = fit(text, r.w - 6 - iconW, s)
        val tw = width(label, s)
        val x = r.x + (r.w - tw - iconW) / 2 + iconW
        val y = r.y + (r.h - (8 * s).toInt()) / 2 + if (s < 1f) 1 else 0
        if (icon != null) Paint.icon(c, icon, x - iconW, r.y + (r.h - 7) / 2, color)
        label(g, label, leftPos + x, topPos + y, color, s, shadow = kind == Paint.Button.RED || kind == Paint.Button.GREY)
    }

    /** The tab's one action: red when it can be done, dimmed when it can't. */
    private fun primary(g: GuiGraphics, c: Canvas, text: String, ready: Boolean, mx: Double, my: Double) =
        button(g, c, action, text, null, if (ready) Paint.Button.RED else Paint.Button.OFF, action.has(mx, my))

    /** A switch drawn like the binder's add-on rows: a small square (teal when on) and a label. */
    private fun toggleRow(g: GuiGraphics, c: Canvas, r: R, text: String, enabled: Boolean, on: Boolean, mx: Double, my: Double) {
        val hover = enabled && r.has(mx, my)
        if (enabled) {
            Paint.button(c, r.x, r.y + 2, 7, 7, if (on) Paint.Button.ON else Paint.Button.GREY, hover)
        } else {
            Paint.sunk(c, Shape.box(r.x, r.y + 2, 7, 7))
        }
        val state = if (enabled && on) "On" else "Off"
        val color = if (!enabled) {
            FAINT
        } else if (hover) {
            Palette.WHITE
        } else {
            Palette.LIGHT
        }
        label(g, fit("$text: $state", r.w - 12, smallText), leftPos + r.x + 11, topPos + r.y + 2, color, smallText, shadow = enabled)
    }

    private fun lockToggle(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val target = menu.slots[WorkbenchMenu.TARGET].item
        val card = EconomyService.kind(target)?.takeIf { it != "meta" } != null
        val locked = CardStatus.of(target).locked
        val hover = card && lockRow.has(mx, my)
        if (card) {
            Paint.button(c, lockRow.x, lockRow.y + 2, 7, 7, if (locked) Paint.Button.ON else Paint.Button.GREY, hover)
        } else {
            Paint.sunk(c, Shape.box(lockRow.x, lockRow.y + 2, 7, 7))
        }
        val text = if (!card) {
            "Lock: no card"
        } else if (locked) {
            "Locked"
        } else {
            "Not locked"
        }
        label(
            g,
            text,
            leftPos + lockRow.x + 11,
            topPos + lockRow.y + 2,
            if (!card) {
                FAINT
            } else if (hover) {
                Palette.WHITE
            } else {
                Palette.LIGHT
            },
            smallText,
            shadow = card
        )
    }

    private fun paintBackground(c: ImageCanvas) {
        val extra = mutableListOf<Shape>()
        // Header: name plate (folder tab with the name, then a plate with dots), the dust total on the backing.
        val tw = 15 + width(title) + 5
        extra +=
            Shape.polygon(
                4 + tw - 4 to TOP + 1,
                4 + tw + 16 to TOP + 1,
                4 + tw + 19 to TOP + 6,
                NAME_RIGHT + 2 to TOP + 6,
                NAME_RIGHT + 2 to HB,
                4 + tw - 4 to HB
            )
        Paint.plate(
            c,
            Shape.polygon(4 to TOP, 4 + tw to TOP, 4 + tw + 3 to TOP + 5, NAME_RIGHT to TOP + 5, NAME_RIGHT to HB, 4 to HB),
            0xFF828282.toInt(),
            0xFF6E6E6E.toInt(),
        )
        Paint.icon(c, if (workshop) "book" else "wrench", 9, TOP + 3, if (workshop) titleColor else Palette.LIGHT)
        val textEnd = 4 + maxOf(tw, width(subtitle(), smallText) + 12) + 8
        if (NAME_RIGHT - 8 - textEnd > 8) Paint.dots(c, textEnd, TOP + 9, NAME_RIGHT - 8 - textEnd, 9, Palette.DOTS_ON_PLATE)
        // Right of the name: the dust total sits on the backing over a 3 px ledge; a Workshop's plate steps up for the back button.
        val rx = NAME_RIGHT + 4
        extra += Shape.box(rx - 2, TOP, W - 4 - rx + 2, HB - TOP)
        if (workshop) {
            Paint.plate(c, Shape.polygon(rx to HB - 3, W - 4 - 36 to HB - 3, W - 4 - 30 to TOP + 3, W - 4 to TOP + 3, W - 4 to HB, rx to HB))
        } else {
            Paint.plate(c, Shape.box(rx, HB - 3, W - 4 - rx, 3))
        }

        // The frame: tab bar as its header (recess), then the three zones.
        Paint.plate(c, Shape.polygon(8 to FY, W - 8 to FY, W - 4 to FY + 4, W - 4 to FB - 8, W - 12 to FB, 12 to FB, 4 to FB - 8, 4 to FY + 4))
        val r = recess()
        Shape.polygon(r.x to r.y, r.x + r.w to r.y, r.x + r.w + 3 to BAR_B, r.x - 3 to BAR_B).fill(c, Palette.BACK)
        Shape.polygon(
            r.x + 1 to r.y + 1,
            r.x + r.w - 1 to r.y + 1,
            r.x + r.w + 1 to BAR_B,
            r.x - 1 to BAR_B
        ).gradient(c, 0xFF242424.toInt(), 0xFF2C2C2C.toInt())
        Paint.dots(c, 10, FY + 4, r.x - 8 - 10 - 2, 9, Palette.DOTS_ON_PLATE)
        Paint.dots(c, r.x + r.w + 9, FY + 4, W - 10 - (r.x + r.w + 9), 9, Palette.DOTS_ON_PLATE)
        paintZones(c)

        // Below the frame: a recess for the message, then wallet | inventory | auto-dust.
        extra += Shape.box(2, FB - 10, W - 4, WorkbenchMenu.INV_PANEL_Y - FB + 12)
        Paint.sunk(c, Shape.polygon(40 to FB + 1, W - 40 to FB + 1, W - 46 to FB + 13, 46 to FB + 13), 0xFF242424.toInt(), 0xFF2A2A2A.toInt())
        val px = WorkbenchMenu.INV_PANEL_X
        val py = WorkbenchMenu.INV_PANEL_Y
        Paint.plate(c, Shape.box(px, py, 176, H - 3 - py, 2), 0xFFD6D6D6.toInt(), 0xFFBABABA.toInt(), Palette.WHITE)
        for (row in 0 until 3) for (col in 0 until 9) Paint.slot(c, WorkbenchMenu.INV_X + col * 18, WorkbenchMenu.INV_Y + row * 18)
        for (col in 0 until 9) Paint.slot(c, WorkbenchMenu.INV_X + col * 18, WorkbenchMenu.INV_Y + 58)
        for ((f, icon, used) in listOf(Triple(flankL, "gem", withdrawButton.y + withdrawButton.h), Triple(flankR, "spark", autoDustRow.y + autoDustRow.h))) {
            Paint.plate(c, Shape.box(f.x, f.y, f.w, f.h, 3, if (f === flankL) "tl bl" else "tr br"))
            Paint.titleBar(c, f.x + 3, f.y + 3, f.w - 6, icon)
            if (f.y + f.h - 6 - (used + 4) > 4) Paint.dots(c, f.x + 5, used + 4, f.w - 10, f.y + f.h - 6 - (used + 4), Palette.DOTS_ON_PLATE)
        }
        Paint.backing(c, 2, extra)
    }

    private fun subtitle(): String {
        val n = Tab.entries.count(::enabled)
        return if (workshop) "Workshop · $n of 6" else "$n actions"
    }

    private fun paintZones(c: Canvas) {
        // Left: inputs, titled.
        Paint.sunk(c, Shape.box(LX, ZT, LW, ZB - ZT, 4, "bl"))
        Paint.titleBar(c, LX + 3, ZT + 2, LW - 6, tabIcons.getValue(tab))
        // Middle: live values (Craft uses it for its three groups).
        if (tab == Tab.CRAFT) {
            for (i in 0..2) Paint.titleBar(c, MX, groupY(i) + 2, MW, listOf("ball", "card", "spark")[i])
            Paint.dots(c, MX + 4, groupY(2) + 32, MW - 8, ZB - (groupY(2) + 32) - 2, Palette.DOTS_ON_PLATE)
        } else {
            Paint.sunk(c, Shape.box(MX, ZT, MW, ZB - ZT, 1))
            Paint.titleBar(c, MX + 3, ZT + 2, MW - 6, tabIcons.getValue(tab))
        }
        // Right: result well, then the action; dots in the space under it.
        Paint.sunk(c, Shape.box(resultWell.x, resultWell.y, resultWell.w, resultWell.h, 1))
        Paint.titleBar(c, resultWell.x + 3, resultWell.y + 2, resultWell.w - 6, "box")
        if (hasOutput) {
            Paint.sleeve(c, WorkbenchMenu.OUTPUT_X, WorkbenchMenu.OUTPUT_Y, CARD_W, CARD_H)
        } else if (tab == Tab.APPLY || tab == Tab.GRADE) {
            Paint.watermark(c, resultWell.x + resultWell.w / 2, resultWell.y + 33, 14, 0xFF4E4E4E.toInt())
        }
        val dotsTop = if (tab == Tab.CRAFT) resultWell.y + resultWell.h + 4 else action.y + action.h + 4
        if (ZB - dotsTop > 4) Paint.dots(c, RX + 4, dotsTop, RW - 8, ZB - dotsTop - 4, Palette.DOTS_ON_PLATE)

        when (tab) {
            Tab.DUST, Tab.MERGE, Tab.TRADE -> {
                for (i in 0 until WorkbenchMenu.GRID) Paint.darkSlot(c, WorkbenchMenu.GRID_X + (i % 6) * 18, WorkbenchMenu.GRID_Y + (i / 6) * 18)
            }
            Tab.CRAFT -> {
                if (economy.craftPokedexEnabled) {
                    Paint.sunk(c, Shape.box(searchBox.x, searchBox.y, searchBox.w, searchBox.h, 1), 0xFF2A2A2A.toInt(), 0xFF323232.toInt())
                    Paint.icon(c, "search", searchBox.x + 3, searchBox.y + 3, Palette.LIGHT)
                } else {
                    Paint.watermark(c, LX + LW / 2, ZT + 55, 22, 0xFF4E4E4E.toInt())
                }
            }
            Tab.GRADE, Tab.APPLY -> {
                Paint.sleeve(c, WorkbenchMenu.TARGET_X, WorkbenchMenu.TARGET_Y, CARD_W, CARD_H)
                if (tab == Tab.APPLY) {
                    Paint.sleeve(c, WorkbenchMenu.TOOL_X, WorkbenchMenu.TOOL_Y, CARD_W, CARD_H)
                    Paint.icon(c, "plus", WorkbenchMenu.TARGET_X + CARD_W + 4, WorkbenchMenu.TARGET_Y + CARD_H / 2 - 3, Palette.LIGHT)
                }
            }
        }
    }

    // ---- card slots (target, tool, output) drawn and hit-tested at card size ----------------------------------------

    private fun bigSlot(slot: Slot) = slot.index == WorkbenchMenu.TARGET || slot.index == WorkbenchMenu.TOOL || slot.index == WorkbenchMenu.OUTPUT

    override fun renderSlot(g: GuiGraphics, slot: Slot) {
        if (!bigSlot(slot)) return super.renderSlot(g, slot)
        val stack = slot.item
        if (stack.isEmpty) return
        g.pose().pushPose()
        g.pose().translate(slot.x + (CARD_W - 32) / 2f, slot.y.toFloat(), 0f)
        g.pose().scale(2f, 2f, 1f)
        g.renderItem(stack, 0, 0)
        g.renderItemDecorations(font, stack, 0, 0)
        g.pose().popPose()
    }

    override fun isHovering(x: Int, y: Int, w: Int, h: Int, mouseX: Double, mouseY: Double): Boolean {
        if (w == 16 && h == 16) {
            val slot = menu.slots.firstOrNull { it.x == x && it.y == y && it.isActive && bigSlot(it) }
            if (slot != null) return super.isHovering(x - 1, y - 1, CARD_W + 2, CARD_H + 2, mouseX, mouseY)
        }
        return super.isHovering(x, y, w, h, mouseX, mouseY)
    }

    // ---- per tab ----------------------------------------------------------------------------------------------------

    private fun gridCards() = (0 until WorkbenchMenu.GRID).map { menu.slots[it].item }.filter { !it.isEmpty }

    private fun dust(n: Number) = String.format(java.util.Locale.ROOT, "%,d", n.toLong())

    /** A dust amount for tight spaces: 99,999 in full, then 123.4k, then 1.2M. */
    private fun shortDust(n: Long) = when {
        n < 100_000 -> dust(n)
        n < 1_000_000 -> String.format(java.util.Locale.ROOT, "%.1fk", n / 1000.0)
        else -> String.format(java.util.Locale.ROOT, "%.1fM", n / 1_000_000.0)
    }

    private fun dustOf(stack: ItemStack): Int {
        val kind = EconomyService.kind(stack) ?: return 0
        val status = CardStatus.of(stack)
        if (status.locked) return 0
        return economy.dustValue(kind, EconomyService.rarity(stack) ?: return 0, status) * stack.count
    }

    private fun dustValue(): Long {
        val cards = gridCards()
        return cards.sumOf(::dustOf).toLong() + cards.filter { it.`is`(ModItems.CARD_DUST) }.sumOf { it.count * economy.dustItemValue }.toLong()
    }

    /** Species the Pokédex allows, with lower-case names; rebuilt at most once a second (the screen draws every frame). */
    private var dexCache: List<Pair<Species, String>> = emptyList()
    private var dexCacheAt = Long.MIN_VALUE
    private var searchCache: Pair<String, List<Species>>? = null

    private fun knownSpecies(): List<Species> {
        val now = Util.getMillis()
        if (now - dexCacheAt > 1000) {
            val need = if (economy.craftPokedexRequires == "seen") PokedexEntryProgress.SEEN else PokedexEntryProgress.OWNED
            val dex = CobblemonClient.clientPokedexData
            val fresh = PokemonSpecies.implemented
                .filter { dex.getHighestKnowledgeForSpecies(it.resourceIdentifier) >= need }
                .sortedBy { it.nationalPokedexNumber }
                .map { it to it.translatedName.string.lowercase() }
            if (fresh.map { it.first } != dexCache.map { it.first }) searchCache = null
            dexCache = fresh
            dexCacheAt = now
        }
        val q = search.value.trim().lowercase()
        searchCache?.let { (query, list) -> if (query == q) return list }
        return dexCache.filter { q.isEmpty() || it.second.contains(q) }.map { it.first }.also { searchCache = q to it }
    }

    private fun pokedexRarities() = economy.craftPokedexCost.keys.sortedBy { CardDisplayRegistry.rarity(it)?.order ?: 0 }

    private fun craftableMetas() = economy.metaCards.values.filter { it.dustCost != null }.sortedBy { it.id.toString() }

    private val listRows get() = speciesList.h / 10

    /** A cost on a button: gem icon and amount, dimmed when it can't be afforded. */
    private fun costButton(g: GuiGraphics, c: Canvas, r: R, cost: Long, ready: Boolean, mx: Double, my: Double) =
        button(g, c, r, shortDust(cost), "gem_full", if (ready) Paint.Button.GREY else Paint.Button.OFF, r.has(mx, my))

    /** A selector: a dark field with arrows at each end and the choice in the middle. */
    private fun selector(g: GuiGraphics, c: Canvas, r: R, text: String, mx: Double, my: Double) {
        Paint.sunk(c, Shape.box(r.x, r.y, r.w, r.h, 1), 0xFF2A2A2A.toInt(), 0xFF323232.toInt())
        val leftHover = r.has(mx, my) && mx < r.x + r.w / 2
        val rightHover = r.has(mx, my) && mx >= r.x + r.w / 2
        Paint.icon(c, "left", r.x + 3, r.y + 3, if (leftHover) Palette.WHITE else Palette.RIM)
        Paint.icon(c, "right", r.x + r.w - 7, r.y + 3, if (rightHover) Palette.WHITE else Palette.RIM)
        val s = smallText
        val label = fit(text, r.w - 20, s)
        label(g, label, leftPos + r.x + (r.w - width(label, s)) / 2, topPos + r.y + 3, Palette.WHITE, s)
    }

    private fun craftControls(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val have = ClientWallet.wallet.dust
        // Random, with the pity count as a bar.
        if (economy.craftRandomEnabled) {
            Paint.sunk(c, Shape.box(randomBar.x, randomBar.y, randomBar.w, randomBar.h, 1), 0xFF2A2A2A.toInt(), 0xFF323232.toInt())
            if (economy.pityAfter > 0) {
                val fill = ((randomBar.w - 4) * ClientWallet.wallet.pity / economy.pityAfter).coerceIn(0, randomBar.w - 4)
                c.rect(randomBar.x + 2, randomBar.y + randomBar.h - 4, fill, 2, DUST)
            }
            costButton(g, c, randomButton, economy.craftRandomCost.toLong(), have >= economy.craftRandomCost, mx, my)
        }
        // Pokédex: species on the left, rarity and craft here.
        if (economy.craftPokedexEnabled) {
            val list = knownSpecies()
            speciesScroll = speciesScroll.coerceIn(0, maxOf(0, list.size - listRows))
            list.drop(speciesScroll).take(listRows).forEachIndexed { i, sp ->
                val ry = speciesList.y + i * 10
                val selected = sp.resourceIdentifier == selectedSpecies
                if (selected) c.rect(speciesList.x, ry, speciesList.w, 10, Palette.TEAL)
                val hover = !selected && mx >= speciesList.x && mx < speciesList.x + speciesList.w && my >= ry && my < ry + 10
                if (hover) c.rect(speciesList.x, ry, speciesList.w, 10, 0xFF4E4E4E.toInt())
                val text = fit("#${sp.nationalPokedexNumber} ${sp.translatedName.string}", speciesList.w - 6, smallText)
                label(g, text, leftPos + speciesList.x + 3, topPos + ry + 2, if (selected) Palette.TEAL_TEXT else Palette.WHITE, smallText)
            }
            if (list.isEmpty()) {
                Paint.watermark(c, LX + LW / 2, speciesList.y + 34, 20, 0xFF4E4E4E.toInt())
                label(g, "No Pokédex entries yet", leftPos + speciesList.x + 3, topPos + speciesList.y + 2, FAINT, smallText)
            }
            val rarities = pokedexRarities()
            if (rarities.isNotEmpty()) {
                rarityIndex = rarityIndex.coerceIn(0, rarities.size - 1)
                val r = rarities[rarityIndex]
                selector(g, c, raritySelect, CardDisplayRegistry.rarityName(r).string, mx, my)
                val cost = economy.craftPokedexCost.getValue(r)
                costButton(g, c, pokedexButton, cost.toLong(), selectedSpecies != null && have >= cost, mx, my)
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            metaIndex = metaIndex.coerceIn(0, metas.size - 1)
            val m = metas[metaIndex]
            val name = TrainerCardItem.name(m.id, CustomCardKind.META).string
            selector(g, c, metaSelect, name, mx, my)
            costButton(g, c, metaButton, m.dustCost!!.toLong(), have >= m.dustCost!!, mx, my)
        }
    }

    /** Pokémon cards in the grid, if they're all the same species and rarity. */
    private fun mergeGroup(): Pair<Int, CardData>? {
        val cards = gridCards()
        if (cards.isEmpty()) return null
        val data = cards.map { it.get(ModComponents.CARD) ?: return null }
        val f = data.first()
        if (data.any { it.species != f.species || it.rarity != f.rarity }) return null
        return cards.size to f
    }

    private fun mergeReady(): Boolean {
        val group = mergeGroup() ?: return false
        val step = economy.mergeSteps[group.second.rarity] ?: return false
        return group.first == step.count && ClientWallet.wallet.dust >= step.dust && gridCards().none { CardStatus.of(it).locked }
    }

    private fun tradeReady(): Boolean {
        val cards = gridCards()
        val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity ?: return false
        val need = economy.tradeUpSteps[rarity] ?: return false
        return cards.size == need &&
            cards.all { it.get(ModComponents.CARD)?.rarity == rarity && !CardStatus.of(it).locked } &&
            ClientWallet.wallet.dust >= economy.tradeUpDust
    }

    /** Grade shows only the action that applies: grade an ungraded card, or try to raise a graded one. */
    private fun gradeControls(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val target = menu.slots[WorkbenchMenu.TARGET].item
        val card = EconomyService.kind(target)?.takeIf { it != "meta" } != null
        val status = CardStatus.of(target)
        val have = ClientWallet.wallet.dust
        if (card && status.grade > 0) {
            val up = economy.gradeUpgrades[status.grade]?.takeIf { status.grade in 1..9 }
            primary(g, c, if (up != null) "Upgrade" else "Max grade", up != null && have >= up.cost, mx, my)
        } else {
            primary(g, c, "Grade", card && have >= economy.gradingCost, mx, my)
        }
        lockToggle(g, c, mx, my)
    }

    private fun applyReady(): Boolean {
        val tool = menu.slots[WorkbenchMenu.TOOL].item
        // In a Workshop an add-on goes on the Workshop's own binder, so it needs nothing in the target slot.
        val forThisBinder = workshop && tool.`is`(ModItems.BINDER_ADDON)
        return !tool.isEmpty && (forThisBinder || !menu.slots[WorkbenchMenu.TARGET].item.isEmpty)
    }

    // ---- labels ---------------------------------------------------------------------------------------------------------

    private fun bold(text: String): Component = Component.literal(text).withStyle(ChatFormatting.BOLD)

    /** A title bar's text and an optional count on its right (left out if they'd touch). */
    private fun titled(g: GuiGraphics, x: Int, y: Int, w: Int, title: String, count: String? = null) {
        val s = smallText
        label(g, bold(title), x + 13, y + 3, Palette.WHITE, s)
        if (count != null) {
            val cw = width(count, s)
            if (x + 13 + width(bold(title), s) + 4 <= x + w - 4 - cw) label(g, count, x + w - 4 - cw, y + 3, Palette.LIGHT, s)
        }
    }

    /** Value lines in the middle zone. */
    private fun values(g: GuiGraphics, lines: List<Pair<String, Int>>) {
        val s = smallText
        val pitch = if (s < 1f) 9 else 10
        lines.forEachIndexed { i, (text, color) -> label(g, fit(text, MW - 10, s), MX + 5, ZT + 17 + i * pitch, color, s, shadow = color != FAINT) }
    }

    /** A gem and an amount, at ([x], [y]). */
    private fun cost(g: GuiGraphics, x: Int, y: Int, amount: Long, color: Int = DUST) {
        Paint.icon(GuiCanvas(g), "gem_full", x, y, color)
        label(g, shortDust(amount), x + 10, y, color, smallText, shadow = true)
    }

    override fun renderLabels(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val s = smallText
        val w = ClientWallet.wallet
        // Header: name and subtitle; the dust total right-aligned on the backing.
        label(g, title, 19, TOP + 2, titleColor, shadow = true)
        label(g, subtitle(), 10, TOP + 11, Palette.TEXT_DARK, s)
        val total = bold(shortDust(w.dust))
        val right = if (workshop) W - 4 - 36 else W - 8
        val tx = right - width(total)
        label(g, total, tx, TOP + 5, DUST, shadow = true)
        Paint.icon(GuiCanvas(g), "gem_full", tx - 10, TOP + 5, DUST)

        hoveredSlot?.takeIf { bigSlot(it) }?.let { g.fill(RenderType.guiOverlay(), it.x, it.y, it.x + CARD_W, it.y + CARD_H, 0x60FFFFFF) }

        titled(g, flankL.x + 3, flankL.y + 3, flankL.w - 6, "Wallet")
        titled(g, flankR.x + 3, flankR.y + 3, flankR.w - 6, "Auto-dust")
        titled(g, resultWell.x + 3, resultWell.y + 2, resultWell.w - 6, if (tab == Tab.DUST) "Value" else "Result")

        when (tab) {
            Tab.DUST -> {
                val cards = gridCards()
                titled(g, LX + 3, ZT + 2, LW - 6, "Cards to dust", "${cards.size}")
                titled(g, MX + 3, ZT + 2, MW - 6, "You get")
                val cardCount = cards.count { EconomyService.kind(it) != null }
                val items = cards.filter { it.`is`(ModItems.CARD_DUST) }.sumOf { it.count }
                val locked = cards.count { CardStatus.of(it).locked }
                val lines = mutableListOf<Pair<String, Int>>()
                lines += "$cardCount card${if (cardCount == 1) "" else "s"}" to Palette.WHITE
                if (items > 0) lines += "$items dust item${if (items == 1) "" else "s"}" to Palette.WHITE
                if (locked > 0) lines += "$locked locked: skipped" to BAD
                values(g, lines)
                val v = bold("+${shortDust(dustValue())}")
                val vx = resultWell.x + (resultWell.w - width(v) - 10) / 2 + 10
                label(g, v, vx, resultWell.y + 28, DUST, shadow = true)
                Paint.icon(GuiCanvas(g), "gem_full", vx - 10, resultWell.y + 28, DUST)
            }
            Tab.CRAFT -> {
                titled(g, LX + 3, ZT + 2, LW - 6, "Pokédex", if (economy.craftPokedexEnabled) "${knownSpecies().size}" else null)
                titled(g, MX, groupY(0) + 2, MW, "Random", if (economy.pityAfter > 0) "${w.pity}/${economy.pityAfter}" else null)
                titled(g, MX, groupY(1) + 2, MW, "Pick a Pokémon")
                titled(g, MX, groupY(2) + 2, MW, "Meta card")
                if (economy.craftRandomEnabled) label(g, "Pity", randomBar.x + 4, randomBar.y + 2, FAINT, s)
                if (!economy.craftRandomEnabled) label(g, "Off on this server", MX + 4, groupY(0) + 18, FAINT, s)
                if (!economy.craftPokedexEnabled) label(g, "Off on this server", MX + 4, groupY(1) + 18, FAINT, s)
                if (craftableMetas().isEmpty()) label(g, "None to craft", MX + 4, groupY(2) + 18, FAINT, s)
            }
            Tab.MERGE -> {
                val group = mergeGroup()
                val step = group?.let { economy.mergeSteps[it.second.rarity] }
                titled(g, LX + 3, ZT + 2, LW - 6, "Copies", if (group != null && step != null) "${group.first}/${step.count}" else null)
                titled(g, MX + 3, ZT + 2, MW - 6, "Makes")
                if (group != null && step != null) {
                    val lines = mutableListOf<Pair<String, Int>>()
                    nextRarityName(group.second.rarity)?.let { lines += it to Palette.WHITE }
                    lines += "Keeps the best effects" to FAINT
                    values(g, lines)
                    cost(g, MX + 5, ZB - 14, step.dust.toLong(), if (w.dust >= step.dust) DUST else BAD)
                } else if (gridCards().isNotEmpty()) {
                    values(g, listOf((if (group == null) "Cards don't match" else "Can't merge this rarity") to BAD))
                }
            }
            Tab.TRADE -> {
                val cards = gridCards()
                val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity
                val need = rarity?.let { economy.tradeUpSteps[it] }
                titled(g, LX + 3, ZT + 2, LW - 6, "Cards", if (need != null) "${cards.size}/$need" else null)
                titled(g, MX + 3, ZT + 2, MW - 6, "Makes")
                if (rarity != null && need != null) {
                    values(g, listOf((nextRarityName(rarity)?.let { "A random $it" } ?: "-") to Palette.WHITE))
                    if (economy.tradeUpDust > 0) cost(g, MX + 5, ZB - 14, economy.tradeUpDust.toLong(), if (w.dust >= economy.tradeUpDust) DUST else BAD)
                }
            }
            Tab.GRADE -> gradeLabels(g, w.dust)
            Tab.APPLY -> {
                titled(g, LX + 3, ZT + 2, LW - 6, "Card + tool")
                titled(g, MX + 3, ZT + 2, MW - 6, "Effect")
                values(g, applyLines())
            }
        }

        // The last message, or the tab's rule when nothing has happened.
        val age = Util.getMillis() - ClientWallet.messageAt
        val recent = w.message.string.isNotEmpty() && age < 6000
        val text = if (recent) w.message.string else rule()
        val color = if (!recent) {
            FAINT
        } else if (w.success) {
            GOOD
        } else {
            BAD
        }
        val fitted = fit(text, W - 100, s)
        label(g, fitted, W / 2 - width(fitted, s) / 2, FB + 4, color, s, shadow = recent)
    }

    private fun gradeLabels(g: GuiGraphics, have: Long) {
        val s = smallText
        val target = menu.slots[WorkbenchMenu.TARGET].item
        val status = CardStatus.of(target)
        titled(g, LX + 3, ZT + 2, LW - 6, "Card")
        // The grade itself, large, beside the card.
        val gx = WorkbenchMenu.TARGET_X + CARD_W + 12
        if (!target.isEmpty) {
            label(g, bold(if (status.grade > 0) "${status.grade}" else "-"), gx, WorkbenchMenu.TARGET_Y + 4, Palette.WHITE, 2f, shadow = true)
            val sub = if (status.grade > 0) String.format(java.util.Locale.ROOT, "x%.2f", economy.gradeMultiplier(status.grade)) else "Ungraded"
            label(g, sub, gx, WorkbenchMenu.TARGET_Y + 24, if (status.grade > 0) GOOD else FAINT, s)
        }
        val up = economy.gradeUpgrades[status.grade]?.takeIf { status.grade in 1..9 }
        titled(g, MX + 3, ZT + 2, MW - 6, if (status.grade > 0) "Upgrade" else "Grading")
        when {
            status.grade > 0 && up != null -> {
                values(g, listOf("${(up.success * 100).toInt()}% chance of +1" to Palette.WHITE, "A miss keeps the grade" to FAINT))
                cost(g, MX + 5, ZB - 14, up.cost.toLong(), if (have >= up.cost) DUST else BAD)
            }
            status.grade >= 10 -> values(g, listOf("Already the top grade" to FAINT))
            else -> {
                values(g, listOf("Grades a card 1 to 10" to Palette.WHITE, "Higher: stronger effects" to FAINT))
                cost(g, MX + 5, ZB - 14, economy.gradingCost.toLong(), if (have >= economy.gradingCost) DUST else BAD)
            }
        }
    }

    private fun rule(): String = when (tab) {
        Tab.DUST -> "Rarer, graded and foil cards give more dust"
        Tab.CRAFT -> "Craft at random, or pick a Pokémon you've caught"
        Tab.MERGE -> "Copies of one Pokémon, at one rarity"
        Tab.TRADE -> "Any Pokémon, all at one rarity"
        Tab.GRADE -> "A higher grade makes a card's effects stronger"
        Tab.APPLY -> if (workshop) "Meta card on a card, or an add-on on this binder" else "Meta card on a card, or an add-on on a binder"
    }

    private fun applyLines(): List<Pair<String, Int>> {
        val tool = menu.slots[WorkbenchMenu.TOOL].item
        val lines = mutableListOf<Pair<String, Int>>()
        val metaId = tool.get(ModComponents.META_CARD)?.trainer
        val meta = metaId?.let { economy.metaCards[it] }
        if (meta != null) {
            val line = Component.translatable(
                "cobbleboosters.meta_action.${meta.action}",
                meta.steps,
                meta.foil?.let { CardStatusText.foilName(it.toString()) } ?: "",
            )
            lines += line.string to Palette.WHITE
            if (meta.requiresFoil) lines += "Needs a foil card" to FAINT
            if (meta.requiresGrade) lines += "Needs a graded card" to FAINT
            meta.maxRarity?.let { lines += "Up to ${CardDisplayRegistry.rarityName(it).string}" to FAINT }
        }
        tool.get(ModComponents.BINDER_ADDON)?.let { id ->
            lines += BinderAddonItem.name(id).string to Palette.WHITE
            lines += (if (workshop) "Goes on this binder" else "Goes on the binder") to FAINT
        }
        if (lines.isEmpty()) lines += "Put a meta card or add-on in" to FAINT
        return lines
    }

    private fun nextRarityName(id: ResourceLocation): String? {
        val list = CardDisplayRegistry.current.rarities.sortedBy { it.order }
        val i = list.indexOfFirst { it.id == id }
        return list.getOrNull(i + 1)?.let { CardDisplayRegistry.rarityName(it.id).string }
    }

    override fun renderOverlay(g: GuiGraphics, mouseX: Int, mouseY: Int, designX: Int, designY: Int) {
        val mx = (designX - leftPos).toDouble()
        val my = (designY - topPos).toDouble()
        for ((t, r) in tabRects()) {
            if (r.has(mx, my) && !enabled(t)) {
                g.renderTooltip(font, Component.literal(lockedReason(t)), mouseX, mouseY)
                return
            }
        }
        super.renderOverlay(g, mouseX, mouseY, designX, designY)
    }

    // ---- input ------------------------------------------------------------------------------------------------------------

    private fun press(id: Int) {
        val player = minecraft!!.player ?: return
        if (menu.clickMenuButton(player, id)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    override fun onClick(x: Double, y: Double, button: Int): Boolean {
        val mx = x - leftPos
        val my = y - topPos
        if (workshop && backButton.has(mx, my)) {
            press(WorkbenchMenu.BUTTON_BACK)
            return true
        }
        for ((t, r) in tabRects()) {
            if (r.has(mx, my)) {
                if (enabled(t)) press(WorkbenchMenu.BUTTON_TAB + t.ordinal)
                return true
            }
        }
        if (tab == Tab.CRAFT && search.visible && search.mouseClicked(x, y, button)) {
            setFocused(search)
            return true
        }
        search.isFocused = false
        if (depositButton.has(mx, my)) {
            press(WorkbenchMenu.BUTTON_DEPOSIT)
            return true
        }
        if (withdrawButton.has(mx, my)) {
            press(WorkbenchMenu.BUTTON_WITHDRAW)
            return true
        }
        if (autoDustRow.has(mx, my) && economy.autoDustAllowed) {
            press(WorkbenchMenu.BUTTON_AUTO_DUST)
            return true
        }
        val handled = when (tab) {
            Tab.DUST -> action.has(mx, my).also { if (it) press(WorkbenchMenu.BUTTON_DUST) }
            Tab.CRAFT -> craftClick(mx, my)
            Tab.MERGE -> action.has(mx, my).also { if (it) press(WorkbenchMenu.BUTTON_MERGE) }
            Tab.TRADE -> action.has(mx, my).also { if (it) press(WorkbenchMenu.BUTTON_TRADE) }
            Tab.GRADE -> when {
                action.has(mx, my) -> {
                    val graded = CardStatus.of(menu.slots[WorkbenchMenu.TARGET].item).grade > 0
                    press(if (graded) WorkbenchMenu.BUTTON_GRADE_UP else WorkbenchMenu.BUTTON_GRADE)
                    true
                }
                lockRow.has(mx, my) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
            Tab.APPLY -> when {
                action.has(mx, my) -> press(WorkbenchMenu.BUTTON_APPLY).let { true }
                lockRow.has(mx, my) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
        }
        return handled || super.onClick(x, y, button)
    }

    private fun craftClick(mx: Double, my: Double): Boolean {
        if (economy.craftRandomEnabled && randomButton.has(mx, my)) {
            press(WorkbenchMenu.BUTTON_CRAFT_RANDOM)
            return true
        }
        if (economy.craftPokedexEnabled) {
            if (speciesList.has(mx, my)) {
                val row = ((my - speciesList.y) / 10).toInt()
                selectedSpecies = knownSpecies().drop(speciesScroll).getOrNull(row)?.resourceIdentifier
                return true
            }
            val rarities = pokedexRarities()
            if (raritySelect.has(mx, my) && rarities.isNotEmpty()) {
                val step = if (mx < raritySelect.x + raritySelect.w / 2) -1 else 1
                rarityIndex = Math.floorMod(rarityIndex + step, rarities.size)
                return true
            }
            if (pokedexButton.has(mx, my)) {
                val s = selectedSpecies ?: return true
                val r = rarities.getOrNull(rarityIndex) ?: return true
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.POKEDEX, s, r))
                return true
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            if (metaSelect.has(mx, my)) {
                val step = if (mx < metaSelect.x + metaSelect.w / 2) -1 else 1
                metaIndex = Math.floorMod(metaIndex + step, metas.size)
                return true
            }
            if (metaButton.has(mx, my)) {
                val m = metas[metaIndex.coerceIn(0, metas.size - 1)]
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.META, m.id, m.card.rarity))
                return true
            }
        }
        return false
    }

    override fun onScroll(x: Double, y: Double, sx: Double, sy: Double): Boolean {
        if (tab == Tab.CRAFT && speciesList.has(x - leftPos, y - topPos)) {
            speciesScroll = (speciesScroll - kotlin.math.sign(sy).toInt()).coerceAtLeast(0)
            return true
        }
        return super.onScroll(x, y, sx, sy)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (search.isFocused && search.visible && keyCode != GLFW.GLFW_KEY_ESCAPE) return search.keyPressed(keyCode, scanCode, modifiers) || true
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean =
        if (search.isFocused && search.visible) search.charTyped(codePoint, modifiers) else super.charTyped(codePoint, modifiers)
}
