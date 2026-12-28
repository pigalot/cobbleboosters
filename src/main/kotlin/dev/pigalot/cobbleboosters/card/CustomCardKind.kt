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
 * Hand-designed cards share one data format (TrainerCardDefinition / TrainerCardData) and differ in what they do:
 * - TRAINER: the binder's trainer column; effects apply to the player.
 * - ITEM: the binder's party column; effects apply to the Pokémon in the matching party slot, like a held item.
 * - META: consumables used on another card at the Workbench (rarity up, foil, grade up, ...); see MetaCardDefinition.
 */
enum class CustomCardKind(val id: String, val defaultCategory: String) {
    TRAINER("trainer", "Trainer"),
    ITEM("item", "Held Item"),
    META("meta", "Special");

    val component: DataComponentType<TrainerCardData>
        get() = when (this) {
            TRAINER -> ModComponents.TRAINER_CARD
            ITEM -> ModComponents.ITEM_CARD
            META -> ModComponents.META_CARD
        }

    val item: Item
        get() = when (this) {
            TRAINER -> ModItems.TRAINER_CARD
            ITEM -> ModItems.ITEM_CARD
            META -> ModItems.META_CARD
        }

    fun definitions(): Map<ResourceLocation, TrainerCardDefinition> = when (this) {
        TRAINER -> CardDataManager.data.trainerCards
        ITEM -> CardDataManager.data.itemCards
        META -> CardDataManager.economy.metaTrainerCards
    }

    fun display(id: ResourceLocation): TrainerDisplay? = when (this) {
        TRAINER -> CardDisplayRegistry.trainer(id)
        ITEM -> CardDisplayRegistry.itemCard(id)
        // Meta cards come with the economy data, which clients receive too. The editor's draft preview first.
        META -> CardDisplayRegistry.trainer(id)?.takeIf { CardDisplayRegistry.isDraft(id) } ?: CardDataManager.economy.metaCards[id]?.card?.let { t ->
            TrainerDisplay(
                t.id,
                t.name ?: "",
                t.category,
                t.description,
                t.color,
                t.icon?.toString() ?: "",
                t.rarity,
                emptyList(),
                t.player ?: "",
                t.playerHead,
            )
        }
    }

    /** Lang key prefix for names: `cobbleboosters.trainer.<ns>.<name>`, `...item_card...`, `...meta_card...`. */
    val langPrefix: String
        get() = when (this) {
            TRAINER -> "cobbleboosters.trainer"
            ITEM -> "cobbleboosters.item_card"
            META -> "cobbleboosters.meta_card"
        }
}
