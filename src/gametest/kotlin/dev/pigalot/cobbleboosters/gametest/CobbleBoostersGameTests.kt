package dev.pigalot.cobbleboosters.gametest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.events.pokeball.PokemonCatchRateEvent
import com.cobblemon.mod.common.api.events.pokemon.ExperienceGainedEvent
import com.cobblemon.mod.common.api.events.pokemon.FriendshipUpdatedEvent
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent
import com.cobblemon.mod.common.api.events.pokemon.ShinyChanceCalculationEvent
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.pokemon.experience.BattleExperienceSource
import com.cobblemon.mod.common.api.pokemon.experience.SidemodExperienceSource
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.battles.BattleBuilder
import com.cobblemon.mod.common.battles.SuccessfulBattleStart
import com.cobblemon.mod.common.battles.runner.ShowdownService
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService
import com.cobblemon.mod.common.entity.pokeball.EmptyPokeBallEntity
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.properties.HiddenAbilityProperty
import com.mojang.serialization.Codec
import com.mojang.serialization.Dynamic
import com.mojang.serialization.JsonOps
import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.binder.BinderUpgradeRecipe
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardDropRoller
import dev.pigalot.cobbleboosters.card.CardDrops
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PlayerCardDrops
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.collection.TeamLookup
import dev.pigalot.cobbleboosters.collection.TeamRef
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.data.DropTrigger
import dev.pigalot.cobbleboosters.data.LegacyMapping
import dev.pigalot.cobbleboosters.data.TrainerCardDefinition
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.EffectTypes
import dev.pigalot.cobbleboosters.effect.ItemCardBattles
import dev.pigalot.cobbleboosters.effect.SpawnLure
import dev.pigalot.cobbleboosters.effect.WildHooks
import dev.pigalot.cobbleboosters.legacy.LegacyBlock
import dev.pigalot.cobbleboosters.legacy.LegacyBlocks
import dev.pigalot.cobbleboosters.legacy.LegacyConverter
import dev.pigalot.cobbleboosters.legacy.LegacyItems
import dev.pigalot.cobbleboosters.progress.CardDex
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModBlocks
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.netty.buffer.Unpooled
import io.wispforest.accessories.api.AccessoriesCapability
import io.wispforest.accessories.impl.PlayerEquipControl
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets
import net.minecraft.world.level.storage.loot.parameters.LootContextParams
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs

/**
 * Server-side checks of CobbleBoosters in a real (headless) game. Run with `gradlew runGametest`.
 * Each test builds cards by hand with known values so results are exact.
 */
class CobbleBoostersGameTests : FabricGameTest {

    init {
        // The tests build cards with chosen effect values to check the maths; in play, values come from data.
        CardValues.enabled = false
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private fun card(species: String, rarity: String, vararg effects: Pair<String, Double>): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            it.set(
                ModComponents.CARD,
                CardData(
                    ResourceLocation.parse("cobblemon:$species"),
                    parseId(rarity),
                    effects.map { (id, v) -> CardEffect(parseId(id), v) },
                ),
            )
        }

