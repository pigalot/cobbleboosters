package dev.pigalot.cobbleboosters.client

import com.mojang.blaze3d.platform.InputConstants
import dev.pigalot.cobbleboosters.binder.OpenBinderPayload
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.KeyMapping

/** The open-binder key: opens the binder worn in the Card Binder accessory slot. Unbound until the player sets it. */
object BinderKey {
    private val key = KeyMapping("key.cobbleboosters.open_binder", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.value, "key.categories.cobbleboosters")

    fun register() {
        KeyBindingHelper.registerKeyBinding(key)
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            // Key presses only register with no screen open, so this never fires from inside a menu.
            while (key.consumeClick()) {
                if (client.player != null && ClientPlayNetworking.canSend(OpenBinderPayload.TYPE)) ClientPlayNetworking.send(OpenBinderPayload)
            }
        }
    }
}
