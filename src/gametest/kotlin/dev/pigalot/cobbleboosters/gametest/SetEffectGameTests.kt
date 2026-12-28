package dev.pigalot.cobbleboosters.gametest

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardDrops
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.DropTrigger
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.EffectSwitches
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.set.SetRegistry
import dev.pigalot.cobbleboosters.set.SetService
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import kotlin.math.abs

/**
 * Set-gated effects through the real totals path, drop marks and dimension filters in the real drop path, and the
 * per-effect switches. Test data: `data/cbtest/cobbleboosters/{set,item_card,card_drop}/se2_*.json`.
 */
class SetEffectGameTests : FabricGameTest {
    init {
        // Cards are built with chosen effect values; in play, values come from data.
        CardValues.enabled = false
    }

    private val gateSet = parseId("cbtest:se2_gate")
    private val gatedItem = parseId("cbtest:se2_gated_item")
    private val ownLuck = parseId("cbtest:se2_own_luck")
    private val friendship = parseId("friendship_gain")
    private val luck = parseId("luck")
    private val maxHealth = parseId("max_health")
    private val curse = parseId("curse_heavy")

    // ---- helpers ----------------------------------------------------------------------------------------------------

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel().also { it.inventory.clearContent() }

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun near(a: Double?, b: Double) = a != null && abs(a - b) < 1e-6

