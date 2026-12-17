package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.PerkDefinition
import dev.pigalot.cobbleboosters.data.PerkStacking
import net.minecraft.resources.ResourceLocation
import kotlin.math.floor

/**
 * Perk maths. On a card a perk is stored like an effect, its value being its level. When a binder's effects are
 * totalled, each perk's levels from the counted cards are combined ([combine]: summed or the highest, capped at the
 * perk's `max_level`), then turned into the effects of that level ([expand]), which add to plain effects of the same id.
 */
object Perks {
    /** Whether [id] is a perk (server data, or what the server sent this client). */
    fun isPerk(id: ResourceLocation): Boolean = id in CardDataManager.data.perks || CardDisplayRegistry.perk(id) != null

    /** A perk value on a card as a whole level. */
    fun level(value: Double): Int = floor(value + 1e-9).toInt()

    /** The highest level [perk] can reach, with the server's `perks.max_level` override. */
    fun maxLevel(perk: PerkDefinition, config: ModConfig.Perks = ModConfig.current.perks): Int =
        if (config.maxLevel > 0) minOf(config.maxLevel, perk.maxLevel) else perk.maxLevel

    /** How [perk] stacks, with the server's `perks.stacking` override. */
    fun stacking(perk: PerkDefinition, config: ModConfig.Perks = ModConfig.current.perks): PerkStacking =
        when (config.stacking.lowercase()) {
            "sum" -> PerkStacking.SUM
            "highest" -> PerkStacking.HIGHEST
            else -> perk.stacking
        }

    /** Each perk's level from the levels on several cards. Unknown perks are dropped. */
    fun combine(levels: Map<ResourceLocation, List<Int>>, data: CardDataSet, config: ModConfig.Perks = ModConfig.current.perks): Map<ResourceLocation, Int> =
        levels.mapNotNull { (id, list) ->
            val perk = data.perks[id] ?: return@mapNotNull null
            val raw = when (stacking(perk, config)) {
                PerkStacking.SUM -> list.sum()
                PerkStacking.HIGHEST -> list.maxOrNull() ?: 0
            }
            val level = raw.coerceAtMost(maxLevel(perk, config))
            if (level >= 1) id to level else null
        }.toMap()

    /** The effects [perks] (perk to level) give, summed per effect, times the server's `perks.strength`. */
    fun expand(perks: Map<ResourceLocation, Int>, data: CardDataSet, config: ModConfig.Perks = ModConfig.current.perks): Map<ResourceLocation, Double> {
        val out = linkedMapOf<ResourceLocation, Double>()
        for ((id, level) in perks) {
            val perk = data.perks[id] ?: continue
            for ((effect, value) in perk.effectsAt(level)) out.merge(effect, value * config.strength, Double::plus)
        }
        return out
    }
}
