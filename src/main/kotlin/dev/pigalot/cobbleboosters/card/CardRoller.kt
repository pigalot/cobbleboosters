package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.PoolEntry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.Weighted
import net.minecraft.resources.ResourceLocation
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Rolls rarity, form and effects for a species against a loaded [CardDataSet]. Pure logic, no game state. [formGroups]
 * gives the card form groups (they come with the economy data).
 */
class CardRoller(private val data: CardDataSet, private val formGroups: () -> List<CardFormGroup> = { emptyList() }) {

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

    /** Rolls a full card. [rarity] forces a rarity (still must exist); null rolls one. */
    /**
     * A new card. Its form is rolled from the form groups, unless [rollForm] is false: then it is [form] (a card
     * dropped by a Pokémon keeps that Pokémon's form). Effects come from the form's types.
     */
    fun roll(
        species: SpeciesInfo,
        speciesId: ResourceLocation,
        random: Random,
        rarity: Rarity? = null,
        form: String? = null,
        rollForm: Boolean = true,
    ): CardData? {
        val r = rarity ?: rollRarity(species, random) ?: return null
        val f = if (rollForm) rollForm(species, r, random) else form?.takeIf { it in species.forms && allowedAt(it, r) }
        return CardData(speciesId, r.id, rollEffects(species.withForm(f), r, random), f)
    }

    /**
     * Whether a card of [rarity] can be of [form]: within its group's rarity bounds, so a Common card dropped by a
     * Mega or Gigantamax Pokémon is of the base form (a form in no group is always allowed).
     */
    private fun allowedAt(form: String, rarity: Rarity): Boolean {
        val group = formGroups().firstOrNull { form in it.forms } ?: return true
        val min = group.minRarity?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        val max = group.maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        return rarity.order in min..max
    }

    /** A form for a card of [rarity]: the first group (in order) that has forms of [species] at that rarity and wins its chance roll. */
    fun rollForm(species: SpeciesInfo, rarity: Rarity, random: Random): String? {
        if (species.forms.isEmpty()) return null
        for (group in formGroups()) {
            val min = group.minRarity?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
            val max = group.maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
            if (rarity.order !in min..max) continue
            val options = species.forms.keys.filter { it in group.forms }
            if (options.isEmpty()) continue
            if (random.nextDouble() < group.chance) return options[random.nextInt(options.size)]
        }
        return null
    }

    // Same precision as fixed values (EffectDefinition.valueAt), so a rolled legacy value never shows extra digits.
    private fun round(v: Double) = (v * 1_000_000).roundToLong() / 1_000_000.0

    private fun <T> weighted(items: List<T>, random: Random, weight: (T) -> Int): T? = Weighted.pickInt(items, random, weight)
}
