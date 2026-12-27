package dev.pigalot.cobbleboosters.economy

import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.random.Random

/** Result of an economy action: a value, or the lang key (suffix) of why it failed. */
sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Fail(val reason: String, val args: List<Any> = emptyList()) : Outcome<Nothing>
}

/** A Pokémon card with its finish, as the rules see it. */
data class PokemonCard(val card: CardData, val status: CardStatus = CardStatus.NONE)

/**
 * The economy's maths, with no game state so it can be unit tested. [EconomyService] does the item and wallet work
 * around it. Card kinds are "pokemon", "trainer", "item" and "meta".
 */
class EconomyRules(val economy: EconomyData, val data: CardDataSet, val roller: CardRoller = CardRoller(data)) {

    private val ordered get() = data.rarities.sortedBy { it.order }

    /** Dust for one card: rarity value x kind multiplier x (1 + grade bonus x grade) x foil and shiny multipliers. */
    fun dustValue(kind: String, rarity: ResourceLocation, status: CardStatus): Int = economy.dustValue(kind, rarity, status)

    /** The rarity [steps] above [id] in rarity order, or null past the top. */
    fun nextRarity(id: ResourceLocation, steps: Int = 1): Rarity? {
        val list = ordered
        val i = list.indexOfFirst { it.id == id }
        return if (i < 0) null else list.getOrNull(i + steps)
    }

    fun rarityOrder(id: ResourceLocation?) = id?.let { data.raritiesById[it]?.order }

    /** True if [species] can be [rarity] (species min/max rarity rules). */
    fun allows(species: SpeciesInfo, rarity: ResourceLocation) = roller.allowedRarities(species).any { it.id == rarity }

    /**
     * Whether a card marked with [set] would still fit one of its slots at [rarity] (so merging or upgrading doesn't
     * leave a marked card that no slot takes). True for unmarked cards and for cards that already fit none.
     */
    fun setTakes(
        info: SpeciesInfo,
        species: ResourceLocation,
        form: String?,
        set: ResourceLocation?,
        from: ResourceLocation,
        rarity: ResourceLocation
    ): Boolean {
        val def = set?.let { data.sets[it] } ?: return true

        // Same as the resolved set: listed species get only their listed slots; `fill` adds base-form slots for the rest.
        fun fitsAt(r: ResourceLocation): Boolean {
            val listed = def.slots.filter { it.species == species }
            if (listed.isNotEmpty()) return listed.any { (it.form == "any" || it.form == form) && (it.rarities == null || r in it.rarities) }
            val fill = def.fill ?: return false
            return form == null && fill.test(info) && (def.fillRarities == null || r in def.fillRarities)
        }
        return !fitsAt(from) || fitsAt(rarity)
    }

    // ---- merge -----------------------------------------------------------------------------------------------------

    /**
     * How strong an effect is for its rarity: its value over the data value there (1 for an ordinary card), so a perk's
     * level and percent and flat values compare fairly. Effects without a data value fall back to their size.
     */
    private fun strength(e: CardEffect, rarity: Rarity): Double {
        val base = data.effectValue(e.effect, rarity.id)?.takeIf { it != 0.0 } ?: return if (e.effect in data.perks) 1.0 else abs(e.value)
        return abs(e.value / base)
    }

