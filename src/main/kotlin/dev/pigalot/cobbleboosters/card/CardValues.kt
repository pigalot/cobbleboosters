package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import net.minecraft.resources.ResourceLocation

/**
 * Effect values come from data, not from the card: a card stores which effects it has, and their values are looked up
 * from the effect definitions (Pokémon cards: by rarity; trainer and item cards: from the card's definition). Values
 * stored on older cards are replaced on load and whenever effects are read, so data changes apply to every card.
 * Without loaded data (a client on a server, a unit test) cards are left as they are.
 */
object CardValues {
    private val data: CardDataSet get() = CardDataManager.data

    /**
     * Whether stored values are replaced by data values. Only the game tests turn this off: they build cards with
     * chosen values to check effect maths (caps, stacking, falloff). EffectValueTest covers the replacement itself.
     */
    @Volatile
    var enabled = true

    fun card(c: CardData): CardData {
        if (!enabled) return c
        val fixed = effects(c.effects, c.rarity)
        return if (fixed == c.effects) c else c.copy(effects = fixed)
    }

    /** [status] with its foil effects at their values for a card of [rarity]. */
    fun status(status: CardStatus, rarity: ResourceLocation): CardStatus {
        if (!enabled || status.foilEffects.isEmpty()) return status
        val fixed = effects(status.foilEffects, rarity)
        return if (fixed == status.foilEffects) status else status.copy(foilEffects = fixed)
    }

    /**
     * [t] with its effects at its definition's values. With [kind] the definition is looked up for that kind only (ids
     * can repeat across trainer and item cards); without it (decoding, where the kind isn't known) trainer cards first.
     */
    fun custom(t: TrainerCardData, kind: CustomCardKind? = null): TrainerCardData {
        if (!enabled) return t
        val def = (if (kind != null) kind.definitions()[t.trainer] else data.trainerCards[t.trainer] ?: data.itemCards[t.trainer]) ?: return t
        val byEffect = def.effects.associate { it.effect to it.value }
        val fixed = t.effects.map { e -> byEffect[e.effect]?.let { CardEffect(e.effect, it) } ?: e }
        return if (fixed == t.effects) t else t.copy(effects = fixed)
    }

    private fun effects(list: List<CardEffect>, rarity: ResourceLocation): List<CardEffect> =
        list.map { e -> data.effectValue(e.effect, rarity)?.let { CardEffect(e.effect, it) } ?: e }
}
