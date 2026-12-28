package dev.pigalot.cobbleboosters.gametest

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.set.SetActionPayload
import dev.pigalot.cobbleboosters.set.SetMenu
import dev.pigalot.cobbleboosters.set.SetProgress
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import dev.pigalot.cobbleboosters.set.SetStore
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * More card set tests: saving, returns, rewards, hand-made card slots, sets that left the data, Workbench-locked
 * cards, swaps, `replaced`, the Fill planner and the set commands. Test sets are in `data/cbtest/cobbleboosters/set/`
 * (the `sg2_` ones are for this class; they are `marked_only`, so unmarked cards in other tests never fit them).
 */
class SetGameTests2 : FabricGameTest {
    private val slotted = parseId("cbtest:slotted")
    private val locked = parseId("cbtest:locked")
    private val rewards = parseId("cbtest:sg2_rewards")
    private val cardSet = parseId("cbtest:sg2_card")
    private val cardOwned = parseId("cbtest:sg2_card_owned")
    private val slottedDust = parseId("cbtest:sg2_slotted_dust")
    private val lockedGiveBack = parseId("cbtest:sg2_locked_give_back")
    private val fillSet = parseId("cbtest:sg2_fill")
    private val gone = parseId("cbtest:sg2_not_in_the_data")
    private val shoreMaster = parseId("cbtest:shore_master")

