package dev.pigalot.cobbleboosters.booster

import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.BoosterDefinition
import dev.pigalot.cobbleboosters.data.BoosterSlot
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.random.Random

/** A species that can appear in boosters. */
data class SpeciesEntry(val id: ResourceLocation, val dex: Int, val info: SpeciesInfo)

/** A card pulled from a booster. */
sealed interface PulledCard {
    data class Pokemon(val card: CardData) : PulledCard
    data class Trainer(val card: TrainerCardData) : PulledCard
    data class Item(val card: TrainerCardData) : PulledCard
    data class Meta(val card: TrainerCardData) : PulledCard
}

fun List<PulledCard>.pokemonCards() = filterIsInstance<PulledCard.Pokemon>().map { it.card }
fun List<PulledCard>.trainerCards() = filterIsInstance<PulledCard.Trainer>().map { it.card }

/** Rolls the cards in a booster. Pure logic: species come in as [SpeciesEntry]s so it can be unit tested. */
class BoosterOpener(
    private val data: CardDataSet,
    private val roller: CardRoller = CardRoller(data),
    /** Meta card definitions for `"kind": "meta"` slots (from the economy data). */
    private val metaCards: Map<ResourceLocation, TrainerCardDefinition> = emptyMap(),
) {

    fun pool(booster: BoosterDefinition, species: List<SpeciesEntry>) = species.filter { booster.selector.test(it.info) }

    /** Species shown on the default pack art: the configured cover, else a stable pick from the pack's species. */
    fun cover(booster: BoosterDefinition, species: List<SpeciesEntry>): ResourceLocation? =
        booster.cover ?: pool(booster, species).sortedBy { it.dex }.let { p ->
            if (p.isEmpty()) null else p[abs(booster.id.hashCode()) % p.size].id
        }

    fun open(booster: BoosterDefinition, species: List<SpeciesEntry>, random: Random): List<PulledCard> {
        val pool = pool(booster, species)
        if (data.rarities.isEmpty()) return emptyList()
        val allowed = pool.associate { it.id to roller.allowedRarities(it.info).map { r -> r.id }.toSet() }
        val weight = pool.associate { e ->
            e.id to booster.weights.filter { it.selector.test(e.info) }.fold(1.0) { acc, w -> acc * w.multiplier }
        }
        val used = mutableSetOf<ResourceLocation>()
        val usedTrainers = mutableSetOf<ResourceLocation>()
        val cards = mutableListOf<PulledCard>()

        for (slot in booster.slots) {
            repeat(slot.count) {
                if (slot.chance < 1.0 && random.nextDouble() >= slot.chance) return@repeat
                if (slot.trainer || slot.itemCard || slot.metaCard) {
                    val defs = when {
                        slot.itemCard -> data.itemCards
                        slot.metaCard -> metaCards
                        else -> data.trainerCards
                    }
                    pickTrainer(slot, defs, booster.duplicates, usedTrainers, random)?.let { def ->
                        val rolled = TrainerCardData.roll(def, random)
                        cards += when {
                            slot.itemCard -> PulledCard.Item(rolled)
                            slot.metaCard -> PulledCard.Meta(rolled)
                            else -> PulledCard.Trainer(rolled)
                        }
                        usedTrainers += def.id
                    }
                    return@repeat
                }
                if (pool.isEmpty()) return@repeat
                val rarity = pickRarity(slot, random)
                var candidates = if (booster.duplicates) pool else pool.filter { it.id !in used }
                if (candidates.isEmpty()) candidates = pool // pack bigger than its species list: allow repeats
                var forced = rarity
                if (rarity != null) {
                    val fitting = candidates.filter { rarity.id in allowed.getValue(it.id) }
                    if (fitting.isNotEmpty()) candidates = fitting else forced = null // no species can be that rarity
                }
                val entry = weighted(candidates, random) { weight.getValue(it.id) } ?: return@repeat
                roller.roll(entry.info, entry.id, random, forced)?.let {
                    cards += PulledCard.Pokemon(it)
                    used += entry.id
                }
            }
        }
        return cards
    }

    /** A trainer card for a trainer slot: from the slot's list (or all), within its rarity limits, by weight. */
    private fun pickTrainer(
        slot: BoosterSlot,
        defs: Map<ResourceLocation, TrainerCardDefinition>,
        duplicates: Boolean,
        used: Set<ResourceLocation>,
        random: Random,
    ): TrainerCardDefinition? {
        var candidates = defs.values.filter { t ->
            (slot.trainerCards == null || t.id in slot.trainerCards) && t.weight > 0
        }
        slot.rarityWeights?.let { w -> candidates = candidates.filter { it.rarity in w.keys } }
        val min = slot.minRarity?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        val max = slot.maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        candidates = candidates.filter { (data.raritiesById[it.rarity]?.order ?: 0) in min..max }
        if (!duplicates) candidates.filter { it.id !in used }.takeIf { it.isNotEmpty() }?.let { candidates = it }
        return weighted(candidates, random) { it.weight.toDouble() }
    }

    /** null = let the species roll its own rarity. */
    private fun pickRarity(slot: BoosterSlot, random: Random): Rarity? {
        slot.rarityWeights?.let { weights ->
            val options = weights.mapNotNull { (id, w) -> data.raritiesById[id]?.let { it to w.toDouble() } }
            return weighted(options, random) { it.second }?.first
        }
        if (slot.minRarity == null && slot.maxRarity == null) return null
        val min = slot.minRarity?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        val max = slot.maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        val options = data.rarities.filter { it.order in min..max && it.weight > 0 }
        return weighted(options, random) { it.weight.toDouble() }
    }

    private fun <T> weighted(items: List<T>, random: Random, weight: (T) -> Double): T? {
        val total = items.sumOf { maxOf(0.0, weight(it)) }
        if (total <= 0) return null
        var pick = random.nextDouble() * total
        for (item in items) {
            pick -= maxOf(0.0, weight(item))
            if (pick < 0) return item
        }
        return items.lastOrNull { weight(it) > 0 }
    }
}
