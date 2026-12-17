package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.CardDropRule
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.Weighted
import net.minecraft.resources.ResourceLocation
import kotlin.math.pow
import kotlin.random.Random

/** Pure drop logic: whether a rule fires and what card it makes. Game wiring is in CardDrops. */
class CardDropRoller(private val data: CardDataSet, private val roller: CardRoller = CardRoller(data)) {

    /** Final chance for [rule]: base x species multipliers x shiny multiplier x (1 + card drop chance bonus), max 1. */
    fun chance(rule: CardDropRule, species: SpeciesInfo, shiny: Boolean, bonus: Double): Double {
        val speciesMultiplier = rule.multipliers.filter { it.selector.test(species) }.fold(1.0) { acc, w -> acc * w.multiplier }
        val shinyMultiplier = if (shiny) rule.shinyMultiplier else 1.0
        return (rule.chance * speciesMultiplier * shinyMultiplier * (1 + bonus)).coerceIn(0.0, 1.0)
    }

    /**
     * The dropped card's rarity: the rule's rarity weights (or the normal weights within its min/max), limited to
     * rarities the species may have. [luck] multiplies each rarity's weight by (1 + luck)^rank, so luck favours rarer.
     */
    fun rarity(rule: CardDropRule, species: SpeciesInfo, luck: Double, random: Random): Rarity? {
        val allowed = roller.allowedRarities(species)
        if (allowed.isEmpty()) return null
        val spec = rule.rarity
        val weights = spec.weights
        val options: List<Pair<Rarity, Double>> = if (weights != null) {
            allowed.mapNotNull { r -> weights[r.id]?.let { r to it.toDouble() } }
        } else {
            val min = spec.min?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
            val max = spec.max?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
            allowed.filter { it.order in min..max && it.weight > 0 }.map { it to it.weight.toDouble() }
        }
        if (options.isEmpty()) return allowed.first()
        // Luck counts rarity ranks (place in the rarity list), not raw `order` numbers, which can have gaps.
        val rank = data.rarities.withIndex().associate { (i, r) -> r.id to i }
        val base = options.minOf { rank.getValue(it.first.id) }
        val boosted = options.map { (r, w) -> r to w * (1 + luck.coerceAtLeast(-0.99)).pow(rank.getValue(r.id) - base) }
        return Weighted.pick(boosted, random) { it.second }?.first ?: boosted.last().first
    }

    /** Rolls [rule] once. Returns the card, or null if the chance roll failed. */
    fun roll(
        rule: CardDropRule,
        species: SpeciesInfo,
        speciesId: ResourceLocation,
        shiny: Boolean,
        bonus: Double,
        luck: Double,
        random: Random,
        form: String? = null,
    ): CardData? {
        if (!rule.selector.test(species)) return null
        if (random.nextDouble() >= chance(rule, species, shiny, bonus)) return null
        val rarity = rarity(rule, species, luck, random) ?: return null
        // The card is of the Pokémon that dropped it: its form if cards come in that form, else the base form.
        return roller.roll(species, speciesId, random, rarity, form, rollForm = false)
    }
}
