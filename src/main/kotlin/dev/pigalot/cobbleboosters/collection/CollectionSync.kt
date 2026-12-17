package dev.pigalot.cobbleboosters.collection

import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.core.UUIDUtil
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.item.ItemStack
import java.util.UUID

/*
 * Collection sync, server -> client.
 *
 * A section (one player's personal cards, or one team's) can hold thousands of cards, more than fits in one packet,
 * so a full copy is sent in chunks ([CollectionChunkPayload]) and every later change as a small
 * [CollectionDeltaPayload]. Each section has a revision number that goes up by one per change. A client applies a delta
 * only if it is exactly one revision ahead of its copy, for the same owner; otherwise it asks for a fresh copy
 * (CollectionActionPayload.RESYNC). [CollectionMirror] is the client side of that, kept here so it can be unit tested.
 */

/** Team name and the two size limits. Sent before a full sync. */
data class CollectionInfoPayload(val teamName: String, val limits: List<Int>) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<CollectionInfoPayload>(parseId("collection_info"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CollectionInfoPayload> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            CollectionInfoPayload::teamName,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()),
            CollectionInfoPayload::limits,
            ::CollectionInfoPayload,
        )
    }
}

/** Part of a full copy of a section: [items] go at [start] in a list of [total] cards at [revision]. */
data class CollectionChunkPayload(
    val team: Boolean,
    val owner: UUID,
    val revision: Int,
    val total: Int,
    val start: Int,
    val items: List<ItemStack>,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        /** Cards per chunk. A card is a few hundred bytes, so a chunk stays far below the packet limit. */
        const val CHUNK = 64

        val TYPE = CustomPacketPayload.Type<CollectionChunkPayload>(parseId("collection_chunk"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CollectionChunkPayload> = StreamCodec.composite(
            ByteBufCodecs.BOOL, CollectionChunkPayload::team,
            UUIDUtil.STREAM_CODEC, CollectionChunkPayload::owner,
            ByteBufCodecs.VAR_INT, CollectionChunkPayload::revision,
            ByteBufCodecs.VAR_INT, CollectionChunkPayload::total,
            ByteBufCodecs.VAR_INT, CollectionChunkPayload::start,
            ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()), CollectionChunkPayload::items,
            ::CollectionChunkPayload,
        )

        /** A full copy of [items] as chunks; an empty section is one empty chunk. */
        fun chunks(team: Boolean, owner: UUID, revision: Int, items: List<ItemStack>): List<CollectionChunkPayload> =
            if (items.isEmpty()) {
                listOf(CollectionChunkPayload(team, owner, revision, 0, 0, emptyList()))
            } else {
                items.chunked(CHUNK).mapIndexed { i, part ->
                    CollectionChunkPayload(team, owner, revision, items.size, i * CHUNK, part.map(ItemStack::copy))
                }
            }
    }
}

/** One change to a section: [ADD] appends [stack], [REMOVE] removes the card at [index]. [revision] is the new one. */
data class CollectionDeltaPayload(
    val team: Boolean,
    val owner: UUID,
    val revision: Int,
    val op: Int,
    val index: Int,
    val stack: ItemStack,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        const val ADD = 0
        const val REMOVE = 1

        val TYPE = CustomPacketPayload.Type<CollectionDeltaPayload>(parseId("collection_delta"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CollectionDeltaPayload> = StreamCodec.composite(
            ByteBufCodecs.BOOL, CollectionDeltaPayload::team,
            UUIDUtil.STREAM_CODEC, CollectionDeltaPayload::owner,
            ByteBufCodecs.VAR_INT, CollectionDeltaPayload::revision,
            ByteBufCodecs.VAR_INT, CollectionDeltaPayload::op,
            ByteBufCodecs.VAR_INT, CollectionDeltaPayload::index,
            ItemStack.OPTIONAL_STREAM_CODEC, CollectionDeltaPayload::stack,
            ::CollectionDeltaPayload,
        )
    }
}

/**
 * The client's copy of one section. Feed it chunks and deltas in the order they arrive; when [accept] returns false
 * the copy can't be trusted and the client should ask for a resync.
 */
class CollectionMirror {
    var owner: UUID? = null
        private set
    var revision = -1
        private set
    var items: List<ItemStack> = emptyList()
        private set

    /** Goes up on every change, so screens can cache work done on [items]. */
    var version = 0
        private set

    private var pending: Array<ItemStack?>? = null
    private var pendingOwner: UUID? = null
    private var pendingRevision = -1
    private var received = 0

    fun clear() {
        owner = null
        revision = -1
        items = emptyList()
        pending = null
        version++
    }

    /** Returns false if the chunk doesn't fit the copy being received (the client should resync). */
    fun accept(chunk: CollectionChunkPayload): Boolean {
        if (chunk.total !in 0..MAX_CARDS) return false
        if (chunk.start == 0) {
            pending = arrayOfNulls(chunk.total)
            pendingOwner = chunk.owner
            pendingRevision = chunk.revision
            received = 0
        }
        val target = pending ?: return false
        if (chunk.owner != pendingOwner || chunk.revision != pendingRevision || chunk.total != target.size) return false
        if (chunk.start < 0 || chunk.start + chunk.items.size > target.size) return false
        chunk.items.forEachIndexed { i, s -> target[chunk.start + i] = s }
        received += chunk.items.size
        if (received >= target.size) {
            items = target.map { it ?: ItemStack.EMPTY }
            owner = pendingOwner
            revision = pendingRevision
            pending = null
            version++
        }
        return true
    }

    /** Returns false if the delta doesn't follow on from this copy (the client should resync). */
    fun accept(delta: CollectionDeltaPayload): Boolean {
        // The server sends a full copy's chunks back to back, so a delta in the middle of one means something is off.
        if (pending != null) return false
        if (delta.owner != owner || delta.revision != revision + 1) return false
        val next = items.toMutableList()
        when (delta.op) {
            CollectionDeltaPayload.ADD -> next += delta.stack
            CollectionDeltaPayload.REMOVE -> if (delta.index in next.indices) next.removeAt(delta.index) else return false
            else -> return false
        }
        items = next
        revision = delta.revision
        version++
        return true
    }

    companion object {
        /** Refuse absurd sizes from a bad packet rather than allocating them. */
        const val MAX_CARDS = 100_000

        /**
         * A short summary of a section's cards, in order, that the server and a client can both work out and compare.
         * Used by the pack test tools to check that clients' copies match the server.
         */
        fun fingerprint(items: List<ItemStack>): String {
            val text = items.joinToString("|") { stack ->
                val card = stack.get(ModComponents.CARD)
                if (card ==
                    null
                ) {
                    stack.item.toString()
                } else {
                    "${card.species}/${card.form}/${card.rarity}/${card.effects.joinToString(",") { "${it.effect}=${it.value}" }}"
                }
            }
            return "%08x:%d".format(text.hashCode(), items.size)
        }
    }
}
