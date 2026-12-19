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
    private const val PAGES = 4

    /** A face drawn this recently isn't replaced: with more cards on screen than slots, the rest are drawn live. */
    private const val IN_USE_MS = 2_000L
    private const val BAKES_PER_TICK = 8

    /** A face that couldn't be baked (art failing, an error) waits this long before another try; it is drawn live. */
    private const val RETRY_MS = 30_000L

    /** Faces showing a player's skin are baked again after this long, so a real skin replaces the default one. */
    private const val PLAYER_ART_MS = 30_000L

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

    /** Counters for the client test: faces baked, and draws that fell back to live drawing. */
    var baked = 0
    var missed = 0
    var noSlot = 0
    var failedBakes = 0

    /** Client test: fewer faces than the atlas holds, to reach the "atlas full" path without hundreds of cards. */
    var faceLimitForTest: Int? = null

    /** For the client test: faces held, and how many were drawn in the last [IN_USE_MS]. */
    fun usage(): String {
        val now = System.currentTimeMillis()
        return "held ${faces.size}, in use ${faces.keys.count {
            now - (lastDrawn[it] ?: 0L) < IN_USE_MS
        }}, pages ${pages.count { it != null }}, free ${freeSlots.size}"
    }

    /** When each baked face was last drawn. */
    private val lastDrawn = HashMap<Key, Long>()

    /** When a face showing a player's skin was baked. */
    private val playerArtBakedAt = HashMap<Key, Long>()

    /** Keys that couldn't be baked, with when. */
    private val failed = HashMap<Key, Long>()

    /** Keys waiting for a slot (all in use), with when; kept small: entries older than [IN_USE_MS] are dropped. */
    private val deferred = HashMap<Key, Long>()

    /** Faces bake through their own buffers, so a bake that throws can't leave vertices in the game's. */
    private val buffers by lazy { MultiBufferSource.immediate(com.mojang.blaze3d.vertex.ByteBufferBuilder(1 shl 20)) }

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
        val now = System.currentTimeMillis()
        if (slot == null) {
            missed++
            val failedAt = failed[key]
            val deferredAt = deferred[key]
            if ((failedAt == null || now - failedAt > RETRY_MS) && (deferredAt == null || now - deferredAt > IN_USE_MS)) queue += key
            return false
        }
        playerArtBakedAt[key]?.let { if (now - it > PLAYER_ART_MS) queue += key }
        lastDrawn[key] = now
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
            failed.clear()
            deferred.clear()
            playerArtBakedAt.clear()
            lastDrawn.clear()
        }
    }

    private fun page(i: Int): Page = pages[i] ?: run {
        // No depth buffer: layers are drawn back to front.
        val target = TextureTarget(COLUMNS * slotW, ROWS * slotH, false, Minecraft.ON_OSX)
        target.setClearColor(0f, 0f, 0f, 0f)
        target.clear(Minecraft.ON_OSX)
        val id = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "card_face_page/$i")
        Minecraft.getInstance().textureManager.register(id, TargetTexture(target))
        (1 until COLUMNS * ROWS).forEach { freeSlots.addLast(Slot(i, it)) }
        Page(id, target).also { pages[i] = it }
    }

    /**
     * A free slot: a new one, a new page's, or the least recently drawn face's, unless that one is still on screen
     * (null: everything baked is in use, so this card is drawn live instead of thrashing the atlas).
     */
    private fun takeSlot(now: Long): Slot? {
        val limited = faceLimitForTest?.let { faces.size >= it } == true
        if (!limited) freeSlots.removeFirstOrNull()?.let { return it }
        val next = pages.indexOfFirst { it == null }
        if (next >= 0 && !limited) {
            page(next)
            return freeSlots.removeFirst()
        }
        val eldest = faces.entries.first()
        if (now - (lastDrawn[eldest.key] ?: 0L) < IN_USE_MS) return null
        faces.remove(eldest.key)
        playerArtBakedAt.remove(eldest.key)
        lastDrawn.remove(eldest.key)
        return eldest.value
    }

    private fun bakeQueued() {
        if (deferred.isNotEmpty()) {
            val now = System.currentTimeMillis()
            deferred.values.removeIf { now - it > IN_USE_MS }
        }
        if (queue.isEmpty()) return
        val next = queue.take(BAKES_PER_TICK)
        queue.removeAll(next.toSet())
        val now = System.currentTimeMillis()
        for (key in next) {
            // A player-skin face due again is baked into its own slot afresh.
            val rebake = playerArtBakedAt[key]?.let { now - it > PLAYER_ART_MS } == true
            if (key in faces && !rebake) continue
            val slot = faces[key] ?: takeSlot(now) ?: run {
                // No slot to spare: try this one again later, drawn live meanwhile.
                noSlot++
                deferred[key] = now
                null
            } ?: continue
            val ok = try {
                bake(slot, key)
            } catch (e: Exception) {
                if (key !in failed) CobbleBoosters.LOGGER.error("Could not bake a card face", e)
                false
            }
            if (ok) {
                baked++
                faces[key] = slot
                failed.remove(key)
                deferred.remove(key)
                if (CardRenderer.playerArtDrawn) playerArtBakedAt[key] = now else playerArtBakedAt.remove(key)
            } else {
                faces.remove(key)
                playerArtBakedAt.remove(key)
                lastDrawn.remove(key)
                freeSlots.addFirst(slot)
                failedBakes++
                failed[key] = now
            }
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
        var done = false
        try {
            if (!backBaked[slot.page]) {
                drawIn(0, buffers) { pose -> CardRenderer.atlasBack(pose, buffers) }
                backBaked[slot.page] = true
            }
            CardRenderer.artMissing = false
            CardRenderer.playerArtDrawn = false
            drawIn(slot.index, buffers) { pose ->
                Lighting.setupForFlatItems()
                CardItemRenderer.drawFace(key.stack, pose, buffers, LightTexture.FULL_BRIGHT)
                buffers.endBatch()
                Lighting.setupFor3DItems()
                CardRenderer.renderStackText(key.stack, pose, buffers, LightTexture.FULL_BRIGHT, detail = key.detail)
            }
            done = true
            return !CardRenderer.artMissing
        } finally {
            if (!done) {
                // Drop whatever a failed draw left half-built.
                try {
                    buffers.endBatch()
                } catch (_: Exception) {
                    // Dropped either way.
                }
            }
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
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_COLOR_BUFFER_BIT, Minecraft.ON_OSX)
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
