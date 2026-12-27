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
                try {
                    reconcile(handler.player)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Card set check failed for {}: {}", handler.player.scoreboardName, e.toString())
                }
            }
        }
    }

    fun store(player: ServerPlayer): SetStore.Player = SetStore.get(player.server).of(player.uuid)

    /** Changes to [player]'s progress, for caches (effect totals). */
    fun version(player: ServerPlayer): Int = store(player).version

    // ---- progress ----------------------------------------------------------------------------------------------------

    fun fill(player: ServerPlayer, set: ResolvedSet): SetFill = fill(store(player), set)

    fun fill(p: SetStore.Player, set: ResolvedSet): SetFill = when (set.def.mode) {
        SetMode.OWNED -> SetFill(
            p.owned[set.id].orEmpty().filterKeys { it in set.slots.indices }.mapValues { (_, r) -> r.ifEmpty { null }?.let(ResourceLocation::tryParse) },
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
        if (SetRegistry.sets.isEmpty()) return pokemon to trainers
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
            val effects = scaled(t.effects, { e -> def?.effects?.firstOrNull { it.effect == e.effect }?.gate ?: data.effects[e.effect]?.setGate }, null)
            if (effects === t.effects) t else t.copy(effects = effects)
        }
        return gatedPokemon to gatedTrainers
    }

    // ---- pockets -----------------------------------------------------------------------------------------------------

    /** The open pockets of [set] (a `slotted` or `locked` set) that [stack] fits, in order. */
    fun openSlotsFor(player: ServerPlayer, set: ResolvedSet, stack: ItemStack): List<Int> {
        if (set.def.mode == SetMode.OWNED) return emptyList()
        val taken = store(player).pockets[set.id].orEmpty().keys
        return fittingSlots(set, stack).filter { it !in taken }
    }

    private fun fittingSlots(set: ResolvedSet, stack: ItemStack): List<Int> {
        stack.get(ModComponents.CARD)?.let { return SetRules.slotsFor(set, it) }
        val custom = customId(stack) ?: return emptyList()
        return set.slots.indices.filter { SetRules.fitsCustom(set.slots[it], custom) }
    }

    private fun customId(stack: ItemStack): ResourceLocation? =
        (stack.get(ModComponents.TRAINER_CARD) ?: stack.get(ModComponents.ITEM_CARD))?.trainer

    /**
     * Puts one of [stack] in a pocket: of [setId] if given, else the first set (in id order) with an open pocket it fits.
     * Returns the set it went into, or null. The caller takes one from the stack.
     */
    fun place(player: ServerPlayer, stack: ItemStack, setId: ResourceLocation? = null): ResourceLocation? {
        if (stack.isEmpty) return null
        val candidates = if (setId != null) listOfNotNull(SetRegistry.get(setId)) else SetRegistry.sets.values.toList()
        for (set in candidates) {
            val slot = openSlotsFor(player, set, stack).firstOrNull() ?: continue
            val p = store(player)
            p.pockets.getOrPut(set.id) { HashMap() }[slot] = stack.copyWithCount(1)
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
        if (set != null) changed(player, set) else SetStore.get(player.server).changed(p)
        return card
    }

    /** Moves every card of [cards] that fits an open pocket of [setId] (or any set) into it; returns how many. */
    fun fillFrom(player: ServerPlayer, cards: MutableList<ItemStack>, setId: ResourceLocation? = null): Int {
        var moved = 0
        val it = cards.iterator()
        while (it.hasNext()) {
            val stack = it.next()
            if (stack.count != 1 || stack.get(ModComponents.CARD_STATUS)?.locked == true) continue
            val set = SetRegistry.get(setId)
            if (set?.def?.mode == SetMode.LOCKED) continue
            if (place(player, stack, setId) != null) {
                it.remove()
                moved++
            }
        }
        return moved
    }

    // ---- owned sets --------------------------------------------------------------------------------------------------

    /** Cards that reached [player] (from CardDex): `owned` sets record the slots they fit, with the best rarity. */
    fun see(player: ServerPlayer, stacks: List<ItemStack>) {
        val owned = SetRegistry.sets.values.filter { it.def.mode == SetMode.OWNED }
        if (owned.isEmpty() || stacks.isEmpty()) return
        val p = store(player)
        val data = CardDataManager.data
        for (set in owned) {
            var grew = false
            val slots = p.owned.getOrPut(set.id) { HashMap() }
            for (stack in stacks) {
                val card = stack.get(ModComponents.CARD)
                for (i in fittingSlots(set, stack)) {
                    val rarity = card?.rarity?.toString() ?: ""
                    val old = slots[i]
                    val better = old == null ||
                        (
                            card != null &&
                                (data.raritiesById[card.rarity]?.order ?: -1) > (ResourceLocation.tryParse(old)?.let { data.raritiesById[it]?.order } ?: -1)
                            )
                    if (better) {
                        slots[i] = rarity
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
        onChanged(player)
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

    private fun give(player: ServerPlayer, reward: dev.pigalot.cobbleboosters.data.SetReward, set: ResolvedSet, level: SetLevel) {
        val ops = player.server.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        for (json in reward.items) {
            ItemStack.CODEC.parse(ops, json).resultOrPartial {
                CobbleBoosters.LOGGER.error("Card set {} level {}: bad reward item {}: {}", set.id, level.id, json, it)
            }.ifPresent { player.giveOrDrop(it) }
        }
        reward.boosters.forEach { (id, n) -> player.giveOrDrop(BoosterPackItem.stack(id, n)) }
        val data = CardDataManager.data
        for (id in reward.cards) {
            val kind = when (id) {
                in data.trainerCards -> CustomCardKind.TRAINER
                in data.itemCards -> CustomCardKind.ITEM
                in CardDataManager.economy.metaCards -> CustomCardKind.META
                else -> null
            }
            val stack = kind?.let { TrainerCardItem.create(id, it) }
            if (stack == null) CobbleBoosters.LOGGER.error("Card set {} level {}: unknown reward card {}", set.id, level.id, id) else player.giveOrDrop(stack)
        }
        if (reward.dust > 0) EconomyService.addDust(player, reward.dust)
        val server = player.server
        for (command in reward.commands) {
            try {
                val source = server.createCommandSourceStack().withPermission(2).withSuppressedOutput()
                server.commands.performPrefixedCommand(source, command.replace("{player}", player.gameProfile.name))
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Card set {} level {}: reward command \"{}\" failed: {}", set.id, level.id, command, e.toString())
            }
        }
    }

    fun setName(def: SetDefinition): Component =
        Component.translatableWithFallback("cobbleboosters.set.${def.id.namespace}.${def.id.path}", def.name ?: def.id.path)

    fun levelName(def: SetDefinition, level: SetLevel): Component =
        Component.translatableWithFallback(
            "cobbleboosters.set_level.${def.id.namespace}.${def.id.path}.${level.id}",
            level.name ?: level.id.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) },
        )

    // ---- data changes ------------------------------------------------------------------------------------------------

    /**
     * After a data change or on joining: a card whose pocket it no longer fits moves to another open pocket of the same
     * set it fits, or goes back to the player. Levels newly reached (a set made easier) give their rewards.
     */
    fun reconcile(player: ServerPlayer) {
        val store = SetStore.get(player.server)
        val p = store.of(player.uuid)
        var touched = false
        for ((setId, pockets) in p.pockets.entries.toList()) {
            val set = SetRegistry.get(setId) ?: continue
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
        if (p.returns.isNotEmpty()) {
            p.returns.forEach { player.giveOrDrop(it) }
            player.sendSystemMessage(Component.translatable("message.cobbleboosters.set_returned", p.returns.size).withStyle(ChatFormatting.YELLOW))
            p.returns.clear()
            touched = true
        }
        if (touched) store.changed(p)
        SetRegistry.sets.values.forEach { checkLevels(player, it, p) }
        onChanged(player)
    }
}
