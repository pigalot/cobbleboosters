package dev.pigalot.cobbleboosters.progress

import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.stats.StatFormatter
import net.minecraft.stats.Stats

/**
 * Player statistics (shown in the vanilla Statistics screen). FTB Quests' Stat task and anything else that reads
 * statistics can use them: `cobbleboosters:boosters_opened` and so on.
 */
object ModStats {
    val BOOSTERS_OPENED = parseId("boosters_opened")
    val GOD_PACKS_OPENED = parseId("god_packs_opened")
    val CARDS_PULLED = parseId("cards_pulled")
    val CARD_DROPS = parseId("card_drops")
    val CARDS_DUSTED = parseId("cards_dusted")
    val CARDS_GRADED = parseId("cards_graded")
    val CARDS_CRAFTED = parseId("cards_crafted")

    /** Species in the player's Card Dex (set, not added to: see CardDex). */
    val CARD_DEX = parseId("card_dex")

    /** Card set levels reached, and sets with every slot filled (set, not added to; they never go down). */
    val SET_LEVELS = parseId("set_levels")
    val SETS_COMPLETED = parseId("sets_completed")

    val ALL =
        listOf(BOOSTERS_OPENED, GOD_PACKS_OPENED, CARDS_PULLED, CARD_DROPS, CARDS_DUSTED, CARDS_GRADED, CARDS_CRAFTED, CARD_DEX, SET_LEVELS, SETS_COMPLETED)

    fun register() {
        for (id in ALL) {
            Registry.register(BuiltInRegistries.CUSTOM_STAT, id, id)
            Stats.CUSTOM.get(id, StatFormatter.DEFAULT)
        }
    }

    fun add(player: ServerPlayer, stat: ResourceLocation, amount: Int = 1) {
        if (amount > 0) player.awardStat(stat, amount)
    }

    /** Raises the statistic to [value] (through awardStat, so scoreboard objectives on it follow too). */
    fun set(player: ServerPlayer, stat: ResourceLocation, value: Int) {
        val now = player.stats.getValue(Stats.CUSTOM.get(stat))
        if (value > now) player.awardStat(stat, value - now)
    }
}
