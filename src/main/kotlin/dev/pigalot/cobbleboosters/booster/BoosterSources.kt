package dev.pigalot.cobbleboosters.booster

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.BoosterSource
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.Weighted
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.giveOrDrop
import net.fabricmc.fabric.api.loot.v3.LootTableEvents
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.loot.LootContext
import net.minecraft.world.level.storage.loot.LootPool
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryType
import net.minecraft.world.level.storage.loot.entries.LootPoolSingletonContainer
import net.minecraft.world.level.storage.loot.functions.LootItemFunction
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition
import java.util.function.Consumer
import kotlin.random.Random

/**
 * Booster sources (see [BoosterSource]): boosters in loot tables, and for winning battles against NPC trainers.
 *
 * Loot: every loot table gets one extra pool with a [BoosterSourceEntry] that remembers the table's id. When the table
 * is rolled, the entry looks up the booster sources for that table in the current data. It is looked up then, not when
 * the pool is added, because loot tables are modified before a reload's card data is in place. Tables no source names
 * roll the entry for nothing (and use no randomness, so seeded loot is unchanged).
 */
object BoosterSources {
    lateinit var entryType: LootPoolEntryType
        private set

    fun register() {
        entryType = Registry.register(BuiltInRegistries.LOOT_POOL_ENTRY_TYPE, parseId("booster_source"), LootPoolEntryType(BoosterSourceEntry.CODEC))
        LootTableEvents.MODIFY.register { key, builder, _, _ ->
            builder.withPool(LootPool.lootPool().add(BoosterSourceEntry.builder(key.location())))
        }
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL) { event ->
            if (event.losers.none { it.type == ActorType.NPC }) return@subscribe
            val sources = CardDataManager.data.boosterSources.filter { it.trigger == BoosterSource.Trigger.NPC_BATTLE_WIN }
            if (sources.isEmpty()) return@subscribe
            for (actor in event.winners.filterIsInstance<PlayerBattleActor>()) {
                val player = actor.entity ?: continue
                try {
                    val dimension = player.level().dimension().location()
                    roll(sources.filter { it.dimensions.test(dimension) }, Random.Default).forEach { player.giveOrDrop(it) }
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Booster reward for an NPC battle failed: {}", e.toString())
                }
            }
        }
    }

    /** For each source, its chance of one booster picked by weight. */
    fun roll(sources: List<BoosterSource>, random: Random): List<ItemStack> = sources.mapNotNull { source ->
        if (random.nextDouble() >= source.chance) return@mapNotNull null
        Weighted.pick(source.boosters.entries.toList(), random) { it.value.toDouble() }?.let { BoosterPackItem.stack(it.key) }
    }

    /** The extra loot pool entry: rolls the booster sources for its table. */
    class BoosterSourceEntry(
        val table: ResourceLocation,
        weight: Int,
        quality: Int,
        conditions: List<LootItemCondition>,
        functions: List<LootItemFunction>,
    ) : LootPoolSingletonContainer(weight, quality, conditions, functions) {
        override fun getType(): LootPoolEntryType = entryType

        override fun createItemStack(consumer: Consumer<ItemStack>, context: LootContext) {
            val dimension = context.level.dimension().location()
            val sources = CardDataManager.data.boosterSourcesFor(table).filter { it.dimensions.test(dimension) }
            if (sources.isEmpty()) return
            try {
                roll(sources, Random(context.random.nextLong())).forEach(consumer::accept)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Booster loot for {} failed: {}", table, e.toString())
            }
        }

        companion object {
            val CODEC: MapCodec<BoosterSourceEntry> = RecordCodecBuilder.mapCodec { i ->
                i.group(ResourceLocation.CODEC.fieldOf("table").forGetter(BoosterSourceEntry::table))
                    .and(singletonFields(i))
                    .apply(i, ::BoosterSourceEntry)
            }

            fun builder(table: ResourceLocation): LootPoolSingletonContainer.Builder<*> =
                simpleBuilder { weight, quality, conditions, functions -> BoosterSourceEntry(table, weight, quality, conditions, functions) }
        }
    }
}
