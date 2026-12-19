package dev.pigalot.cobbleboosters.packtest

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionMirror
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.EffectTypes
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import java.util.UUID
import kotlin.random.Random

/** The /cbtest parts that need CobbleBoosters. Only used when it is installed (see PackTestTools.hasMod). */
object BinderTools {
    private val random = Random(7)

    /** Kitted players and their two binder contents to alternate between when churning. */
    private val kitted = HashMap<UUID, Pair<ItemContainerContents, ItemContainerContents>>()

    private fun pokemonCard(): ItemStack? {
        val species = SpeciesCatalog.all
        val roller = CardDataManager.roller
        val entry = species[random.nextInt(species.size)]
        val rarities = roller.allowedRarities(entry.info)
        val card = roller.roll(entry.info, entry.id, random, rarities[random.nextInt(rarities.size)]) ?: return null
        val stack = CardFinishes.pokemonStack(card, random)
        stack.set(ModComponents.CARD_STATUS, CardStatus.of(stack).copy(grade = 6 + random.nextInt(5)))
        return stack
    }

    private fun binderContents(): ItemContainerContents {
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        for (i in 0 until 45) items[BinderMenu.POCKET_START + i] = pokemonCard() ?: ItemStack.EMPTY
        listOf("ball_artisan", "card_collector", "field_researcher", "night_trekker", "star_gazer").forEachIndexed { i, id ->
            items[BinderMenu.TRAINER_START + i] = TrainerCardItem.create(parseId(id)) ?: ItemStack.EMPTY
        }
        listOf("strength_band", "snowfall_charm", "spotlight", "heart_charm", "study_notes", "comfort_bell").forEachIndexed { i, id ->
            items[BinderMenu.ITEM_START + i] = TrainerCardItem.create(parseId(id), CustomCardKind.ITEM) ?: ItemStack.EMPTY
        }
        return ItemContainerContents.fromItems(items)
    }

    /**
     * A worn binder with one Hyper Rare card for every potion effect in the loaded data (vanilla and other mods'), at
     * its data value, so each should be applied at level I. Returns the potion ids it expects.
     */
    fun wearPotions(player: ServerPlayer): List<String> {
        val defs = CardDataManager.data.effects.values.filter { it.type == EffectTypes.MOB_EFFECT }
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        defs.forEachIndexed { i, d ->
            val card = CardData(
                ResourceLocation.parse("cobblemon:potion_test_$i"),
                parseId("hyper_rare"),
                listOf(CardEffect(d.id, 0.0)),
            )
            items[BinderMenu.POCKET_START + i] =
                ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, CardValues.card(card)) }
        }
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        val slot = AccessoriesCapability.get(player)?.containers?.get(ActiveCardEffects.SLOT) ?: throw IllegalStateException("no binder slot")
        slot.accessories.setItem(0, binder)
        ActiveCardEffects.update(player)
        return defs.map { it.params.get("effect").asString }.sorted()
    }

    /** A worn Netherite binder with every slot filled (45 Pokémon cards with finishes and grades, 5 trainer, 6 item). */
    fun kit(player: ServerPlayer) {
        val a = binderContents()
        val b = binderContents()
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, a)
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        val slot = AccessoriesCapability.get(player)?.containers?.get(ActiveCardEffects.SLOT)
            ?: throw IllegalStateException("no ${ActiveCardEffects.SLOT} accessory slot")
        slot.accessories.setItem(0, binder)
        kitted[player.uuid] = a to b
    }

    /** Puts the four shipped team badges in the first trainer slots of [player]'s worn binder. */
    fun badges(player: ServerPlayer) {
        val binder = ActiveCardEffects.wornBinder(player) ?: return
        val items = BinderMenu.contents(binder)
        listOf("explorer_badge", "scholar_badge", "collector_badge", "ranger_badge").forEachIndexed { i, id ->
            dev.pigalot.cobbleboosters.card.TrainerCardItem.create(parseId(id))?.let { items[BinderMenu.TRAINER_START + i] = it }
        }
        binder.set(ModComponents.BINDER_CONTENTS, net.minecraft.world.item.component.ItemContainerContents.fromItems(items))
    }

    fun churn(server: MinecraftServer, flip: Boolean) {
        for (player in server.playerList.players) {
            val (a, b) = kitted[player.uuid] ?: continue
            ActiveCardEffects.wornBinder(player)?.set(ModComponents.BINDER_CONTENTS, if (flip) a else b)
        }
    }

    fun strip(player: ServerPlayer) {
        AccessoriesCapability.get(player)?.containers?.get(ActiveCardEffects.SLOT)?.accessories?.setItem(0, ItemStack.EMPTY)
        kitted.remove(player.uuid)
    }

    /** A Netherite binder with Collection Link in the main hand (slot 0), for scripted clients to open. */
    fun handBinder(player: ServerPlayer) {
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_TIER, "netherite")
            it.set(ModComponents.BINDER_ADDONS, listOf(parseId("collection_link")))
        }
        player.inventory.setItem(0, binder)
        player.inventory.selected = 0
    }

    fun fillCollection(player: ServerPlayer, count: Int) {
        repeat(count) { pokemonCard()?.let { CollectionService.store(player, it, team = false) } }
    }

    fun teamFill(player: ServerPlayer, count: Int): Int {
        var stored = 0
        repeat(count) { pokemonCard()?.let { if (CollectionService.store(player, it, team = true).isEmpty) stored++ } }
        return stored
    }

    fun teamInfo(player: ServerPlayer): String {
        val team = CollectionService.teamFor(player) ?: return "cbtest teaminfo ${player.scoreboardName}: no team"
        val list = CollectionStore.get(player.server).list(team.id, true)
        return "cbtest teaminfo ${player.scoreboardName}: team=${team.id} members=${team.members.size} size=${list.size} " +
            "revision=${CollectionService.revisionOf(team.id, true)} fingerprint=${CollectionMirror.fingerprint(list)}"
    }

    /** A team section's state by team id, so it can be checked after every member has left. */
    fun teamState(server: MinecraftServer, team: UUID): String {
        val list = CollectionStore.get(server).list(team, true)
        return "cbtest teamstate $team: size=${list.size} revision=${CollectionService.revisionOf(team, true)} " +
            "fingerprint=${CollectionMirror.fingerprint(list)}"
    }

    fun kittedOnline(server: MinecraftServer) = server.playerList.players.count { it.uuid in kitted }
}
