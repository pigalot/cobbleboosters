package dev.pigalot.cobbleboosters.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.client.ClientSets
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.FoilPlacement
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetRules
import net.minecraft.ChatFormatting
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.locale.Language
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.item.ItemStack

/**
 * Draws a card face in *card pixel space*: origin top-left, x right, y down, [CardStyle.width] x [CardStyle.height].
 * Callers set up the pose so that space lands where they want (item renderer, tooltip preview, reveal screen).
 *
 * Layers, back to front: background (type or card colour) -> art (override image, or the Cobblemon model baked to an
 * image by [ModelArtBaker]) -> foil (masked to its area) -> dark plates -> frame (rarity colour and weight, plus an
 * untinted overlay for some weights) -> marks on the art's corners (shiny sparkle top-left, grade badge top-right, lock
 * bottom-left, rarity symbol bottom-right) -> text. Text goes through the same buffers as everything else, so cards
 * show it in hand, in item frames and in screens alike. A `card_full` override replaces background, art, plates and
 * frame with one image. Inventory icons use a simpler layout ([renderIcon]).
 */
object CardRenderer {
    private const val Z_BACK = -1f
    private const val Z_BACKGROUND = 0f
    private const val Z_ART = 0.5f
    private const val Z_FOIL = 0.75f
    private const val Z_PLATES = 0.9f
    private const val Z_FRAME = 1f
    private const val Z_OVERLAY = 1.05f
    private const val Z_MARKS = 1.2f
    private const val Z_TEXT = 1.5f

    /** Text scales that land on whole pixels in the usual views (1, 2/3, 1/2 of the font's 8 px line). */
    private val SCALES = floatArrayOf(1f, 2f / 3f, 0.5f)

    private const val KEY = 0x2B2F36
    private const val DIM = 0x9AA0A8

    private fun kindColor(kind: CustomCardKind) = when (kind) {
        CustomCardKind.TRAINER -> 0x3FB8AF
        CustomCardKind.ITEM -> 0xC9A26B
        CustomCardKind.META -> 0x9B6BE0
    }

    private fun kindGlyph(kind: CustomCardKind) = when (kind) {
        CustomCardKind.TRAINER -> CardStyle.KIND_TRAINER
        CustomCardKind.ITEM -> CardStyle.KIND_ITEM
        CustomCardKind.META -> CardStyle.KIND_META
    }

    // ---- faces --------------------------------------------------------------------------------------------------------

