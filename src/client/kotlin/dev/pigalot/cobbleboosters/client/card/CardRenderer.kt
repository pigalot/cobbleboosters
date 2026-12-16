package dev.pigalot.cobbleboosters.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/**
 * Draws a card face in *card pixel space*: origin top-left, x right, y down, [CardStyle.width] x [CardStyle.height].
 * Callers set up the pose so that space lands where they want (item renderer, tooltip preview, ...).
 *
 * Layers, back to front: background (type) -> art (override image, or the Cobblemon model baked to an image by
 * [ModelArtBaker]) -> frame (rarity) -> text. All layers are flat pictures in the card plane.
 * A `card_full` override replaces background, art and frame with one image.
 */
object CardRenderer {
    private const val Z_BACK = -1f
    private const val Z_BACKGROUND = 0f
    private const val Z_ART = 0.5f
    private const val Z_FRAME = 1f
    private const val Z_TEXT = 1.5f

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

        val art = style.art
        val image = style.artImage(card.species, card.rarity)
        if (image != null) {
            quad(pose, buffers, image, art.x, art.y, art.w, art.h, Z_ART, 0xFFFFFF, light)
        } else if (drawModel && species != null) {
            // Baked off-screen image of the 3D model (null for a frame or two while it is being baked).
            ModelArtBaker.art(card.species, status.shiny)?.let { baked ->
                // Render-target images are stored bottom-up, so flip v.
                quad(pose, buffers, baked, art.x, art.y, art.w, art.h, Z_ART, 0xFFFFFF, light, flipV = true)
            }
        }

