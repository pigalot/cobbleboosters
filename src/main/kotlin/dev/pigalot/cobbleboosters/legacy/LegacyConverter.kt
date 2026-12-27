package dev.pigalot.cobbleboosters.legacy

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.LegacyMapping
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.effect.EffectTypes
import dev.pigalot.cobbleboosters.effect.TickSpread
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.core.NonNullList
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemContainerContents
import java.text.Normalizer
import java.util.UUID
import kotlin.random.Random

/**
 * Turns Cobblemon Cards and Cards Plus items ([LegacyItem]) into this mod's, by the `legacy` data
 * ([LegacyMapping]). It runs for a player's inventory and worn accessories, and for a container they have open. A
 * conversion that gives more than one item (a binder's overflow, a custom booster's cards) puts the extra into the
 * player's collection or inventory. Items the mapping doesn't cover stay as they are.
 */
object LegacyConverter {
    private const val CONTAINER_CHECK_TICKS = 20

    /** Game tests: a mapping to use instead of the loaded one. */
    var mappingForTest: LegacyMapping? = null
    private val queued = mutableSetOf<UUID>()

    /** Old card form suffixes, longest first (`charizard_mega_x` before `_mega`). */
    private val DEFAULT_FORMS = linkedMapOf(
        "paldean_combat" to "paldeacombat",
        "paldean_blaze" to "paldeablaze",
        "paldean_aqua" to "paldeaaqua",
        "mega_x" to "megax",
        "mega_y" to "megay",
        "alolan" to "alola",
        "galarian" to "galar",
        "hisuian" to "hisui",
        "paldean" to "paldea",
        "mega" to "mega",
    )

    /**
     * What a conversion gives besides the replacement item: dust for the player's balance and more items. Applied only
     * once the replacement is in place, so a slot that refuses it costs nothing.
     */
    class Gains {
        var dust = 0L
        val items = mutableListOf<ItemStack>()
    }

