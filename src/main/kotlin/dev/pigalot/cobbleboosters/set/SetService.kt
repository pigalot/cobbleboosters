package dev.pigalot.cobbleboosters.set

import com.mojang.serialization.JsonOps
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.SetDefinition
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.SetLevel
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.progress.CardDex
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/**
 * Card sets in play: putting cards in set pockets and taking them out, recording `owned` sets, giving level rewards,
 * and working out set-gated effects. Progress is in [SetStore]; the maths in [SetProgress] and [SetRules].
 */
object SetService {
    /** Called on every progress change (the client sync hooks in here). */
    @Volatile
    var onChanged: (ServerPlayer) -> Unit = {}

    fun register() {
        ServerPlayConnectionEvents.JOIN.register { handler, _, server ->
            server.execute {
                if (handler.player.hasDisconnected()) return@execute
                try {
                    reconcile(handler.player)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Card set check failed for {}: {}", handler.player.scoreboardName, e.toString())
                }
            }
        }
    }

    fun store(player: ServerPlayer): SetStore.Player = SetStore.get(player.server).of(player.uuid)

    /** Changes to [player]'s progress, for caches (effect totals). Doesn't add an entry for a player with none. */
    fun version(player: ServerPlayer): Int = SetStore.get(player.server).peek(player.uuid)?.version ?: 0

    // ---- progress ----------------------------------------------------------------------------------------------------

    fun fill(player: ServerPlayer, set: ResolvedSet): SetFill = SetStore.get(player.server).peek(player.uuid)?.let { fill(it, set) } ?: SetFill.EMPTY

    fun fill(p: SetStore.Player, set: ResolvedSet): SetFill = when (set.def.mode) {
        SetMode.OWNED -> SetFill(
            p.owned[set.id].orEmpty().mapNotNull { (key, r) -> set.indexOfKey[key]?.let { it to r.ifEmpty { null }?.let(ResourceLocation::tryParse) } }.toMap(),
        )
        else -> SetFill(
            p.pockets[set.id].orEmpty().filterKeys { it in set.slots.indices }.mapValues { (_, s) -> s.get(ModComponents.CARD)?.rarity },
        )
    }

    /** The multiplier [gate] gives an effect for [player]; [cardSet] is the card's own mark (for `"own"` gates). */
    fun multiplier(player: ServerPlayer, gate: SetGate, cardSet: ResourceLocation?): Double {
        val set = SetRegistry.get(gate.set ?: cardSet) ?: return 0.0
        return SetProgress.multiplier(gate, set, fill(player, set), CardDataManager.data)
    }

    /**
     * The binder's cards with set-gated effects scaled by [player]'s progress (an effect at 0 is left off). Pokémon cards
     * use the effect file's `set`; trainer cards their entry's `set`, else the effect file's.
     */
    fun gate(player: ServerPlayer, pokemon: List<CardData>, trainers: List<TrainerCardData>): Pair<List<CardData>, List<TrainerCardData>> {
        val data = CardDataManager.data
        fun scaled(effects: List<CardEffect>, gateOf: (CardEffect) -> SetGate?, cardSet: ResourceLocation?): List<CardEffect> {
            if (effects.none { gateOf(it) != null }) return effects
            return effects.mapNotNull { e ->
                val gate = gateOf(e) ?: return@mapNotNull e
                // A perk keeps its level: it is on or off.
                val m = multiplier(player, gate, cardSet)
                when {
                    m <= 0 -> null
                    e.isPerk -> e
                    else -> CardEffect(e.effect, e.value * m)
                }
            }
        }
        val gatedPokemon = pokemon.map { c ->
            val effects = scaled(c.effects, { data.effects[it.effect]?.setGate }, c.set)
            if (effects === c.effects) c else c.copy(effects = effects)
        }
        val gatedTrainers = trainers.map { t ->
            val def = data.trainerCards[t.trainer]

            // The card's entries are in the card's order; the first entry of the effect if the order doesn't match.
            fun gateOf(i: Int, e: CardEffect): SetGate? {
                val entry = def?.effects?.getOrNull(i)?.takeIf { it.effect == e.effect } ?: def?.effects?.firstOrNull { it.effect == e.effect }
                return entry?.gate ?: data.effects[e.effect]?.setGate
            }
            val indexed = t.effects.withIndex().associate { (i, e) -> e to gateOf(i, e) }
            val effects = scaled(t.effects, { indexed[it] }, null)
            if (effects === t.effects) t else t.copy(effects = effects)
        }
        return gatedPokemon to gatedTrainers
    }

