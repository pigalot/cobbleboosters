package dev.pigalot.cobbleboosters.data

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.effect.Perks
import io.netty.buffer.ByteBuf
import net.minecraft.locale.Language
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import java.util.Locale
import kotlin.math.abs

data class RarityDisplay(val id: ResourceLocation, val order: Int, val color: Int, val symbol: String, val reveal: RevealStyle = RevealStyle.NONE) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, RarityDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, RarityDisplay::id,
            ByteBufCodecs.VAR_INT, RarityDisplay::order,
            ByteBufCodecs.INT, RarityDisplay::color,
            ByteBufCodecs.STRING_UTF8, RarityDisplay::symbol,
            ByteBufCodecs.VAR_INT.map({ RevealStyle.entries.getOrElse(it) { RevealStyle.NONE } }, RevealStyle::ordinal), RarityDisplay::reveal,
            ::RarityDisplay,
        )
    }
}

data class EffectDisplay(val id: ResourceLocation, val percent: Boolean, val type: ResourceLocation = id, val curse: Boolean = false) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, EffectDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            EffectDisplay::id,
            ByteBufCodecs.BOOL,
            EffectDisplay::percent,
            ResourceLocation.STREAM_CODEC,
            EffectDisplay::type,
            ByteBufCodecs.BOOL,
            EffectDisplay::curse,
            ::EffectDisplay,
        )
    }
}

/**
 * A perk as the client sees it: fallback name and description, highest level in data ([maxLevel]) and on this server
 * ([cap], after the config's `perks.max_level`), colour, and the effects at each level up to [cap] (server `strength`
 * applied), for the binder's breakdown.
 */
data class PerkDisplay(
    val id: ResourceLocation,
    val name: String,
    val description: String,
    val maxLevel: Int,
    val color: Int,
    val levels: List<List<CardEffect>> = emptyList(),
    val cap: Int = maxLevel,
) {
    /** The effects at [level], or empty. */
    fun effectsAt(level: Int) = levels.getOrNull(level.coerceIn(1, maxOf(1, levels.size)) - 1) ?: emptyList()

    companion object {
        private val EFFECTS = CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list())
        val STREAM_CODEC: StreamCodec<ByteBuf, PerkDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, PerkDisplay::id,
            ByteBufCodecs.STRING_UTF8, PerkDisplay::name,
            ByteBufCodecs.STRING_UTF8, PerkDisplay::description,
            ByteBufCodecs.VAR_INT, PerkDisplay::maxLevel,
            ByteBufCodecs.INT, PerkDisplay::color,
            EFFECTS.apply(ByteBufCodecs.list()), PerkDisplay::levels,
            ::PerkDisplay,
        ).let { base ->
            // composite takes at most six fields; the cap rides after them.
            StreamCodec.of<ByteBuf, PerkDisplay>(
                { buf, p ->
                    base.encode(buf, p)
                    ByteBufCodecs.VAR_INT.encode(buf, p.cap)
                },
                { buf -> base.decode(buf).copy(cap = ByteBufCodecs.VAR_INT.decode(buf)) },
            )
        }
    }
}

/** A binder tier as the client sees it (name, colour, sizes). */
data class BinderTierDisplay(val id: String, val name: String, val color: Int, val pages: Int, val trainerSlots: Int, val itemSlots: Int) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, BinderTierDisplay> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, BinderTierDisplay::id,
            ByteBufCodecs.STRING_UTF8, BinderTierDisplay::name,
            ByteBufCodecs.INT, BinderTierDisplay::color,
            ByteBufCodecs.VAR_INT, BinderTierDisplay::pages,
            ByteBufCodecs.VAR_INT, BinderTierDisplay::trainerSlots,
            ByteBufCodecs.VAR_INT, BinderTierDisplay::itemSlots,
            ::BinderTierDisplay,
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

/**
 * How a trainer card looks: fallback name, category, description lines, colour, icon item ("" = none). [rarity] and
 * [effects] (mid-range values) are used to show an example card, e.g. in the creative tab.
 */
