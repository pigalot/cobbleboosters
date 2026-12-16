package dev.pigalot.cobbleboosters.card

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * The data component on a trainer card item: which trainer card, its rarity and its effect values (rolled when the
 * card was made, so later data edits don't change existing cards).
 */
data class TrainerCardData(val trainer: ResourceLocation, val rarity: ResourceLocation, val effects: List<CardEffect>) {
    companion object {
        val CODEC: Codec<TrainerCardData> = RecordCodecBuilder.create { i ->
            i.group(
                ResourceLocation.CODEC.fieldOf("trainer").forGetter(TrainerCardData::trainer),
                ResourceLocation.CODEC.fieldOf("rarity").forGetter(TrainerCardData::rarity),
                CardEffect.CODEC.listOf().optionalFieldOf("effects", emptyList()).forGetter(TrainerCardData::effects),
            ).apply(i, ::TrainerCardData)
        }
        val STREAM_CODEC: StreamCodec<ByteBuf, TrainerCardData> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            TrainerCardData::trainer,
            ResourceLocation.STREAM_CODEC,
            TrainerCardData::rarity,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()),
            TrainerCardData::effects,
            ::TrainerCardData,
        )

        fun roll(def: TrainerCardDefinition, random: Random) = TrainerCardData(
            def.id,
            def.rarity,
            def.effects.map { e ->
                val v = e.range.start + random.nextDouble() * (e.range.endInclusive - e.range.start)
                CardEffect(e.effect, (v * 10_000).roundToLong() / 10_000.0)
            },
        )
    }
}