    /** An item card with its set-gated effects scaled by [player]'s progress, as [gate] does for trainer cards. */
    fun gateItem(player: ServerPlayer, card: TrainerCardData): TrainerCardData {
        val data = CardDataManager.data
        val def = data.itemCards[card.trainer]
        val gates = card.effects.withIndex().associate { (i, e) ->
            val entry = def?.effects?.getOrNull(i)?.takeIf { it.effect == e.effect } ?: def?.effects?.firstOrNull { it.effect == e.effect }
            e to (entry?.gate ?: data.effects[e.effect]?.setGate)
        }
        if (gates.values.all { it == null }) return card
        val effects = card.effects.mapNotNull { e ->
            val gate = gates[e] ?: return@mapNotNull e
            val m = multiplier(player, gate, null)
            when {
                m <= 0 -> null
                e.isPerk -> e
                else -> CardEffect(e.effect, e.value * m)
            }
        }
        return card.copy(effects = effects)
    }

    // ---- pockets -----------------------------------------------------------------------------------------------------

    /** The open pockets of [set] (none for `owned` sets). */
    fun openSlots(player: ServerPlayer, set: ResolvedSet): List<Int> {
        if (set.def.mode == SetMode.OWNED) return emptyList()
        val taken = SetStore.get(player.server).peek(player.uuid)?.pockets?.get(set.id).orEmpty().keys
        return set.slots.indices.filter { it !in taken }
    }

    /** Puts one of [stack] in pocket [slot] of [set] if it is open and the card fits it (as [place]). */
    fun placeAt(player: ServerPlayer, stack: ItemStack, set: ResolvedSet, slot: Int): Boolean {
        if (stack.isEmpty || stack.get(ModComponents.CARD_STATUS)?.locked == true || set.def.mode == SetMode.OWNED) return false
        val p = store(player)
        if (p.pockets[set.id]?.containsKey(slot) == true || slot !in fittingSlots(set, stack)) return false
        p.pockets.getOrPut(set.id) { HashMap() }[slot] = stack.copyWithCount(1)
        stack.shrink(1)
        changed(player, set)
        return true
    }

    /** A card's rarity order (-1 for a hand-made card, which no card beats). */
    fun orderOf(stack: ItemStack): Int = order(stack)

    /** The rarity order past which a card adds nothing to [set]'s score: its `max_rarity`, else the top rarity. */
    fun scoreCap(set: ResolvedSet): Int {
        val data = CardDataManager.data
        return (set.def.maxRarity?.let { data.raritiesById[it] } ?: data.rarities.maxByOrNull { it.order })?.order ?: Int.MAX_VALUE
    }

    private fun order(stack: ItemStack): Int = stack.get(ModComponents.CARD)?.rarity?.let { CardDataManager.data.raritiesById[it]?.order } ?: -1

    /** Whether [stack] is a better card than [old] for a pocket: a higher rarity. */
    fun better(stack: ItemStack, old: ItemStack): Boolean = stack.get(ModComponents.CARD) != null && order(stack) > order(old)

    /**
     * The filled pockets of [set] that [stack] fits and would be better in, the weakest card first. Workbench-locked
     * cards and `owned` sets: none.
     */
    fun upgradableSlotsFor(player: ServerPlayer, set: ResolvedSet, stack: ItemStack): List<Int> {
        if (stack.isEmpty || stack.get(ModComponents.CARD_STATUS)?.locked == true || set.def.mode == SetMode.OWNED) return emptyList()
        val pockets = store(player).pockets[set.id] ?: return emptyList()
        return fittingSlots(set, stack).filter { i -> pockets[i]?.let { better(stack, it) } == true }.sortedBy { order(pockets.getValue(it)) }
    }