data class TrainerDisplay(
    val id: ResourceLocation,
    val name: String,
    val category: String,
    val description: List<String>,
    val color: Int,
    val icon: String,
    val rarity: ResourceLocation,
    val effects: List<CardEffect>,
    /** A player (name or UUID) whose skin is the art, or empty for the icon item. */
    val player: String = "",
    /** Just the player's head rather than the whole figure. */
    val playerHead: Boolean = false,
    /** Flavour text lines (italic, under the description). */
    val flavor: List<String> = emptyList(),
    /** Its effects also count for the wearer's online teammates. */
    val teamBadge: Boolean = false,
) {
    val iconId: ResourceLocation? get() = icon.takeIf { it.isNotEmpty() }?.let(ResourceLocation::parse)

    companion object {
        private val LINES = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list())

        /** Name, category, description, flavour text. */
        private data class Text(val name: String, val category: String, val description: List<String>, val flavor: List<String>)

        private val TEXT: StreamCodec<ByteBuf, Text> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Text::name,
            ByteBufCodecs.STRING_UTF8, Text::category,
            LINES, Text::description,
            LINES, Text::flavor,
            ::Text,
        )

        /** The art (icon item, player, head only) and whether it is a team badge. */
        private data class Art(val icon: String, val player: String, val playerHead: Boolean, val teamBadge: Boolean)

        private val ART: StreamCodec<ByteBuf, Art> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Art::icon,
            ByteBufCodecs.STRING_UTF8, Art::player,
            ByteBufCodecs.BOOL, Art::playerHead,
            ByteBufCodecs.BOOL, Art::teamBadge,
            ::Art,
        )
        val STREAM_CODEC: StreamCodec<ByteBuf, TrainerDisplay> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, TrainerDisplay::id,
            TEXT, { Text(it.name, it.category, it.description, it.flavor) },
            ByteBufCodecs.INT, TrainerDisplay::color,
            ART, { Art(it.icon, it.player, it.playerHead, it.teamBadge) },
            ResourceLocation.STREAM_CODEC, TrainerDisplay::rarity,
            CardEffect.STREAM_CODEC.apply(ByteBufCodecs.list()), TrainerDisplay::effects,
        ) { id, text, color, art, rarity, effects ->
            TrainerDisplay(
                id, text.name, text.category, text.description, color, art.icon, rarity, effects, art.player, art.playerHead, text.flavor,
                art.teamBadge,
            )
        }
    }
}

