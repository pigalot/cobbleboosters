package dev.pigalot.cobbleboosters.card

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation

/** A rolled effect on a card. The value is fixed when the card is made. */
data class CardEffect(val effect: ResourceLocation, val value: Double) {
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
 * Everything is stored on the item when it is rolled, so later data edits don't change existing cards.
 */
data class CardData(
    val species: ResourceLocation,
    val rarity: ResourceLocation,
    val effects: List<CardEffect>,
) {
    companion object {
        val CODEC: Codec<CardData> = RecordCodecBuilder.create { i ->
            i.group(
                ResourceLocation.CODEC.fieldOf("species").forGetter(CardData::species),
                ResourceLocation.CODEC.fieldOf("rarity").forGetter(CardData::rarity),
                CardEffect.CODEC.listOf().optionalFieldOf("effects", emptyList()).forGetter(CardData::effects),
            ).apply(i, ::CardData)
        }
        val STREAM_CODEC: StreamCodec<ByteBuf, CardData> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            CardData::species,
            ResourceLocation.STREAM_CODEC,
            CardData::rarity,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            CardData::effects,
            ::CardData,
        )
    }
}
