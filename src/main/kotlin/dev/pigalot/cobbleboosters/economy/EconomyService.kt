package dev.pigalot.cobbleboosters.economy

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import kotlin.random.Random

/** Server -> client: the player's dust balance, pity counter, auto-dust setting and the last action's result. */
data class WalletPayload(
    val dust: Long,
    val pity: Int,
    val autoDust: Boolean,
    val message: Component,
    val success: Boolean,
    /** The player's switched-off card effects (PlayerToggle bits). */
    val disabled: Int = 0,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<WalletPayload>(parseId("wallet"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WalletPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, WalletPayload::dust,
            ByteBufCodecs.VAR_INT, WalletPayload::pity,
            ByteBufCodecs.BOOL, WalletPayload::autoDust,
            ComponentSerialization.TRUSTED_STREAM_CODEC, WalletPayload::message,
            ByteBufCodecs.BOOL, WalletPayload::success,
            ByteBufCodecs.VAR_INT, WalletPayload::disabled,
            ::WalletPayload,
        )
    }
}

/**
 * Client -> server: craft a specific card at the open Workbench. [kind] [POKEDEX]: species [id] at [rarity];
 * [META]: meta card [id] (rarity unused).
 */
data class WorkbenchCraftPayload(val kind: Int, val id: ResourceLocation, val rarity: ResourceLocation) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val POKEDEX = 0
        const val META = 1

        val TYPE = CustomPacketPayload.Type<WorkbenchCraftPayload>(parseId("workbench_craft"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, WorkbenchCraftPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT,
            WorkbenchCraftPayload::kind,
            ResourceLocation.STREAM_CODEC,
            WorkbenchCraftPayload::id,
            ResourceLocation.STREAM_CODEC,
            WorkbenchCraftPayload::rarity,
            ::WorkbenchCraftPayload,
        )
    }
}

/**
 * Item-level economy work for the Workbench, the binder Workshop and commands: reads cards from stacks, runs
 * [EconomyRules], charges dust and writes results back. Every action returns an [Outcome]; failures carry a lang
 * key suffix (`message.cobbleboosters.economy.<reason>`).
 */
object EconomyService {
    fun register() {
        PayloadTypeRegistry.playS2C().register(WalletPayload.TYPE, WalletPayload.STREAM_CODEC)
        PayloadTypeRegistry.playC2S().register(WorkbenchCraftPayload.TYPE, WorkbenchCraftPayload.STREAM_CODEC)
        ServerPlayNetworking.registerGlobalReceiver(WorkbenchCraftPayload.TYPE) { payload, context ->
            val player = context.player()
            context.server().execute {
                val menu = player.containerMenu as? WorkbenchMenu ?: return@execute
                if (!player.isAlive || !menu.stillValid(player)) return@execute
                menu.craft(player, payload)
            }
        }
    }

    fun rules() = EconomyRules(CardDataManager.economy, CardDataManager.data, CardDataManager.roller)

    // ---- reading cards ----------------------------------------------------------------------------------------------

    fun isMetaCard(stack: ItemStack) = stack.item is TrainerCardItem && stack.has(ModComponents.META_CARD)

    /** "pokemon", "trainer", "item", "meta" or null (not a card). */
    fun kind(stack: ItemStack): String? = when {
        BinderMenu.isCard(stack) -> "pokemon"
        BinderMenu.isTrainerCard(stack) -> "trainer"
        BinderMenu.isItemCard(stack) -> "item"
        isMetaCard(stack) -> "meta"
        else -> null
    }

    fun rarity(stack: ItemStack): ResourceLocation? = stack.get(ModComponents.CARD)?.rarity
        ?: stack.get(ModComponents.TRAINER_CARD)?.rarity
        ?: stack.get(ModComponents.ITEM_CARD)?.rarity
        ?: stack.get(ModComponents.META_CARD)?.rarity

    /** Dust for the whole stack (0 for locked cards and non-cards). */
    fun dustValue(stack: ItemStack): Int {
        val kind = kind(stack) ?: return 0
        val status = CardStatus.of(stack)
        if (status.locked) return 0
        return rules().dustValue(kind, rarity(stack) ?: return 0, status) * stack.count
    }

    fun speciesInfo(id: ResourceLocation) = PokemonSpecies.getByIdentifier(id)?.let(PokemonCardItem::speciesInfo)

    fun pokemonStack(card: CardData, status: CardStatus): ItemStack = ItemStack(ModItems.POKEMON_CARD).also {
        it.set(ModComponents.CARD, card)
        if (status != CardStatus.NONE) it.set(ModComponents.CARD_STATUS, status)
    }

    // ---- wallet -----------------------------------------------------------------------------------------------------

    fun wallet(player: ServerPlayer) = CollectionStore.get(player.server).wallet(player.uuid)

