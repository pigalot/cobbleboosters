package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.giveOrDrop
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import kotlin.random.Random

/**
 * Trainer cards about a player with `defeat_drop`: when that player loses a battle against other players, each winning
 * player has the card's chance of getting it. A forfeit doesn't count. Every try (hit or miss) starts a cooldown for that
 * loser, winner and card, so rebattling until the roll hits doesn't work. Cooldowns are kept in memory and reset when the
 * server restarts.
 */
object PlayerCardDrops {
    private data class DropKey(val loser: UUID, val winner: UUID, val card: ResourceLocation)

    /** When each loser, winner and card was last tried (wall clock; forgotten when the server stops). */
    private val lastTry = HashMap<DropKey, Long>()

    /** Game tests: cards to use in place of the loaded ones, so a battle test can make a card about a mock player. */
    var cardsForTest: Collection<TrainerCardDefinition>? = null

    fun register() {
        ServerLifecycleEvents.SERVER_STOPPED.register { lastTry.clear() }
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL) { event ->
            // Giving up isn't being beaten: otherwise two players could trade cards with turn-one forfeits.
            if (event.battle.forfeitedBy != null) return@subscribe
            val winners = event.winners.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity }
            val losers = event.losers.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity }
            if (winners.isEmpty() || losers.isEmpty()) return@subscribe
            try {
                handle(winners, losers, cardsForTest ?: CardDataManager.data.trainerCards.values)
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Player card drops failed: {}", e.toString())
            }
        }
    }

    /** Rolls every droppable card of each loser for each winner. Returns the cards given (for tests). */
    fun handle(
        winners: List<ServerPlayer>,
        losers: List<ServerPlayer>,
        cards: Collection<TrainerCardDefinition> = CardDataManager.data.trainerCards.values,
        random: Random = Random.Default,
        now: Long = System.currentTimeMillis(),
    ): List<kotlin.Pair<ServerPlayer, TrainerCardDefinition>> {
        val droppable = cards.filter { it.player != null && it.defeatDrop != null }
        if (droppable.isEmpty()) return emptyList()
        val given = mutableListOf<kotlin.Pair<ServerPlayer, TrainerCardDefinition>>()
        for (loser in losers) {
            val theirs = droppable.filter { about(it, loser) }
            for (card in theirs) {
                val drop = card.defeatDrop!!
                for (winner in winners) {
                    val key = DropKey(loser.uuid, winner.uuid, card.id)
                    val cooldown = drop.cooldownMinutes * 60_000L
                    val last = lastTry[key]
                    if (last != null && now - last < cooldown) continue
                    // The cooldown starts on every try, so the chance really limits how often the card drops.
                    lastTry[key] = now
                    if (random.nextDouble() >= drop.chance) continue
                    val stack = TrainerCardItem.create(card.id) ?: continue
                    winner.giveOrDrop(stack)
                    // With English fallback text, so 0.2.1 clients (which don't have this line) can still read it.
                    winner.sendSystemMessage(
                        Component.translatableWithFallback(
                            "message.cobbleboosters.player_card_drop",
                            "You beat %s and got %s!",
                            loser.displayName,
                            stack.hoverName
                        ),
                    )
                    given += winner to card
                }
            }
        }
        // Tries older than every card's cooldown can't matter any more (worked out from the cards now, so a reload that
        // lengthens a cooldown keeps them).
        val longest = droppable.maxOf { it.defeatDrop!!.cooldownMinutes } * 60_000L
        lastTry.values.removeIf { now - it > longest }
        return given
    }

    /** Whether [card] is about [player]: by UUID, or by name (any case). */
    fun about(card: TrainerCardDefinition, player: ServerPlayer): Boolean {
        val who = card.player ?: return false
        return who.equals(player.uuid.toString(), ignoreCase = true) || who.equals(player.gameProfile.name, ignoreCase = true)
    }
}
