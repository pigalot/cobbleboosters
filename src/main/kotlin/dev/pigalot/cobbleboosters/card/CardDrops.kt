package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.DropDelivery
import dev.pigalot.cobbleboosters.data.DropTrigger
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.EffectTypes
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetRules
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.Vec3
import kotlin.random.Random

/**
 * Pokémon dropping their own card, driven by `card_drop` rules:
 * - capture: the player catches it;
 * - defeat: it faints in battle against the player (wild, or an NPC trainer's when the rule allows); every player
 *   on the other side of the battle rolls;
 * - kill: the player kills a wild Pokémon outside battle (dropped where it died by default).
 * The player's `card_drop_chance` and `card_drop_luck` card effects apply.
 */
object CardDrops {
    fun register() {
        CobblemonEvents.POKEMON_CAPTURED.subscribe(Priority.NORMAL) { event ->
            safely { handle(event.player, event.pokemon, DropTrigger.CAPTURE, npcOwned = false, at = null) }
        }

        CobblemonEvents.BATTLE_FAINTED.subscribe(Priority.NORMAL) { event ->
            safely {
                val actor = event.killed.actor
                if (actor.type == ActorType.PLAYER) return@safely
                val losers = actor.getPlayerUUIDs().toSet()
                for (player in event.battle.players) {
                    if (player.uuid in losers) continue
                    handle(
                        player,
                        event.killed.originalPokemon,
                        DropTrigger.DEFEAT,
                        npcOwned = actor.type == ActorType.NPC,
                        at = event.killed.entity?.position()
                    )
                }
            }
        }

        ServerLivingEntityEvents.AFTER_DEATH.register { entity, source ->
            if (entity !is PokemonEntity || entity.isBattling || !entity.pokemon.isWild()) return@register
            val player = source.entity as? ServerPlayer ?: return@register
            safely { handle(player, entity.pokemon, DropTrigger.KILL, npcOwned = false, at = entity.position()) }
        }
    }

    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            CobbleBoosters.LOGGER.error("Card drop failed", e)
        }
    }

    private fun effectFilter(trigger: DropTrigger, types: Collection<String>): (EffectDefinition) -> Boolean = { def ->
        val t = def.params.get("trigger")?.asString
        (t == null || t == trigger.id) && ActiveCardEffects.typeFilter(types)(def)
    }

    /**
     * [card] with the mark of a set whose `drop_mark` covers [dimension] and has a slot it fits (see SetRules.dropMark),
     * its effects rolled again so set-only pool entries count. Unchanged if no set marks it.
     */
    fun markForSet(card: CardData, info: SpeciesInfo, dimension: ResourceLocation, random: Random): CardData {
        val set = SetRules.dropMark(SetRegistry.sets.values, card, dimension, random) ?: return card
        val data = CardDataManager.data
        // Only rolled again when the set has its own pool entries; otherwise the drop's roll stands.
        val setPools = data.pools.any { p -> p.set == set || p.entries.any { it.set == set } }
        val rarity = data.raritiesById[card.rarity]
        if (!setPools || rarity == null) return card.copy(set = set)
        return card.copy(set = set, effects = CardDataManager.roller.rollEffects(info.withForm(card.form), rarity, random, set))
    }

    /** Rolls every matching rule for [player]; returns the cards that dropped. Public for game tests. */
    fun handle(player: ServerPlayer, pokemon: Pokemon, trigger: DropTrigger, npcOwned: Boolean, at: Vec3?, random: Random = Random.Default): List<CardData> {
        val data = CardDataManager.data
        val dimension = player.level().dimension().location()
        val rules = data.cardDrops.filter { it.trigger == trigger && (!npcOwned || it.includeNpc) && it.dimensions.test(dimension) }
        if (rules.isEmpty()) return emptyList()

        val species = pokemon.species
        val info = PokemonCardItem.speciesInfo(species)
        val types = pokemon.types.map { it.showdownId }
        val bonus = ActiveCardEffects.sum(player, EffectTypes.CARD_DROP_CHANCE, effectFilter(trigger, types))
        val luck = ActiveCardEffects.sum(player, EffectTypes.CARD_DROP_LUCK, effectFilter(trigger, types))
        val roller = CardDropRoller(data, CardDataManager.roller)
        val form = pokemon.form.formOnlyShowdownId().takeIf { f -> CardDataManager.economy.cardForms.any { f in it.forms } }

        val dropped = mutableListOf<CardData>()
        for (rule in rules) {
            val rolled = roller.roll(rule, info.copy(types = types.toSet()), species.resourceIdentifier, pokemon.shiny, bonus, luck, random, form) ?: continue
            val card = markForSet(rolled, info.copy(types = types.toSet()), dimension, random)
            dropped += card
            // A shiny Pokémon gives a shiny card (economy `shiny.from_shiny_catch`); otherwise the normal shiny roll.
            val shiny = if (pokemon.shiny && CardDataManager.economy.shiny.fromShinyCatch) true else null
            val stack = CardFinishes.pokemonStack(card, random, shiny)
            deliver(player, stack, if (rule.delivery == DropDelivery.GROUND) at else null)
            ModStats.add(player, ModStats.CARD_DROPS)
            val rarityName = CardDisplayRegistry.rarityName(card.rarity).withStyle { it.withColor(CardDisplayRegistry.rarity(card.rarity)?.color ?: 0xFFFFFF) }
            player.displayClientMessage(Component.translatable("message.cobbleboosters.card_drop", CardForms.name(card), rarityName), true)
            player.level().playSound(null, player.x, player.y, player.z, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.4f, 1.6f)
        }
        return dropped
    }

    private fun deliver(player: ServerPlayer, stack: ItemStack, at: Vec3?) {
        if (at == null) {
            player.giveOrDrop(stack)
            return
        }
        val item = ItemEntity(player.level(), at.x, at.y + 0.5, at.z, stack)
        item.setPickUpDelay(10)
        player.level().addFreshEntity(item)
    }
}