    /**
     * Puts one of [stack] in the filled pocket [slot] of [set] in place of a weaker card ([better]). The old card is
     * returned (`replaced: give_back`), or dusted and [ItemStack.EMPTY] returned (`dust`). Null if it doesn't fit or
     * isn't better.
     */
    fun upgradeAt(player: ServerPlayer, stack: ItemStack, set: ResolvedSet, slot: Int): ItemStack? {
        if (slot !in upgradableSlotsFor(player, set, stack)) return null
        val pockets = store(player).pockets.getValue(set.id)
        val old = pockets.getValue(slot)
        pockets[slot] = stack.copyWithCount(1)
        stack.shrink(1)
        // A card worth no dust is given back rather than lost.
        val back = if (set.def.replacedCard == dev.pigalot.cobbleboosters.data.ReplacedCard.DUST && EconomyService.dustValue(old) > 0) {
            val name = old.hoverName
            val gained = EconomyService.dust(player, listOf(old))
            player.displayClientMessage(Component.translatable("message.cobbleboosters.set_replaced_dust", name, gained), true)
            if (old.isEmpty) ItemStack.EMPTY else old
        } else {
            old
        }
        changed(player, set)
        return back
    }

    /** The open pockets of [set] (a `slotted` or `locked` set) that [stack] fits, in order. */
    fun openSlotsFor(player: ServerPlayer, set: ResolvedSet, stack: ItemStack): List<Int> {
        if (set.def.mode == SetMode.OWNED) return emptyList()
        val taken = store(player).pockets[set.id].orEmpty().keys
        return fittingSlots(set, stack).filter { it !in taken }
    }

    fun fittingSlots(set: ResolvedSet, stack: ItemStack): List<Int> {
        stack.get(ModComponents.CARD)?.let { return SetRules.slotsFor(set, it) }
        val custom = customId(stack) ?: return emptyList()
        return set.slots.indices.filter { SetRules.fitsCustom(set.slots[it], custom) }
    }

    private fun customId(stack: ItemStack): ResourceLocation? =
        (stack.get(ModComponents.TRAINER_CARD) ?: stack.get(ModComponents.ITEM_CARD))?.trainer

    /**
     * Puts one of [stack] in a pocket and takes it from [stack]: of [setId] if given, else the first set (in id order,
     * `locked` sets left out: a card only goes in one of those on purpose) with an open pocket it fits. Returns the set
     * it went into, or null. Locked cards (Workbench lock) don't go in. Level rewards are given straight after, so
     * callers move items before calling this, not around it.
     */
    fun place(player: ServerPlayer, stack: ItemStack, setId: ResourceLocation? = null): ResourceLocation? {
        if (stack.isEmpty || stack.get(ModComponents.CARD_STATUS)?.locked == true) return null
        val candidates = if (setId != null) listOfNotNull(SetRegistry.get(setId)) else SetRegistry.sets.values.filter { it.def.mode != SetMode.LOCKED }
        for (set in candidates) {
            val slot = openSlotsFor(player, set, stack).firstOrNull() ?: continue
            val p = store(player)
            p.pockets.getOrPut(set.id) { HashMap() }[slot] = stack.copyWithCount(1)
            stack.shrink(1)
            changed(player, set)
            return set.id
        }
        return null
    }

    /** Takes the card out of [slot] of [setId] (not from `locked` sets). Returns it, or null. */
    fun take(player: ServerPlayer, setId: ResourceLocation, slot: Int): ItemStack? {
        val set = SetRegistry.get(setId)
        // A set that left the data: its cards can still be taken out (they aren't counting for anything).
        if (set != null && set.def.mode == SetMode.LOCKED) return null
        val p = store(player)
        val pockets = p.pockets[setId] ?: return null
        val card = pockets.remove(slot) ?: return null
        if (pockets.isEmpty()) p.pockets.remove(setId)
        if (set != null) {
            changed(player, set)
        } else {
            SetStore.get(player.server).changed(p)
            notify(player)
        }
        return card
    }

