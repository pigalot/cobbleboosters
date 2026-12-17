package dev.pigalot.cobbleboosters.card

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.registry.ModComponents
import io.netty.buffer.ByteBuf
import net.minecraft.core.component.DataComponentType
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack

/**
 * Extra state any card can have (component `cobbleboosters:card_status`; absent = all defaults):
 * - [grade]: 0 = ungraded, else 1-10; effect values x the grade multiplier.
 * - [foil]: "" = none, else a foil type id; effect values x the foil multiplier, and [foilEffects] work.
 * - [shiny]: shiny art; effect values x the shiny multiplier.
 * - [locked]: can't be dusted, merged, traded up or auto-dusted.
 * - [foilEffects]: extra effects that only work while the card is foil.
 */
data class CardStatus(
    val grade: Int = 0,
    val foil: String = "",
    val shiny: Boolean = false,
    val locked: Boolean = false,
    val foilEffects: List<CardEffect> = emptyList(),
) {
    val isFoil get() = foil.isNotEmpty()

    companion object {
        /** Grades run from 1 to this (like real card grading); 0 means ungraded. */
        const val MAX_GRADE = 10

        val NONE = CardStatus()

        val CODEC: Codec<CardStatus> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.INT.optionalFieldOf("grade", 0).forGetter(CardStatus::grade),
                Codec.STRING.optionalFieldOf("foil", "").forGetter(CardStatus::foil),
                Codec.BOOL.optionalFieldOf("shiny", false).forGetter(CardStatus::shiny),
                Codec.BOOL.optionalFieldOf("locked", false).forGetter(CardStatus::locked),
                CardEffect.CODEC.listOf().optionalFieldOf("foil_effects", emptyList()).forGetter(CardStatus::foilEffects),
            ).apply(i, ::CardStatus)
        }
        val STREAM_CODEC: StreamCodec<ByteBuf, CardStatus> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, CardStatus::grade,
            ByteBufCodecs.STRING_UTF8, CardStatus::foil,
            ByteBufCodecs.BOOL, CardStatus::shiny,
            ByteBufCodecs.BOOL, CardStatus::locked,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()), CardStatus::foilEffects,
            ::CardStatus,
        )

        fun of(stack: ItemStack): CardStatus = stack.get(ModComponents.CARD_STATUS) ?: NONE

        /** Multiplier for this card's effect values from grade, foil and shiny (economy data). */
        fun multiplier(status: CardStatus, economy: EconomyData = CardDataManager.economy): Double {
            var m = 1.0
            if (status.grade > 0) m *= economy.gradeMultiplier(status.grade)
            if (status.isFoil) m *= economy.foils[dev.pigalot.cobbleboosters.data.parseId(status.foil)]?.multiplier ?: 1.0
            if (status.shiny) m *= economy.shiny.multiplier
            return m
        }

        /** The Pokémon card on [stack] with its effects as they count (status applied), or null. */
        fun effectiveCard(stack: ItemStack): CardData? = stack.get(ModComponents.CARD)?.let { raw ->
            val c = CardValues.card(raw)
            val s = CardValues.status(of(stack), c.rarity)
            // A form card (regional, mega) can be worth more.
            val m = CardDataManager.economy.formMultiplier(c.form)
            if (s == NONE && m == 1.0) return@let c
            val active = if (s == NONE) c.effects else activeEffects(c.effects, s)
            c.copy(effects = if (m == 1.0) active else active.map { it.scaled(m) })
        }

        /** The trainer/item card ([component]) on [stack] with its effects as they count, or null. */
        fun effectiveCustom(stack: ItemStack, component: DataComponentType<TrainerCardData>): TrainerCardData? =
            stack.get(component)?.let { raw ->
                val c = CardValues.custom(raw, CustomCardKind.entries.firstOrNull { it.component == component })
                val s = of(stack)
                if (s == NONE) c else c.copy(effects = activeEffects(c.effects, s))
            }

        /** The effects that count for a card: base effects plus foil effects (if foil), all multiplied (perk levels aren't). */
        fun activeEffects(base: List<CardEffect>, status: CardStatus, economy: EconomyData = CardDataManager.economy): List<CardEffect> {
            val m = multiplier(status, economy)
            val all = if (status.isFoil) base + status.foilEffects else base
            return if (m == 1.0) all else all.map { it.scaled(m) }
        }
    }
}
