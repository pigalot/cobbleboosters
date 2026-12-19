package dev.pigalot.cobbleboosters.gametest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.battles.model.PokemonBattle
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.battles.BattleBuilder
import com.cobblemon.mod.common.battles.ForfeitActionResponse
import com.cobblemon.mod.common.battles.SuccessfulBattleStart
import com.cobblemon.mod.common.battles.runner.ShowdownService
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PlayerCardDrops
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionChunkPayload
import dev.pigalot.cobbleboosters.collection.CollectionDeltaPayload
import dev.pigalot.cobbleboosters.collection.CollectionMirror
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomySyncPayload
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.ItemCardBattles
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.netty.buffer.Unpooled
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs

/** Network sizes, client copies staying in step with the server, and caches that must notice changes. */
class RobustnessGameTests : FabricGameTest {

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    /** A card as heavy as the game makes them: three effects, a finish with two foil effects, grade, shiny. */
    private fun heavyCard(species: String): ItemStack = ItemStack(ModItems.POKEMON_CARD).also {
        val effects = listOf("catch_rate_fire", "experience", "card_drop_luck").map { CardEffect(parseId(it), 0.123456) }
        it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId("special_illustration_rare"), effects))
        it.set(ModComponents.CARD_STATUS, CardStatus(9, "cobbleboosters:cosmos", true, true, effects.take(2)))
    }

    private fun <T : Any> GameTestHelper.encodedSize(codec: StreamCodec<RegistryFriendlyByteBuf, T>, value: T): Int {
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        codec.encode(buf, value)
        return buf.readableBytes()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun syncPacketsStayWellUnderTheLimit(helper: GameTestHelper) {
        // Minecraft refuses custom payloads over 1 MiB. Leave a wide margin for big modpacks.
        val budget = 256 * 1024
        val display = helper.encodedSize(CardDisplaySyncPayload.STREAM_CODEC, CardDisplayRegistry.current)
        val economy = helper.encodedSize(EconomySyncPayload.STREAM_CODEC, CardDataManager.economySync)
        val chunk = CollectionChunkPayload.chunks(false, UUID.randomUUID(), 1, List(CollectionChunkPayload.CHUNK) { heavyCard("charizard") }).single()
        val chunkSize = helper.encodedSize(CollectionChunkPayload.STREAM_CODEC, chunk)
        helper.check(display < budget) { "display sync is $display bytes" }
        helper.check(economy < budget) { "economy sync is $economy bytes" }
        helper.check(chunkSize < 64 * 1024) { "a collection chunk of heavy cards is $chunkSize bytes" }

        // Economy JSON over the old 32,767-character string limit still encodes.
        val big = "{" + (1..400).joinToString(",") { "\"cobbleboosters:m$it\":{\"name\":\"${"x".repeat(80)}\"}" } + "}"
        val bigSize = helper.encodedSize(EconomySyncPayload.STREAM_CODEC, EconomySyncPayload("{}", "{}", big, "{}"))
        helper.check(bigSize > 32767) { "test JSON should be over the old limit" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun collectionMirrorFollowsTheServer(helper: GameTestHelper) {
        val owner = UUID.randomUUID()
        val cards = (1..150).map { heavyCard(if (it % 2 == 0) "pikachu" else "eevee") }
        val mirror = CollectionMirror()
        val chunks = CollectionChunkPayload.chunks(true, owner, 5, cards)
        helper.check(chunks.size == 3) { "150 cards in ${chunks.size} chunks" }
        chunks.forEach { helper.check(mirror.accept(it)) { "chunk rejected" } }
        helper.check(mirror.items.size == 150 && mirror.revision == 5 && mirror.owner == owner) { "full copy assembled" }

        helper.check(mirror.accept(CollectionDeltaPayload(true, owner, 6, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "remove" }
        helper.check(mirror.accept(CollectionDeltaPayload(true, owner, 7, CollectionDeltaPayload.ADD, 0, heavyCard("mew")))) { "add" }
        helper.check(mirror.items.size == 150 && mirror.items.last().get(ModComponents.CARD)!!.species.path == "mew") { "deltas applied in order" }

        // Out of step: a skipped revision, another owner, a bad index. Each must ask for a resync and change nothing.
        helper.check(!mirror.accept(CollectionDeltaPayload(true, owner, 9, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "gap" }
        helper.check(!mirror.accept(CollectionDeltaPayload(true, UUID.randomUUID(), 8, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "owner" }
        helper.check(!mirror.accept(CollectionDeltaPayload(true, owner, 8, CollectionDeltaPayload.REMOVE, 999, ItemStack.EMPTY))) { "index" }
        helper.check(mirror.items.size == 150 && mirror.revision == 7) { "copy unchanged after rejected deltas" }

        // A chunk that doesn't belong to a copy in progress is refused; an empty section is one chunk.
        helper.check(!CollectionMirror().accept(chunks[1])) { "a middle chunk alone is refused" }
        val empty = CollectionMirror()
        helper.check(empty.accept(CollectionChunkPayload.chunks(false, owner, 0, emptyList()).single()) && empty.revision == 0) { "empty section" }
        helper.check(!CollectionMirror().accept(CollectionChunkPayload(false, owner, 0, Int.MAX_VALUE, 0, emptyList()))) { "absurd size refused" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cachedBinderEffectsNoticeChanges(helper: GameTestHelper) {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = helper.makeMockServerPlayerInLevel()
        val base = player.getAttributeValue(Attributes.MAX_HEALTH)
        val slot = AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories

        fun binderWith(health: Double, itemCardSlot0: ItemStack = ItemStack.EMPTY): ItemStack {
            val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
            items[BinderMenu.POCKET_START] = ItemStack(ModItems.POKEMON_CARD).also {
                it.set(
                    ModComponents.CARD,
                    CardData(ResourceLocation.parse("cobblemon:bulbasaur"), parseId("common"), listOf(CardEffect(parseId("max_health"), health)))
                )
            }
            items[BinderMenu.ITEM_START] = itemCardSlot0
            return ItemStack(ModItems.BINDER).also {
                it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
                it.set(ModComponents.BINDER_TIER, "netherite")
            }
        }

        val binder = binderWith(2.0)
        slot.setItem(0, binder)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 2.0) < 1e-6) { "first total" }

        // Same binder stack, contents changed in place (what the binder menu does).
        binder.set(ModComponents.BINDER_CONTENTS, binderWith(4.0).get(ModComponents.BINDER_CONTENTS)!!)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 4.0) < 1e-6) { "changed contents are seen" }

        // A grade added to the card counts too.
        val graded = binderWith(4.0)
        val items = BinderMenu.contents(graded)
        items[BinderMenu.POCKET_START].set(ModComponents.CARD_STATUS, CardStatus(grade = 10))
        binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 5.0) < 1e-6) { "grade change is seen (x1.25)" }

        // Party effects follow the same cache rules.
        helper.check(PartyCardEffects.forPlayer(player).isEmpty()) { "no item card yet" }
        val itemCard = TrainerCardItem.create(parseId("strength_band"), CustomCardKind.ITEM)!!
        binder.set(ModComponents.BINDER_CONTENTS, binderWith(4.0, itemCard).get(ModComponents.BINDER_CONTENTS)!!)
        helper.check(PartyCardEffects.forPlayer(player).containsKey(0)) { "item card seen at once" }

        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base) < 1e-6) { "removed binder clears effects" }
        helper.check(PartyCardEffects.forPlayer(player).isEmpty()) { "and party effects" }
        helper.succeed()
    }

    // ---- battles -------------------------------------------------------------------------------------------------

    /** A survival player with an Eevee in party slot 1 carrying a Strength Band, and a wild Rattata next to them. */
    private fun GameTestHelper.battleSetup(): Triple<ServerPlayer, PokemonEntity, String> {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = makeMockServerPlayerInLevel()
        player.setGameMode(GameType.SURVIVAL)
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val lead = PokemonProperties.parse("eevee level=50 ability=runaway").create()
        party.set(0, lead)
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        items[BinderMenu.ITEM_START] = TrainerCardItem.stack(
            TrainerCardData(parseId("strength_band"), parseId("rare"), listOf(CardEffect(parseId("battle_atk"), 0.1))),
            CustomCardKind.ITEM,
        )
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, binder)
        val wild = PokemonProperties.parse("rattata level=5").createEntity(level)
        wild.moveTo(absoluteVec(Vec3(1.5, 2.0, 1.5)))
        level.addFreshEntity(wild)
        return Triple(player, wild, lead.uuid.toString())
    }

    /** Removes the Pokémon a battle test put in the world: the wild one and any party Pokémon Cobblemon sent out. */
    private fun cleanUp(player: ServerPlayer, wild: PokemonEntity) {
        for (p in Cobblemon.storage.getParty(player)) p.entity?.discard()
        wild.discard()
    }

    private fun startBattle(player: ServerPlayer, wild: PokemonEntity, fleeDistance: Float? = null) =
        (
            (
                if (fleeDistance == null) {
                    BattleBuilder.pve(player, wild)
                } else {
                    BattleBuilder.pve(player, wild, fleeDistance = fleeDistance)
                }
                ) as? SuccessfulBattleStart
            )?.battle ?: throw AssertionError("battle did not start")

    /** Whether Showdown still holds item card stats for any of the battle's Pokémon. */
    private fun showdownHolds(battle: PokemonBattle): Boolean =
        showdownHas(*battle.actors.flatMap { a -> a.pokemonList.map { it.effectedPokemon.uuid.toString() } }.toTypedArray())

    private fun showdownHas(vararg ids: String): Boolean {
        val js = "(function(k){const m=globalThis.cobbleBoostersCards; return !!m && k.some(id => m.has(id));})(${com.google.gson.Gson().toJson(ids.toList())})"
        val service = ShowdownService.service
        val ctx = (service as GraalShowdownService).context
        return ctx.eval("js", js).asBoolean()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 300, batch = "battles")
    fun fleeingClearsBattleState(helper: GameTestHelper) {
        val (player, wild, _) = helper.battleSetup()
        // A flee distance smaller than the gap between player and wild Pokémon: Cobblemon's own per-tick flee check
        // ends the battle as soon as it runs, the same path as a player walking away. Nothing is moved.
        val battle = startBattle(player, wild, fleeDistance = 0.01F)
        // Item card entries are written while the battle starts.
        helper.check(battle.battleId in ItemCardBattles.activeBattles()) { "battle tracked once started" }
        helper.check(showdownHolds(battle)) { "Showdown has the item card stats once started" }
        helper.succeedWhen {
            helper.check(battle.ended) { "waiting for Cobblemon to end the battle on flee" }
            helper.check(battle.fled) { "the battle should have ended by fleeing" }
            helper.check(battle.battleId !in ItemCardBattles.activeBattles()) { "battle state cleared after flee" }
            helper.check(!showdownHolds(battle)) { "Showdown entries cleared after flee" }
            cleanUp(player, wild)
        }
    }

    /** A survival player with one level 50 Eevee, for player-vs-player battles. */
    private fun GameTestHelper.pvpPlayer(): ServerPlayer {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = makeMockServerPlayerInLevel()
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        party.set(0, PokemonProperties.parse("eevee level=50").create())
        return player
    }

    private fun ServerPlayer.trainerCards() = (0 until inventory.containerSize).count { inventory.getItem(it).has(ModComponents.TRAINER_CARD) }

    // A real player-vs-player battle that one side forfeits, through Cobblemon and Showdown: the winner must not get the
    // loser's card. Then the same victory without the forfeit, to show the drop was stopped by the forfeit check and
    // not by the event never reaching us.
    // Cobblemon waits two real seconds before announcing the winner, and the test server runs ticks faster than real
    // time (500 ticks a second or more), so the timeout is generous; it costs nothing when the test passes.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 20000, batch = "battles")
    fun forfeitedBattleDropsNoPlayerCard(helper: GameTestHelper) {
        val winner = helper.pvpPlayer()
        val loser = helper.pvpPlayer()
        val card = CardDataManager.data.trainerCards.getValue(parseId("ball_artisan"))
            .copy(player = loser.uuid.toString(), defeatDrop = TrainerCardDefinition.DefeatDrop(1.0, 0))
        PlayerCardDrops.cardsForTest = listOf(card)
        fun cleanUp() {
            PlayerCardDrops.cardsForTest = null
            for (p in listOf(winner, loser)) {
                for (pokemon in Cobblemon.storage.getParty(p)) pokemon.entity?.discard()
                p.inventory.clearContent()
            }
        }
        val (battle, loserActor, winnerActor) = try {
            val battle = (BattleBuilder.pvp1v1(winner, loser) as? SuccessfulBattleStart)?.battle ?: throw AssertionError("battle did not start")
            Triple(battle, battle.actors.first { it.uuid == loser.uuid }, battle.actors.first { it.uuid == winner.uuid })
        } catch (e: Throwable) {
            cleanUp()
            throw e
        }
        var forfeited = false
        // Wait (retried each tick) until the forfeit ended the battle, then check once.
        helper.startSequence()
            .thenWaitUntil {
                if (!forfeited && loserActor.request != null && loserActor.mustChoose) {
                    loserActor.setActionResponses(listOf(ForfeitActionResponse()))
                    forfeited = true
                }
                helper.check(forfeited && battle.ended) { "waiting for the forfeit to end the battle (forfeited $forfeited)" }
            }
            .thenExecute {
                try {
                    helper.check(battle.forfeitedBy === loserActor) { "the battle didn't end by the loser's forfeit" }
                    helper.check(battle.winners.any { it === winnerActor }) { "the other player didn't win: ${battle.winners}" }
                    helper.check(winner.trainerCards() == 0) { "a forfeit dropped the loser's card" }
                    battle.forfeitedBy = null
                    CobblemonEvents.BATTLE_VICTORY.post(BattleVictoryEvent(battle, listOf(winnerActor), listOf(loserActor), false))
                    helper.check(winner.trainerCards() == 1) { "the same win without a forfeit didn't drop the card" }
                } finally {
                    cleanUp()
                }
            }
            .thenSucceed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 300, batch = "battles")
    fun vanishedBattlesArePurged(helper: GameTestHelper) {
        // A battle that left Showdown entries behind and is no longer in Cobblemon's registry (a crash, another mod).
        val gone = UUID.randomUUID()
        val ghost = UUID.randomUUID().toString()
        ItemCardBattles.trackForTest(gone, mapOf(ghost to mapOf("atk" to 0.1)))
        helper.check(gone in ItemCardBattles.activeBattles()) { "stand-in battle tracked" }
        helper.check(showdownHas(ghost)) { "stand-in entry in Showdown" }

        // The next battle to start clears it.
        val (player, wild, _) = helper.battleSetup()
        val battle = startBattle(player, wild)
        try {
            helper.check(gone !in ItemCardBattles.activeBattles()) { "vanished battle purged" }
            helper.check(!showdownHas(ghost)) { "its Showdown entry removed" }
            helper.check(battle.battleId in ItemCardBattles.activeBattles()) { "new battle tracked" }
        } finally {
            battle.end()
            cleanUp(player, wild)
        }
        helper.succeed()
    }
}