    fun addDust(player: ServerPlayer, amount: Long) {
        val w = wallet(player)
        w.dust = (w.dust + amount).coerceAtLeast(0)
        CollectionStore.get(player.server).setDirty()
    }

    /** Takes [amount] dust if the player has it. */
    fun spend(player: ServerPlayer, amount: Int): Boolean {
        if (amount <= 0) return true
        val w = wallet(player)
        if (w.dust < amount) return false
        w.dust -= amount
        CollectionStore.get(player.server).setDirty()
        return true
    }

    /**
     * A paid action: fails with `no_dust` unless the player has [cost] dust, then runs [action]. Only when it succeeds
     * is the dust taken and its value handed to [then]; a failed action costs nothing.
     */
    private inline fun <T, R> charge(player: ServerPlayer, cost: Int, action: () -> Outcome<T>, then: (T) -> R): Outcome<R> {
        if (wallet(player).dust < cost) return Outcome.Fail("no_dust", listOf(cost))
        return when (val r = action()) {
            is Outcome.Fail -> r
            is Outcome.Ok -> if (spend(player, cost)) Outcome.Ok(then(r.value)) else Outcome.Fail("no_dust", listOf(cost))
        }
    }

    fun sendWallet(player: ServerPlayer, message: Component = Component.empty(), success: Boolean = true) {
        if (!ServerPlayNetworking.canSend(player, WalletPayload.TYPE)) return
        val w = wallet(player)
        ServerPlayNetworking.send(player, WalletPayload(w.dust, w.pity, w.autoDust, message, success, w.disabled))
    }

    fun message(reason: String, args: List<Any> = emptyList()): Component =
        Component.translatable("message.cobbleboosters.economy.$reason", *args.toTypedArray())

    // ---- actions ----------------------------------------------------------------------------------------------------

    /** Dusts every unlocked card in [stacks] (emptying them); returns the dust gained. */
    fun dust(player: ServerPlayer, stacks: List<ItemStack>): Long {
        // Long, so a large stack of valuable cards can't overflow into a negative total.
        var total = 0L
        var cards = 0
        for (stack in stacks) {
            // Locked cards, non-cards and cards with no dust value are left alone.
            val value = dustValue(stack)
            if (value <= 0) continue
            total += value
            cards += stack.count
            stack.count = 0
        }
        ModStats.add(player, ModStats.CARDS_DUSTED, cards)
        if (total > 0) addDust(player, total)
        return total
    }

    /** Card Dust items in [stacks] become balance; returns dust gained. */
    fun depositDustItems(player: ServerPlayer, stacks: List<ItemStack>): Long {
        val per = CardDataManager.economy.dustItemValue
        if (per <= 0) return 0
        var total = 0L
        for (stack in stacks) {
            if (!stack.`is`(ModItems.CARD_DUST)) continue
            total += stack.count.toLong() * per
            stack.count = 0
        }
        if (total > 0) addDust(player, total)
        return total
    }

    /** Up to [count] Card Dust items from the balance. */
    fun withdrawDustItems(player: ServerPlayer, count: Int): ItemStack {
        val per = CardDataManager.economy.dustItemValue
        if (per <= 0) return ItemStack.EMPTY
        val n = minOf(count.toLong(), wallet(player).dust / per).toInt()
        if (n <= 0) return ItemStack.EMPTY
        addDust(player, -n.toLong() * per)
        return ItemStack(ModItems.CARD_DUST, n)
    }

    fun craftRandom(player: ServerPlayer, random: Random = Random.Default): Outcome<ItemStack> {
        val economy = CardDataManager.economy
        if (!economy.craftRandomEnabled) return Outcome.Fail("disabled")
        val rules = rules()
        val w = wallet(player)
        return charge(player, economy.craftRandomCost, { rules.craftRandom(SpeciesCatalog.all, w.pity, random) }) { card ->
            w.pity = rules.pityAfter(w.pity, card.rarity)
            CardFinishes.pokemonStack(card, random)
        }
    }

    /** True if the player's Pokédex knows [species] well enough (`craft_pokedex.requires`). */
    fun knows(player: ServerPlayer, species: ResourceLocation): Boolean {
        val need = if (CardDataManager.economy.craftPokedexRequires == "seen") PokedexEntryProgress.SEEN else PokedexEntryProgress.OWNED
        val have = Cobblemon.playerDataManager.getPokedexData(player).getHighestKnowledgeForSpecies(species)
        return have >= need
    }

    fun craftPokedex(player: ServerPlayer, species: ResourceLocation, rarity: ResourceLocation, random: Random = Random.Default): Outcome<ItemStack> {
        val rules = rules()
        val cost = rules.pokedexCost(rarity) ?: return Outcome.Fail("disabled")
        val info = speciesInfo(species) ?: return Outcome.Fail("species_rarity")
        if (!knows(player, species)) return Outcome.Fail("pokedex.unknown")
        return charge(player, cost, { rules.craftPokedex(info, species, rarity, random) }) { CardFinishes.pokemonStack(it, random) }
    }

