package dev.pigalot.cobbleboosters.client.ui

import com.mojang.blaze3d.platform.NativeImage
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation

/**
 * A screen background painted once with [Paint] into a texture (one texel per GUI pixel, nearest filtering), so it
 * stays crisp pixel art at any GUI scale and costs one quad a frame. Repainted only when its key changes; [release]
 * frees the GPU texture when the screen closes.
 */
class PaintedTexture(name: String) {
    val id: ResourceLocation = parseId("painted/$name")
    private var key: Any? = null
    private var texture: DynamicTexture? = null
    private var w = 0
    private var h = 0

    fun draw(g: GuiGraphics, x: Int, y: Int, key: Any, width: Int, height: Int, paint: (ImageCanvas) -> Unit) {
        if (texture == null || key != this.key || width != w || height != h) {
            val image = NativeImage(width, height, true)
            paint(ImageCanvas(image))
            release()
            val t = DynamicTexture(image)
            Minecraft.getInstance().textureManager.register(id, t)
            texture = t
            this.key = key
            w = width
            h = height
        }
        g.blit(id, x, y, 0f, 0f, w, h, w, h)
    }

    fun release() {
        if (texture != null) Minecraft.getInstance().textureManager.release(id)
        texture = null
        key = null
    }
}
