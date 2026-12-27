package dev.pigalot.cobbleboosters.editor

import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetStore
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents

/**
 * Visits every card the server can reach right now: online players' inventories, ender chests and worn binders (and
 * the binders in them), every collection, and every set pocket. Offline players' items and unloaded chests are fixed
 * when they load (card values and remaps apply on load).
 */
object CardWalker {
    /** Calls [visit] for each reachable card stack (binders are opened, not visited). */
    fun forEach(server: MinecraftServer, visit: (ItemStack) -> Unit) {
        walk(server) { stack ->
            visit(stack)
            false
        }
    }

    /**
     * Rewrites every reachable card with its values, remaps and card ids as data has them now, so clients (which
     * show the stored copy) see the change. Returns how many cards changed.
     */
    fun refresh(server: MinecraftServer): Int {
        var changed = 0
        update(server) { stack ->
            val did = refreshOne(stack)
            if (did) changed++
            did
        }
        return changed
    }

    /** Calls [visit] for each reachable card; it returns true when it changed the stack, which is then saved. */
    fun update(server: MinecraftServer, visit: (ItemStack) -> Boolean) {
        var any = false
        val sets = SetStore.get(server)
        walk(server, { p -> sets.changed(p) }) { stack -> visit(stack).also { if (it) any = true } }
        if (any) {
            CollectionStore.get(server).setDirty()
            sets.setDirty()
            // Clients' collection copies and cached totals are out of date.
            dev.pigalot.cobbleboosters.collection.CollectionService.forgetSentCopies()
            ActiveCardEffects.invalidateAll()
        }
    }

    /** Rewrites one card in place; true when it changed. */
    fun refreshOne(stack: ItemStack): Boolean {
        stack.get(ModComponents.CARD)?.let { raw ->
            val fixed = CardValues.card(raw)
            var changed = false
            if (fixed != raw) {
                stack.set(ModComponents.CARD, fixed)
                changed = true
            }
            // Foil effects follow data too.
            stack.get(ModComponents.CARD_STATUS)?.let { status ->
                val s = CardValues.status(status, fixed.rarity)
                if (s != status) {
                    stack.set(ModComponents.CARD_STATUS, s)
                    changed = true
                }
            }
            return changed
        }
        for (kind in CustomCardKind.entries) {
            val raw = stack.get(kind.component) ?: continue
            val fixed = CardValues.custom(raw, kind)
            if (fixed != raw) {
                stack.set(kind.component, fixed)
                return true
            }
            return false
        }
        return false
    }

    /** [visit] returns true when it changed the stack (so a binder holding it is written back). */
    private fun walk(server: MinecraftServer, pocketsChanged: (SetStore.Player) -> Unit = {}, visit: (ItemStack) -> Boolean) {
        fun one(stack: ItemStack) {
            if (stack.isEmpty) return
            val contents = stack.get(ModComponents.BINDER_CONTENTS)
            if (contents != null) {
                val items = contents.stream().map { it.copy() }.toList()
                var changed = false
                for (item in items) if (!item.isEmpty && visit(item)) changed = true
                if (changed) stack.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
                return
            }
            if (stack.has(ModComponents.CARD) || CustomCardKind.entries.any { stack.has(it.component) }) visit.invoke(stack).let { }
        }
        // Players by level (the same players as the player list, which game test mock players aren't in).
        val players = (server.playerList.players + server.allLevels.flatMap { it.players() }).distinctBy { it.uuid }
        for (player in players) {
            val inv = player.inventory
            for (i in 0 until inv.containerSize) one(inv.getItem(i))
            val ender = player.enderChestInventory
            for (i in 0 until ender.containerSize) one(ender.getItem(i))
            ActiveCardEffects.wornBinder(player)?.let(::one)
        }
        CollectionStore.get(server).allLists().forEach { list -> list.forEach(::one) }
        SetStore.get(server).all().toList().forEach { p ->
            var changed = false
            val wrapped: (ItemStack) -> Unit = { stack ->
                if (!stack.isEmpty && visit(stack)) changed = true
            }
            p.pockets.values.forEach { pockets -> pockets.values.forEach(wrapped) }
            p.returns.forEach(wrapped)
            // Set totals are cached by the player's set version.
            if (changed) pocketsChanged(p)
        }
    }
}