    /**
     * Merges copies of one species and rarity into one card of the next rarity. [cards] must be exactly the step's
     * `count`; locked cards can't be merged. Effects follow `merge.keep`: `best_effects` (the strongest copy's,
     * moved to the new rarity's ranges), `reroll` (new effects) or `combine` (the best value of every effect any
     * copy has, as many as the new rarity rolls).
     */
    fun merge(species: SpeciesInfo, cards: List<PokemonCard>, random: Random): Outcome<CardData> {
        if (!economy.mergeEnabled) return Outcome.Fail("disabled")
        if (cards.isEmpty()) return Outcome.Fail("merge.empty")
        val first = cards.first().card
        if (cards.any {
                it.card.species != first.species || it.card.rarity != first.rarity || it.card.form != first.form
            }
        ) {
            return Outcome.Fail("merge.mismatch")
        }
        if (cards.any { it.status.locked }) return Outcome.Fail("locked")
        val step = economy.mergeSteps[first.rarity] ?: return Outcome.Fail("merge.no_step")
        if (cards.size != step.count) return Outcome.Fail("merge.count", listOf(step.count))
        val from = data.raritiesById[first.rarity] ?: return Outcome.Fail("merge.no_step")
        val to = nextRarity(first.rarity) ?: return Outcome.Fail("max_rarity")
        if (!allows(species, to.id)) return Outcome.Fail("species_rarity")
        val form = first.form
        // The merged card keeps a set mark all its copies share.
        val set = cards.map { it.card.set }.distinct().singleOrNull()
        if (!setTakes(species, first.species, form, set, first.rarity, to.id)) return Outcome.Fail("set_rarity")
        val pools = species.withForm(form)
        val effects = when (economy.mergeKeep) {
            MergeKeep.REROLL -> roller.rollEffects(pools, to, random, set)
            MergeKeep.COMBINE -> {
                // Guaranteed effects come back in rescale; they don't take one of the kept places.
                val fixed = roller.guaranteedIds(pools, from.id, set) + roller.guaranteedIds(pools, to.id, set)
                val best = cards.flatMap { it.card.effects }.filter { it.effect !in fixed }.groupBy { it.effect }
                    .map { (_, list) -> list.maxBy { strength(it, from) } }
                    .sortedByDescending { strength(it, from) }
                    .take(maxOf(to.effectRolls, from.effectRolls))
                roller.rescale(pools, best, from, to, random, set)
            }
            MergeKeep.BEST_EFFECTS -> {
                val strongest = cards.maxBy { c -> c.card.effects.sumOf { strength(it, from) } }
                roller.rescale(pools, strongest.card.effects, from, to, random, set)
            }
        }
        return Outcome.Ok(CardData(first.species, to.id, effects, form, set))
    }

    // ---- trade-up --------------------------------------------------------------------------------------------------

    /** How many cards of [rarity] a trade-up takes (null = that rarity can't be traded up). */
    fun tradeUpCount(rarity: ResourceLocation): Int? = if (economy.tradeUpEnabled) economy.tradeUpSteps[rarity] else null

    /** One random card of the next rarity for [rarity] cards: a species from [species] that can be that rarity. */
    fun tradeUp(rarity: ResourceLocation, species: List<SpeciesEntry>, random: Random): Outcome<CardData> {
        if (!economy.tradeUpEnabled) return Outcome.Fail("disabled")
        val to = nextRarity(rarity) ?: return Outcome.Fail("max_rarity")
        val pool = species.filter { allows(it.info, to.id) }
        if (pool.isEmpty()) return Outcome.Fail("species_rarity")
        val pick = pool[random.nextInt(pool.size)]
        return roller.roll(pick.info, pick.id, random, to)?.let { Outcome.Ok(it) } ?: Outcome.Fail("species_rarity")
    }

    // ---- crafting ---------------------------------------------------------------------------------------------------

    /** True when the next random craft is a pity craft (counter reached `pity.after`). */
    fun isPity(pity: Int) = economy.pityAfter > 0 && economy.pityMinRarity != null && pity + 1 >= economy.pityAfter

    /** A random card from [species]. A pity craft is at least `pity.min_rarity`. */
    fun craftRandom(species: List<SpeciesEntry>, pity: Int, random: Random): Outcome<CardData> {
        if (!economy.craftRandomEnabled) return Outcome.Fail("disabled")
        if (species.isEmpty()) return Outcome.Fail("species_rarity")
        if (!isPity(pity)) {
            val pick = species[random.nextInt(species.size)]
            return roller.roll(pick.info, pick.id, random)?.let { Outcome.Ok(it) } ?: Outcome.Fail("species_rarity")
        }
        val min = rarityOrder(economy.pityMinRarity) ?: Int.MIN_VALUE
        val good = data.rarities.filter { it.order >= min && it.weight > 0 }
        val pool = species.filter { s -> roller.allowedRarities(s.info).any { it in good } }
        if (pool.isEmpty()) return Outcome.Fail("species_rarity")
        val pick = pool[random.nextInt(pool.size)]
        val options = roller.allowedRarities(pick.info).filter { it in good }
        val total = options.sumOf { it.weight }
        var r = random.nextInt(total)
        val rarity = options.first {
            r -= it.weight
            r < 0
        }
        return roller.roll(pick.info, pick.id, random, rarity)?.let { Outcome.Ok(it) } ?: Outcome.Fail("species_rarity")
    }

    /** The pity counter after a craft that gave [rarity]: reset by a card at or above `pity.min_rarity`. */
    fun pityAfter(pity: Int, rarity: ResourceLocation): Int {
        val min = rarityOrder(economy.pityMinRarity) ?: return 0
        return if ((rarityOrder(rarity) ?: Int.MIN_VALUE) >= min) 0 else pity + 1
    }

