package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.CobblemonClient
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.WalletPayload
import dev.pigalot.cobbleboosters.economy.WorkbenchCraftPayload
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.GRID_X
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.GRID_Y
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.IMAGE_H
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.IMAGE_W
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.INV_X
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.INV_Y
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.OUTPUT_X
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.OUTPUT_Y
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.TARGET_X
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.TARGET_Y
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.TOOL_X
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Companion.TOOL_Y
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu.Tab
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.player.Inventory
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
 * The Card Workbench / binder Workshop screen, in the binder's Cobblemon-like style. Tabs: Dust, Craft, Merge,
 * Trade-up, Grade, Apply; tabs the menu doesn't allow (Workshop without the add-on) or the economy data turns off are
 * greyed out. Costs and previews are worked out from the synced economy data; the server has the final say.
 */
class WorkbenchScreen(menu: WorkbenchMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<WorkbenchMenu>(menu, inventory, title) {

    private object Theme {
        const val OUTLINE = 0xFF1E1F21.toInt()
        const val PANEL = 0xFF3B3D40.toInt()
        const val HIGHLIGHT = 0xFF55585C.toInt()
        const val INSET = 0xFF2B2D30.toInt()
        const val INSET_LIGHT = 0xFF36393C.toInt()
        const val ACCENT = 0xFF3FB7A5.toInt()
        const val ACCENT_TEXT = 0xFF102A26.toInt()
        const val DISABLED = 0xFF2F3134.toInt()
        const val TEXT = 0xFFE8E8E8.toInt()
        const val TEXT_DIM = 0xFFA0A0A0.toInt()
        const val GOOD = 0xFF7FE0A0.toInt()
        const val BAD = 0xFFFF8080.toInt()
        const val DUST = 0xFFC9A8FF.toInt()
    }

    private lateinit var search: EditBox
    private var speciesScroll = 0
    private var selectedSpecies: ResourceLocation? = null
    private var rarityIndex = 0
    private var metaIndex = 0

    init {
        imageWidth = IMAGE_W
        imageHeight = IMAGE_H
        inventoryLabelY = INV_Y - 10
    }

    private val economy get() = CardDataManager.economy
    private val tab get() = menu.tab

    override fun init() {
        super.init()
        search = EditBox(font, leftPos + 8, topPos + 52, 96, 12, Component.translatable("screen.cobbleboosters.workbench.search"))
        search.setHint(Component.translatable("screen.cobbleboosters.workbench.search"))
        search.setResponder { speciesScroll = 0 }
        addRenderableWidget(search)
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

    private fun tabRect(t: Tab) = intArrayOf(5 + t.ordinal * 41, 4, 40, 13)

    // ---- clickable areas (relative) ------------------------------------------------------------------------------

    private val backButton = intArrayOf(IMAGE_W - 82, 22, 76, 11)
    private val actionMain = intArrayOf(128, 88, 76, 14)
    private val actionSecond = intArrayOf(128, 104, 76, 14)
    private val actionThird = intArrayOf(128, 120, 76, 12)
    private val craftRandom = intArrayOf(8, 34, 96, 14)
    private val speciesList = intArrayOf(8, 66, 96, 50)
    private val rarityCycle = intArrayOf(110, 52, 96, 12)
    private val craftPokedex = intArrayOf(110, 66, 96, 14)
    private val metaCycle = intArrayOf(110, 90, 96, 12)
    private val craftMeta = intArrayOf(110, 104, 96, 14)

    private fun inside(mx: Double, my: Double, r: IntArray) =
        mx >= leftPos + r[0] && mx < leftPos + r[0] + r[2] && my >= topPos + r[1] && my < topPos + r[1] + r[3]

    // ---- drawing helpers ------------------------------------------------------------------------------------------

    private fun bevel(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int) {
        g.fill(x, y, x + w, y + h, Theme.OUTLINE)
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, Theme.PANEL)
        g.fill(x + 1, y + 1, x + w - 1, y + 2, Theme.HIGHLIGHT)
        g.fill(x + 1, y + 1, x + 2, y + h - 1, Theme.HIGHLIGHT)
    }

    private fun inset(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, fill: Int = Theme.INSET) {
        g.fill(x, y, x + w, y + h, Theme.OUTLINE)
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill)
    }

    private fun slotBg(g: GuiGraphics, x: Int, y: Int) {
        g.fill(x - 1, y - 1, x + 17, y + 17, 0xFF373737.toInt())
        g.fill(x, y, x + 17, y + 17, 0xFFFFFFFF.toInt())
        g.fill(x, y, x + 16, y + 16, 0xFF8B8B8B.toInt())
    }

    private fun small(g: GuiGraphics, text: Component, x: Int, y: Int, color: Int, scale: Float = 0.75f) {
        g.pose().pushPose()
        g.pose().translate(x.toFloat(), y.toFloat(), 0f)
        g.pose().scale(scale, scale, 1f)
        g.drawString(font, text, 0, 0, color, false)
        g.pose().popPose()
    }

    private fun small(g: GuiGraphics, text: String, x: Int, y: Int, color: Int, scale: Float = 0.75f) = small(g, Component.literal(text), x, y, color, scale)

    /** A button; [state] 0 = normal, 1 = selected, 2 = disabled. */
    private fun button(g: GuiGraphics, r: IntArray, label: String, state: Int, mx: Double, my: Double, absolute: Boolean = false) {
        val x = (if (absolute) 0 else leftPos) + r[0]
        val y = (if (absolute) 0 else topPos) + r[1]
        val hovered = state != 2 && inside(mx, my, r)
        inset(
            g,
            x,
            y,
            r[2],
            r[3],
            when (state) {
                1 -> Theme.ACCENT
                2 -> Theme.DISABLED
                else -> if (hovered) Theme.HIGHLIGHT else Theme.INSET_LIGHT
            }
        )
        val scale = 0.75f
        val tw = (font.width(label) * scale).toInt()
        small(
            g,
            label,
            x + (r[2] - tw) / 2,
            y + (r[3] - 6) / 2,
            when (state) {
                1 -> Theme.ACCENT_TEXT
                2 -> 0xFF6A6A6A.toInt()
                else -> Theme.TEXT
            },
            scale
        )
    }

    private fun dust(n: Number) = "%,d".format(n.toLong())

    // ---- background ---------------------------------------------------------------------------------------------------

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val x = leftPos
        val y = topPos
        val mx = mouseX.toDouble()
        val my = mouseY.toDouble()
        bevel(g, x, y, IMAGE_W, IMAGE_H)
        for (t in Tab.entries) {
            button(
                g,
                tabRect(t),
                tabLabels.getValue(t),
                if (t == tab) {
                    1
                } else if (enabled(t)) {
                    0
                } else {
                    2
                },
                mx,
                my
            )
        }
        inset(g, x + 4, y + 20, IMAGE_W - 8, 116)
        for (row in 0 until 3) for (col in 0 until 9) slotBg(g, x + INV_X + col * 18, y + INV_Y + row * 18)
        for (col in 0 until 9) slotBg(g, x + INV_X + col * 18, y + INV_Y + 58)

        when (tab) {
            Tab.DUST, Tab.MERGE, Tab.TRADE -> for (i in 0 until WorkbenchMenu.GRID) slotBg(g, x + GRID_X + (i % 6) * 18, y + GRID_Y + (i / 6) * 18)
            Tab.GRADE -> slotBg(g, x + TARGET_X, y + TARGET_Y)
            Tab.APPLY -> {
                slotBg(g, x + TARGET_X, y + TARGET_Y)
                slotBg(g, x + TOOL_X, y + TOOL_Y)
            }
            Tab.CRAFT -> {}
        }
        if (tab in setOf(Tab.CRAFT, Tab.MERGE, Tab.TRADE)) {
            inset(g, x + OUTPUT_X - 4, y + OUTPUT_Y - 4, 24, 24, Theme.ACCENT)
            slotBg(g, x + OUTPUT_X, y + OUTPUT_Y)
        }
        when (tab) {
            Tab.DUST -> dustBg(g, mx, my)
            Tab.CRAFT -> craftBg(g, mx, my)
            Tab.MERGE -> mergeBg(g, mx, my)
            Tab.TRADE -> tradeBg(g, mx, my)
            Tab.GRADE -> gradeBg(g, mx, my)
            Tab.APPLY -> applyBg(g, mx, my)
        }
        if (!menu.data.workbench) button(g, backButton, "◀ Back to binder", 0, mx, my)
    }

    private fun gridCards() = (0 until WorkbenchMenu.GRID).map { menu.slots[it].item }.filter { !it.isEmpty }

    private fun dustOf(stack: ItemStack): Int {
        val kind = EconomyService.kind(stack) ?: return 0
        val status = CardStatus.of(stack)
        if (status.locked) return 0
        return economy.dustValue(kind, EconomyService.rarity(stack) ?: return 0, status) * stack.count
    }

    private fun dustBg(g: GuiGraphics, mx: Double, my: Double) {
        val cards = gridCards()
        val value = cards.sumOf(::dustOf) + cards.filter { it.`is`(ModItems.CARD_DUST) }.sumOf { it.count * economy.dustItemValue }
        button(g, actionMain, "Dust for ${dust(value)}", if (value > 0) 0 else 2, mx, my)
        button(g, actionSecond, "Deposit dust items", if (economy.dustItemValue > 0) 0 else 2, mx, my)
        button(g, actionThird, "Withdraw 64", if (economy.dustItemValue > 0 && ClientWallet.wallet.dust >= economy.dustItemValue) 0 else 2, mx, my)
        if (economy.autoDustAllowed) {
            button(
                g,
                intArrayOf(14, 88, 106, 14),
                "Auto-dust spares: ${if (ClientWallet.wallet.autoDust) "On" else "Off"}",
                if (ClientWallet.wallet.autoDust) 1 else 0,
                mx,
                my
            )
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

    private fun craftBg(g: GuiGraphics, mx: Double, my: Double) {
        val have = ClientWallet.wallet.dust
        if (economy.craftRandomEnabled) {
            button(g, craftRandom, "Random card · ${dust(economy.craftRandomCost)}", if (have >= economy.craftRandomCost) 0 else 2, mx, my)
        }
        search.visible = economy.craftPokedexEnabled
        if (economy.craftPokedexEnabled) {
            inset(g, leftPos + speciesList[0], topPos + speciesList[1], speciesList[2], speciesList[3])
            val list = knownSpecies()
            speciesScroll = speciesScroll.coerceIn(0, maxOf(0, list.size - 5))
            list.drop(speciesScroll).take(5).forEachIndexed { i, s ->
                val ry = topPos + speciesList[1] + 1 + i * 10
                val selected = s.resourceIdentifier == selectedSpecies
                if (selected) g.fill(leftPos + speciesList[0] + 1, ry, leftPos + speciesList[0] + speciesList[2] - 1, ry + 10, Theme.ACCENT)
                small(
                    g,
                    "#${s.nationalPokedexNumber} ${s.translatedName.string}",
                    leftPos + speciesList[0] + 3,
                    ry + 2,
                    if (selected) Theme.ACCENT_TEXT else Theme.TEXT
                )
            }
            if (list.isEmpty()) small(g, "No Pokédex entries", leftPos + 12, topPos + 70, Theme.TEXT_DIM)
            val rarities = pokedexRarities()
            if (rarities.isNotEmpty()) {
                rarityIndex = rarityIndex.coerceIn(0, rarities.size - 1)
                val r = rarities[rarityIndex]
                button(g, rarityCycle, "Rarity: ${CardDisplayRegistry.rarityName(r).string}", 0, mx, my)
                val cost = economy.craftPokedexCost.getValue(r)
                button(g, craftPokedex, "Craft · ${dust(cost)}", if (selectedSpecies != null && have >= cost) 0 else 2, mx, my)
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            metaIndex = metaIndex.coerceIn(0, metas.size - 1)
            val m = metas[metaIndex]
            val name = dev.pigalot.cobbleboosters.card.TrainerCardItem.name(m.id, dev.pigalot.cobbleboosters.card.CustomCardKind.META).string
            button(g, metaCycle, name, 0, mx, my)
            button(g, craftMeta, "Craft meta · ${dust(m.dustCost!!)}", if (have >= m.dustCost!!) 0 else 2, mx, my)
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

    private fun mergeBg(g: GuiGraphics, mx: Double, my: Double) {
        val group = mergeGroup()
        val step = group?.let { economy.mergeSteps[it.second.rarity] }
        val ready = group != null &&
            step != null &&
            group.first == step.count &&
            ClientWallet.wallet.dust >= step.dust &&
            gridCards().none { CardStatus.of(it).locked }
        button(g, actionMain, if (step != null) "Merge · ${dust(step.dust)}" else "Merge", if (ready) 0 else 2, mx, my)
    }

    private fun tradeBg(g: GuiGraphics, mx: Double, my: Double) {
        val cards = gridCards()
        val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity
        val need = rarity?.let { economy.tradeUpSteps[it] }
        val ready = need != null &&
            cards.size == need &&
            cards.all { it.get(ModComponents.CARD)?.rarity == rarity && !CardStatus.of(it).locked } &&
            ClientWallet.wallet.dust >= economy.tradeUpDust
        button(g, actionMain, "Trade up" + if (economy.tradeUpDust > 0) " · ${dust(economy.tradeUpDust)}" else "", if (ready) 0 else 2, mx, my)
    }

    private fun gradeBg(g: GuiGraphics, mx: Double, my: Double) {
        val target = menu.slots[WorkbenchMenu.TARGET].item
        val card = EconomyService.kind(target)?.takeIf { it != "meta" } != null
        val status = CardStatus.of(target)
        val have = ClientWallet.wallet.dust
        button(g, actionMain, "Grade · ${dust(economy.gradingCost)}", if (card && status.grade == 0 && have >= economy.gradingCost) 0 else 2, mx, my)
        val up = economy.gradeUpgrades[status.grade]
        val upLabel = if (up != null && status.grade in 1..9) "Upgrade · ${dust(up.cost)} (${(up.success * 100).toInt()}%)" else "Upgrade grade"
        button(g, actionSecond, upLabel, if (card && up != null && status.grade in 1..9 && have >= up.cost) 0 else 2, mx, my)
        button(g, actionThird, if (status.locked) "Unlock card" else "Lock card", if (card) 0 else 2, mx, my)
    }

    private fun applyBg(g: GuiGraphics, mx: Double, my: Double) {
        val tool = menu.slots[WorkbenchMenu.TOOL].item
        // In a Workshop an add-on goes on the Workshop's own binder, so it needs nothing in the target slot.
        val forThisBinder = !menu.data.workbench && tool.`is`(dev.pigalot.cobbleboosters.registry.ModItems.BINDER_ADDON)
        val ready = !tool.isEmpty && (forThisBinder || !menu.slots[WorkbenchMenu.TARGET].item.isEmpty)
        button(g, actionMain, "Apply", if (ready) 0 else 2, mx, my)
        button(g, actionThird, "Lock / unlock", if (!menu.slots[WorkbenchMenu.TARGET].item.isEmpty) 0 else 2, mx, my)
    }

    // ---- labels ---------------------------------------------------------------------------------------------------------

    override fun renderLabels(g: GuiGraphics, mouseX: Int, mouseY: Int) {
        small(g, Component.translatable("container.inventory"), INV_X, INV_Y - 9, Theme.TEXT_DIM)
        val w = ClientWallet.wallet
        small(g, "✦ ${dust(w.dust)} dust", 8, 23, Theme.DUST, 0.85f)
        if (menu.data.workbench) small(g, title, IMAGE_W - 8 - (font.width(title) * 0.75f).toInt(), 23, Theme.TEXT_DIM)
        when (tab) {
            Tab.DUST -> {
                small(g, "Cards and dust items here are dusted.", GRID_X, 38, Theme.TEXT_DIM, 0.65f)
                small(g, "Locked cards are skipped.", 128, 50, Theme.TEXT_DIM, 0.65f)
                if (economy.dustItemValue > 0) small(g, "1 dust item = ${economy.dustItemValue} dust", 128, 60, Theme.TEXT_DIM, 0.65f)
            }
            Tab.CRAFT -> {
                if (economy.craftRandomEnabled && economy.pityAfter > 0) {
                    small(g, "Pity ${w.pity}/${economy.pityAfter}", 110, 38, Theme.TEXT_DIM, 0.65f)
                }
                small(g, "Made card", OUTPUT_X - 6, OUTPUT_Y - 12, Theme.TEXT_DIM, 0.65f)
            }
            Tab.MERGE -> {
                val group = mergeGroup()
                val step = group?.let { economy.mergeSteps[it.second.rarity] }
                small(g, "Same Pokémon and rarity:", 128, 40, Theme.TEXT_DIM, 0.65f)
                if (group != null && step != null) {
                    small(g, "${group.first} / ${step.count} copies", 128, 50, if (group.first == step.count) Theme.GOOD else Theme.TEXT, 0.75f)
                    val next = nextRarityName(group.second.rarity)
                    if (next != null) small(g, "→ $next", 128, 62, Theme.TEXT, 0.75f)
                } else if (gridCards().isNotEmpty()) {
                    small(g, if (group == null) "Cards don't match" else "Can't merge this rarity", 128, 50, Theme.BAD, 0.75f)
                }
                small(g, "Result", OUTPUT_X - 2, OUTPUT_Y - 12, Theme.TEXT_DIM, 0.65f)
            }
            Tab.TRADE -> {
                val cards = gridCards()
                val rarity = cards.firstOrNull()?.get(ModComponents.CARD)?.rarity
                val need = rarity?.let { economy.tradeUpSteps[it] }
                small(g, "Any Pokémon, one rarity:", 128, 40, Theme.TEXT_DIM, 0.65f)
                if (rarity != null && need != null) {
                    small(g, "${cards.size} / $need cards", 128, 50, if (cards.size == need) Theme.GOOD else Theme.TEXT, 0.75f)
                    nextRarityName(rarity)?.let { small(g, "→ random $it", 128, 62, Theme.TEXT, 0.75f) }
                }
                small(g, "Result", OUTPUT_X - 2, OUTPUT_Y - 12, Theme.TEXT_DIM, 0.65f)
            }
            Tab.GRADE -> {
                val status = CardStatus.of(menu.slots[WorkbenchMenu.TARGET].item)
                small(g, "Card", TARGET_X, TARGET_Y - 10, Theme.TEXT_DIM, 0.65f)
                small(g, if (status.grade > 0) "Grade ${status.grade}" else "Ungraded", 128, 42, Theme.TEXT, 0.85f)
                if (status.grade > 0) small(g, "Effects x%.2f".format(economy.gradeMultiplier(status.grade)), 128, 54, Theme.GOOD, 0.75f)
                small(g, "A failed upgrade keeps the grade.", 14, 120, Theme.TEXT_DIM, 0.6f)
            }
            Tab.APPLY -> {
                small(g, if (menu.data.workbench) "Card / binder" else "Card", TARGET_X - 6, TARGET_Y - 10, Theme.TEXT_DIM, 0.65f)
                small(g, "+", TARGET_X + 30, TARGET_Y + 4, Theme.TEXT)
                small(g, "Meta card / add-on", TOOL_X - 14, TOOL_Y - 10, Theme.TEXT_DIM, 0.65f)
                applyPreview(g)
            }
        }
        val age = net.minecraft.Util.getMillis() - ClientWallet.messageAt
        if (w.message.string.isNotEmpty() && age < 6000) {
            small(g, w.message, 8, 126, if (w.success) Theme.GOOD else Theme.BAD, 0.75f)
        }
    }

    private fun applyPreview(g: GuiGraphics) {
        val tool = menu.slots[WorkbenchMenu.TOOL].item
        val metaId = tool.get(ModComponents.META_CARD)?.trainer
        val meta = metaId?.let { economy.metaCards[it] }
        if (meta != null) {
            val line = Component.translatable(
                "cobbleboosters.meta_action.${meta.action}",
                meta.steps,
                meta.foil?.let { dev.pigalot.cobbleboosters.card.CardStatusText.foilName(it.toString()) } ?: ""
            )
            small(g, line, 128, 42, Theme.TEXT, 0.7f)
            val reqs = buildList {
                if (meta.requiresFoil) add("needs foil")
                if (meta.requiresGrade) add("needs grade")
                meta.maxRarity?.let { add("up to ${CardDisplayRegistry.rarityName(it).string}") }
            }
            if (reqs.isNotEmpty()) small(g, reqs.joinToString(", "), 128, 54, Theme.TEXT_DIM, 0.6f)
        }
        tool.get(ModComponents.BINDER_ADDON)?.let { id ->
            small(g, dev.pigalot.cobbleboosters.economy.BinderAddonItem.name(id), 128, 42, Theme.TEXT, 0.7f)
            if (!menu.data.workbench) small(g, "Goes on this binder", 128, 54, Theme.TEXT_DIM, 0.6f)
        }
    }

    private fun nextRarityName(id: ResourceLocation): String? {
        val list = CardDisplayRegistry.current.rarities.sortedBy { it.order }
        val i = list.indexOfFirst { it.id == id }
        return list.getOrNull(i + 1)?.let { CardDisplayRegistry.rarityName(it.id).string }
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        search.visible = tab == Tab.CRAFT && economy.craftPokedexEnabled && enabled(Tab.CRAFT)
        if (!search.visible) search.isFocused = false
        super.render(g, mouseX, mouseY, partialTick)
        renderTooltip(g, mouseX, mouseY)
    }

    // ---- input ------------------------------------------------------------------------------------------------------------

    private fun press(id: Int) {
        val player = minecraft!!.player ?: return
        if (menu.clickMenuButton(player, id)) minecraft!!.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (!menu.data.workbench && inside(mx, my, backButton)) {
            press(WorkbenchMenu.BUTTON_BACK)
            return true
        }
        for (t in Tab.entries) {
            if (inside(mx, my, tabRect(t))) {
                if (enabled(t)) press(WorkbenchMenu.BUTTON_TAB + t.ordinal)
                return true
            }
        }
        if (tab == Tab.CRAFT && search.visible && search.mouseClicked(mx, my, button)) {
            setFocused(search)
            return true
        }
        search.isFocused = false
        val handled = when (tab) {
            Tab.DUST -> when {
                inside(mx, my, actionMain) -> press(WorkbenchMenu.BUTTON_DUST).let { true }
                inside(mx, my, actionSecond) -> press(WorkbenchMenu.BUTTON_DEPOSIT).let { true }
                inside(mx, my, actionThird) -> press(WorkbenchMenu.BUTTON_WITHDRAW).let { true }
                economy.autoDustAllowed && inside(mx, my, intArrayOf(14, 88, 106, 14)) -> press(WorkbenchMenu.BUTTON_AUTO_DUST).let { true }
                else -> false
            }
            Tab.CRAFT -> craftClick(mx, my)
            Tab.MERGE -> inside(mx, my, actionMain).also { if (it) press(WorkbenchMenu.BUTTON_MERGE) }
            Tab.TRADE -> inside(mx, my, actionMain).also { if (it) press(WorkbenchMenu.BUTTON_TRADE) }
            Tab.GRADE -> when {
                inside(mx, my, actionMain) -> press(WorkbenchMenu.BUTTON_GRADE).let { true }
                inside(mx, my, actionSecond) -> press(WorkbenchMenu.BUTTON_GRADE_UP).let { true }
                inside(mx, my, actionThird) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
            Tab.APPLY -> when {
                inside(mx, my, actionMain) -> press(WorkbenchMenu.BUTTON_APPLY).let { true }
                inside(mx, my, actionThird) -> press(WorkbenchMenu.BUTTON_LOCK).let { true }
                else -> false
            }
        }
        return handled || super.mouseClicked(mx, my, button)
    }

    private fun craftClick(mx: Double, my: Double): Boolean {
        if (economy.craftRandomEnabled && inside(mx, my, craftRandom)) {
            press(WorkbenchMenu.BUTTON_CRAFT_RANDOM)
            return true
        }
        if (economy.craftPokedexEnabled) {
            if (inside(mx, my, speciesList)) {
                val row = ((my - topPos - speciesList[1] - 1) / 10).toInt()
                selectedSpecies = knownSpecies().drop(speciesScroll).getOrNull(row)?.resourceIdentifier
                return true
            }
            val rarities = pokedexRarities()
            if (inside(mx, my, rarityCycle) && rarities.isNotEmpty()) {
                rarityIndex = (rarityIndex + 1) % rarities.size
                return true
            }
            if (inside(mx, my, craftPokedex)) {
                val s = selectedSpecies ?: return true
                val r = rarities.getOrNull(rarityIndex) ?: return true
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.POKEDEX, s, r))
                return true
            }
        }
        val metas = craftableMetas()
        if (metas.isNotEmpty()) {
            if (inside(mx, my, metaCycle)) {
                metaIndex = (metaIndex + 1) % metas.size
                return true
            }
            if (inside(mx, my, craftMeta)) {
                val m = metas[metaIndex.coerceIn(0, metas.size - 1)]
                ClientPlayNetworking.send(WorkbenchCraftPayload(WorkbenchCraftPayload.META, m.id, m.card.rarity))
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(mx: Double, my: Double, dx: Double, dy: Double): Boolean {
        if (tab == Tab.CRAFT && inside(mx, my, speciesList)) {
            speciesScroll = (speciesScroll - dy.toInt()).coerceAtLeast(0)
            return true
        }
        return super.mouseScrolled(mx, my, dx, dy)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (search.isFocused && search.visible && keyCode != GLFW.GLFW_KEY_ESCAPE) return search.keyPressed(keyCode, scanCode, modifiers) || true
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    override fun charTyped(codePoint: Char, modifiers: Int): Boolean =
        if (search.isFocused && search.visible) search.charTyped(codePoint, modifiers) else super.charTyped(codePoint, modifiers)
}
