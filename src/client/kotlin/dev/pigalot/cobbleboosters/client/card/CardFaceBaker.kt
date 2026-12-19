package dev.pigalot.cobbleboosters.client.card

import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.Lighting
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexSorting
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.world.item.ItemStack
import org.joml.Matrix4f

/**
 * Whole card faces (background, art, plates, frame, marks, text, a still of the foil) drawn once into shared atlas
 * pages, for cards in the world: item frames, dropped cards and Card Displays. Drawing a card live switches texture a
 * dozen times or more, and every switch is a separate draw call: 100 cards cost about 12 ms a frame. Baked faces (and
 * the card back, in slot 0 of each page) share one texture per page, so a wall of cards draws in a few calls.
 */
object CardFaceBaker {
    /** Image pixels per card pixel: 192 x 264 slots for the default 64 x 88 card. */
    private const val PIXELS_PER_CARD_PIXEL = 3
    private const val COLUMNS = 10
    private const val ROWS = 7
    private const val PAGES = 3
    private const val BAKES_PER_TICK = 8

    /** A card's look: the stack (count 1; compared by item and components), text detail and language. */
    private class Key(val stack: ItemStack, val detail: Boolean, val language: String) {
        private val hash = (ItemStack.hashItemAndComponents(stack) * 31 + language.hashCode()) * 2 + if (detail) 1 else 0

        override fun hashCode() = hash

        override fun equals(other: Any?) =
            other is Key && other.detail == detail && other.language == language && ItemStack.isSameItemSameComponents(other.stack, stack)
    }

    private class Page(val id: ResourceLocation, val target: TextureTarget)

    /** Where a face is: page and slot (slot 0 of every page is the card back). */
    private data class Slot(val page: Int, val index: Int)

    private val pages = arrayOfNulls<Page>(PAGES)
    private var backBaked = BooleanArray(PAGES)

    /** Baked faces, least recently drawn first. */
    private val faces = LinkedHashMap<Key, Slot>(64, 0.75f, true)
    private val freeSlots = ArrayDeque<Slot>()
    private val queue = LinkedHashSet<Key>()