    /** Cost of a Pokédex craft at [rarity] (null = not offered). */
    fun pokedexCost(rarity: ResourceLocation): Int? = if (economy.craftPokedexEnabled) economy.craftPokedexCost[rarity] else null

    fun craftPokedex(species: SpeciesInfo, id: ResourceLocation, rarity: ResourceLocation, random: Random): Outcome<CardData> {
        if (pokedexCost(rarity) == null) return Outcome.Fail("disabled")
        val r = data.raritiesById[rarity] ?: return Outcome.Fail("species_rarity")
        if (!allows(species, rarity)) return Outcome.Fail("species_rarity")
        return roller.roll(species, id, random, r)?.let { Outcome.Ok(it) } ?: Outcome.Fail("species_rarity")
    }

    // ---- grading ----------------------------------------------------------------------------------------------------

    /** A grade 1-10 picked by `grading.odds` (weights); uniform when no odds are set. */
    fun rollGrade(random: Random): Int {
        val odds = economy.gradingOdds.filterValues { it > 0 }
        if (odds.isEmpty()) return 1 + random.nextInt(10)
        var r = random.nextInt(odds.values.sum())
        for ((grade, w) in odds.toSortedMap()) {
            r -= w
            if (r < 0) return grade
        }
        return odds.keys.max()
    }

    /** Grades an ungraded card. */
    fun grade(status: CardStatus, random: Random): Outcome<CardStatus> {
        if (!economy.gradingEnabled) return Outcome.Fail("disabled")
        if (status.grade > 0) return Outcome.Fail("grade.already")
        return Outcome.Ok(status.copy(grade = rollGrade(random)))
    }

    /** The upgrade from the card's current grade (null = no upgrade from there). */
    fun gradeUpgrade(status: CardStatus): GradeUpgrade? =
        if (!economy.gradingEnabled || status.grade !in 1 until CardStatus.MAX_GRADE) null else economy.gradeUpgrades[status.grade]

    /** Tries to raise the grade by one; on a failed roll the grade stays (the cost is still paid). */
    fun upgradeGrade(status: CardStatus, random: Random): Outcome<CardStatus> {
        if (status.grade == 0) return Outcome.Fail("grade.ungraded")
        val up = gradeUpgrade(status) ?: return Outcome.Fail("grade.max")
        return Outcome.Ok(if (random.nextDouble() < up.success) status.copy(grade = status.grade + 1) else status)
    }

    // ---- meta cards -------------------------------------------------------------------------------------------------

    /** Why [meta] can't be used on a card of [kind]/[rarity]/[status], or null if it can. */
    fun metaProblem(meta: MetaCardDefinition, kind: String, rarity: ResourceLocation, status: CardStatus): Outcome.Fail? {
        if (kind !in meta.targets) return Outcome.Fail("meta.target")
        val order = rarityOrder(rarity) ?: return Outcome.Fail("meta.target")
        rarityOrder(meta.minRarity)?.let { if (order < it) return Outcome.Fail("meta.too_low") }
        rarityOrder(meta.maxRarity)?.let { if (order > it) return Outcome.Fail("meta.too_high") }
        if (meta.requiresFoil && !status.isFoil) return Outcome.Fail("meta.needs_foil")
        if (meta.requiresGrade && status.grade == 0) return Outcome.Fail("grade.ungraded")
        if (status.locked && meta.action == "reroll_effects") return Outcome.Fail("locked")
        return when (meta.action) {
            "foil" -> if (status.foil == meta.foil.toString()) Outcome.Fail("meta.already") else null
            "make_shiny" -> if (status.shiny) Outcome.Fail("meta.already") else null
            "grade_up" -> if (status.grade == 0) {
                Outcome.Fail("grade.ungraded")
            } else if (status.grade >= CardStatus.MAX_GRADE) {
                Outcome.Fail("grade.max")
            } else {
                null
            }
            "rarity_up" -> if (kind != "pokemon") Outcome.Fail("meta.target") else null
            else -> null
        }
    }

