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
}
