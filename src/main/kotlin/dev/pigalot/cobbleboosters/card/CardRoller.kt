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

    /** Pool entries this species can roll at [rarity] (with that rarity's value range). */
    fun candidates(species: SpeciesInfo, rarity: ResourceLocation): List<Pair<PoolEntry, ClosedFloatingPointRange<Double>>> =
        data.pools.filter { it.selector.test(species) }
            .flatMap { it.entries }
            .mapNotNull { e -> e.ranges[rarity]?.let { e to it } }

    /** Picks up to `effect_rolls` different effects, weighted, each with a value in its range. */
    fun rollEffects(species: SpeciesInfo, rarity: Rarity, random: Random): List<CardEffect> {
        val pool = candidates(species, rarity.id).toMutableList()
        val result = mutableListOf<CardEffect>()
        repeat(rarity.effectRolls) {
            val (entry, range) = weighted(pool, random) { it.first.weight } ?: return result
            val raw = range.start + random.nextDouble() * (range.endInclusive - range.start)
            result += CardEffect(entry.effect, round(raw))
            pool.removeAll { it.first.effect == entry.effect }
        }
        return result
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