    fun render(
        card: CardData,
        pose: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        gui: Boolean,
        drawModel: Boolean = true,
        status: CardStatus = CardStatus.NONE,
    ) {
        val style = CardStyle
        val full = fullCard(card)
        if (full != null) {
            quad(pose, buffers, full, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
            foil(status, pose, buffers, light)
            return
        }
        val species = PokemonSpecies.getByIdentifier(card.species)
        val primaryType = types(card)?.firstOrNull()?.showdownId
        val (bg, tintBg) = style.background(primaryType)
        val bgColor = if (tintBg) style.typeColors[primaryType] ?: 0xDDDDDD else 0xFFFFFF
        quad(pose, buffers, bg, 0f, 0f, style.width, style.height, Z_BACKGROUND, bgColor, light)
        art(card, pose, buffers, light, style.art, drawModel, status, species != null)
        foil(status, pose, buffers, light)
        quad(pose, buffers, CardStyle.PLATES, 0f, 0f, style.width, style.height, Z_PLATES, 0xFFFFFF, light)
        frame(card.rarity, pose, buffers, light)
        marks(status, pose, buffers, light)
    }

    /** A form card's own texture id (`<species>_<form>`), tried before the species' textures. */
    private fun formId(card: CardData): ResourceLocation? =
        card.form?.let { ResourceLocation.fromNamespaceAndPath(card.species.namespace, "${card.species.path}_$it") }

    private fun fullCard(card: CardData): ResourceLocation? =
        formId(card)?.let { CardStyle.fullCard(it, card.rarity) } ?: CardStyle.fullCard(card.species, card.rarity)

    private fun artImage(card: CardData): ResourceLocation? =
        formId(card)?.let { CardStyle.artImage(it, card.rarity) } ?: CardStyle.artImage(card.species, card.rarity)

    /** The model aspects of the card's form (Alolan, Mega), so the art shows that form. */
    private fun formAspects(card: CardData): Set<String> = CardForms.formData(card.species, card.form)?.aspects?.toSet() ?: emptySet()

    /** The card's types: its form's, or its species' (null for an unknown species). */
    private fun types(card: CardData) =
        CardForms.formData(card.species, card.form)?.types?.toList() ?: PokemonSpecies.getByIdentifier(card.species)?.types?.toList()

    private fun art(
        card: CardData,
        pose: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        rect: Rect,
        drawModel: Boolean,
        status: CardStatus,
        known: Boolean,
    ) {
        val image = artImage(card)
        if (image != null) {
            quad(pose, buffers, image, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light)
        } else if (drawModel && !known) {
            // The species may arrive from the server later: don't keep a face baked without it.
            artMissing = true
        } else if (drawModel) {
            // Baked off-screen image of the 3D model (null for a frame or two while it is being baked).
            val baked = ModelArtBaker.art(card.species, status.shiny, formAspects(card))
            if (baked == null) artMissing = true
            baked?.let {
                // Render-target images are stored bottom-up, so flip v.
                quad(pose, buffers, it, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light, flipV = true)
            }
        }
    }

    /** The rarity frame, tinted with the rarity colour, and its untinted overlay if the weight has one (Hyper). */
    private fun frame(rarity: ResourceLocation, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val style = CardStyle
        val (frame, tint) = style.frame(rarity)
        val color = if (tint) CardDisplayRegistry.rarity(rarity)?.color ?: 0xFFFFFF else 0xFFFFFF
        quad(pose, buffers, frame, 0f, 0f, style.width, style.height, Z_FRAME, color, light)
        style.frameOverlay(rarity)?.let { quad(pose, buffers, it, 0f, 0f, style.width, style.height, Z_OVERLAY, 0xFFFFFF, light) }
    }

    /** Marks on the art's corners: shiny sparkle top-left, grade badge top-right, padlock bottom-left. */
    private fun marks(status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val a = CardStyle.art
        if (status.grade > 0) {
            val color = CardStyle.gradeBadgeColor(status.grade)
            quad(pose, buffers, CardStyle.BADGE, a.x + a.w - 14f, a.y + 1f, 13f, 9f, Z_MARKS, color, light)
        }
        if (status.locked) quad(pose, buffers, CardStyle.LOCK, a.x + 1f, a.y + a.h - 9f, 7f, 8f, Z_MARKS, 0xFFFFFF, light)
        if (status.shiny) quad(pose, buffers, CardStyle.SPARKLE, a.x + 1f, a.y + 1f, 7f, 7f, Z_MARKS, 0xFFFFFF, light)
    }

    /**
     * The foil shine: `textures/card/foil/<pattern>.png` (replaceable), tinted with the finish's colour and slowly
     * scrolling. Holo and cosmos shine on the art; reverse, etched and gold on the card around it.
     */
    private val foilTextures = HashMap<String, ResourceLocation>()

    private fun foilTexture(pattern: String): ResourceLocation = foilTextures.getOrPut(pattern) {
        ResourceLocation.tryBuild(CobbleBoosters.MOD_ID, "textures/card/foil/$pattern.png")
            ?: ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/foil/sweep.png")
    }

    private fun foil(status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        if (!status.isFoil) return
        // parseId as on the server (a bare foil name means cobbleboosters:); a malformed id or pattern from data
        // falls back to the plain sweep rather than throwing every frame.
        val type = runCatching { parseId(status.foil) }.getOrNull()?.let { CardDataManager.economy.foils[it] }
        val pattern = type?.pattern ?: "sweep"
        val texture = foilTexture(pattern)
        val color = type?.color ?: 0xFFFFFF
        val shift = (Util.getMillis() % 4000L) / 4000f
        val s = CardStyle
        val a = s.art
        val regions = when (type?.placement ?: FoilPlacement.ART) {
            FoilPlacement.BODY -> listOf(
                Rect(0f, 0f, s.width, a.y),
                Rect(0f, a.y + a.h, s.width, s.height - a.y - a.h),
                Rect(0f, a.y, a.x, a.h),
                Rect(a.x + a.w, a.y, s.width - a.x - a.w, a.h),
            )
            FoilPlacement.ART -> listOf(a)
        }
        for (r in regions) {
            quad(
                pose, buffers, texture, r.x, r.y, r.w, r.h, Z_FOIL, color, light, uShift = shift,
                u0 = r.x / s.width, v0 = r.y / s.height, u1 = (r.x + r.w) / s.width, v1 = (r.y + r.h) / s.height,
            )
        }
    }

    /** A trainer, item or meta card face: background (card colour) -> art (image or icon item) -> plates -> frame. */
    fun renderTrainer(
        card: TrainerCardData,
        pose: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        drawArt: Boolean = true,
        kind: CustomCardKind = CustomCardKind.TRAINER,
        status: CardStatus = CardStatus.NONE,
    ) {
        val style = CardStyle
        style.trainerFull(card.trainer, kind.id)?.let {
            quad(pose, buffers, it, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
            foil(status, pose, buffers, light)
            return
        }
        val display = kind.display(card.trainer)
        val (bg, tint) = style.trainerBackground(card.trainer, kind.id)
        quad(pose, buffers, bg, 0f, 0f, style.width, style.height, Z_BACKGROUND, if (tint) display?.color ?: 0x8FA3B8 else 0xFFFFFF, light)
        if (drawArt) trainerArt(card, kind, pose, buffers, light, style.art)
        foil(status, pose, buffers, light)
        quad(pose, buffers, CardStyle.PLATES, 0f, 0f, style.width, style.height, Z_PLATES, 0xFFFFFF, light)
        frame(card.rarity, pose, buffers, light)
        marks(status, pose, buffers, light)
        val n = style.name
        quad(pose, buffers, kindGlyph(kind), n.x + n.w - 7f, n.y + 1.5f, 7f, 7f, Z_MARKS, kindColor(kind), light)
    }

    /** Set when a card was drawn without art that is still being baked (CardFaceBaker then doesn't keep that bake). */
    var artMissing = false

    /** Set when a card drew a player's skin, which can change (the default skin first, the real one later). */
    var playerArtDrawn = false

    /** Part of a baked atlas page (CardFaceBaker) as the whole card, in card pixel space: a face, or the back. */
    fun atlasCard(texture: ResourceLocation, uv: FloatArray, back: Boolean, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        // The back is seen from behind: mirrored by swapping its u range.
        val (u0, u1) = if (back) uv[2] to uv[0] else uv[0] to uv[2]
        val z = if (back) Z_BACK else Z_BACKGROUND
        quad(pose, buffers, texture, 0f, 0f, CardStyle.width, CardStyle.height, z, 0xFFFFFF, light, u0 = u0, v0 = uv[1], u1 = u1, v1 = uv[3])
    }

    /** The card back, unmirrored, for CardFaceBaker's atlas pages (it mirrors it when drawing). */
    fun atlasBack(pose: PoseStack, buffers: MultiBufferSource) {
        quad(pose, buffers, CardStyle.BACK, 0f, 0f, CardStyle.width, CardStyle.height, Z_BACKGROUND, 0xFFFFFF, LightTexture.FULL_BRIGHT)
    }

    private fun trainerArt(card: TrainerCardData, kind: CustomCardKind, pose: PoseStack, buffers: MultiBufferSource, light: Int, rect: Rect) {
        val image = CardStyle.trainerArt(card.trainer, kind.id)
        if (image != null) {
            quad(pose, buffers, image, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light)
        } else {
            val display = kind.display(card.trainer)
            // A card about a player shows their skin; otherwise the icon item.
            val baked = if (!display?.player.isNullOrEmpty()) {
                playerArtDrawn = true
                ModelArtBaker.playerArt(display.player, display.playerHead)
            } else {
                display?.iconId?.let(ModelArtBaker::itemArt)
            }
            if (baked == null && (display?.iconId != null || !display?.player.isNullOrEmpty())) artMissing = true
            baked?.let { quad(pose, buffers, it, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light, flipV = true) }
        }
    }

    /**
     * The 16 px inventory icon: no plates, text or foil, which don't read at that size. The art is larger, the rarity
     * colour runs along the bottom under a dark keyline, and trainer, item and meta cards show their kind glyph.
     */
    fun renderIcon(
        card: CardData?,
        custom: Pair<TrainerCardData, CustomCardKind>?,
        pose: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        drawArt: Boolean,
        status: CardStatus,
    ) {
        val style = CardStyle
        val iconArt = Rect(3f, 10f, 58f, 58f * style.art.h / style.art.w)
        val rarity: ResourceLocation
        if (card != null) {
            val full = fullCard(card)
            if (full != null) {
                quad(pose, buffers, full, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
                return
            }
            val species = PokemonSpecies.getByIdentifier(card.species)
            val type = types(card)?.firstOrNull()?.showdownId
            val (bg, tintBg) = style.background(type)
            quad(pose, buffers, bg, 0f, 0f, style.width, style.height, Z_BACKGROUND, if (tintBg) style.typeColors[type] ?: 0xDDDDDD else 0xFFFFFF, light)
            art(card, pose, buffers, light, iconArt, drawArt, status, species != null)
            rarity = card.rarity
        } else {
            val (data, kind) = custom ?: return
            style.trainerFull(data.trainer, kind.id)?.let {
                quad(pose, buffers, it, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
                return
            }
            val (bg, tint) = style.trainerBackground(data.trainer, kind.id)
            quad(
                pose, buffers, bg, 0f, 0f, style.width, style.height, Z_BACKGROUND,
                if (tint) {
                    kind.display(
                        data.trainer
                    )?.color ?: 0x8FA3B8
                } else {
                    0xFFFFFF
                },
                light
            )
            if (drawArt) trainerArt(data, kind, pose, buffers, light, iconArt)
            quad(pose, buffers, kindGlyph(kind), 4f, 4f, 14f, 14f, Z_MARKS, kindColor(kind), light)
            rarity = data.rarity
        }
        val rarityColor = CardDisplayRegistry.rarity(rarity)?.color ?: 0xAAAAAA
        quad(pose, buffers, CardStyle.SOLID, 3f, style.height - 19f, style.width - 6f, 2f, Z_PLATES, KEY, light)
        quad(pose, buffers, CardStyle.SOLID, 3f, style.height - 17f, style.width - 6f, 14f, Z_PLATES, rarityColor, light)
        frame(rarity, pose, buffers, light)
    }

    /**
     * The card back (`cobbleboosters:textures/card/back.png`, replaceable by packs), just behind the face. Seen
     * from behind it is the nearest layer, so it covers the face; from the front it is hidden behind it.
     */
    fun renderBack(pose: PoseStack, buffers: MultiBufferSource, light: Int, facingViewer: Boolean = false) {
        quad(pose, buffers, CardStyle.BACK, 0f, 0f, CardStyle.width, CardStyle.height, Z_BACK, 0xFFFFFF, light, mirrored = !facingViewer)
    }

    // ---- text ----------------------------------------------------------------------------------------------------------

    private class Text(val pose: PoseStack, val buffers: MultiBufferSource, val font: Font, val light: Int)

    private enum class Align { LEFT, CENTER, RIGHT }

    /**
     * Draws [text] in [rect] at the largest of [SCALES] (up to [maxScale]) that fits; if none fits, at the smallest,
     * cut with "...". Returns the width drawn, in card pixels.
     */
    private fun draw(t: Text, text: Component, rect: Rect, color: Int, align: Align = Align.LEFT, shadow: Boolean = true, maxScale: Float = 2f / 3f): Float {
        val font = t.font
        val width = font.width(text).toFloat()
        var scale = SCALES.firstOrNull { it <= maxScale && width * it <= rect.w && font.lineHeight * it <= rect.h + 1f }
        var seq: FormattedCharSequence = text.visualOrderText
        var drawnWidth = width
        if (scale == null) {
            scale = SCALES.last()
            val room = (rect.w / scale).toInt()
            val ellipsis = "..."
            val cut = font.substrByWidth(text, room - font.width(ellipsis))
            val visual = Language.getInstance().getVisualOrder(cut)
            seq = FormattedCharSequence.composite(visual, Component.literal(ellipsis).withStyle(text.style).visualOrderText)
            drawnWidth = font.width(seq).toFloat()
        }
        val w = drawnWidth * scale
        val x = when (align) {
            Align.LEFT -> rect.x
            Align.CENTER -> rect.x + (rect.w - w) / 2
            Align.RIGHT -> rect.x + rect.w - w
        }
        val y = rect.y + (rect.h - font.lineHeight * scale) / 2 + scale
        drawSeq(t, seq, x, y, scale, color, shadow)
        return w
    }

    private fun drawSeq(t: Text, seq: FormattedCharSequence, x: Float, y: Float, scale: Float, color: Int, shadow: Boolean = true) {
        t.pose.pushPose()
        t.pose.translate(x, y, Z_TEXT)
        t.pose.scale(scale, scale, 1f)
        t.font.drawInBatch(seq, 0f, 0f, color or (0xFF shl 24), shadow, t.pose.last().pose(), t.buffers, Font.DisplayMode.NORMAL, 0, t.light)
        t.pose.popPose()
    }

    /** Grade number on its badge (the art's top-right corner). */
    private fun statusText(t: Text, status: CardStatus) {
        if (status.grade <= 0) return
        val a = CardStyle.art
        draw(t, Component.literal("${status.grade}"), Rect(a.x + a.w - 13f, a.y + 2f, 11f, 7f), 0x3A2A00, Align.CENTER, shadow = false)
    }

    /** The rarity symbol on a small dark chip at the art's bottom-right corner. Returns the chip's left edge. */
    private fun raritySymbol(t: Text, rarity: ResourceLocation): Float {
        val a = CardStyle.art
        val r = CardDisplayRegistry.rarity(rarity) ?: return a.x + a.w - 1f
        if (r.symbol.isEmpty()) return a.x + a.w - 1f
        val text = Component.literal(r.symbol)
        val scale = 0.5f
        val w = t.font.width(text) * scale
        val x = a.x + a.w - w - 3f
        val y = a.y + a.h - 7f
        quad(t.pose, t.buffers, CardStyle.SOLID, x - 2f, y - 1f, w + 3f, 6f, Z_MARKS, KEY, t.light)
        drawSeq(t, text.visualOrderText, x, y + 0.5f, scale, r.color, shadow = false)
        return x - 2f
    }

    /** A set card's number ("003/020") in the set's colour, on a chip left of the rarity symbol ending at [right]. */
    private fun setNumber(t: Text, card: CardData, right: Float) {
        val set = ClientSets.get(card.set) ?: return
        val number = SetRules.number(set, card) ?: return
        val text = Component.literal(String.format(java.util.Locale.ROOT, "%03d/%03d", number, set.size))
        val scale = 0.4f
        val w = t.font.width(text) * scale
        val a = CardStyle.art
        val x = right - w - 3f
        val y = a.y + a.h - 6.5f
        quad(t.pose, t.buffers, CardStyle.SOLID, x - 1.5f, y - 1f, w + 2.5f, 5f, Z_MARKS, KEY, t.light)
        drawSeq(t, text.visualOrderText, x, y + 0.3f, scale, set.def.color, shadow = false)
    }

    /** A type colour lightened towards white so dark types (Dragon, Ghost, Poison) read on the dark plate. */
    private fun typeText(rgb: Int): Int {
        fun ch(shift: Int) = ((rgb shr shift) and 0xFF).let { it + ((255 - it) * 0.35f).toInt() }
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /**
     * A Pokémon card's text: name and dex number; types; the effects (long ones wrap onto spare rows, "+N more" when
     * there are more than fit); the rarity symbol and grade number on the art. [detail] false (item frames) leaves
     * out the effects, which can't be read at that size.
     */
    fun renderText(card: CardData, status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, font: Font, light: Int, detail: Boolean = true) {
        val style = CardStyle
        if (fullCard(card) != null) return
        val t = Text(pose, buffers, font, light)
        val species = PokemonSpecies.getByIdentifier(card.species)
        val name = style.name
        var numberW = 0f
        if (species != null) {
            numberW =
                draw(
                    t,
                    Component.literal(String.format(java.util.Locale.ROOT, "#%03d", species.nationalPokedexNumber)),
                    name,
                    DIM,
                    Align.RIGHT,
                    maxScale = 0.5f
                )
        }
        draw(t, CardForms.name(card), Rect(name.x, name.y, name.w - numberW - 2f, name.h), style.textColor)

        val info = style.info
        if (species != null) {
            val types = Component.empty()
            (types(card) ?: species.types).forEachIndexed { i, type ->
                if (i > 0) types.append(Component.literal(" / ").withStyle { it.withColor(DIM) })
                types.append(type.displayName.copy().withStyle { it.withColor(typeText(style.typeColors[type.showdownId] ?: 0xDDDDDD)) })
            }
            draw(t, types, Rect(info.x, info.y, info.w, 6f), style.textColor)
        }
        setNumber(t, card, raritySymbol(t, card.rarity))
        statusText(t, status)
        if (!detail) return

        // Effects on up to three rows: with more effects than rows, two effects and "+N more"; with fewer, long
        // effects wrap onto the spare rows.
        val rows = 3
        val scale = 0.5f
        val width = (info.w / scale).toInt()
        val m = CardStatus.multiplier(status) * CardDataManager.economy.formMultiplier(card.form)
        val effects = card.effects
        val out = mutableListOf<Pair<FormattedCharSequence, Int>>()
        if (effects.size > rows) {
            effects.take(rows - 1).forEach { e ->
                val s = e.scaled(m)
                out += fitRow(font, CardDisplayRegistry.effectLine(s.effect, s.value), width) to CardStatusText.effectColor(e.effect)
            }
            out += Component.literal("+${effects.size - (rows - 1)} more").visualOrderText to DIM
        } else {
            var spare = rows - effects.size
            effects.forEach { e ->
                val s = e.scaled(m)
                val line = CardDisplayRegistry.effectLine(s.effect, s.value)
                val split = font.split(line, width)
                val use = minOf(split.size, 1 + spare)
                spare -= use - 1
                split.take(use).forEachIndexed { i, s ->
                    val last = i == use - 1 && split.size > use
                    out +=
                        (if (last) FormattedCharSequence.composite(s, Component.literal("...").visualOrderText) else s) to CardStatusText.effectColor(e.effect)
                }
            }
        }
        out.take(rows).forEachIndexed { i, (seq, color) -> drawSeq(t, seq, info.x, info.y + 8f + i * 5.5f + scale, scale, color) }
    }

    private fun fitRow(font: Font, text: Component, width: Int): FormattedCharSequence {
        if (font.width(text) <= width) return text.visualOrderText
        val cut = font.substrByWidth(text, width - font.width("..."))
        return FormattedCharSequence.composite(Language.getInstance().getVisualOrder(cut), Component.literal("...").visualOrderText)
    }

    /** A trainer, item or meta card's text: name; category heading; the description, wrapped (not in item frames). */
    fun renderTrainerText(
        card: TrainerCardData,
        kind: CustomCardKind,
        status: CardStatus,
        pose: PoseStack,
        buffers: MultiBufferSource,
        font: Font,
        light: Int,
        detail: Boolean = true,
    ) {
        val style = CardStyle
        if (style.trainerFull(card.trainer, kind.id) != null) return
        val t = Text(pose, buffers, font, light)
        val display = kind.display(card.trainer)
        val name = style.name
        draw(t, TrainerCardItem.name(card.trainer, kind), Rect(name.x, name.y, name.w - 9f, name.h), style.textColor)

        val info = style.info
        val category = TrainerCardItem.categoryText(display?.category ?: kind.defaultCategory)
        draw(t, category.copy().withStyle { it.withColor(kindColor(kind)) }, Rect(info.x, info.y, info.w, 6f), style.textColor)
        raritySymbol(t, card.rarity)
        statusText(t, status)
        if (!detail) return
        // Description: wrapped at half size; the last line that fits ends in "..." if there is more.
        val scale = 0.5f
        val lineH = 5f
        val width = (info.w / scale).toInt()
        val description = display?.description.orEmpty().flatMap { font.split(TrainerCardItem.textOrKey(it), width) }
        // Then the flavour text, in italics and dimmer, like a card's flavour line. It keeps up to two lines of room;
        // a description too long for the rest ends in "...".
        val flavor = display?.flavor.orEmpty().flatMap { font.split(TrainerCardItem.textOrKey(it).copy().withStyle(ChatFormatting.ITALIC), width) }
        val room = ((info.h - 8f) / lineH).toInt().coerceAtLeast(0)
        // Flavour gets what the description leaves, at least two lines, but never all of it while there is a description.
        val flavorRoom = if (description.isEmpty()) {
            minOf(flavor.size, room)
        } else {
            minOf(flavor.size, maxOf(room - description.size, minOf(2, room - 1))).coerceAtLeast(0)
        }
        fun fit(lines: List<FormattedCharSequence>, n: Int) = lines.take(n).mapIndexed { i, line ->
            if (i == n - 1 && lines.size > n) FormattedCharSequence.composite(line, Component.literal("...").visualOrderText) else line
        }
        val shown = fit(description, room - flavorRoom).map { it to 0xD8DCE2 } + fit(flavor, flavorRoom).map { it to 0xA4AAB4 }
        shown.forEachIndexed { i, (seq, color) -> drawSeq(t, seq, info.x, info.y + 8f + i * lineH + scale, scale, color) }
    }

    /** Text for any card stack, for callers with a pose and buffers (world, preview, reveal). */
    fun renderStackText(stack: ItemStack, pose: PoseStack, buffers: MultiBufferSource, light: Int, detail: Boolean = true) {
        val font = Minecraft.getInstance().font
        val status = CardStatus.of(stack)
        stack.get(ModComponents.CARD)?.let { renderText(it, status, pose, buffers, font, light, detail) }
        for (kind in CustomCardKind.entries) {
            stack.get(kind.component)?.let { renderTrainerText(it, kind, status, pose, buffers, font, light, detail) }
        }
    }

    // ---- quads ---------------------------------------------------------------------------------------------------------

    /** A textured, tinted, double-sided quad in card pixel space; [u0]..[v1] pick part of the texture. */
    private fun quad(
        pose: PoseStack,
        buffers: MultiBufferSource,
        texture: ResourceLocation,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        z: Float,
        rgb: Int,
        light: Int,
        mirrored: Boolean = false,
        flipV: Boolean = false,
        uShift: Float = 0f,
        u0: Float = 0f,
        v0: Float = 0f,
        u1: Float = 1f,
        v1: Float = 1f,
    ) {
        val consumer = buffers.getBuffer(RenderType.text(texture))
        val m = pose.last().pose()
        val color = rgb or (0xFF shl 24)
        fun v(px: Float, py: Float, u: Float, vv: Float) {
            // The back is seen from behind, so flip it horizontally to read the right way round.
            consumer.addVertex(m, px, py, z).setColor(color)
                .setUv((if (mirrored) 1f - u else u) + uShift, if (flipV) 1f - vv else vv).setLight(light)
        }
        // front
        v(x, y + h, u0, v1)
        v(x + w, y + h, u1, v1)
        v(x + w, y, u1, v0)
        v(x, y, u0, v0)
        // back (so the card shows from both sides and under any mirroring)
        v(x, y, u0, v0)
        v(x + w, y, u1, v0)
        v(x + w, y + h, u1, v1)
        v(x, y + h, u0, v1)
    }
}
