package dev.pigalot.cobbleboosters.legacy

import com.mojang.serialization.MapCodec
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity
import dev.pigalot.cobbleboosters.registry.ModBlocks
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.Registry
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BarrelBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.phys.BlockHitResult
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Stand-ins for Cobblemon Cards' placed blocks, so a world keeps them (and what they hold) after the mod is removed;
 * without them the game deletes unknown blocks and their contents when a chunk loads. Each one is swapped as soon as
 * its chunk loads, by the `blocks` of the legacy data:
 * - an empty block becomes the mapped block of ours (facing kept);
 * - a block that held items becomes a barrel holding them and the mapped block's item, so nothing is dropped where it
 *   could despawn, and its old cards convert when a player opens the barrel. Big contents (a cabinet holds up to
 *   12,000 cards) go into old Master Albums inside it, which convert to binders and the opener's collection;
 * - a block with no mapping (projectors, the dust sack) becomes a barrel with its contents and its own old item.
 *
 * Registered only when Cobblemon Cards isn't installed, as [LegacyItems] is.
 */
object LegacyBlocks {
    /** Cobblemon Cards (2.1) blocks; all but the dust sack have a block entity, `<block>_be`. */
    private val BLOCKS = listOf(
        "grading_station",
        "card_recycler",
        "card_restorer",
        "card_dust_sack",
        "holo_projector",
        "advanced_holo_projector",
        "mini_holo_projector",
        "card_cabinet",
    )
    private const val NO_ENTITY = "card_dust_sack"

    /** A barrel's slots: one for the block's own item, the rest for what it held. */
    private const val BARREL_SLOTS = 27

    /** Most cards per old Master Album that carries a big block's contents. */
    private const val PER_ALBUM = 500

    /** Swaps per tick, so a region full of old blocks loading at once doesn't stall the server. */
    private const val PER_TICK = 32

    private val types = HashMap<Block, BlockEntityType<LegacyBlockEntity>>()
    private val pending = ConcurrentLinkedQueue<Pair<ResourceKey<Level>, BlockPos>>()

    var active = false
        private set

    fun register() {
        for (path in BLOCKS) {
            val id = ResourceLocation.fromNamespaceAndPath(LegacyItems.CARDS, path)
            val block = Registry.register(BuiltInRegistries.BLOCK, id, LegacyBlock(BlockBehaviour.Properties.of().strength(-1f, 3_600_000f).noOcclusion()))
            if (path == NO_ENTITY) continue
            types[block] = Registry.register(
                BuiltInRegistries.BLOCK_ENTITY_TYPE,
                ResourceLocation.fromNamespaceAndPath(LegacyItems.CARDS, "${path}_be"),
                BlockEntityTypes.build(BlockEntityType.Builder.of({ pos, state -> LegacyBlockEntity(types.getValue(state.block), pos, state) }, block)),
            )
        }
        active = true
        ServerChunkEvents.CHUNK_LOAD.register { level, chunk -> find(level, chunk) }
        ServerTickEvents.END_SERVER_TICK.register(::drain)
        ServerLifecycleEvents.SERVER_STOPPED.register { pending.clear() }
    }

    fun typeFor(block: Block): BlockEntityType<LegacyBlockEntity>? = types[block]

