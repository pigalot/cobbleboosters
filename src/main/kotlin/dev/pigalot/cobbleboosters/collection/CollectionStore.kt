package dev.pigalot.cobbleboosters.collection

import com.mojang.serialization.Codec
import net.minecraft.core.HolderLookup
import net.minecraft.core.UUIDUtil
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.Tag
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
    data class Wallet(var dust: Long = 0, var pity: Int = 0, var autoDust: Boolean = false)

    private val wallets = HashMap<UUID, Wallet>()

    fun wallet(player: UUID): Wallet = wallets.getOrPut(player) { Wallet() }

    fun list(owner: UUID, isTeam: Boolean): MutableList<ItemStack> =
        (if (isTeam) team else personal).getOrPut(owner) { mutableListOf() }

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        val ops = registries.createSerializationContext(NbtOps.INSTANCE)
        tag.put("personal", MAP_CODEC.encodeStart(ops, personal).getOrThrow())
        tag.put("team", MAP_CODEC.encodeStart(ops, team).getOrThrow())
        val w = CompoundTag()
        wallets.forEach { (id, wallet) ->
            w.put(
                id.toString(),
                CompoundTag().also {
                    it.putLong("dust", wallet.dust)
                    it.putInt("pity", wallet.pity)
                    it.putBoolean("auto_dust", wallet.autoDust)
                }
            )
        }
        tag.put("wallets", w)
        return tag
    }

    companion object {
        private val MAP_CODEC: Codec<Map<UUID, List<ItemStack>>> =
            Codec.unboundedMap(UUIDUtil.STRING_CODEC, ItemStack.OPTIONAL_CODEC.listOf())

        private fun load(tag: CompoundTag, registries: HolderLookup.Provider): CollectionStore {
            val store = CollectionStore()
            val ops = registries.createSerializationContext(NbtOps.INSTANCE)
            fun read(key: String, into: HashMap<UUID, MutableList<ItemStack>>) {
                val raw: Tag = tag.get(key) ?: return
                MAP_CODEC.parse(ops, raw).result().ifPresent { map ->
                    map.forEach { (k, v) -> into[k] = v.filterNot(ItemStack::isEmpty).toMutableList() }
                }
            }
            read("personal", store.personal)
            read("team", store.team)
            val w = tag.getCompound("wallets")
            for (key in w.allKeys) {
                val id = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                val c = w.getCompound(key)
                store.wallets[id] = Wallet(c.getLong("dust"), c.getInt("pity"), c.getBoolean("auto_dust"))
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
