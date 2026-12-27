package dev.pigalot.cobbleboosters.set

import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.LevelCount
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.SetLevel
import net.minecraft.resources.ResourceLocation
import kotlin.math.ceil

/**
 * A player's progress in one set: which slots are filled, and the rarity of the card in each (null for a hand-made
 * card slot). For `owned` sets that is the best rarity recorded; for `slotted` and `locked` sets the card in the pocket.
 */
data class SetFill(val filled: Map<Int, ResourceLocation?>) {
    val count get() = filled.size

    companion object {
        val EMPTY = SetFill(emptyMap())
    }
}

/** Pure set progress maths: levels reached, the rarity score, and what a set gate gives. Unit tested. */
object SetProgress {
    /** Slots [level] needs filled in [set]. */
    fun needed(set: ResolvedSet, level: SetLevel): Int = when (val c = level.count) {
        is LevelCount.Slots -> minOf(c.n, set.size)
        is LevelCount.Fraction -> ceil(c.f * set.size - 1e-9).toInt().coerceIn(1, set.size.coerceAtLeast(1))
        LevelCount.AllSpecies -> set.slots.map { it.species ?: it.card }.distinct().size
        LevelCount.All -> set.size
    }

    /**
     * Whether [fill] reaches [level]. `all_species` needs every species (or hand-made card) in at least one slot.
     * A set with no slots (a `fill` that matched nothing) reaches nothing.
     */
    fun reached(set: ResolvedSet, level: SetLevel, fill: SetFill): Boolean = set.size > 0 &&
        when (level.count) {
            LevelCount.AllSpecies -> {
                val have = fill.filled.keys.mapNotNull { set.slots.getOrNull(it) }.map { it.species ?: it.card }.toSet()
                set.slots.all { (it.species ?: it.card) in have }
            }
            else -> fill.count >= needed(set, level)
        }

    /** The ids of the levels [fill] reaches, in the set's order. */
    fun levelsReached(set: ResolvedSet, fill: SetFill): List<String> = set.def.levels.filter { reached(set, it, fill) }.map { it.id }

    /**
     * The rarity score, 0 to 1: what the filled slots score over the most all slots could score. A slot scores its
     * card's rarity `set_weight` (a hand-made card slot scores 1), times the slot's own `weight` (default 1). Its best
     * is the highest rarity it takes, or the set's `max_rarity` for slots that take any, or the top rarity.
     */
    fun score(set: ResolvedSet, fill: SetFill, data: CardDataSet): Double {
        val top = set.def.maxRarity?.let { data.raritiesById[it] } ?: data.rarities.maxByOrNull { it.order }
        var have = 0.0
        var best = 0.0
        set.slots.forEachIndexed { i, slot ->
            val w = slot.weight ?: 1.0
            val max = if (slot.card != null) {
                1.0
            } else {
                (slot.rarities?.mapNotNull { data.raritiesById[it] }?.maxByOrNull { it.order } ?: top)?.setWeight ?: 1.0
            }
            best += w * max
            if (i in fill.filled) {
                val r = fill.filled[i]
                have += w * (if (slot.card != null) 1.0 else minOf(max, r?.let { data.raritiesById[it]?.setWeight } ?: 1.0))
            }
        }
        return if (best <= 0) 0.0 else (have / best).coerceIn(0.0, 1.0)
    }

    /**
     * The multiplier [gate] gives an effect: 0 until [fill] reaches the gate's level (`from`, else the set's last
     * level), then the rarity score, the share of slots filled, or 1. 0 for a set that doesn't exist.
     */
    fun multiplier(gate: SetGate, set: ResolvedSet?, fill: SetFill, data: CardDataSet): Double {
        set ?: return 0.0
        // An unknown `from` (reported at load) keeps the effect off rather than guessing a level.
        val level = if (gate.from != null) set.def.levels.firstOrNull { it.id == gate.from } else set.def.levels.lastOrNull()
        level ?: return 0.0
        if (!reached(set, level, fill)) return 0.0
        return when (gate.scale) {
            GateScale.NONE -> 1.0
            GateScale.COMPLETION -> fill.count.toDouble() / set.size.coerceAtLeast(1)
            GateScale.RARITY -> score(set, fill, data)
        }
    }
}