    private fun card(species: String, set: ResourceLocation? = null, vararg effects: Pair<ResourceLocation, Double>): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            it.set(
                ModComponents.CARD,
                CardData(ResourceLocation.parse("cobblemon:$species"), parseId("common"), effects.map { (e, v) -> CardEffect(e, v) }, set = set),
            )
        }

    /** A top-tier binder with [pokemon] in its first pockets and [items] in its party item slots. */
    private fun binder(pokemon: List<ItemStack>, items: List<ItemStack> = emptyList()): ItemStack {
        val all = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        pokemon.forEachIndexed { i, s -> all[BinderMenu.POCKET_START + i] = s }
        items.forEachIndexed { i, s -> all[BinderMenu.ITEM_START + i] = s }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(all))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
    }

    private fun wear(player: ServerPlayer, binder: ItemStack?) {
        val container = AccessoriesCapability.get(player)?.containers?.get(ActiveCardEffects.SLOT) ?: throw AssertionError("no binder slot")
        container.accessories.setItem(0, binder ?: ItemStack.EMPTY)
        ActiveCardEffects.update(player)
    }

    private fun worn(player: ServerPlayer) = ActiveCardEffects.wornBinder(player) ?: throw AssertionError("no worn binder")

    /**
     * Runs [block] with an extra effect file gated `"own"` in the live data. It isn't a datapack file because the effect
     * coverage tests put every effect file on unmarked cards, where an `"own"` gate would switch it off. The data is
     * put back before this returns, and nothing else runs in between (one call on the server thread).
     */
    private fun <T> withOwnGatedEffect(block: () -> T): T {
        val datapacks = CardDataManager.datapackRaw
        val raw = CardDataManager.currentRaw
        val readErrors = CardDataManager.readErrors
        val effect = JsonParser.parseString(
            """{"type":"cobbleboosters:attribute","attribute":"minecraft:generic.luck","operation":"add_value",""" +
                """"format":"flat","cap":4,"value":0.4,"set":"own"}""",
        )
        val extra = CardDataManager.merge(raw, mapOf("effect" to mapOf(ownLuck to effect)))
        val loaded = CardDataManager.build(datapacks, extra, readErrors.toMutableList(), readErrors = readErrors)
        require(loaded.set.effects[ownLuck]?.setGate != null) { "the test effect didn't load: ${loaded.errors}" }
        CardDataManager.install(loaded)
        try {
            return block()
        } finally {
            CardDataManager.install(CardDataManager.build(datapacks, raw, readErrors.toMutableList(), readErrors = readErrors))
        }
    }

    // ---- set-gated effects ------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun setGatedEffectsFollowTheSetWithoutTouchingTheBinder(helper: GameTestHelper) {
        val player = helper.player()
        val set = SetRegistry.get(gateSet) ?: return helper.fail("cbtest:se2_gate not loaded: ${SetRegistry.sets.keys}")
        helper.check(CardDataManager.data.itemCards[gatedItem]?.effects?.single()?.gate?.set == gateSet) { "gated item card didn't load" }
        try {
            withOwnGatedEffect {
                val pokemon = card("pidgey", gateSet, ownLuck to 0.4)
                val item = TrainerCardItem.stack(TrainerCardData(gatedItem, parseId("common"), listOf(CardEffect(friendship, 1.0))), CustomCardKind.ITEM)
                val pokemonBase = CardStatus.effectiveCard(pokemon)!!.effects.single().value
                val itemBase = CardStatus.effectiveCustom(item, ModComponents.ITEM_CARD)!!.effects.single().value
                wear(player, binder(listOf(pokemon), listOf(item)))
                val binderBefore = worn(player).get(ModComponents.BINDER_CONTENTS)

                // The set is empty: both gated effects are off.
                helper.check(ownLuck !in ActiveCardEffects.totals(player)) { "own-gated effect on before the set filled: ${ActiveCardEffects.totals(player)}" }
                helper.check(PartyCardEffects.forPlayer(player)[0]?.get(friendship) == null) { "item effect on early: ${PartyCardEffects.forPlayer(player)}" }

                // Filling the set's only slot bumps the progress version, and the cached totals follow it.
                val version = SetService.version(player)
                helper.check(SetService.place(player, card("pidgey", gateSet), gateSet) == gateSet) { "marked Pidgey didn't go in" }
                helper.check(SetService.version(player) > version) { "set version didn't change" }
                ActiveCardEffects.update(player)
                helper.check(worn(player).get(ModComponents.BINDER_CONTENTS) == binderBefore) { "the binder changed" }

                // A Common card in a slot whose best is the top rarity scores below 1, so the value is scaled down.
                val ownGate = CardDataManager.data.effects.getValue(ownLuck).setGate!!
                val m = SetService.multiplier(player, ownGate, gateSet)
                helper.check(m > 0 && m < 1) { "rarity score $m should be between 0 and 1" }
                val luckTotal = ActiveCardEffects.totals(player)[ownLuck]
                helper.check(near(luckTotal, pokemonBase * m)) { "own-gated total $luckTotal, expected ${pokemonBase * m}" }
                val itemGate = CardDataManager.data.itemCards.getValue(gatedItem).effects.single().gate!!
                val itemTotal = PartyCardEffects.forPlayer(player)[0]?.get(friendship)
                val itemExpected = itemBase * SetService.multiplier(player, itemGate, null)
                helper.check(near(itemTotal, itemExpected) && itemExpected < itemBase) { "item total $itemTotal, expected $itemExpected" }

                // Out again: both go off, still without touching the binder.
                helper.check(SetService.take(player, gateSet, 0) != null) { "card didn't come out" }
                ActiveCardEffects.update(player)
                helper.check(ownLuck !in ActiveCardEffects.totals(player)) { "own-gated effect stayed on: ${ActiveCardEffects.totals(player)}" }
                helper.check(PartyCardEffects.forPlayer(player)[0]?.get(friendship) == null) { "item effect stayed on" }
            }
        } finally {
            wear(player, null)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun ownGatesNeedTheCardsOwnMark(helper: GameTestHelper) {
        val player = helper.player()
        try {
            withOwnGatedEffect {
                // The set is full, but this card has no mark: an "own" gate has no set to follow.
                SetService.place(player, card("pidgey", gateSet), gateSet)
                wear(player, binder(listOf(card("pidgey", null, ownLuck to 0.4))))
                helper.check(ownLuck !in ActiveCardEffects.totals(player)) { "unmarked card counted an own-gated effect: ${ActiveCardEffects.totals(player)}" }
            }
        } finally {
            wear(player, null)
            SetService.reset(player, null)
        }
        helper.succeed()
    }

    // ---- drops ------------------------------------------------------------------------------------------------------

    /** Always rolls 0: every chance succeeds. */
    private val lucky = object : kotlin.random.Random() {
        override fun nextBits(bitCount: Int) = 0
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun dropsInTheSetsDimensionGetItsMark(helper: GameTestHelper) {
        val player = helper.player()
        val drops = CardDrops.handle(player, PokemonProperties.parse("pidgey").create(), DropTrigger.CAPTURE, false, null, lucky)
        // The shipped capture rule drops; the Nether-only test rule doesn't (the test level is the overworld).
        helper.check(drops.size == 1) { "expected one drop, got $drops" }
        helper.check(drops.single().set == gateSet) { "dropped Pidgey not marked: ${drops.single()}" }
        val held = (0 until player.inventory.containerSize).mapNotNull { player.inventory.getItem(it).get(ModComponents.CARD) }
        helper.check(held.singleOrNull()?.set == gateSet) { "the card given isn't marked: $held" }
        // A species the set has no slot for isn't marked.
        val other = CardDrops.handle(player, PokemonProperties.parse("rattata").create(), DropTrigger.CAPTURE, false, null, lucky)
        helper.check(other.size == 1 && other.single().set == null) { "Rattata drop: $other" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun aNetherOnlyRuleDropsNothingInTheOverworld(helper: GameTestHelper) {
        val rule = CardDataManager.data.cardDrops.firstOrNull { it.id == parseId("cbtest:se2_nether_capture") }
            ?: return helper.fail("test rule not loaded: ${CardDataManager.data.cardDrops.map { it.id }}")
        helper.check(rule.dimensions.test(ResourceLocation.parse("minecraft:the_nether"))) { "rule should work in the Nether" }
        helper.check(!rule.dimensions.test(ResourceLocation.parse("minecraft:overworld"))) { "rule shouldn't work in the overworld" }
        val player = helper.player()
        val dimension = player.level().dimension().location()
        val expected = CardDataManager.data.cardDrops.count { it.trigger == DropTrigger.CAPTURE && it.dimensions.test(dimension) }
        helper.check(dimension == ResourceLocation.parse("minecraft:overworld")) { "the test level is $dimension" }
        val drops = CardDrops.handle(player, PokemonProperties.parse("rattata").create(), DropTrigger.CAPTURE, false, null, lucky)
        helper.check(drops.size == expected) { "${drops.size} drops, expected $expected (the Nether rule must not roll)" }
        helper.succeed()
    }

    // ---- per-effect switches ----------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun anEffectSwitchedOffLeavesTheTotalsButACurseCant(helper: GameTestHelper) {
        val player = helper.player()
        val off = CollectionStore.get(player.server).wallet(player.uuid).offEffects
        try {
            wear(player, binder(listOf(card("chansey", null, luck to 0.4), card("snorlax", null, curse to 0.1))))
            helper.check(luck in ActiveCardEffects.totals(player) && curse in ActiveCardEffects.totals(player)) { "totals ${ActiveCardEffects.totals(player)}" }

            helper.check(EffectSwitches.toggle(player, worn(player), luck) == null) { "switching off was refused" }
            helper.check(luck in off && luck !in ActiveCardEffects.totals(player)) { "luck still counts: ${ActiveCardEffects.totals(player)}, off $off" }

            helper.check(EffectSwitches.toggle(player, worn(player), luck) == null) { "switching back on was refused" }
            helper.check(luck !in off && luck in ActiveCardEffects.totals(player)) { "luck didn't come back: ${ActiveCardEffects.totals(player)}" }

            helper.check(EffectSwitches.toggle(player, worn(player), curse) != null) { "a curse was switched off without a message" }
            helper.check(curse !in off && curse in ActiveCardEffects.totals(player)) { "the curse stopped counting" }
        } finally {
            off.clear()
            wear(player, null)
            // Out of the level, as a player leaving: a mock player left in with changed attributes broke the world save.
            player.server.playerList.remove(player)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun switchingBackOnIsRefusedWhenItWouldBumpAnActiveEffect(helper: GameTestHelper) {
        val player = helper.player()
        val off = CollectionStore.get(player.server).wallet(player.uuid).offEffects
        val config = ModConfig.current.effectLimit
        val (oldMax, oldKinds, oldEffects) = Triple(config.max, config.kinds, config.effects)
        try {
            config.max = 1
            config.kinds = mutableListOf("pokemon", "trainer")
            config.effects = "all"
            wear(player, binder(listOf(card("chansey", null, luck to 0.4), card("snorlax", null, maxHealth to 2.0))))
            val active = ActiveCardEffects.totals(player).keys.filter { it == luck || it == maxHealth }
            helper.check(active.size == 1) { "with max 1, one of the two should count: ${ActiveCardEffects.totals(player)}" }
            val first = active.single()
            val second = if (first == luck) maxHealth else luck

            // Off: the waiting one takes the place.
            helper.check(EffectSwitches.toggle(player, worn(player), first) == null) { "switching off was refused" }
            val totals = ActiveCardEffects.totals(player)
            helper.check(first !in totals && second in totals) { "after switching $first off: $totals" }

            // Back on would push the other one out of the only place: refused, nothing changes.
            helper.check(EffectSwitches.toggle(player, worn(player), first) != null) { "switching back on wasn't refused" }
            val after = ActiveCardEffects.totals(player)
            helper.check(first in off && first !in after && second in after) { "after the refused switch: $after, off $off" }
        } finally {
            config.max = oldMax
            config.kinds = oldKinds
            config.effects = oldEffects
            off.clear()
            wear(player, null)
            // Out of the level, as a player leaving: a mock player left in with changed attributes broke the world save.
            player.server.playerList.remove(player)
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun switchedOffEffectsAreSaved(helper: GameTestHelper) {
        val player = helper.player()
        val store = CollectionStore.get(player.server)
        val off = store.wallet(player.uuid).offEffects
        try {
            off += luck
            off += maxHealth
            val tag = store.save(CompoundTag(), player.server.registryAccess())
            val list = tag.getCompound("wallets").getCompound(player.uuid.toString()).getList("off_effects", Tag.TAG_STRING.toInt())
            val saved = (0 until list.size).map { list.getString(it) }.toSet()
            helper.check(saved == setOf(luck.toString(), maxHealth.toString())) { "saved off_effects: $saved" }
            // Loading isn't checked here: CollectionStore.load is private.
        } finally {
            off.clear()
        }
        helper.succeed()
    }
}
