package dev.pigalot.cobbleboosters.client.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.client.render.item.PokemonItemRenderer
import com.cobblemon.mod.common.item.PokemonItem
import com.mojang.blaze3d.pipeline.TextureTarget
import com.mojang.blaze3d.platform.Lighting
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.ByteBufferBuilder
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexSorting
import com.mojang.math.Axis
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.minecraft.Util
import net.minecraft.client.Minecraft
import net.minecraft.client.model.PlayerModel
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.AbstractTexture
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import org.joml.Matrix4f

/**
 * Renders each species' Cobblemon model once into an off-screen image (transparent background, framed for the
 * card's art window) and hands out that image as a texture. Cards then draw the art as a flat picture: it sits in
 * the card surface, is clipped to the window, lit the same everywhere, and is cheap to draw in big binders.
 *
 * Baking happens on the client tick (never mid-frame), a few per tick. Until an image is ready, [art] returns null.
 * Images are dropped on resource reload and when the cache is full (least recently used first).
 */
object ModelArtBaker {
    /** Bake resolution per card pixel of the art window. 52x40 window -> 208x160 image. */
    private const val PIXELS_PER_CARD_PIXEL = 4
    private const val MAX_CACHED = 256
    private const val BAKES_PER_TICK = 6

    /**
     * [item] true: [species] is an item id drawn as a flat icon (trainer card art) instead of a Pokémon. [player]: a
     * player's skin instead ([head]: just the head).
     */
    private data class Key(
        val species: ResourceLocation,
        val view: ModelView,
        val w: Int,
        val h: Int,
        val item: Boolean = false,
        val player: String? = null,
        val head: Boolean = false,
        /** The skin drawn: a different skin (the real one after the default) is a different bake. */
        val skin: ResourceLocation? = null,
    )

    private class Baked(val id: ResourceLocation, val target: TextureTarget)

