package dev.pigalot.cobbleboosters.binder

import dev.pigalot.cobbleboosters.data.parseId
import io.netty.buffer.ByteBuf
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/** Client to server: the open-binder key was pressed. Opens the binder worn in the Card Binder accessory slot. */
object OpenBinderPayload : CustomPacketPayload {
    val TYPE = CustomPacketPayload.Type<OpenBinderPayload>(parseId("open_binder"))
    val STREAM_CODEC: StreamCodec<ByteBuf, OpenBinderPayload> = StreamCodec.unit(this)

    override fun type() = TYPE

    fun register() {
        PayloadTypeRegistry.playC2S().register(TYPE, STREAM_CODEC)
        ServerPlayNetworking.registerGlobalReceiver(TYPE) { _, context ->
            val player = context.player()
            context.server().execute {
                // Only from the game view: never on top of (or instead of) another open menu.
                if (player.isRemoved || player.isSpectator || player.containerMenu !== player.inventoryMenu) return@execute
                if (!BinderItem.openWorn(player)) {
                    player.displayClientMessage(Component.translatable("message.cobbleboosters.no_worn_binder"), true)
                }
            }
        }
    }
}