    fun register() {
        if (!LegacyItems.active) return
        // Worn accessories aren't ticked like inventory items: check everything once when a player joins.
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ -> queue(handler.player) }
        ServerTickEvents.END_SERVER_TICK.register { server ->
            for (player in server.playerList.players) {
                val inventory = player.uuid in queued
                val container = player.containerMenu !== player.inventoryMenu && TickSpread.isTurn(player, server.tickCount, CONTAINER_CHECK_TICKS)
                if (inventory) convertPlayer(player)
                if (container) convertOpenContainer(player)
            }
            queued.clear()
        }
    }

    fun queue(player: ServerPlayer) {
        queued += player.uuid
    }

    fun isLegacy(stack: ItemStack) = stack.item is LegacyItem

    /** Converts the legacy items in [player]'s inventory and worn accessories. */
    fun convertPlayer(player: ServerPlayer) {
        val gains = Gains()
        try {
            val inv = player.inventory
            for (i in 0 until inv.containerSize) {
                replace(inv.getItem(i), player, gains) {
                    inv.setItem(i, it)
                    true
                }
            }
            AccessoriesCapability.get(player)?.containers?.values?.forEach { c ->
                val items = c.accessories
                for (i in 0 until items.containerSize) {
                    replace(items.getItem(i), player, gains) {
                        items.setItem(i, it)
                        true
                    }
                }
            }
        } finally {
            apply(player, gains)
        }
    }

    /**
     * Converts legacy items in the container [player] has open (chests, shulker boxes, other mods' storage). A slot
     * that can't be taken from, or doesn't keep what is put in it (a filter or display slot), is left alone.
     */
    fun convertOpenContainer(player: ServerPlayer) {
        val gains = Gains()
        try {
            for (slot in player.containerMenu.slots) {
                try {
                    if (slot.container === player.inventory || !isLegacy(slot.item) || !slot.mayPickup(player)) continue
                    replace(slot.item, player, gains) { out ->
                        if (!out.isEmpty && !slot.mayPlace(out)) return@replace false
                        slot.set(out)
                        slot.setChanged()
                        // Taken: the old item is gone (however the slot shows what it now holds).
                        !isLegacy(slot.item)
                    }
                } catch (e: Exception) {
                    warnOnce(slot.item, player, e)
                }
            }
        } finally {
            apply(player, gains)
        }
    }

    /** Converts [stack] if it is legacy and puts the result with [put]; its gains count only if [put] worked. */
    private fun replace(stack: ItemStack, player: ServerPlayer, gains: Gains, put: (ItemStack) -> Boolean) {
        if (!isLegacy(stack)) return
        val mine = Gains()
        val out = try {
            convert(stack, mine) ?: return
        } catch (e: Exception) {
            warnOnce(stack, player, e)
            return
        }
        if (put(out)) {
            gains.dust += mine.dust
            gains.items += mine.items
        }
    }

    /** Item ids whose conversion failed, logged once each (a stand-in that stays is checked again and again). */
    private val warned = mutableSetOf<String>()

    private fun warnOnce(stack: ItemStack, player: ServerPlayer, e: Exception) {
        if (warned.add(BuiltInRegistries.ITEM.getKey(stack.item).toString() + e.javaClass.name)) {
            CobbleBoosters.LOGGER.warn("Couldn't convert {} for {}: {}", stack, player.scoreboardName, e.toString())
        }
    }

    /** More loose items than this (a big album's overflow) are packed into binders or shulker boxes, not spilled. */
    private const val PACK_OVER = 27

    /** Pays the dust, and puts the items in the player's collection when it can (no auto-dust), else their inventory. */
    private fun apply(player: ServerPlayer, gains: Gains) {
        try {
            if (gains.dust > 0) {
                EconomyService.addDust(player, gains.dust)
                EconomyService.sendWallet(player, Component.translatable("message.cobbleboosters.legacy.dust", gains.dust))
            }
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.warn("Couldn't pay Cobblemon Cards dust to {}: {}", player.scoreboardName, e.toString())
        }
        val left = mutableListOf<ItemStack>()
        for (stack in gains.items) {
            val rest = try {
                if (CollectionService.personalEnabled()) CollectionService.store(player, stack, team = false, autoDust = false) else stack
            } catch (e: Exception) {
                stack
            }
            if (!rest.isEmpty) left += rest
        }
        if (left.size <= PACK_OVER) {
            left.forEach { player.giveOrDrop(it) }
            return
        }
        // Many cards go into binders; anything else (old cards that stayed old) into shulker boxes.
        val cards = left.filter { BinderMenu.isCard(it) }
        val tier = BinderTiers.all().lastOrNull()
        if (tier == null || cards.size <= 1) {
            cards.forEach { player.giveOrDrop(it) }
        } else {
            cards.chunked(tier.pockets.coerceAtLeast(1)).forEach { player.giveOrDrop(binderOf(tier.id, it)) }
        }
        val rest = left - cards.toSet()
        if (rest.size <= 1) {
            rest.forEach { player.giveOrDrop(it) }
        } else {
            rest.chunked(SHULKER_SLOTS).forEach { chunk ->
                player.giveOrDrop(ItemStack(Items.SHULKER_BOX).also { it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(chunk)) })
            }
        }
    }

    private const val SHULKER_SLOTS = 27

    /**
     * What legacy [stack] becomes (EMPTY if it is all paid out as dust or items), adding dust and further items to
     * [gains]; null if the mapping doesn't cover it (the item is left as it is).
     */
    fun convert(stack: ItemStack, gains: Gains, random: Random = Random.Default): ItemStack? {
        val data = CardDataManager.data
        val mapping = mappingForTest ?: data.legacy
        val id = BuiltInRegistries.ITEM.getKey(stack.item)
        val target = mapping.items[id] ?: return unmapped(stack, mapping, gains)
        // Whatever the item was, cards stored on it (an old binder, or a cabinet item made from a master album) are kept.
        val contents = if (target is LegacyMapping.Target.Binder) emptyList() else (1..stack.count).flatMap { oldContents(stack, gains, random) }
        val out: ItemStack = when (target) {
            is LegacyMapping.Target.Item -> {
                val item = BuiltInRegistries.ITEM.get(target.item)
                if (item == Items.AIR) return null
                split(ItemStack(item, stack.count * target.count), gains)
            }
            is LegacyMapping.Target.Booster -> customBooster(stack, gains, random) ?: split(BoosterPackItem.stack(target.booster, stack.count), gains)
            is LegacyMapping.Target.Pack -> {
                val pack = (stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getString("cardsplus_pack") ?: "").ifEmpty { null }
                val booster = pack?.let { mapping.packs[it] } ?: target.fallback ?: return null
                split(BoosterPackItem.stack(booster, stack.count), gains)
            }
            is LegacyMapping.Target.MetaCard -> TrainerCardItem.create(target.card, CustomCardKind.META)?.let { split(it.copyWithCount(stack.count), gains) }
                ?: return null
            LegacyMapping.Target.Remove -> ItemStack.EMPTY
            is LegacyMapping.Target.Dust -> {
                gains.dust += target.amount.toLong() * stack.count
                ItemStack.EMPTY
            }
            is LegacyMapping.Target.Card -> customCardDust(stack, mapping)?.let { dust ->
                gains.dust += dust.toLong() * stack.count
                ItemStack.EMPTY
            } ?: each(stack, gains) { card(stack, data, random) } ?: return null
            is LegacyMapping.Target.Binder -> each(stack, gains) { binder(stack, target.tier, gains, random) } ?: return null
        }
        gains.items += contents
        return out
    }

    /** An old item `items` doesn't map: kept (null), or removed and paid by `unmapped_items`. Cards inside it are kept. */
    private fun unmapped(stack: ItemStack, mapping: LegacyMapping, gains: Gains): ItemStack? {
        val dust = mapping.unmappedDust ?: return null
        gains.dust += dust.toLong() * stack.count
        gains.items += oldContents(stack, gains, Random.Default)
        return ItemStack.EMPTY
    }

    /** [make] for each item of a stack of one-of-a-kind items (old stand-ins could stack): the first kept, the rest to [gains]. */
    private fun each(stack: ItemStack, gains: Gains, make: () -> ItemStack?): ItemStack? {
        val first = make() ?: return null
        repeat(stack.count - 1) { make()?.let { gains.items += it } }
        return first
    }

    /** [stack] cut to its item's stack size; the rest goes to [gains]. */
    private fun split(stack: ItemStack, gains: Gains): ItemStack {
        val max = stack.maxStackSize
        if (stack.count <= max) return stack
        var rest = stack.count - max
        while (rest > 0) {
            val n = minOf(rest, max)
            gains.items += stack.copyWithCount(n)
            rest -= n
        }
        return stack.copyWithCount(max)
    }

    /** Cards stored on an old item, converted: its `binder_contents`, or a vanilla container component (older binders). */
    private fun oldContents(stack: ItemStack, gains: Gains, random: Random): List<ItemStack> {
        val raw = LegacyItems.binderContents?.let { stack.get(it) }
            ?: stack.get(DataComponents.CONTAINER)?.nonEmptyItems()?.toList()
            ?: return emptyList()
        // A card that can't be converted stays as it is (an "Old Card"), so nothing is lost.
        return raw.filter { !it.isEmpty }.map { c -> if (isLegacy(c)) convert(c.copy(), gains, random) ?: c.copy() else c.copy() }.filter { !it.isEmpty }
    }

    /** An old custom booster (a fixed list of cards) opens into its cards, converted. */
    private fun customBooster(stack: ItemStack, gains: Gains, random: Random): ItemStack? {
        val contents = LegacyItems.customBoosterData?.let { stack.get(it) }?.takeIf { it.isNotEmpty() } ?: return null
        repeat(stack.count) {
            for (c in contents) {
                if (c.isEmpty) continue
                val out = if (isLegacy(c)) convert(c.copy(), gains, random) ?: c.copy() else c.copy()
                if (!out.isEmpty) gains.items += out
            }
        }
        return ItemStack.EMPTY
    }

    /** An old binder becomes one of ours of [tier], its cards in the pockets; cards that don't fit go to [gains]. */
    private fun binder(stack: ItemStack, tier: String, gains: Gains, random: Random): ItemStack {
        val info = BinderTiers.get(tier)
        val cards = oldContents(stack, gains, random)
        val pockets = cards.filter { BinderMenu.isCard(it) }.take(info.pockets)
        val trainers = cards.filter { BinderMenu.isTrainerCard(it) }.take(info.trainerSlots)
        gains.items += cards.filter { c -> pockets.none { it === c } && trainers.none { it === c } }
        return binderOf(info.id, pockets, trainers)
    }

    private fun binderOf(tier: String, pockets: List<ItemStack>, trainers: List<ItemStack> = emptyList()): ItemStack {
        val items = NonNullList.withSize(BinderMenu.STORAGE, ItemStack.EMPTY)
        pockets.forEachIndexed { i, c -> items[BinderMenu.POCKET_START + i] = c }
        trainers.forEachIndexed { i, c -> items[BinderMenu.TRAINER_START + i] = c }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_TIER, tier)
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }

    /**
     * Dust for an old Cards Plus custom card (`custom_<name>`) that `custom_cards` doesn't map, when the mapping pays
     * those out (`unmapped_custom_cards`: `dust`): what a trainer card of its mapped rarity, grade and shine dusts for.
     * Null for any other card.
     */
    fun customCardDust(stack: ItemStack, mapping: LegacyMapping): Int? {
        if (!mapping.customCardsToDust) return null
        val dyn = LegacyItems.cardData?.let { stack.get(it) } ?: return null
        val id = dyn.get("pokemon_id").asString("")
        if (!id.startsWith(CUSTOM_PREFIX) || id in mapping.customCards) return null
        val rarity = mapping.rarities[dyn.get("rarity").asString("").lowercase()] ?: CardDataManager.data.rarities.minByOrNull { it.order }?.id ?: return null
        val status = CardStatus(grade = dyn.get("grade").asInt(0).coerceIn(0, CardStatus.MAX_GRADE), shiny = dyn.get("is_shiny").asBoolean(false))
        // Worth nothing (no dust set for it): kept as an old card rather than taken for nothing.
        return EconomyService.rules().dustValue("trainer", rarity, status).takeIf { it > 0 }
    }

    /** Cards Plus's prefix for its custom cards' ids. */
    private const val CUSTOM_PREFIX = "custom_"

    /** An old card: a Pokémon card (or a custom card, by `custom_cards`). Null if its data can't be read. */
    fun card(stack: ItemStack, data: CardDataSet, random: Random = Random.Default): ItemStack? {
        val dyn = LegacyItems.cardData?.let { stack.get(it) } ?: return null
        val mapping = mappingForTest ?: data.legacy
        val pokemonId = dyn.get("pokemon_id").asString("")
        if (pokemonId.isEmpty()) return null
        mapping.customCards[pokemonId]?.let { return TrainerCardItem.create(it) }
        val (species, form) = species(pokemonId, mapping) ?: return null
        val info = PokemonCardItem.speciesInfo(species)
        val rarity = mapping.rarities[dyn.get("rarity").asString("").lowercase()]
            ?: CardDataManager.roller.rollRarity(info, random)?.id
            ?: return null
        val rarityDef = data.raritiesById[rarity] ?: return null

        // Effects: the card's stats, then Cards Plus buffs, mapped to ours; topped up to the rarity's number of rolls.
        val effects = mutableListOf<ResourceLocation>()
        // A stat whose value is 0 is dead (Cards Plus zeroes it when a card has buffs; cosmetic cards have none).
        for ((key, value) in listOf("stat" to "stat_value", "trainer_stat" to "trainer_stat_value")) {
            val stat = dyn.get(key).asString("").lowercase().ifEmpty { null } ?: continue
            if (dyn.get(value).asDouble(0.0) == 0.0) continue
            mapping.stats[stat]?.let { effects += it }
        }
        for (buff in plusBuffs(stack)) {
            (if (buff in mapping.buffs) mapping.buffs[buff] else matchBuff(buff, data))?.let { effects += it }
        }
        val formInSpecies = form?.takeIf { it in info.forms }
        var list = effects.distinct().map { CardEffect(it, 0.0) }
        if (mapping.fillEffects) {
            // Guaranteed effects are added on top; the rolled ones fill up to effect_rolls.
            val pools = info.withForm(formInSpecies)
            val fixed = CardDataManager.roller.guaranteedIds(pools, rarity)
            val rolled = CardDataManager.roller.rollEffects(pools, rarityDef, random).filter { r -> list.none { it.effect == r.effect } }
            val missing = rarityDef.effectRolls - list.count { it.effect !in fixed }
            list = list + rolled.filter { it.effect in fixed } + rolled.filter { it.effect !in fixed }.take(missing.coerceAtLeast(0))
        }
        val card = CardValues.card(CardData(species.resourceIdentifier, rarity, list, formInSpecies))

        var status = CardStatus(
            grade = dyn.get("grade").asInt(0).coerceIn(0, CardStatus.MAX_GRADE),
            shiny = dyn.get("is_shiny").asBoolean(false),
        )
        val holo = dyn.get("effect").asString("").isNotEmpty()
        if (holo) mapping.holoFinish?.let { status = CardFinishes.withFoil(card, status, it, random) }
        return ItemStack(ModItems.POKEMON_CARD).also {
            it.set(ModComponents.CARD, card)
            if (status != CardStatus.NONE) it.set(ModComponents.CARD_STATUS, status)
        }
    }

    /**
     * The species and form an old card id names: `vulpix`, `vulpix_alolan`, `charizard_mega_x`, `unown_a`, and names
     * as Cobblemon Cards stored them (`mr. mime`, `farfetch'd`, `iron leaves`).
     */
    fun species(pokemonId: String, mapping: LegacyMapping): Pair<Species, String?>? {
        // Accents off (flabébé), gender signs as Cobblemon writes them (nidoranf).
        val id = Normalizer.normalize(pokemonId.lowercase().trim(), Normalizer.Form.NFD).replace(MARKS, "")
            .replace("♀", "f").replace("♂", "m")
        find(id)?.let { return it to null }
        val forms = (DEFAULT_FORMS + mapping.forms).entries.sortedByDescending { it.key.length }
        // A known form suffix keeps the form; anything else after an underscore (Unown letters, Gigantamax, Cards Plus's
        // `deerling_winter`, `calyrex_ice_rider`) is dropped for the base form, one part at a time, so
        // `darmanitan_galarian_zen` is still a Galarian Darmanitan.
        var rest = id
        while (true) {
            for ((suffix, form) in forms) {
                if (rest.endsWith("_$suffix")) find(rest.removeSuffix("_$suffix"))?.let { return it to form }
            }
            if ('_' !in rest) return null
            rest = rest.substringBeforeLast('_')
            find(rest)?.let { return it to null }
        }
    }

    private val MARKS = Regex("\\p{M}+")
    private val PUNCTUATION = Regex("[ .'’:-]+")
    private val PUNCTUATION_AND_UNDERSCORE = Regex("[ .'’:_-]+")

    private fun find(name: String): Species? {
        for (candidate in listOf(name, name.replace(PUNCTUATION, ""), name.replace(PUNCTUATION_AND_UNDERSCORE, ""), name.replace(PUNCTUATION, "_"))) {
            val clean = candidate.filter { it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '-' }
            if (clean.isEmpty()) continue
            PokemonSpecies.getByIdentifier(ResourceLocation.fromNamespaceAndPath("cobblemon", clean))?.let { return it }
        }
        return null
    }

    /** Cards Plus buffs stored on a card (`effect|minecraft:speed`, `attribute|minecraft:generic.luck|add`, ...). */
    private fun plusBuffs(stack: ItemStack): List<String> {
        val root = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getCompound("cardsplus") ?: return emptyList()
        val list = root.getList("buffs", Tag.TAG_COMPOUND.toInt()).map { (it as CompoundTag).getString("buff") }
        return (list + listOf(root.getString("buff"))).filter { it.isNotEmpty() }
    }

    /** Our effect for a Cards Plus buff: the potion or attribute effect with that id. */
    private fun matchBuff(buff: String, data: CardDataSet): ResourceLocation? {
        val parts = buff.split('|').map { it.trim() }
        if (parts.size < 2) return null
        val target = ResourceLocation.tryParse(parts[1]) ?: return null
        fun EffectDefinition.param(key: String) = params.get(key)?.asString?.let(ResourceLocation::tryParse)
        val match = when (parts[0].lowercase()) {
            "effect" -> data.effects.values.sortedBy { it.id.toString() }.firstOrNull {
                it.type == EffectTypes.MOB_EFFECT &&
                    !it.curse &&
                    it.param("effect") == target
            }
            "attribute" -> data.effects.values.sortedBy { it.id.toString() }.firstOrNull {
                it.type == EffectTypes.ATTRIBUTE &&
                    !it.curse &&
                    it.param("attribute") == target
            }
            else -> null
        }
        return match?.id
    }
}