    /** [take], and the card goes to [player]'s inventory (or drops at their feet). */
    fun takeTo(player: ServerPlayer, setId: ResourceLocation, slot: Int): Boolean {
        val card = take(player, setId, slot) ?: return false
        player.giveOrDrop(card)
        return true
    }

    /**
     * Moves cards of [cards] into open pockets they fit, of [setId] or of any set but `locked` ones ([place]); the
     * stacks shrink and empty ones are removed from the list. Returns how many cards went in.
     */
    fun fillFrom(player: ServerPlayer, cards: MutableList<ItemStack>, setId: ResourceLocation? = null): Int {
        var moved = 0
        batch(player) {
            for (stack in cards) {
                while (!stack.isEmpty && place(player, stack, setId) != null) moved++
            }
        }
        cards.removeIf { it.isEmpty }
        return moved
    }

    // ---- owned sets --------------------------------------------------------------------------------------------------

    /** Cards that reached [player] (from CardDex): `owned` sets record the slots they fit, with the best rarity. */
    fun see(player: ServerPlayer, stacks: List<ItemStack>) {
        if (stacks.isEmpty()) return
        val owned = SetRegistry.owned
        if (owned.isEmpty()) return
        batch(player) { seeAll(player, stacks, owned) }
    }

    private fun seeAll(player: ServerPlayer, stacks: List<ItemStack>, owned: List<ResolvedSet>) {
        val p = store(player)
        val data = CardDataManager.data
        for (set in owned) {
            var grew = false
            val slots = p.owned.getOrPut(set.id) { HashMap() }
            for (stack in stacks) {
                val card = stack.get(ModComponents.CARD)
                for (i in fittingSlots(set, stack)) {
                    val rarity = card?.rarity?.toString() ?: ""
                    val key = set.keys[i]
                    val old = slots[key]
                    val better = old == null ||
                        (
                            card != null &&
                                (data.raritiesById[card.rarity]?.order ?: -1) > (ResourceLocation.tryParse(old)?.let { data.raritiesById[it]?.order } ?: -1)
                            )
                    if (better) {
                        slots[key] = rarity
                        grew = true
                    }
                }
            }
            if (slots.isEmpty()) p.owned.remove(set.id)
            if (grew) changed(player, set)
        }
    }

    // ---- levels and rewards ------------------------------------------------------------------------------------------

    private fun changed(player: ServerPlayer, set: ResolvedSet) {
        val store = SetStore.get(player.server)
        val p = store.of(player.uuid)
        store.changed(p)
        checkLevels(player, set, p)
        notify(player)
    }

    /** Players inside [batch], and those of them with a change to send when it ends. */
    private val batching = HashSet<java.util.UUID>()
    private val pending = HashSet<java.util.UUID>()

    private fun notify(player: ServerPlayer) {
        if (player.uuid in batching) pending += player.uuid else flush(player)
    }

    /**
     * Clears [player]'s progress in [setId] (every set when null): cards in its pockets go back to them (locked ones
     * too), and owned slots and reached levels are forgotten, so level rewards can be given again. Statistics don't go
     * down. An `owned` set refills at once from the cards the player has. Works for sets no longer in the data too.
     * Returns the number of cards given back.
     */
    fun reset(player: ServerPlayer, setId: ResourceLocation?): Int {
        val store = SetStore.get(player.server)
        val p = store.of(player.uuid)
        val ids = setId?.let { listOf(it) } ?: (p.pockets.keys + p.owned.keys + p.claimed.keys).distinct()
        var cards = 0
        // Through the return queue, so a failure part way loses nothing (the rest go back on joining).
        for (id in ids) {
            p.pockets.remove(id)?.values?.filter { !it.isEmpty }?.let {
                cards += it.size
                p.returns += it
            }
            p.owned.remove(id)
            p.claimed.remove(id)
        }
        store.changed(p)
        batch(player) {
            pending += player.uuid
            while (p.returns.isNotEmpty()) {
                player.giveOrDrop(p.returns.removeAt(0))
                store.setDirty()
            }
            // Owned sets fill again at once from the cards the player still has (and give their rewards again).
            CardDex.seeForSets(player)
            SetRegistry.sets.values.forEach { checkLevels(player, it, p) }
        }
        return cards
    }

