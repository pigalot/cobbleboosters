package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.collection.CollectionStore
import net.minecraft.server.level.ServerPlayer

/**
 * Parts of their cards' effects a player can switch off without taking the cards out (in the binder). Saved with the
 * player's wallet; everything is on by default.
 */
enum class PlayerToggle(val label: String) {
    /** Pokémon the player's lure effects spawn. */
    CARD_SPAWNS("Card spawns"),

    /** Potion effects from cards. */
    POTIONS("Potion effects"),

    /** Card changes to wild Pokémon that spawn near the player: size, level, hidden ability, IVs. */
    WILD_CHANGES("Wild Pokémon changes"),
    ;

    val bit get() = 1 shl ordinal

    fun isOff(disabled: Int) = disabled and bit != 0

    companion object {
        /** Whether [toggle] is switched off for [player]. */
        fun isOff(player: ServerPlayer, toggle: PlayerToggle): Boolean =
            toggle.isOff(CollectionStore.get(player.server).wallet(player.uuid).disabled)
    }
}