    fun craftMeta(player: ServerPlayer, id: ResourceLocation): Outcome<ItemStack> {
        val meta = CardDataManager.economy.metaCards[id] ?: return Outcome.Fail("disabled")
        val cost = meta.dustCost ?: return Outcome.Fail("disabled")
        return charge(player, cost, { Outcome.Ok(meta.card) }) { TrainerCardItem.stack(TrainerCardData.of(it), CustomCardKind.META) }
    }

    /** Merges the Pokémon cards in [stacks] (all must be the same species and rarity); consumes them on success. */
    fun merge(player: ServerPlayer, stacks: List<ItemStack>, random: Random = Random.Default): Outcome<ItemStack> {
        val cards = stacks.filter { !it.isEmpty }
        if (cards.isEmpty()) return Outcome.Fail("merge.empty")
        if (cards.any { !BinderMenu.isCard(it) }) return Outcome.Fail("merge.mismatch")
        val pokemon = cards.map { PokemonCard(it.get(ModComponents.CARD)!!, CardStatus.of(it)) }
        val first = pokemon.first().card
        val info = speciesInfo(first.species) ?: return Outcome.Fail("species_rarity")
        val cost = CardDataManager.economy.mergeSteps[first.rarity]?.dust ?: 0
        return charge(player, cost, { rules().merge(info, pokemon, random) }) { merged ->
            cards.forEach { it.count = 0 }
            // The new card keeps the best finish of the copies: a shiny or foil copy isn't lost.
            val shiny = pokemon.any { it.status.shiny }
            val foil = pokemon.map { it.status }.firstOrNull { it.isFoil }
            pokemonStack(merged, CardStatus(shiny = shiny, foil = foil?.foil ?: "", foilEffects = foil?.foilEffects ?: emptyList()))
        }
    }

    /** Trades up exactly the step's count of Pokémon cards of one rarity for a random card of the next. */
    fun tradeUp(player: ServerPlayer, stacks: List<ItemStack>, random: Random = Random.Default): Outcome<ItemStack> {
        val cards = stacks.filter { !it.isEmpty }
        if (cards.isEmpty()) return Outcome.Fail("merge.empty")
        if (cards.any { !BinderMenu.isCard(it) }) return Outcome.Fail("trade.pokemon_only")
        if (cards.any { CardStatus.of(it).locked }) return Outcome.Fail("locked")
        val rarity = cards.first().get(ModComponents.CARD)!!.rarity
        if (cards.any { it.get(ModComponents.CARD)!!.rarity != rarity }) return Outcome.Fail("trade.mismatch")
        val rules = rules()
        val need = rules.tradeUpCount(rarity) ?: return Outcome.Fail("trade.no_step")
        if (cards.size != need) return Outcome.Fail("merge.count", listOf(need))
        return charge(player, CardDataManager.economy.tradeUpDust, { rules.tradeUp(rarity, SpeciesCatalog.all, random) }) { card ->
            cards.forEach { it.count = 0 }
            CardFinishes.pokemonStack(card, random)
        }
    }

    /** Grades the card in [stack] (in place). */
    fun grade(player: ServerPlayer, stack: ItemStack, random: Random = Random.Default): Outcome<ItemStack> {
        if (kind(stack) == null || kind(stack) == "meta") return Outcome.Fail("meta.target")
        return charge(player, CardDataManager.economy.gradingCost, { rules().grade(CardStatus.of(stack), random) }) { graded ->
            stack.set(ModComponents.CARD_STATUS, graded)
            stack
        }
    }

    /** Tries to raise a graded card's grade by one (pays even if the roll fails; the grade never drops). */
    fun upgradeGrade(player: ServerPlayer, stack: ItemStack, random: Random = Random.Default): Outcome<Boolean> {
        if (kind(stack) == null || kind(stack) == "meta") return Outcome.Fail("meta.target")
        val rules = rules()
        val status = CardStatus.of(stack)
        if (status.grade == 0) return Outcome.Fail("grade.ungraded")
        val up = rules.gradeUpgrade(status) ?: return Outcome.Fail("grade.max")
        return charge(player, up.cost, { rules.upgradeGrade(status, random) }) { after ->
            stack.set(ModComponents.CARD_STATUS, after)
            after.grade > status.grade
        }
    }

