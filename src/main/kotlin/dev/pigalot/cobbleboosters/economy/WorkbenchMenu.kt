package dev.pigalot.cobbleboosters.economy

import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.registry.ModMenus
import io.netty.buffer.ByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ClickType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/**
 * Sent when a Workbench (block) or binder Workshop opens.
 * @property actions tabs this menu allows: dust, craft, merge, trade_up, grade, apply.
 * @property lockedSlot inventory slot of the Workshop's binder (it can't be moved while open), or [BinderItem.WORN] when no
 *   inventory slot holds it: the Workbench block, or the Workshop of a binder worn in the accessory slot.
 * @property workbench true for the block. In a Workshop, add-ons go on the Workshop's own binder, not the target slot.
 * @property tier the Workshop binder's tier (for the title colour), empty for the block.
 */
data class WorkbenchOpenData(val actions: List<String>, val lockedSlot: Int, val workbench: Boolean, val tier: String = "") {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, WorkbenchOpenData> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()),
            WorkbenchOpenData::actions,
            ByteBufCodecs.VAR_INT,
            WorkbenchOpenData::lockedSlot,
            ByteBufCodecs.BOOL,
            WorkbenchOpenData::workbench,
            ByteBufCodecs.STRING_UTF8,
            WorkbenchOpenData::tier,
            ::WorkbenchOpenData,
        )

        /** Every Workbench action, in tab order ([WorkbenchMenu.Tab] is the source). */
        val ALL = WorkbenchMenu.Tab.entries.map { it.action }
    }
}

/**
 * The Card Workbench / binder Workshop menu.
 *
 * Slots: 0-11 the card grid (Dust, Merge, Trade-up tabs), 12 target and 13 tool (Grade, Apply tabs), 14 output,
 * 15-50 player inventory. Items left in the grid, target and tool go back to the player when the menu closes.
 * Actions are menu buttons (see the BUTTON_ constants); specific crafts come as [WorkbenchCraftPayload].
 */