        val (frame, tintFrame) = style.frame(card.rarity)
        val frameColor = if (tintFrame) CardDisplayRegistry.rarity(card.rarity)?.color ?: 0xFFFFFF else 0xFFFFFF
        quad(pose, buffers, frame, 0f, 0f, style.width, style.height, Z_FRAME, frameColor, light)
        foil(status, pose, buffers, light)
    }

    /**
     * The foil shine: `textures/card/foil/<pattern>.png` (replaceable), tinted with the finish's `shine` colour and
     * slowly scrolling. Reverse holo shines behind the art (the card body), the others over the art, etched and gold
     * over the whole card.
     */
    private fun foil(status: CardStatus, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        if (!status.isFoil) return
        val type = dev.pigalot.cobbleboosters.data.CardDataManager.economy.foils[ResourceLocation.parse(status.foil)]
        val pattern = type?.pattern ?: "sweep"
        val texture = ResourceLocation.fromNamespaceAndPath("cobbleboosters", "textures/card/foil/$pattern.png")
        val z = when (pattern) {
            "reverse" -> (Z_BACKGROUND + Z_ART) / 2
            "etched", "gold" -> Z_FRAME + 0.2f
            else -> (Z_ART + Z_FRAME) / 2
        }
        val shift = (net.minecraft.Util.getMillis() % 4000L) / 4000f
        val style = CardStyle
        quad(pose, buffers, texture, 0f, 0f, style.width, style.height, z, type?.color ?: 0xFFFFFF, light, uShift = shift)
    }

    /** A trainer card face: background (trainer colour) -> art (image or icon item) -> rarity frame. */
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

        val art = style.art
        if (drawArt) {
            val image = style.trainerArt(card.trainer, kind.id)
            if (image != null) {
                quad(pose, buffers, image, art.x, art.y, art.w, art.h, Z_ART, 0xFFFFFF, light)
            } else {
                display?.iconId?.let(ModelArtBaker::itemArt)?.let { baked ->
                    quad(pose, buffers, baked, art.x, art.y, art.w, art.h, Z_ART, 0xFFFFFF, light, flipV = true)
                }
            }
        }
        val (frame, tintFrame) = style.frame(card.rarity)
        val frameColor = if (tintFrame) CardDisplayRegistry.rarity(card.rarity)?.color ?: 0xFFFFFF else 0xFFFFFF
        quad(pose, buffers, frame, 0f, 0f, style.width, style.height, Z_FRAME, frameColor, light)
        foil(status, pose, buffers, light)
    }

    /** Trainer card text for GUI previews: name, rarity symbol, category and description. */
    fun renderTrainerText(card: TrainerCardData, graphics: GuiGraphics, font: Font, kind: CustomCardKind = CustomCardKind.TRAINER) {
        val style = CardStyle
        if (style.trainerFull(card.trainer, kind.id) != null) return
        val display = kind.display(card.trainer)
        val pose = graphics.pose()
        pose.pushPose()
        pose.translate(0f, 0f, Z_TEXT)
        fitText(graphics, font, dev.pigalot.cobbleboosters.card.TrainerCardItem.name(card.trainer, kind), style.name, style.textColor, center = false)
        val rarity = CardDisplayRegistry.rarity(card.rarity)
        if (rarity != null && rarity.symbol.isNotEmpty()) {
            fitText(graphics, font, Component.literal(rarity.symbol), style.raritySymbol, rarity.color, center = false, shadow = true)
        }
        val info = style.info
        val category = dev.pigalot.cobbleboosters.card.TrainerCardItem.categoryText(display?.category ?: kind.defaultCategory)
        val heading = if (kind != CustomCardKind.TRAINER) {
            category
        } else {
            Component.translatableWithFallback("card.cobbleboosters.trainer_heading", "Trainer · %s", category)
        }
        fitText(graphics, font, heading, Rect(info.x, info.y, info.w, 6f), style.textColor, center = false)
        // Description: small wrapped lines under the category.
        val scale = 0.5f
        var y = info.y + 8f
        for (line in display?.description.orEmpty()) {
            for (wrapped in font.split(dev.pigalot.cobbleboosters.card.TrainerCardItem.textOrKey(line), (info.w / scale).toInt())) {
                if (y + font.lineHeight * scale > info.y + info.h) break
                pose.pushPose()
                pose.translate(info.x, y, 0f)
                pose.scale(scale, scale, 1f)
                graphics.drawString(font, wrapped, 0, 0, style.textColor or (0xFF shl 24), false)
                pose.popPose()
                y += font.lineHeight * scale
            }
        }
        pose.popPose()
    }

    /**
     * The card back (`cobbleboosters:textures/card/back.png`, replaceable by packs), just behind the face. Seen
     * from behind it is the nearest layer, so it covers the face; from the front it is hidden behind it.
     */
    fun renderBack(pose: PoseStack, buffers: MultiBufferSource, light: Int, facingViewer: Boolean = false) {
        quad(pose, buffers, CardStyle.BACK, 0f, 0f, CardStyle.width, CardStyle.height, Z_BACK, 0xFFFFFF, light, mirrored = !facingViewer)
    }

    /** Grade plate (top right of the art) and lock mark for GUI previews. */
    fun renderStatusText(status: CardStatus, graphics: GuiGraphics, font: Font) {
        if (status.grade == 0 && !status.locked) return
        val style = CardStyle
        val art = style.art
        val pose = graphics.pose()
        pose.pushPose()
        pose.translate(0f, 0f, Z_TEXT)
        if (status.grade > 0) {
            val text = Component.literal(status.grade.toString())
            val w = 9f
            val x = art.x + art.w - w - 1f
            val y = art.y + 1f
            graphics.fill(x.toInt(), y.toInt(), (x + w).toInt(), (y + 7f).toInt(), 0xE0F5D76E.toInt())
            fitText(graphics, font, text, Rect(x + 1f, y + 1f, w - 2f, 5f), 0x3A2A00, center = true)
        }
        if (status.locked) fitText(graphics, font, Component.literal("🔒"), Rect(art.x + 1f, art.y + 1f, 6f, 6f), 0xFF5555, center = false, shadow = true)
        pose.popPose()
    }

    /** Text layer for GUI previews: name, rarity symbol, dex number and types. */
    fun renderText(card: CardData, graphics: GuiGraphics, font: Font) {
        val style = CardStyle
        val species = PokemonSpecies.getByIdentifier(card.species)
        if (style.fullCard(card.species, card.rarity) != null) return
        val pose = graphics.pose()
        pose.pushPose()
        pose.translate(0f, 0f, Z_TEXT)

        val name = species?.translatedName ?: Component.literal(card.species.path)
        fitText(graphics, font, name, style.name, style.textColor, center = false)

        val rarity = CardDisplayRegistry.rarity(card.rarity)
        if (rarity != null && rarity.symbol.isNotEmpty()) {
            fitText(graphics, font, Component.literal(rarity.symbol), style.raritySymbol, rarity.color, center = false, shadow = true)
        }

        if (species != null) {
            val types = species.types.joinToString(" / ") { it.displayName.string }
            val info = Component.literal("#%03d  %s".format(species.nationalPokedexNumber, types))
            fitText(graphics, font, info, Rect(style.info.x, style.info.y, style.info.w, 6f), style.textColor, center = false)
        }
        pose.popPose()
    }

    private fun fitText(graphics: GuiGraphics, font: Font, text: Component, rect: Rect, color: Int, center: Boolean, shadow: Boolean = false) {
        val width = font.width(text).toFloat()
        val scale = minOf(rect.h / font.lineHeight, if (width > 0) rect.w / width else 1f)
        val pose = graphics.pose()
        pose.pushPose()
        val x = if (center) rect.x + (rect.w - width * scale) / 2 else rect.x
        pose.translate(x, rect.y + (rect.h - font.lineHeight * scale) / 2, 0f)
        pose.scale(scale, scale, 1f)
        graphics.drawString(font, text, 0, 0, color or (0xFF shl 24), shadow)
        pose.popPose()
    }

    /** A textured, tinted, double-sided quad in card pixel space. */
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
        v(x, y + h, 0f, 1f)
        v(x + w, y + h, 1f, 1f)
        v(x + w, y, 1f, 0f)
        v(x, y, 0f, 0f)
        // back (so the card shows from both sides and under any mirroring)
        v(x, y, 0f, 0f)
        v(x + w, y, 1f, 0f)
        v(x + w, y + h, 1f, 1f)
        v(x, y + h, 0f, 1f)
    }
}
