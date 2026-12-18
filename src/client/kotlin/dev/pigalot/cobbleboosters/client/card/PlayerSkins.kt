package dev.pigalot.cobbleboosters.client.card

import net.minecraft.client.Minecraft
import net.minecraft.client.resources.DefaultPlayerSkin
import net.minecraft.client.resources.PlayerSkin
import net.minecraft.core.UUIDUtil
import net.minecraft.world.level.block.entity.SkullBlockEntity
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Skins for trainer cards about a player (`"player"` in the card's data), looked up the way player heads are: the
 * profile by name or UUID, then the skin. Until that finishes nothing is drawn; a player who can't be found (offline,
 * a typo) gets the default skin their name would have.
 */
object PlayerSkins {
    private val skins = ConcurrentHashMap<String, PlayerSkin>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private const val TIMEOUT_SECONDS = 15L

    /** The skin of [player] (a name or a UUID), or null while it is being looked up. */
    fun get(player: String): PlayerSkin? {
        skins[player]?.let { return it }
        if (asked.add(player)) {
            val uuid = runCatching { UUID.fromString(player) }.getOrNull()
            val profile = if (uuid != null) SkullBlockEntity.fetchGameProfile(uuid) else SkullBlockEntity.fetchGameProfile(player)
            profile
                .thenCompose { found ->
                    if (found.isPresent) {
                        Minecraft.getInstance().skinManager.getOrLoad(
                            found.get()
                        )
                    } else {
                        CompletableFuture.completedFuture(fallback(player, uuid))
                    }
                }
                .orTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .exceptionally { fallback(player, uuid) }
                .thenAccept { skins[player] = it }
        }
        return null
    }

    private fun fallback(name: String, uuid: UUID?): PlayerSkin = DefaultPlayerSkin.get(uuid ?: UUIDUtil.createOfflinePlayerUUID(name))

    /** Forget looked-up skins (a resource reload drops their textures). */
    fun clear() {
        skins.clear()
        asked.clear()
    }
}