class WorkbenchMenu(
    syncId: Int,
    private val playerInventory: Inventory,
    val data: WorkbenchOpenData,
    private val validator: (Player) -> Boolean = { true },
    /** Server side Workshop: its binder. Add-ons on the Apply tab go on it, since it can't be put in the target slot. */
    private val binder: ItemStack? = null,
) : AbstractContainerMenu(ModMenus.WORKBENCH, syncId) {

    /**
     * The Workbench's tabs. [action] is the action's id in add-on `unlocks`, [WorkbenchOpenData.actions] and lang keys;
     * this is the one list of Workbench actions.
     */
    enum class Tab(val action: String) { DUST("dust"), CRAFT("craft"), MERGE("merge"), TRADE("trade_up"), GRADE("grade"), APPLY("apply") }

    companion object {
        const val GRID = 12
        const val TARGET = 12
        const val TOOL = 13
        const val OUTPUT = 14
        const val PLAYER_START = 15

        const val BUTTON_TAB = 0 // 0-5: Tab ordinal
        const val BUTTON_DUST = 10
        const val BUTTON_CRAFT_RANDOM = 11
        const val BUTTON_MERGE = 12
        const val BUTTON_TRADE = 13
        const val BUTTON_GRADE = 14
        const val BUTTON_GRADE_UP = 15
        const val BUTTON_APPLY = 16
        const val BUTTON_DEPOSIT = 17
        const val BUTTON_WITHDRAW = 18
        const val BUTTON_AUTO_DUST = 19
        const val BUTTON_LOCK = 20
        const val BUTTON_BACK = 21

        // Layout in GUI pixels from the screen's top-left (shared with WorkbenchScreen, which draws the rest).
        const val IMAGE_W = 340
        const val IMAGE_H = 252
        const val GRID_X = 17
        const val GRID_Y = 61
        const val TARGET_X = 40
        const val TARGET_Y = 62
        const val TOOL_X = 77
        const val TOOL_Y = 62
        const val OUTPUT_X = 281
        const val OUTPUT_Y = 61
        const val INV_PANEL_X = (IMAGE_W - 176) / 2
        const val INV_PANEL_Y = 165
        const val INV_X = INV_PANEL_X + 7
        const val INV_Y = INV_PANEL_Y + 4

        fun client(syncId: Int, inventory: Inventory, data: WorkbenchOpenData) = WorkbenchMenu(syncId, inventory, data)
    }

    private val container = SimpleContainer(OUTPUT + 1)

    var tab: Tab = Tab.entries.firstOrNull { it.action in data.actions } ?: Tab.DUST
        private set

    init {
        for (i in 0 until GRID) {
            addSlot(TabSlot(i, GRID_X + (i % 6) * 18, GRID_Y + (i / 6) * 18, setOf(Tab.DUST, Tab.MERGE, Tab.TRADE)))
        }
        addSlot(TabSlot(TARGET, TARGET_X, TARGET_Y, setOf(Tab.GRADE, Tab.APPLY)))
        addSlot(TabSlot(TOOL, TOOL_X, TOOL_Y, setOf(Tab.APPLY)))
        addSlot(object : Slot(container, OUTPUT, OUTPUT_X, OUTPUT_Y) {
            override fun mayPlace(stack: ItemStack) = false
            override fun isActive() = tab in setOf(Tab.CRAFT, Tab.MERGE, Tab.TRADE)
        })
        for (row in 0 until 3) {
            for (col in 0 until 9) {
                addSlot(playerSlot(col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18))
            }
        }
        for (col in 0 until 9) addSlot(playerSlot(col, INV_X + col * 18, INV_Y + 58))
    }

    private fun playerSlot(index: Int, x: Int, y: Int): Slot =
        if (index == data.lockedSlot) {
            object : Slot(playerInventory, index, x, y) {
                override fun mayPickup(player: Player) = false
                override fun mayPlace(stack: ItemStack) = false
            }
        } else {
            Slot(playerInventory, index, x, y)
        }

    private inner class TabSlot(index: Int, x: Int, y: Int, private val tabs: Set<Tab>) : Slot(container, index, x, y) {
        override fun isActive() = tab in tabs
    }

    fun allowed(t: Tab) = t.action in data.actions

    /** Server side Workshop: reopens its binder (the back button). */
    var backToBinder: (() -> Unit)? = null

    val grid: List<ItemStack> get() = (0 until GRID).map { container.getItem(it) }
    val target: ItemStack get() = container.getItem(TARGET)
    val tool: ItemStack get() = container.getItem(TOOL)

    override fun clickMenuButton(player: Player, id: Int): Boolean {
        if (id in BUTTON_TAB until BUTTON_TAB + Tab.entries.size) {
            val t = Tab.entries[id - BUTTON_TAB]
            if (!allowed(t)) return false
            tab = t
            return true
        }
        if (id == BUTTON_BACK) {
            if (data.workbench) return false
            if (player is ServerPlayer) backToBinder?.invoke()
            return true
        }
        val server = player as? ServerPlayer ?: return true
        val economy = CardDataManager.economy
        val result: ButtonResult = when (id) {
            BUTTON_DUST -> if (!allowed(Tab.DUST)) {
                ButtonResult.fail("disabled")
            } else {
                val got = EconomyService.dust(server, grid) + EconomyService.depositDustItems(server, grid)
                if (got > 0) ButtonResult.ok("dusted", got) else ButtonResult.fail("nothing")
            }
            BUTTON_DEPOSIT -> if (!allowed(Tab.DUST)) {
                ButtonResult.fail("disabled")
            } else {
                val got = EconomyService.depositDustItems(server, playerInventory.items)
                if (got > 0) ButtonResult.ok("deposited", got) else ButtonResult.fail("nothing")
            }
            BUTTON_WITHDRAW -> if (!allowed(Tab.DUST)) {
                ButtonResult.fail("disabled")
            } else {
                val stack = EconomyService.withdrawDustItems(server, 64)
                if (stack.isEmpty) {
                    ButtonResult.fail("no_dust", economy.dustItemValue)
                } else {
                    server.giveOrDrop(stack)
                    ButtonResult.DONE
                }
            }
            BUTTON_AUTO_DUST -> if (!economy.autoDustAllowed) {
                ButtonResult.fail("disabled")
            } else {
                val w = EconomyService.wallet(server)
                w.autoDust = !w.autoDust
                CollectionStore.get(server.server).setDirty()
                ButtonResult.ok(if (w.autoDust) "auto_dust.on" else "auto_dust.off")
            }
            BUTTON_CRAFT_RANDOM -> if (!allowed(Tab.CRAFT)) ButtonResult.fail("disabled") else output(server, EconomyService.craftRandom(server))
            BUTTON_MERGE -> if (!allowed(Tab.MERGE)) ButtonResult.fail("disabled") else output(server, EconomyService.merge(server, grid))
            BUTTON_TRADE -> if (!allowed(Tab.TRADE)) ButtonResult.fail("disabled") else output(server, EconomyService.tradeUp(server, grid))
            BUTTON_GRADE -> if (!allowed(Tab.GRADE)) {
                ButtonResult.fail("disabled")
            } else {
                EconomyService.grade(server, target).also { if (it is Outcome.Ok) ModStats.add(server, ModStats.CARDS_GRADED) }.let { ButtonResult.of(it) }
            }
            BUTTON_GRADE_UP -> if (!allowed(Tab.GRADE)) {
                ButtonResult.fail("disabled")
            } else {
                ButtonResult.of(EconomyService.upgradeGrade(server, target)) { up -> ButtonResult.ok(if (up) "grade.up" else "grade.up_failed") }
            }
            BUTTON_APPLY -> when {
                !allowed(Tab.APPLY) -> ButtonResult.fail("disabled")
                tool.`is`(ModItems.BINDER_ADDON) -> when {
                    data.workbench -> ButtonResult.of(EconomyService.applyAddon(target, tool))
                    binder != null -> ButtonResult.of(EconomyService.applyAddon(binder, tool))
                    else -> ButtonResult.fail("addon.workbench_only")
                }
                else -> ButtonResult.of(EconomyService.applyMeta(server, target, tool))
            }
            BUTTON_LOCK -> ButtonResult.of(EconomyService.toggleLock(target)) { on -> ButtonResult.ok(if (on) "locked_on" else "locked_off") }
            else -> return false
        }
        report(server, result)
        container.setChanged()
        broadcastChanges()
        return true
    }

    /** Handles a [WorkbenchCraftPayload] from the client. */
    fun craft(player: ServerPlayer, payload: WorkbenchCraftPayload) {
        if (!allowed(Tab.CRAFT)) return report(player, ButtonResult.fail("disabled"))
        val result = when (payload.kind) {
            WorkbenchCraftPayload.POKEDEX -> EconomyService.craftPokedex(player, payload.id, payload.rarity)
            WorkbenchCraftPayload.META -> EconomyService.craftMeta(player, payload.id)
            else -> return
        }
        report(player, output(player, result))
        broadcastChanges()
    }

    /** Puts a made card in the output slot, or the inventory when the output is full. */
    private fun output(player: ServerPlayer, result: Outcome<ItemStack>): ButtonResult = ButtonResult.of(result) { stack ->
        if (stack.has(ModComponents.CARD)) ModStats.add(player, ModStats.CARDS_CRAFTED)
        if (container.getItem(OUTPUT).isEmpty) container.setItem(OUTPUT, stack) else player.giveOrDrop(stack)
        ButtonResult.ok("made", stack.hoverName)
    }

    private fun report(player: ServerPlayer, result: ButtonResult) = EconomyService.sendWallet(player, result.message, result.success)

    /** What a button did, for the wallet bar: a message (`message.cobbleboosters.economy.<key>`) and whether it worked. */
    private class ButtonResult(val message: Component, val success: Boolean) {
        companion object {
            /** Worked, nothing to say. */
            val DONE = ButtonResult(Component.empty(), true)

            fun ok(key: String, vararg args: Any) = ButtonResult(EconomyService.message(key, args.toList()), true)

            fun fail(reason: String, vararg args: Any) = ButtonResult(EconomyService.message(reason, args.toList()), false)

            /** An action's [Outcome]: a failure shows its reason; a success shows what [ok] makes of the value (by default nothing). */
            fun <T> of(outcome: Outcome<T>, ok: (T) -> ButtonResult = { DONE }): ButtonResult = when (outcome) {
                is Outcome.Ok -> ok(outcome.value)
                is Outcome.Fail -> ButtonResult(EconomyService.message(outcome.reason, outcome.args), false)
            }
        }
    }

    override fun clicked(slotId: Int, button: Int, clickType: ClickType, player: Player) {
        if (clickType == ClickType.SWAP && button == data.lockedSlot) return
        super.clicked(slotId, button, clickType, player)
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY
        val stack = slot.item
        val original = stack.copy()
        if (index < PLAYER_START) {
            if (!moveItemStackTo(stack, PLAYER_START, slots.size, true)) return ItemStack.EMPTY
        } else {
            val moved = when (tab) {
                Tab.DUST, Tab.MERGE, Tab.TRADE -> moveItemStackTo(stack, 0, GRID, false)
                Tab.GRADE -> moveItemStackTo(stack, TARGET, TARGET + 1, false)
                Tab.APPLY -> {
                    val isTool = EconomyService.isMetaCard(stack) || stack.`is`(ModItems.BINDER_ADDON)
                    if (isTool) moveItemStackTo(stack, TOOL, TOOL + 1, false) else moveItemStackTo(stack, TARGET, TARGET + 1, false)
                }
                Tab.CRAFT -> false
            }
            if (!moved) return ItemStack.EMPTY
        }
        if (stack.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player) = validator(player)

    override fun removed(player: Player) {
        super.removed(player)
        if (player is ServerPlayer) clearContainer(player, container)
    }

    /** Applies a button as the server would (for game tests). */
    fun press(player: ServerPlayer, id: Int) = clickMenuButton(player, id)

    /** Test helper: puts [stack] in menu slot [i]. */
    fun put(i: Int, stack: ItemStack) = container.setItem(i, stack)

    fun item(i: Int): ItemStack = container.getItem(i)
}
