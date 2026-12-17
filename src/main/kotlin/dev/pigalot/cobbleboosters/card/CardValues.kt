package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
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
        val remapped = remapEffects(c.effects)
        val card = if (remapped === c.effects) c else c.copy(effects = remapped)
        if (!enabled) return card
        val fixed = effects(card.effects, card.rarity)
        return if (fixed == card.effects) card else card.copy(effects = fixed)
    }

    /** [list] with retired effects replaced or taken off (see Remap); the same list if nothing changed. */
    private fun remapEffects(list: List<CardEffect>): List<CardEffect> {
        val remap = data.remap
        if (remap.effects.isEmpty() || list.none { it.effect in remap.effects }) return list
        // Two effects that became the same one count once.
        return list.mapNotNull { e -> remap.effect(e.effect)?.let { CardEffect(it, e.value) } }.distinctBy { it.effect }
    }

    /** [status] with its foil effects at their values for a card of [rarity]. */
    fun status(status: CardStatus, rarity: ResourceLocation): CardStatus {
        if (status.foilEffects.isEmpty()) return status
        val remapped = remapEffects(status.foilEffects)
        if (!enabled) return if (remapped === status.foilEffects) status else status.copy(foilEffects = remapped)
        val fixed = effects(remapped, rarity)
        return if (fixed == status.foilEffects) status else status.copy(foilEffects = fixed)
    }

    /**
     * [t] with its effects at its definition's values. With [kind] the definition is looked up for that kind only (ids
     * can repeat across trainer and item cards); without it (decoding, where the kind isn't known) trainer cards first.
     */
    fun custom(raw: TrainerCardData, kind: CustomCardKind? = null): TrainerCardData {
        // A retired card becomes its replacement, with the replacement's own effects.
        // Without the kind (an old caller), the id isn't remapped: the target could be a card of another kind.
        val newId = if (kind == null) raw.trainer else data.remap.card(raw.trainer)
        // Only to a card of the same kind: a target that isn't one leaves the card as it was.
        var t = if (newId == raw.trainer) raw else (lookup(newId, kind)?.let { TrainerCardData.of(it) } ?: raw)
        val remapped = remapEffects(t.effects)
        if (remapped !== t.effects) t = t.copy(effects = remapped)
        if (!enabled) return t
        val def = lookup(t.trainer, kind) ?: return t
        val byEffect = def.effects.associate { it.effect to it.value }
        val fixed = t.effects.map { e -> byEffect[e.effect]?.let { CardEffect(e.effect, it) } ?: e }
        return if (fixed == t.effects) t else t.copy(effects = fixed)
    }

    private fun lookup(id: ResourceLocation, kind: CustomCardKind?): TrainerCardDefinition? =
        if (kind != null) kind.definitions()[id] else data.trainerCards[id] ?: data.itemCards[id] ?: CardDataManager.economy.metaTrainerCards[id]

    private fun effects(list: List<CardEffect>, rarity: ResourceLocation): List<CardEffect> =
        list.map { e -> data.effectValue(e.effect, rarity)?.let { CardEffect(e.effect, it) } ?: e }
}
