package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.PoolEntry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import net.minecraft.resources.ResourceLocation
import kotlin.math.roundToLong
import kotlin.random.Random

/** Rolls rarity and effects for a species against a loaded [CardDataSet]. Pure logic, no game state. */
class CardRoller(private val data: CardDataSet) {

    /** Rarities this species may have, after species rules (min/max) are applied, lowest first. */
    fun allowedRarities(species: SpeciesInfo): List<Rarity> {
        val matching = data.rules.filter { it.selector.test(species) }
        val min = matching.mapNotNull { r -> r.minRarity?.let { data.raritiesById[it]?.order } }.maxOrNull()
        val max = matching.mapNotNull { r -> r.maxRarity?.let { data.raritiesById[it]?.order } }.minOrNull()
        return data.rarities.filter { (min == null || it.order >= min) && (max == null || it.order <= max) }
    }

    fun rollRarity(species: SpeciesInfo, random: Random): Rarity? {
        val allowed = allowedRarities(species)
        return weighted(allowed.filter { it.weight > 0 }, random) { it.weight } ?: allowed.firstOrNull()
    }

    /** Pool entries this species can roll at [rarity] (with that rarity's value range); [foil] = foil-only entries. */
    fun candidates(species: SpeciesInfo, rarity: ResourceLocation, foil: Boolean = false): List<Pair<PoolEntry, ClosedFloatingPointRange<Double>>> =
        data.pools.filter { it.selector.test(species) }
            .flatMap { it.entries }
            .filter { it.foilOnly == foil }
            .mapNotNull { e -> e.ranges[rarity]?.let { e to it } }

    /** Foil effects for a card that gets a foil finish: [count] different foil-only effects, avoiding [existing]. */
    fun rollFoilEffects(species: SpeciesInfo, rarity: Rarity, count: Int, random: Random, existing: Set<ResourceLocation> = emptySet()): List<CardEffect> =
        pick(candidates(species, rarity.id, foil = true).filter { it.first.effect !in existing }.toMutableList(), count, random)

    /** Picks up to `effect_rolls` different effects, weighted, each with a value in its range. */
    fun rollEffects(species: SpeciesInfo, rarity: Rarity, random: Random): List<CardEffect> =
        pick(candidates(species, rarity.id).toMutableList(), rarity.effectRolls, random)

    private fun pick(pool: MutableList<Pair<PoolEntry, ClosedFloatingPointRange<Double>>>, count: Int, random: Random): List<CardEffect> {
        val result = mutableListOf<CardEffect>()
        repeat(count) {
            val (entry, range) = weighted(pool, random) { it.first.weight } ?: return result
            val raw = range.start + random.nextDouble() * (range.endInclusive - range.start)
            result += CardEffect(entry.effect, round(raw))
            pool.removeAll { it.first.effect == entry.effect }
        }
        return result
    }

    /**
     * [effects] moved from rarity [from] to [to]: each value keeps its place within its range (a value at the top of
     * the old range lands at the top of the new one). Effects without a range at [to] keep their value. Then extra
     * effects are rolled until the card has [to]'s `effect_rolls`.
     */
    fun rescale(species: SpeciesInfo, effects: List<CardEffect>, from: Rarity, to: Rarity, random: Random): List<CardEffect> {
        val pool = data.pools.filter { it.selector.test(species) }.flatMap { it.entries }.filter { !it.foilOnly }
        val moved = effects.map { e ->
            val entry = pool.firstOrNull { it.effect == e.effect }
            val a = entry?.ranges?.get(from.id)
            val b = entry?.ranges?.get(to.id)
            if (a == null || b == null) {
                e
            } else {
                val t = if (a.endInclusive - a.start <= 0) 1.0 else ((e.value - a.start) / (a.endInclusive - a.start)).coerceIn(0.0, 1.0)
                CardEffect(e.effect, round(b.start + t * (b.endInclusive - b.start)))
            }
        }
        val missing = to.effectRolls - moved.size
        if (missing <= 0) return moved
        val have = moved.map { it.effect }.toSet()
        return moved + pick(candidates(species, to.id).filter { it.first.effect !in have }.toMutableList(), missing, random)
    }

    /** The same effects with new values rolled in their ranges for [rarity] ([foil]: foil-only ranges). */
    fun rerollValues(species: SpeciesInfo, effects: List<CardEffect>, rarity: ResourceLocation, random: Random, foil: Boolean = false): List<CardEffect> {
        val ranges = candidates(species, rarity, foil).associate { it.first.effect to it.second }
        return effects.map { e ->
            val r = ranges[e.effect] ?: return@map e
            CardEffect(e.effect, round(r.start + random.nextDouble() * (r.endInclusive - r.start)))
        }
    }

    /** Rolls a full card. [rarity] forces a rarity (still must exist); null rolls one. */
    fun roll(species: SpeciesInfo, speciesId: ResourceLocation, random: Random, rarity: Rarity? = null): CardData? {
        val r = rarity ?: rollRarity(species, random) ?: return null
        return CardData(speciesId, r.id, rollEffects(species, r, random))
    }

    private fun round(v: Double) = (v * 10_000).roundToLong() / 10_000.0

    private fun <T> weighted(items: List<T>, random: Random, weight: (T) -> Int): T? {
        val total = items.sumOf { maxOf(0, weight(it)) }
        if (total <= 0) return null
        var pick = random.nextInt(total)
        for (item in items) {
            pick -= maxOf(0, weight(item))
            if (pick < 0) return item
        }
        return null
    }
}
