package dev.pigalot.cobbleboosters.client

import com.google.gson.GsonBuilder
import com.google.gson.annotations.SerializedName
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.gui.screens.Screen
import java.nio.file.Files

/** Client settings in `config/cobbleboosters-client.json` (created with defaults, read at startup). */
class ClientConfig {
    enum class Preview {
        @SerializedName("always")
        ALWAYS,

        @SerializedName("shift")
        SHIFT,

        @SerializedName("never")
        NEVER,
    }

    /** Show the large card picture in card tooltips: always, only while Shift is held, or never. */
    @SerializedName("card_preview")
    var cardPreview = Preview.SHIFT

    /** Size of the large card picture (1.0 = 64x88 GUI pixels). */
    @SerializedName("card_preview_scale")
    var cardPreviewScale = 1.5f

    /** Draw the 3D Pokémon on card icons in inventories. Turn off if big binders lag. */
    @SerializedName("models_in_inventory")
    var modelsInInventory = true

    /** Show a small card icon after the name of wild Pokémon that cards drew in (lure spawns). */
    @SerializedName("lured_icon")
    var luredIcon = true

    companion object {
        private val GSON = GsonBuilder().setPrettyPrinting().create()

        @Volatile
        var current = ClientConfig()
            private set

        /** Whether the large card picture shows in a tooltip right now. */
        fun previewShown(): Boolean = when (current.cardPreview) {
            Preview.ALWAYS -> true
            Preview.SHIFT -> Screen.hasShiftDown()
            Preview.NEVER -> false
        }

        private val path get() = FabricLoader.getInstance().configDir.resolve("${CobbleBoosters.MOD_ID}-client.json")

        /** Uses [config] from now on and writes it to the file (the settings screen). */
        /** Uses [config] from now on and writes it to the file; false if the file couldn't be written. */
        fun save(config: ClientConfig): Boolean {
            current = config
            return runCatching { Files.writeString(path, GSON.toJson(config)) }
                .onFailure { CobbleBoosters.LOGGER.warn("Could not write {}: {}", path, it.message) }
                .isSuccess
        }

        /** A copy to edit (the settings screen edits a copy and saves it on Done). */
        fun copy(): ClientConfig = GSON.fromJson(GSON.toJson(current), ClientConfig::class.java)

        fun load() {
            val path = path
            current = try {
                if (Files.exists(path)) {
                    Files.newBufferedReader(path).use { GSON.fromJson(it, ClientConfig::class.java) } ?: ClientConfig()
                } else {
                    ClientConfig()
                }
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Could not read {}, using defaults: {}", path, e.message)
                ClientConfig()
            }
            // A value the file can't express (a typo in card_preview) comes back null from Gson: use the default.
            @Suppress("SENSELESS_COMPARISON")
            if (current.cardPreview == null) current.cardPreview = Preview.SHIFT
            runCatching { Files.writeString(path, GSON.toJson(current)) }
                .onFailure { CobbleBoosters.LOGGER.warn("Could not write {}: {}", path, it.message) }
        }
    }
}