    /** Queues every stand-in in a chunk that just loaded (blocks can't be changed while it loads). */
    private fun find(level: ServerLevel, chunk: LevelChunk) {
        for ((index, section) in chunk.sections.withIndex()) {
            // The palette check is cheap and almost always false.
            if (section.hasOnlyAir() || !section.states.maybeHas { it.block is LegacyBlock }) continue
            val baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index))
            for (y in 0 until 16) {
                for (z in 0 until 16) {
                    for (x in 0 until 16) {
                        if (section.getBlockState(x, y, z).block is LegacyBlock) {
                            pending += level.dimension() to BlockPos(chunk.pos.minBlockX + x, baseY + y, chunk.pos.minBlockZ + z)
                        }
                    }
                }
            }
        }
    }

    private fun drain(server: MinecraftServer) {
        repeat(PER_TICK) {
            val (dimension, pos) = pending.poll() ?: return
            val level = server.getLevel(dimension) ?: return@repeat
            if (!level.isLoaded(pos)) return@repeat
            try {
                convert(level, pos)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Couldn't convert the Cobblemon Cards block at {}: {}", pos, e.toString())
            }
        }
    }

    /** Swaps the stand-in at [pos] (see the class comment). False if there is none. */
    fun convert(level: ServerLevel, pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        val block = state.block as? LegacyBlock ?: return false
        val id = BuiltInRegistries.BLOCK.getKey(block)
        // Null: something it held can't be read back (an item of another removed mod); it stays, so nothing is lost.
        val contents = (level.getBlockEntity(pos) as? LegacyBlockEntity)?.let {
            it.items(level.registryAccess())
                ?: return false.also { CobbleBoosters.LOGGER.warn("Left the old {} at {}: it holds an item that can't be read", id, pos) }
        }.orEmpty()
        val target = CardDataManager.data.legacy.blocks[id]?.let(BuiltInRegistries.BLOCK::get)?.takeIf { it != Blocks.AIR }
        val facing = state.getValue(HorizontalDirectionalBlock.FACING)
        // A projector showing one card becomes a Card Display showing it (converted now, as nobody holds it).
        val shown = if (target == ModBlocks.DISPLAY) contents.singleOrNull()?.let(::convertForDisplay) else null
        if ((contents.isEmpty() || shown != null) && target != null) {
            var placed = target.defaultBlockState()
            if (placed.hasProperty(HorizontalDirectionalBlock.FACING)) placed = placed.setValue(HorizontalDirectionalBlock.FACING, facing)
            level.setBlock(pos, placed, Block.UPDATE_ALL)
            if (shown != null) {
                val display = level.getBlockEntity(pos) as? CardDisplayBlockEntity
                if (display != null) display.put(shown) else CobbleBoosters.LOGGER.warn("No Card Display at {} for the old {}'s card", pos, id)
            }
        } else {
            val own = (target?.asItem() ?: BuiltInRegistries.ITEM.get(id)).takeIf { it != Items.AIR }?.let(::ItemStack)
            val items = listOfNotNull(own) + (pack(contents, BARREL_SLOTS - (if (own != null) 1 else 0)) ?: return false)
            level.setBlock(pos, Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.UP), Block.UPDATE_ALL)
            val barrel = level.getBlockEntity(pos) as? BarrelBlockEntity
            if (barrel == null) {
                CobbleBoosters.LOGGER.warn("No barrel at {} for the old {}'s {} items", pos, id, contents.size)
            } else {
                items.forEachIndexed { slot, stack -> barrel.setItem(slot, stack) }
                barrel.setChanged()
            }
        }
        CobbleBoosters.LOGGER.info("Converted the Cobblemon Cards {} at {} ({} items kept)", id.path, pos.toShortString(), contents.size)
        return true
    }

    /** [stack] as a card of ours for a Card Display, or null if it isn't one card that converts cleanly. */
    private fun convertForDisplay(stack: ItemStack): ItemStack? {
        if (stack.count != 1) return null
        if (!LegacyConverter.isLegacy(stack)) return stack.takeIf(BinderMenu::isAnyCard)
        val gains = LegacyConverter.Gains()
        val out = LegacyConverter.convert(stack.copy(), gains) ?: return null
        return out.takeIf { BinderMenu.isAnyCard(it) && gains.items.isEmpty() && gains.dust == 0L }
    }

    /** [items] as they are if they fit in [slots], else in old Master Albums (which convert to binders); null if it can't. */
    private fun pack(items: List<ItemStack>, slots: Int): List<ItemStack>? {
        if (items.size <= slots) return items
        val album = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(LegacyItems.CARDS, "master_album"))
        val contents = LegacyItems.binderContents ?: return null
        val per = maxOf(PER_ALBUM, (items.size + slots - 1) / slots)
        return items.chunked(per).map { chunk -> ItemStack(album).also { it.set(contents, chunk) } }
    }
}

/** A placed Cobblemon Cards block, until [LegacyBlocks] swaps it. */
class LegacyBlock(properties: Properties) : HorizontalDirectionalBlock(properties), EntityBlock {
    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = CODEC

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity? = LegacyBlocks.typeFor(this)?.create(pos, state)

    // Normally swapped before anyone can reach it; a click does it at once otherwise.
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) {
            try {
                LegacyBlocks.convert(level, pos)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Couldn't convert the Cobblemon Cards block at {}: {}", pos, e.toString())
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    companion object {
        val CODEC: MapCodec<LegacyBlock> = simpleCodec(::LegacyBlock)
    }
}

/** Keeps an old block entity's saved data as it was, to read the items back from. */
class LegacyBlockEntity(type: BlockEntityType<LegacyBlockEntity>, pos: BlockPos, state: BlockState) : BlockEntity(type, pos, state) {
    private var raw = CompoundTag()

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        raw = tag.copy().also { t -> listOf("id", "x", "y", "z").forEach(t::remove) }
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        tag.merge(raw)
    }

    /**
     * What it held: its `Items` (every Cards block saves them so), a restorer's card in progress and its stored dust (as
     * old dust items, which pay into the balance of whoever takes them). Null if any item can't be read back.
     */
    fun items(registries: HolderLookup.Provider): List<ItemStack>? {
        val list = raw.getList("Items", Tag.TAG_COMPOUND.toInt()).map { it as CompoundTag }
        val restoring = raw.getCompound("RestoreInput").takeIf { !it.isEmpty }
        val stacks = (list + listOfNotNull(restoring)).map { ItemStack.parse(registries, it).orElse(null) ?: return null }.filter { !it.isEmpty }
        return stacks + dust(raw.getInt("StoredDust"))
    }

    /** [amount] dust as old Card Dust Sacks (81), Pouches (9) and Card Dust (1). */
    private fun dust(amount: Int): List<ItemStack> {
        if (amount <= 0) return emptyList()
        fun item(path: String) = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(LegacyItems.CARDS, path))
        val out = mutableListOf<ItemStack>()
        var left = amount
        for ((path, size) in listOf("card_dust_sack" to 81, "card_dust_pouch" to 9, "card_dust" to 1)) {
            var n = left / size
            left %= size
            while (n > 0) {
                val stack = ItemStack(item(path), minOf(n, 64))
                n -= stack.count
                out += stack
            }
        }
        return out.filter { !it.isEmpty }
    }
}
