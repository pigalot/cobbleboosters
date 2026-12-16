package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.world.item.ItemStack

/** A binder tier as used at runtime: sizes clamped to what the binder's storage can hold. */
data class TierInfo(val id: String, val name: String, val color: Int, val pages: Int, val trainerSlots: Int, val itemSlots: Int) {
    val pockets get() = pages * 9
}

/** Binder tiers from the server config (`binder_tiers`). A binder item stores its tier id in `cobbleboosters:binder_tier`. */
object BinderTiers {
    const val DEFAULT = "leather"

    fun all(): List<TierInfo> = ModConfig.current.binderTiers.map { (id, t) ->
        TierInfo(
            id = id,
            name = t.name,
            color = runCatching { t.color.removePrefix("#").toInt(16) }.getOrDefault(0x8A5A34),
            pages = t.pages.coerceIn(1, BinderMenu.MAX_PAGES),
            trainerSlots = t.trainerSlots.coerceIn(0, BinderMenu.TRAINER_MAX),
            itemSlots = t.itemSlots.coerceIn(0, BinderMenu.ITEM_SLOTS),
        )
    }.ifEmpty { listOf(TierInfo(DEFAULT, "Binder", 0x8A5A34, 1, 1, 2)) }

    fun get(id: String?): TierInfo = all().let { tiers -> tiers.firstOrNull { it.id == id } ?: tiers.first() }

    fun of(binder: ItemStack): TierInfo = get(binder.get(ModComponents.BINDER_TIER))

    /** The tier after [id] in config order, or null at the top. */
    fun next(id: String): TierInfo? = all().let { tiers -> tiers.getOrNull(tiers.indexOfFirst { it.id == id } + 1) }
}
