package dev.pigalot.cobbleboosters.set

import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SetDefinition
import dev.pigalot.cobbleboosters.data.SetSlotSpec
import net.minecraft.resources.ResourceLocation
import kotlin.random.Random

/** A set with its slots worked out (fill included), in order: slot `i` is card number `i + 1`. */
data class ResolvedSet(val def: SetDefinition, val slots: List<SetSlotSpec>) {
    val id: ResourceLocation get() = def.id
    val size: Int get() = slots.size
}

/** Pure set logic: which cards fit which slots, and drop marks. No game state, unit tested. */
object SetRules {
    /** Whether [card] can go in [slot] of [set] (species, form, rarity, and the set's mark when `marked_only`). */
    fun fits(set: ResolvedSet, slot: SetSlotSpec, card: CardData): Boolean {
        if (slot.species == null || slot.species != card.species) return false
        if (set.def.markedOnly && card.set != set.id) return false
        if (slot.form != "any" && slot.form != card.form) return false
        return slot.rarities == null || card.rarity in slot.rarities
    }

    /** Whether a trainer or item card with id [cardId] fits [slot] (hand-made card slots don't need a mark). */
    fun fitsCustom(slot: SetSlotSpec, cardId: ResourceLocation): Boolean = slot.card != null && slot.card == cardId

    /** The slots of [set] that [card] fits, in order. */
    fun slotsFor(set: ResolvedSet, card: CardData): List<Int> = set.slots.indices.filter { fits(set, set.slots[it], card) }

    /** The card number printed on a marked card: its first fitting slot, 1-based, or null. */
    fun number(set: ResolvedSet, card: CardData): Int? = set.slots.indices.firstOrNull { i ->
        val s = set.slots[i]
        s.species == card.species && (s.form == "any" || s.form == card.form) && (s.rarities == null || card.rarity in s.rarities)
    }?.plus(1)

    /**
     * The set a card that dropped in [dimension] is marked with: of the sets whose `drop_mark` covers the dimension and
     * that have a slot for the card's species, form and rarity, one picked by weight; then its chance. Null: no mark.
     */
    fun dropMark(sets: Collection<ResolvedSet>, card: CardData, dimension: ResourceLocation, random: Random): ResourceLocation? {
        val options = sets.filter { s ->
            val mark = s.def.dropMark ?: return@filter false
            if (!mark.dimensions.test(dimension) || mark.weight <= 0) return@filter false
            val marked = card.copy(set = s.id)
            s.slots.any { it.species == card.species && fits(s, it, marked) }
        }
        if (options.isEmpty()) return null
        val total = options.sumOf { it.def.dropMark!!.weight }
        var r = random.nextDouble() * total
        val picked = options.firstOrNull {
            r -= it.def.dropMark!!.weight
            r < 0
        } ?: options.last()
        return picked.id.takeIf { random.nextDouble() < picked.def.dropMark!!.chance }
    }

    /**
     * The rarity a set slot gets in a set booster: [rolled] if the slot takes it, else the slot's rarity nearest to it
     * (a slot without rarities takes any). [data] gives the rarity order.
     */
    fun slotRarity(
        slot: SetSlotSpec,
        rolled: ResourceLocation?,
        data: CardDataSet,
        speciesAllows: Set<ResourceLocation>? = null,
        maxRarity: ResourceLocation? = null,
    ): ResourceLocation? {
        val max = maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        // What the slot takes (any: every rarity up to the set's max_rarity), and what the species may be.
        val options = (slot.rarities ?: data.rarities.filter { it.order <= max }.map { it.id }.toSet())
            .filter { speciesAllows == null || it in speciesAllows }
        if (rolled != null && rolled in options) return rolled
        if (rolled == null && slot.rarities == null && speciesAllows == null) return null
        val order = rolled?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
        return options.mapNotNull { data.raritiesById[it] }.minByOrNull { kotlin.math.abs(it.order.toLong() - order) }?.id
    }
}
