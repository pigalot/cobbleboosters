package dev.pigalot.cobbleboosters.gametest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionChunkPayload
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.ItemCardHooks
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.netty.buffer.Unpooled
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import java.util.UUID
import kotlin.random.Random

/**
 * What the mod costs the server with a full server of heavy users. Each of [PLAYERS] players wears a top-tier binder
 * with every slot filled (45 Pokémon cards with finishes and grades, 5 trainer cards, 6 item cards including
 * cosmetics) and has a full party. The test runs the same per-player work the mod's tick handlers run, for a
 * simulated minute, and checks it against a share of the 50 ms tick.
 *
 * Only this mod's work is timed, not Cobblemon's or Minecraft's. Timings are logged as "Load test:" lines so they can
 * be compared between changes. Lure spawning is left out (each lure is at most one Cobblemon spawn attempt per player
 * per cooldown, which is Cobblemon's cost).
 */
class LoadGameTests : FabricGameTest {
    companion object {
        const val PLAYERS = 60

        /** Our share of one 50 ms tick, averaged, with nothing changing (the normal case). */
        const val STEADY_BUDGET_MS = 1.0

        /** The same, if every player changed their binder every second (far worse than real play). */
        const val CHURN_BUDGET_MS = 5.0

        /** Server-thread time to prepare a full 2,500-card collection sync when a binder opens. */
        const val SYNC_BUDGET_MS = 5.0
    }

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private val random = Random(42)

    private fun fullBinder(): ItemStack {
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        val species = SpeciesCatalog.all
        val roller = CardDataManager.roller
        for (i in 0 until 45) {
            val entry = species[random.nextInt(species.size)]
            val rarity = roller.allowedRarities(entry.info).let { it[random.nextInt(it.size)] }
            val card = roller.roll(entry.info, entry.id, random, rarity) ?: continue
            val stack = CardFinishes.pokemonStack(card, random)
            stack.set(ModComponents.CARD_STATUS, CardStatus.of(stack).copy(grade = 6 + random.nextInt(5)))
            items[BinderMenu.POCKET_START + i] = stack
        }
        listOf("ball_artisan", "card_collector", "field_researcher", "night_trekker", "star_gazer").forEachIndexed { i, id ->
            items[BinderMenu.TRAINER_START + i] = TrainerCardItem.create(parseId(id))!!
        }
        listOf("strength_band", "snowfall_charm", "spotlight", "heart_charm", "study_notes", "comfort_bell").forEachIndexed { i, id ->
            items[BinderMenu.ITEM_START + i] = TrainerCardItem.create(parseId(id), CustomCardKind.ITEM)!!
        }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
    }

    private fun GameTestHelper.loadedPlayer(): ServerPlayer {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = makeMockServerPlayerInLevel()
        AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, fullBinder())
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val names = PokemonSpecies.implemented.shuffled(random).take(6)
        names.forEachIndexed { i, s -> party.set(i, PokemonProperties.parse("${s.resourceIdentifier} level=50").create()) }
        return player
    }

    private inline fun timeMs(block: () -> Unit): Double {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000.0
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 2400, batch = "load")
    fun sixtyHeavyPlayersStayCheap(helper: GameTestHelper) {
        val players = (1..PLAYERS).map { helper.loadedPlayer() }
        // Warm up: first computation, class loading, JIT.
        repeat(3) {
            players.forEach {
                ActiveCardEffects.update(it)
                ItemCardHooks.tickCosmetics(it, true)
            }
        }
        helper.check(players.all { ActiveCardEffects.totals(it).isNotEmpty() }) { "every player should have effects" }

        // One simulated minute. Per second the mod runs: binder update once, cosmetics twice (every 10 ticks), and
        // the hooks read party effects on events (EXP, EV, friendship); count a generous 20 such reads per player.
        val seconds = 60
        val steady = timeMs {
            repeat(seconds) {
                for (p in players) {
                    ActiveCardEffects.update(p)
                    ItemCardHooks.tickCosmetics(p, true)
                    ItemCardHooks.tickCosmetics(p, false)
                    val party = Cobblemon.storage.getParty(p)
                    repeat(20) { i -> PartyCardEffects.forPokemon(party.get(i % 6)!!) }
                }
            }
        }
        val steadyPerTick = steady / (seconds * 20)

        // Worst case: every binder changes every second, so nothing can come from the cache.
        val binders = players.map { ActiveCardEffects.wornBinder(it)!! }
        val variants = binders.map { b -> listOf(b.get(ModComponents.BINDER_CONTENTS)!!, fullBinder().get(ModComponents.BINDER_CONTENTS)!!) }
        val churn = timeMs {
            repeat(seconds) { second ->
                players.forEachIndexed { i, p ->
                    binders[i].set(ModComponents.BINDER_CONTENTS, variants[i][second % 2])
                    ActiveCardEffects.update(p)
                    ItemCardHooks.tickCosmetics(p, true)
                    ItemCardHooks.tickCosmetics(p, false)
                    val party = Cobblemon.storage.getParty(p)
                    repeat(20) { j -> PartyCardEffects.forPokemon(party.get(j % 6)!!) }
                }
            }
        }
        val churnPerTick = churn / (seconds * 20)

        // Opening a binder sends the player's collection. A full personal (500) plus team (2000) section, encoded.
        val pool = binders.flatMap { b -> BinderMenu.contents(b).filter { !it.isEmpty } }
        val cards = List(2500) { pool[it % pool.size] }
        // Building the chunks runs on the server thread; encoding them runs on the network thread when sent.
        // Repeat and keep the last round, so JIT warm-up isn't counted.
        var bytes = 0
        var buildMs = 0.0
        var encodeMs = 0.0
        repeat(5) {
            bytes = 0
            lateinit var chunks: List<CollectionChunkPayload>
            buildMs = timeMs { chunks = CollectionChunkPayload.chunks(true, UUID.randomUUID(), 1, cards) }
            encodeMs = timeMs {
                for (chunk in chunks) {
                    val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), helper.level.registryAccess())
                    CollectionChunkPayload.STREAM_CODEC.encode(buf, chunk)
                    bytes += buf.readableBytes()
                }
            }
        }

        CobbleBoosters.LOGGER.info(
            "Load test: {} players with full binders. Steady {} ms per tick ({}% of a tick), all binders changing every second {} ms per tick. " +
                "Full collection sync of {} cards: {} KB, {} ms on the server thread, {} ms encoding on the network thread.",
            PLAYERS,
            "%.3f".format(steadyPerTick),
            "%.2f".format(steadyPerTick / 50 * 100),
            "%.3f".format(churnPerTick),
            cards.size,
            bytes / 1024,
            "%.2f".format(buildMs),
            "%.1f".format(encodeMs),
        )
        players.forEach { AccessoriesCapability.get(it)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, ItemStack.EMPTY) }
        helper.check(steadyPerTick < STEADY_BUDGET_MS) { "steady cost ${"%.3f".format(steadyPerTick)} ms per tick, budget $STEADY_BUDGET_MS" }
        helper.check(churnPerTick < CHURN_BUDGET_MS) { "churn cost ${"%.3f".format(churnPerTick)} ms per tick, budget $CHURN_BUDGET_MS" }
        helper.check(buildMs < SYNC_BUDGET_MS) { "building a full collection sync took ${"%.2f".format(buildMs)} ms on the server thread" }
        helper.succeed()
    }
}
