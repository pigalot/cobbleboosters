package dev.pigalot.cobbleboosters.economy

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

/**
 * Server -> client: the economy files as raw JSON (settings, and id -> json maps for finishes, meta cards and binder
 * add-ons). The client parses them with the same code as the server, so costs and multipliers always match.
 */
data class EconomySyncPayload(val settings: String, val foils: String, val metaCards: String, val addons: String) : CustomPacketPayload {
    override fun type() = TYPE

    /** Parses this into economy data (client side), validating rarities against the synced rarity list. */
    fun toEconomy(): EconomyData {
        fun map(s: String): Map<ResourceLocation, JsonElement> =
            JsonParser.parseString(s).asJsonObject.entrySet().associate { (k, v) -> ResourceLocation.parse(k) to v }
        val rarities = CardDisplayRegistry.current.rarities.map { it.id }.toSet()
        return EconomyData.build(JsonParser.parseString(settings), map(foils), map(metaCards), map(addons), rarities)
    }

    companion object {
        val TYPE = CustomPacketPayload.Type<EconomySyncPayload>(parseId("economy_sync"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, EconomySyncPayload> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, EconomySyncPayload::settings,
            ByteBufCodecs.STRING_UTF8, EconomySyncPayload::foils,
            ByteBufCodecs.STRING_UTF8, EconomySyncPayload::metaCards,
            ByteBufCodecs.STRING_UTF8, EconomySyncPayload::addons,
            ::EconomySyncPayload,
        )
    }
}
