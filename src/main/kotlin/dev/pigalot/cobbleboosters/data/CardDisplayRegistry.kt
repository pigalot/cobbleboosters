package dev.pigalot.cobbleboosters.data

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.effect.EffectTypes
import io.netty.buffer.ByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.Locale
import kotlin.math.abs

data class RarityDisplay(val id: ResourceLocation, val order: Int, val color: Int, val symbol: String) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, RarityDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, RarityDisplay::id,
            ByteBufCodecs.VAR_INT, RarityDisplay::order,
            ByteBufCodecs.INT, RarityDisplay::color,
            ByteBufCodecs.STRING_UTF8, RarityDisplay::symbol,
            ::RarityDisplay,
        )
    }
}

data class EffectDisplay(val id: ResourceLocation, val percent: Boolean, val active: Boolean) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, EffectDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, EffectDisplay::id,
            ByteBufCodecs.BOOL, EffectDisplay::percent,
            ByteBufCodecs.BOOL, EffectDisplay::active,
            ::EffectDisplay,
        )
    }
}

/** How a booster looks: fallback name, wrapper colour, card count and cover species ("" = none). */
data class BoosterDisplay(val id: ResourceLocation, val name: String, val color: Int, val cardCount: Int, val cover: String) {
    val coverId: ResourceLocation? get() = cover.takeIf { it.isNotEmpty() }?.let(ResourceLocation::parse)

    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, BoosterDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, BoosterDisplay::id,
            ByteBufCodecs.STRING_UTF8, BoosterDisplay::name,
            ByteBufCodecs.INT, BoosterDisplay::color,
            ByteBufCodecs.VAR_INT, BoosterDisplay::cardCount,
            ByteBufCodecs.STRING_UTF8, BoosterDisplay::cover,
            ::BoosterDisplay,
        )
    }
}

/** What the client needs to draw cards, tooltips and boosters. Sent on join and after /reload. */
data class CardDisplaySyncPayload(
    val rarities: List<RarityDisplay>,
    val effects: List<EffectDisplay>,
    val boosters: List<BoosterDisplay> = emptyList(),
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<CardDisplaySyncPayload>(parseId("card_display_sync"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CardDisplaySyncPayload> = StreamCodec.composite(
            RarityDisplay.STREAM_CODEC.apply(ByteBufCodecs.list()), CardDisplaySyncPayload::rarities,
            EffectDisplay.STREAM_CODEC.apply(ByteBufCodecs.list()), CardDisplaySyncPayload::effects,
            BoosterDisplay.STREAM_CODEC.apply(ByteBufCodecs.list()), CardDisplaySyncPayload::boosters,
            ::CardDisplaySyncPayload,
        )
    }
}

/**
 * Display info for rarities and effects, readable on both sides. The server fills it from loaded data;
 * the client fills it from [CardDisplaySyncPayload].
 */
object CardDisplayRegistry {
    @Volatile
    private var rarities: Map<ResourceLocation, RarityDisplay> = emptyMap()

    @Volatile
    private var effects: Map<ResourceLocation, EffectDisplay> = emptyMap()

    @Volatile
    private var boosters: Map<ResourceLocation, BoosterDisplay> = emptyMap()

    @Volatile
    var current: CardDisplaySyncPayload = CardDisplaySyncPayload(emptyList(), emptyList())
        private set

    /** Builds display data from loaded card data. Booster covers need Cobblemon's species, so call this after they load. */
    fun fromData(set: CardDataSet): CardDisplaySyncPayload {
        val opener = dev.pigalot.cobbleboosters.booster.BoosterOpener(set)
        val species = runCatching { dev.pigalot.cobbleboosters.booster.SpeciesCatalog.all }.getOrDefault(emptyList())
        return CardDisplaySyncPayload(
            set.rarities.map { RarityDisplay(it.id, it.order, it.color, it.symbol) },
            set.effects.values.map { EffectDisplay(it.id, it.format == ValueFormat.PERCENT, EffectTypes.isActive(it.type)) },
            set.boosters.values.map { b ->
                BoosterDisplay(b.id, b.name ?: "", b.color, b.cardCount, opener.cover(b, species)?.toString() ?: "")
            },
        )
    }

    fun update(payload: CardDisplaySyncPayload) {
        current = payload
        rarities = payload.rarities.associateBy { it.id }
        effects = payload.effects.associateBy { it.id }
        boosters = payload.boosters.associateBy { it.id }
    }

    fun rarity(id: ResourceLocation) = rarities[id]

    fun booster(id: ResourceLocation) = boosters[id]

    fun rarityName(id: ResourceLocation): MutableComponent =
        Component.translatableWithFallback("${CobbleBoosters.MOD_ID}.rarity.${id.namespace}.${id.path}", id.path)

    /** e.g. "+5% Movement Speed". Unknown effects (removed from data) still show their id. */
    fun effectLine(id: ResourceLocation, value: Double): MutableComponent {
        val display = effects[id]
        val text = formatValue(value, display?.percent ?: false)
        return Component.translatableWithFallback(
            "${CobbleBoosters.MOD_ID}.effect.${id.namespace}.${id.path}", "%s $id", text,
        )
    }

    fun isActive(id: ResourceLocation) = effects[id]?.active ?: false

    fun formatValue(value: Double, percent: Boolean): String {
        val v = if (percent) value * 100 else value
        val sign = if (v < 0) "-" else "+"
        val magnitude = abs(v)
        val decimals = if (magnitude >= 10) 0 else 2
        val number = String.format(Locale.ROOT, "%.${decimals}f", magnitude).let {
            if ('.' in it) it.trimEnd('0').trimEnd('.') else it
        }
        return sign + number + if (percent) "%" else ""
    }
}
