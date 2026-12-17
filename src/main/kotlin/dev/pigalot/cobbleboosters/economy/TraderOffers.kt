package dev.pigalot.cobbleboosters.economy

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.TraderOffer
import dev.pigalot.cobbleboosters.data.Weighted
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.npc.WanderingTrader
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.trading.ItemCost
import net.minecraft.world.item.trading.MerchantOffer
import net.minecraft.world.item.trading.MerchantOffers
import java.util.Optional
import kotlin.random.Random

/**
 * Adds the `trader_offer` data's offers to wandering traders (see [TraderOffer]). Vanilla can't add trader offers from
 * a datapack, and Fabric's trade lists would take the place of vanilla trades, so the offers are added to each trader
 * once, the first time it is in a world, after its vanilla trades. The tag [TAG] marks traders that had their turn.
 */
object TraderOffers {
    const val TAG = "cobbleboosters_offers"

    fun register() {
        ServerEntityEvents.ENTITY_LOAD.register { entity, _ ->
            // Exactly the vanilla trader, not other mods' kinds of it. Tagged even with no offers loaded: once only.
            if (entity !is WanderingTrader || entity.type != EntityType.WANDERING_TRADER || TAG in entity.tags) return@register
            entity.addTag(TAG)
            val offers = CardDataManager.data.traderOffers
            if (offers.isEmpty()) return@register
            try {
                addTo(entity.offers, offers, Random(entity.random.nextLong()))
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.warn("Wandering trader card offers failed: {}", e.toString())
            }
        }
    }

    /** Rolls each of [offers] and adds what comes up to [list]. */
    fun addTo(list: MerchantOffers, offers: List<TraderOffer>, random: Random) {
        for (offer in offers) {
            repeat(offer.rolls) {
                if (random.nextDouble() < offer.chance) make(offer, random)?.let(list::add)
            }
        }
    }

    /** One offer from [offer], or null if nothing could be made (no species of that rarity, an unknown card). */
    fun make(offer: TraderOffer, random: Random): MerchantOffer? {
        var rarity: ResourceLocation? = null
        val result: ItemStack = when (val sells = offer.sells) {
            is TraderOffer.Sells.Card -> {
                val data = CardDataManager.data
                val roller = CardDataManager.roller
                val wanted = sells.rarity.pick(data, random)
                val species = SpeciesCatalog.all.let { all ->
                    if (wanted == null) all else all.filter { s -> roller.allowedRarities(s.info).any { it.id == wanted.id } }
                }
                if (species.isEmpty()) return null
                val pick = species[random.nextInt(species.size)]
                val card = roller.roll(pick.info, pick.id, random, wanted) ?: return null
                rarity = card.rarity
                CardFinishes.pokemonStack(card, random)
            }
            is TraderOffer.Sells.Booster -> {
                val id = Weighted.pick(sells.weights.entries.toList(), random) { it.value.toDouble() }?.key ?: return null
                BoosterPackItem.stack(id)
            }
            is TraderOffer.Sells.Custom -> {
                val kind = when (sells.kind) {
                    "item_card" -> CustomCardKind.ITEM
                    "meta_card" -> CustomCardKind.META
                    else -> CustomCardKind.TRAINER
                }
                TrainerCardItem.create(sells.card, kind) ?: return null
            }
            is TraderOffer.Sells.Item -> {
                val item = BuiltInRegistries.ITEM.get(sells.item)
                if (item == Items.AIR) return null
                ItemStack(item, sells.count.coerceAtMost(item.defaultMaxStackSize))
            }
        }
        val costs = offer.priceFor(rarity).map { cost ->
            val item = BuiltInRegistries.ITEM.get(cost.item)
            if (item == Items.AIR) return null
            val count = if (cost.max > cost.min) random.nextInt(cost.min, cost.max + 1) else cost.min
            ItemCost(item, count.coerceAtMost(item.defaultMaxStackSize))
        }
        if (costs.isEmpty()) return null
        return MerchantOffer(costs[0], Optional.ofNullable(costs.getOrNull(1)), result, offer.maxUses, offer.xp, offer.priceMultiplier)
    }
}