    /** After a change: statistics, the `set_level` advancement trigger, then [onChanged] (the client). */
    private fun flush(player: ServerPlayer) {
        try {
            progressEvents(player)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card set progress events for {} failed", player.gameProfile.name, e)
        }
        try {
            onChanged(player)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card set update for {} failed", player.gameProfile.name, e)
        }
    }

    /** Every level [player] has reached in sets that still exist, as (set, level id). */
    /** What [complete] did: slots filled, and the slots it couldn't make a card for. */
    data class Completed(val filled: Int, val skipped: List<Int>)

    /**
     * Fills every open slot of [set] for [player] with a new card that fits it (for support tickets): the slot's lowest
     * rarity that can have its form, or a rolled one; marked with the set. `owned` sets record them as had (for this set
     * only); nothing is given to the player. Level rewards follow as usual.
     */
    fun complete(player: ServerPlayer, set: ResolvedSet): Completed = batch(player) {
        val data = CardDataManager.data
        val p = store(player)
        val owned = set.def.mode == SetMode.OWNED
        val open = if (owned) {
            val had = p.owned[set.id].orEmpty().keys
            set.slots.indices.filter { set.keys[it] !in had }
        } else {
            openSlots(player, set)
        }
        var filled = 0
        val skipped = mutableListOf<Int>()
        for (i in open) {
            val stack = make(set.slots[i], set, data)
            val done = when {
                stack == null -> false
                owned -> {
                    seeAll(player, listOf(stack), listOf(set))
                    set.keys[i] in p.owned[set.id].orEmpty()
                }
                else -> placeAt(player, stack, set, i)
            }
            if (done) filled++ else skipped += i
        }
        Completed(filled, skipped)
    }

    /** A new card for [slot] that fits it, or null if none can be made. */
    private fun make(slot: dev.pigalot.cobbleboosters.data.SetSlotSpec, set: ResolvedSet, data: dev.pigalot.cobbleboosters.data.CardDataSet): ItemStack? {
        slot.card?.let { id ->
            val kind = CustomCardKind.entries.firstOrNull { id in it.definitions() } ?: return null
            return TrainerCardItem.create(id, kind)
        }
        val species = slot.species?.let { com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByIdentifier(it) } ?: return null
        val info = dev.pigalot.cobbleboosters.card.PokemonCardItem.speciesInfo(species)
        val anyForm = slot.form == "any"
        // The slot's rarities, lowest first; for a set form without rarities, every rarity (the form may start higher).
        val rarities: List<dev.pigalot.cobbleboosters.data.Rarity?> = slot.rarities?.mapNotNull { data.raritiesById[it] }?.sortedBy { it.order }
            ?: if (anyForm || slot.form == null) listOf(null) else data.rarities.sortedBy { it.order }
        for (rarity in rarities) {
            // Rolled for the slot's form, so the effects are that form's.
            val card = CardDataManager.roller.roll(
                info,
                species.resourceIdentifier,
                kotlin.random.Random.Default,
                rarity,
                form = if (anyForm) null else slot.form,
                rollForm = anyForm,
                set = set.id,
            ) ?: continue
            if (SetRules.fits(set, slot, card)) return dev.pigalot.cobbleboosters.economy.CardFinishes.pokemonStack(card, kotlin.random.Random.Default)
        }
        return null
    }

    fun reachedLevels(player: ServerPlayer): List<Pair<ResourceLocation, String>> {
        val p = SetStore.get(player.server).peek(player.uuid) ?: return emptyList()
        return p.claimed.flatMap { (id, levels) ->
            val set = SetRegistry.get(id) ?: return@flatMap emptyList()
            levels.filter { l -> set.def.levels.any { it.id == l } }.map { id to it }
        }
    }

