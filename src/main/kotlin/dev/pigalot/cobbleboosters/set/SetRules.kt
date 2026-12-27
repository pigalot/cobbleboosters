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

    /** Each slot's key (see [SetRules.slotKeys]), and the slot of each key. */
    val keys: List<String> by lazy { SetRules.slotKeys(slots) }
    val indexOfKey: Map<String, Int> by lazy { keys.withIndex().associate { (i, k) -> k to i } }

    /** Slot indices by species, for quick lookups. */
    val bySpecies: Map<ResourceLocation, List<Int>> by lazy { slots.indices.filter { slots[it].species != null }.groupBy { slots[it].species!! } }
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
    fun slotsFor(set: ResolvedSet, card: CardData): List<Int> = set.bySpecies[card.species].orEmpty().filter { fits(set, set.slots[it], card) }

    /**
     * A key for each slot that stays the same when slots are added or moved: what the slot takes (species, form and
     * rarities, or the card), with `#2`, `#3` on repeats. `owned` progress is saved by these keys.
     */
    fun slotKeys(slots: List<SetSlotSpec>): List<String> {
        val seen = HashMap<String, Int>()
        return slots.map { s ->
            val base =
                s.card?.let { "card:$it" } ?: "${s.species}|${s.form.orEmpty()}|${s.rarities?.map { it.toString() }?.sorted()?.joinToString(",").orEmpty()}"
            val n = seen.merge(base, 1, Int::plus)!!
            if (n == 1) base else "$base#$n"
        }
    }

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
     * The rarities a set slot can have in a set booster: what the slot takes (any: every rarity), no higher than the
     * set's [maxRarity], and that the species may be ([speciesAllows], null: any).
     */
    fun slotOptions(slot: SetSlotSpec, data: CardDataSet, speciesAllows: Set<ResourceLocation>?, maxRarity: ResourceLocation?): List<ResourceLocation> {
        val max = maxRarity?.let { data.raritiesById[it]?.order } ?: Int.MAX_VALUE
        val takes = slot.rarities ?: data.rarities.map { it.id }.toSet()
        return data.rarities.filter { it.id in takes && it.order <= max && (speciesAllows == null || it.id in speciesAllows) }.map { it.id }
    }

    /**
     * The rarity a set slot gets in a set booster: [rolled] if it is one of the slot's [slotOptions]; else the nearest
     * option below it, or above if there is none below. With nothing rolled, one of the options by rarity weight
     * (options all of weight 0: the lowest). Null if the slot has no options.
     */
    fun slotRarity(
        slot: SetSlotSpec,
        rolled: ResourceLocation?,
        data: CardDataSet,
        speciesAllows: Set<ResourceLocation>? = null,
        maxRarity: ResourceLocation? = null,
        random: Random = Random.Default,
    ): ResourceLocation? {
        val options = slotOptions(slot, data, speciesAllows, maxRarity).mapNotNull { data.raritiesById[it] }
        if (options.isEmpty()) return null
        if (rolled == null) {
            val total = options.sumOf { it.weight.toDouble() }
            if (total <= 0) return options.minBy { it.order }.id
            var r = random.nextDouble() * total
            for (o in options) {
                r -= o.weight
                if (r < 0) return o.id
            }
            return options.last().id
        }
        if (options.any { it.id == rolled }) return rolled
        val order = data.raritiesById[rolled]?.order ?: return options.minBy { it.order }.id
        return (options.filter { it.order < order }.maxByOrNull { it.order } ?: options.minBy { it.order }).id
    }
}
