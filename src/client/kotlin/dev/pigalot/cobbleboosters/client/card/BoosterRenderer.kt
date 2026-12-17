package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.vertex.PoseStack
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack

/**
 * Draws booster packs, in *pack pixel space* ([CardStyle.boosterWidth] x [CardStyle.boosterHeight], y down).
 *
 * - A pack image from a resource pack (`<ns>:textures/cobbleboosters/booster/<name>.png`) replaces the whole face.
 * - Otherwise: the wrapper tinted with the booster's colour, the cover Pokémon (baked model art) in the window,
 *   then the overlay (crimped ends, shine; not tinted).
 */
object BoosterRenderer : BuiltinItemRendererRegistry.DynamicItemRenderer {
    /** A species' `card_art/<species>/booster.png`, used as the cover (looked up like a rarity-specific art image). */
    private val COVER_ART: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "booster")

    override fun render(stack: ItemStack, mode: ItemDisplayContext, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val id = stack.get(ModComponents.BOOSTER) ?: return
        val style = CardStyle
        pose.pushPose()
        val scale = 1f / style.boosterHeight
        pose.translate((1f - style.boosterWidth * scale) / 2f, 1f, 0.5f)
        pose.scale(scale, -scale, scale * 0.1f)
        renderFace(id, pose, buffers, light)
        if (mode != ItemDisplayContext.GUI) {
            // Back: plain wrapper, just behind the face.
            val color = CardDisplayRegistry.booster(id)?.color ?: 0x8A8A8A
            quad(pose, buffers, style.BOOSTER_WRAPPER, 0f, 0f, style.boosterWidth, style.boosterHeight, -1f, color, light, mirrored = true)
        }
        pose.popPose()
    }

    fun renderFace(id: ResourceLocation, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val style = CardStyle
        style.boosterImage(id)?.let {
            quad(pose, buffers, it, 0f, 0f, style.boosterWidth, style.boosterHeight, 0f, 0xFFFFFF, light)
            return
        }
        val display = CardDisplayRegistry.booster(id)
        quad(pose, buffers, style.BOOSTER_WRAPPER, 0f, 0f, style.boosterWidth, style.boosterHeight, 0f, display?.color ?: 0x8A8A8A, light)
        display?.coverId?.let { cover ->
            val art = style.boosterArt
            val image = style.artImage(cover, COVER_ART) ?: ModelArtBaker.art(cover)
            if (image != null) {
                quad(pose, buffers, image, art.x, art.y, art.w, art.h, 0.5f, 0xFFFFFF, light, flipV = image.path.startsWith("card_art_baked/"))
            }
        }
        quad(pose, buffers, style.BOOSTER_OVERLAY, 0f, 0f, style.boosterWidth, style.boosterHeight, 1f, 0xFFFFFF, light)
    }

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
    ) {
        val consumer = buffers.getBuffer(RenderType.text(texture))
        val m = pose.last().pose()
        val color = rgb or (0xFF shl 24)
        fun v(px: Float, py: Float, u: Float, vv: Float) {
            consumer.addVertex(m, px, py, z).setColor(color)
                .setUv(if (mirrored) 1f - u else u, if (flipV) 1f - vv else vv).setLight(light)
        }
        v(x, y + h, 0f, 1f)
        v(x + w, y + h, 1f, 1f)
        v(x + w, y, 1f, 0f)
        v(x, y, 0f, 0f)
        v(x, y, 0f, 0f)
        v(x + w, y, 1f, 0f)
        v(x + w, y + h, 1f, 1f)
        v(x, y + h, 0f, 1f)
    }
}
