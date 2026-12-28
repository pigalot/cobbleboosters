package dev.pigalot.cobbleboosters.gametest

import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import dev.pigalot.cobbleboosters.set.SetStore
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/** Card sets in a real server, with the test sets in `data/cbtest/cobbleboosters/set/`. */
class SetGameTests : FabricGameTest {
    private val slotted = parseId("cbtest:slotted")
    private val locked = parseId("cbtest:locked")
    private val owned = parseId("cbtest:owned")

    private fun card(species: String, rarity: String = "common", set: ResourceLocation? = null): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId(rarity), emptyList(), set = set))
        }

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel().also { it.inventory.clearContent() }

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun fill(player: ServerPlayer, id: ResourceLocation) = SetService.fill(player, SetRegistry.get(id)!!)

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setsLoadWithTheirSlots(helper: GameTestHelper) {
        helper.check(SetRegistry.get(slotted)?.size == 3) { "slotted set: ${SetRegistry.get(slotted)}" }
        helper.check(SetRegistry.get(locked) != null && SetRegistry.get(owned) != null) { "sets: ${SetRegistry.sets.keys}" }
        helper.check(SetRegistry.sync.json.contains("cbtest:slotted")) { "set sync is missing the test set" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardsGoInFittingPocketsAndComeOut(helper: GameTestHelper) {
        val player = helper.player()
        helper.check(SetService.place(player, card("charizard"), slotted) == null) { "a card with no slot went in" }
        helper.check(SetService.place(player, card("blastoise", "common"), slotted) == null) { "Blastoise's slot only takes Ultra Rare" }
        helper.check(SetService.place(player, card("blastoise", "ultra_rare"), slotted) == slotted) { "Ultra Rare Blastoise should fit" }
        helper.check(fill(player, slotted).filled.keys == setOf(2)) { "fill ${fill(player, slotted)}" }
        helper.check(SetService.place(player, card("blastoise", "ultra_rare"), slotted) == null) { "a second copy went into a full slot" }
        val back = SetService.take(player, slotted, 2)
        helper.check(back?.get(ModComponents.CARD)?.species?.path == "blastoise") { "took out $back" }
        helper.check(fill(player, slotted).count == 0) { "pocket still filled" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun lockedSetsKeepTheirCards(helper: GameTestHelper) {
        val player = helper.player()
        helper.check(SetService.place(player, card("charmander"), locked) == locked) { "Charmander should fit" }
        helper.check(SetService.take(player, locked, 0) == null) { "a card came out of a locked set" }
        helper.check(fill(player, locked).count == 1) { "locked pocket emptied" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun ownedSetsRecordTheBestRarityAndNeverLoseIt(helper: GameTestHelper) {
        val player = helper.player()
        SetService.see(player, listOf(card("bulbasaur", "common")))
        SetService.see(player, listOf(card("bulbasaur", "ultra_rare")))
        SetService.see(player, listOf(card("bulbasaur", "uncommon")))
        val f = fill(player, owned)
        helper.check(f.filled == mapOf(0 to parseId("ultra_rare"))) { "owned fill $f" }
        helper.check(SetService.place(player, card("ivysaur"), owned) == null) { "owned sets have no pockets" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun levelRewardsAreGivenOnce(helper: GameTestHelper) {
        val player = helper.player()
        val dust = EconomyService.wallet(player).dust
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        val boosters = (0 until player.inventory.containerSize).count { player.inventory.getItem(it).get(ModComponents.BOOSTER) == parseId("standard") }
        helper.check(boosters == 1) { "expected the half-set booster, found $boosters" }
        helper.check(EconomyService.wallet(player).dust == dust + 10) { "dust reward missing" }
        helper.check(SetService.store(player).claimed[slotted] == mutableSetOf("half")) { "claimed ${SetService.store(player).claimed}" }
        // Out and back in: no second reward.
        SetService.take(player, slotted, 1)
        SetService.place(player, card("wartortle"), slotted)
        val again = (0 until player.inventory.containerSize).count { player.inventory.getItem(it).get(ModComponents.BOOSTER) == parseId("standard") }
        helper.check(again == 1) { "reward given twice ($again boosters)" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun gatedEffectsWaitForTheSetAndFollowItsRarity(helper: GameTestHelper) {
        val player = helper.player()
        val master = TrainerCardData.of(CardDataManager.data.trainerCards.getValue(parseId("cbtest:shore_master")))
        fun swim() = SetService.gate(player, emptyList(), listOf(master)).second.single().effects.firstOrNull()?.value
        helper.check(swim() == null) { "effect on before the set was complete: ${swim()}" }
        SetService.place(player, card("squirtle", "common"), slotted)
        SetService.place(player, card("wartortle", "common"), slotted)
        SetService.place(player, card("blastoise", "ultra_rare"), slotted)
        // Commons (weight 1 of 3) in two slots, Ultra Rare in the third: (1 + 1 + 3) / 9 of 0.3.
        val expected = 0.3 * 5.0 / 9.0
        helper.check(swim()?.let { kotlin.math.abs(it - expected) < 1e-6 } == true) { "swim ${swim()}, expected $expected" }
        SetService.take(player, slotted, 0)
        helper.check(swim() == null) { "effect still on after a card came out" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardsThatNoLongerFitGoBack(helper: GameTestHelper) {
        val player = helper.player()
        // A card in the wrong pocket, as after a datapack moved slots around.
        SetService.store(player).pockets.getOrPut(slotted) { HashMap() }[0] = card("wartortle")
        SetStore.get(player.server).setDirty()
        SetService.reconcile(player)
        val f = fill(player, slotted)
        helper.check(f.filled.keys == setOf(1)) { "Wartortle should have moved to its own slot: $f" }
        SetService.store(player).pockets.getOrPut(slotted) { HashMap() }[0] = card("charizard")
        SetService.reconcile(player)
        helper.check(player.inventory.countItem(ModItems.POKEMON_CARD) == 1) { "Charizard should be back in the inventory" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fillingFromAListSkipsLockedSetsAndShrinksStacks(helper: GameTestHelper) {
        val player = helper.player()
        val cards = mutableListOf(card("charmander"), card("squirtle"), card("pikachu"))
        val moved = SetService.fillFrom(player, cards)
        helper.check(moved == 1) { "only Squirtle should go in (Charmander's set is locked), moved $moved" }
        helper.check(cards.size == 2 && cards.none { it.get(ModComponents.CARD)?.species?.path == "squirtle" }) { "left $cards" }
        helper.check(fill(player, locked).count == 0) { "auto-fill put a card in a locked set" }
        val stack = card("charmander")
        helper.check(SetService.place(player, stack, locked) == locked && stack.isEmpty) { "placing by name takes the card from the stack" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun progressSurvivesSaveAndLoad(helper: GameTestHelper) {
        val player = helper.player()
        SetService.place(player, card("squirtle"), slotted)
        SetService.see(player, listOf(card("ivysaur", "rare")))
        val registries = player.server.registryAccess()
        val tag = SetStore.get(player.server).save(net.minecraft.nbt.CompoundTag(), registries)
        // A card that can't be read (a removed mod's item) is kept as it was.
        val pockets = tag.getCompound("players").getCompound(player.uuid.toString()).getCompound("pockets").getCompound(slotted.toString())
        pockets.put(
            "1",
            net.minecraft.nbt.CompoundTag().also {
                it.putString("id", "gonemod:gone_card")
                it.putInt("count", 1)
            }
        )
        val loaded = SetStore.load(tag, registries).of(player.uuid)
        helper.check(loaded.pockets[slotted]?.get(0)?.get(ModComponents.CARD)?.species?.path == "squirtle") { "pocket lost: ${loaded.pockets}" }
        helper.check(loaded.owned[owned]?.values?.single() == "cobbleboosters:rare") { "owned lost: ${loaded.owned}" }
        helper.check(loaded.unreadable.size == 1 && loaded.pockets[slotted]?.containsKey(1) != true) { "unreadable card: ${loaded.unreadable}" }
        val again = SetStore.load(
            SetStore().also {
                it.of(player.uuid).unreadable.addAll(loaded.unreadable)
            }.save(net.minecraft.nbt.CompoundTag(), registries),
            registries
        )
        helper.check(again.of(player.uuid).unreadable.size == 1) { "unreadable card lost on the second save" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun rewardCommandsRunAsThePlayer(helper: GameTestHelper) {
        val player = helper.player()
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        SetService.place(player, card("blastoise", "ultra_rare"), slotted)
        helper.check(player.tags.contains("cbtest_set_done")) { "the complete level's command (tag @s add) didn't run as the player: ${player.tags}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardsLeftInASetThatBecameOwnedGoBack(helper: GameTestHelper) {
        val player = helper.player()
        // Bulbasaur in a pocket of the owned set, as if the set had been slotted before.
        SetService.store(player).pockets.getOrPut(owned) { HashMap() }[0] = card("bulbasaur", "uncommon")
        SetService.reconcile(player)
        helper.check(SetService.store(player).pockets[owned] == null) { "pocket still there" }
        helper.check(player.inventory.countItem(ModItems.POKEMON_CARD) == 1) { "card not returned" }
        helper.check(fill(player, owned).filled[0] == parseId("uncommon")) { "the returned card should count as seen" }
        helper.succeed()
    }

    private fun openBinder(player: ServerPlayer): dev.pigalot.cobbleboosters.binder.BinderMenu {
        val book = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        player.inventory.setItem(0, book)
        val data = dev.pigalot.cobbleboosters.binder.BinderOpenData(0, "leather", 1, 1, 2, true, false, "")
        return dev.pigalot.cobbleboosters.binder.BinderMenu.server(1, player.inventory, book, 0, data).also { player.containerMenu = it }
    }

    private fun action(player: ServerPlayer, action: Int, set: ResourceLocation, slot: Int = -1, confirm: Boolean = false) =
        dev.pigalot.cobbleboosters.set.SetMenu.handle(player, dev.pigalot.cobbleboosters.set.SetActionPayload(action, set, slot, confirm))

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setsTabPlacesTakesAndLocks(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        helper.check(menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)) { "no Sets tab" }
        // The carried card into its pocket (asked for the wrong pocket: it finds its own).
        menu.setCarried(card("wartortle"))
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.PLACE_CARRIED, slotted, 0)
        helper.check(menu.carried.isEmpty && fill(player, slotted).filled.keys == setOf(1)) { "carried card not placed: ${fill(player, slotted)}" }
        // Out again, into the hand.
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.TAKE, slotted, 1)
        helper.check(menu.carried.get(ModComponents.CARD)?.species?.path == "wartortle") { "taken card not carried: ${menu.carried}" }
        // A locked set needs the client's confirmation.
        menu.setCarried(card("charmander"))
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.PLACE_CARRIED, locked, 0)
        helper.check(fill(player, locked).count == 0) { "locked without confirmation" }
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.PLACE_CARRIED, locked, 0, confirm = true)
        helper.check(fill(player, locked).count == 1) { "confirmed lock didn't place" }
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.TAKE, locked, 0)
        helper.check(fill(player, locked).count == 1 && menu.carried.isEmpty) { "a locked card came out" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fillTakesFittingCardsFromInventoryAndCollection(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        player.inventory.setItem(5, card("squirtle"))
        player.inventory.setItem(6, card("pikachu"))
        dev.pigalot.cobbleboosters.collection.CollectionService.store(player, card("wartortle"), false, autoDust = false)
        dev.pigalot.cobbleboosters.collection.CollectionService.store(player, card("wartortle"), false, autoDust = false)
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.FILL, slotted)
        helper.check(fill(player, slotted).filled.keys == setOf(0, 1)) { "fill ${fill(player, slotted)}" }
        helper.check(player.inventory.getItem(5).isEmpty && !player.inventory.getItem(6).isEmpty) { "inventory: Squirtle in, Pikachu stays" }
        val left = dev.pigalot.cobbleboosters.collection.CollectionStore.get(player.server).list(player.uuid, false)
        helper.check(left.size == 1) { "one Wartortle should stay in the collection, ${left.size} left" }
        helper.succeed()
    }

    private fun pocketRarity(player: ServerPlayer, set: ResourceLocation, slot: Int) =
        SetService.store(player).pockets[set]?.get(slot)?.get(ModComponents.CARD)?.rarity?.path

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aBetterCardSwapsInByHand(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        val place = dev.pigalot.cobbleboosters.set.SetActionPayload.PLACE_CARRIED
        // Slotted: the Rare goes in, the Common comes back to the hand.
        SetService.place(player, card("squirtle", "common"), slotted)
        menu.setCarried(card("squirtle", "rare"))
        action(player, place, slotted, 0)
        helper.check(pocketRarity(player, slotted, 0) == "rare") { "slotted pocket has ${pocketRarity(player, slotted, 0)}" }
        helper.check(menu.carried.get(ModComponents.CARD)?.rarity?.path == "common") { "the Common should be in the hand: ${menu.carried}" }
        // Not better: nothing changes.
        action(player, place, slotted, 0)
        helper.check(pocketRarity(player, slotted, 0) == "rare" && !menu.carried.isEmpty) { "a weaker card swapped in" }
        // Locked: needs the confirmation, and the old card turns to dust.
        SetService.place(player, card("charmander", "common"), locked)
        val before = dev.pigalot.cobbleboosters.economy.EconomyService.wallet(player).dust
        menu.setCarried(card("charmander", "ultra_rare"))
        action(player, place, locked, 0)
        helper.check(pocketRarity(player, locked, 0) == "common") { "swapped without confirmation" }
        action(player, place, locked, 0, confirm = true)
        helper.check(pocketRarity(player, locked, 0) == "ultra_rare" && menu.carried.isEmpty) {
            "locked pocket has ${pocketRarity(player, locked, 0)}, hand ${menu.carried}"
        }
        helper.check(dev.pigalot.cobbleboosters.economy.EconomyService.wallet(player).dust > before) { "the Common gave no dust" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fillSwapsInTheBestBetterCard(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        SetService.place(player, card("squirtle", "common"), slotted)
        SetService.place(player, card("wartortle", "uncommon"), slotted)
        player.inventory.setItem(5, card("squirtle", "uncommon"))
        val store = dev.pigalot.cobbleboosters.collection.CollectionService
        store.store(player, card("squirtle", "rare"), false, autoDust = false)
        store.store(player, card("wartortle", "common"), false, autoDust = false)
        store.store(player, card("wartortle", "ultra_rare"), false, autoDust = false)
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.FILL, slotted)
        helper.check(pocketRarity(player, slotted, 0) == "rare") { "Squirtle pocket has ${pocketRarity(player, slotted, 0)}" }
        helper.check(pocketRarity(player, slotted, 1) == "ultra_rare") { "Wartortle pocket has ${pocketRarity(player, slotted, 1)}" }
        // The replaced cards (and the Common Wartortle) are in the collection: 4 cards in all, none lost.
        val left = dev.pigalot.cobbleboosters.collection.CollectionStore.get(player.server).list(player.uuid, false)
        val inv = (0 until player.inventory.containerSize).count { dev.pigalot.cobbleboosters.binder.BinderMenu.isAnyCard(player.inventory.getItem(it)) }
        helper.check(left.size + inv == 4) { "${left.size} in the collection, $inv in the inventory; 4 cards should be left" }
        // Locked: Fill swaps too, and the old card is dust (another player: Fill is throttled).
        val p2 = helper.player()
        openBinder(p2).clickMenuButton(p2, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        SetService.place(p2, card("charmander", "common"), locked)
        store.store(p2, card("charmander", "rare"), false, autoDust = false)
        action(p2, dev.pigalot.cobbleboosters.set.SetActionPayload.FILL, locked, confirm = true)
        helper.check(pocketRarity(p2, locked, 0) == "rare") { "locked pocket has ${pocketRarity(p2, locked, 0)}" }
        helper.check(
            dev.pigalot.cobbleboosters.collection.CollectionStore.get(p2.server).list(p2.uuid, false).none {
                it.get(ModComponents.CARD)?.species?.path ==
                    "charmander"
            }
        ) {
            "the old Charmander came back"
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fillOnADustSetReplacesOnlyThePocketsOwnCard(helper: GameTestHelper) {
        val player = helper.player()
        openBinder(player).clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        SetService.place(player, card("charmander", "common"), locked)
        player.inventory.setItem(5, card("charmander", "rare"))
        dev.pigalot.cobbleboosters.collection.CollectionService.store(player, card("charmander", "ultra_rare"), false, autoDust = false)
        action(player, dev.pigalot.cobbleboosters.set.SetActionPayload.FILL, locked, confirm = true)
        helper.check(pocketRarity(player, locked, 0) == "ultra_rare") { "locked pocket has ${pocketRarity(player, locked, 0)}" }
        helper.check(player.inventory.getItem(5).get(ModComponents.CARD)?.rarity?.path == "rare") { "the Rare should stay: ${player.inventory.getItem(5)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun shiftClickPutsCardsInTheOpenSet(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        menu.viewedSet = slotted
        player.inventory.setItem(9, card("squirtle"))
        val index = menu.slots.indexOfFirst { it.container == player.inventory && it.containerSlot == 9 }
        menu.quickMoveStack(player, index)
        helper.check(player.inventory.getItem(9).isEmpty && fill(player, slotted).count == 1) { "shift-click didn't place" }
        menu.viewedSet = locked
        player.inventory.setItem(9, card("charmander"))
        menu.quickMoveStack(player, index)
        helper.check(!player.inventory.getItem(9).isEmpty && fill(player, locked).count == 0) { "shift-click locked a card in" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun shiftClickingTheCardThatReachesALevelKeepsTheReward(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        menu.viewedSet = slotted
        SetService.place(player, card("squirtle"), slotted)
        // A full inventory but for the card's own slot: the level reward can only go where the card was.
        for (i in 1 until 36) player.inventory.setItem(i, ItemStack(net.minecraft.world.item.Items.STONE, 64))
        player.inventory.setItem(9, card("wartortle"))
        val index = menu.slots.indexOfFirst { it.container == player.inventory && it.containerSlot == 9 }
        menu.quickMoveStack(player, index)
        val left = player.inventory.getItem(9)
        helper.check(fill(player, slotted).count == 2) { "card wasn't placed" }
        helper.check(left.item is dev.pigalot.cobbleboosters.booster.BoosterPackItem) { "the level reward was lost: slot 9 holds $left" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setLevelsCountInStatsAndAdvancementsAndResetGivesCardsBack(helper: GameTestHelper) {
        val player = helper.player()
        fun stat(id: ResourceLocation) = player.stats.getValue(net.minecraft.stats.Stats.CUSTOM.get(id))
        fun done() = player.server.advancements.get(parseId("cbtest:slotted_half"))?.let { player.advancements.getOrStartProgress(it).isDone } == true
        fun boosters() = (0 until player.inventory.containerSize).sumOf {
            player.inventory.getItem(it).takeIf { s -> s.get(ModComponents.BOOSTER) == parseId("standard") }?.count ?: 0
        }
        helper.check(!done()) { "advancement done before any level" }
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        helper.check(stat(dev.pigalot.cobbleboosters.progress.ModStats.SET_LEVELS) >= 1) { "set_levels stat not raised" }
        helper.check(done()) { "set_level trigger didn't grant the advancement" }
        helper.check(boosters() == 1) { "first reward: ${boosters()}" }
        val back = SetService.reset(player, slotted)
        helper.check(back == 2 && fill(player, slotted).count == 0) { "reset gave back $back, fill ${fill(player, slotted).count}" }
        helper.check(SetService.store(player).claimed[slotted].isNullOrEmpty()) { "claimed after reset: ${SetService.store(player).claimed}" }
        // Reached again after a reset: the reward is given again.
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        helper.check(boosters() == 2) { "reward after reset: ${boosters()}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setsCompletedCountsSetsEverCompletedAndViewAlwaysRecordsTheSet(helper: GameTestHelper) {
        val player = helper.player()
        fun stat() = player.stats.getValue(net.minecraft.stats.Stats.CUSTOM.get(dev.pigalot.cobbleboosters.progress.ModStats.SETS_COMPLETED))
        SetService.place(player, card("charmander"), locked)
        helper.check(stat() == 1) { "locked set complete: stat ${stat()}" }
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        SetService.place(player, card("blastoise", "ultra_rare"), slotted)
        helper.check(stat() == 2) { "two sets complete: stat ${stat()}" }
        SetService.take(player, slotted, 0)
        helper.check(stat() == 2 && SetService.store(player).completed.size == 2) { "taking a card out lowered it: ${stat()}" }

        // Two views in the same tick: the server follows the second.
        val menu = openBinder(player)
        menu.clickMenuButton(player, dev.pigalot.cobbleboosters.binder.BinderMenu.BUTTON_TAB_SETS)
        dev.pigalot.cobbleboosters.set.SetMenu.handle(player, dev.pigalot.cobbleboosters.set.SetActionPayload(0, slotted, -1, false))
        dev.pigalot.cobbleboosters.set.SetMenu.handle(player, dev.pigalot.cobbleboosters.set.SetActionPayload(0, owned, -1, false))
        helper.check(menu.viewedSet == owned) { "viewed set after two views: ${menu.viewedSet}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun completeFillsEveryOpenSlot(helper: GameTestHelper) {
        val player = helper.player()
        try {
            val set = SetRegistry.get(slotted)!!
            SetService.placeAt(player, card("squirtle"), set, 0)
            val filled = SetService.complete(player, set)
            helper.check(filled.filled == 2 && filled.skipped.isEmpty()) { "filled $filled, wanted the 2 open slots" }
            helper.check(fill(player, slotted).filled.size == 3) { "slotted after complete: ${fill(player, slotted)}" }
            // The blastoise slot takes ultra rare only, so the made card is that.
            val blastoise = SetService.store(player).pockets[slotted]?.get(2)?.get(ModComponents.CARD)
            helper.check(blastoise?.rarity == parseId("ultra_rare")) { "blastoise card: $blastoise" }
            helper.check("cbtest_set_done" in player.tags) { "complete level reward not given" }
            helper.check(SetService.complete(player, set).filled == 0) { "a full set filled again" }

            val ownedSet = SetRegistry.get(owned)!!
            helper.check(SetService.complete(player, ownedSet).filled == 2 && fill(player, owned).filled.size == 2) { "owned: ${fill(player, owned)}" }
            helper.check(player.inventory.isEmpty || player.inventory.items.none { it.has(ModComponents.CARD) }) { "complete gave cards to the player" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }
}