    private val cache = object : LinkedHashMap<Key, Baked>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Baked>): Boolean {
            if (size <= MAX_CACHED) return false
            release(eldest.value)
            return true
        }
    }

    /** Waiting bakes, with when each was last asked for. Cards on screen ask every frame. */
    private val queue = LinkedHashMap<Key, Long>()

    /**
     * Keys that failed or had nothing to bake, with when. Retried after [RETRY_MS] (species can arrive from the server
     * after the first frame), not every frame, so a broken model can't spam the log.
     */
    private val failed = HashMap<Key, Long>()
    private const val RETRY_MS = 30_000L

    /** A queued bake nobody has asked for in this long is dropped: that card has left the screen. */
    private const val STALE_MS = 2000L
    private val renderer by lazy { PokemonItemRenderer() }
    private val buffers by lazy { MultiBufferSource.immediate(ByteBufferBuilder(1 shl 20)) }
    private var counter = 0

    /** Texture ids of released bakes, reused so the set of ids (and the render types made for them) stays bounded. */
    private val freeIds = ArrayDeque<ResourceLocation>()

    fun register() {
        ClientTickEvents.END_CLIENT_TICK.register { bakeQueued() }
    }

    /**
     * The baked art for [species] ([shiny]: the shiny model; [aspects]: more model aspects, such as a form's), or null
     * while it is still queued.
     */
    fun art(species: ResourceLocation, shiny: Boolean = false, aspects: Set<String> = emptySet()): ResourceLocation? {
        val art = CardStyle.art
        val base = CardStyle.modelView(species)
        val extra = if (shiny) aspects + "shiny" else aspects
        val view = if (extra.isEmpty()) base else base.copy(aspects = base.aspects + extra)
        val key = Key(species, view, (art.w * PIXELS_PER_CARD_PIXEL).toInt(), (art.h * PIXELS_PER_CARD_PIXEL).toInt())
        return lookup(key)
    }

    private fun lookup(key: Key): ResourceLocation? {
        cache[key]?.let { return it.id }
        val now = Util.getMillis()
        val failedAt = failed[key]
        if (failedAt == null || now - failedAt > RETRY_MS) queue[key] = now
        return null
    }

    /** The baked icon of [item] (for trainer card art), or null while it is still queued. */
    fun itemArt(item: ResourceLocation): ResourceLocation? {
        val art = CardStyle.art
        val key = Key(item, ModelView(), (art.w * PIXELS_PER_CARD_PIXEL).toInt(), (art.h * PIXELS_PER_CARD_PIXEL).toInt(), item = true)
        return lookup(key)
    }

    /** The baked figure (or head) of [player]'s skin, for trainer cards about a player; null while it is coming. */
    fun playerArt(player: String, head: Boolean): ResourceLocation? {
        // Not queued until the skin is known, so a slow lookup isn't counted as a failed bake.
        val skin = PlayerSkins.get(player) ?: return null
        val art = CardStyle.art
        val w = (art.w * PIXELS_PER_CARD_PIXEL).toInt()
        val h = (art.h * PIXELS_PER_CARD_PIXEL).toInt()
        return lookup(Key(PLAYER_ID, ModelView(), w, h, player = player, head = head, skin = skin.texture()))
    }

    private val playerModels = HashMap<Boolean, PlayerModel<LivingEntity>>()

    private val PLAYER_ID = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "player")

    /** Players are drawn at 15/16 of their model's size, as the game's player renderer does. */
    private const val PLAYER_SCALE = 0.9375f

    private fun playerModel(slim: Boolean): PlayerModel<LivingEntity> = playerModels.getOrPut(slim) {
        // Models start as babies (big head, small body); the player renderer sets this for each player.
        PlayerModel<LivingEntity>(Minecraft.getInstance().entityModels.bakeLayer(if (slim) ModelLayers.PLAYER_SLIM else ModelLayers.PLAYER), slim).also {
            it.young = false
        }
    }

    /**
     * Draws [skin] as a standing figure filling the art window's height, turned a little (or just the head, larger),
     * the way the inventory screen draws the player.
     */
    private fun renderPlayer(skin: PlayerSkin, head: Boolean, w: Int, h: Int) {
        val model = playerModel(skin.model() == PlayerSkin.Model.SLIM)
        val pose = PoseStack()
        // Blocks to pixels: the whole figure (about 1.9 blocks) or the head (half a block) fills most of the height.
        val scale = if (head) h * 0.6f / (0.5f * PLAYER_SCALE) else h * 0.92f / (2f * PLAYER_SCALE)
        // Feet at the bottom; for a head, its middle (a quarter block above the neck) at the middle.
        val feetY = if (head) h / 2f + (1.501f + 0.25f) * PLAYER_SCALE * scale else h * 0.98f
        pose.translate(w / 2f, feetY, 50f)
        pose.scale(scale, scale, -scale)
        pose.mulPose(Axis.ZP.rotationDegrees(180f))
        // As the inventory screen turns the player: facing the camera, a little to one side.
        pose.mulPose(Axis.YP.rotationDegrees(-25f))
        pose.scale(-1f, -1f, 1f)
        pose.scale(PLAYER_SCALE, PLAYER_SCALE, PLAYER_SCALE)
        pose.translate(0f, -1.501f, 0f)
        Lighting.setupForEntityInInventory()
        try {
            val buffer = buffers.getBuffer(RenderType.entityTranslucent(skin.texture()))
            if (head) {
                model.head.render(pose, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)
                model.hat.render(pose, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)
            } else {
                model.renderToBuffer(pose, buffer, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)
            }
            buffers.endBatch()
        } finally {
            Lighting.setupFor3DItems()
        }
    }

    fun clear() {
        PlayerSkins.clear()
        playerModels.clear()
        RenderSystem.recordRenderCall {
            cache.values.forEach(::release)
            cache.clear()
            queue.clear()
            failed.clear()
        }
    }

    private fun release(baked: Baked) {
        Minecraft.getInstance().textureManager.release(baked.id)
        baked.target.destroyBuffers()
        freeIds.addLast(baked.id)
    }

    private fun bakeQueued() {
        if (queue.isEmpty()) return
        val now = Util.getMillis()
        queue.values.removeIf { now - it > STALE_MS }
        // Newest requests first: what the player is looking at now.
        val next = queue.entries.sortedByDescending { it.value }.take(BAKES_PER_TICK).map { it.key }
        for (key in next) {
            queue.remove(key)
            if (key in cache) continue
            val baked = try {
                bake(key)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Could not bake card art for {}", key.species, e)
                null
            }
            if (baked != null) {
                cache[key] = baked
                failed.remove(key)
            } else {
                failed[key] = now
            }
        }
    }

    private fun bake(key: Key): Baked? {
        val skin = key.player?.let { p -> PlayerSkins.get(p)?.takeIf { it.texture() == key.skin } ?: return null }
        val species = if (key.item || skin != null) null else PokemonSpecies.getByIdentifier(key.species) ?: return null
        val itemStack = if (key.item) {
            val item = BuiltInRegistries.ITEM.getOptional(key.species).orElse(null) ?: return null
            ItemStack(item)
        } else {
            null
        }
        val mc = Minecraft.getInstance()
        val (w, h) = key.w to key.h

        val target = TextureTarget(w, h, true, Minecraft.ON_OSX)
        target.setClearColor(0f, 0f, 0f, 0f)
        target.clear(Minecraft.ON_OSX)
        target.bindWrite(true)

        val oldProjection = RenderSystem.getProjectionMatrix()
        val oldSorting = RenderSystem.getVertexSorting()
        RenderSystem.setProjectionMatrix(Matrix4f().setOrtho(0f, w.toFloat(), h.toFloat(), 0f, -3000f, 3000f), VertexSorting.ORTHOGRAPHIC_Z)
        val modelView = RenderSystem.getModelViewStack()
        modelView.pushMatrix()
        modelView.identity()
        RenderSystem.applyModelViewMatrix()

        var ok = false
        try {
            if (skin != null) {
                renderPlayer(skin, key.head, w, h)
            } else if (itemStack != null) {
                // Flat item icon, centred, filling most of the window height (same as GuiGraphics.renderItem).
                val size = h * 0.8f
                val pose = PoseStack()
                pose.translate(w / 2f, h / 2f, 100f)
                pose.scale(size, -size, size)
                val model = mc.itemRenderer.getModel(itemStack, null, null, 0)
                if (!model.usesBlockLight()) Lighting.setupForFlatItems()
                mc.itemRenderer.render(itemStack, ItemDisplayContext.GUI, false, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, model)
                buffers.endBatch()
                Lighting.setupFor3DItems()
            } else {
                val view = key.view
                val size = h * CardStyle.modelScale * view.scale
                val scale = w / CardStyle.art.w // image pixels per card pixel
                val pose = PoseStack()
                // Same framing as the art window: a size x size unit cube, bottom-centred.
                pose.translate(w / 2f - size / 2f + view.offsetX * scale, h + view.offsetY * scale, 0f)
                pose.scale(size, -size, size)
                if (view.rotationY != 0f) {
                    pose.translate(0.5f, 0f, 0.5f)
                    pose.mulPose(Axis.YP.rotationDegrees(view.rotationY))
                    pose.translate(-0.5f, 0f, -0.5f)
                }
                val stack = PokemonItem.from(species!!, view.aspects)
                renderer.render(stack, ItemDisplayContext.GUI, pose, buffers, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY)
                buffers.endBatch()
            }
            ok = true
        } finally {
            modelView.popMatrix()
            RenderSystem.applyModelViewMatrix()
            RenderSystem.setProjectionMatrix(oldProjection, oldSorting)
            mc.mainRenderTarget.bindWrite(true)
            if (!ok) {
                // A model that throws mid-render: drop its half-built vertices (so they don't land in the next bake)
                // and free the render target, which would otherwise leak on every retry.
                try {
                    buffers.endBatch()
                } catch (_: Exception) {
                    // The broken model again; its vertices are dropped either way.
                }
                target.destroyBuffers()
            }
        }

        val id = freeIds.removeFirstOrNull() ?: ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "card_art_baked/${counter++}")
        mc.textureManager.register(id, TargetTexture(target))
        return Baked(id, target)
    }

    /** Exposes a render target's colour buffer as a normal texture. */
    private class TargetTexture(private val target: TextureTarget) : AbstractTexture() {
        override fun load(manager: ResourceManager) = Unit
        override fun getId(): Int = target.colorTextureId
        override fun releaseId() = Unit // the target owns the GL texture; destroyed in release()
    }
}