/** What the client needs to draw cards, tooltips and boosters. Sent on join and after /reload. */
data class CardDisplaySyncPayload(
    val rarities: List<RarityDisplay>,
    val effects: List<EffectDisplay>,
    val boosters: List<BoosterDisplay> = emptyList(),
    val trainers: List<TrainerDisplay> = emptyList(),
    val itemCards: List<TrainerDisplay> = emptyList(),
    val binderTiers: List<BinderTierDisplay> = emptyList(),
    val perks: List<PerkDisplay> = emptyList(),
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<CardDisplaySyncPayload>(parseId("card_display_sync"))
        private val RARITIES = RarityDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())
        private val EFFECTS = EffectDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())
        private val BOOSTERS = BoosterDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())
        private val TRAINERS = TrainerDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())
        private val TIERS = BinderTierDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())
        private val PERKS = PerkDisplay.STREAM_CODEC.apply(ByteBufCodecs.list())

        // More fields than StreamCodec.composite takes, so written out.
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CardDisplaySyncPayload> = StreamCodec.of(
            { buf, p ->
                RARITIES.encode(buf, p.rarities)
                EFFECTS.encode(buf, p.effects)
                BOOSTERS.encode(buf, p.boosters)
                TRAINERS.encode(buf, p.trainers)
                TRAINERS.encode(buf, p.itemCards)
                TIERS.encode(buf, p.binderTiers)
                PERKS.encode(buf, p.perks)
            },
            { buf ->
                CardDisplaySyncPayload(
                    RARITIES.decode(buf),
                    EFFECTS.decode(buf),
                    BOOSTERS.decode(buf),
                    TRAINERS.decode(buf),
                    TRAINERS.decode(buf),
                    TIERS.decode(buf),
                    PERKS.decode(buf),
                )
            },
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
    private var trainers: Map<ResourceLocation, TrainerDisplay> = emptyMap()

    @Volatile
    private var itemCards: Map<ResourceLocation, TrainerDisplay> = emptyMap()

    @Volatile
    private var binderTiers: Map<String, BinderTierDisplay> = emptyMap()

    @Volatile
    private var perks: Map<ResourceLocation, PerkDisplay> = emptyMap()

    @Volatile
    var current: CardDisplaySyncPayload = CardDisplaySyncPayload(emptyList(), emptyList())
        private set

    /** Builds display data from loaded card data. Booster covers need Cobblemon's species, so call this after they load. */
    fun fromData(set: CardDataSet): CardDisplaySyncPayload {
        val opener = BoosterOpener(set)
        val species = runCatching { SpeciesCatalog.all }.getOrDefault(emptyList())
        return CardDisplaySyncPayload(
            set.rarities.map { RarityDisplay(it.id, it.order, it.color, it.symbol, it.reveal) },
            set.effects.values.map { EffectDisplay(it.id, it.format == ValueFormat.PERCENT, it.type, it.curse) },
            set.boosters.values.map { b ->
                BoosterDisplay(b.id, b.name ?: "", b.color, b.cardCount, opener.cover(b, species)?.toString() ?: "")
            },
            set.trainerCards.values.map(::customDisplay),
            set.itemCards.values.map(::customDisplay),
            BinderTiers.all().map { BinderTierDisplay(it.id, it.name, it.color, it.pages, it.trainerSlots, it.itemSlots) },
            set.perks.values.map { p ->
                val cap = Perks.maxLevel(p)
                val strength = ModConfig.current.perks.strength
                val levels = (1..cap).map { n -> p.effectsAt(n).map { (e, v) -> CardEffect(e, v * strength) } }
                PerkDisplay(p.id, p.name ?: "", p.description ?: "", p.maxLevel, p.color ?: PERK_COLOR, levels, cap)
            },
        )
    }

    fun customDisplay(t: TrainerCardDefinition) = TrainerDisplay(
        t.id,
        t.name ?: "",
        t.category,
        t.description,
        t.color,
        t.icon?.toString() ?: "",
        t.rarity,
        t.effects.map { e -> CardEffect(e.effect, e.value) },
        t.player ?: "",
        t.playerHead,
        t.flavor,
        t.teamBadge,
    )

    fun update(payload: CardDisplaySyncPayload) {
        current = payload
        rarities = payload.rarities.associateBy { it.id }
        effects = payload.effects.associateBy { it.id }
        boosters = payload.boosters.associateBy { it.id }
        trainers = payload.trainers.associateBy { it.id }
        itemCards = payload.itemCards.associateBy { it.id }
        binderTiers = payload.binderTiers.associateBy { it.id }
        perks = payload.perks.associateBy { it.id }
    }

    /** Colour of perks that don't set their own. */
    const val PERK_COLOR = 0xFFC94A

    fun perk(id: ResourceLocation) = perks[id]

    /** A perk's name, e.g. "Fire Rate Up" (lang key `cobbleboosters.perk.<ns>.<path>`, else the file's `name`). */
    fun perkName(id: ResourceLocation): MutableComponent {
        val fallback = perks[id]?.name?.takeIf { it.isNotEmpty() } ?: id.path.split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return Component.translatableWithFallback("${CobbleBoosters.MOD_ID}.perk.${id.namespace}.${id.path}", fallback)
    }

    /** A perk's description (lang key `cobbleboosters.perk.<ns>.<path>.desc`, else the file's `description`), or null. */
    fun perkDescription(id: ResourceLocation): MutableComponent? {
        val fallback = perks[id]?.description ?: ""
        val key = "${CobbleBoosters.MOD_ID}.perk.${id.namespace}.${id.path}.desc"
        val text = Component.translatableWithFallback(key, fallback)
        return if (fallback.isEmpty() && !Language.getInstance().has(key)) null else text
    }

    /**
     * "Fire Rate Up II"; the numeral is left out for a perk with only one level. A level above what this server allows
     * (config `perks.max_level`) shows as that cap, since that is what it gives.
     */
    fun perkLine(id: ResourceLocation, level: Int): MutableComponent {
        val name = perkName(id)
        val display = perks[id] ?: return name.append(" " + roman(level))
        return if (display.maxLevel <= 1) name else name.append(" " + roman(level.coerceAtMost(display.cap)))
    }

    /** 1 to I, 4 to IV, ... (levels above 39 as digits). */
    fun roman(n: Int): String {
        if (n !in 1..39) return n.toString()
        val tens = "X".repeat(n / 10)
        val ones = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX")[n % 10]
        return tens + ones
    }

    fun binderTier(id: String) = binderTiers[id]

    fun effect(id: ResourceLocation) = effects[id]

    /**
     * The editor's draft preview: a card or booster's look from an unsaved edit, used in place of the synced one while
     * the preview draws (client render thread only; null otherwise).
     */
    var draft: Any? = null
        set(value) {
            field = value
            draftThread = if (value == null) null else Thread.currentThread()
        }

    /** The thread drawing with [draft]: in singleplayer the server thread shares this object and mustn't see it. */
    @Volatile
    private var draftThread: Thread? = null

    private fun draftNow(): Any? = draft.takeIf { draftThread === Thread.currentThread() }

    private fun draftTrainer(id: ResourceLocation) = (draftNow() as? TrainerDisplay)?.takeIf { it.id == id }

    /** [id] is drawn from the editor's draft now (its stack's effect values are the edit's, not the data's). */
    fun isDraft(id: ResourceLocation) = draftTrainer(id) != null

    fun trainer(id: ResourceLocation) = draftTrainer(id) ?: trainers[id]

    fun itemCard(id: ResourceLocation) = draftTrainer(id) ?: itemCards[id]

    fun rarity(id: ResourceLocation) = rarities[id]

    fun booster(id: ResourceLocation) = (draftNow() as? BoosterDisplay)?.takeIf { it.id == id } ?: boosters[id]

    fun rarityName(id: ResourceLocation): MutableComponent =
        Component.translatableWithFallback("${CobbleBoosters.MOD_ID}.rarity.${id.namespace}.${id.path}", id.path)

    /** e.g. "+5% Movement Speed", or for a perk its name and level. Unknown effects (removed from data) still show their id. */
    fun effectLine(id: ResourceLocation, value: Double): MutableComponent {
        if (id in perks) return perkLine(id, Perks.level(value))
        val display = effects[id]
        val text = formatValue(value, display?.percent ?: false)
        return Component.translatableWithFallback(
            "${CobbleBoosters.MOD_ID}.effect.${id.namespace}.${id.path}",
            "%s $id",
            text,
        )
    }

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
