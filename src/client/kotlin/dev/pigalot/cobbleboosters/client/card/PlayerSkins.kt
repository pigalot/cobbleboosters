package dev.pigalot.cobbleboosters.client.card

import dev.pigalot.cobbleboosters.CobbleBoosters
import net.minecraft.Util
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
 * Skins for trainer cards about a player (`"player"` in the card's data).
 *
 * A player who is on the server comes straight from the server's player list (no network, and it works on offline-mode
 * servers with skin plugins). Otherwise the skin is looked up the way player heads are: the profile by name or UUID,
 * then the skin from Mojang. Until something is known nothing is drawn; after [FALLBACK_SECONDS] the default skin the
 * name would get is shown, and the real skin replaces it whenever it arrives.
 */
object PlayerSkins {
    private val skins = ConcurrentHashMap<String, PlayerSkin>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private const val FALLBACK_SECONDS = 15L

    /** New Mojang lookups per second, so a page of player cards doesn't get rate-limited. */
    private const val LOOKUPS_PER_SECOND = 4
    private var windowStart = 0L
    private var inWindow = 0

    /** The skin of [player] (a name or a UUID), or null while it is being looked up. */
    fun get(player: String): PlayerSkin? {
        val mc = Minecraft.getInstance()
        val uuid = runCatching { UUID.fromString(player) }.getOrNull()
        // On the server right now: the skin the game already has.
        mc.connection?.let { c -> (if (uuid != null) c.getPlayerInfo(uuid) else c.getPlayerInfo(player))?.skin?.let { return it } }
        skins[player]?.let { return it }
        // The head-skin lookup only works in a world; and a few new lookups per second.
        if (mc.level == null || player in asked || !takeLookup()) return null
        asked += player
        val profile = try {
            if (uuid != null) SkullBlockEntity.fetchGameProfile(uuid) else SkullBlockEntity.fetchGameProfile(player)
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.debug("Skin lookup for {} failed: {}", player, e.toString())
            CompletableFuture.completedFuture(java.util.Optional.empty())
        }
        // The real skin always wins when it comes, even after the fallback is shown.
        profile
            .thenCompose { found -> if (found.isPresent) mc.skinManager.getOrLoad(found.get()) else CompletableFuture.completedFuture(fallback(player, uuid)) }
            .thenAccept { skins[player] = it }
            .exceptionally { e ->
                CobbleBoosters.LOGGER.debug("Skin for {} failed: {}", player, e.toString())
                skins.putIfAbsent(player, fallback(player, uuid))
                null
            }
        // A download that never finishes (Mojang down): show the default skin meanwhile.
        CompletableFuture.delayedExecutor(FALLBACK_SECONDS, TimeUnit.SECONDS).execute { skins.putIfAbsent(player, fallback(player, uuid)) }
        return null
    }

    private fun takeLookup(): Boolean {
        val now = Util.getMillis()
        if (now - windowStart >= 1000) {
            windowStart = now
            inWindow = 0
        }
        if (inWindow >= LOOKUPS_PER_SECOND) return false
        inWindow++
        return true
    }

    private fun fallback(name: String, uuid: UUID?): PlayerSkin = DefaultPlayerSkin.get(uuid ?: UUIDUtil.createOfflinePlayerUUID(name))

    /** Forget looked-up skins: on joining or leaving a world (the lookup is tied to it) and on resource reload. */
    fun clear() {
        skins.clear()
        asked.clear()
    }
}