    /** Uses the meta card [tool] (one is consumed) on [target] (changed in place). */
    fun applyMeta(player: ServerPlayer, target: ItemStack, tool: ItemStack, random: Random = Random.Default): Outcome<ItemStack> {
        val metaId = tool.get(ModComponents.META_CARD)?.trainer ?: return Outcome.Fail("meta.not_meta")
        val meta = CardDataManager.economy.metaCards[metaId] ?: return Outcome.Fail("meta.not_meta")
        // A God Pack Charm goes on a booster, and only a God Pack Charm does.
        if (target.`is`(ModItems.BOOSTER_PACK)) {
            if (meta.action != "god_pack" || "booster" !in meta.targets) return Outcome.Fail("meta.target")
            if (target.getOrDefault(ModComponents.GOD_PACK, false)) return Outcome.Fail("meta.already")
            // One charm, one booster: not a whole stack.
            if (target.count > 1) return Outcome.Fail("meta.one_booster")
            target.set(ModComponents.GOD_PACK, true)
            tool.shrink(1)
            return Outcome.Ok(target)
        }
        if (meta.action == "god_pack") return Outcome.Fail("meta.target")
        val kind = kind(target) ?: return Outcome.Fail("meta.target")
        if (kind == "meta") return Outcome.Fail("meta.target")
        val rules = rules()
        val status = CardStatus.of(target)
        if (kind == "pokemon") {
            val card = target.get(ModComponents.CARD)!!
            val info = speciesInfo(card.species) ?: return Outcome.Fail("species_rarity")
            return when (val r = rules.applyMeta(meta, info, PokemonCard(card, status), random)) {
                is Outcome.Fail -> r
                is Outcome.Ok -> {
                    target.set(ModComponents.CARD, r.value.card)
                    setStatus(target, r.value.status)
                    tool.shrink(1)
                    Outcome.Ok(target)
                }
            }
        }
        val custom = if (kind == "trainer") CustomCardKind.TRAINER else CustomCardKind.ITEM
        val data = target.get(custom.component)!!
        if (meta.action == "reroll_effects") {
            // Trainer and item cards have fixed effects: there is nothing to reroll.
            return Outcome.Fail("meta.target")
        }
        return when (val r = rules.applyMetaStatus(meta, kind, data.rarity, status)) {
            is Outcome.Fail -> r
            is Outcome.Ok -> {
                setStatus(target, r.value)
                tool.shrink(1)
                Outcome.Ok(target)
            }
        }
    }

    private fun setStatus(stack: ItemStack, status: CardStatus) {
        if (status == CardStatus.NONE) stack.remove(ModComponents.CARD_STATUS) else stack.set(ModComponents.CARD_STATUS, status)
    }

    /** Applies the binder add-on item [tool] to the binder [target]. */
    fun applyAddon(target: ItemStack, tool: ItemStack): Outcome<ItemStack> {
        if (target.item !is BinderItem) return Outcome.Fail("addon.not_binder")
        val id = tool.get(ModComponents.BINDER_ADDON) ?: return Outcome.Fail("addon.not_binder")
        val addon = CardDataManager.economy.addons[id] ?: return Outcome.Fail("addon.unknown")
        val have = target.getOrDefault(ModComponents.BINDER_ADDONS, emptyList())
        if (id in have) return Outcome.Fail("meta.already")
        addon.minTier?.let { min ->
            val tiers = BinderTiers.all().map { it.id }
            val need = tiers.indexOf(min)
            if (need >= 0 && tiers.indexOf(BinderTiers.of(target).id) < need) return Outcome.Fail("addon.tier", listOf(min))
        }
        target.set(ModComponents.BINDER_ADDONS, have + id)
        tool.shrink(1)
        return Outcome.Ok(target)
    }

    /** Toggles the lock on a card. */
    fun toggleLock(stack: ItemStack): Outcome<Boolean> {
        val kind = kind(stack) ?: return Outcome.Fail("meta.target")
        if (kind == "meta") return Outcome.Fail("meta.target")
        val s = CardStatus.of(stack)
        setStatus(stack, s.copy(locked = !s.locked))
        return Outcome.Ok(!s.locked)
    }

    /** Sneak-use on a card in hand toggles its lock; null when not sneaking (normal use). */
    fun useLock(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack>? {
        if (!player.isShiftKeyDown) return null
        val stack = player.getItemInHand(hand)
        if (kind(stack) == null || kind(stack) == "meta") return null
        if (!level.isClientSide) {
            val r = toggleLock(stack)
            if (r is Outcome.Ok) player.displayClientMessage(message(if (r.value) "locked_on" else "locked_off"), true)
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide)
    }

    /** What a binder's add-ons unlock: Workshop actions, and [BinderAddon.COLLECTION] for the Collection tab. */
    fun unlocks(binder: ItemStack): Set<String> {
        val addons = CardDataManager.economy.addons
        return binder.getOrDefault(ModComponents.BINDER_ADDONS, emptyList()).flatMap { addons[it]?.unlocks ?: emptySet() }.toSet()
    }
}
