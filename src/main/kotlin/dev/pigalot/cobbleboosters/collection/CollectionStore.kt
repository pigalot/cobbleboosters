package dev.pigalot.cobbleboosters.collection

import com.mojang.serialization.DynamicOps
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.saveddata.SavedData
import java.util.UUID

/**
 * Stored cards, saved with the world (`data/cobbleboosters_collection.dat`): one list per player (personal) and one
 * per FTB party team (team). Cards are stored as single item stacks in insertion order.
 */
class CollectionStore : SavedData() {
    private val personal = HashMap<UUID, MutableList<ItemStack>>()
    private val team = HashMap<UUID, MutableList<ItemStack>>()

    /** Per-player economy state: dust balance, pity counter (random crafts since the last good pull), auto-dust. */
    data class Wallet(
        var dust: Long = 0,
        var pity: Int = 0,
        var autoDust: Boolean = false,
        var disabled: Int = 0,
        /** Effects the player switched off one by one in the binder's Equipped list. */
        var offEffects: MutableSet<ResourceLocation> = linkedSetOf(),
    )

    private val wallets = HashMap<UUID, Wallet>()

    /**
     * Saved cards that could not be read (for example a component from a mod that was removed), by section key and
     * owner. They are written back unchanged, so a later fix or reinstall gets them back.
     */
    private val unreadable = HashMap<String, MutableMap<String, ListTag>>()

    fun wallet(player: UUID): Wallet = wallets.getOrPut(player) { Wallet() }

    /** Every stored card list, personal and team (for admin tools that look at every card). */
    fun allLists(): List<MutableList<ItemStack>> = personal.values + team.values

    fun list(owner: UUID, isTeam: Boolean): MutableList<ItemStack> =
        (if (isTeam) team else personal).getOrPut(owner) { mutableListOf() }

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        val ops = registries.createSerializationContext(NbtOps.INSTANCE)
        tag.put("personal", writeSection("personal", personal, ops))
        tag.put("team", writeSection("team", team, ops))
        val w = CompoundTag()
        wallets.forEach { (id, wallet) ->
            w.put(
                id.toString(),
                CompoundTag().also {
                    it.putLong("dust", wallet.dust)
                    it.putInt("pity", wallet.pity)
                    it.putBoolean("auto_dust", wallet.autoDust)
                    it.putInt("disabled", wallet.disabled)
                    if (wallet.offEffects.isNotEmpty()) {
                        it.put("off_effects", ListTag().also { l -> wallet.offEffects.forEach { e -> l.add(StringTag.valueOf(e.toString())) } })
                    }
                }
            )
        }
        tag.put("wallets", w)
        return tag
    }

    /** One section as {owner: [stack, ...]}, card by card: a stack that can't be written is logged and left out. */
    private fun writeSection(key: String, section: Map<UUID, List<ItemStack>>, ops: DynamicOps<Tag>): CompoundTag {
        val out = CompoundTag()
        for ((owner, stacks) in section) {
            val list = ListTag()
            for (stack in stacks) {
                ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack)
                    .resultOrPartial { CobbleBoosters.LOGGER.error("Card collection: could not save a card of {}: {}", owner, it) }
                    .ifPresent(list::add)
            }
            out.put(owner.toString(), list)
        }
        unreadable[key]?.forEach { (owner, raw) ->
            val list = if (out.contains(owner)) out.getList(owner, Tag.TAG_COMPOUND.toInt()) else ListTag().also { out.put(owner, it) }
            raw.forEach { list.add(it.copy()) }
        }
        return out
    }

    companion object {
        private fun load(tag: CompoundTag, registries: HolderLookup.Provider): CollectionStore {
            val store = CollectionStore()
            val ops = registries.createSerializationContext(NbtOps.INSTANCE)

            // Card by card, so one unreadable card never costs anyone the rest of their collection.
            fun read(key: String, into: HashMap<UUID, MutableList<ItemStack>>) {
                val section = tag.getCompound(key)
                for (ownerKey in section.allKeys) {
                    val owner = runCatching { UUID.fromString(ownerKey) }.getOrNull() ?: continue
                    val cards = into.getOrPut(owner) { mutableListOf() }
                    for (raw in section.getList(ownerKey, Tag.TAG_COMPOUND.toInt())) {
                        val stack = ItemStack.OPTIONAL_CODEC.parse(ops, raw)
                            .resultOrPartial { CobbleBoosters.LOGGER.error("Card collection: kept an unreadable card of {} as it is: {}", owner, it) }
                        if (stack.isPresent) {
                            if (!stack.get().isEmpty) cards += stack.get()
                        } else {
                            store.unreadable.getOrPut(key) { HashMap() }.getOrPut(ownerKey) { ListTag() }.add(raw.copy())
                        }
                    }
                }
            }
            read("personal", store.personal)
            read("team", store.team)
            val w = tag.getCompound("wallets")
            for (key in w.allKeys) {
                val id = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                val c = w.getCompound(key)
                val off = c.getList("off_effects", Tag.TAG_STRING.toInt()).mapNotNull { ResourceLocation.tryParse(it.asString) }
                store.wallets[id] =
                    Wallet(c.getLong("dust"), c.getInt("pity"), c.getBoolean("auto_dust"), c.getInt("disabled"), off.toCollection(linkedSetOf()))
            }
            return store
        }

        // No data fixer: DimensionDataStorage skips fixing when it is null. The Java parameter isn't marked nullable.
        @Suppress("TYPE_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
        private val FACTORY = Factory(::CollectionStore, ::load, null)

        fun get(server: MinecraftServer): CollectionStore =
            server.overworld().dataStorage.computeIfAbsent(FACTORY, "cobbleboosters_collection")
    }
}
