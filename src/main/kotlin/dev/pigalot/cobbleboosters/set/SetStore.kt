package dev.pigalot.cobbleboosters.set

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
 * Set progress, saved with the world (`data/cobbleboosters_sets.dat`), per player:
 * - [Player.pockets]: cards in `slotted` and `locked` sets' pockets, by set and slot index;
 * - [Player.owned]: `owned` sets' recorded slots by slot key ([SetRules.slotKeys], so slots moving about keeps them),
 *   with the best rarity seen ("" for a hand-made card slot);
 * - [Player.claimed]: levels whose reward was given;
 * - [Player.returns]: cards that no longer fit their pocket after a data change, waiting to go back to the player.
 *
 * Sets and slots are kept by id and index even when a set leaves the data, so a datapack mistake loses nothing.
 */
class SetStore : SavedData() {
    class Player {
        val pockets = HashMap<ResourceLocation, MutableMap<Int, ItemStack>>()
        val owned = HashMap<ResourceLocation, MutableMap<String, String>>()
        val claimed = HashMap<ResourceLocation, MutableSet<String>>()

        /** Sets that have had every slot filled at some point (for the `sets_completed` statistic; kept by resets). */
        val completed = HashSet<ResourceLocation>()
        val returns = mutableListOf<ItemStack>()

        /**
         * Saved cards that couldn't be read (a removed mod's item or component): written back as they were, so nothing
         * is lost, and tried again on every load; once they read, they go to [returns].
         */
        val unreadable = ListTag()

        /** Goes up on every change (not saved): effect totals cached for the player are rebuilt. */
        @Transient
        var version = 0
    }

    private val players = HashMap<UUID, Player>()

    fun of(player: UUID): Player = players.getOrPut(player) { Player() }

    /** [player]'s progress if they have any, without adding an entry. */
    fun peek(player: UUID): Player? = players[player]

    /** Every player's set progress (for admin tools that look at every card). */
    fun all(): Collection<Player> = players.values

    fun changed(p: Player) {
        p.version++
        setDirty()
    }

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        val ops = registries.createSerializationContext(NbtOps.INSTANCE)
        fun stack(s: ItemStack): Tag? = ItemStack.CODEC.encodeStart(ops, s)
            .resultOrPartial { CobbleBoosters.LOGGER.error("Card sets: could not save a card: {}", it) }.orElse(null)
        val all = CompoundTag()
        for ((id, p) in players) {
            val c = CompoundTag()
            c.put(
                "pockets",
                CompoundTag().also { sets ->
                    p.pockets.forEach { (set, slots) ->
                        sets.put(set.toString(), CompoundTag().also { o -> slots.forEach { (i, s) -> stack(s)?.let { o.put(i.toString(), it) } } })
                    }
                },
            )
            c.put(
                "owned",
                CompoundTag().also { sets ->
                    p.owned.forEach { (set, slots) ->
                        sets.put(set.toString(), CompoundTag().also { o -> slots.forEach { (k, r) -> o.putString(k, r) } })
                    }
                },
            )
            c.put(
                "claimed",
                CompoundTag().also { sets ->
                    p.claimed.forEach { (set, levels) -> sets.put(set.toString(), ListTag().also { l -> levels.forEach { l.add(StringTag.valueOf(it)) } }) }
                },
            )
            if (p.completed.isNotEmpty()) c.put("completed", ListTag().also { l -> p.completed.forEach { l.add(StringTag.valueOf(it.toString())) } })
            c.put("returns", ListTag().also { l -> p.returns.forEach { s -> stack(s)?.let(l::add) } })
            if (p.unreadable.isNotEmpty()) c.put("unreadable", p.unreadable.copy())
            all.put(id.toString(), c)
        }
        tag.put("players", all)
        return tag
    }

    companion object {
        /** Reads a saved store (public for tests). */
        fun load(tag: CompoundTag, registries: HolderLookup.Provider): SetStore {
            val store = SetStore()
            val ops = registries.createSerializationContext(NbtOps.INSTANCE)

            // Only a clean read: a partial one would drop the parts it couldn't read, and the next save would lose them.
            fun stack(t: Tag): ItemStack? {
                val r = ItemStack.CODEC.parse(ops, t)
                r.error().ifPresent { CobbleBoosters.LOGGER.error("Card sets: could not read a saved card, kept as it was: {}", it.message()) }
                return r.result().orElse(null)
            }
            fun unreadable(p: Player, set: String, slot: Int, raw: Tag) = p.unreadable.add(
                CompoundTag().also { u ->
                    u.putString("set", set)
                    u.putInt("slot", slot)
                    u.put("item", raw.copy())
                },
            )
            val all = tag.getCompound("players")
            for (key in all.allKeys) {
                val uuid = runCatching { UUID.fromString(key) }.getOrNull() ?: continue
                val c = all.getCompound(key)
                val p = store.of(uuid)
                val pockets = c.getCompound("pockets")
                for (set in pockets.allKeys) {
                    val id = ResourceLocation.tryParse(set) ?: continue
                    val o = pockets.getCompound(set)
                    val slots = HashMap<Int, ItemStack>()
                    for (i in o.allKeys) {
                        val index = i.toIntOrNull() ?: continue
                        val raw = o.get(i) ?: continue
                        val read = stack(raw)
                        if (read == null) {
                            unreadable(p, set, index, raw)
                        } else if (!read.isEmpty) {
                            slots[index] = read
                        }
                    }
                    if (slots.isNotEmpty()) p.pockets[id] = slots
                }
                val owned = c.getCompound("owned")
                for (set in owned.allKeys) {
                    val id = ResourceLocation.tryParse(set) ?: continue
                    val o = owned.getCompound(set)
                    p.owned[id] = o.allKeys.associateWithTo(HashMap()) { o.getString(it) }
                }
                val claimed = c.getCompound("claimed")
                for (set in claimed.allKeys) {
                    val id = ResourceLocation.tryParse(set) ?: continue
                    p.claimed[id] = claimed.getList(set, Tag.TAG_STRING.toInt()).map { it.asString }.toMutableSet()
                }
                c.getList("completed", Tag.TAG_STRING.toInt()).forEach { t -> ResourceLocation.tryParse(t.asString)?.let(p.completed::add) }
                c.getList("returns", Tag.TAG_COMPOUND.toInt()).forEach { t ->
                    val read = stack(t)
                    if (read == null) {
                        unreadable(p, "", -1, t)
                    } else if (!read.isEmpty) {
                        p.returns += read
                    }
                }
                // Cards that couldn't be read before: if they read now (the mod is back), they go back to the player.
                c.getList("unreadable", Tag.TAG_COMPOUND.toInt()).forEach { u ->
                    val raw = (u as CompoundTag).get("item") ?: return@forEach
                    val read = stack(raw)
                    if (read == null) {
                        p.unreadable.add(u.copy())
                    } else if (!read.isEmpty) {
                        p.returns += read
                    }
                }
            }
            return store
        }

        // No data fixer: DimensionDataStorage skips fixing when it is null. The Java parameter isn't marked nullable.
        @Suppress("TYPE_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
        private val FACTORY = Factory(::SetStore, ::load, null)

        fun get(server: MinecraftServer): SetStore = server.overworld().dataStorage.computeIfAbsent(FACTORY, "cobbleboosters_sets")
    }
}