    private fun progressEvents(player: ServerPlayer) {
        val levels = reachedLevels(player)
        ModStats.set(player, ModStats.SET_LEVELS, levels.size)
        val p = SetStore.get(player.server).peek(player.uuid)
        if (p != null) {
            val now = SetRegistry.sets.values.filter { it.size > 0 && it.id !in p.completed && fill(p, it).count >= it.size }
            if (now.isNotEmpty()) {
                p.completed += now.map { it.id }
                SetStore.get(player.server).setDirty()
            }
            ModStats.set(player, ModStats.SETS_COMPLETED, p.completed.count { SetRegistry.get(it) != null })
        }
        CardDex.TRIGGER.setLevels(player, levels)
    }

    /** Runs [block] (many cards at once) telling the client once at the end, not once per card. */
    fun <T> batch(player: ServerPlayer, block: () -> T): T {
        if (!batching.add(player.uuid)) return block()
        try {
            return block()
        } finally {
            batching -= player.uuid
            if (pending.remove(player.uuid)) flush(player)
        }
    }

    /** Gives the reward of every level of [set] [player] reaches for the first time. */
    fun checkLevels(player: ServerPlayer, set: ResolvedSet, p: SetStore.Player = store(player)) {
        val fill = fill(p, set)
        val claimed = p.claimed.getOrPut(set.id) { mutableSetOf() }
        for (level in set.def.levels) {
            if (level.id in claimed || !SetProgress.reached(set, level, fill)) continue
            claimed += level.id
            SetStore.get(player.server).setDirty()
            player.sendSystemMessage(
                Component.translatable("message.cobbleboosters.set_level", setName(set.def), levelName(set.def, level)).withStyle(ChatFormatting.GOLD),
            )
            level.reward?.let { give(player, it, set, level) }
            onLevel(player, set, level)
        }
        if (claimed.isEmpty()) p.claimed.remove(set.id)
    }

    /** Called when a player reaches a level (advancement trigger and stats hook in here). */
    @Volatile
    var onLevel: (ServerPlayer, ResolvedSet, SetLevel) -> Unit = { _, _, _ -> }

    /** A player name that is safe to put in a command (offline-mode servers allow names such as `@a`). */
    private val SAFE_NAME = Regex("[A-Za-z0-9_]{1,16}")

    /**
     * Gives a level's reward. The level is already claimed (so a crash can't give it twice); each part is given on its
     * own, so one bad part (logged) doesn't stop the rest.
     */
    private fun give(player: ServerPlayer, reward: dev.pigalot.cobbleboosters.data.SetReward, set: ResolvedSet, level: SetLevel) {
        fun part(what: Any, block: () -> Unit) = try {
            block()
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card set {} level {}: reward {} failed: {}", set.id, level.id, what, e.toString())
        }
        val ops = player.server.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        for (json in reward.items) {
            part(json) {
                val r = ItemStack.CODEC.parse(ops, json)
                r.error().ifPresent { CobbleBoosters.LOGGER.error("Card set {} level {}: bad reward item {}: {}", set.id, level.id, json, it.message()) }
                r.result().ifPresent { player.giveOrDrop(it) }
            }
        }
        reward.boosters.forEach { (id, n) -> part(id) { player.giveOrDrop(BoosterPackItem.stack(id, n)) } }
        val data = CardDataManager.data
        for (id in reward.cards) {
            val kind = when (id) {
                in data.trainerCards -> CustomCardKind.TRAINER
                in data.itemCards -> CustomCardKind.ITEM
                in CardDataManager.economy.metaCards -> CustomCardKind.META
                else -> null
            }
            part(id) {
                val stack = kind?.let { TrainerCardItem.create(id, it) }
                if (stack ==
                    null
                ) {
                    CobbleBoosters.LOGGER.error("Card set {} level {}: unknown reward card {}", set.id, level.id, id)
                } else {
                    player.giveOrDrop(stack)
                }
            }
        }
        if (reward.dust > 0) part("dust") { EconomyService.addDust(player, reward.dust) }
        val server = player.server
        val name = player.gameProfile.name
        for (command in reward.commands) {
            part(command) {
                if ("{player}" in command && !SAFE_NAME.matches(name)) {
                    CobbleBoosters.LOGGER.error(
                        "Card set {} level {}: command \"{}\" not run: the name {} isn't safe in a command; use @s",
                        set.id,
                        level.id,
                        command,
                        name
                    )
                    return@part
                }
                // Run as the player (so @s is them, at their position), with permission level 2.
                val source = server.createCommandSourceStack().withEntity(player).withPosition(player.position()).withRotation(player.rotationVector)
                    .withLevel(player.serverLevel()).withPermission(2).withSuppressedOutput()
                server.commands.performPrefixedCommand(source, command.replace("{player}", name))
            }
        }
    }

