package dev.pigalot.cobbleboosters.progress

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.minecraft.core.HolderLookup
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.saveddata.SavedData
import java.util.UUID

/**
 * The Card Dex: every species a player has had a Pokémon card of, kept with the world. It grows when a card reaches
 * the player's inventory (on its own or in a binder) and, once, on joining from everything they already have (worn
 * binder and collection too). The `card_dex` statistic and the `cobbleboosters:card` trigger's `dex` event follow it.
 */
object CardDex {
    val TRIGGER = CardTrigger()

    fun register() {
        Registry.register(BuiltInRegistries.TRIGGER_TYPES, parseId("card"), TRIGGER)
        ServerPlayConnectionEvents.JOIN.register { handler, _, _ ->
            val player = handler.player
            try {
                backfill(player)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Card Dex check failed for {}: {}", player.scoreboardName, e.toString())
            }
        }
    }

    /** [player]'s Card Dex (species ids). */
    fun of(player: ServerPlayer): Set<ResourceLocation> = Store.get(player.server).species(player.uuid)

    /** A stack reached [player]'s inventory: a card, or a binder of cards. Called from InventoryChangeTriggerMixin. */
    @JvmStatic
    fun see(player: ServerPlayer, stack: ItemStack) {
        if (stack.isEmpty) return
        val cards = mutableListOf<ItemStack>()
        collect(stack, cards)
        if (cards.isNotEmpty()) record(player, cards)
        SetService.see(player, anyCards(stack))
    }

    /** Every card [stack] is or holds, trainer and item cards too (for `owned` sets). */
    private fun anyCards(stack: ItemStack): List<ItemStack> =
        if (BinderMenu.isAnyCard(stack)) listOf(stack) else stack.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.filter(BinderMenu::isAnyCard).orEmpty()

    /** The Pokémon cards [stack] is or holds (a binder's contents, read in place: no copies). */
    private fun collect(stack: ItemStack, into: MutableList<ItemStack>) {
        if (stack.has(ModComponents.CARD)) {
            into += stack
        } else {
            stack.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.filterTo(into) { it.has(ModComponents.CARD) }
        }
    }

    /** Everything the player already has: inventory (binders too), worn binder, personal collection. */
    fun backfill(player: ServerPlayer) {
        val cards = mutableListOf<ItemStack>()
        for (i in 0 until player.inventory.containerSize) collect(player.inventory.getItem(i), cards)
        ActiveCardEffects.wornBinder(player)?.let { collect(it, cards) }
        CollectionStore.get(player.server).list(player.uuid, false).forEach { collect(it, cards) }
        record(player, cards, always = true)
        seeForSets(player)
    }

    /** `owned` sets: everything the player has now (inventory, worn binder, personal collection). */
    fun seeForSets(player: ServerPlayer) {
        if (SetRegistry.owned.isEmpty()) return
        val any = mutableListOf<ItemStack>()
        for (i in 0 until player.inventory.containerSize) any += anyCards(player.inventory.getItem(i))
        ActiveCardEffects.wornBinder(player)?.let { any += anyCards(it) }
        CollectionStore.get(player.server).list(player.uuid, false).forEach { any += anyCards(it) }
        SetService.see(player, any)
    }

    private fun record(player: ServerPlayer, stacks: List<ItemStack>, always: Boolean = false) {
        val dex = Store.get(player.server)
        var grew = false
        // The trigger once per kind of card (species, rarity, form, shine), however many copies.
        val seen = HashSet<Any>()
        for (stack in stacks) {
            val card = stack.get(ModComponents.CARD) ?: continue
            val status = CardStatus.of(stack)
            if (seen.add(listOf(card.species, card.rarity, card.form, status.shiny))) TRIGGER.obtained(player, card, status)
            if (dex.add(player.uuid, card.species)) grew = true
        }
        if (grew || always) {
            val species = dex.species(player.uuid)
            ModStats.set(player, ModStats.CARD_DEX, species.size)
            TRIGGER.dex(player, species)
        }
    }

    /** Saved with the world (overworld data storage): player to species ids. */
    class Store : SavedData() {
        private val dex = HashMap<UUID, MutableSet<ResourceLocation>>()

        fun species(player: UUID): Set<ResourceLocation> = dex[player].orEmpty()

        fun add(player: UUID, species: ResourceLocation): Boolean = dex.getOrPut(player) { linkedSetOf() }.add(species).also { if (it) setDirty() }

        override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
            val players = CompoundTag()
            for ((id, set) in dex) players.put(id.toString(), ListTag().also { l -> set.forEach { l.add(StringTag.valueOf(it.toString())) } })
            tag.put("players", players)
            return tag
        }

        companion object {
            private fun load(tag: CompoundTag, registries: HolderLookup.Provider): Store {
                val store = Store()
                val players = tag.getCompound("players")
                for (key in players.allKeys) {
                    val id = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                    val set = players.getList(key, Tag.TAG_STRING.toInt()).mapNotNullTo(linkedSetOf()) { ResourceLocation.tryParse(it.asString) }
                    store.dex[id] = set
                }
                return store
            }

            @Suppress("TYPE_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
            private val FACTORY = Factory(::Store, ::load, null)

            fun get(server: MinecraftServer): Store = server.overworld().dataStorage.computeIfAbsent(FACTORY, "cobbleboosters_card_dex")
        }
    }
}