    /**
     * Uses [meta] on a Pokémon card. Rarity up moves the effects to the new rarity (and may not pass the meta card's
     * `max_rarity` or the species' own limits); a foil keeps existing foil effects when the card was already foil.
     */
    fun applyMeta(meta: MetaCardDefinition, species: SpeciesInfo, card: PokemonCard, random: Random): Outcome<PokemonCard> {
        metaProblem(meta, "pokemon", card.card.rarity, card.status)?.let { return it }
        val c = card.card
        val s = card.status
        return when (meta.action) {
            "rarity_up" -> {
                val from = data.raritiesById[c.rarity] ?: return Outcome.Fail("meta.target")
                // +steps, stopping at the top rarity and at the meta card's max_rarity.
                var to = ordered.let { list -> list[minOf(list.indexOf(from) + meta.steps.coerceAtLeast(1), list.size - 1)] }
                rarityOrder(meta.maxRarity)?.let { max -> if (to.order > max) to = data.raritiesById.getValue(meta.maxRarity!!) }
                if (to.order <= from.order) return Outcome.Fail("meta.too_high")
                if (!allows(species, to.id)) return Outcome.Fail("species_rarity")
                if (!setTakes(species, c.species, c.form, c.set, c.rarity, to.id)) return Outcome.Fail("set_rarity")
                Outcome.Ok(PokemonCard(c.copy(rarity = to.id, effects = roller.rescale(species.withForm(c.form), c.effects, from, to, random, c.set)), s))
            }
            "foil" -> {
                val type = economy.foils[meta.foil] ?: return Outcome.Fail("meta.target")
                val rarity = data.raritiesById[c.rarity] ?: return Outcome.Fail("meta.target")
                val extra = if (s.isFoil && s.foilEffects.isNotEmpty()) {
                    s.foilEffects
                } else {
                    roller.rollFoilEffects(species.withForm(c.form), rarity, type.foilEffects, random, c.effects.map { it.effect }.toSet(), c.set)
                }
                Outcome.Ok(PokemonCard(c, s.copy(foil = type.id.toString(), foilEffects = extra)))
            }
            "grade_up" -> Outcome.Ok(PokemonCard(c, s.copy(grade = (s.grade + meta.steps.coerceAtLeast(1)).coerceAtMost(CardStatus.MAX_GRADE))))
            "make_shiny" -> Outcome.Ok(PokemonCard(c, s.copy(shiny = true)))
            "reroll_effects" -> {
                val rarity = data.raritiesById[c.rarity] ?: return Outcome.Fail("meta.target")
                val foil = if (s.isFoil) {
                    roller.rollFoilEffects(
                        species.withForm(c.form),
                        rarity,
                        s.foilEffects.size,
                        random,
                        emptySet(),
                        c.set
                    )
                } else {
                    s.foilEffects
                }
                Outcome.Ok(PokemonCard(c.copy(effects = roller.rollEffects(species.withForm(c.form), rarity, random, c.set)), s.copy(foilEffects = foil)))
            }
            else -> Outcome.Fail("meta.target")
        }
    }

    /** Uses [meta] on a trainer/item card's status (grade, foil, shiny); rerolls are done by the caller. */
    fun applyMetaStatus(meta: MetaCardDefinition, kind: String, rarity: ResourceLocation, status: CardStatus): Outcome<CardStatus> {
        metaProblem(meta, kind, rarity, status)?.let { return it }
        return when (meta.action) {
            "foil" -> Outcome.Ok(status.copy(foil = meta.foil.toString()))
            "grade_up" -> Outcome.Ok(status.copy(grade = (status.grade + meta.steps.coerceAtLeast(1)).coerceAtMost(CardStatus.MAX_GRADE)))
            "make_shiny" -> Outcome.Ok(status.copy(shiny = true))
            else -> Outcome.Fail("meta.target")
        }
    }

    // ---- auto-dust --------------------------------------------------------------------------------------------------

    /**
     * Whether an incoming card should be dusted instead of stored: auto-dust only takes plain cards (not locked, foil,
     * shiny or graded) when the section already holds `keep` copies of that species at the same rarity or better.
     */
    fun autoDust(incoming: PokemonCard, section: List<CardData>): Boolean {
        if (!economy.autoDustAllowed) return false
        val s = incoming.status
        if (s.locked || s.isFoil || s.shiny || s.grade > 0) return false
        val order = rarityOrder(incoming.card.rarity) ?: return false
        // A form card (Alolan, Mega) is its own thing: only copies of that form count.
        val better = section.count {
            it.species == incoming.card.species && it.form == incoming.card.form && (rarityOrder(it.rarity) ?: Int.MIN_VALUE) >= order
        }
        return better >= economy.autoDustKeep
    }

    companion object {
        /** Effects of [effects] as one value per effect id (for comparisons in tests). */
        fun byId(effects: List<CardEffect>) = effects.associate { it.effect to it.value }
    }
}
