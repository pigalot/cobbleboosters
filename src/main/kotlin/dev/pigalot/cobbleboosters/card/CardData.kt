package dev.pigalot.cobbleboosters.card

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.effect.Perks
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import java.util.Optional

/** An effect on a card and its value (the value comes from data; see CardValues). */
data class CardEffect(val effect: ResourceLocation, val value: Double) {
    /** Whether this is a perk (value = level) rather than a plain effect. */
    val isPerk: Boolean get() = Perks.isPerk(effect)

    /** This effect with its value times [m] (grade, finish, shiny); a perk keeps its level. */
    fun scaled(m: Double): CardEffect = if (m == 1.0 || isPerk) this else CardEffect(effect, value * m)

    companion object {
        val CODEC: Codec<CardEffect> = RecordCodecBuilder.create { i ->
            i.group(
                ResourceLocation.CODEC.fieldOf("effect").forGetter(CardEffect::effect),
                Codec.DOUBLE.fieldOf("value").forGetter(CardEffect::value),
            ).apply(i, ::CardEffect)
        }
        val STREAM_CODEC: StreamCodec<ByteBuf, CardEffect> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            CardEffect::effect,
            ByteBufCodecs.DOUBLE,
            CardEffect::value,
            ::CardEffect,
        )
    }
}

/**
 * The data component on a Pokémon card item.
 *
 * Species, rarity and which effects are stored on the item. Effect values are fixed by data (see CardValues) and
 * replaced on load, so balance changes in data apply to existing cards.
 */
data class CardData(
    val species: ResourceLocation,
    val rarity: ResourceLocation,
    val effects: List<CardEffect>,
    /** A Cobblemon form of the species (its Showdown form id, such as `alola` or `mega`), or null for the base form. */
    val form: String? = null,
    /** The set this card is marked with (printed on it as the set's symbol and number), or null. */
    val set: ResourceLocation? = null,
) {
    companion object {
        val CODEC: Codec<CardData> = RecordCodecBuilder.create { i ->
            i.group(
                ResourceLocation.CODEC.fieldOf("species").forGetter(CardData::species),
                ResourceLocation.CODEC.fieldOf("rarity").forGetter(CardData::rarity),
                CardEffect.CODEC.listOf().optionalFieldOf("effects", emptyList()).forGetter(CardData::effects),
                Codec.STRING.optionalFieldOf("form").forGetter { Optional.ofNullable(it.form) },
                ResourceLocation.CODEC.optionalFieldOf("set").forGetter { Optional.ofNullable(it.set) },
            ).apply(i) { species, rarity, effects, form, set ->
                CardData(species, rarity, effects, CardForms.normalize(form.orElse(null)), set.orElse(null))
            }
        }.xmap(CardValues::card) { it }
        val STREAM_CODEC: StreamCodec<ByteBuf, CardData> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            CardData::species,
            ResourceLocation.STREAM_CODEC,
            CardData::rarity,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            CardData::effects,
            ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
            { Optional.ofNullable(it.form) },
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
            { Optional.ofNullable(it.set) },
            { species, rarity, effects, form, set -> CardData(species, rarity, effects, CardForms.normalize(form.orElse(null)), set.orElse(null)) },
        )
    }
}