    /** A binder (top tier unless told otherwise) with these Pokémon cards in its first pockets. */
    private fun binder(vararg cards: ItemStack, tier: String = "netherite"): ItemStack {
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        cards.forEachIndexed { i, s -> items[BinderMenu.POCKET_START + i] = s }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, tier)
        }
    }

    /** Opens [book] (held in hotbar slot 0) the way BinderItem does, without the client. */
    private fun openMenu(player: ServerPlayer, book: ItemStack, personal: Boolean = true, team: Boolean = false): BinderMenu {
        val tier = BinderTiers.of(book)
        val data = BinderOpenData(0, tier.id, tier.pages, tier.trainerSlots, tier.itemSlots, personal, team, "")
        return BinderMenu.server(1, player.inventory, book, 0, data).also { menu ->
            menu.collectionStore = { card, isTeam -> CollectionService.store(player, card, isTeam) }
        }
    }

    // Deprecated in vanilla as "for tests only", which is what this is.
    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel()

    private fun wear(player: ServerPlayer, binder: ItemStack?) {
        val container = AccessoriesCapability.get(player)?.containers?.get(ActiveCardEffects.SLOT)
            ?: throw AssertionError("player has no '${ActiveCardEffects.SLOT}' accessory slot")
        container.accessories.setItem(0, binder ?: ItemStack.EMPTY)
    }

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun GameTestHelper.near(expected: Double, actual: Double, what: String) =
        check(abs(expected - actual) < 1e-6) { "$what: expected $expected, got $actual" }

    // ---- data ------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun dataLoads(helper: GameTestHelper) {
        val data = CardDataManager.data
        helper.check(CardDataManager.loadErrors.isEmpty()) { "data errors: ${CardDataManager.loadErrors}" }
        helper.check(data.rarities.size == 8) { "expected 8 rarities, got ${data.rarities.size}" }
        helper.check(data.effects.size >= 79) { "expected at least 79 effects, got ${data.effects.size}" }
        helper.check(data.pools.size == 20) { "expected 20 pools, got ${data.pools.size}" }
        helper.succeed()
    }

    // ---- perks ------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun perksStackAndExpandInWornBinder(helper: GameTestHelper) {
        val data = CardDataManager.data
        val perk = data.perks[parseId("fire_rate_up")] ?: return helper.fail("fire_rate_up perk not loaded")
        val player = helper.player()
        // Levels I + II = III. A grade multiplies plain effects but never a perk's level.
        val graded = card("vulpix", "rare", "fire_rate_up" to 2.0)
        graded.set(ModComponents.CARD_STATUS, CardStatus(grade = 10))
        wear(player, binder(card("charmander", "common", "fire_rate_up" to 1.0), graded))
        ActiveCardEffects.update(player)
        val totals = ActiveCardEffects.totals(player)
        for ((effect, value) in perk.effectsAt(3)) helper.near(value, totals[effect] ?: 0.0, "$effect from Fire Rate Up III")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun perkDisplaySurvivesTheNetwork(helper: GameTestHelper) {
        val sent = CardDisplayRegistry.fromData(CardDataManager.data)
        helper.check(sent.perks.size == CardDataManager.data.perks.size) { "perks missing from display sync" }
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), helper.level.registryAccess())
        CardDisplaySyncPayload.STREAM_CODEC.encode(buf, sent)
        val received = CardDisplaySyncPayload.STREAM_CODEC.decode(buf)
        helper.check(received == sent) { "display sync changed in transit" }
        val line = CardDisplayRegistry.effectLine(parseId("fire_rate_up"), 2.0).string
        helper.check(line == "Fire Rate Up II") { "perk line: $line" }
        helper.succeed()
    }

    // ---- wild Pokémon and gear --------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun wildSpawnEffectsApply(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(card("charmander", "common", "giant" to 1.0, "hidden_ability" to 1.0, "perfect_ivs" to 1.0)))
        ActiveCardEffects.update(player)
        // Chances are capped (Giant 15%, hidden ability 8%, perfect IVs 30%), so spawn a batch with a fixed seed.
        val random = kotlin.random.Random(1)
        val spawned = (1..200).map {
            PokemonProperties.parse("charmander level=5").create().also {
                WildHooks.onWildSpawn(player, it, random)
            }
        }
        val giant = spawned.count { abs(it.scaleModifier - 1.5f) < 1e-4 }
        val hidden = spawned.count { HiddenAbilityProperty(true).matches(it) }
        val perfect = spawned.count { p -> Stats.PERMANENT.any { (p.ivs[it] ?: 0) == 31 } }
        helper.check(giant in 10..60) { "Giant on $giant of 200" }
        helper.check(hidden in 3..40) { "hidden ability on $hidden of 200" }
        helper.check(perfect in 25..120) { "a perfect IV on $perfect of 200" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun gearRepairsOverTime(helper: GameTestHelper) {
        val player = helper.player()
        val helmet = ItemStack(Items.IRON_HELMET).also { it.damageValue = 50 }
        player.setItemSlot(EquipmentSlot.HEAD, helmet)
        wear(player, binder(card("aron", "common", "gear_repair" to 20.0)))
        ActiveCardEffects.update(player)
        // Capped at 8 points a minute = 2 in 15 seconds.
        WildHooks.tickRepair(player, 15.0)
        helper.check(player.getItemBySlot(EquipmentSlot.HEAD).damageValue == 48) {
            "helmet damage ${player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).damageValue}, expected 48"
        }
        helper.succeed()
    }

    // ---- binder slot -----------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun wornBinderAppliesAttributes(helper: GameTestHelper) {
        val player = helper.player()
        val baseHealth = player.getAttributeValue(Attributes.MAX_HEALTH)
        wear(player, binder(card("bulbasaur", "common", "max_health" to 2.0)))
        ActiveCardEffects.update(player)
        helper.near(baseHealth + 2.0, player.getAttributeValue(Attributes.MAX_HEALTH), "max health while worn")

        wear(player, null)
        ActiveCardEffects.update(player)
        helper.near(baseHealth, player.getAttributeValue(Attributes.MAX_HEALTH), "max health after removing binder")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun binderInInventoryDoesNothing(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.add(binder(card("bulbasaur", "common", "max_health" to 2.0)))
        ActiveCardEffects.update(player)
        helper.check(ActiveCardEffects.totals(player).isEmpty()) { "inventory binder should not count: ${ActiveCardEffects.totals(player)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun onlyBestCardPerSpeciesCounts(helper: GameTestHelper) {
        val player = helper.player()
        wear(
            player,
            binder(
                card("charmander", "common", "luck" to 0.5),
                card("charmander", "rare", "luck" to 1.0),
                card("vulpix", "common", "luck" to 0.25),
            ),
        )
        ActiveCardEffects.update(player)
        helper.near(1.25, ActiveCardEffects.totals(player)[parseId("luck")] ?: 0.0, "luck total")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun effectStackingSettingsApply(helper: GameTestHelper) {
        // movement_speed data: max_cards 5, falloff 0.85, cap 0.25
        val player = helper.player()
        wear(player, binder(*(1..7).map { card("mon$it", "common", "movement_speed" to 0.02) }.toTypedArray()))
        ActiveCardEffects.update(player)
        val expected = (0 until 5).sumOf { 0.02 * Math.pow(0.85, it.toDouble()) }
        helper.near(expected, ActiveCardEffects.totals(player)[parseId("movement_speed")] ?: 0.0, "movement speed total")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun potionEffectLevels(helper: GameTestHelper) {
        val player = helper.player()
        // 0.6 + 0.6 = 1.2 -> level I (amplifier 0); a single 0.6 card is below level I.
        wear(player, binder(card("zubat", "ultra_rare", "potion_night_vision" to 0.6), card("gastly", "ultra_rare", "potion_night_vision" to 0.6)))
        ActiveCardEffects.update(player)
        val effect = player.getEffect(MobEffects.NIGHT_VISION)
        helper.check(effect != null && effect.amplifier == 0 && effect.isAmbient) { "expected ambient Night Vision I, got $effect" }

        wear(player, binder(card("zubat", "ultra_rare", "potion_night_vision" to 0.6)))
        ActiveCardEffects.update(player)
        helper.check(player.getEffect(MobEffects.NIGHT_VISION) == null) { "0.6 levels should not give Night Vision" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun ownStrongerPotionIsKept(helper: GameTestHelper) {
        val player = helper.player()
        player.addEffect(MobEffectInstance(MobEffects.MOVEMENT_SPEED, 6000, 1))
        wear(player, binder(card("pikachu", "hyper_rare", "potion_speed" to 1.0)))
        ActiveCardEffects.update(player)
        val effect = player.getEffect(MobEffects.MOVEMENT_SPEED)
        helper.check(effect != null && effect.amplifier == 1 && !effect.isAmbient) { "player's own Speed II should stay, got $effect" }
        wear(player, null)
        ActiveCardEffects.update(player)
        helper.check(player.getEffect(MobEffects.MOVEMENT_SPEED)?.amplifier == 1) { "removing the binder must not remove the player's potion" }
        helper.succeed()
    }

    // ---- Cobblemon hooks ------------------------------------------------------------------------

    private fun GameTestHelper.pokemon(props: String): PokemonEntity {
        val entity = PokemonProperties.parse(props).createEntity(level)
        entity.moveTo(absoluteVec(Vec3(1.5, 2.0, 1.5)))
        return entity
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun catchRateBonusByType(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(card("charmander", "common", "catch_rate_fire" to 0.5), card("eevee", "common", "catch_rate" to 0.1)))
        ActiveCardEffects.update(player)
        val ball = EmptyPokeBallEntity(helper.level)

        val fire = PokemonCatchRateEvent(player, ball, helper.pokemon("charmander"), 100f)
        CobblemonEvents.POKEMON_CATCH_RATE.post(fire)
        helper.near(160.0, fire.catchRate.toDouble(), "fire Pokémon catch rate (x1.6)")

        val water = PokemonCatchRateEvent(player, ball, helper.pokemon("squirtle"), 100f)
        CobblemonEvents.POKEMON_CATCH_RATE.post(water)
        helper.near(110.0, water.catchRate.toDouble(), "water Pokémon catch rate (x1.1, untyped bonus only)")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun shinyChanceBonus(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(card("mewtwo", "hyper_rare", "shiny_chance" to 1.0)))
        ActiveCardEffects.update(player)
        val event = ShinyChanceCalculationEvent(8192f, PokemonProperties.parse("pikachu").create())
        CobblemonEvents.SHINY_CHANCE_CALCULATION.post(event)
        helper.near(4096.0, event.calculate(player).toDouble(), "shiny rate 1 in N with +100%")
        helper.near(8192.0, event.calculate(null).toDouble(), "shiny rate with no player")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun experienceBonus(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(card("chansey", "rare", "experience" to 0.25)))
        ActiveCardEffects.update(player)
        val pokemon = PokemonProperties.parse("pikachu level=5").create()
        Cobblemon.storage.getParty(player).add(pokemon)
        helper.check(pokemon.getOwnerPlayer() == player) { "test Pokémon is not owned by the test player" }
        val event = ExperienceGainedEvent.Pre(pokemon, SidemodExperienceSource("cobbleboosters_test"), 100)
        CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.post(event)
        helper.check(event.experience == 125) { "expected 125 EXP, got ${event.experience}" }
        helper.succeed()
    }

    // ---- spawn lure ------------------------------------------------------------------------------

    // Many players' lure attempts on the same tick used to run that many Cobblemon area searches at once
    // (600-800 ms ticks on the pack test server with 60 players). Now at most SEARCHES_PER_TICK run per tick.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 400, batch = "spawn_lure")
    fun spawnLureLimitsSearchesPerTick(helper: GameTestHelper) {
        val players = (1..8).map {
            helper.player().also { p ->
                p.setGameMode(GameType.SURVIVAL)
                p.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
                wear(p, binder(card("snorlax", "hyper_rare", "spawn_lure" to 1.0)))
                ActiveCardEffects.update(p)
            }
        }
        val now = helper.level.server.tickCount + 100_000
        val before = SpawnLure.searchesStarted
        players.forEach { SpawnLure.tick(it, now) }
        val first = SpawnLure.searchesStarted - before
        helper.check(first == SpawnLure.SEARCHES_PER_TICK.toLong()) { "expected ${SpawnLure.SEARCHES_PER_TICK} searches in one tick, got $first" }
        // The players that had to wait get their search on a later tick.
        players.forEach { SpawnLure.tick(it, now + 1) }
        val second = SpawnLure.searchesStarted - before - first
        helper.check(second == SpawnLure.SEARCHES_PER_TICK.toLong()) { "expected ${SpawnLure.SEARCHES_PER_TICK} more on the next tick, got $second" }
        players.forEach { wear(it, null) }
        helper.succeed()
    }

    // Alone in its own batch: Cobblemon won't spawn into chunks that already hold enough Pokémon, and other tests
    // put Pokémon nearby.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 400, batch = "spawn_lure")
    fun spawnLureRespectsMaxAndCooldown(helper: GameTestHelper) {
        val config = ModConfig.current.spawnLure
        val saved = listOf(config.maxActive, config.cooldownSeconds)
        config.maxActive = 2
        config.cooldownSeconds = 1
        val player = helper.player()
        player.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
        wear(player, binder(card("snorlax", "hyper_rare", "spawn_lure" to 1.0)))
        ActiveCardEffects.update(player)

        val start = helper.level.server.tickCount
        // Same tick twice: the second call is inside the cooldown and must not spawn.
        SpawnLure.tick(player, start)
        SpawnLure.tick(player, start)
        val afterFirst = SpawnLure.activeCount(player)
        // Many later attempts: never more than max_active alive. A spawn attempt can find no spot (it depends on the
        // ground and what may spawn there), so there are plenty of them.
        var most = 0
        for (i in 1..60) {
            SpawnLure.tick(player, start + i * 20)
            most = maxOf(most, SpawnLure.activeCount(player))
        }
        val afterMany = SpawnLure.activeCount(player)
        config.maxActive = saved[0]
        config.cooldownSeconds = saved[1]
        // Every lured Pokémon carries the aspect clients use for the name tag icon.
        val lured = helper.level.getEntitiesOfClass(PokemonEntity::class.java, player.boundingBox.inflate(32.0))
            .filter { SpawnLure.TAG in it.tags }
        val unmarked = lured.filter { SpawnLure.ASPECT !in it.pokemon.aspects }

        helper.check(unmarked.isEmpty()) { "${unmarked.size} of ${lured.size} lured Pokémon lack the name tag aspect" }
        helper.check(afterFirst <= 1) { "cooldown ignored: $afterFirst spawned on one tick" }
        helper.check(most <= 2) { "max_active 2 exceeded: $most alive at once" }
        helper.check(afterMany in 1..2) { "expected 1-2 lured Pokémon (max_active 2), got $afterMany" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun beatingAPlayerCanWinTheirCard(helper: GameTestHelper) {
        val winner = helper.player()
        val loser = helper.player()
        winner.inventory.clearContent()
        // A card about the loser that always drops, with an hour's cooldown.
        val card = CardDataManager.data.trainerCards.getValue(parseId("ball_artisan"))
            .copy(player = loser.uuid.toString(), defeatDrop = TrainerCardDefinition.DefeatDrop(1.0, 60))
        val drops = PlayerCardDrops
        val first = drops.handle(listOf(winner), listOf(loser), listOf(card), now = 1_000_000L)
        val again = drops.handle(listOf(winner), listOf(loser), listOf(card), now = 1_000_000L + 10 * 60_000L)
        val later = drops.handle(listOf(winner), listOf(loser), listOf(card), now = 1_000_000L + 61 * 60_000L)
        // Someone else's card doesn't drop from this loser.
        val other = card.copy(player = winner.uuid.toString())
        val wrong = drops.handle(listOf(winner), listOf(loser), listOf(other), now = 5_000_000L)
        // A miss starts the cooldown too, so rebattling until the roll hits doesn't work.
        val rival = helper.player()
        val miss = drops.handle(listOf(rival), listOf(loser), listOf(card.copy(defeatDrop = TrainerCardDefinition.DefeatDrop(0.0, 60))), now = 6_000_000L)
        val retry = drops.handle(listOf(rival), listOf(loser), listOf(card), now = 6_000_000L + 10 * 60_000L)
        rival.inventory.clearContent()
        val inInventory = (0 until winner.inventory.containerSize).count { winner.inventory.getItem(it).has(ModComponents.TRAINER_CARD) }
        winner.inventory.clearContent()
        helper.check(first.size == 1 && first[0].first === winner) { "the winner didn't get the loser's card: $first" }
        helper.check(again.isEmpty()) { "the card dropped again inside the cooldown" }
        helper.check(later.size == 1) { "the card didn't drop after the cooldown" }
        helper.check(wrong.isEmpty()) { "a card about someone else dropped" }
        helper.check(miss.isEmpty() && retry.isEmpty()) { "a missed roll didn't start the cooldown: $miss $retry" }
        helper.check(inInventory == 2) { "$inInventory cards in the winner's inventory, expected 2" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun caughtLuredPokemonLosesTheLuredMark(helper: GameTestHelper) {
        val player = helper.player()
        val pokemon = PokemonProperties.parse("eevee").create()
        pokemon.forcedAspects = pokemon.forcedAspects + SpawnLure.ASPECT
        val ball = EmptyPokeBallEntity(helper.level)
        CobblemonEvents.POKEMON_CAPTURED.post(
            PokemonCapturedEvent(pokemon, player, ball),
        )
        ball.discard()
        helper.check(SpawnLure.ASPECT !in pokemon.aspects) { "a caught Pokémon still shows as lured: ${pokemon.aspects}" }
        helper.succeed()
    }

    // ---- binder menu -----------------------------------------------------------------------------

    // Found by scripted clients on the pack test server. With Accessories' "equip on right-click" setting (what real
    // clients send), right-clicking a binder put it on, or swapped it with the worn one, instead of opening it.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun rightClickOpensTheBinder(helper: GameTestHelper) {
        val player = helper.player()
        player.setGameMode(GameType.SURVIVAL)
        val capability = AccessoriesCapability.get(player)!!
        capability.holder.equipControl(PlayerEquipControl.MUST_NOT_CROUCH)
        val slot = capability.containers[ActiveCardEffects.SLOT]!!.accessories
        for (worn in listOf(null, binder(tier = "leather"))) {
            wear(player, worn)
            val book = binder()
            player.inventory.setItem(0, book)
            player.inventory.selected = 0
            player.gameMode.useItem(player, player.serverLevel(), book, InteractionHand.MAIN_HAND)
            val label = if (worn == null) "with the binder slot empty" else "while wearing another binder"
            helper.check(player.containerMenu is BinderMenu) { "right-click $label should open the binder, menu is ${player.containerMenu}" }
            helper.check(player.mainHandItem === book) { "right-click $label should leave the binder in hand" }
            helper.check(if (worn == null) slot.getItem(0).isEmpty else slot.getItem(0) === worn) { "right-click $label changed the worn binder" }
            player.closeContainer()
        }
        wear(player, null)
        helper.succeed()
    }

    // Dropping the held binder while its menu is open (a modified client can) leaves the old instance at count 0 in
    // the slot; the menu must close rather than let the player take the cards the dropped copy also has.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun droppingTheOpenBinderClosesIt(helper: GameTestHelper) {
        val player = helper.player()
        val book = binder(card("bulbasaur", "common", "max_health" to 2.0))
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        BinderItem.open(player, book, 0)
        val menu = player.containerMenu as? BinderMenu ?: return helper.fail("binder did not open")
        helper.check(menu.stillValid(player)) { "menu should be valid while the binder is held" }
        player.drop(false)
        helper.check(!menu.stillValid(player)) { "menu still valid after the binder was dropped" }
        player.closeContainer()
        helper.succeed()
    }

    // The open-binder key: opens the worn binder, edits go to the worn stack, and the menu closes when it is taken off.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun openBinderKeyOpensTheWornBinder(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, null)
        helper.check(!BinderItem.openWorn(player)) { "nothing worn, nothing to open" }
        helper.check(player.containerMenu === player.inventoryMenu) { "no menu without a worn binder" }

        val worn = binder(tier = "leather")
        wear(player, worn)
        helper.check(BinderItem.openWorn(player)) { "the worn binder should open" }
        val menu = player.containerMenu as? BinderMenu ?: throw AssertionError("menu is ${player.containerMenu}")
        helper.check(menu.data.lockedSlot == BinderItem.WORN) { "no inventory slot is locked, got ${menu.data.lockedSlot}" }
        helper.check(menu.stillValid(player)) { "menu valid while the binder is worn" }

        player.inventory.setItem(0, card("pikachu", "common", "luck" to 0.5))
        menu.quickMoveStack(player, BinderMenu.PLAYER_START + 27)
        val saved = worn.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.count() ?: 0
        helper.check(saved == 1) { "the card should be saved to the worn binder, has $saved" }

        wear(player, null)
        helper.check(!menu.stillValid(player)) { "menu must close once the binder is taken off" }
        player.closeContainer()
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun binderMenuOnlyTakesCardsAndSaves(helper: GameTestHelper) {
        val player = helper.player()
        val book = binder()
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        player.inventory.setItem(1, ItemStack(Items.DIRT))
        player.inventory.setItem(2, card("pikachu", "common", "luck" to 0.5))
        val menu = openMenu(player, book)

        // Slot layout: 0..53 Pokémon cards, then the trainer slots, then main inventory (27), then hotbar (9).
        val hotbar = { i: Int -> BinderMenu.PLAYER_START + 27 + i }
        menu.quickMoveStack(player, hotbar(1))
        helper.check(player.inventory.getItem(1).`is`(Items.DIRT)) { "dirt must not move into the binder" }
        menu.quickMoveStack(player, hotbar(2))
        helper.check(player.inventory.getItem(2).isEmpty) { "card should move into the binder" }
        helper.check(!menu.getSlot(hotbar(0)).mayPickup(player)) { "the open binder must be locked" }

        val saved = book.get(ModComponents.BINDER_CONTENTS)?.nonEmptyItems()?.count() ?: 0
        helper.check(saved == 1) { "binder should have saved 1 card, has $saved" }
        helper.succeed()
    }

    // ---- boosters --------------------------------------------------------------------------------

    private fun GameTestHelper.openBooster(player: ServerPlayer, booster: String): List<CardData> {
        val id = parseId(booster)
        check(CardDataManager.data.boosters.containsKey(id)) { "booster $id not loaded" }
        player.inventory.clearContent()
        player.setGameMode(GameType.SURVIVAL) // mock players start in creative, which keeps the pack
        player.setItemInHand(InteractionHand.MAIN_HAND, BoosterPackItem.stack(id, 2))
        ModItems.BOOSTER_PACK.use(level, player, InteractionHand.MAIN_HAND)
        check(player.mainHandItem.count == 1) { "opening should use up exactly one pack, hand has ${player.mainHandItem}" }
        return (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }.mapNotNull { it.get(ModComponents.CARD) }
    }

    private fun species(card: CardData) = PokemonSpecies.getByIdentifier(card.species)!!

    // Chests give a booster 2% of the time (default booster_source/chests), through the loot pool every table gets.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun chestLootGivesBoosters(helper: GameTestHelper) {
        val key = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.parse("minecraft:chests/simple_dungeon"))
        val table = helper.level.server.reloadableRegistries().getLootTable(key)
        val params = LootParams.Builder(helper.level)
            .withParameter(LootContextParams.ORIGIN, helper.absoluteVec(Vec3(1.0, 2.0, 1.0)))
            .create(LootContextParamSets.CHEST)
        val rolls = 3000
        val boosters = (1..rolls).sumOf { table.getRandomItems(params).count { it.`is`(ModItems.BOOSTER_PACK) } }
        // 2% of 3000 = 60.
        helper.check(boosters in 25..110) { "$boosters boosters in $rolls dungeon chests, expected about 60" }
        helper.check(CardDataManager.data.boosterSourcesFor(ResourceLocation.parse("minecraft:entities/zombie")).isEmpty()) {
            "zombie loot should have no booster source"
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun defaultBoostersLoad(helper: GameTestHelper) {
        val ids = CardDataManager.data.boosters.keys.map { it.path }.toSet()
        val expected = (1..9).map { "generation_$it" } + listOf("type_fire", "type_fairy", "standard", "legendary")
        helper.check(expected.all { it in ids }) { "missing boosters: ${expected - ids}" }
        helper.check(ids.count { it.startsWith("type_") } == 18) { "expected 18 type boosters, got ${ids.filter { it.startsWith("type_") }}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fireBoosterGivesFiveFireCards(helper: GameTestHelper) {
        val player = helper.player()
        repeat(10) {
            val cards = helper.openBooster(player, "type_fire")
            helper.check(cards.size == 5) { "expected 5 cards, got ${cards.size}" }
            helper.check(cards.all { c -> species(c).types.any { it.showdownId == "fire" } }) { "non-fire card in fire pack: $cards" }
            helper.check(cards.map { it.species }.toSet().size == 5) { "duplicate species: $cards" }
            val order = cards.map { CardDataManager.data.raritiesById.getValue(it.rarity).order }
            helper.check(order[4] >= 2) { "last card should be Rare or better: ${cards[4].rarity}" }
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun generationAndLegendaryBoosters(helper: GameTestHelper) {
        val player = helper.player()
        repeat(5) {
            val gen2 = helper.openBooster(player, "generation_2")
            helper.check(gen2.all { "gen2" in species(it).labels }) { "non gen 2 card: ${gen2.map { it.species }}" }
            val legendary = helper.openBooster(player, "legendary")
            helper.check(legendary.size == 3) { "legendary pack should have 3 cards" }
            helper.check(legendary.all { c -> species(c).labels.any { it == "legendary" || it == "mythical" } }) { "non-legendary: $legendary" }
            helper.check(legendary.all { CardDataManager.data.raritiesById.getValue(it.rarity).order >= 2 }) { "legendary pack below Rare: $legendary" }
        }
        val standard = helper.openBooster(player, "standard")
        helper.check(standard.size == 10) { "standard pack should have 10 cards, got ${standard.size}" }
        helper.succeed()
    }

    // ---- trainer cards ---------------------------------------------------------------------------

    private fun trainer(id: String, vararg effects: Pair<String, Double>): ItemStack =
        TrainerCardItem.stack(
            TrainerCardData(parseId(id), parseId("rare"), effects.map { (e, v) -> CardEffect(parseId(e), v) }),
        )

    /** A binder with Pokémon cards in the page and trainer cards in the trainer slots. */
    private fun binderWith(pokemon: List<ItemStack>, trainers: List<ItemStack>, tier: String = "netherite"): ItemStack {
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        pokemon.forEachIndexed { i, s -> items[BinderMenu.POCKET_START + i] = s }
        trainers.forEachIndexed { i, s -> items[BinderMenu.TRAINER_START + i] = s }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, tier)
        }
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun defaultTrainerCardsLoad(helper: GameTestHelper) {
        val ids = CardDataManager.data.trainerCards.keys.map { it.path }.toSet()
        helper.check(ids.containsAll(setOf("field_researcher", "ball_artisan", "card_collector", "star_gazer"))) { "trainer cards: $ids" }
        helper.check(BinderTiers.get("leather").trainerSlots == 1) { "leather binder should have 1 trainer slot" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun trainerSlotsAddEffectsOnePerTrainer(helper: GameTestHelper) {
        val player = helper.player()
        wear(
            player,
            binderWith(
                listOf(card("chansey", "common", "experience" to 0.1)),
                listOf(
                    trainer("field_researcher", "experience" to 0.15),
                    trainer("field_researcher", "experience" to 0.12), // same trainer: only the best counts
                    trainer("ball_artisan", "catch_rate" to 0.08),
                ),
            ),
        )
        ActiveCardEffects.update(player)
        val totals = ActiveCardEffects.totals(player)
        helper.near(0.25, totals[parseId("experience")] ?: 0.0, "experience (Pokémon 0.10 + best researcher 0.15)")
        helper.near(0.08, totals[parseId("catch_rate")] ?: 0.0, "catch rate from trainer card")
        helper.succeed()
    }

    // Own batch (TeamLookup.override is global). Without forgetTeams: the team lookup is kept for a second, so a
    // badge taken off stops counting for teammates within about a second.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, batch = "team_badges_cache", timeoutTicks = 200)
    fun teamBadgeCacheFollowsWithinASecond(helper: GameTestHelper) {
        val wearer = helper.player()
        val mate = helper.player()
        val team = TeamRef(UUID.randomUUID(), "squad", setOf(wearer.uuid, mate.uuid))
        TeamLookup.override = { id -> team.takeIf { id in it.members } }
        val speed = parseId("movement_speed")
        try {
            wear(wearer, binderWith(emptyList(), listOf(trainer("explorer_badge", "movement_speed" to 0.025))))
            wear(mate, binderWith(emptyList(), emptyList()))
            ActiveCardEffects.forgetTeams()
            ActiveCardEffects.update(mate)
            helper.near(0.025, ActiveCardEffects.totals(mate)[speed] ?: 0.0, "the teammate gets the badge")
            wear(wearer, binderWith(emptyList(), emptyList()))
        } catch (e: Throwable) {
            TeamLookup.override = null
            throw e
        }
        helper.runAfterDelay(25) {
            try {
                ActiveCardEffects.update(mate)
                helper.check(ActiveCardEffects.totals(mate)[speed] == null) { "a badge taken off still counted after a second" }
            } finally {
                TeamLookup.override = null
            }
            helper.succeed()
        }
    }

    // Own batch: TeamLookup.override stands in for FTB Teams for every test running at the same time.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, batch = "team_badges")
    fun teamBadgesBuffOnlineTeammates(helper: GameTestHelper) {
        val wearer = helper.player()
        val mate = helper.player()
        val stranger = helper.player()
        val team = TeamRef(UUID.randomUUID(), "squad", setOf(wearer.uuid, mate.uuid))
        TeamLookup.override = { id -> team.takeIf { id in it.members } }
        try {
            val speed = parseId("movement_speed")
            val catch = parseId("catch_rate")
            fun totals(vararg players: ServerPlayer) = players.map {
                // Team badge lookups are kept for a second; this test changes binders within one tick.
                ActiveCardEffects.forgetTeams()
                ActiveCardEffects.update(it)
                ActiveCardEffects.totals(it)
            }
            wear(wearer, binderWith(emptyList(), listOf(trainer("explorer_badge", "movement_speed" to 0.025), trainer("ball_artisan", "catch_rate" to 0.08))))
            wear(mate, binderWith(emptyList(), emptyList()))
            wear(stranger, binderWith(emptyList(), emptyList()))
            val (w, m, s) = totals(wearer, mate, stranger)
            helper.near(0.025, w[speed] ?: 0.0, "the wearer's own badge")
            helper.near(0.025, m[speed] ?: 0.0, "a teammate gets the badge")
            helper.check(m[catch] == null) { "a plain trainer card was shared: $m" }
            helper.check(s.isEmpty()) { "someone outside the team got it: $s" }
            // Both wearing the same badge: still one copy each.
            wear(mate, binderWith(emptyList(), listOf(trainer("explorer_badge", "movement_speed" to 0.025))))
            val (w2, m2) = totals(wearer, mate)
            helper.near(0.025, w2[speed] ?: 0.0, "the same badge twice counts once (wearer)")
            helper.near(0.025, m2[speed] ?: 0.0, "the same badge twice counts once (teammate)")
            // A curse on a badge stays with its wearer.
            wear(mate, binderWith(emptyList(), emptyList()))
            wear(wearer, binderWith(emptyList(), listOf(trainer("explorer_badge", "movement_speed" to 0.025, "curse_heavy" to 0.1))))
            val (w4, m4) = totals(wearer, mate)
            val heavy = parseId("curse_heavy")
            helper.check(w4[heavy] != null && m4[heavy] == null) { "a badge's curse: wearer ${w4[heavy]}, teammate ${m4[heavy]}" }
            helper.near(0.025, m4[speed] ?: 0.0, "the badge without its curse still reaches the teammate")
            // The server can cap how many badges one player gets from teammates.
            wear(wearer, binderWith(emptyList(), listOf(trainer("explorer_badge", "movement_speed" to 0.025), trainer("ranger_badge", "catch_rate" to 0.035))))
            ModConfig.current.teamBadges.maxShared = 1
            val m5 = try {
                totals(mate).single()
            } finally {
                ModConfig.current.teamBadges.maxShared = 0
            }
            helper.check((m5[speed] != null) != (m5[catch] != null)) { "max_shared 1 should give one badge: $m5" }
            // Taken off: gone from the teammate on the next check.
            wear(wearer, binderWith(emptyList(), emptyList()))
            wear(mate, binderWith(emptyList(), emptyList()))
            val (_, m3) = totals(wearer, mate)
            helper.check(m3[speed] == null) { "the badge stayed after it was taken off: $m3" }
        } finally {
            TeamLookup.override = null
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardDexStatsAndAdvancements(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        val server = player.server
        fun done(name: String) = server.advancements.get(parseId(name))?.let { player.advancements.getOrStartProgress(it).isDone } == true
        fun stat(id: ResourceLocation) = player.stats.getValue(net.minecraft.stats.Stats.CUSTOM.get(id))
        helper.check(!done("root")) { "a new player already has the root advancement" }

        // A card reaching the inventory, the way vanilla reports it (through InventoryChangeTriggerMixin).
        player.inventory.add(card("vulpix", "rare", "luck" to 0.1))
        player.inventoryMenu.broadcastChanges()
        helper.check(CardDex.of(player) == setOf(parseId("cobblemon:vulpix"))) { "Card Dex after one card: ${CardDex.of(player)}" }
        helper.check(stat(ModStats.CARD_DEX) == 1) { "card_dex stat: ${stat(ModStats.CARD_DEX)}" }
        helper.check(done("root")) { "the first card didn't grant the root advancement" }
        helper.check(!done("ultra_rare")) { "a rare card granted the Ultra Rare advancement" }

        // A binder full of cards counts its contents; 25 species reach the first Card Dex goal.
        val species = listOf(
            "bulbasaur", "charmander", "squirtle", "caterpie", "weedle", "pidgey", "rattata", "spearow", "ekans", "pikachu",
            "sandshrew", "clefairy", "jigglypuff", "zubat", "oddish", "paras", "venonat", "diglett", "meowth", "psyduck",
            "mankey", "growlithe", "poliwag", "abra",
        )
        player.inventory.add(binderWith(species.map { card(it, "common", "luck" to 0.1) }, emptyList()))
        player.inventoryMenu.broadcastChanges()
        helper.check(CardDex.of(player).size == 25 && stat(ModStats.CARD_DEX) == 25) { "Card Dex after a binder: ${CardDex.of(player).size}" }
        helper.check(done("dex_25")) { "25 species didn't grant dex_25" }

        // A shiny card and a form card.
        player.inventory.add(card("eevee", "rare", "luck" to 0.1).also { it.set(ModComponents.CARD_STATUS, CardStatus(shiny = true)) })
        player.inventory.add(
            ItemStack(ModItems.POKEMON_CARD).also {
                it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:vulpix"), parseId("rare"), emptyList(), "alola"))
            },
        )
        player.inventoryMenu.broadcastChanges()
        helper.check(done("shiny_card") && done("form_card")) { "shiny_card ${done("shiny_card")}, form_card ${done("form_card")}" }
        CardDex.TRIGGER.boosterOpened(player, true)
        helper.check(done("god_pack")) { "a God Pack didn't grant god_pack" }

        // On joining, cards already owned count too: the worn binder and the collection.
        wear(player, binderWith(listOf(card("mew", "rare", "luck" to 0.1)), emptyList()))
        dev.pigalot.cobbleboosters.collection.CollectionStore.get(server).list(player.uuid, false).add(card("snorlax", "common", "luck" to 0.1))
        CardDex.backfill(player)
        helper.check(parseId("cobblemon:mew") in CardDex.of(player) && parseId("cobblemon:snorlax") in CardDex.of(player)) {
            "join backfill missed the worn binder or collection: ${CardDex.of(player).size}"
        }
        dev.pigalot.cobbleboosters.collection.CollectionStore.get(server).list(player.uuid, false).clear()

        // Opening a booster: statistics and the booster advancement.
        player.inventory.clearContent()
        player.setItemInHand(InteractionHand.MAIN_HAND, BoosterPackItem.stack(parseId("standard")))
        ModItems.BOOSTER_PACK.use(helper.level, player, InteractionHand.MAIN_HAND)
        helper.check(stat(ModStats.BOOSTERS_OPENED) == 1 && stat(ModStats.CARDS_PULLED) > 0) {
            "booster stats: opened ${stat(ModStats.BOOSTERS_OPENED)}, pulled ${stat(ModStats.CARDS_PULLED)}"
        }
        helper.check(done("first_booster")) { "opening a booster didn't grant first_booster" }
        player.inventory.clearContent()
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardDisplayHoldsOneCard(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL)
        val pos = helper.absolutePos(BlockPos(1, 2, 1))
        helper.level.setBlock(pos, ModBlocks.DISPLAY.defaultBlockState(), Block.UPDATE_ALL)
        val display = helper.level.getBlockEntity(pos) as CardDisplayBlockEntity
        val hit = net.minecraft.world.phys.BlockHitResult(pos.center, Direction.UP, pos, false)
        val state = helper.level.getBlockState(pos)
        player.setItemInHand(InteractionHand.MAIN_HAND, card("pikachu", "rare", "luck" to 0.1).copyWithCount(2))
        state.useItemOn(player.mainHandItem, helper.level, player, InteractionHand.MAIN_HAND, hit)
        helper.check(display.card.has(ModComponents.CARD) && display.card.count == 1 && player.mainHandItem.count == 1) {
            "put: display ${display.card}, hand ${player.mainHandItem}"
        }
        // A second card doesn't go in, and doesn't take the first out.
        state.useItemOn(player.mainHandItem, helper.level, player, InteractionHand.MAIN_HAND, hit)
        helper.check(display.card.count == 1 && player.mainHandItem.count == 1) { "a full display took another card" }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
        state.useWithoutItem(helper.level, player, hit)
        val registries = helper.level.registryAccess()
        helper.check(display.card.isEmpty && player.inventory.countItem(ModItems.POKEMON_CARD) == 1) { "take: display ${display.card}" }
        // The update a client gets after a take is never empty (an empty one is ignored, leaving a ghost card).
        helper.check(!display.getUpdateTag(registries).isEmpty) { "empty update tag after taking the card" }
        player.inventory.clearContent()
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun trainerCardsBeyondSlotCountDoNotCount(helper: GameTestHelper) {
        val player = helper.player()
        // A leather binder has 1 trainer slot: a card in the 2nd trainer position doesn't count.
        wear(player, binderWith(emptyList(), listOf(ItemStack.EMPTY, trainer("ball_artisan", "catch_rate" to 0.08)), tier = "leather"))
        ActiveCardEffects.update(player)
        helper.check(ActiveCardEffects.totals(player).isEmpty()) { "hidden trainer slot should not count: ${ActiveCardEffects.totals(player)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun binderSlotsOnlyTakeTheirKindOfCard(helper: GameTestHelper) {
        val player = helper.player()
        val book = binder()
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        player.inventory.setItem(1, trainer("trail_runner", "movement_speed" to 0.04))
        player.inventory.setItem(2, card("pikachu", "common", "luck" to 0.5))
        val menu = openMenu(player, book)
        helper.check(menu.data.trainerSlots == 5) { "netherite binder should have 5 trainer slots" }
        val trainerSlot = menu.getSlot(BinderMenu.MENU_TRAINER)
        helper.check(!trainerSlot.mayPlace(player.inventory.getItem(2))) { "Pokémon card must not fit a trainer slot" }
        helper.check(trainerSlot.mayPlace(player.inventory.getItem(1))) { "trainer card should fit a trainer slot" }
        helper.check(!menu.getSlot(0).mayPlace(player.inventory.getItem(1))) { "trainer card must not fit a Pokémon slot" }

        val hotbar = { i: Int -> BinderMenu.PLAYER_START + 27 + i }
        menu.quickMoveStack(player, hotbar(1))
        helper.check(player.inventory.getItem(1).isEmpty && menu.getSlot(BinderMenu.MENU_TRAINER).hasItem()) {
            "shift-click should move the trainer card to a trainer slot"
        }
        menu.quickMoveStack(player, hotbar(2))
        helper.check(menu.getSlot(0).hasItem()) { "shift-click should move the Pokémon card to the page" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun trainerBoosterGivesTrainerCards(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        player.setGameMode(GameType.SURVIVAL)
        player.setItemInHand(InteractionHand.MAIN_HAND, BoosterPackItem.stack(parseId("trainer")))
        ModItems.BOOSTER_PACK.use(helper.level, player, InteractionHand.MAIN_HAND)
        val trainers = (0 until player.inventory.containerSize).mapNotNull { player.inventory.getItem(it).get(ModComponents.TRAINER_CARD) }
        helper.check(trainers.size == 3) { "trainer booster should give 3 trainer cards, got $trainers" }
        helper.check(trainers.map { it.trainer }.toSet().size == 3) { "duplicate trainer cards: $trainers" }
        helper.succeed()
    }

    // ---- item cards ------------------------------------------------------------------------------

    private fun itemCard(id: String, vararg effects: Pair<String, Double>): ItemStack =
        TrainerCardItem.stack(
            TrainerCardData(parseId(id), parseId("rare"), effects.map { (e, v) -> CardEffect(parseId(e), v) }),
            CustomCardKind.ITEM,
        )

    /** A binder with item cards in party slots (index = party slot). */
    private fun binderWithItems(vararg items: ItemStack?): ItemStack {
        val all = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        items.forEachIndexed { i, s -> if (s != null) all[BinderMenu.ITEM_START + i] = s }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(all))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
    }

    // ---- binder tiers and collection --------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun tierLimitsWhatCounts(helper: GameTestHelper) {
        val player = helper.player()
        // 12 different cards in a leather binder (1 page = 9 pockets): only the first 9 count.
        val cards = (1..12).map { card("mon$it", "common", "luck" to 0.1) }.toTypedArray()
        wear(player, binder(*cards, tier = "leather"))
        ActiveCardEffects.update(player)
        helper.near(0.9, ActiveCardEffects.totals(player)[parseId("luck")] ?: 0.0, "leather binder counts 9 cards")
        wear(player, binder(*cards, tier = "iron"))
        ActiveCardEffects.update(player)
        helper.near(1.2, ActiveCardEffects.totals(player)[parseId("luck")] ?: 0.0, "iron binder counts all 12")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun binderPagesAndOverflow(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        // Cards beyond a leather binder's 9 pockets (e.g. after a tier was made smaller) come back when it is opened.
        val book = binder(*(1..11).map { card("mon$it", "common", "luck" to 0.1) }.toTypedArray(), tier = "leather")
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        val menu = openMenu(player, book)
        val returned = (1 until player.inventory.containerSize).count { player.inventory.getItem(it).has(ModComponents.CARD) }
        helper.check(returned == 2) { "2 overflow cards should be handed back, got $returned" }
        helper.check(menu.spreads == 1 && !menu.getSlot(9).isActive) { "leather: one page, right page pockets inactive" }

        val big = binder(tier = "netherite")
        player.inventory.setItem(0, big)
        val m2 = openMenu(player, big)
        helper.check(m2.spreads == 3) { "netherite (5 pages) should have 3 spreads, got ${m2.spreads}" }
        m2.clickMenuButton(player, BinderMenu.BUTTON_NEXT)
        m2.getSlot(0).set(card("pikachu", "common", "luck" to 0.5))
        val stored = BinderMenu.contents(big)[BinderMenu.POCKET_START + 18]
        helper.check(stored.has(ModComponents.CARD)) { "pocket 0 of spread 2 should be binder pocket 18" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun upgradeRecipeKeepsCards(helper: GameTestHelper) {
        val book = binder(card("pikachu", "rare", "luck" to 0.5), tier = "leather")
        val recipe = helper.level.recipeManager.byKey(parseId("binder_iron")).orElseThrow {
            AssertionError("binder_iron recipe missing")
        }.value() as BinderUpgradeRecipe
        val grid = listOf(book) + List(4) { ItemStack(Items.IRON_INGOT) }
        val input = CraftingInput.of(3, 2, grid + List(6 - grid.size) { ItemStack.EMPTY })
        helper.check(recipe.matches(input, helper.level)) { "leather binder + 4 iron should match the iron upgrade" }
        val out = recipe.assemble(input, helper.level.registryAccess())
        helper.check(out.get(ModComponents.BINDER_TIER) == "iron") { "result should be an iron binder" }
        helper.check(BinderMenu.contents(out)[BinderMenu.POCKET_START].has(ModComponents.CARD)) { "cards must survive the upgrade" }
        val wrongTier = CraftingInput.of(
            3,
            2,
            listOf(binder(tier = "gold")) + List(4) { ItemStack(Items.IRON_INGOT) } + ItemStack.EMPTY
        )
        helper.check(!recipe.matches(wrongTier, helper.level)) { "a gold binder must not match the leather->iron upgrade" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun collectionStoresTakesAndRespectsLimits(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        val book = binder()
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        val menu = openMenu(player, book)
        player.containerMenu = menu
        val service = CollectionService
        val store = CollectionStore.get(helper.level.server)
        store.list(player.uuid, false).clear()

        val limits = ModConfig.current.collection.personal
        val saved = limits.maxCards
        limits.maxCards = 3
        try {
            for (i in 1..5) player.inventory.setItem(i, card("mon$i", "common", "luck" to 0.1))
            service.handle(player, CollectionActionPayload(2, false, -1, ItemStack.EMPTY))
            helper.check(store.list(player.uuid, false).size == 3) { "deposit should stop at the 3-card limit" }
            val left = (1..5).count { player.inventory.getItem(it).has(ModComponents.CARD) }
            helper.check(left == 2) { "2 cards should stay in the inventory, $left did" }

            val first = store.list(player.uuid, false)[0].copy()
            service.handle(player, CollectionActionPayload(0, false, 0, first))
            helper.check(ItemStack.isSameItemSameComponents(menu.carried, first)) { "taken card should be on the cursor" }
            helper.check(store.list(player.uuid, false).size == 2) { "collection should have 2 left" }

            // Shift-click from inventory on the Collection tab stores it.
            menu.clickMenuButton(player, BinderMenu.BUTTON_TAB_COLLECTION)
            val slot = (BinderMenu.PLAYER_START until menu.slots.size).first { menu.getSlot(it).item.has(ModComponents.CARD) }
            menu.quickMoveStack(player, slot)
            helper.check(store.list(player.uuid, false).size == 3) { "shift-click should store the card" }
        } finally {
            limits.maxCards = saved
            store.list(player.uuid, false).clear()
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun teamCollectionIsShared(helper: GameTestHelper) {
        val a = helper.player()
        val b = helper.player()
        val teamId = UUID.randomUUID()
        val members = setOf(a.uuid, b.uuid)
        val lookup = TeamLookup
        lookup.override = { uuid -> if (uuid in members) TeamRef(teamId, "Snowball Squad", members) else null }
        try {
            val service = CollectionService
            val left = service.store(a, card("pikachu", "rare", "luck" to 0.5), team = true)
            helper.check(left.isEmpty) { "storing in the team section should succeed" }
            val store = CollectionStore.get(helper.level.server)
            helper.check(store.list(teamId, true).size == 1) { "team list should hold the card" }
            // B sees the same list; personal lists stay separate.
            helper.check(service.teamFor(b)?.id == teamId) { "B should be in the same team" }
            helper.check(store.list(b.uuid, false).isEmpty()) { "B's personal list should be empty" }
            ModConfig.current.collection.team.enabled = false
            helper.check(service.teamFor(a) == null) { "team disabled in config: no team section" }
            helper.check(!service.store(a, card("eevee", "rare", "luck" to 0.5), team = true).isEmpty) { "team disabled: nothing stored" }
        } finally {
            ModConfig.current.collection.team.enabled = true
            lookup.override = null
        }
        helper.succeed()
    }

    private fun GameTestHelper.partyWith(player: ServerPlayer, vararg props: String): List<Pokemon> {
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        return props.mapIndexed { i, p -> PokemonProperties.parse(p).create().also { party.set(i, it) } }
    }

    private fun graal() =
        (ShowdownService.service as GraalShowdownService)
            .context

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun itemCardsLoadAndOnlyFitPartySlots(helper: GameTestHelper) {
        val ids = CardDataManager.data.itemCards.keys.map { it.path }.toSet()
        helper.check(ids.containsAll(setOf("strength_band", "snack_pouch", "study_notes", "snowfall_charm"))) { "item cards: $ids" }
        val player = helper.player()
        val book = binder()
        player.inventory.setItem(0, book)
        player.inventory.selected = 0
        val menu = openMenu(player, book)
        val partySlot = menu.getSlot(BinderMenu.MENU_ITEMS)
        helper.check(partySlot.mayPlace(itemCard("strength_band", "battle_atk" to 0.1))) { "item card should fit a party slot" }
        helper.check(!partySlot.mayPlace(trainer("trail_runner", "movement_speed" to 0.04))) { "trainer card must not fit a party slot" }
        helper.check(!menu.getSlot(BinderMenu.MENU_TRAINER).mayPlace(itemCard("strength_band", "battle_atk" to 0.1))) {
            "item card must not fit a trainer slot"
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 300)
    fun itemCardBoostsAttackInShowdown(helper: GameTestHelper) {
        val player = helper.player()
        player.setGameMode(GameType.SURVIVAL)
        // Run Away has no Attack modifier (abilities like Blaze read the move, which is null when we call getStat).
        val (lead, _) = helper.partyWith(player, "eevee level=50 ability=runaway", "squirtle level=50")
        // Party slot 1 (index 0) gets +10% Attack and a crit stage; slot 2 gets nothing.
        wear(player, binderWithItems(itemCard("strength_band", "battle_atk" to 0.1, "battle_crit" to 1.0)))
        val wild = helper.pokemon("rattata level=5")
        helper.level.addFreshEntity(wild)
        val result = BattleBuilder.pve(player, wild)
        val battle = (result as? SuccessfulBattleStart)?.battle
            ?: throw AssertionError("battle did not start: $result")
        val leadUuid = battle.actors.first { it.type == ActorType.PLAYER }
            .pokemonList.first { it.originalPokemon.uuid == lead.uuid }.effectedPokemon.uuid.toString()
        helper.runAfterDelay(20) {
            try {
                val js = """(function(){
                    const b = battleMap.get('${battle.battleId}').battle;
                    let p = null; for (const s of b.sides) for (const m of s.pokemon) if (m.uuid === '$leadUuid') p = m;
                    if (!p) return 'missing';
                    return [!!b.field.pseudoWeather.cobbleboosters, p.getStat('atk', false, true), p.getStat('atk', false, false)].join(',');
                })()"""
                val out = graal().eval("js", js).asString()
                helper.check(out != "missing") { "carded Pokémon not found in Showdown" }
                val (rule, base, boosted) = out.split(',')
                helper.check(rule == "true") { "CobbleBoosters rule not active in the Showdown battle" }
                val ratio = boosted.toDouble() / base.toDouble()
                helper.check(ratio in 1.07..1.13) { "Attack should be ~x1.1 in Showdown: $base -> $boosted" }
            } finally {
                battle.end()
            }
            helper.succeed()
        }
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 200)
    fun itemCardBattleEffectsOffInPvpByDefault(helper: GameTestHelper) {
        val p1 = helper.player()
        val p2 = helper.player()
        helper.partyWith(p1, "pikachu level=30")
        helper.partyWith(p2, "eevee level=30")
        wear(p1, binderWithItems(itemCard("swift_scarf", "battle_spe" to 0.15)))
        val result = BattleBuilder.pvp1v1(p1, p2)
        val battle = (result as? SuccessfulBattleStart)?.battle
            ?: throw AssertionError("PvP battle did not start: $result")
        try {
            val config = ModConfig.current.itemCards
            helper.check(!config.pvp) { "item_cards.pvp should default to false" }
            helper.check(ItemCardBattles.entriesFor(battle).isEmpty()) { "no item card effects in PvP by default" }
            config.pvp = true
            val entries = ItemCardBattles.entriesFor(battle)
            config.pvp = false
            helper.check(entries.values.singleOrNull()?.get("spe") == 0.15) { "with pvp=true the speed card should apply: $entries" }
        } finally {
            battle.end()
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun itemCardExpEvFriendshipForThatPokemonOnly(helper: GameTestHelper) {
        val player = helper.player()
        val (carded, plain) = helper.partyWith(player, "pikachu level=10", "eevee level=10")
        wear(
            player,
            binderWithItems(itemCard("lucky_charm", "pokemon_experience" to 0.5, "ev_gain" to 1.0, "friendship_gain" to 1.0)),
        )
        fun exp(p: Pokemon): Int {
            val e = ExperienceGainedEvent.Pre(
                p,
                SidemodExperienceSource("test"),
                100
            )
            CobblemonEvents.EXPERIENCE_GAINED_EVENT_PRE.post(e)
            return e.experience
        }
        helper.check(exp(carded) == 150) { "carded Pokémon should get +50% EXP, got ${exp(carded)}" }
        helper.check(exp(plain) == 100) { "other Pokémon should be unaffected, got ${exp(plain)}" }

        val f = FriendshipUpdatedEvent(carded, carded.friendship + 10, true)
        CobblemonEvents.FRIENDSHIP_UPDATED.post(f)
        helper.check(f.newFriendship == carded.friendship + 20) { "friendship gain should double: ${carded.friendship} -> ${f.newFriendship}" }

        // Swap party order: the card follows the slot, not the Pokémon.
        val party = Cobblemon.storage.getParty(player)
        party.swap(0, 1)
        helper.check(exp(plain) == 150 && exp(carded) == 100) { "after swapping, slot 1 (now eevee) should get the bonus" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 200)
    fun expShareGivesCardedPokemonAShare(helper: GameTestHelper) {
        val player = helper.player()
        player.setGameMode(GameType.SURVIVAL)
        val (fighter, sharer) = helper.partyWith(player, "charmander level=20", "bulbasaur level=5")
        wear(player, binderWithItems(null, itemCard("study_notes", "exp_share" to 0.5)))
        val wild = helper.pokemon("rattata level=3")
        helper.level.addFreshEntity(wild)
        val battle = (BattleBuilder.pve(player, wild) as? SuccessfulBattleStart)?.battle
            ?: throw AssertionError("battle did not start")
        try {
            val before = sharer.experience
            val source = BattleExperienceSource(battle, emptyList())
            CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST.post(
                ExperienceGainedEvent.Post(fighter, source, 200, fighter.level, fighter.level, mutableSetOf()),
            )
            helper.check(sharer.experience - before == 100) { "sharer should gain 50% of 200 EXP, gained ${sharer.experience - before}" }
        } finally {
            battle.end()
        }
        helper.succeed()
    }

    // ---- card drops ------------------------------------------------------------------------------

    /** Always rolls 0: every chance succeeds. */
    private val lucky = object : kotlin.random.Random() {
        override fun nextBits(bitCount: Int) = 0
    }

    /** Always rolls just under 1: every chance below 100% fails. */
    private val unlucky = object : kotlin.random.Random() {
        override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount)
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun captureDropGoesToInventory(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        val pokemon = PokemonProperties.parse("charmander").create()
        val drops = CardDrops.handle(player, pokemon, DropTrigger.CAPTURE, false, null, lucky)
        helper.check(drops.size == 1 && drops[0].species.path == "charmander") { "expected one charmander card, got $drops" }
        val inInventory = (0 until player.inventory.containerSize).mapNotNull { player.inventory.getItem(it).get(ModComponents.CARD) }
        helper.check(inInventory == drops) { "card should be in the inventory: $inInventory" }

        val none = CardDrops.handle(player, pokemon, DropTrigger.CAPTURE, false, null, unlucky)
        helper.check(none.isEmpty()) { "unlucky roll should drop nothing: $none" }
        helper.succeed()
    }

    private fun legacyStack(path: String, ns: String = "cobblemon-cards"): ItemStack =
        ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(ns, path)))

    private fun oldCard(json: String): ItemStack = legacyStack("card").also {
        val dyn = Dynamic(JsonOps.INSTANCE, com.google.gson.JsonParser.parseString(json))
        @Suppress("UNCHECKED_CAST")
        it.set(LegacyItems.cardData!! as DataComponentType<Any>, dyn)
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun unmappedCustomCardsBecomeDust(helper: GameTestHelper) {
        val gains = LegacyConverter.Gains()
        val custom = oldCard("""{"pokemon_id": "custom_erebor", "is_shiny": false, "rarity": "aps", "stat": "luck", "stat_value": 0.1, "grade": 0}""")
        val out = LegacyConverter.convert(custom.copyWithCount(2), gains)
        // A Pokémon card is untouched by this.
        val pokemon = LegacyConverter.convert(
            oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.1, "grade": 0}"""),
            LegacyConverter.Gains(),
        )
        val each = LegacyConverter.customCardDust(custom, CardDataManager.data.legacy) ?: -1
        helper.check(out != null && out.isEmpty) { "a custom card wasn't paid out: $out" }
        helper.check(each > 0 && gains.dust == 2L * each) { "custom card dust: $each each, ${gains.dust} paid" }
        helper.check(pokemon?.has(ModComponents.CARD) == true) { "a Pokémon card didn't convert" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun unmappedOldItemsCanBeDustedOrRemoved(helper: GameTestHelper) {
        val base = CardDataManager.data.legacy
        fun ribbon(n: Int) = legacyStack("champion_ribbon").copyWithCount(n)
        try {
            // Default: kept as an old item.
            helper.check(LegacyConverter.convert(ribbon(1), LegacyConverter.Gains()) == null) { "an unmapped item was converted by default" }
            // dust: 5 each, the item goes.
            LegacyConverter.mappingForTest = base.copy(unmappedDust = 5)
            val dusted = LegacyConverter.Gains()
            val out = LegacyConverter.convert(ribbon(3), dusted)
            helper.check(out != null && out.isEmpty && dusted.dust == 15L) { "dust: $out, ${dusted.dust}" }
            // Cards stored on an unmapped item survive it.
            val dex = legacyStack("instant_dex").also {
                it.set(
                    LegacyItems.binderContents!!,
                    listOf(oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.1, "grade": 0}""")),
                )
            }
            val inside = LegacyConverter.Gains()
            LegacyConverter.convert(dex, inside)
            helper.check(inside.items.singleOrNull()?.has(ModComponents.CARD) == true) { "cards on an unmapped item: ${inside.items}" }
            // remove: nothing paid.
            LegacyConverter.mappingForTest = base.copy(unmappedDust = 0)
            val removed = LegacyConverter.Gains()
            helper.check(LegacyConverter.convert(ribbon(2), removed)?.isEmpty == true && removed.dust == 0L) { "remove: ${removed.dust}" }
            // A mapped card that can't convert is still kept, whatever unmapped_items says.
            val missing = oldCard("""{"pokemon_id": "missingno", "is_shiny": false, "rarity": "rare", "stat": "armor", "stat_value": 0.1, "grade": 0}""")
            helper.check(LegacyConverter.convert(missing, LegacyConverter.Gains()) == null) { "an unconvertible card was removed" }
            // One item mapped to remove.
            LegacyConverter.mappingForTest = base.copy(items = base.items + (parseId("cobblemon-cards:champion_ribbon") to LegacyMapping.Target.Remove))
            helper.check(LegacyConverter.convert(ribbon(1), LegacyConverter.Gains())?.isEmpty == true) { "{remove: true} kept the item" }
        } finally {
            LegacyConverter.mappingForTest = null
        }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardDisplaySavesAndDropsItsCard(helper: GameTestHelper) {
        val level = helper.level
        val pos = helper.absolutePos(BlockPos(1, 2, 1))
        level.setBlock(pos, ModBlocks.DISPLAY.defaultBlockState(), Block.UPDATE_ALL)
        val display = level.getBlockEntity(pos) as CardDisplayBlockEntity
        val card = card("gengar", "ultra_rare", "luck" to 0.2)
        display.put(card.copy())
        display.toggleSpin()
        // Saved and loaded back (as when the chunk unloads and loads).
        val tag = display.saveWithoutMetadata(level.registryAccess())
        val loaded = CardDisplayBlockEntity(pos, display.blockState)
        loaded.loadWithComponents(tag, level.registryAccess())
        helper.check(ItemStack.isSameItemSameComponents(loaded.card, card) && loaded.spin) { "after save and load: ${loaded.card}, spin ${loaded.spin}" }
        // Broken: the card drops.
        level.destroyBlock(pos, false)
        val dropped = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java, net.minecraft.world.phys.AABB(pos).inflate(2.0))
        helper.check(
            dropped.any {
                ItemStack.isSameItemSameComponents(it.item, card)
            }
        ) { "breaking the display didn't drop its card: ${dropped.map { it.item }}" }
        dropped.forEach { it.discard() }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun oldBlocksKeepWhatTheyCantReadAndSplitBigProjectors(helper: GameTestHelper) {
        val level = helper.level
        val registries = level.registryAccess()
        fun place(x: Int, path: String, items: ListTag): BlockPos {
            val pos = helper.absolutePos(BlockPos(x, 2, 1))
            level.setBlock(
                pos,
                BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("cobblemon-cards", path)).defaultBlockState(),
                Block.UPDATE_ALL
            )
            level.getBlockEntity(pos)!!.loadCustomOnly(CompoundTag().also { it.put("Items", items) }, registries)
            return pos
        }
        fun card(i: Int) = oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.$i, "grade": 0}""")
        // An item from a mod that is gone can't be read: the block stays as it is.
        val unknown = ListTag().also { l ->
            l.add(
                CompoundTag().also {
                    it.putString("id", "gonemod:thing")
                    it.putInt("count", 1)
                    it.putInt("Slot", 0)
                }
            )
        }
        val kept = place(0, "card_cabinet", unknown)
        val left = LegacyBlocks.convert(level, kept)
        helper.check(!left && level.getBlockState(kept).block is LegacyBlock) { "a block holding an unreadable item was swapped" }
        // A projector with two cards: a barrel with a Card Display item and both cards.
        val two = ListTag().also { l ->
            listOf(card(1), card(2)).forEachIndexed { i, c -> l.add(c.save(registries, CompoundTag().also { it.putInt("Slot", i) })) }
        }
        val projector = place(2, "mini_holo_projector", two)
        LegacyBlocks.convert(level, projector)
        val barrel = level.getBlockEntity(projector) as? BarrelBlockEntity
        val items = barrel?.let { b -> (0 until b.containerSize).map { b.getItem(it) }.filter { !it.isEmpty } }.orEmpty()
        helper.check(
            items.size == 3 && items[0].`is`(ModBlocks.DISPLAY_ITEM) && items.drop(1).all { LegacyConverter.isLegacy(it) },
        ) { "projector with two cards: $items" }
        level.setBlock(kept, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL)
        helper.succeed()
    }

    // Cobblemon Cards' placed blocks: stand-ins keep them (and their items) until they are swapped for ours.
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cobblemonCardsBlocksConvert(helper: GameTestHelper) {
        helper.check(LegacyBlocks.active) { "legacy blocks aren't registered" }
        val level = helper.level
        val registries = level.registryAccess()
        fun old(path: String) = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("cobblemon-cards", path))
        fun card(i: Int) = oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.$i, "grade": 0}""")
        fun place(x: Int, path: String, items: List<ItemStack>): BlockPos {
            val pos = helper.absolutePos(BlockPos(x, 2, 1))
            level.setBlock(pos, old(path).defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST), Block.UPDATE_ALL)
            if (items.isNotEmpty()) {
                val list = ListTag()
                items.forEachIndexed { i, stack -> list.add(stack.save(registries, CompoundTag().also { it.putInt("Slot", i) })) }
                level.getBlockEntity(pos)!!.loadCustomOnly(CompoundTag().also { it.put("Items", list) }, registries)
            }
            return pos
        }
        val emptyCabinet = place(0, "card_cabinet", emptyList())
        val station = place(2, "grading_station", listOf(card(1)))
        val projector = place(4, "holo_projector", listOf(card(2)))
        val fullCabinet = place(6, "card_cabinet", (1..40).map { card(it % 9 + 1) })
        val sack = place(8, "card_dust_sack", emptyList())
        // A restorer with only stored dust (100: a sack, two pouches and one dust).
        val restorer = place(10, "card_restorer", emptyList())
        level.getBlockEntity(restorer)!!.loadCustomOnly(CompoundTag().also { it.putInt("StoredDust", 100) }, registries)
        listOf(emptyCabinet, station, projector, fullCabinet, sack, restorer).forEach { LegacyBlocks.convert(level, it) }

        fun barrel(pos: BlockPos) = (level.getBlockEntity(pos) as? BarrelBlockEntity)?.let { b ->
            (0 until b.containerSize).map { b.getItem(it) }.filter { !it.isEmpty }
        }
        fun id(stack: ItemStack) = BuiltInRegistries.ITEM.getKey(stack.item).toString()
        val cabinetState = level.getBlockState(emptyCabinet)
        helper.check(cabinetState.block == ModBlocks.CABINET && cabinetState.getValue(HorizontalDirectionalBlock.FACING) == Direction.EAST) {
            "an empty old cabinet became $cabinetState"
        }
        helper.check(barrel(station)?.map(::id) == listOf("cobbleboosters:card_workbench", "cobblemon-cards:card")) { "grading station: ${barrel(station)}" }
        // A projector showing one card becomes a Card Display showing it, converted.
        val shown = (level.getBlockEntity(projector) as? CardDisplayBlockEntity)?.card
        helper.check(shown?.has(ModComponents.CARD) == true) { "projector: ${level.getBlockState(projector)} showing $shown" }
        val full = barrel(fullCabinet).orEmpty()
        val inAlbums = full.drop(1).sumOf { s -> s.get(LegacyItems.binderContents!!)?.size ?: 0 }
        helper.check(full.firstOrNull()?.let(::id) == "cobbleboosters:card_cabinet" && inAlbums == 40) {
            "full cabinet: ${full.map(::id)}, $inAlbums in albums"
        }
        helper.check(barrel(sack)?.map(::id) == listOf("cobblemon-cards:card_dust_sack")) { "dust sack: ${barrel(sack)}" }
        helper.check(
            barrel(restorer)?.map { "${id(it)} x${it.count}" } ==
                listOf(
                    "cobbleboosters:card_workbench x1",
                    "cobblemon-cards:card_dust_sack x1",
                    "cobblemon-cards:card_dust_pouch x2",
                    "cobblemon-cards:card_dust x1"
                ),
        ) { "restorer dust: ${barrel(restorer)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cobblemonCardsItemsConvert(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        helper.check(LegacyItems.active) { "legacy items aren't registered" }
        val convert = LegacyConverter

        // A shiny, graded, holo Alolan Vulpix with a fire spawn stat and a Cards Plus speed buff.
        val old = oldCard(
            """{"pokemon_id": "vulpix_alolan", "is_shiny": true, "rarity": "epic", "stat": "fire_spawn", "stat_value": 0.5,
               "grade": 3, "effect": "holo_sparkle"}""",
        )
        val buffs = CompoundTag().also { root ->
            root.put(
                "buffs",
                ListTag().also { l ->
                    l.add(
                        CompoundTag().also { b ->
                            b.putString("buff", "effect|minecraft:speed")
                            b.putFloat("value", 1f)
                        }
                    )
                }
            )
        }
        old.set(DataComponents.CUSTOM_DATA, CustomData.of(CompoundTag().also { it.put("cardsplus", buffs) }))
        val gains = LegacyConverter.Gains()
        val card = convert.convert(old, gains)!!
        val data = card.get(ModComponents.CARD)
        val status = CardStatus.of(card)

        // A leather binder with two old cards (one named as Cards stored it) and one that can't convert; a pouch of
        // dust; a Cards Plus fire pack; two old cards in one stack; something with no mapping.
        val binder = legacyStack("leather_binder").also {
            it.set(
                LegacyItems.binderContents!!,
                listOf(
                    oldCard("""{"pokemon_id": "pikachu", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.1, "grade": 0}"""),
                    oldCard("""{"pokemon_id": "mr. mime", "is_shiny": false, "rarity": "rare", "stat": "armor", "stat_value": 0.1, "grade": 0}"""),
                    oldCard("""{"pokemon_id": "missingno", "is_shiny": false, "rarity": "rare", "stat": "armor", "stat_value": 0.0, "grade": 0}"""),
                ),
            )
        }
        val binderGains = LegacyConverter.Gains()
        val newBinder = convert.convert(binder, binderGains)!!
        val inBinder = BinderMenu.contents(newBinder).mapNotNull { it.get(ModComponents.CARD)?.species?.path }
        val keptOld = binderGains.items.count { convert.isLegacy(it) }
        val pouchGains = LegacyConverter.Gains()
        val pouch = convert.convert(legacyStack("card_dust_pouch").also { it.count = 2 }, pouchGains)
        val pack = legacyStack("card_pack", "cobblecards_plus").also {
            it.set(DataComponents.CUSTOM_DATA, CustomData.of(CompoundTag().also { t -> t.putString("cardsplus_pack", "fire_pack") }))
        }
        val booster = convert.convert(pack, gains)
        val pairGains = LegacyConverter.Gains()
        val pair = convert.convert(
            oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.1, "grade": 0}""").copyWithCount(2),
            pairGains
        )
        val unmapped = convert.convert(legacyStack("champion_ribbon"), gains)
        // Cards Plus 1.0.4 form cards: names with more than one part after the species.
        val plusForms = listOf("darmanitan_galarian_zen", "calyrex_ice_rider", "deerling_winter", "mrmime_galarian").associateWith { id ->
            convert.convert(oldCard("""{"pokemon_id": "$id", "is_shiny": false, "rarity": "rare", "stat": "luck", "stat_value": 0.1, "grade": 0}"""), gains)
                ?.get(ModComponents.CARD)?.let { "${it.species.path}/${it.form}" }
        }

        // In the inventory, conversion happens by itself.
        player.inventory.setItem(
            3,
            oldCard("""{"pokemon_id": "eevee", "is_shiny": false, "rarity": "common", "stat": "luck", "stat_value": 0.1, "grade": 0}""")
        )
        convert.convertPlayer(player)
        val inInventory = player.inventory.getItem(3).get(ModComponents.CARD)?.species?.path
        player.inventory.clearContent()

        helper.check(data?.species?.path == "vulpix" && data.form == "alola" && data.rarity == parseId("double_rare")) { "converted card: $data" }
        helper.check(
            data!!.effects.map {
                it.effect
            }.containsAll(listOf(parseId("spawn_lure_fire"), parseId("potion_speed")))
        ) { "converted effects: ${data.effects}" }
        helper.check(status.shiny && status.grade == 3 && status.foil == "cobbleboosters:holo") { "converted status: $status" }
        helper.check(inBinder == listOf("pikachu", "mrmime")) { "binder cards: $inBinder" }
        helper.check(keptOld == 1) { "an old card that can't convert should be kept, not lost: $keptOld kept" }
        helper.check(pouch != null && pouch.isEmpty && pouchGains.dust == 18L) { "2 pouches gave ${pouchGains.dust} dust" }
        helper.check(pair?.get(ModComponents.CARD) != null && pairGains.items.size == 1) {
            "a stack of 2 old cards gave ${pair?.count} + ${pairGains.items.size}"
        }
        helper.check(booster?.get(ModComponents.BOOSTER) == parseId("type_fire")) { "Cards Plus fire pack became ${booster?.get(ModComponents.BOOSTER)}" }
        helper.check(unmapped == null) { "an unmapped item was converted" }
        val expected = mapOf(
            "darmanitan_galarian_zen" to "darmanitan/galar",
            "calyrex_ice_rider" to "calyrex/null",
            "deerling_winter" to "deerling/null",
            "mrmime_galarian" to "mrmime/galar",
        )
        helper.check(plusForms == expected) { "Cards Plus form cards: $plusForms" }
        helper.check(inInventory == "eevee") { "a card in the inventory wasn't converted: $inInventory" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun remapReplacesRetiredIdsAsCardsLoad(helper: GameTestHelper) {
        // The game test mod ships remap/test.json: cbtest:retired is now luck, cbtest:removed is gone, and an old
        // trainer card and booster have replacements.
        val ops = helper.level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        fun <T> reload(codec: Codec<T>, value: T): T = codec.parse(ops, codec.encodeStart(ops, value).getOrThrow()).getOrThrow()

        val card = CardData(
            parseId("cobblemon:pikachu"),
            parseId("common"),
            listOf(CardEffect(ResourceLocation.parse("cbtest:retired"), 0.1), CardEffect(ResourceLocation.parse("cbtest:removed"), 0.1)),
        )
        val loaded = reload(CardData.CODEC, card)
        val trainer = CardValues.custom(TrainerCardData(ResourceLocation.parse("cbtest:old_trainer"), parseId("common"), emptyList()), CustomCardKind.TRAINER)
        val booster = BoosterPackItem.stack(parseId("standard")).also { it.set(ModComponents.BOOSTER, ResourceLocation.parse("cbtest:old_booster")) }
        val boosterLoaded = reload(ItemStack.CODEC, booster)

        helper.check(loaded.effects.map { it.effect } == listOf(parseId("luck"))) { "remapped card effects: ${loaded.effects}" }
        helper.check(trainer.trainer == parseId("card_collector") && trainer.effects.isNotEmpty()) { "remapped trainer card: $trainer" }
        helper.check(boosterLoaded.get(ModComponents.BOOSTER) == parseId("standard")) { "remapped booster: ${boosterLoaded.get(ModComponents.BOOSTER)}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun formCardsKeepTheirForm(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        val vulpix = PokemonSpecies.getByName("vulpix")!!
        val info = PokemonCardItem.speciesInfo(vulpix)
        helper.check(info.forms["alola"] == setOf("ice")) { "Vulpix forms: ${info.forms}" }

        val card = CardData(vulpix.resourceIdentifier, parseId("common"), listOf(CardEffect(parseId("luck"), 1.0)), "alola")
        val name = CardForms.name(card).string
        val json = CardData.CODEC.encodeStart(JsonOps.INSTANCE, card).getOrThrow()
        val back = CardData.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow()

        // Effects of a regional card are worth effect_multiplier (1.2) times as much.
        fun value(c: CardData) = ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, c) }
            .let { CardStatus.effectiveCard(it)!!.effects.single().value }
        val ratio = value(card) / value(card.copy(form = null))

        // A card dropped by an Alolan Vulpix is an Alolan Vulpix card; a plain Vulpix gives a plain card.
        val alolanDrop = CardDrops.handle(player, PokemonProperties.parse("vulpix alolan").create(), DropTrigger.CAPTURE, false, null, lucky)
        val plainDrop = CardDrops.handle(player, PokemonProperties.parse("vulpix").create(), DropTrigger.CAPTURE, false, null, lucky)
        helper.check(name == "Alolan Vulpix") { "form card name: $name" }
        helper.check(back == card) { "form lost when saved: $back" }
        helper.check(kotlin.math.abs(ratio - 1.2) < 1e-6) { "form multiplier: $ratio" }
        helper.check(alolanDrop.single().form == "alola") { "Alolan Vulpix dropped ${alolanDrop.map { it.form }}" }
        helper.check(plainDrop.single().form == null) { "plain Vulpix dropped ${plainDrop.map { it.form }}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun killDropLandsOnTheGround(helper: GameTestHelper) {
        val player = helper.player()
        player.inventory.clearContent()
        val at = helper.absoluteVec(Vec3(1.5, 2.0, 1.5))
        val pokemon = PokemonProperties.parse("rattata").create()
        val drops = CardDrops.handle(player, pokemon, DropTrigger.KILL, false, at, lucky)
        helper.check(drops.size == 1) { "expected a kill drop" }
        val items = helper.level.getEntitiesOfClass(
            ItemEntity::class.java,
            AABB.ofSize(at, 4.0, 4.0, 4.0)
        )
        helper.check(items.any { it.item.get(ModComponents.CARD) == drops[0] }) { "card item not on the ground near $at: $items" }
        items.forEach { it.discard() }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cardDropChanceEffectByType(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(card("growlithe", "rare", "card_drop_chance_fire" to 1.0), card("eevee", "rare", "card_drop_chance" to 0.5)))
        ActiveCardEffects.update(player)
        val rule = CardDataManager.data.cardDrops.first { it.id.path == "capture" }
        val roller = CardDropRoller(CardDataManager.data)
        val fire = PokemonCardItem.speciesInfo(PokemonSpecies.getByName("charmander")!!)
        val bonusFire = ActiveCardEffects.sum(
            player,
            EffectTypes.CARD_DROP_CHANCE,
            ActiveCardEffects.typeFilter(listOf("fire"))
        )
        val bonusWater = ActiveCardEffects.sum(
            player,
            EffectTypes.CARD_DROP_CHANCE,
            ActiveCardEffects.typeFilter(listOf("water"))
        )
        helper.near(1.5, bonusFire, "fire drop bonus (typed + untyped)")
        helper.near(0.5, bonusWater, "water drop bonus (untyped only)")
        helper.near(rule.chance * 2.5, roller.chance(rule, fire, false, bonusFire), "capture chance for a fire Pokémon")
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun defaultDropRulesLoad(helper: GameTestHelper) {
        val triggers = CardDataManager.data.cardDrops.map { it.trigger.id }.toSet()
        helper.check(triggers == setOf("capture", "defeat", "kill")) { "default rules: $triggers" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun rolledCardsAreValid(helper: GameTestHelper) {
        val species = PokemonSpecies.getByName("mewtwo")!!
        repeat(50) {
            val stack = PokemonCardItem.create(species) ?: throw AssertionError("no card rolled")
            val data = stack.get(ModComponents.CARD)!!
            val rarity = CardDataManager.data.raritiesById.getValue(data.rarity)
            helper.check(rarity.order >= 2) { "legendary rolled below Rare: ${data.rarity}" }
            helper.check(data.effects.size <= rarity.effectRolls) { "too many effects on $data" }
            helper.check(data.effects.map { it.effect }.toSet().size == data.effects.size) { "duplicate effects on $data" }
        }
        helper.check(BuiltInRegistries.ITEM.getKey(ModItems.BINDER) == parseId("binder")) { "binder id" }
        helper.succeed()
    }
}
