package dev.pigalot.cobbleboosters.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.item.PokemonItemRenderer
import com.cobblemon.mod.common.item.PokemonItem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

/**
 * Draws a card face in *card pixel space*: origin top-left, x right, y down, [CardStyle.width] x [CardStyle.height].
 * Callers set up the pose so that space lands where they want (item renderer, tooltip preview, ...).
 *
 * Layers, back to front: background (type) -> art (override image or Cobblemon 3D model) -> frame (rarity) -> text.
 * A `card_full` override replaces background, art and frame with one image.
 */
object CardRenderer {
    private val modelRenderer by lazy { PokemonItemRenderer() }
    private val modelStacks = HashMap<Pair<ResourceLocation, Set<String>>, ItemStack>()

    private const val Z_BACK = -1f
    private const val Z_BACKGROUND = 0f
    private const val Z_ART = 0.2f
    // Cobblemon's GUI item transform puts the model ~1.75 model units in front of its origin; after the 0.05 depth
    // squash that is ~3.5 card pixels for a 40 px model, so the frame sits well above it and clips any overflow.
    private const val Z_MODEL = 1f
    private const val Z_FRAME = 8f
    private const val Z_TEXT = 8.5f

    fun render(
        card: CardData,
        pose: PoseStack,
        buffers: MultiBufferSource,
        light: Int,
        gui: Boolean,
        drawModel: Boolean = true,
    ) {
        val style = CardStyle
        val full = style.fullCard(card.species, card.rarity)
        if (full != null) {
            quad(pose, buffers, full, 0f, 0f, style.width, style.height, Z_BACKGROUND, 0xFFFFFF, light)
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
            renderModel(card.species, pose, buffers, light, gui)
        }

        val (frame, tintFrame) = style.frame(card.rarity)
        val frameColor = if (tintFrame) CardDisplayRegistry.rarity(card.rarity)?.color ?: 0xFFFFFF else 0xFFFFFF
        quad(pose, buffers, frame, 0f, 0f, style.width, style.height, Z_FRAME, frameColor, light)
    }

    /**
     * The card back (`cobbleboosters:textures/card/back.png`, replaceable by packs), just behind the face. Seen
     * from behind it is the nearest layer, so it covers the face; from the front it is hidden behind it.
     */
    fun renderBack(pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        quad(pose, buffers, CardStyle.BACK, 0f, 0f, CardStyle.width, CardStyle.height, Z_BACK, 0xFFFFFF, light, mirrored = true)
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

    private fun renderModel(speciesId: ResourceLocation, pose: PoseStack, buffers: MultiBufferSource, light: Int, gui: Boolean) {
        val species = PokemonSpecies.getByIdentifier(speciesId) ?: return
        val view = CardStyle.modelView(speciesId)
        val stack = modelStacks.getOrPut(speciesId to view.aspects) { PokemonItem.from(species, view.aspects) }
        val art = CardStyle.art
        val size = art.h * CardStyle.modelScale * view.scale

        pose.pushPose()
        // Unit cube (y up) of the Pokémon item -> a size x size square, bottom-centred in the art window.
        pose.translate(art.x + art.w / 2 - size / 2 + view.offsetX, art.y + art.h + view.offsetY, Z_MODEL)
        // Thin in z: Cobblemon's GUI transform pushes the model far along z, which only looks right head-on.
        pose.scale(size, -size, size * 0.05f)
        if (view.rotationY != 0f) {
            pose.translate(0.5f, 0f, 0.5f)
            pose.mulPose(Axis.YP.rotationDegrees(view.rotationY))
            pose.translate(-0.5f, 0f, -0.5f)
        }
        modelRenderer.render(stack, if (gui) ItemDisplayContext.GUI else ItemDisplayContext.GUI, pose, buffers, light, OverlayTexture.NO_OVERLAY)
        pose.popPose()
    }

    /** A textured, tinted, double-sided quad in card pixel space. */
    private fun quad(
        pose: PoseStack, buffers: MultiBufferSource, texture: ResourceLocation,
        x: Float, y: Float, w: Float, h: Float, z: Float, rgb: Int, light: Int, mirrored: Boolean = false,
    ) {
        val consumer = buffers.getBuffer(RenderType.text(texture))
        val m = pose.last().pose()
        val color = rgb or (0xFF shl 24)
        fun v(px: Float, py: Float, u: Float, vv: Float) {
            // The back is seen from behind, so flip it horizontally to read the right way round.
            consumer.addVertex(m, px, py, z).setColor(color).setUv(if (mirrored) 1f - u else u, vv).setLight(light)
        }
        // front
        v(x, y + h, 0f, 1f); v(x + w, y + h, 1f, 1f); v(x + w, y, 1f, 0f); v(x, y, 0f, 0f)
        // back (so the card shows from both sides and under any mirroring)
        v(x, y, 0f, 0f); v(x + w, y, 1f, 0f); v(x + w, y + h, 1f, 1f); v(x, y + h, 0f, 1f)
    }
}
