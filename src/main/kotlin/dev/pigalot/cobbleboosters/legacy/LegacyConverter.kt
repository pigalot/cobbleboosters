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
    private val queued = mutableSetOf<UUID>()

    /** Old card form suffixes, longest first (`charizard_mega_x` before `_mega`). */
    private val DEFAULT_FORMS = linkedMapOf(
        "mega_x" to "megax",
        "mega_y" to "megay",
        "alolan" to "alola",
        "galarian" to "galar",
        "hisuian" to "hisui",
        "paldean" to "paldea",
        "mega" to "mega"
    )

    fun register() {
        if (!LegacyItems.active) return
        ServerTickEvents.END_SERVER_TICK.register { server ->
            for (player in server.playerList.players) {
                val inventory = player.uuid in queued
                val container = player.containerMenu !== player.inventoryMenu && TickSpread.isTurn(player, server.tickCount, CONTAINER_CHECK_TICKS)
                if (!inventory && !container) continue
                try {
                    if (inventory) convertPlayer(player)
                    if (container) convertOpenContainer(player)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Converting Cobblemon Cards items for {} failed: {}", player.scoreboardName, e.toString())
                }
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
        val extra = mutableListOf<ItemStack>()
        val inv = player.inventory
        for (i in 0 until inv.containerSize) {
            val stack = inv.getItem(i)
            if (isLegacy(stack)) convert(stack, player, extra)?.let { inv.setItem(i, it) }
        }
        AccessoriesCapability.get(player)?.containers?.values?.forEach { c ->
            val items = c.accessories
            for (i in 0 until items.containerSize) {
                val stack = items.getItem(i)
                if (isLegacy(stack)) convert(stack, player, extra)?.let { items.setItem(i, it) }
            }
        }
        deliver(player, extra)
    }

    /** Converts legacy items in the container [player] has open (chests, shulker boxes, other mods' storage). */
    fun convertOpenContainer(player: ServerPlayer) {
        val extra = mutableListOf<ItemStack>()
        for (slot in player.containerMenu.slots) {
            if (slot.container === player.inventory) continue
            val stack = slot.item
            if (isLegacy(stack)) convert(stack, player, extra)?.let { slot.set(it) }
        }
        deliver(player, extra)
    }

    /** Overflow goes to the player's collection when it can (no auto-dust), else their inventory. */
    private fun deliver(player: ServerPlayer, extra: List<ItemStack>) {
        for (stack in extra) {
            val left = if (CollectionService.personalEnabled()) CollectionService.store(player, stack, team = false, autoDust = false) else stack
            if (!left.isEmpty) player.giveOrDrop(left)
        }
    }

    /**
     * What legacy [stack] becomes (EMPTY for dust paid into the wallet), adding any further items to [extra]; null if
     * the mapping doesn't cover it (the item is left as it is).
     */
    fun convert(stack: ItemStack, player: ServerPlayer?, extra: MutableList<ItemStack>, random: Random = Random.Default): ItemStack? {
        val data = CardDataManager.data
        val mapping = data.legacy
        val id = BuiltInRegistries.ITEM.getKey(stack.item)
        val target = mapping.items[id] ?: return null
        return when (target) {
            is LegacyMapping.Target.Item -> {
                val item = BuiltInRegistries.ITEM.get(target.item)
                if (item == Items.AIR) null else ItemStack(item, (stack.count * target.count).coerceAtMost(item.defaultMaxStackSize))
            }
            is LegacyMapping.Target.Booster -> customBooster(stack, player, extra, random) ?: BoosterPackItem.stack(target.booster, stack.count)
            is LegacyMapping.Target.Pack -> {
                val pack = (stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getString("cardsplus_pack") ?: "").ifEmpty { null }
                val booster = pack?.let { mapping.packs[it] } ?: target.fallback ?: return null
                BoosterPackItem.stack(booster, stack.count)
            }
            is LegacyMapping.Target.MetaCard -> TrainerCardItem.create(target.card, CustomCardKind.META)?.also { it.count = stack.count }
            is LegacyMapping.Target.Dust -> {
                if (player == null) return null
                EconomyService.addDust(player, target.amount.toLong() * stack.count)
                EconomyService.sendWallet(player, Component.translatable("message.cobbleboosters.legacy.dust", target.amount * stack.count))
                ItemStack.EMPTY
            }
            is LegacyMapping.Target.Card -> card(stack, data, random)
            is LegacyMapping.Target.Binder -> binder(stack, target.tier, player, extra, random)
        }
    }

    /** An old custom booster (a fixed list of cards) opens into its cards, converted. */
    private fun customBooster(stack: ItemStack, player: ServerPlayer?, extra: MutableList<ItemStack>, random: Random): ItemStack? {
        val contents = LegacyItems.customBoosterData?.let { stack.get(it) }?.takeIf { it.isNotEmpty() } ?: return null
        repeat(stack.count) {
            for (c in contents) extra += (if (isLegacy(c)) convert(c.copy(), player, extra, random) else c.copy()) ?: c.copy()
        }
        return ItemStack.EMPTY
    }

    /** An old binder becomes one of ours of [tier], its cards in the pockets; cards that don't fit go to [extra]. */
    private fun binder(stack: ItemStack, tier: String, player: ServerPlayer?, extra: MutableList<ItemStack>, random: Random): ItemStack {
        val info = BinderTiers.get(tier)
        val old = LegacyItems.binderContents?.let { stack.get(it) }.orEmpty()
        val cards = old.filter {
            !it.isEmpty
        }.mapNotNull { c -> if (isLegacy(c)) convert(c.copy(), player, extra, random) else c.copy() }.filter { !it.isEmpty }
        val items = NonNullList.withSize(BinderMenu.STORAGE, ItemStack.EMPTY)
        var pocket = 0
        var trainer = 0
        for (c in cards) {
            when {
                BinderMenu.isCard(c) && pocket < info.pockets -> items[BinderMenu.POCKET_START + pocket++] = c
                BinderMenu.isTrainerCard(c) && trainer < info.trainerSlots -> items[BinderMenu.TRAINER_START + trainer++] = c
                else -> extra += c
            }
        }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_TIER, info.id)
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        }
    }

    /** An old card: a Pokémon card (or a custom card, by `custom_cards`). Null if its data can't be read. */
    fun card(stack: ItemStack, data: CardDataSet, random: Random = Random.Default): ItemStack? {
        val dyn = LegacyItems.cardData?.let { stack.get(it) } ?: return null
        val mapping = data.legacy
        val pokemonId = dyn.get("pokemon_id").asString("")
        if (pokemonId.isEmpty()) return null
        mapping.customCards[pokemonId]?.let { return TrainerCardItem.create(it) }
        val (species, form) = species(pokemonId, mapping) ?: return null
        val info = PokemonCardItem.speciesInfo(species)
        val rarity = mapping.rarities[dyn.get("rarity").asString("")]
            ?: CardDataManager.roller.rollRarity(info, random)?.id
            ?: return null
        val rarityDef = data.raritiesById[rarity] ?: return null

        // Effects: the card's stats, then Cards Plus buffs, mapped to ours; topped up to the rarity's number of rolls.
        val effects = mutableListOf<ResourceLocation>()
        for (key in listOf("stat", "trainer_stat")) {
            val stat = dyn.get(key).asString("").ifEmpty { null } ?: continue
            mapping.stats[stat]?.let { effects += it }
        }
        for (buff in plusBuffs(stack)) {
            (if (buff in mapping.buffs) mapping.buffs[buff] else matchBuff(buff, data))?.let { effects += it }
        }
        val formInSpecies = form?.takeIf { it in info.forms }
        var list = effects.distinct().map { CardEffect(it, 0.0) }
        if (mapping.fillEffects && list.size < rarityDef.effectRolls) {
            val rolled = CardDataManager.roller.rollEffects(info.withForm(formInSpecies), rarityDef, random).filter { r -> list.none { it.effect == r.effect } }
            list = list + rolled.take(rarityDef.effectRolls - list.size)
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

    /** The species and form an old card id names: `vulpix`, `vulpix_alolan`, `charizard_mega_x`, `unown_a`, `mr_mime`. */
    fun species(pokemonId: String, mapping: LegacyMapping): Pair<Species, String?>? {
        val id = pokemonId.lowercase().substringAfter(':')
        fun find(name: String): Species? =
            PokemonSpecies.getByName(name) ?: PokemonSpecies.getByName(name.replace("_", "")) ?: PokemonSpecies.getByName(name.replace("_", "-"))
        find(id)?.let { return it to null }
        val forms = mapping.forms.ifEmpty { DEFAULT_FORMS }
        for ((suffix, form) in forms) {
            if (id.endsWith("_$suffix")) find(id.removeSuffix("_$suffix"))?.let { return it to form }
        }
        // Anything else after the last underscore (Unown letters): the species, base form.
        return find(id.substringBeforeLast('_'))?.let { it to null }
    }

    /** Cards Plus buffs stored on a card (`effect|minecraft:speed`, `attribute|minecraft:generic.luck|add`, ...). */
    private fun plusBuffs(stack: ItemStack): List<String> {
        val root = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getCompound("cardsplus") ?: return emptyList()
        val list = root.getList("buffs", Tag.TAG_COMPOUND.toInt()).map { (it as CompoundTag).getString("buff") }
        return (list + listOf(root.getString("buff"))).filter { it.isNotEmpty() }
    }

    /** Our effect for a Cards Plus buff: the potion or attribute effect with that id. */
    private fun matchBuff(buff: String, data: CardDataSet): ResourceLocation? {
        val parts = buff.split('|')
        if (parts.size < 2) return null
        val target = ResourceLocation.tryParse(parts[1]) ?: return null
        fun EffectDefinition.param(key: String) = params.get(key)?.asString?.let(ResourceLocation::tryParse)
        val match = when (parts[0]) {
            "effect" -> data.effects.values.firstOrNull { it.type == EffectTypes.MOB_EFFECT && !it.curse && it.param("effect") == target }
            "attribute" -> data.effects.values.firstOrNull { it.type == EffectTypes.ATTRIBUTE && !it.curse && it.param("attribute") == target }
            else -> null
        }
        return match?.id
    }
}
