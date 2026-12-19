package dev.pigalot.cobbleboosters.packtest

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.registry.ModComponents
import io.wispforest.accessories.api.AccessoriesCapability
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.RandomSource
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.block.Blocks

/**
 * Migration test tools (pack test only). `fill` needs Cobblemon Cards installed: it makes cards with Cards' own booster
 * code (and Cards Plus's buff rolls), and puts them everywhere a world keeps them. `report` counts what is where, before
 * and after CobbleBoosters converts them: every card must still be somewhere.
 */
object LegacyTools {
    private const val CARDS = "cobblemon-cards"
    private val RARITIES = listOf("common", "common", "common", "uncommon", "uncommon", "rare", "rare", "epic", "legendary", "mythic")

    private fun item(ns: String, path: String) = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(ns, path))

    @Suppress("UNCHECKED_CAST")
    private fun <T> component(path: String) =
        BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.fromNamespaceAndPath(CARDS, path)) as DataComponentType<T>?

    /** Cards made by Cobblemon Cards' booster code, with Cards Plus buffs rolled on some (if Plus is installed). */
    private fun cards(n: Int, seed: Long): List<ItemStack> {
        val loot = Class.forName("com.howlite.cobblemoncards.item.custom.loot.BoosterLootTable")
        val byRarity = loot.getMethod("getRandomReward", String::class.java)
        val god = loot.getMethod("getGodPackReward")
        val roll = try {
            Class.forName("com.aps.cardsplus.buff.CardRolls").methods.firstOrNull { it.name == "roll" && it.parameterCount == 3 }
        } catch (e: ClassNotFoundException) {
            null
        }
        val random = java.util.Random(seed)
        return (0 until n).map { i ->
            val stack = if (i % 25 == 24) god.invoke(null) as ItemStack else byRarity.invoke(null, RARITIES[i % RARITIES.size]) as ItemStack
            if (roll != null && i % 3 == 0) {
                val r: Any = if (roll.parameterTypes[1].isAssignableFrom(java.util.Random::class.java)) random else RandomSource.create(seed + i)
                try {
                    roll.invoke(null, stack, r, 1.0f)
                } catch (e: Exception) {
                    // a Plus without this method: no buffs
                }
            }
            stack
        }
    }

    /**
     * Cards Plus's own data content (1.0.4 added data packs, custom cards and more form cards): every pack opened with
     * Plus's own code, every custom card, and one pack item per pack. Empty without Plus.
     */
    private fun plusContent(): Pair<List<ItemStack>, List<ItemStack>> {
        val registry = try {
            Class.forName("com.aps.cardsplus.pack.PackRegistry")
        } catch (e: ClassNotFoundException) {
            return emptyList<ItemStack>() to emptyList()
        }
        val opening = Class.forName("com.aps.cardsplus.pack.PackOpening")
        val packItem = Class.forName("com.aps.cardsplus.pack.CardPackItem")
        val customs = Class.forName("com.aps.cardsplus.custom.CustomCardRegistry")
        val packDefClass = Class.forName("com.aps.cardsplus.pack.PackDef")
        val open = opening.getMethod("open", packDefClass)
        val get = registry.getMethod("get", String::class.java)
        val ids = (registry.getMethod("ids").invoke(null) as List<*>).map { it as String }
        val cards = mutableListOf<ItemStack>()
        val packs = mutableListOf<ItemStack>()
        val create = packItem.methods.first { it.name == "create" && it.parameterCount == 3 }
        for (id in ids) {
            val def = (get.invoke(null, id) as java.util.Optional<*>).orElse(null) ?: continue
            @Suppress("UNCHECKED_CAST")
            cards += open.invoke(null, def) as List<ItemStack>
            packs += create.invoke(null, item("cobblecards_plus", "card_pack"), id, 1) as ItemStack
        }
        val make = customs.methods.first { it.name == "makeCard" }
        for (def in customs.getMethod("all").invoke(null) as Collection<*>) {
            cards += make.invoke(null, def, false, java.util.Optional.empty<String>(), java.util.Random(7)) as ItemStack
        }
        return cards to packs
    }

    /** Cobblemon Cards' blocks and how many cards each is given, placed in a row near the chest. */
    private val BLOCKS = listOf(
        // The recycler and grading station work on what they hold (cards become dust), so they get none.
        "card_cabinet" to 40,
        "grading_station" to 0,
        "card_recycler" to 0,
        "card_restorer" to 1,
        "holo_projector" to 1,
        "advanced_holo_projector" to 2,
        "mini_holo_projector" to 2,
        "card_dust_sack" to 0,
    )

    private fun blockRow(pos: BlockPos) = BLOCKS.indices.map { pos.offset(it - 4, 0, 5) }

    /** Fills [player] and a chest at [pos] with old items. Returns a summary with the number of cards placed. */
    fun fill(player: ServerPlayer, pos: BlockPos): String {
        val binderContents = component<List<ItemStack>>("binder_contents") ?: return "no Cobblemon Cards components"
        val all = cards(700, 42)
        var next = 0
        fun take(n: Int) = all.subList(next, next + n).also { next += n }

        // Loose cards in the inventory.
        take(12).forEach { player.inventory.add(it) }
        // A binder holding cards the current way, one the older way (vanilla container), a master album, and a
        // cabinet item made from an album (the recipe copies the album's cards onto it).
        player.inventory.add(ItemStack(item(CARDS, "leather_binder")).also { it.set(binderContents, take(15)) })
        player.inventory.add(
            ItemStack(item(CARDS, "iron_binder")).also { it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(take(6).toList())) },
        )
        player.inventory.add(ItemStack(item(CARDS, "master_album")).also { it.set(binderContents, take(400)) })
        player.inventory.add(ItemStack(item(CARDS, "card_cabinet")).also { it.set(binderContents, take(60)) })
        // Boosters, dust, a ticket, a Plus pack, something unmapped.
        player.inventory.add(ItemStack(item(CARDS, "booster_pack_gen3"), 20))
        player.inventory.add(ItemStack(item(CARDS, "card_dust_pouch"), 3))
        player.inventory.add(ItemStack(item(CARDS, "god_pack_ticket"), 2))
        player.inventory.add(ItemStack(item(CARDS, "instant_dex")))
        // A binder worn in Cobblemon Cards' accessory slot.
        val worn = ItemStack(item(CARDS, "gold_binder")).also { it.set(binderContents, take(20)) }
        val slot = AccessoriesCapability.get(player)?.containers?.get("binder")
        val wornOk = slot != null && slot.accessories.containerSize > 0
        if (wornOk) slot.accessories.setItem(0, worn) else player.inventory.add(worn)
        // A chest with cards and a binder.
        val level = player.serverLevel()
        level.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3)
        val chest = level.getBlockEntity(pos) as Container
        take(15).forEachIndexed { i, c -> chest.setItem(i, c) }
        chest.setItem(20, ItemStack(item(CARDS, "diamond_binder")).also { it.set(binderContents, take(30)) })
        // Cards Plus data content: its packs' cards and custom cards in a binder, and its APS pack items in the chest
        // (the inventory must not overflow: conversion drops what doesn't fit at the player's feet, where report can't
        // count it).
        val (plusCards, plusPacks) = plusContent()
        if (plusCards.isNotEmpty()) player.inventory.add(ItemStack(item(CARDS, "leather_binder")).also { it.set(binderContents, plusCards) })
        // Placed Cobblemon Cards blocks holding cards (a full world keeps these through the switch too).
        for ((at, entry) in blockRow(pos).zip(BLOCKS)) {
            val (path, cards) = entry
            level.setBlock(at, BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(CARDS, path)).defaultBlockState(), 3)
            val box = level.getBlockEntity(at) as? Container ?: continue
            take(cards).forEachIndexed { i, c -> box.setItem(i, c) }
            box.setChanged()
        }
        val free = (0 until chest.containerSize).filter { chest.getItem(it).isEmpty }
        plusPacks.filter { it.components.toString().contains("aps_") }.zip(free).forEach { (pack, slot) -> chest.setItem(slot, pack) }
        chest.setChanged()
        val ids = all.take(next).mapNotNull { c -> c.components.toString().let { Regex("pokemon_id[^,]*").find(it)?.value } }.distinct()
        val plusIds = plusCards.mapNotNull { c -> c.components.toString().let { Regex("pokemon_id[^,]*").find(it)?.value } }.distinct()
        return "cbtest legacyfill: cards=$next worn=$wornOk sample=${ids.take(12)} plus_cards=${plusCards.size} plus_packs=${plusPacks.size} plus_ids=$plusIds"
    }

    /** Counts cards: old ones, and ours (loose, in binders, worn, in the chest, in the collection). */
    fun report(player: ServerPlayer, pos: BlockPos): String {
        val binderContents = component<List<ItemStack>>("binder_contents")
        val legacyItem = { s: ItemStack -> BuiltInRegistries.ITEM.getKey(s.item).namespace == CARDS }
        var oldCards = 0
        var ourCards = 0
        val notes = mutableListOf<String>()
        val oldIds = sortedSetOf<String>()
        var customOld = 0
        fun count(stack: ItemStack, where: String) {
            if (stack.isEmpty) return
            val id = BuiltInRegistries.ITEM.getKey(stack.item)
            when {
                BinderMenu.isCard(stack) -> ourCards += stack.count
                stack.has(ModComponents.BINDER_CONTENTS) -> BinderMenu.contents(stack).forEach { count(it, "$where/binder") }
                id.toString() == "$CARDS:card" -> {
                    oldCards += stack.count
                    val pokemonId = Regex("(pokemon_id|pokemonId)[^,]*").find(stack.components.toString())?.value
                    if (pokemonId?.contains("custom_") == true) customOld += stack.count
                    // Cards in a converted block's barrel convert when it is opened; they're counted, not listed.
                    if (!where.startsWith("block@")) pokemonId?.let { oldIds += it }
                }
                id.namespace == "cobblecards_plus" -> notes += "$where:$id x${stack.count}"
                legacyItem(stack) -> {
                    val inside =
                        binderContents?.let { stack.get(it) }.orEmpty() + (stack.get(DataComponents.CONTAINER)?.nonEmptyItems()?.toList() ?: emptyList())
                    inside.forEach { count(it, "$where/$id") }
                    notes += "$where:$id x${stack.count}"
                }
                // A shulker box the conversion packed leftover old cards into.
                stack.has(DataComponents.CONTAINER) && id.namespace == "minecraft" -> {
                    notes += "$where:$id x${stack.count}"
                    stack.get(DataComponents.CONTAINER)!!.nonEmptyItems().forEach { count(it, "$where/$id") }
                }
                else -> if (id.namespace == "cobbleboosters" && !BinderMenu.isAnyCard(stack)) {
                    notes += "$where:$id${stack.get(ModComponents.BOOSTER)?.let { "[${it.path}]" } ?: ""} x${stack.count}"
                }
            }
        }
        for (i in 0 until player.inventory.containerSize) count(player.inventory.getItem(i), "inv")
        AccessoriesCapability.get(player)?.containers?.forEach { (name, c) ->
            for (i in 0 until c.accessories.containerSize) count(c.accessories.getItem(i), "worn[$name]")
        }
        (player.serverLevel().getBlockEntity(pos) as? Container)?.let { chest -> for (i in 0 until chest.containerSize) count(chest.getItem(i), "chest") }
        // The placed blocks: old ones with their contents, or what they became (a barrel holds what they had).
        for (at in blockRow(pos)) {
            val level = player.serverLevel()
            notes += "placed@${at.x},${at.z}=${BuiltInRegistries.BLOCK.getKey(level.getBlockState(at).block)}"
            (level.getBlockEntity(at) as? Container)?.let { box -> for (i in 0 until box.containerSize) count(box.getItem(i), "block@${at.x},${at.z}") }
            (level.getBlockEntity(at) as? dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity)?.let { count(it.card, "block@${at.x},${at.z}") }
        }
        val collection = CollectionStore.get(player.server).list(player.uuid, false).sumOf { if (BinderMenu.isCard(it)) it.count else 0 }
        val dust = CollectionStore.get(player.server).wallet(player.uuid).dust
        val total = oldCards + ourCards + collection
        return "cbtest legacyreport: old=$oldCards ours=$ourCards collection=$collection total=$total dust=$dust custom=$customOld items=$notes old_ids=$oldIds"
    }
}