    private val slotW get() = (CardStyle.width * PIXELS_PER_CARD_PIXEL).toInt()
    private val slotH get() = (CardStyle.height * PIXELS_PER_CARD_PIXEL).toInt()

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { bakeQueued() }
    }

    /**
     * Draws [stack]'s baked face and the card back (card pixel space, as CardItemRenderer draws), or returns false
     * while it is queued (draw it live meanwhile).
     */
    fun draw(stack: ItemStack, detail: Boolean, pose: PoseStack, buffers: MultiBufferSource, light: Int): Boolean {
        val key = Key(stack.copyWithCount(1), detail, Minecraft.getInstance().languageManager.selected)
        val slot = faces[key]
        if (slot == null) {
            queue += key
            return false
        }
        val page = pages[slot.page] ?: return false
        CardRenderer.atlasCard(page.id, uv(slot.index), false, pose, buffers, light)
        CardRenderer.atlasCard(page.id, uv(0), true, pose, buffers, light)
        return true
    }

    /** A slot's texture coordinates (u0, v0 = top, u1, v1 = bottom). Render targets are stored bottom-up. */
    private fun uv(index: Int): FloatArray {
        val w = (COLUMNS * slotW).toFloat()
        val h = (ROWS * slotH).toFloat()
        val x = (index % COLUMNS) * slotW
        val y = (index / COLUMNS) * slotH
        return floatArrayOf(x / w, (h - y) / h, (x + slotW) / w, (h - y - slotH) / h)
    }

    /** Drops every bake: after a resource reload or new card data from the server (names, art, style). */
    fun clear() {
        RenderSystem.recordRenderCall {
            pages.forEachIndexed { i, page ->
                page?.let {
                    Minecraft.getInstance().textureManager.release(it.id)
                    it.target.destroyBuffers()
                }
                pages[i] = null
            }
            backBaked = BooleanArray(PAGES)
            faces.clear()
            freeSlots.clear()
            queue.clear()
        }
    }

    private fun page(i: Int): Page = pages[i] ?: run {
        val target = TextureTarget(COLUMNS * slotW, ROWS * slotH, true, Minecraft.ON_OSX)
        target.setClearColor(0f, 0f, 0f, 0f)
        target.clear(Minecraft.ON_OSX)
        val id = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "card_face_page/$i")
        Minecraft.getInstance().textureManager.register(id, TargetTexture(target))
        (1 until COLUMNS * ROWS).forEach { freeSlots.addLast(Slot(i, it)) }
        Page(id, target).also { pages[i] = it }
    }

    /** A free slot: a new one, a new page's, or the least recently drawn face's. */
    private fun takeSlot(): Slot {
        freeSlots.removeFirstOrNull()?.let { return it }
        val next = pages.indexOfFirst { it == null }
        if (next >= 0) {
            page(next)
            return freeSlots.removeFirst()
        }
        val eldest = faces.entries.first()
        faces.remove(eldest.key)
        return eldest.value
    }

    private fun bakeQueued() {
        if (queue.isEmpty()) return
        val next = queue.take(BAKES_PER_TICK)
        queue.removeAll(next.toSet())
        for (key in next) {
            if (key in faces) continue
            val slot = takeSlot()
            val ok = try {
                bake(slot, key)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Could not bake a card face", e)
                false
            }
            if (ok) faces[key] = slot else freeSlots.addFirst(slot)
        }
        // Cards still on screen ask again next frame; ones that left the screen aren't asked for.
        if (queue.size > COLUMNS * ROWS * PAGES) queue.clear()
    }

    /** Draws [key]'s face into [slot] (and the card back into slot 0 the first time). False if its art isn't ready. */
    private fun bake(slot: Slot, key: Key): Boolean {
        val mc = Minecraft.getInstance()
        val page = page(slot.page)
        val pageW = COLUMNS * slotW
        val pageH = ROWS * slotH
        page.target.bindWrite(true)
        val oldProjection = RenderSystem.getProjectionMatrix()
        val oldSorting = RenderSystem.getVertexSorting()
        RenderSystem.setProjectionMatrix(Matrix4f().setOrtho(0f, pageW.toFloat(), pageH.toFloat(), 0f, -3000f, 3000f), VertexSorting.ORTHOGRAPHIC_Z)
        val modelView = RenderSystem.getModelViewStack()
        modelView.pushMatrix()
        modelView.identity()
        RenderSystem.applyModelViewMatrix()
        val buffers = mc.renderBuffers().bufferSource()
        try {
            if (!backBaked[slot.page]) {
                drawIn(0, buffers) { pose -> CardRenderer.atlasBack(pose, buffers) }
                backBaked[slot.page] = true
            }
            CardRenderer.artMissing = false
            drawIn(slot.index, buffers) { pose ->
                Lighting.setupForFlatItems()
                CardItemRenderer.drawFace(key.stack, pose, buffers, LightTexture.FULL_BRIGHT)
                buffers.endBatch()
                Lighting.setupFor3DItems()
                CardRenderer.renderStackText(key.stack, pose, buffers, LightTexture.FULL_BRIGHT, detail = key.detail)
            }
            return !CardRenderer.artMissing
        } finally {
            modelView.popMatrix()
            RenderSystem.applyModelViewMatrix()
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting)
            mc.mainRenderTarget.bindWrite(true)
        }
    }

    /** Clears slot [index] of the bound page and draws [draw] into it, in card pixel space. */
    private fun drawIn(index: Int, buffers: MultiBufferSource.BufferSource, draw: (PoseStack) -> Unit) {
        val pageH = ROWS * slotH
        val x = (index % COLUMNS) * slotW
        val y = (index / COLUMNS) * slotH
        // Scissor is in framebuffer pixels from the bottom left.
        RenderSystem.enableScissor(x, pageH - y - slotH, slotW, slotH)
        RenderSystem.clearColor(0f, 0f, 0f, 0f)
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT or org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX)
        try {
            val pose = PoseStack()
            pose.translate(x.toFloat(), y.toFloat(), 0f)
            val scale = PIXELS_PER_CARD_PIXEL.toFloat()
            pose.scale(scale, scale, scale)
            draw(pose)
            buffers.endBatch()
        } finally {
            RenderSystem.disableScissor()
        }
    }

    private class TargetTexture(private val target: TextureTarget) : AbstractTexture() {
        override fun load(manager: ResourceManager) = Unit
        override fun getId(): Int = target.colorTextureId
        override fun releaseId() = Unit
    }
}