    fun setName(def: SetDefinition): Component =
        Component.translatableWithFallback("cobbleboosters.set.${def.id.namespace}.${def.id.path}", def.name ?: def.id.path)

    /**
     * A level's name: its `name` (translatable per set), or for a level without one, translated by level id
     * (`cobbleboosters.set_level.<level>`, so `half` and `complete` read right in every language).
     */
    fun levelName(def: SetDefinition, level: SetLevel): Component {
        val perSet = "cobbleboosters.set_level.${def.id.namespace}.${def.id.path}.${level.id}"
        if (level.name != null) return Component.translatableWithFallback(perSet, level.name)
        // The per-set key first; without it the fallback "%s" shows the name translated by level id.
        val byId = Component.translatableWithFallback(
            "cobbleboosters.set_level.${level.id}",
            level.id.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) },
        )
        return Component.translatableWithFallback(perSet, "%s", byId)
    }

    // ---- data changes ------------------------------------------------------------------------------------------------

    /**
     * After a data change or on joining: a card whose pocket it no longer fits moves to another open pocket of the same
     * set it fits, or goes back to the player. Levels newly reached (a set made easier) give their rewards.
     */
    fun reconcile(player: ServerPlayer) {
        // The client hears about it however this ends (a bad set shouldn't leave its effects showing as off).
        // The pending mark makes the batch flush once at its end, even if reconciling fails.
        batch(player) {
            pending += player.uuid
            reconcileNow(player)
        }
    }

    private fun reconcileNow(player: ServerPlayer) {
        val store = SetStore.get(player.server)
        val p = store.of(player.uuid)
        var touched = false
        for ((setId, pockets) in p.pockets.entries.toList()) {
            val set = SetRegistry.get(setId) ?: continue
            // A set that became `owned` has no pockets: its cards count as seen, and go back.
            if (set.def.mode == SetMode.OWNED) {
                see(player, pockets.values.toList())
                p.returns += pockets.values
                p.pockets.remove(setId)
                touched = true
                continue
            }
            val wrong = pockets.filter { (i, s) -> i !in fittingSlots(set, s) }
            if (wrong.isEmpty()) continue
            touched = true
            wrong.keys.forEach(pockets::remove)
            for (stack in wrong.values) {
                val slot = fittingSlots(set, stack).firstOrNull { it !in pockets }
                if (slot != null) pockets[slot] = stack else p.returns += stack
            }
            if (pockets.isEmpty()) p.pockets.remove(setId)
        }
        if (p.returns.isNotEmpty() && !player.hasDisconnected()) {
            val n = p.returns.size
            // One at a time, so a failure part way leaves the rest saved for next time.
            while (p.returns.isNotEmpty()) player.giveOrDrop(p.returns.removeAt(0))
            player.sendSystemMessage(Component.translatable("message.cobbleboosters.set_returned", n).withStyle(ChatFormatting.YELLOW))
            touched = true
        }
        if (touched) store.changed(p)
        // New `owned` sets or slots fill from what the player has now.
        dev.pigalot.cobbleboosters.progress.CardDex.seeForSets(player)
        SetRegistry.sets.values.forEach { checkLevels(player, it, p) }
    }
}
