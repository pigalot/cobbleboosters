package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.TrainerDisplay
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.core.component.DataComponentType
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item

/**
 * Hand-designed cards share one data format (TrainerCardDefinition / TrainerCardData) and differ only in where they
 * go in the binder:
 * - TRAINER: the trainer column; effects apply to the player.
 * - ITEM: the six party columns; effects apply to the Pokémon in the matching party slot, like a held item.
 */
enum class CustomCardKind(val id: String, val defaultCategory: String) {
    TRAINER("trainer", "Trainer"),
    ITEM("item", "Held Item");

    val component: DataComponentType<TrainerCardData>
        get() = if (this == TRAINER) ModComponents.TRAINER_CARD else ModComponents.ITEM_CARD

    val item: Item get() = if (this == TRAINER) ModItems.TRAINER_CARD else ModItems.ITEM_CARD

    fun definitions(): Map<ResourceLocation, TrainerCardDefinition> =
        if (this == TRAINER) CardDataManager.data.trainerCards else CardDataManager.data.itemCards

    fun display(id: ResourceLocation): TrainerDisplay? =
        if (this == TRAINER) CardDisplayRegistry.trainer(id) else CardDisplayRegistry.itemCard(id)

    /** Lang key prefix for names: `cobbleboosters.trainer.<ns>.<name>` / `cobbleboosters.item_card.<ns>.<name>`. */
    val langPrefix: String get() = if (this == TRAINER) "cobbleboosters.trainer" else "cobbleboosters.item_card"
}
