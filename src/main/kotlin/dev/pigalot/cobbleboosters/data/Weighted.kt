package dev.pigalot.cobbleboosters.data

import kotlin.random.Random

/** Weighted random picks, shared by every roll in the mod. Items with a weight of 0 or less are never picked. */
object Weighted {
    /** One of [items] with chance proportional to [weight], or null if no item has a positive weight. */
    fun <T> pick(items: List<T>, random: Random, weight: (T) -> Double): T? {
        val total = items.sumOf { maxOf(0.0, weight(it)) }
        if (total <= 0) return null
        var left = random.nextDouble() * total
        for (item in items) {
            left -= maxOf(0.0, weight(item))
            if (left < 0) return item
        }
        // Float rounding can leave a sliver: that belongs to the last item that can be picked.
        return items.lastOrNull { weight(it) > 0 }
    }

    /** As [pick], with whole-number weights (rolled with nextInt, so seeded rolls stay the same). */
    fun <T> pickInt(items: List<T>, random: Random, weight: (T) -> Int): T? {
        val total = items.sumOf { maxOf(0, weight(it)) }
        if (total <= 0) return null
        var left = random.nextInt(total)
        for (item in items) {
            left -= maxOf(0, weight(item))
            if (left < 0) return item
        }
        return null
    }
}
