package dev.pigalot.cobbleboosters.card

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import kotlin.random.Random

/**
 * The data component on a trainer or item card item: which card, its rarity and its effects. The values are the
 * definition's (see CardValues): stored ones are replaced on load.
 */
data class TrainerCardData(val trainer: ResourceLocation, val rarity: ResourceLocation, val effects: List<CardEffect>) {
    companion object {
        val CODEC: Codec<TrainerCardData> = RecordCodecBuilder.create { i ->
            i.group(
                ResourceLocation.CODEC.fieldOf("trainer").forGetter(TrainerCardData::trainer),
                ResourceLocation.CODEC.fieldOf("rarity").forGetter(TrainerCardData::rarity),
                CardEffect.CODEC.listOf().optionalFieldOf("effects", emptyList()).forGetter(TrainerCardData::effects),
            ).apply(i, ::TrainerCardData)
        }.xmap(CardValues::custom) { it }
        val STREAM_CODEC: StreamCodec<ByteBuf, TrainerCardData> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            TrainerCardData::trainer,
            ResourceLocation.STREAM_CODEC,
            TrainerCardData::rarity,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            TrainerCardData::effects,
            ::TrainerCardData,
        )

        /** A card of [def]: its effects at their fixed values. ([random] is unused; kept for callers that pass one.) */
        @Suppress("UNUSED_PARAMETER")
        fun roll(def: TrainerCardDefinition, random: Random) = TrainerCardData(def.id, def.rarity, def.effects.map { CardEffect(it.effect, it.value) })
    }
}
