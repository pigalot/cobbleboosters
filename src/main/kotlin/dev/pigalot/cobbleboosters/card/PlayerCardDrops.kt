package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.battles.actor.PlayerBattleActor
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.giveOrDrop
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import kotlin.random.Random

/**
 * Cards about a player with `defeat_drop`: when that player loses a battle against other players, each winning player
 * has the card's chance of getting it. The same loser, winner and card wait `cooldown_minutes` before it can drop again.
 */
object PlayerCardDrops {
    private data class DropKey(val loser: UUID, val winner: UUID, val card: ResourceLocation)

    /** When each loser, winner and card last dropped (server uptime; forgotten on restart). */
    private val lastDrop = HashMap<DropKey, Long>()

    fun register() {
        CobblemonEvents.BATTLE_VICTORY.subscribe(Priority.NORMAL) { event ->
            val winners = event.winners.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity }
            val losers = event.losers.filterIsInstance<PlayerBattleActor>().mapNotNull { it.entity }
            if (winners.isEmpty() || losers.isEmpty()) return@subscribe
            try {
                handle(winners, losers)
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
                    if (winner.uuid == loser.uuid) continue
                    val key = DropKey(loser.uuid, winner.uuid, card.id)
                    val last = lastDrop[key]
                    if (last != null && now - last < drop.cooldownMinutes * 60_000L) continue
                    if (random.nextDouble() >= drop.chance) continue
                    val stack = TrainerCardItem.create(card.id) ?: continue
                    lastDrop[key] = now
                    winner.giveOrDrop(stack)
                    winner.displayClientMessage(Component.translatable("message.cobbleboosters.player_card_drop", loser.displayName, stack.hoverName), true)
                    given += winner to card
                }
            }
        }
        return given
    }

    /** Whether [card] is about [player]: by UUID, or by name (any case). */
    fun about(card: TrainerCardDefinition, player: ServerPlayer): Boolean {
        val who = card.player ?: return false
        return who.equals(player.uuid.toString(), ignoreCase = true) || who.equals(player.gameProfile.name, ignoreCase = true)
    }
}
