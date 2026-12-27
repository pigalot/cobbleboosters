package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.pokemon.Pokemon
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetService
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.sign

/**
 * Item card effects per party slot: binder item slot N (worn binder only) applies to the Pokémon in party slot N.
 * Each slot holds one card, so values are just limited by each effect's `cap`. A perk on the card adds its level's effects.
 */
object PartyCardEffects {
    /** Pokémon in a party (Cobblemon's party size); the binder has one item card slot for each. */
    const val PARTY_SIZE = 6

    /** Effects for each party slot (0-5) that has an item card. */
    private val cache = WeakHashMap<ServerPlayer, Pair<Pair<ActiveCardEffects.BinderKey, Int>, Map<Int, Map<ResourceLocation, Double>>>>()

    /**
     * Item card effects of the player's worn binder. Hooks call this on every EXP, EV, friendship and aspect event,
     * so the result is cached until the binder or the data changes.
     */
    fun forPlayer(player: ServerPlayer, data: CardDataSet = CardDataManager.data): Map<Int, Map<ResourceLocation, Double>> {
        val binder = ActiveCardEffects.wornBinder(player) ?: return emptyMap()
        val key = ActiveCardEffects.keyOf(binder)!! to SetService.version(player)
        cache[player]?.let { (k, v) -> if (k == key && data === CardDataManager.data) return v }
        return forBinder(binder, data, player).also { if (data === CardDataManager.data) cache[player] = key to it }
    }

    /** [player]: set-gated effects follow their sets (null: not gated, for display without a player). */
    fun forBinder(binder: ItemStack, data: CardDataSet = CardDataManager.data, player: ServerPlayer? = null): Map<Int, Map<ResourceLocation, Double>> {
        if (!binder.has(ModComponents.BINDER_CONTENTS)) return emptyMap()
        val items = BinderMenu.contents(binder)
        val slots = BinderTiers.of(binder).itemSlots
        val result = mutableMapOf<Int, Map<ResourceLocation, Double>>()
        for (slot in 0 until slots) {
            val raw = CardStatus.effectiveCustom(items[BinderMenu.ITEM_START + slot], ModComponents.ITEM_CARD) ?: continue
            val card = if (player != null) SetService.gateItem(player, raw) else raw
            val effects = linkedMapOf<ResourceLocation, Double>()
            val perks = card.effects.filter { it.effect in data.perks }.groupBy({ it.effect }) { Perks.level(it.value) }
            val plain = card.effects.filter { it.effect !in data.perks }.map { it.effect to it.value }
            for ((id, value) in plain + Perks.expand(Perks.combine(perks, data), data).toList()) {
                val def = data.effects[id] ?: continue
                val sum = (effects[id] ?: 0.0) + value
                effects[id] = def.cap?.let { cap -> if (abs(sum) > cap) cap * sign(sum) else sum } ?: sum
            }
            if (effects.isNotEmpty()) result[slot] = effects
        }
        return result
    }

    /** Party slot (0-5) of [pokemon] in its owner's party, or null. */
    fun partySlot(player: ServerPlayer, pokemon: Pokemon): Int? {
        val party = Cobblemon.storage.getParty(player)
        return (0 until PARTY_SIZE).firstOrNull { party.get(it)?.uuid == pokemon.uuid }
    }

    /** Item card effects on [pokemon] (via its owner's worn binder), or empty. */
    fun forPokemon(pokemon: Pokemon): Map<ResourceLocation, Double> {
        val player = pokemon.getOwnerPlayer() ?: return emptyMap()
        val slot = partySlot(player, pokemon) ?: return emptyMap()
        return forPlayer(player)[slot] ?: emptyMap()
    }

    /** Sum of effects of [type] (optionally filtered) in [effects]. */
    fun sum(effects: Map<ResourceLocation, Double>, type: ResourceLocation, filter: (EffectDefinition) -> Boolean = { true }): Double {
        val defs = CardDataManager.data.effects
        return effects.entries.sumOf { (id, v) -> defs[id]?.takeIf { it.type == type && filter(it) }?.let { v } ?: 0.0 }
    }

    /** `battle` effects as Showdown fields (stat -> value), e.g. {"atk": 0.1, "crit": 1}. */
    fun battleStats(effects: Map<ResourceLocation, Double>): Map<String, Double> {
        val defs = CardDataManager.data.effects
        val out = linkedMapOf<String, Double>()
        for ((id, v) in effects) {
            val def = defs[id]?.takeIf { it.type == EffectTypes.BATTLE } ?: continue
            val stat = def.params.get("stat")?.asString ?: continue
            out.merge(stat, v, Double::plus)
        }
        return out
    }
}
