package dev.pigalot.cobbleboosters.booster

import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.BoosterDefinition
import dev.pigalot.cobbleboosters.data.BoosterSlot
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.GodPack
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.RaritySpec
import dev.pigalot.cobbleboosters.data.SetSlotSpec
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.Weighted
import dev.pigalot.cobbleboosters.set.SetRules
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
    /** Meta card definitions for `"kind": "meta"` slots (from the economy data, `EconomyData.metaTrainerCards`). */
    private val metaCards: Map<ResourceLocation, TrainerCardDefinition> = emptyMap(),
    /** A set's slots already worked out (SetRegistry); null: worked out from the species given to [open]. */
    private val resolvedSlots: (ResourceLocation) -> List<SetSlotSpec>? = { null },
) {

    fun pool(booster: BoosterDefinition, species: List<SpeciesEntry>) = species.filter { booster.selector.test(it.info) }

    /** Species shown on the default pack art: the configured cover, else a stable pick from the pack's species. */
    fun cover(booster: BoosterDefinition, species: List<SpeciesEntry>): ResourceLocation? =
        booster.cover ?: pool(booster, species).sortedBy { it.dex }.let { p ->
            if (p.isEmpty()) null else p[abs(booster.id.hashCode()) % p.size].id
        }

    /** Opens [booster]; with [godPack], every Pokémon card's rarity comes from it instead of its slot. */
    fun open(booster: BoosterDefinition, species: List<SpeciesEntry>, random: Random, godPack: GodPack? = null): List<PulledCard> {
        val pool = pool(booster, species)
        if (data.rarities.isEmpty()) return emptyList()
        val allowed = pool.associate { it.id to roller.allowedRarities(it.info).map { r -> r.id }.toSet() }
        val weight = pool.associate { e ->
            e.id to booster.weights.filter { it.selector.test(e.info) }.fold(1.0) { acc, w -> acc * w.multiplier }
        }
        val used = mutableSetOf<ResourceLocation>()
        val usedTrainers = mutableSetOf<ResourceLocation>()
        // A set booster pulls its Pokémon from the set's slots (that the booster's species selector allows).
        val byId = pool.associateBy { it.id }
        val setSlots = booster.set?.let { id -> resolvedSlots(id) ?: data.sets[id]?.resolve(species) }?.let { slots ->
            slots.withIndex().filter { (_, s) ->
                s.species != null && s.species in byId
            }.map { (i, s) -> SetPick(i, s, byId.getValue(s.species!!)) }
        }
        val usedSetSlots = mutableSetOf<Int>()
        val cards = mutableListOf<PulledCard>()

        for (slot in booster.slots) {
            repeat(slot.count) {
                if (slot.chance < 1.0 && random.nextDouble() >= slot.chance) return@repeat
                if (slot.kind != BoosterSlot.Kind.POKEMON) {
                    val defs = when (slot.kind) {
                        BoosterSlot.Kind.ITEM -> data.itemCards
                        BoosterSlot.Kind.META -> metaCards
                        else -> data.trainerCards
                    }
                    pickTrainer(slot, defs, booster.duplicates, usedTrainers, random)?.let { def ->
                        val rolled = TrainerCardData.of(def)
                        cards += when (slot.kind) {
                            BoosterSlot.Kind.ITEM -> PulledCard.Item(rolled)
                            BoosterSlot.Kind.META -> PulledCard.Meta(rolled)
                            else -> PulledCard.Trainer(rolled)
                        }
                        usedTrainers += def.id
                    }
                    return@repeat
                }
                // A god pack whose rarities a datapack removed still gets the top rarity.
                val rarity = if (godPack != null) pickRarity(godPack.rarity, random) ?: topRarity() else pickRarity(slot.rarity, random)
                if (setSlots != null) {
                    pullFromSet(booster, setSlots, rarity, allowed, weight, usedSetSlots, random)?.let { cards += PulledCard.Pokemon(it) }
                    return@repeat
                }
                if (pool.isEmpty()) return@repeat
                var candidates = if (booster.duplicates) pool else pool.filter { it.id !in used }
                if (candidates.isEmpty()) candidates = pool // pack bigger than its species list: allow repeats
                var forced = rarity
                if (rarity != null) {
                    val fitting = candidates.filter { rarity.id in allowed.getValue(it.id) }
                    if (fitting.isNotEmpty()) {
                        candidates = fitting
                    } else if (godPack != null) {
                        // No species here can be that rarity: a god pack card takes the best rarity one of them can be.
                        forced = candidates.flatMap { allowed.getValue(it.id) }.mapNotNull { data.raritiesById[it] }.maxByOrNull { it.order }
                        forced?.let { best -> candidates = candidates.filter { best.id in allowed.getValue(it.id) } }
                    } else {
                        forced = null // no species can be that rarity: it rolls its own
                    }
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

    private class SetPick(val index: Int, val slot: SetSlotSpec, val entry: SpeciesEntry)

    /**
     * One card from a set booster: a slot of the set that takes [rarity] (and whose species can be that rarity), picked
     * by the booster's species weights; if none does, any slot, at its rarity nearest to [rarity]. Marked with the set.
     */
    private fun pullFromSet(
        booster: BoosterDefinition,
        slots: List<SetPick>,
        rarity: Rarity?,
        allowed: Map<ResourceLocation, Set<ResourceLocation>>,
        weight: Map<ResourceLocation, Double>,
        used: MutableSet<Int>,
        random: Random,
    ): CardData? {
        val maxRarity = booster.set?.let { data.sets[it]?.maxRarity }
        // Only slots that some rarity both the slot and its species allow can be pulled.
        val possible = slots.filter { SetRules.slotRarity(it.slot, null, data, allowed.getValue(it.entry.id), maxRarity) != null }
        if (possible.isEmpty()) return null
        var candidates = if (booster.duplicates) possible else possible.filter { it.index !in used }
        if (candidates.isEmpty()) candidates = possible
        if (rarity != null) {
            val fitting = candidates.filter { p -> SetRules.slotRarity(p.slot, rarity.id, data, allowed.getValue(p.entry.id), maxRarity) == rarity.id }
            if (fitting.isNotEmpty()) candidates = fitting
        }
        // A slot for a form the roller won't give at that rarity is tried no more than a few times.
        repeat(3) {
            val pick = weighted(candidates, random) { weight.getValue(it.entry.id) } ?: return null
            val r = SetRules.slotRarity(pick.slot, rarity?.id, data, allowed.getValue(pick.entry.id), maxRarity)?.let { data.raritiesById[it] }
            val anyForm = pick.slot.form == "any"
            val card = roller.roll(
                pick.entry.info,
                pick.entry.id,
                random,
                r,
                form = pick.slot.form.takeUnless {
                    anyForm
                },
                rollForm = anyForm,
                set = booster.set
            )
            if (card != null && (anyForm || card.form == pick.slot.form)) {
                used += pick.index
                return card
            }
            candidates = (candidates - pick).ifEmpty { return card?.copy(set = null) }
        }
        return null
    }

    /** A trainer card for a trainer slot: from the slot's list (or all), within its rarity limits, by weight. */
    private fun pickTrainer(
        slot: BoosterSlot,
        defs: Map<ResourceLocation, TrainerCardDefinition>,
        duplicates: Boolean,
        used: Set<ResourceLocation>,
        random: Random,
    ): TrainerCardDefinition? {
        val listed = slot.cards
        var candidates = defs.values.filter { t -> (listed == null || t.id in listed) && t.weight > 0 }
        val spec = slot.rarity
        spec.weights?.let { w -> candidates = candidates.filter { it.rarity in w.keys } }
        val min = spec.min?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        val max = spec.max?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        candidates = candidates.filter { (data.raritiesById[it.rarity]?.order ?: 0) in min..max }
        if (!duplicates) candidates.filter { it.id !in used }.takeIf { it.isNotEmpty() }?.let { candidates = it }
        return weighted(candidates, random) { it.weight.toDouble() }
    }

    /** The highest rarity cards can roll. */
    private fun topRarity(): Rarity? = data.rarities.filter { it.weight > 0 }.maxByOrNull { it.order }

    /** null = let the species roll its own rarity. */
    private fun pickRarity(spec: RaritySpec, random: Random): Rarity? = spec.pick(data, random)

    private fun <T> weighted(items: List<T>, random: Random, weight: (T) -> Double): T? = Weighted.pick(items, random, weight)
}