    private fun card(species: String, rarity: String = "common", set: ResourceLocation? = null): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId(rarity), emptyList(), set = set))
        }

    /** A card locked at the Workbench. */
    private fun lockedCard(species: String, rarity: String = "common", set: ResourceLocation? = null): ItemStack =
        card(species, rarity, set).also { it.set(ModComponents.CARD_STATUS, CardStatus(locked = true)) }

    private fun trainer(): ItemStack = TrainerCardItem.create(shoreMaster, CustomCardKind.TRAINER)!!

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel().also { it.inventory.clearContent() }

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun fill(player: ServerPlayer, id: ResourceLocation) = SetService.fill(player, SetRegistry.get(id)!!)

    private fun openBinder(player: ServerPlayer): BinderMenu {
        val book = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        player.inventory.setItem(0, book)
        val data = BinderOpenData(0, "leather", 1, 1, 2, true, false, "")
        return BinderMenu.server(1, player.inventory, book, 0, data).also {
            player.containerMenu = it
            it.clickMenuButton(player, BinderMenu.BUTTON_TAB_SETS)
        }
    }

    private fun action(player: ServerPlayer, action: Int, set: ResourceLocation, slot: Int = -1, confirm: Boolean = false) =
        SetMenu.handle(player, SetActionPayload(action, set, slot, confirm))

    private fun pocket(player: ServerPlayer, set: ResourceLocation, slot: Int): ItemStack? = SetService.store(player).pockets[set]?.get(slot)

    private fun pocketRarity(player: ServerPlayer, set: ResourceLocation, slot: Int) = pocket(player, set, slot)?.get(ModComponents.CARD)?.rarity?.path

    private fun dust(player: ServerPlayer) = EconomyService.wallet(player).dust

    private fun collection(player: ServerPlayer) = CollectionStore.get(player.server).list(player.uuid, false)

    /** Every Pokémon card in the main inventory, counting stack sizes. */
    private fun inventoryCards(player: ServerPlayer): List<ItemStack> = player.inventory.items.filter { it.has(ModComponents.CARD) }

    private fun inventoryHas(player: ServerPlayer, species: String, rarity: String) =
        inventoryCards(player).any { it.get(ModComponents.CARD)?.let { c -> c.species.path == species && c.rarity.path == rarity } == true }

    // ---- 1, 2: saving and returns -----------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun claimedCompletedAndReturnsSurviveSaveAndLoad(helper: GameTestHelper) {
        val player = helper.player()
        try {
            SetService.place(player, card("squirtle"), slotted)
            SetService.place(player, card("wartortle"), slotted)
            SetService.place(player, card("charmander"), locked)
            SetService.store(player).returns += card("pikachu", "rare")
            val registries = player.server.registryAccess()
            val tag = SetStore.get(player.server).save(CompoundTag(), registries)
            val loaded = SetStore.load(tag, registries).of(player.uuid)
            helper.check(loaded.claimed[slotted] == setOf("half")) { "claimed lost: ${loaded.claimed}" }
            helper.check(locked in loaded.completed) { "completed lost: ${loaded.completed}" }
            val back = loaded.returns.singleOrNull()?.get(ModComponents.CARD)
            helper.check(back?.species?.path == "pikachu" && back.rarity.path == "rare") { "returns lost: ${loaded.returns}" }
        } finally {
            SetService.store(player).returns.clear()
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun anUnreadableCardThatReadsAgainGoesBackToThePlayer(helper: GameTestHelper) {
        val player = helper.player()
        val away = helper.player()
        try {
            val registries = player.server.registryAccess()
            val ops = registries.createSerializationContext(NbtOps.INSTANCE)
            // Saved as unreadable earlier (its mod was missing); now the item reads.
            val raw = ItemStack.CODEC.encodeStart(ops, card("pikachu", "uncommon")).getOrThrow()
            val saved = SetStore().also { s ->
                s.of(player.uuid).unreadable.add(
                    CompoundTag().also {
                        it.putString("set", slotted.toString())
                        it.putInt("slot", 1)
                        it.put("item", raw)
                    }
                )
            }.save(CompoundTag(), registries)
            val loaded = SetStore.load(saved, registries).of(player.uuid)
            helper.check(loaded.unreadable.isEmpty()) { "still unreadable: ${loaded.unreadable}" }
            helper.check(loaded.returns.singleOrNull()?.get(ModComponents.CARD)?.species?.path == "pikachu") { "not in returns: ${loaded.returns}" }

            // Reconcile hands the returns over.
            SetService.store(player).returns += loaded.returns
            SetService.reconcile(player)
            helper.check(SetService.store(player).returns.isEmpty()) { "returns left: ${SetService.store(player).returns}" }
            helper.check(inventoryHas(player, "pikachu", "uncommon")) { "the returned card isn't in the inventory" }

            // A player who has left keeps the returns for next time.
            SetService.store(away).returns += card("pikachu", "rare")
            // Leave the way a real player does (out of the player list and the level), so the world still saves cleanly.
            away.server.playerList.remove(away)
            away.disconnect()
            SetService.reconcile(away)
            helper.check(SetService.store(away).returns.size == 1) { "returns given to a player who left: ${SetService.store(away).returns}" }
            helper.check(inventoryCards(away).isEmpty()) { "a card went into a disconnected player's inventory" }
        } finally {
            SetService.store(player).returns.clear()
            SetService.store(away).returns.clear()
        }
        helper.succeed()
    }

    // ---- 3: reward parts ----------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun everyGoodRewardPartArrivesDespiteABadItem(helper: GameTestHelper) {
        val player = helper.player()
        val before = dust(player)
        helper.check(SetService.place(player, card("pikachu", set = rewards), rewards) == rewards) { "the marked Pikachu didn't go in" }
        helper.check(SetService.store(player).claimed[rewards] == mutableSetOf("got")) { "claimed ${SetService.store(player).claimed[rewards]}" }
        helper.check(player.inventory.countItem(Items.DIAMOND) == 2) { "diamonds: ${player.inventory.countItem(Items.DIAMOND)}" }
        helper.check(player.inventory.items.any { it.get(ModComponents.TRAINER_CARD)?.trainer == shoreMaster }) { "trainer card reward missing" }
        helper.check(dust(player) == before + 7) { "dust ${dust(player)}, expected ${before + 7}" }
        helper.check("cbtest_sg2_reward" in player.tags) { "the @s command didn't run: ${player.tags}" }
        // Mock players are named "test-mock-player": not safe in a command, so the {player} command is skipped.
        if (!Regex("[A-Za-z0-9_]{1,16}").matches(player.gameProfile.name)) {
            helper.check("cbtest_sg2_named" !in player.tags) { "a {player} command ran with an unsafe name" }
        }
        helper.succeed()
    }

    // ---- 5: hand-made card slots ----------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun trainerCardsGoInHandMadeCardSlots(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        val set = SetRegistry.get(cardSet)!!
        try {
            val stack = trainer()
            helper.check(SetService.place(player, stack, cardSet) == cardSet && stack.isEmpty) { "the trainer card didn't go in" }
            helper.check(fill(player, cardSet).filled == mapOf(0 to null)) { "fill ${fill(player, cardSet)}" }
            // The card slot scores 1, the Pikachu slot its top rarity's weight.
            val data = CardDataManager.data
            val top = data.rarities.maxByOrNull { it.order }!!.setWeight
            val score = SetProgress.score(set, fill(player, cardSet), data)
            helper.check(kotlin.math.abs(score - 1.0 / (1.0 + top)) < 1e-6) { "score $score, expected ${1.0 / (1.0 + top)}" }

            // A second copy never swaps: not by hand, not by Fill, not by the service.
            val second = trainer()
            helper.check(SetService.upgradableSlotsFor(player, set, second).isEmpty()) { "a second copy counts as better" }
            menu.setCarried(second)
            action(player, SetActionPayload.PLACE_CARRIED, cardSet, 0)
            helper.check(menu.carried.get(ModComponents.TRAINER_CARD)?.trainer == shoreMaster) { "the second copy left the hand: ${menu.carried}" }
            menu.setCarried(ItemStack.EMPTY)
            player.inventory.setItem(5, trainer())
            action(player, SetActionPayload.FILL, cardSet)
            helper.check(player.inventory.getItem(5).get(ModComponents.TRAINER_CARD)?.trainer == shoreMaster) { "Fill swapped the second copy in" }

            val back = SetService.take(player, cardSet, 0)
            helper.check(back?.get(ModComponents.TRAINER_CARD)?.trainer == shoreMaster) { "took out $back" }
            helper.check(fill(player, cardSet).count == 0) { "pocket still filled" }

            // An owned set records a hand-made card as "".
            SetService.see(player, listOf(trainer()))
            helper.check(SetService.store(player).owned[cardOwned]?.values?.toList() == listOf("")) { "owned ${SetService.store(player).owned[cardOwned]}" }
            helper.check(fill(player, cardOwned).filled == mapOf(0 to null)) { "owned fill ${fill(player, cardOwned)}" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun completeMakesTheHandMadeCard(helper: GameTestHelper) {
        val player = helper.player()
        try {
            val done = SetService.complete(player, SetRegistry.get(cardSet)!!)
            helper.check(done.filled == 2 && done.skipped.isEmpty()) { "complete $done" }
            helper.check(pocket(player, cardSet, 0)?.get(ModComponents.TRAINER_CARD)?.trainer == shoreMaster) { "card slot: ${pocket(player, cardSet, 0)}" }
            helper.check(pocket(player, cardSet, 1)?.get(ModComponents.CARD)?.set == cardSet) { "Pikachu slot holds ${pocket(player, cardSet, 1)}" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 6: sets that left the data, and resets ----------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardsInASetThatLeftTheDataComeBack(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        try {
            helper.check(SetRegistry.get(gone) == null) { "the gone set is in the data" }
            SetService.store(player).pockets.getOrPut(gone) { HashMap() }[0] = card("squirtle", "rare")
            action(player, SetActionPayload.TAKE, gone, 0)
            helper.check(menu.carried.get(ModComponents.CARD)?.species?.path == "squirtle") { "taken card not in the hand: ${menu.carried}" }
            helper.check(SetService.store(player).pockets[gone] == null) { "pocket of the gone set still there" }
            menu.setCarried(ItemStack.EMPTY)

            SetService.store(player).pockets.getOrPut(gone) { HashMap() }[3] = card("wartortle", "rare")
            helper.check(SetService.reset(player, gone) == 1) { "reset of the gone set didn't give back 1 card" }
            helper.check(inventoryHas(player, "wartortle", "rare")) { "the gone set's card isn't in the inventory" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun resetGivesLockedCardsBackAndClearsEverything(helper: GameTestHelper) {
        val player = helper.player()
        SetService.place(player, card("charmander", "rare"), locked)
        helper.check(SetService.store(player).claimed[locked]?.isNotEmpty() == true) { "the locked set's level wasn't claimed" }
        helper.check(SetService.reset(player, locked) == 1) { "locked reset didn't give back 1 card" }
        helper.check(inventoryHas(player, "charmander", "rare")) { "the locked card isn't back" }
        helper.check(SetService.store(player).claimed[locked].isNullOrEmpty()) { "claimed after reset: ${SetService.store(player).claimed[locked]}" }

        // Everything at once, a gone set included.
        player.inventory.clearContent()
        SetService.place(player, card("squirtle"), slotted)
        SetService.place(player, card("wartortle"), slotted)
        SetService.place(player, card("charmander"), locked)
        SetService.store(player).pockets.getOrPut(gone) { HashMap() }[0] = card("pikachu")
        val n = SetService.reset(player, null)
        helper.check(n == 4) { "reset(null) gave back $n, expected 4" }
        val p = SetService.store(player)
        helper.check(p.pockets.isEmpty()) { "pockets left: ${p.pockets.keys}" }
        helper.check(p.claimed.values.all { it.isEmpty() }) { "claimed left: ${p.claimed}" }
        helper.check(inventoryCards(player).sumOf { it.count } == 4) { "cards in the inventory: ${inventoryCards(player).sumOf { it.count }}" }
        helper.succeed()
    }

    // ---- 7: Workbench-locked cards ----------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun workbenchLockedCardsNeverGoIn(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        try {
            val stack = lockedCard("wartortle")
            helper.check(SetService.place(player, stack, slotted) == null && stack.count == 1) { "place took a locked card" }
            menu.setCarried(lockedCard("wartortle"))
            action(player, SetActionPayload.PLACE_CARRIED, slotted, 1)
            helper.check(menu.carried.get(ModComponents.CARD)?.species?.path == "wartortle") { "a locked card left the hand" }
            helper.check(fill(player, slotted).count == 0) { "a locked card went in by hand" }
            menu.setCarried(ItemStack.EMPTY)

            // Fill: a locked upgrade in the inventory, a locked card for an open pocket, and one in the collection.
            SetService.place(player, card("squirtle"), slotted)
            player.inventory.setItem(5, lockedCard("squirtle", "rare"))
            player.inventory.setItem(6, lockedCard("wartortle"))
            CollectionService.store(player, lockedCard("blastoise", "ultra_rare"), false, autoDust = false)
            action(player, SetActionPayload.FILL, slotted)
            helper.check(fill(player, slotted).filled.keys == setOf(0)) { "fill ${fill(player, slotted)}" }
            helper.check(pocketRarity(player, slotted, 0) == "common") { "a locked card swapped in: ${pocketRarity(player, slotted, 0)}" }
            helper.check(player.inventory.getItem(5).count == 1 && player.inventory.getItem(6).count == 1) { "locked inventory cards moved" }
            helper.check(collection(player).size == 1) { "the locked collection card moved: ${collection(player).size} left" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 8: swap edge cases ---------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun dustSetSwapsGiveBackWorthlessCardsAndDustTheRest(helper: GameTestHelper) {
        val player = helper.player()
        val set = SetRegistry.get(locked)!!
        try {
            // An old card worth no dust (a locked one, as if locked after it went in) is given back.
            val worthless = lockedCard("charmander")
            helper.check(EconomyService.dustValue(worthless) == 0) { "the locked card has a dust value" }
            SetService.store(player).pockets.getOrPut(locked) { HashMap() }[0] = worthless
            val before = dust(player)
            val back = SetService.upgradeAt(player, card("charmander", "uncommon"), set, 0)
            helper.check(back?.get(ModComponents.CARD)?.rarity?.path == "common" && back.count == 1) { "the worthless card wasn't given back: $back" }
            helper.check(dust(player) == before) { "dust changed for a worthless card" }

            // A card with a value: exactly its dust value is gained.
            val old = pocket(player, locked, 0)!!
            val value = EconomyService.dustValue(old.copy())
            helper.check(value > 0) { "the Uncommon has no dust value" }
            val mid = dust(player)
            val dusted = SetService.upgradeAt(player, card("charmander", "ultra_rare"), set, 0)
            helper.check(dusted != null && dusted.isEmpty) { "the old card wasn't dusted: $dusted" }
            helper.check(dust(player) == mid + value) { "dust ${dust(player)}, expected ${mid + value}" }
            helper.check(pocketRarity(player, locked, 0) == "ultra_rare") { "pocket has ${pocketRarity(player, locked, 0)}" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun swappingFromACarriedStackKeepsTheRestInHand(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        try {
            SetService.place(player, card("squirtle", "common"), slotted)
            menu.setCarried(card("squirtle", "rare").copyWithCount(2))
            action(player, SetActionPayload.PLACE_CARRIED, slotted, 0)
            helper.check(pocketRarity(player, slotted, 0) == "rare") { "pocket has ${pocketRarity(player, slotted, 0)}" }
            helper.check(menu.carried.count == 1 && menu.carried.get(ModComponents.CARD)?.rarity?.path == "rare") { "hand holds ${menu.carried}" }
            helper.check(inventoryHas(player, "squirtle", "common")) { "the old card isn't in the inventory" }
        } finally {
            menu.setCarried(ItemStack.EMPTY)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aSwapWithAFullInventoryDropsTheOldCard(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        var dropped: List<ItemEntity> = emptyList()
        try {
            // Creative players (the test server's default) lose what doesn't fit; a survival player's card drops.
            player.abilities.instabuild = false
            SetService.place(player, card("squirtle", "double_rare"), slotted)
            for (i in 1 until player.inventory.items.size) player.inventory.setItem(i, ItemStack(Items.STONE, 64))
            menu.setCarried(card("squirtle", "illustration_rare").copyWithCount(2))
            action(player, SetActionPayload.PLACE_CARRIED, slotted, 0)
            helper.check(pocketRarity(player, slotted, 0) == "illustration_rare") { "pocket has ${pocketRarity(player, slotted, 0)}" }
            helper.check(menu.carried.count == 1) { "hand holds ${menu.carried}" }
            dropped = helper.level.getEntitiesOfClass(ItemEntity::class.java, player.boundingBox.inflate(4.0)) {
                it.item.get(ModComponents.CARD)?.let { c -> c.species.path == "squirtle" && c.rarity.path == "double_rare" } == true
            }
            helper.check(dropped.sumOf { it.item.count } == 1) { "dropped old cards: ${dropped.sumOf { it.item.count }}" }
            // 3 cards before (1 in the pocket, 2 in hand); 3 after.
            val total = 1 + menu.carried.count + dropped.sumOf { it.item.count } + inventoryCards(player).sumOf { it.count }
            helper.check(total == 3) { "card total $total, expected 3" }
        } finally {
            dropped.forEach { it.discard() }
            menu.setCarried(ItemStack.EMPTY)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 9: replaced overrides ----------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aSlottedDustSetSwapsByHandOnlyWithConfirmation(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        try {
            SetService.place(player, card("squirtle", set = slottedDust), slottedDust)
            // An open pocket fills without confirmation (asked for the wrong pocket: it finds its own).
            menu.setCarried(card("wartortle", set = slottedDust))
            action(player, SetActionPayload.PLACE_CARRIED, slottedDust, 0)
            helper.check(menu.carried.isEmpty && fill(player, slottedDust).count == 2) { "open pocket not filled: ${fill(player, slottedDust)}" }
            // A swap that dusts needs confirmation.
            menu.setCarried(card("squirtle", "rare", slottedDust))
            val before = dust(player)
            action(player, SetActionPayload.PLACE_CARRIED, slottedDust, 0)
            helper.check(pocketRarity(player, slottedDust, 0) == "common" && !menu.carried.isEmpty) { "swapped without confirmation" }
            val value = EconomyService.dustValue(pocket(player, slottedDust, 0)!!.copy())
            action(player, SetActionPayload.PLACE_CARRIED, slottedDust, 0, confirm = true)
            helper.check(pocketRarity(player, slottedDust, 0) == "rare" && menu.carried.isEmpty) { "confirmed swap: ${pocketRarity(player, slottedDust, 0)}" }
            helper.check(dust(player) == before + value) { "dust ${dust(player)}, expected ${before + value}" }
        } finally {
            menu.setCarried(ItemStack.EMPTY)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aSlottedDustSetSwapsByFillOnlyWithConfirmation(helper: GameTestHelper) {
        // Fill is throttled per player, so each Fill has its own player.
        val players = listOf(helper.player(), helper.player())
        try {
            for ((i, player) in players.withIndex()) {
                val confirm = i == 1
                openBinder(player)
                SetService.place(player, card("squirtle", set = slottedDust), slottedDust)
                player.inventory.setItem(5, card("wartortle", set = slottedDust))
                player.inventory.setItem(6, card("squirtle", "rare", slottedDust))
                val value = EconomyService.dustValue(pocket(player, slottedDust, 0)!!.copy())
                val before = dust(player)
                action(player, SetActionPayload.FILL, slottedDust, confirm = confirm)
                helper.check(fill(player, slottedDust).count == 2 && player.inventory.getItem(5).isEmpty) { "confirm=$confirm: open pocket not filled" }
                if (confirm) {
                    helper.check(pocketRarity(player, slottedDust, 0) == "rare" && player.inventory.getItem(6).isEmpty) { "confirmed Fill didn't swap" }
                    helper.check(dust(player) == before + value) { "dust ${dust(player)}, expected ${before + value}" }
                } else {
                    helper.check(pocketRarity(player, slottedDust, 0) == "common" && !player.inventory.getItem(6).isEmpty) { "swapped unconfirmed" }
                    helper.check(dust(player) == before) { "dust changed without confirmation" }
                }
            }
        } finally {
            players.forEach { SetService.reset(it, null) }
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aLockedGiveBackSetReturnsTheOldCard(helper: GameTestHelper) {
        val player = helper.player()
        val menu = openBinder(player)
        try {
            helper.check(SetService.place(player, card("charmander", set = lockedGiveBack), lockedGiveBack) == lockedGiveBack) { "Charmander didn't go in" }
            val before = dust(player)
            menu.setCarried(card("charmander", "rare", lockedGiveBack))
            action(player, SetActionPayload.PLACE_CARRIED, lockedGiveBack, 0)
            helper.check(pocketRarity(player, lockedGiveBack, 0) == "common") { "a locked set swapped without confirmation" }
            action(player, SetActionPayload.PLACE_CARRIED, lockedGiveBack, 0, confirm = true)
            helper.check(pocketRarity(player, lockedGiveBack, 0) == "rare") { "pocket has ${pocketRarity(player, lockedGiveBack, 0)}" }
            helper.check(menu.carried.get(ModComponents.CARD)?.rarity?.path == "common") { "the old card should be in the hand: ${menu.carried}" }
            helper.check(dust(player) == before) { "the old card was dusted" }
        } finally {
            menu.setCarried(ItemStack.EMPTY)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 10: the Fill planner -------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fillPlansBestUsefulUpgrades(helper: GameTestHelper) {
        val player = helper.player()
        openBinder(player)
        try {
            SetService.place(player, card("pidgey", set = fillSet), fillSet)
            SetService.place(player, card("pidgey", set = fillSet), fillSet)
            SetService.place(player, card("rattata", set = fillSet), fillSet)
            SetService.place(player, card("spearow", "ultra_rare", fillSet), fillSet)
            helper.check(fill(player, fillSet).count == 4) { "setup fill ${fill(player, fillSet)}" }
            player.inventory.setItem(5, card("pidgey", "rare", fillSet).copyWithCount(2))
            player.inventory.setItem(6, card("rattata", "ultra_rare", fillSet))
            player.inventory.setItem(7, card("rattata", "hyper_rare", fillSet))
            player.inventory.setItem(8, card("spearow", "hyper_rare", fillSet))
            fun total() = 4 + inventoryCards(player).sumOf { it.count } + collection(player).sumOf { it.count }
            val before = total()

            action(player, SetActionPayload.FILL, fillSet)
            // The stack of 2 upgrades both Pidgey pockets and is used up.
            helper.check(pocketRarity(player, fillSet, 0) == "rare" && pocketRarity(player, fillSet, 1) == "rare") {
                "Pidgey pockets: ${pocketRarity(player, fillSet, 0)}, ${pocketRarity(player, fillSet, 1)}"
            }
            helper.check(player.inventory.getItem(5).isEmpty) { "the Pidgey stack is left: ${player.inventory.getItem(5)}" }
            // Ultra Rare reaches the cap, so it goes in and the Hyper Rare is saved.
            helper.check(pocketRarity(player, fillSet, 2) == "ultra_rare") { "Rattata pocket has ${pocketRarity(player, fillSet, 2)}" }
            helper.check(player.inventory.getItem(6).isEmpty && player.inventory.getItem(7).count == 1) { "the wrong Rattata was used" }
            // A pocket at the cap isn't touched.
            helper.check(pocketRarity(player, fillSet, 3) == "ultra_rare" && player.inventory.getItem(8).count == 1) { "a pocket at the cap was swapped" }
            helper.check(total() == before) { "card total ${total()}, expected $before" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 14: commands ---------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setCommandsRunForAPlayer(helper: GameTestHelper) {
        val player = helper.player()
        val server = player.server
        // `@s` is the source's own entity: it doesn't need the player list, which mock players may not be in.
        val source = server.createCommandSourceStack().withEntity(player).withPosition(player.position()).withLevel(player.serverLevel())
            .withPermission(4).withSuppressedOutput()
        fun run(command: String) = server.commands.dispatcher.execute(command, source)
        try {
            helper.check(run("cobbleboosters sets @s") > 0) { "sets <player> listed nothing" }

            SetService.place(player, card("squirtle"), slotted)
            SetService.place(player, card("wartortle"), slotted)
            helper.check(run("cobbleboosters sets reset @s cbtest:slotted") == 1) { "sets reset didn't run for one player" }
            helper.check(fill(player, slotted).count == 0) { "pockets still filled after reset" }
            helper.check(inventoryCards(player).sumOf { it.count } == 2) { "cards back after reset: ${inventoryCards(player).sumOf { it.count }}" }

            // Give with a set that has no slot for the species fails.
            player.inventory.clearContent()
            val failed = runCatching { run("cobbleboosters give @s cobblemon:charizard common cbtest:slotted") }.exceptionOrNull() is CommandSyntaxException
            helper.check(failed) { "give with a set that has no Charizard slot didn't fail" }
            helper.check(inventoryCards(player).isEmpty()) { "a card was given anyway" }
            // With a set that has the species, the card is marked with it.
            run("cobbleboosters give @s cobblemon:squirtle common cbtest:slotted")
            helper.check(inventoryCards(player).singleOrNull()?.get(ModComponents.CARD)?.set == slotted) { "given card: ${inventoryCards(player)}" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- 15: reconcile after a data change ------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun reconcileGivesANewlyReachedLevelOnce(helper: GameTestHelper) {
        val player = helper.player()
        fun boosters() = player.inventory.items.sumOf { if (it.get(ModComponents.BOOSTER) == parseId("standard")) it.count else 0 }
        try {
            // Cards put straight in the store (no level check), as if the half level had needed more before a data change.
            val pockets = SetService.store(player).pockets.getOrPut(slotted) { HashMap() }
            pockets[0] = card("squirtle")
            pockets[1] = card("wartortle")
            helper.check(SetService.store(player).claimed[slotted].isNullOrEmpty()) { "claimed before reconcile" }
            val before = dust(player)
            SetService.reconcile(player)
            helper.check(SetService.store(player).claimed[slotted] == mutableSetOf("half")) { "claimed ${SetService.store(player).claimed[slotted]}" }
            helper.check(boosters() == 1 && dust(player) == before + 10) { "first reconcile: ${boosters()} boosters, dust ${dust(player) - before}" }
            SetService.reconcile(player)
            helper.check(boosters() == 1 && dust(player) == before + 10) { "second reconcile gave more: ${boosters()} boosters" }
        } finally {
            SetService.reset(player, null)
        }
        helper.succeed()
    }
}
