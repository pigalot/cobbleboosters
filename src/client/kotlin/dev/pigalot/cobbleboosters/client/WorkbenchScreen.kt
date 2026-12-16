package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.CobblemonClient
import dev.pigalot.cobbleboosters.card.CardStatus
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
 * Header: name tab, dust total on the backing, the back button (Workshop). A tab bar (Dust, Craft, Merge, Trade-up,
 * Grade, Apply; tabs the menu doesn't allow or the economy data turns off are dimmed). The work frame has three zones:
 * inputs (left), information (middle), result and actions (right); the last message hangs under it; then the
 * inventory. Costs and previews come from the synced economy data; the server has the final say.
 */
class WorkbenchScreen(menu: WorkbenchMenu, inventory: Inventory, title: Component) :
    ScaledContainerScreen<WorkbenchMenu>(menu, inventory, title, IMAGE_W, IMAGE_H) {

    private companion object {
        const val W = IMAGE_W
        const val H = IMAGE_H
        const val TOP = 3
        const val HB = 22
        const val BAR_Y = 25
        const val BAR_B = 41
        const val FY = 44
        const val FB = 150

        // Zones inside the frame.
        const val LX = 8
        const val LW = 124
        const val MX = 136
        const val MW = 112
        const val RX = 252
        const val RW = 80
        const val ZT = 48
        const val ZB = 144

        /** Right edge of the header's name plate; the dust total and back button sit to its right. */
        const val NAME_RIGHT = 222

        const val CARD_W = 23
        const val CARD_H = 32

        const val DUST = 0xFFC9A8FF.toInt()
        const val GOOD = 0xFF7FE0A0.toInt()
        const val BAD = 0xFFFF8080.toInt()
        const val DIM = 0xFFA8A8A8.toInt()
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

    // ---- clickable areas (relative) ------------------------------------------------------------------------------------

    private val backButton = R(W - 4 - 27, TOP + 6, 24, 12)
    private val actions = (0 until 3).map { R(RX + 2, 98 + it * 16, RW - 4, 13) }
    private val autoDust = R(LX + 4, 106, LW - 8, 13)
    private val searchBox = R(LX + 4, 64, LW - 8, 13)
    private val speciesList = R(LX + 4, 80, LW - 8, 62)
    private val craftRandom = R(MX + 2, 50, MW - 4, 13)
    private val rarityCycle = R(MX + 2, 86, MW - 4, 12)
    private val craftPokedex = R(MX + 2, 100, MW - 4, 13)
    private val metaCycle = R(MX + 2, 117, MW - 4, 12)
    private val craftMeta = R(MX + 2, 131, MW - 4, 13)
    private val resultWell = R(RX + 14, ZT + 3, RW - 28, 42)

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

    private fun enabled(t: Tab): Boolean = menu.allowed(t) &&
        when (t) {
            Tab.DUST -> true
            Tab.CRAFT -> economy.craftRandomEnabled || economy.craftPokedexEnabled || economy.metaCards.values.any { it.dustCost != null }
            Tab.MERGE -> economy.mergeEnabled
            Tab.TRADE -> economy.tradeUpEnabled
            Tab.GRADE -> economy.gradingEnabled
            Tab.APPLY -> true
        }

    private val tabLabels = mapOf(
        Tab.DUST to "Dust",
        Tab.CRAFT to "Craft",
        Tab.MERGE to "Merge",
        Tab.TRADE to "Trade-up",
        Tab.GRADE to "Grade",
        Tab.APPLY to "Apply",
    )

    private val tabIcons = mapOf(
        Tab.DUST to "gem",
        Tab.CRAFT to "card",
        Tab.MERGE to "merge",
        Tab.TRADE to "up",
        Tab.GRADE to "star",
        Tab.APPLY to "plug",
    )

    private fun tabRects(): List<Pair<Tab, R>> {
        val widths = Tab.entries.map { 18 + width(tabLabels.getValue(it), smallText) }
        val total = widths.sum() + 3 * (widths.size - 1)
        var x = W / 2 - total / 2
        return Tab.entries.mapIndexed { i, t -> (t to R(x, BAR_Y + 4, widths[i], 10)).also { x += widths[i] + 3 } }
    }

    private fun recess(): R {
        val rects = tabRects()
        val x0 = rects.first().second.x - 4
        val x1 = rects.last().second.let { it.x + it.w } + 4
        return R(x0, BAR_Y + 2, x1 - x0, BAR_B - BAR_Y - 1)
    }

    private val hasOutput get() = tab == Tab.CRAFT || tab == Tab.MERGE || tab == Tab.TRADE

    // ---- background ---------------------------------------------------------------------------------------------------

    private data class BgKey(val tab: Tab, val workbench: Boolean, val enabled: List<Boolean>, val title: String, val pixelScale: Int, val pokedex: Boolean)

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        search.visible = tab == Tab.CRAFT && economy.craftPokedexEnabled && enabled(Tab.CRAFT)
        if (!search.visible) search.isFocused = false
        val key = BgKey(tab, menu.data.workbench, Tab.entries.map(::enabled), title.string, pixelScale, economy.craftPokedexEnabled)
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
            button(g, c, r, tabLabels.getValue(t), tabIcons.getValue(t), kind, r.has(mx, my))
        }
        if (!menu.data.workbench) {
            Paint.button(c, backButton.x, backButton.y, backButton.w, backButton.h, Paint.Button.RED, backButton.has(mx, my))
            Paint.icon(c, "back", backButton.x + 9, backButton.y + 3, Palette.WHITE)
        }
        when (tab) {
            Tab.DUST -> dustButtons(g, c, mx, my)
            Tab.CRAFT -> craftButtons(g, c, mx, my)
            Tab.MERGE -> mergeButtons(g, c, mx, my)
            Tab.TRADE -> tradeButtons(g, c, mx, my)
            Tab.GRADE -> gradeButtons(g, c, mx, my)
            Tab.APPLY -> applyButtons(g, c, mx, my)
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

    private fun action(g: GuiGraphics, c: Canvas, i: Int, text: String, ready: Boolean, mx: Double, my: Double, main: Boolean = i == 0) {
        val kind = when {
            !ready -> Paint.Button.OFF
            main -> Paint.Button.RED
            else -> Paint.Button.GREY
        }
        button(g, c, actions[i], text, null, kind, actions[i].has(mx, my))
    }

    private fun paintBackground(c: ImageCanvas) {
        val extra = mutableListOf<Shape>()
        // Header: name plate (folder tab with the name, long plate with dots), dust on the backing, raised step.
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
        Paint.icon(c, if (menu.data.workbench) "wrench" else "book", 9, TOP + 3, Palette.LIGHT)
        val subW = width(subtitle(), smallText) + 12
        if (NAME_RIGHT - 8 - (4 + maxOf(tw, subW) + 8) >
            8
        ) {
            Paint.dots(c, 4 + maxOf(tw, subW) + 8, TOP + 9, NAME_RIGHT - 8 - (4 + maxOf(tw, subW) + 8), 9, Palette.DOTS_ON_PLATE)
        }
        // Right: the dust total sits on the backing; the plate steps up on the right for the back button.
        val rx = NAME_RIGHT + 4
        extra += Shape.box(rx - 2, TOP, W - 4 - 30 - rx + 2, HB - TOP)
        Paint.plate(
            c,
            Shape.polygon(rx to HB - 3, W - 4 - 36 to HB - 3, W - 4 - 30 to TOP + 3, W - 4 to TOP + 3, W - 4 to HB, rx to HB),
        )
        if (menu.data.workbench) Paint.dots(c, W - 4 - 24, TOP + 7, 18, 10, Palette.DOTS_ON_PLATE)
        Paint.icon(c, "gem", rx + 3, TOP + 6, DUST)

        // Tab bar with its recess.
        Paint.plate(
            c,
            Shape.polygon(8 to BAR_Y, W - 8 to BAR_Y, W - 4 to BAR_Y + 4, W - 4 to BAR_B, 4 to BAR_B, 4 to BAR_Y + 4),
            0xFF838383.toInt(),
            0xFF6C6C6C.toInt(),
        )
        val r = recess()
        Shape.polygon(r.x to r.y, r.x + r.w to r.y, r.x + r.w + 4 to BAR_B + 1, r.x - 4 to BAR_B + 1).fill(c, Palette.BACK)
        Shape.polygon(r.x + 1 to r.y + 1, r.x + r.w - 1 to r.y + 1, r.x + r.w + 2 to BAR_B + 1, r.x - 2 to BAR_B + 1)
            .gradient(c, 0xFF242424.toInt(), 0xFF2C2C2C.toInt())
        Paint.dots(c, 10, BAR_Y + 4, r.x - 8 - 10 - 2, 9, 0xFF5C5C5C.toInt())
        Paint.dots(c, r.x + r.w + 9, BAR_Y + 4, W - 10 - (r.x + r.w + 9), 9, 0xFF5C5C5C.toInt())

        // Work frame and its three zones.
        extra += Shape.box(2, BAR_B - 2, W - 4, FY - BAR_B + 4)
        Paint.plate(c, Shape.polygon(4 to FY, W - 4 to FY, W - 4 to FB - 8, W - 12 to FB, 12 to FB, 4 to FB - 8))
        paintZones(c)

        // Lower plate, message tab hanging under the frame, inventory panel with dots either side.
        val lo = FB + 2
        extra += Shape.box(2, FB - 10, W - 4, 18)
        Paint.plate(c, Shape.polygon(4 to lo + 6, 10 to lo, W - 10 to lo, W - 4 to lo + 6, W - 4 to H - 3, 4 to H - 3))
        Paint.plate(c, Shape.polygon(40 to FB - 1, W - 40 to FB - 1, W - 46 to FB + 12, 46 to FB + 12), 0xFF747474.toInt(), 0xFF5E5E5E.toInt())
        val px = WorkbenchMenu.INV_PANEL_X
        val py = WorkbenchMenu.INV_PANEL_Y
        Paint.plate(c, Shape.box(px, py, 176, H - 3 - py, 2), 0xFFD6D6D6.toInt(), 0xFFBABABA.toInt(), Palette.WHITE)
        for (row in 0 until 3) for (col in 0 until 9) Paint.slot(c, WorkbenchMenu.INV_X + col * 18, WorkbenchMenu.INV_Y + row * 18)
        for (col in 0 until 9) Paint.slot(c, WorkbenchMenu.INV_X + col * 18, WorkbenchMenu.INV_Y + 58)
        Paint.dots(c, 8, py + 2, px - 4 - 8, H - 9 - py, Palette.DOTS_ON_PLATE)
        Paint.dots(c, px + 176 + 4, py + 2, W - 8 - (px + 176 + 4), H - 9 - py, Palette.DOTS_ON_PLATE)
        Paint.backing(c, 2, extra)
    }

    private fun subtitle(): String = if (menu.data.workbench) "Every action" else "Workshop"

    private fun paintZones(c: Canvas) {
        // Left: inputs.
        Paint.sunk(c, Shape.box(LX, ZT, LW, ZB - ZT, 1))
        // Middle: information (Craft uses it for its controls).
        if (tab != Tab.CRAFT) {
            Paint.titleBar(c, MX, ZT + 2, MW, "spark")
            Paint.sunk(c, Shape.box(MX, ZT + 16, MW, ZB - ZT - 16, 1), 0xFF2C2C2C.toInt(), 0xFF383838.toInt())
        } else {
            Paint.dots(c, MX + 4, 66, MW - 8, 18, Palette.DOTS_ON_PLATE)
        }
        // Right: result well, then the action buttons.
        Paint.sunk(c, Shape.box(resultWell.x, resultWell.y, resultWell.w, resultWell.h, 2))
        if (!hasOutput) Paint.watermark(c, resultWell.x + resultWell.w / 2, resultWell.y + resultWell.h / 2, 14, 0xFF3A3A3A.toInt())
        val used = when (tab) {
            Tab.DUST, Tab.GRADE -> 3
            Tab.APPLY -> 2
            Tab.MERGE, Tab.TRADE -> 1
            Tab.CRAFT -> 0
        }
        val dotsTop = if (used == 0) ZT + 50 else actions[used - 1].let { it.y + it.h + 4 }
        if (ZB - dotsTop > 4) Paint.dots(c, RX + 4, dotsTop, RW - 8, ZB - dotsTop, Palette.DOTS_ON_PLATE)

        when (tab) {
            Tab.DUST, Tab.MERGE, Tab.TRADE -> {
                Paint.titleBar(c, LX + 4, ZT + 2, LW - 8, tabIcons.getValue(tab))
                for (i in 0 until WorkbenchMenu.GRID) Paint.slot(c, WorkbenchMenu.GRID_X + (i % 6) * 18, WorkbenchMenu.GRID_Y + (i / 6) * 18)
                if (tab != Tab.DUST) Paint.dots(c, LX + 6, 104, LW - 12, ZB - 108, 0xFF3C3C3C.toInt())
            }
            Tab.CRAFT -> {
                Paint.titleBar(c, LX + 4, ZT + 2, LW - 8, "ball")
                if (economy.craftPokedexEnabled) {
                    Paint.sunk(c, Shape.box(searchBox.x, searchBox.y, searchBox.w, searchBox.h, 1), 0xFF1E1E1E.toInt(), 0xFF2A2A2A.toInt())
                    Paint.icon(c, "search", searchBox.x + 3, searchBox.y + 3, Palette.LIGHT)
                } else {
                    Paint.watermark(c, LX + LW / 2, ZT + 52, 22, 0xFF3A3A3A.toInt())
                }
            }
            Tab.GRADE, Tab.APPLY -> {
                Paint.titleBar(c, LX + 4, ZT + 2, LW - 8, tabIcons.getValue(tab))
                Paint.sleeve(c, WorkbenchMenu.TARGET_X, WorkbenchMenu.TARGET_Y, CARD_W, CARD_H)
                if (tab == Tab.APPLY) {
                    Paint.sleeve(c, WorkbenchMenu.TOOL_X, WorkbenchMenu.TOOL_Y, CARD_W, CARD_H)
                    Paint.icon(
                        c,
                        "plus",
                        (WorkbenchMenu.TARGET_X + CARD_W + WorkbenchMenu.TOOL_X) / 2 - 3,
                        WorkbenchMenu.TARGET_Y + CARD_H / 2 - 3,
                        Palette.LIGHT
                    )
                }
                Paint.dots(c, LX + 6, 114, LW - 12, ZB - 118, 0xFF3C3C3C.toInt())
            }
        }
        if (hasOutput) Paint.sleeve(c, WorkbenchMenu.OUTPUT_X, WorkbenchMenu.OUTPUT_Y, CARD_W, CARD_H)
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

    // ---- per tab: buttons -------------------------------------------------------------------------------------------

    private fun gridCards() = (0 until WorkbenchMenu.GRID).map { menu.slots[it].item }.filter { !it.isEmpty }

    private fun dust(n: Number) = "%,d".format(n.toLong())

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

    private fun dustButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val value = dustValue()
        action(g, c, 0, "Dust", value > 0, mx, my)
        action(g, c, 1, "Deposit dust", economy.dustItemValue > 0, mx, my)
        action(g, c, 2, "Withdraw 64", economy.dustItemValue > 0 && ClientWallet.wallet.dust >= economy.dustItemValue, mx, my)
        if (economy.autoDustAllowed) {
            val on = ClientWallet.wallet.autoDust
            button(g, c, autoDust, "Auto-dust spares: ${if (on) "On" else "Off"}", null, if (on) Paint.Button.ON else Paint.Button.GREY, autoDust.has(mx, my))
        }
    }

    /** Species the Pokédex allows, with lower-case names; rebuilt at most once a second (the screen draws every frame). */
    private var dexCache: List<Pair<com.cobblemon.mod.common.pokemon.Species, String>> = emptyList()
    private var dexCacheAt = Long.MIN_VALUE
    private var searchCache: Pair<String, List<com.cobblemon.mod.common.pokemon.Species>>? = null

    private fun knownSpecies(): List<com.cobblemon.mod.common.pokemon.Species> {
        val now = net.minecraft.Util.getMillis()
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

    private fun craftButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val have = ClientWallet.wallet.dust
        if (economy.craftRandomEnabled) {
            val kind = if (have >= economy.craftRandomCost) Paint.Button.RED else Paint.Button.OFF
            button(g, c, craftRandom, "Random · ${dust(economy.craftRandomCost)}", null, kind, craftRandom.has(mx, my))
        }
        if (economy.craftPokedexEnabled) {
            val list = knownSpecies()
            speciesScroll = speciesScroll.coerceIn(0, maxOf(0, list.size - listRows))
            list.drop(speciesScroll).take(listRows).forEachIndexed { i, sp ->
                val ry = speciesList.y + i * 10
                val selected = sp.resourceIdentifier == selectedSpecies
                if (selected) c.rect(speciesList.x, ry, speciesList.w, 10, Palette.TEAL)
                val hover = !selected && mx >= speciesList.x && mx < speciesList.x + speciesList.w && my >= ry && my < ry + 10
                if (hover) c.rect(speciesList.x, ry, speciesList.w, 10, 0xFF444444.toInt())
                val text = fit("#${sp.nationalPokedexNumber} ${sp.translatedName.string}", speciesList.w - 6, smallText)
                label(g, text, leftPos + speciesList.x + 3, topPos + ry + 2, if (selected) Palette.TEAL_TEXT else Palette.WHITE, smallText)
            }
            if (list.isEmpty()) label(g, "No Pokédex entries", leftPos + speciesList.x + 3, topPos + speciesList.y + 2, DIM, smallText)
            val rarities = pokedexRarities()
            if (rarities.isNotEmpty()) {
                rarityIndex = rarityIndex.coerceIn(0, rarities.size - 1)
                val r = rarities[rarityIndex]
                button(g, c, rarityCycle, "Rarity: ${CardDisplayRegistry.rarityName(r).string}", null, Paint.Button.GREY, rarityCycle.has(mx, my))
                val cost = economy.craftPokedexCost.getValue(r)
                val kind = if (selectedSpecies != null && have >= cost) Paint.Button.RED else Paint.Button.OFF
                button(g, c, craftPokedex, "Craft · ${dust(cost)}", null, kind, craftPokedex.has(mx, my))
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            metaIndex = metaIndex.coerceIn(0, metas.size - 1)
            val m = metas[metaIndex]
            val name = dev.pigalot.cobbleboosters.card.TrainerCardItem.name(m.id, dev.pigalot.cobbleboosters.card.CustomCardKind.META).string
            button(g, c, metaCycle, name, null, Paint.Button.GREY, metaCycle.has(mx, my))
            val kind = if (have >= m.dustCost!!) Paint.Button.RED else Paint.Button.OFF
            button(g, c, craftMeta, "Craft meta · ${dust(m.dustCost!!)}", null, kind, craftMeta.has(mx, my))
        }
    }

    /** Pokémon cards in the grid, if they're all the same species and rarity. */
    private fun mergeGroup(): Pair<Int, dev.pigalot.cobbleboosters.card.CardData>? {
        val cards = gridCards()
        if (cards.isEmpty()) return null
        val data = cards.map { it.get(ModComponents.CARD) ?: return null }
        val f = data.first()
        if (data.any { it.species != f.species || it.rarity != f.rarity }) return null
        return cards.size to f
    }

    private fun mergeButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val group = mergeGroup()
        val step = group?.let { economy.mergeSteps[it.second.rarity] }
        val ready = group != null &&
            step != null &&
            group.first == step.count &&
            ClientWallet.wallet.dust >= step.dust &&
            gridCards().none { CardStatus.of(it).locked }
        action(g, c, 0, if (step != null) "Merge · ${dust(step.dust)}" else "Merge", ready, mx, my)
    }

    private fun tradeButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val cards = gridCards()
        val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity
        val need = rarity?.let { economy.tradeUpSteps[it] }
        val ready = need != null &&
            cards.size == need &&
            cards.all { it.get(ModComponents.CARD)?.rarity == rarity && !CardStatus.of(it).locked } &&
            ClientWallet.wallet.dust >= economy.tradeUpDust
        action(g, c, 0, "Trade up" + if (economy.tradeUpDust > 0) " · ${dust(economy.tradeUpDust)}" else "", ready, mx, my)
    }

    private fun gradeButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val target = menu.slots[WorkbenchMenu.TARGET].item
        val card = EconomyService.kind(target)?.takeIf { it != "meta" } != null
        val status = CardStatus.of(target)
        val have = ClientWallet.wallet.dust
        action(g, c, 0, "Grade · ${dust(economy.gradingCost)}", card && status.grade == 0 && have >= economy.gradingCost, mx, my)
        val up = economy.gradeUpgrades[status.grade]
        val upLabel = if (up != null && status.grade in 1..9) "Upgrade · ${dust(up.cost)}" else "Upgrade"
        action(g, c, 1, upLabel, card && up != null && status.grade in 1..9 && have >= up.cost, mx, my)
        action(g, c, 2, if (status.locked) "Unlock" else "Lock", card, mx, my)
    }

    private fun applyButtons(g: GuiGraphics, c: Canvas, mx: Double, my: Double) {
        val tool = menu.slots[WorkbenchMenu.TOOL].item
        // In a Workshop an add-on goes on the Workshop's own binder, so it needs nothing in the target slot.
        val forThisBinder = !menu.data.workbench && tool.`is`(ModItems.BINDER_ADDON)
        val ready = !tool.isEmpty && (forThisBinder || !menu.slots[WorkbenchMenu.TARGET].item.isEmpty)
        action(g, c, 0, "Apply", ready, mx, my)
        action(g, c, 1, "Lock / unlock", !menu.slots[WorkbenchMenu.TARGET].item.isEmpty, mx, my)
    }

    // ---- labels ---------------------------------------------------------------------------------------------------------

    private fun bold(text: String): Component = Component.literal(text).withStyle(ChatFormatting.BOLD)

    /** Lines of information in the middle zone, top to bottom. */
    private fun info(g: GuiGraphics, lines: List<Pair<String, Int>>) {
        val s = smallText
        val pitch = if (s < 1f) 9 else 10
        lines.forEachIndexed { i, (text, color) -> label(g, fit(text, MW - 8, s), MX + 4, ZT + 20 + i * pitch, color, s) }
    }

    override fun renderLabels(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        val s = smallText
        val w = ClientWallet.wallet
        // Header.
        label(g, title, 19, TOP + 2, Palette.WHITE, shadow = true)
        label(g, subtitle(), 10, TOP + 11, Palette.TEXT_DARK, s)
        label(g, bold("${dust(w.dust)} dust"), NAME_RIGHT + 14, TOP + 5, DUST, shadow = true)

        // Hover highlight on the card-sized slots (vanilla's is only 16x16).
        hoveredSlot?.takeIf { bigSlot(it) }?.let { g.fill(RenderType.guiOverlay(), it.x, it.y, it.x + CARD_W, it.y + CARD_H, 0x60FFFFFF) }

        val zoneTitle = when (tab) {
            Tab.DUST -> "Cards to dust"
            Tab.CRAFT -> "Pokédex"
            Tab.MERGE -> "Copies"
            Tab.TRADE -> "Cards"
            Tab.GRADE -> "Card"
            Tab.APPLY -> "Card + tool"
        }
        label(g, bold(zoneTitle), LX + 17, ZT + 4, Palette.WHITE, s)
        if (tab != Tab.CRAFT) label(g, bold(infoTitle()), MX + 13, ZT + 4, Palette.WHITE, s)

        when (tab) {
            Tab.DUST -> {
                val lines = mutableListOf("Rarer, graded, foil and" to DIM, "shiny cards give more." to DIM, "Locked cards are skipped." to DIM)
                if (economy.dustItemValue > 0) lines += "1 dust item = ${economy.dustItemValue} dust" to DIM
                info(g, lines)
                centreValue(g, "+${dust(dustValue())}", DUST)
            }
            Tab.CRAFT -> {
                if (economy.craftRandomEnabled && economy.pityAfter > 0) {
                    label(g, fit("Pity ${w.pity}/${economy.pityAfter} until Double Rare+", MW - 8, s), MX + 4, 68, DIM, s)
                }
                label(g, "Made card", resultWell.x + (resultWell.w - width("Made card", s)) / 2, resultWell.y + resultWell.h + 2, DIM, s)
            }
            Tab.MERGE -> {
                val group = mergeGroup()
                val step = group?.let { economy.mergeSteps[it.second.rarity] }
                val lines = mutableListOf("Same Pokémon and rarity." to DIM)
                if (group != null && step != null) {
                    lines += "${group.first} / ${step.count} copies" to (if (group.first == step.count) GOOD else Palette.WHITE)
                    nextRarityName(group.second.rarity)?.let { lines += "Makes: $it" to Palette.WHITE }
                    lines += "Keeps the best effects." to DIM
                } else if (gridCards().isNotEmpty()) {
                    lines += (if (group == null) "Cards don't match" else "Can't merge this rarity") to BAD
                }
                info(g, lines)
            }
            Tab.TRADE -> {
                val cards = gridCards()
                val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity
                val need = rarity?.let { economy.tradeUpSteps[it] }
                val lines = mutableListOf("Any Pokémon, one rarity." to DIM)
                if (rarity != null && need != null) {
                    lines += "${cards.size} / $need cards" to (if (cards.size == need) GOOD else Palette.WHITE)
                    nextRarityName(rarity)?.let { lines += "Makes: a random $it" to Palette.WHITE }
                }
                info(g, lines)
            }
            Tab.GRADE -> {
                val status = CardStatus.of(menu.slots[WorkbenchMenu.TARGET].item)
                val lines = mutableListOf<Pair<String, Int>>()
                lines += (if (status.grade > 0) "Grade ${status.grade}" else "Ungraded") to Palette.WHITE
                if (status.grade > 0) lines += "Effects x%.2f".format(economy.gradeMultiplier(status.grade)) to GOOD
                economy.gradeUpgrades[status.grade]?.takeIf { status.grade in 1..9 }?.let {
                    lines +=
                        "Upgrade: ${(it.success * 100).toInt()}% chance" to Palette.WHITE
                }
                lines += "A failed upgrade keeps" to DIM
                lines += "the grade." to DIM
                info(g, lines)
                centreValue(g, if (status.grade > 0) "${status.grade}" else "-", Palette.WHITE)
            }
            Tab.APPLY -> info(g, applyLines())
        }

        // The last message, in the tab under the frame.
        val age = net.minecraft.Util.getMillis() - ClientWallet.messageAt
        if (w.message.string.isNotEmpty() && age < 6000) {
            val text = fit(w.message.string, W - 100, s)
            label(g, text, W / 2 - width(text, s) / 2, FB + 2, if (w.success) GOOD else BAD, s, shadow = true)
        }
    }

    private fun infoTitle() = when (tab) {
        Tab.DUST -> "Dusting"
        Tab.MERGE -> "Merge"
        Tab.TRADE -> "Trade-up"
        Tab.GRADE -> "Grading"
        Tab.APPLY -> "Effect"
        Tab.CRAFT -> ""
    }

    /** A value shown large in the result well (dust total, grade). */
    private fun centreValue(g: GuiGraphics, text: String, color: Int) {
        val c = bold(text)
        label(g, c, resultWell.x + (resultWell.w - width(c)) / 2, resultWell.y + resultWell.h / 2 - 4, color, shadow = true)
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
                meta.foil?.let { dev.pigalot.cobbleboosters.card.CardStatusText.foilName(it.toString()) } ?: "",
            )
            lines += line.string to Palette.WHITE
            if (meta.requiresFoil) lines += "Needs a foil card" to DIM
            if (meta.requiresGrade) lines += "Needs a graded card" to DIM
            meta.maxRarity?.let { lines += "Up to ${CardDisplayRegistry.rarityName(it).string}" to DIM }
        }
        tool.get(ModComponents.BINDER_ADDON)?.let { id ->
            lines += dev.pigalot.cobbleboosters.economy.BinderAddonItem.name(id).string to Palette.WHITE
            lines += (if (menu.data.workbench) "Goes on the binder" else "Goes on this binder") to DIM
        }
        if (lines.isEmpty()) {
            lines += "Card on the left, meta" to DIM
            lines += "card or add-on on the" to DIM
            lines += "right, then Apply." to DIM
        }
        return lines
    }

    private fun nextRarityName(id: ResourceLocation): String? {
        val list = CardDisplayRegistry.current.rarities.sortedBy { it.order }
        val i = list.indexOfFirst { it.id == id }
        return list.getOrNull(i + 1)?.let { CardDisplayRegistry.rarityName(it.id).string }
    }

    // ---- input ------------------------------------------------------------------------------------------------------------

    private fun press(id: Int) {
        val player = minecraft!!.player ?: return
        if (menu.clickMenuButton(player, id)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    override fun onClick(x: Double, y: Double, button: Int): Boolean {
        val mx = x - leftPos
        val my = y - topPos
        if (!menu.data.workbench && backButton.has(mx, my)) {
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
        val handled = when (tab) {
            Tab.DUST -> when {
                actions[0].has(mx, my) -> press(WorkbenchMenu.BUTTON_DUST).let { true }
                actions[1].has(mx, my) -> press(WorkbenchMenu.BUTTON_DEPOSIT).let { true }
                actions[2].has(mx, my) -> press(WorkbenchMenu.BUTTON_WITHDRAW).let { true }
                economy.autoDustAllowed && autoDust.has(mx, my) -> press(WorkbenchMenu.BUTTON_AUTO_DUST).let { true }
                else -> false
            }
            Tab.CRAFT -> craftClick(mx, my)
            Tab.MERGE -> actions[0].has(mx, my).also { if (it) press(WorkbenchMenu.BUTTON_MERGE) }
            Tab.TRADE -> actions[0].has(mx, my).also { if (it) press(WorkbenchMenu.BUTTON_TRADE) }
            Tab.GRADE -> when {
                actions[0].has(mx, my) -> press(WorkbenchMenu.BUTTON_GRADE).let { true }
                actions[1].has(mx, my) -> press(WorkbenchMenu.BUTTON_GRADE_UP).let { true }
                actions[2].has(mx, my) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
            Tab.APPLY -> when {
                actions[0].has(mx, my) -> press(WorkbenchMenu.BUTTON_APPLY).let { true }
                actions[1].has(mx, my) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
        }
        return handled || super.onClick(x, y, button)
    }

    private fun craftClick(mx: Double, my: Double): Boolean {
        if (economy.craftRandomEnabled && craftRandom.has(mx, my)) {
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
            if (rarityCycle.has(mx, my) && rarities.isNotEmpty()) {
                rarityIndex = (rarityIndex + 1) % rarities.size
                return true
            }
            if (craftPokedex.has(mx, my)) {
                val s = selectedSpecies ?: return true
                val r = rarities.getOrNull(rarityIndex) ?: return true
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.POKEDEX, s, r))
                return true
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            if (metaCycle.has(mx, my)) {
                metaIndex = (metaIndex + 1) % metas.size
                return true
            }
            if (craftMeta.has(mx, my)) {
                val m = metas[metaIndex.coerceIn(0, metas.size - 1)]
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.META, m.id, m.card.rarity))
                return true
            }
        }
        return false
    }

    override fun onScroll(x: Double, y: Double, sx: Double, sy: Double): Boolean {
        if (tab == Tab.CRAFT && speciesList.has(x - leftPos, y - topPos)) {
            speciesScroll = (speciesScroll - sy.toInt()).coerceAtLeast(0)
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
