package dev.pigalot.cobbleboosters.gametest

import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.Outcome
import dev.pigalot.cobbleboosters.economy.TraderOffers
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu
import dev.pigalot.cobbleboosters.economy.WorkbenchOpenData
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.item.trading.MerchantOffers
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/** The card economy in a real server: Workbench actions, dust, meta cards, add-ons, status effects, auto-dust. */
class EconomyGameTests : FabricGameTest {

    private fun card(species: String, rarity: String, status: CardStatus = CardStatus.NONE, vararg effects: Pair<String, Double>): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            it.set(
                ModComponents.CARD,
                CardData(
                    ResourceLocation.parse("cobblemon:$species"),
                    parseId(rarity),
                    effects.map { (id, v) ->
                        CardEffect(parseId(id), v)
                    }
                )
            )
            if (status != CardStatus.NONE) it.set(ModComponents.CARD_STATUS, status)
        }

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel().also { it.inventory.clearContent() }

    private fun workbench(player: ServerPlayer, actions: List<String> = WorkbenchOpenData.ALL, block: Boolean = true) =
        WorkbenchMenu(1, player.inventory, WorkbenchOpenData(actions, -1, block))

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun dust(player: ServerPlayer) = EconomyService.wallet(player).dust

    private fun setDust(player: ServerPlayer, n: Long) {
        EconomyService.wallet(player).dust = n
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun economyDataLoads(helper: GameTestHelper) {
        val e = CardDataManager.economy
        helper.check(e.foils.size == 5) { "expected 5 foils, got ${e.foils.keys}" }
        helper.check(e.metaCards.size == 7) { "expected 7 meta cards, got ${e.metaCards.keys}" }
        helper.check(e.addons.size == 5) { "expected 5 add-ons, got ${e.addons.keys}" }
        helper.check(e.craftRandomEnabled && e.mergeEnabled && e.tradeUpEnabled && e.gradingEnabled && e.craftPokedexEnabled) { "all actions on by default" }
        helper.check(CardDataManager.data.pools.flatMap { it.entries }.any { it.foilOnly }) { "default pools have foil-only effects" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun dustingPaysAndSkipsLockedCards(helper: GameTestHelper) {
        val player = helper.player()
        val menu = workbench(player)
        menu.put(0, card("bulbasaur", "rare")) // 25
        menu.put(1, card("charmander", "common", CardStatus(grade = 10))) // 5 * 2 = 10
        menu.put(2, card("squirtle", "ultra_rare", CardStatus(locked = true)))
        menu.put(3, ItemStack(ModItems.CARD_DUST, 3)) // 30
        menu.press(player, WorkbenchMenu.BUTTON_DUST)
        helper.check(dust(player) == 65L) { "expected 65 dust, got ${dust(player)}" }
        helper.check(menu.item(0).isEmpty && menu.item(1).isEmpty && menu.item(3).isEmpty) { "dusted cards are used up" }
        helper.check(!menu.item(2).isEmpty) { "locked card stays" }

        menu.press(player, WorkbenchMenu.BUTTON_WITHDRAW)
        helper.check(player.inventory.countItem(ModItems.CARD_DUST) == 6 && dust(player) == 5L) { "withdraw 6 dust items, 5 dust left: ${dust(player)}" }
        menu.press(player, WorkbenchMenu.BUTTON_DEPOSIT)
        helper.check(player.inventory.countItem(ModItems.CARD_DUST) == 0 && dust(player) == 65L) { "deposit back to 65" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun randomCraftCostsDustAndCountsPity(helper: GameTestHelper) {
        val player = helper.player()
        val menu = workbench(player)
        menu.press(player, WorkbenchMenu.BUTTON_CRAFT_RANDOM)
        helper.check(menu.item(WorkbenchMenu.OUTPUT).isEmpty) { "no craft without dust" }
        setDust(player, 1000)
        menu.press(player, WorkbenchMenu.BUTTON_CRAFT_RANDOM)
        helper.check(BinderMenu.isCard(menu.item(WorkbenchMenu.OUTPUT))) { "crafted card in the output" }
        helper.check(dust(player) == 850L) { "cost 150, left ${dust(player)}" }
        // At the pity threshold the next craft is Double Rare or better.
        EconomyService.wallet(player).pity = CardDataManager.economy.pityAfter - 1
        val pity = (EconomyService.craftRandom(player) as Outcome.Ok).value.get(ModComponents.CARD)!!
        val order = CardDataManager.data.raritiesById.getValue(pity.rarity).order
        helper.check(order >= CardDataManager.data.raritiesById.getValue(parseId("double_rare")).order) { "pity craft was ${pity.rarity}" }
        helper.check(EconomyService.wallet(player).pity == 0) { "pity resets" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun mergeTwoCommonsMakesAnUncommon(helper: GameTestHelper) {
        val player = helper.player()
        setDust(player, 100)
        val menu = workbench(player)
        menu.put(0, card("bulbasaur", "common", CardStatus.NONE, "catch_rate" to 0.01))
        menu.put(1, card("bulbasaur", "common", CardStatus(shiny = true), "catch_rate" to 0.02))
        menu.press(player, WorkbenchMenu.BUTTON_MERGE)
        val out = menu.item(WorkbenchMenu.OUTPUT)
        val data = out.get(ModComponents.CARD)
        helper.check(data?.rarity == parseId("uncommon")) { "merged rarity ${data?.rarity}" }
        helper.check(CardStatus.of(out).shiny) { "a shiny copy keeps the result shiny" }
        helper.check(menu.item(0).isEmpty && menu.item(1).isEmpty) { "copies used up" }
        helper.check(dust(player) == 90L) { "merge cost 10, left ${dust(player)}" }

        // Mismatched species fail and keep the cards.
        menu.put(0, card("bulbasaur", "common"))
        menu.put(1, card("ivysaur", "common"))
        menu.press(player, WorkbenchMenu.BUTTON_MERGE)
        helper.check(!menu.item(0).isEmpty && !menu.item(1).isEmpty) { "failed merge keeps cards" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun tradeUpTenCommons(helper: GameTestHelper) {
        val player = helper.player()
        val menu = workbench(player)
        val species = listOf("bulbasaur", "charmander", "squirtle", "pidgey", "rattata", "caterpie", "weedle", "spearow", "ekans", "zubat")
        species.forEachIndexed { i, s -> menu.put(i, card(s, "common")) }
        menu.press(player, WorkbenchMenu.BUTTON_TRADE)
        val out = menu.item(WorkbenchMenu.OUTPUT).get(ModComponents.CARD)
        helper.check(out?.rarity == parseId("uncommon")) { "trade-up gives an uncommon, got ${out?.rarity}" }
        helper.check((0 until 10).all { menu.item(it).isEmpty }) { "inputs used up" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun gradingAndGradeUpgrades(helper: GameTestHelper) {
        val player = helper.player()
        setDust(player, 1000)
        val menu = workbench(player)
        menu.put(WorkbenchMenu.TARGET, card("eevee", "rare"))
        menu.press(player, WorkbenchMenu.BUTTON_GRADE)
        val grade = CardStatus.of(menu.item(WorkbenchMenu.TARGET)).grade
        helper.check(grade in 6..10) { "graded $grade (default odds are 6-10)" }
        helper.check(dust(player) == 900L) { "grading cost 100" }
        menu.press(player, WorkbenchMenu.BUTTON_GRADE)
        helper.check(dust(player) == 900L) { "can't grade twice" }

        menu.put(WorkbenchMenu.TARGET, card("eevee", "rare", CardStatus(grade = 5)))
        menu.press(player, WorkbenchMenu.BUTTON_GRADE_UP)
        val after = CardStatus.of(menu.item(WorkbenchMenu.TARGET)).grade
        helper.check(after in 5..6) { "upgrade from 5 gives 5 or 6, got $after" }
        helper.check(dust(player) == 800L) { "upgrade from 5 costs 100, left ${dust(player)}" }
        helper.succeed()
    }

    // The God Pack Charm goes on a booster (not a card), and that booster opens with only shiny, high-rarity Pokémon.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun godPackCharmMakesAGodPack(helper: GameTestHelper) {
        val player = helper.player()
        val charm = { TrainerCardItem.create(parseId("god_pack_charm"), CustomCardKind.META)!! }
        val onCard = EconomyService.applyMeta(player, card("pikachu", "common"), charm())
        helper.check(onCard is Outcome.Fail) { "the God Pack Charm went on a card: $onCard" }

        val stack = BoosterPackItem.stack(parseId("standard")).copyWithCount(3)
        val onStack = EconomyService.applyMeta(player, stack, charm())
        helper.check(onStack is Outcome.Fail && !stack.getOrDefault(ModComponents.GOD_PACK, false)) { "one charm made a stack of god packs" }

        val booster = BoosterPackItem.stack(parseId("standard"))
        val applied = EconomyService.applyMeta(player, booster, charm())
        helper.check(applied is Outcome.Ok && booster.getOrDefault(ModComponents.GOD_PACK, false)) { "charm didn't make a god pack: $applied" }
        helper.check(EconomyService.applyMeta(player, booster, charm()) is Outcome.Fail) { "a god pack took a second charm" }

        player.setItemInHand(InteractionHand.MAIN_HAND, booster)
        booster.item.use(helper.level, player, InteractionHand.MAIN_HAND)
        val pulled = (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }.filter { it.has(ModComponents.CARD) }
        val god = setOf("double_rare", "ultra_rare", "illustration_rare", "special_illustration_rare", "hyper_rare").map(::parseId).toSet()
        helper.check(pulled.size >= 9) { "god pack gave ${pulled.size} Pokémon cards" }
        helper.check(
            pulled.all {
                it.get(ModComponents.CARD)!!.rarity in god
            }
        ) { "god pack rarities: ${pulled.map { it.get(ModComponents.CARD)!!.rarity.path }}" }
        helper.check(pulled.all { CardStatus.of(it).shiny }) { "not every god pack card is shiny" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun wanderingTradersSellCardsOnTopOfVanillaTrades(helper: GameTestHelper) {
        val trader = EntityType.WANDERING_TRADER.create(helper.level)!!
        trader.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
        helper.level.addFreshEntity(trader)
        val tagged = TraderOffers.TAG in trader.tags
        val count = trader.offers.size

        // The shipped card offer, every time: a card for card dust, priced by its rarity.
        val shipped = CardDataManager.data.traderOffers.first { it.id == parseId("cards") }
        val list = MerchantOffers()
        TraderOffers.addTo(list, listOf(shipped.copy(rolls = 20, chance = 1.0)), kotlin.random.Random(7))
        trader.discard()
        helper.check(tagged) { "the trader wasn't marked as having card offers" }
        helper.check(count >= 6) { "the trader has $count offers: vanilla's 6 were cut" }
        helper.check(list.size == 20) { "${list.size} of 20 card offers made" }
        for (o in list) {
            val card = o.result.get(ModComponents.CARD)
            helper.check(card != null) { "a card offer sold ${o.result}" }
            val price = shipped.priceFor(card!!.rarity)
            val cost = o.baseCostA
            helper.check(cost.item == ModItems.CARD_DUST && cost.count in price[0].min..price[0].max) {
                "a ${card.rarity.path} card costs $cost"
            }
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun metaCardsChangeCardsAndAreUsedUp(helper: GameTestHelper) {
        val player = helper.player()
        val menu = workbench(player)
        menu.put(WorkbenchMenu.TARGET, card("pikachu", "common", CardStatus.NONE, "catch_rate" to 0.01))
        menu.put(WorkbenchMenu.TOOL, TrainerCardItem.create(parseId("holo_coat"), CustomCardKind.META)!!)
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        val status = CardStatus.of(menu.item(WorkbenchMenu.TARGET))
        helper.check(status.foil == "cobbleboosters:holo") { "holo coat gives Holo, got '${status.foil}'" }
        helper.check(status.foilEffects.size == 1) { "Holo rolls one foil effect, got ${status.foilEffects}" }
        helper.check(menu.item(WorkbenchMenu.TOOL).isEmpty) { "meta card used up" }

        menu.put(WorkbenchMenu.TOOL, TrainerCardItem.create(parseId("rare_candy_card"), CustomCardKind.META)!!)
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        val rarity = menu.item(WorkbenchMenu.TARGET).get(ModComponents.CARD)!!.rarity
        helper.check(rarity == parseId("uncommon")) { "rare candy: common -> uncommon, got $rarity" }
        helper.check(CardStatus.of(menu.item(WorkbenchMenu.TARGET)).isFoil) { "finish kept through rarity up" }

        // Shiny charm only works on Pokémon cards: a trainer card target fails and keeps the meta card.
        menu.put(WorkbenchMenu.TARGET, TrainerCardItem.create(parseId("star_gazer"))!!)
        menu.put(WorkbenchMenu.TOOL, TrainerCardItem.create(parseId("shiny_charm_card"), CustomCardKind.META)!!)
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(!menu.item(WorkbenchMenu.TOOL).isEmpty) { "failed use keeps the meta card" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun addonsGoOnTheTargetAtTheWorkbenchAndOnTheOpenBinderInAWorkshop(helper: GameTestHelper) {
        val player = helper.player()
        // A Workshop fits add-ons to its own binder (it is locked in place, so it can't go in the target slot), and
        // never to a different binder put in the target slot.
        val own = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        val other = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        val workshop = WorkbenchMenu(1, player.inventory, WorkbenchOpenData(WorkbenchOpenData.ALL, 0, false), { true }, own)
        workshop.put(WorkbenchMenu.TARGET, other)
        workshop.put(WorkbenchMenu.TOOL, BinderAddonItem.stack(parseId("collection_link")))
        workshop.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(own.get(ModComponents.BINDER_ADDONS) == listOf(parseId("collection_link"))) { "the Workshop fits the add-on to its binder" }
        helper.check(other.getOrDefault(ModComponents.BINDER_ADDONS, emptyList()).isEmpty()) { "not to the binder in the target slot" }
        helper.check(workshop.item(WorkbenchMenu.TOOL).isEmpty) { "the add-on is used up" }

        // A Workshop menu that doesn't know its binder (never the case in play) refuses.
        val unknown = workbench(player, block = false)
        unknown.put(WorkbenchMenu.TARGET, other)
        unknown.put(WorkbenchMenu.TOOL, BinderAddonItem.stack(parseId("collection_link")))
        unknown.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(other.getOrDefault(ModComponents.BINDER_ADDONS, emptyList()).isEmpty()) { "no binder, no add-on" }

        val binder = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }

        val menu = workbench(player)
        menu.put(WorkbenchMenu.TARGET, binder)
        menu.put(WorkbenchMenu.TOOL, BinderAddonItem.stack(parseId("collection_link")))
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(binder.get(ModComponents.BINDER_ADDONS) == listOf(parseId("collection_link"))) { "collection link applied" }
        // Card Press needs an iron binder or better.
        menu.put(WorkbenchMenu.TOOL, BinderAddonItem.stack(parseId("card_press")))
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(parseId("card_press") !in binder.getOrDefault(ModComponents.BINDER_ADDONS, emptyList())) { "card press refused on leather" }
        binder.set(ModComponents.BINDER_TIER, "iron")
        menu.press(player, WorkbenchMenu.BUTTON_APPLY)
        helper.check(parseId("card_press") in binder.getOrDefault(ModComponents.BINDER_ADDONS, emptyList())) { "card press on iron" }

        helper.check(EconomyService.unlocks(binder) == setOf("collection", "merge", "trade_up")) { "unlocks ${EconomyService.unlocks(binder)}" }
        helper.check(BinderItem.workshopActions(binder) == listOf("merge", "trade_up")) { "workshop ${BinderItem.workshopActions(binder)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun workshopBackButtonReturnsToTheBinder(helper: GameTestHelper) {
        val player = helper.player()
        var back = 0
        val workshop = workbench(player, block = false).also { it.backToBinder = { back++ } }
        helper.check(workshop.press(player, WorkbenchMenu.BUTTON_BACK) && back == 1) { "Workshop back button reopens the binder" }
        val block = workbench(player).also { it.backToBinder = { back++ } }
        helper.check(!block.press(player, WorkbenchMenu.BUTTON_BACK) && back == 1) { "the Workbench block has no binder to go back to" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun workshopOnlyAllowsUnlockedActions(helper: GameTestHelper) {
        val player = helper.player()
        setDust(player, 1000)
        val menu = workbench(player, listOf("merge"), block = false)
        helper.check(!menu.clickMenuButton(player, WorkbenchMenu.BUTTON_TAB + WorkbenchMenu.Tab.GRADE.ordinal)) { "grade tab locked" }
        menu.put(0, card("eevee", "rare"))
        menu.press(player, WorkbenchMenu.BUTTON_DUST)
        helper.check(dust(player) == 1000L && !menu.item(0).isEmpty) { "dust locked in this Workshop" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun collectionTabAndCabinet(helper: GameTestHelper) {
        val player = helper.player()
        val book = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        val noTab = BinderMenu.server(1, player.inventory, book, 0, BinderOpenData(0, "leather", 1, 1, 2, true, false, "", collectionTab = false))
        helper.check(!noTab.clickMenuButton(player, BinderMenu.BUTTON_TAB_COLLECTION)) { "no Collection tab without the add-on" }

        val cabinet = BinderMenu.cabinet(1, player.inventory, BinderOpenData(-1, "", 0, 0, 0, true, false, "", cabinet = true)) { true }
        helper.check(cabinet.tab == BinderMenu.Tab.COLLECTION) { "cabinet opens on the collection" }
        helper.check(!cabinet.clickMenuButton(player, BinderMenu.BUTTON_TAB_BINDER)) { "cabinet has no binder tab" }
        cabinet.collectionStore = { card, team -> CollectionService.store(player, card, team) }
        player.containerMenu = cabinet
        cabinet.setCarried(card("mew", "rare"))
        CollectionService.handle(player, CollectionActionPayload(1, false, -1, ItemStack.EMPTY))
        helper.check(CollectionStore.get(player.server).list(player.uuid, false).size == 1) { "stored through the cabinet" }
        player.containerMenu = player.inventoryMenu
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun gradeAndFoilBoostBinderEffects(helper: GameTestHelper) {
        val player = helper.player()
        val base = player.getAttributeValue(Attributes.MAX_HEALTH)
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        // Grade 10 = x1.25, Holo = x1.1: 2.0 -> 2.75.
        items[BinderMenu.POCKET_START] = card("bulbasaur", "common", CardStatus(grade = 10, foil = "cobbleboosters:holo"), "max_health" to 2.0)
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, binder)
        ActiveCardEffects.update(player)
        val got = player.getAttributeValue(Attributes.MAX_HEALTH) - base
        helper.check(abs(got - 2.75) < 1e-6) { "expected +2.75 health, got +$got" }
        AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun autoDustSkipsKeptAndSpecialCards(helper: GameTestHelper) {
        val player = helper.player()
        EconomyService.wallet(player).autoDust = true
        CollectionService.store(player, card("oddish", "rare"), false)
        val left = CollectionService.store(player, card("oddish", "common"), false)
        helper.check(left.isEmpty && dust(player) == 5L) { "spare common dusted for 5, dust ${dust(player)}" }
        CollectionService.store(player, card("oddish", "common", CardStatus(shiny = true)), false)
        val list = CollectionStore.get(player.server).list(player.uuid, false)
        helper.check(list.size == 2) { "kept rare + shiny, got ${list.size}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun lockingAndPokedexCraft(helper: GameTestHelper) {
        val player = helper.player()
        val menu = workbench(player)
        menu.put(WorkbenchMenu.TARGET, card("eevee", "common"))
        menu.press(player, WorkbenchMenu.BUTTON_LOCK)
        helper.check(CardStatus.of(menu.item(WorkbenchMenu.TARGET)).locked) { "locked" }
        menu.press(player, WorkbenchMenu.BUTTON_LOCK)
        helper.check(!menu.item(WorkbenchMenu.TARGET).has(ModComponents.CARD_STATUS)) { "unlocking a plain card removes the status" }

        setDust(player, 1000)
        val r = EconomyService.craftPokedex(player, ResourceLocation.parse("cobblemon:mewtwo"), parseId("common"))
        helper.check(r is Outcome.Fail && r.reason in setOf("pokedex.unknown", "species_rarity")) { "unknown species can't be crafted: $r" }
        helper.check(dust(player) == 1000L) { "no dust spent" }
        helper.succeed()
    }
}
