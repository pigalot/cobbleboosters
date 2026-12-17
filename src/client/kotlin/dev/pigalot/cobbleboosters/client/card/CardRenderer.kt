package dev.pigalot.cobbleboosters.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.FormattedCharSequence

/**
 * Draws a card face in *card pixel space*: origin top-left, x right, y down, [CardStyle.width] x [CardStyle.height].
 * Callers set up the pose so that space lands where they want (item renderer, tooltip preview, reveal screen).
 *
 * Layers, back to front: background (type or card colour) -> art (override image, or the Cobblemon model baked to an
 * image by [ModelArtBaker]) -> foil (masked to its area) -> dark plates -> frame (rarity colour and weight) -> status
 * marks (grade badge, lock, shiny sparkle) -> text. Text goes through the same buffers as everything else, so cards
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
    private const val Z_MARKS = 1.2f
    private const val Z_TEXT = 1.5f

    /** Text scales that land on whole pixels in the usual views (1, 2/3, 1/2 of the font's 8 px line). */
    private val SCALES = floatArrayOf(1f, 2f / 3f, 0.5f)

    private const val KIND_TRAINER = 0x3FB8AF
    private const val KIND_ITEM = 0xC9A26B
    private const val KIND_META = 0x9B6BE0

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
        val full = style.fullCard(card.species, card.rarity)
        if (full != null) {
            quad(pose, buffers, full, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
            foil(status, pose, buffers, light)
            return
        }
        val species = PokemonSpecies.getByIdentifier(card.species)
        val primaryType = species?.primaryType?.showdownId
        val (bg, tintBg) = style.background(primaryType)
        val bgColor = if (tintBg) style.typeColors[primaryType] ?: 0xDDDDDD else 0xFFFFFF
        quad(pose, buffers, bg, 0f, 0f, style.width, style.height, Z_BACKGROUND, bgColor, light)
        art(card, pose, buffers, light, style.art, drawModel, status, species != null)
        foil(status, pose, buffers, light)
        quad(pose, buffers, CardStyle.PLATES, 0f, 0f, style.width, style.height, Z_PLATES, 0xFFFFFF, light)
        frame(card.rarity, status, pose, buffers, light)
        marks(status, pose, buffers, light)
    }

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
        val image = CardStyle.artImage(card.species, card.rarity)
        if (image != null) {
            quad(pose, buffers, image, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light)
        } else if (drawModel && known) {
            // Baked off-screen image of the 3D model (null for a frame or two while it is being baked).
            ModelArtBaker.art(card.species, status.shiny)?.let { baked ->
                // Render-target images are stored bottom-up, so flip v.
                quad(pose, buffers, baked, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light, flipV = true)
            }
        }
    }

    /** The rarity frame; a Gold finish recolours it gold. */
    private fun frame(rarity: ResourceLocation, status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val style = CardStyle
        val (frame, tint) = style.frame(rarity)
        val gold = status.isFoil && foilPattern(status) == "gold"
        val color = when {
            gold -> 0xE8B93A
            tint -> CardDisplayRegistry.rarity(rarity)?.color ?: 0xFFFFFF
            else -> 0xFFFFFF
        }
        quad(pose, buffers, frame, 0f, 0f, style.width, style.height, Z_FRAME, color, light)
    }

    /** Grade badge on the top-right corner, padlock bottom-left, a sparkle in the art's corner for shiny cards. */
    private fun marks(status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val style = CardStyle
        if (status.grade > 0) {
            val color = when {
                status.grade >= 10 -> 0xE8B93A
                status.grade == 9 -> 0xC8CCD4
                else -> 0xC08850
            }
            quad(pose, buffers, CardStyle.BADGE, style.width - 15f, 1f, 13f, 9f, Z_MARKS, color, light)
        }
        if (status.locked) quad(pose, buffers, CardStyle.LOCK, 4f, style.height - 9f, 5f, 6f, Z_MARKS, 0x4FD1C5, light)
        if (status.shiny) quad(pose, buffers, CardStyle.SPARKLE, style.art.x + 1f, style.art.y + 1f, 5f, 5f, Z_MARKS, 0xFFE45C, light)
    }

    private fun foilPattern(status: CardStatus): String {
        val type = dev.pigalot.cobbleboosters.data.CardDataManager.economy.foils[ResourceLocation.parse(status.foil)]
        return type?.pattern ?: "sweep"
    }

    /**
     * The foil shine: `textures/card/foil/<pattern>.png` (replaceable), tinted with the finish's colour and slowly
     * scrolling. Holo and cosmos shine on the art; reverse, etched and gold on the card around it.
     */
    private fun foil(status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        if (!status.isFoil) return
        val type = dev.pigalot.cobbleboosters.data.CardDataManager.economy.foils[ResourceLocation.parse(status.foil)]
        val pattern = type?.pattern ?: "sweep"
        val texture = ResourceLocation.fromNamespaceAndPath("cobbleboosters", "textures/card/foil/$pattern.png")
        val color = type?.color ?: 0xFFFFFF
        val shift = (net.minecraft.Util.getMillis() % 4000L) / 4000f
        val s = CardStyle
        val a = s.art
        val regions = when (pattern) {
            "reverse", "etched", "gold" -> listOf(
                Rect(0f, 0f, s.width, a.y),
                Rect(0f, a.y + a.h, s.width, s.height - a.y - a.h),
                Rect(0f, a.y, a.x, a.h),
                Rect(a.x + a.w, a.y, s.width - a.x - a.w, a.h),
            )
            else -> listOf(a)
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
        frame(card.rarity, status, pose, buffers, light)
        marks(status, pose, buffers, light)
    }

    private fun trainerArt(card: TrainerCardData, kind: CustomCardKind, pose: PoseStack, buffers: MultiBufferSource, light: Int, rect: Rect) {
        val image = CardStyle.trainerArt(card.trainer, kind.id)
        if (image != null) {
            quad(pose, buffers, image, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light)
        } else {
            kind.display(card.trainer)?.iconId?.let(ModelArtBaker::itemArt)?.let { baked ->
                quad(pose, buffers, baked, rect.x, rect.y, rect.w, rect.h, Z_ART, 0xFFFFFF, light, flipV = true)
            }
        }
    }

    /**
     * The 16 px inventory icon: no plates or text, which can't be read at that size. The art is larger, the rarity
     * colour runs along the bottom, a kind pip sits top-left on trainer, item and meta cards.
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
            val full = style.fullCard(card.species, card.rarity)
            if (full != null) {
                quad(pose, buffers, full, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
                return
            }
            val species = PokemonSpecies.getByIdentifier(card.species)
            val type = species?.primaryType?.showdownId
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
            val pip = when (kind) {
                CustomCardKind.TRAINER -> KIND_TRAINER
                CustomCardKind.ITEM -> KIND_ITEM
                CustomCardKind.META -> KIND_META
            }
            quad(pose, buffers, CardStyle.SOLID, 5f, 5f, 10f, 10f, Z_MARKS, pip, light)
            rarity = data.rarity
        }
        val rarityColor = CardDisplayRegistry.rarity(rarity)?.color ?: 0xAAAAAA
        quad(pose, buffers, CardStyle.SOLID, 3f, style.height - 17f, style.width - 6f, 14f, Z_PLATES, rarityColor, light)
        frame(rarity, status, pose, buffers, light)
        if (status.isFoil) foil(status, pose, buffers, light)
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
     * Draws [text] in [rect] at the largest of [SCALES] that fits; if none fits, at the smallest, cut with "...".
     * Returns the width drawn, in card pixels.
     */
    private fun draw(t: Text, text: Component, rect: Rect, color: Int, align: Align = Align.LEFT, shadow: Boolean = true, maxScale: Float = 1f): Float {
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
            val visual = net.minecraft.locale.Language.getInstance().getVisualOrder(cut)
            seq = FormattedCharSequence.composite(visual, Component.literal(ellipsis).withStyle(text.style).visualOrderText)
            drawnWidth = room.toFloat()
        }
        val w = drawnWidth * scale
        val x = when (align) {
            Align.LEFT -> rect.x
            Align.CENTER -> rect.x + (rect.w - w) / 2
            Align.RIGHT -> rect.x + rect.w - w
        }
        val y = rect.y + (rect.h - font.lineHeight * scale) / 2 + scale
        t.pose.pushPose()
        t.pose.translate(x, y, Z_TEXT)
        t.pose.scale(scale, scale, 1f)
        font.drawInBatch(seq, 0f, 0f, color or (0xFF shl 24), shadow, t.pose.last().pose(), t.buffers, Font.DisplayMode.NORMAL, 0, t.light)
        t.pose.popPose()
        return w
    }

    /** Grade number on its badge. */
    private fun statusText(t: Text, status: CardStatus) {
        if (status.grade <= 0) return
        val s = CardStyle
        draw(t, Component.literal("${status.grade}"), Rect(s.width - 14f, 2f, 11f, 7f), 0x3A2A00, Align.CENTER, shadow = false, maxScale = 2f / 3f)
    }

    /** A Pokémon card's text: name and dex number; types and rarity; the first three effects. */
    fun renderText(card: CardData, status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, font: Font, light: Int) {
        val style = CardStyle
        if (style.fullCard(card.species, card.rarity) != null) return
        val t = Text(pose, buffers, font, light)
        val species = PokemonSpecies.getByIdentifier(card.species)
        // The grade badge sits on the name bar's right end; the dex number and name keep clear of it.
        val name = if (status.grade > 0) Rect(style.name.x, style.name.y, style.name.w - 12f, style.name.h) else style.name
        // Dex number on the right of the name bar, small; the name fills the rest.
        var numberW = 0f
        if (species != null) {
            numberW = draw(t, Component.literal("#%03d".format(species.nationalPokedexNumber)), name, 0x9AA0A8, Align.RIGHT, maxScale = 0.5f)
        }
        draw(t, species?.translatedName ?: Component.literal(card.species.path), Rect(name.x, name.y, name.w - numberW - 2f, name.h), style.textColor)

        val info = style.info
        // Line 1: types in their colours, the rarity symbol on the right.
        val rarity = CardDisplayRegistry.rarity(card.rarity)
        var symbolW = 0f
        if (rarity != null && rarity.symbol.isNotEmpty()) {
            symbolW = draw(t, Component.literal(rarity.symbol), Rect(info.x, info.y, info.w, 6f), rarity.color, Align.RIGHT, maxScale = 2f / 3f)
        }
        if (species != null) {
            val types = Component.empty()
            species.types.forEachIndexed { i, type ->
                if (i > 0) types.append(Component.literal(" / ").withStyle { it.withColor(0x9AA0A8) })
                types.append(type.displayName.copy().withStyle { it.withColor(style.typeColors[type.showdownId] ?: 0xDDDDDD) })
            }
            draw(t, types, Rect(info.x, info.y, info.w - symbolW - 3f, 6f), style.textColor, maxScale = 2f / 3f)
        }
        // Lines 2-4: the first effects, small, in their category colours.
        val m = CardStatus.multiplier(status)
        card.effects.take(3).forEachIndexed { i, e ->
            val line = CardDisplayRegistry.effectLine(e.effect, e.value * m)
            draw(t, line, Rect(info.x, info.y + 8f + i * 5.5f, info.w, 4.5f), CardStatusText.effectColor(e.effect), maxScale = 0.5f)
        }
        if (card.effects.size >
            3
        ) {
            draw(t, Component.literal("+${card.effects.size - 3} more"), Rect(info.x, info.y + 8f + 3 * 5.5f, info.w, 4.5f), 0x9AA0A8, maxScale = 0.5f)
        }
        statusText(t, status)
    }

    /** A trainer, item or meta card's text: name and kind pip; heading and rarity; the description, wrapped. */
    fun renderTrainerText(
        card: TrainerCardData,
        kind: CustomCardKind,
        status: CardStatus,
        pose: PoseStack,
        buffers: MultiBufferSource,
        font: Font,
        light: Int
    ) {
        val style = CardStyle
        if (style.trainerFull(card.trainer, kind.id) != null) return
        val t = Text(pose, buffers, font, light)
        val display = kind.display(card.trainer)
        val name = if (status.grade > 0) Rect(style.name.x, style.name.y, style.name.w - 12f, style.name.h) else style.name
        val pip = when (kind) {
            CustomCardKind.TRAINER -> KIND_TRAINER
            CustomCardKind.ITEM -> KIND_ITEM
            CustomCardKind.META -> KIND_META
        }
        quad(pose, buffers, CardStyle.SOLID, name.x + name.w - 4f, name.y + 3f, 4f, 4f, Z_TEXT, pip, light)
        draw(t, dev.pigalot.cobbleboosters.card.TrainerCardItem.name(card.trainer, kind), Rect(name.x, name.y, name.w - 7f, name.h), style.textColor)

        val info = style.info
        val rarity = CardDisplayRegistry.rarity(card.rarity)
        var symbolW = 0f
        if (rarity != null && rarity.symbol.isNotEmpty()) {
            symbolW = draw(t, Component.literal(rarity.symbol), Rect(info.x, info.y, info.w, 6f), rarity.color, Align.RIGHT, maxScale = 2f / 3f)
        }
        val category = dev.pigalot.cobbleboosters.card.TrainerCardItem.categoryText(display?.category ?: kind.defaultCategory)
        // The category alone: the kind pip on the name bar already says trainer, item or meta.
        val heading = category
        draw(t, heading.copy().withStyle { it.withColor(pip) }, Rect(info.x, info.y, info.w - symbolW - 3f, 6f), style.textColor, maxScale = 2f / 3f)
        // Description: wrapped at half size; the last line that fits ends in "..." if there is more.
        val scale = 0.5f
        val lineH = 5f
        val lines = display?.description.orEmpty().flatMap {
            font.split(dev.pigalot.cobbleboosters.card.TrainerCardItem.textOrKey(it), (info.w / scale).toInt())
        }
        val room = ((info.h - 8f) / lineH).toInt()
        lines.take(room).forEachIndexed { i, line ->
            val y = info.y + 8f + i * lineH
            val last = i == room - 1 && lines.size > room
            val seq = if (last) {
                FormattedCharSequence.composite(line, Component.literal("...").visualOrderText)
            } else {
                line
            }
            pose.pushPose()
            pose.translate(info.x, y + scale, Z_TEXT)
            pose.scale(scale, scale, 1f)
            font.drawInBatch(seq, 0f, 0f, 0xFFD8DCE2.toInt(), true, pose.last().pose(), buffers, Font.DisplayMode.NORMAL, 0, light)
            pose.popPose()
        }
        statusText(t, status)
    }

    /** Text for any card stack, for callers with a pose and buffers (world, preview, reveal). */
    fun renderStackText(stack: net.minecraft.world.item.ItemStack, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val font = Minecraft.getInstance().font
        val status = CardStatus.of(stack)
        stack.get(dev.pigalot.cobbleboosters.registry.ModComponents.CARD)?.let { renderText(it, status, pose, buffers, font, light) }
        for (kind in CustomCardKind.entries) {
            stack.get(kind.component)?.let { renderTrainerText(it, kind, status, pose, buffers, font, light) }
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
