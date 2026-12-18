package dev.pigalot.cobbleboosters.gametest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.battles.model.actor.ActorType
import com.cobblemon.mod.common.api.drop.DropEntry
import com.cobblemon.mod.common.api.drop.DropTable
import com.cobblemon.mod.common.api.drop.ItemDropEntry
import com.cobblemon.mod.common.api.events.CobblemonEvents
import com.cobblemon.mod.common.api.events.drops.LootDroppedEvent
import com.cobblemon.mod.common.api.events.entity.SpawnEvent
import com.cobblemon.mod.common.api.events.fishing.PokerodCastEvent
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.api.riding.RidingStyle
import com.cobblemon.mod.common.api.riding.stats.RidingStat
import com.cobblemon.mod.common.api.spawning.BestSpawner
import com.cobblemon.mod.common.api.spawning.SpawnCause
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnAction
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail
import com.cobblemon.mod.common.api.spawning.influence.PlayerLevelRangeInfluence
import com.cobblemon.mod.common.api.spawning.influence.SpawnBaitInfluence
import com.cobblemon.mod.common.api.spawning.position.BasicSpawnablePosition
import com.cobblemon.mod.common.api.types.ElementalTypes
import com.cobblemon.mod.common.battles.BattleBuilder
import com.cobblemon.mod.common.battles.SuccessfulBattleStart
import com.cobblemon.mod.common.battles.runner.ShowdownService
import com.cobblemon.mod.common.battles.runner.graal.GraalShowdownService
import com.cobblemon.mod.common.entity.fishing.PokeRodFishingBobberEntity
import com.cobblemon.mod.common.entity.pokeball.EmptyPokeBallEntity
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.activestate.SentOutState
import com.cobblemon.mod.common.pokemon.properties.HiddenAbilityProperty
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.AttributeBinding
import dev.pigalot.cobbleboosters.effect.EffectTypes
import dev.pigalot.cobbleboosters.effect.ItemCardHooks
import dev.pigalot.cobbleboosters.effect.Magnet
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.effect.PlayerToggle
import dev.pigalot.cobbleboosters.effect.RideBonuses
import dev.pigalot.cobbleboosters.effect.SpawnLure
import dev.pigalot.cobbleboosters.effect.WildLevel
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Every shipped effect, checked end to end: each effect file reaches the thing it acts on (attribute modifier, potion
 * effect, the hook's total for its type and Pokémon type, the party slot's effects), and each effect type acts through
 * the real game or Cobblemon event (spawns, drops, Poké Rod casts, cosmetics, every battle stat in Showdown).
 */
class EffectCoverageGameTests : FabricGameTest {

    init {
        // Cards here carry chosen values; in play values come from data.
        CardValues.enabled = false
    }

    // ---- helpers ------------------------------------------------------------------------------------------------------

    private val data get() = CardDataManager.data

    private fun effectsOf(type: ResourceLocation): List<EffectDefinition> = data.effects.values.filter { it.type == type }.sortedBy { it.id.toString() }

    /** A test value for [def]: its own data value (right sign), else 0.5, never above its cap. */
    private fun testValue(def: EffectDefinition): Double {
        val v = def.value ?: def.values.values.firstOrNull() ?: 0.5
        return def.cap?.let { cap -> v.coerceIn(-cap, cap) } ?: v
    }

    private fun pokemonCard(index: Int, effect: ResourceLocation, value: Double): ItemStack =
        ItemStack(ModItems.POKEMON_CARD).also {
            // One species per card: only one card per species counts.
            it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:test$index"), parseId("common"), listOf(CardEffect(effect, value))))
        }

    private fun itemCard(effects: List<Pair<ResourceLocation, Double>>): ItemStack =
        TrainerCardItem.stack(TrainerCardData(parseId("strength_band"), parseId("rare"), effects.map { (e, v) -> CardEffect(e, v) }), CustomCardKind.ITEM)

    private fun binder(pokemon: List<ItemStack> = emptyList(), items: List<ItemStack> = emptyList()): ItemStack {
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

    @Suppress("DEPRECATION")
    private fun GameTestHelper.player(): ServerPlayer = makeMockServerPlayerInLevel()

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    private fun GameTestHelper.wild(props: String): PokemonEntity =
        PokemonProperties.parse(props).createEntity(level).also { it.moveTo(absoluteVec(Vec3(1.5, 2.0, 1.5))) }

    /** One check failure per line, so a single run reports every broken effect, not just the first. */
    private fun GameTestHelper.report(what: String, failures: List<String>, checked: Int) {
        check(checked > 0) { "no $what effects were checked" }
        check(failures.isEmpty()) { "$what: ${failures.size} of $checked broken:\n" + failures.joinToString("\n") }
    }

    // ---- every effect file ----------------------------------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun everyAttributeEffectModifiesItsAttribute(helper: GameTestHelper) {
        val defs = effectsOf(EffectTypes.ATTRIBUTE)
        val player = helper.player()
        wear(player, binder(defs.mapIndexed { i, d -> pokemonCard(i, d.id, testValue(d)) }))
        val failures = defs.mapNotNull { d ->
            val binding = AttributeBinding.of(d)
            val id = ResourceLocation.fromNamespaceAndPath("cobbleboosters", "card/${d.id.namespace}/${d.id.path}")
            val modifier = player.getAttribute(binding.attribute)?.getModifier(id)
            when {
                player.getAttribute(binding.attribute) == null -> "${d.id}: the player has no ${binding.attribute.unwrapKey().orElse(null)?.location()}"
                modifier == null -> "${d.id}: no modifier on the attribute"
                abs(modifier.amount() - testValue(d)) > 1e-6 -> "${d.id}: modifier ${modifier.amount()}, expected ${testValue(d)}"
                modifier.operation() != binding.operation -> "${d.id}: operation ${modifier.operation()}"
                else -> null
            }
        }
        wear(player, null)
        helper.report("attribute", failures, defs.size)
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun everyPotionEffectIsApplied(helper: GameTestHelper) {
        val defs = effectsOf(EffectTypes.MOB_EFFECT)
        val player = helper.player()
        wear(player, binder(defs.mapIndexed { i, d -> pokemonCard(i, d.id, 1.0) }))
        val failures = defs.mapNotNull { d ->
            val effect = EffectTypes.mobEffect(d)
            val instance = player.getEffect(effect)
            when {
                instance == null -> "${d.id}: ${effect.unwrapKey().orElse(null)?.location()} not applied"
                instance.amplifier != 0 -> "${d.id}: level ${instance.amplifier + 1}, expected I"
                !instance.isAmbient || instance.isVisible -> "${d.id}: not marked as ours (ambient, no particles)"
                else -> null
            }
        }
        wear(player, null)
        val left = defs.filter { player.hasEffect(EffectTypes.mobEffect(it)) }
        helper.report("potion", failures + left.map { "${it.id}: still applied after the binder came off" }, defs.size)
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun everyHookEffectReachesItsHook(helper: GameTestHelper) {
        val hookTypes = EffectTypes.ACTIVE - EffectTypes.POKEMON_TYPES - setOf(EffectTypes.ATTRIBUTE, EffectTypes.MOB_EFFECT)
        val defs = data.effects.values.filter { it.type in hookTypes }.sortedBy { it.id.toString() }
        val player = helper.player()
        val failures = mutableListOf<String>()
        for ((i, d) in defs.withIndex()) {
            wear(player, binder(listOf(pokemonCard(i, d.id, testValue(d)))))
            val type = d.elementalType
            val own = ActiveCardEffects.sum(player, d.type, ActiveCardEffects.typeFilter(listOfNotNull(type ?: "normal")))
            if (abs(own - testValue(d)) > 1e-6) failures += "${d.id}: ${d.type} total $own, expected ${testValue(d)}"
            if (type != null) {
                val other = ActiveCardEffects.sum(player, d.type, ActiveCardEffects.typeFilter(listOf(if (type == "normal") "fire" else "normal")))
                if (other != 0.0) failures += "${d.id}: counts for Pokémon that aren't $type"
                if (ElementalTypes.get(type) == null) failures += "${d.id}: \"$type\" is not a Cobblemon type"
            }
        }
        wear(player, null)
        helper.report("hook", failures, defs.size)
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun everyPokemonEffectReachesItsPartySlot(helper: GameTestHelper) {
        val defs = data.effects.values.filter { EffectTypes.isPokemonEffect(it.type) }.sortedBy { it.id.toString() }
        val player = helper.player()
        val failures = mutableListOf<String>()
        for (d in defs) {
            wear(player, binder(items = listOf(itemCard(listOf(d.id to testValue(d))))))
            val got = PartyCardEffects.forPlayer(player)[0]?.get(d.id)
            if (got == null || abs(got - testValue(d)) > 1e-6) failures += "${d.id}: party slot 1 has $got, expected ${testValue(d)}"
            if (d.type == EffectTypes.BATTLE && PartyCardEffects.battleStats(mapOf(d.id to 1.0)).isEmpty()) failures += "${d.id}: no Showdown stat"
        }
        wear(player, null)
        helper.report("Pokémon", failures, defs.size)
        helper.succeed()
    }

    // ---- effect types through their real events -----------------------------------------------------------------------

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun wildSpawnEffectsRunOnCobblemonsSpawnEvent(helper: GameTestHelper) {
        val player = helper.player()
        Cobblemon.storage.getParty(player).clearParty()
        wear(
            player,
            binder(
                listOf(
                    pokemonCard(0, parseId("giant"), 1.0),
                    pokemonCard(1, parseId("hidden_ability"), 1.0),
                    pokemonCard(2, parseId("perfect_ivs"), 1.0),
                ),
            ),
        )
        // A spawn the way Cobblemon's spawner reports one: caused by the player, before the entity is added.
        val cause = SpawnCause(BestSpawner.fishingSpawner, player)
        val position = BasicSpawnablePosition(cause, helper.level, BlockPos.containing(player.position()), 15, 15, true, mutableListOf())
        val spawned = (1..200).map {
            helper.wild("charmander level=5").also { CobblemonEvents.ENTITY_SPAWN.post(SpawnEvent(it, position)) }.pokemon
        }
        wear(player, null)
        val giant = spawned.count { abs(it.scaleModifier - 1.5f) < 1e-4 }
        val hidden = spawned.count { HiddenAbilityProperty(true).matches(it) }
        val perfect = spawned.count { p -> Stats.PERMANENT.any { (p.ivs[it] ?: 0) == 31 } }
        helper.check(giant > 0) { "no Giant in 200 spawns (cap 15%)" }
        helper.check(hidden > 0) { "no hidden ability in 200 spawns (cap 8%)" }
        helper.check(perfect > 0) { "no perfect IV in 200 spawns (cap 30%)" }
        helper.succeed()
    }

    /**
     * The level a charmander spawn gets, made as Cobblemon makes it: the action shares the detail's properties, and
     * Cobblemon's player level influence runs first (it writes a level into them, which Cobblemon then ignores).
     */
    private fun spawnedLevel(helper: GameTestHelper, player: ServerPlayer, wanted: String = "charmander", range: IntRange = 10..15): Int {
        val cause = SpawnCause(BestSpawner.fishingSpawner, player)
        val position = BasicSpawnablePosition(cause, helper.level, BlockPos.containing(player.position()), 15, 15, true, mutableListOf())
        val detail = PokemonSpawnDetail().apply {
            pokemon = PokemonProperties.parse(wanted)
            levelRange = range
        }
        val action = PokemonSpawnAction(position, "common", detail, detail.pokemon, null, null, range)
        PlayerLevelRangeInfluence(player, 5).affectAction(action)
        WildLevel.affectAction(action)
        val entity = action.createEntity()
        return entity.pokemon.level.also { entity.discard() }
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun humongoAndTeensyChangeWildLevels(helper: GameTestHelper) {
        val player = helper.player()
        Cobblemon.storage.getParty(player).clearParty()
        wear(player, binder(listOf(pokemonCard(0, parseId("humongo"), 10.0))))
        // Twice from one detail: the first spawn must not stop the second being changed.
        val up = listOf(spawnedLevel(helper, player), spawnedLevel(helper, player))
        // A spawn whose data sets one level, or the moves, keeps it.
        val fixed = spawnedLevel(helper, player, range = 20..20)
        val forcedMoves = spawnedLevel(helper, player, "charmander moves=tackle")
        wear(player, binder(listOf(pokemonCard(0, parseId("teensy"), -30.0))))
        val down = spawnedLevel(helper, player, range = 20..25)
        val floor = spawnedLevel(helper, player, range = 3..5)
        // Natural spawns can be left out by the server: then only lure spawns are changed.
        ModConfig.current.wildEffects.naturalSpawns = false
        val natural = try {
            spawnedLevel(helper, player, range = 20..25)
        } finally {
            ModConfig.current.wildEffects.naturalSpawns = true
        }
        wear(player, null)
        helper.check(up.all { it in 20..25 }) { "Humongo +10 on a 10-15 spawn: $up" }
        helper.check(fixed == 20) { "a spawn set to level 20 was changed: $fixed" }
        helper.check(forcedMoves in 10..15) { "a spawn with set moves was changed: $forcedMoves" }
        helper.check(down in 10..15) { "Teensy (capped at -10) on a 20-25 spawn: $down" }
        helper.check(floor == 1) { "Teensy on a 3-5 spawn stops at 1: $floor" }
        helper.check(natural in 20..25) { "with natural spawns off, a natural spawn was changed: $natural" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun absorptionIsNotRefreshedBySwitchingPotions(helper: GameTestHelper) {
        val player = helper.player()
        val wallet = CollectionStore.get(helper.level.server).wallet(player.uuid)
        wear(player, binder(listOf(pokemonCard(0, parseId("potion_absorption"), 1.0))))
        val given = player.hasEffect(MobEffects.ABSORPTION)
        // Hearts used, then the effects refreshed: no hearts come back while the effect is on.
        player.absorptionAmount = 1f
        repeat(3) { ActiveCardEffects.update(player) }
        val afterRefresh = player.absorptionAmount
        wallet.disabled = PlayerToggle.POTIONS.bit
        ActiveCardEffects.update(player)
        wallet.disabled = 0
        ActiveCardEffects.update(player)
        val back = player.hasEffect(MobEffects.ABSORPTION)
        wear(player, null)
        helper.check(given) { "the absorption card gave no Absorption" }
        helper.check(afterRefresh == 1f) { "refreshing the effects refilled Absorption hearts to $afterRefresh" }
        helper.check(!back) { "switching potions off and on gave a fresh Absorption at once" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cursesCantBeSwitchedOffOrHidden(helper: GameTestHelper) {
        val player = helper.player()
        val wallet = CollectionStore.get(helper.level.server).wallet(player.uuid)
        // The cursed charmander is not the best charmander card, and potions are switched off: it still counts.
        val best = pokemonCard(0, parseId("luck"), 0.4).also {
            it.set(ModComponents.CARD, it.get(ModComponents.CARD)!!.copy(rarity = parseId("rare")))
        }
        val cursed = pokemonCard(0, parseId("curse_slowness"), 1.0)
        wallet.disabled = PlayerToggle.POTIONS.bit
        wear(player, binder(listOf(best, cursed)))
        val slowed = player.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)
        wallet.disabled = 0
        wear(player, null)
        helper.check(slowed) { "a curse was hidden by a better card of the same Pokémon, or switched off" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun rareLureWeighsRarerBuckets(helper: GameTestHelper) {
        val weights = mutableMapOf("common" to 80f, "uncommon" to 10f, "rare" to 4f, "ultra-rare" to 1f)
        SpawnLure.applyRarity(weights, 1.0)
        helper.check(weights == mapOf("common" to 80f, "uncommon" to 20f, "rare" to 16f, "ultra-rare" to 8f)) { "bucket weights: $weights" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun playerSwitchesTurnCardEffectsOff(helper: GameTestHelper) {
        val player = helper.player()
        val wallet = CollectionStore.get(helper.level.server).wallet(player.uuid)
        val speed = MobEffects.MOVEMENT_SPEED
        wear(player, binder(listOf(pokemonCard(0, parseId("potion_speed"), 1.0), pokemonCard(1, parseId("humongo"), 10.0))))
        helper.check(player.hasEffect(speed)) { "speed card gave no Speed" }

        wallet.disabled = PlayerToggle.POTIONS.bit or PlayerToggle.WILD_CHANGES.bit or PlayerToggle.CARD_SPAWNS.bit
        ActiveCardEffects.update(player)
        val potionGone = !player.hasEffect(speed)
        val level = spawnedLevel(helper, player, range = 20..21)
        val lureOff = PlayerToggle.isOff(player, PlayerToggle.CARD_SPAWNS)

        wallet.disabled = 0
        ActiveCardEffects.update(player)
        val potionBack = player.hasEffect(speed)
        wear(player, null)
        helper.check(potionGone) { "potion effects switched off, but Speed stayed" }
        helper.check(level in 20..21) { "wild changes switched off, but the level changed to $level" }
        helper.check(lureOff) { "card spawns switch not read back" }
        helper.check(potionBack) { "Speed didn't come back when potion effects were switched on" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun itemCardsMakeMountsRideBetter(helper: GameTestHelper) {
        val player = helper.player()
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val pokemon = PokemonProperties.parse("arcanine level=50").create()
        party.add(pokemon)
        val entity = PokemonEntity(helper.level, pokemon)
        entity.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
        helper.level.addFreshEntity(entity)
        // Sent out, as Cobblemon marks a party Pokémon that is out in the world.
        pokemon.state = SentOutState(entity)
        val speed = RidingStat.SPEED
        val land = RidingStyle.LAND
        fun ride() = entity.getRideStat(speed, land, 0.0, 1.0)
        val base = ride()

        // +15% speed on the first party Pokémon's item card (multiply, the default mode).
        wear(player, binder(items = listOf(itemCard(listOf(parseId("ride_speed") to 0.15)))))
        RideBonuses.update(player)
        val faster = ride()
        // A stat a riding style measures as a time (max below min, as horse acceleration): better is shorter.
        val accel = RidingStat.ACCELERATION
        val accelBase = entity.getRideStat(accel, land, 12.0, 0.1)
        wear(player, binder(items = listOf(itemCard(listOf(parseId("ride_speed") to 0.15, parseId("ride_acceleration") to 0.15)))))
        RideBonuses.update(player)
        val accelFaster = entity.getRideStat(accel, land, 12.0, 0.1)
        // Over the server cap (+25% by default): capped.
        wear(player, binder(items = listOf(itemCard(listOf(parseId("ride_speed") to 0.9)))))
        RideBonuses.update(player)
        val capped = ride()
        // Boost mode: like Aprijuice, no further than the species' maximum.
        wear(player, binder(items = listOf(itemCard(listOf(ResourceLocation.parse("cbtest:ride_speed_boost") to 1000.0)))))
        RideBonuses.update(player)
        val boosted = ride()
        val raw = entity.getRawRideStat(speed, land)
        // Card out: back to normal.
        wear(player, null)
        RideBonuses.update(player)
        val after = ride()
        entity.discard()
        party.clearParty()

        helper.check(base > 0) { "Arcanine has no land speed to test with" }
        helper.check(abs(faster / base - 1.15) < 1e-6) { "ride speed x${faster / base}, expected x1.15" }
        helper.check(abs(accelBase / accelFaster - 1.15) < 1e-6) { "time-like acceleration $accelBase -> $accelFaster, expected 1.15x shorter" }
        helper.check(abs(capped / base - 1.25) < 1e-6) { "ride speed x${capped / base} over the cap, expected x1.25" }
        helper.check(boosted > base && boosted <= 1.0 + 1e-9) { "boost mode: $base -> $boosted (raw $raw), should rise but stay within the species' range" }
        helper.check(abs(after - base) < 1e-9) { "bonus stayed after the card came out: $after vs $base" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun snackEffectsFilterLureSpawns(helper: GameTestHelper) {
        val player = helper.player()
        // A Speed EV lure and an Alpha chance card become Cobblemon bait effects.
        wear(player, binder(listOf(pokemonCard(0, parseId("lure_ev_spe"), 1.0), pokemonCard(1, parseId("lure_alpha"), 0.05))))
        val effects = SpawnLure.baitEffects(player)
        val influence = SpawnBaitInfluence(effects)
        val cause = SpawnCause(BestSpawner.fishingSpawner, player)
        val position = BasicSpawnablePosition(cause, helper.level, BlockPos.containing(player.position()), 15, 15, true, mutableListOf())
        fun weight(species: String) = influence.affectWeight(
            PokemonSpawnDetail().apply { pokemon = PokemonProperties.parse(species) },
            position,
            10f,
        )
        // Pidgey gives Speed EVs; Geodude gives Defense.
        val pidgey = weight("pidgey")
        val geodude = weight("geodude")
        wear(player, null)
        helper.check(effects.any { it.type.path == "ev" && it.subcategory?.path == "spe" }) { "no EV bait effect: $effects" }
        helper.check(effects.any { it.type.path == "alpha_chance" && abs(it.chance - 0.05) < 1e-9 }) { "alpha chance not carried over: $effects" }
        helper.check(pidgey > 0f && geodude == 0f) { "Speed EV lure: pidgey weight $pidgey, geodude weight $geodude (should be filtered out)" }

        // An egg group lure triples the weight of that group (Geodude is Mineral) and leaves others alone.
        wear(player, binder(listOf(pokemonCard(0, parseId("lure_egg_mineral"), 1.0))))
        val eggInfluence = SpawnBaitInfluence(SpawnLure.baitEffects(player))
        fun eggWeight(species: String) = eggInfluence.affectWeight(
            PokemonSpawnDetail().apply { pokemon = PokemonProperties.parse(species) },
            position,
            10f,
        )
        val geodudeEgg = eggWeight("geodude")
        val pidgeyEgg = eggWeight("pidgey")
        wear(player, null)
        helper.check(abs(geodudeEgg - 30f) < 1e-4 && abs(pidgeyEgg - 10f) < 1e-4) {
            "Mineral egg lure: geodude $geodudeEgg (want 30), pidgey $pidgeyEgg (want 10)"
        }

        // Typos that would silently stop lure spawns are load errors.
        fun error(json: String) = EffectTypes.validate(
            EffectDefinition.parse(parseId("probe"), com.google.gson.JsonParser.parseString(json).asJsonObject),
        )
        helper.check(error("""{"type":"cobbleboosters:bait","bait":"cobblemon:ev","subcategory":"speed"}""") != null) { "an EV typo loaded" }
        helper.check(error("""{"type":"cobbleboosters:bait","bait":"cobblemon:typing","subcategory":"fire"}""") != null) {
            "a typing lure with no amount loaded"
        }
        helper.check(error("""{"type":"cobbleboosters:bait","bait":"cobblemon:rarity_bucket"}""") != null) {
            "rarity_bucket loaded though it does nothing here"
        }
        helper.check(error("""{"type":"cobbleboosters:bait","bait":"cobblemon:ev","subcategory":"spe"}""") == null) { "a good EV lure was refused" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun twoMagnetsPullToTheNearer(helper: GameTestHelper) {
        val near = helper.player()
        val far = helper.player()
        near.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
        far.moveTo(helper.absoluteVec(Vec3(9.5, 2.0, 1.5)))
        wear(near, binder(listOf(pokemonCard(0, parseId("magnet"), 8.0))))
        wear(far, binder(listOf(pokemonCard(0, parseId("magnet"), 8.0))))
        // 2 blocks from the near player, 6 from the far one.
        val item = ItemEntity(helper.level, near.x + 2, near.y, near.z, ItemStack(Items.DIAMOND))
        item.setNoPickUpDelay()
        item.deltaMovement = Vec3.ZERO
        helper.level.addFreshEntity(item)
        val magnets = listOf(near to Magnet.radius(near), far to Magnet.radius(far))
        // The far player is handled last, as if later in the player list: it must not take the item.
        Magnet.pull(near, magnets[0].second, magnets)
        Magnet.pull(far, magnets[1].second, magnets)
        val dx = item.deltaMovement.x
        item.discard()
        wear(near, null)
        wear(far, null)
        helper.check(dx < -0.1) { "the item went to the farther magnet player: dx $dx" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun magnetPullsItemsUnlessSneaking(helper: GameTestHelper) {
        val player = helper.player()
        player.moveTo(helper.absoluteVec(Vec3(1.5, 2.0, 1.5)))
        wear(player, binder(listOf(pokemonCard(0, parseId("magnet"), 6.0))))
        fun drop(): ItemEntity {
            val item = ItemEntity(helper.level, player.x + 4, player.y, player.z, ItemStack(Items.DIAMOND))
            item.setNoPickUpDelay()
            item.deltaMovement = Vec3.ZERO
            helper.level.addFreshEntity(item)
            return item
        }
        val item = drop()
        Magnet.pull(player)
        val pulled = item.deltaMovement.x
        val still = drop()
        player.isShiftKeyDown = true
        Magnet.pull(player)
        val sneaking = still.deltaMovement.x
        player.isShiftKeyDown = false
        item.discard()
        still.discard()
        wear(player, null)
        helper.check(pulled < -0.1) { "the item wasn't pulled towards the player: dx $pulled" }
        helper.check(sneaking == 0.0) { "the magnet pulled while sneaking: dx $sneaking" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun curseOfBinderKeepsTheCardIn(helper: GameTestHelper) {
        val cursed = pokemonCard(0, parseId("curse_of_binder"), 1.0)
        val plain = pokemonCard(1, parseId("luck"), 0.4)
        val book = binder(listOf(cursed, plain))
        val player = helper.player()
        player.inventory.setItem(0, book)
        val tier = BinderTiers.of(book)
        val openData = BinderOpenData(0, tier.id, tier.pages, tier.trainerSlots, tier.itemSlots, true, false, "")
        val menu = BinderMenu.server(1, player.inventory, book, 0, openData)
        val cursedSlot = menu.slots.first { it.item.get(ModComponents.CARD)?.species?.path == "test0" }
        val plainSlot = menu.slots.first { it.item.get(ModComponents.CARD)?.species?.path == "test1" }
        helper.check(!cursedSlot.mayPickup(player)) { "a Curse of Binder card could be taken out" }
        helper.check(plainSlot.mayPickup(player)) { "a plain card couldn't be taken out" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun curseOfWeakArmsShortensThrows(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(listOf(pokemonCard(0, parseId("curse_of_weak_arms"), -0.5))))
        val ball = EmptyPokeBallEntity(helper.level)
        ball.owner = player
        ball.moveTo(helper.absoluteVec(Vec3(1.5, 3.0, 1.5)))
        ball.deltaMovement = Vec3(1.0, 0.0, 0.0)
        helper.level.addFreshEntity(ball)
        val speed = ball.deltaMovement.x
        ball.discard()
        wear(player, null)
        helper.check(abs(speed - 0.5) < 1e-6) { "thrown ball speed $speed, expected 0.5 (x(1 - 0.5))" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun itemDropsAddRollsOnCobblemonsLootEvent(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(listOf(pokemonCard(0, parseId("item_drop"), 2.0))))
        val table = DropTable().also { t -> t.entries += ItemDropEntry().also { it.item = ResourceLocation.parse("minecraft:stick") } }
        val drops = mutableListOf<DropEntry>().also { it += table.getDrops() }
        CobblemonEvents.LOOT_DROPPED.post(LootDroppedEvent(table, player, helper.wild("rattata level=5"), drops))
        // 2.0 = two extra rolls of a table that always drops one stick.
        helper.check(drops.size == 3) { "expected 3 drop entries (1 + 2 extra rolls), got ${drops.size}" }

        // Not for an owned Pokémon (its drops aren't a wild defeat).
        val owned = helper.wild("rattata level=5").also { it.pokemon.setOriginalTrainer(player.uuid) }
        Cobblemon.storage.getParty(player).add(owned.pokemon)
        val ownedDrops = mutableListOf<DropEntry>().also { it += table.getDrops() }
        CobblemonEvents.LOOT_DROPPED.post(LootDroppedEvent(table, player, owned, ownedDrops))
        Cobblemon.storage.getParty(player).remove(owned.pokemon)
        wear(player, null)
        helper.check(ownedDrops.size == 1) { "an owned Pokémon's drops got extra rolls: ${ownedDrops.size}" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun fishingLureRaisesThePokeRodsLure(helper: GameTestHelper) {
        val player = helper.player()
        wear(player, binder(listOf(pokemonCard(0, parseId("fishing_lure"), 1.0))))
        val bobber = PokeRodFishingBobberEntity(player, ResourceLocation.parse("cobblemon:poke_ball"), ItemStack.EMPTY, helper.level, 0, 0, ItemStack.EMPTY)
        CobblemonEvents.POKEROD_CAST_POST.post(PokerodCastEvent.Post(ItemStack.EMPTY, bobber, ItemStack.EMPTY))
        wear(player, null)
        helper.check(bobber.lureLevel == 1) { "lure level ${bobber.lureLevel} after the cast, expected 1" }
        bobber.discard()
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cosmeticsGlowAndAspectOnTheCardedPokemon(helper: GameTestHelper) {
        val player = helper.player()
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val mon = PokemonProperties.parse("eevee level=10").create()
        party.add(mon)
        val effects = effectsOf(EffectTypes.COSMETIC).map { it.id to 1.0 }
        wear(player, binder(items = listOf(itemCard(effects))))
        val entity = mon.sendOut(helper.level, helper.absoluteVec(Vec3(1.5, 2.0, 1.5)), null)
            ?: return helper.fail("could not send out the party Pokémon")
        // Particles every 10 ticks, glow and aspects on state checks: one call with a state check does all three.
        ItemCardHooks.tickCosmetics(player, true)
        val glowing = entity.hasGlowingTag()
        val festive = "cobbleboosters_festive" in mon.aspects
        wear(player, null)
        ItemCardHooks.tickCosmetics(player, true)
        val glowAfter = entity.hasGlowingTag()
        entity.discard()
        party.clearParty()
        helper.check(glowing) { "the cosmetic glow card didn't make the Pokémon glow" }
        helper.check(festive) { "the festive aspect card didn't add its aspect: ${mon.aspects}" }
        helper.check(!glowAfter) { "the glow stayed after the card was removed" }
        helper.succeed()
    }

    /**
     * Every battle stat, in a real Showdown battle: the five stats through getStat, and the rest by running the battle
     * event each one hooks (as Showdown does mid-move) and checking the result.
     */
    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, timeoutTicks = 200, batch = "battles")
    fun everyBattleStatWorksInShowdown(helper: GameTestHelper) {
        val player = helper.player()
        player.setGameMode(GameType.SURVIVAL)
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val lead = PokemonProperties.parse("eevee level=50 ability=runaway").create().also { party.set(0, it) }
        val values = mapOf(
            "battle_atk" to 0.1, "battle_def" to 0.1, "battle_spa" to 0.1, "battle_spd" to 0.1, "battle_spe" to 0.1,
            "battle_accuracy" to 0.2, "battle_evasion" to 0.2, "battle_power" to 0.2, "battle_damage_reduction" to 0.2,
            "battle_crit" to 1.0, "battle_regen" to 0.1, "battle_quick" to 1.0, "battle_sash" to 1.0, "battle_balloon" to 1.0,
        )
        helper.check(values.keys.map(::parseId).toSet() == effectsOf(EffectTypes.BATTLE).map { it.id }.toSet()) {
            "this test must cover every battle effect: ${effectsOf(EffectTypes.BATTLE).map { it.id }}"
        }
        wear(player, binder(items = listOf(itemCard(values.map { (k, v) -> parseId(k) to v }))))
        val foe = helper.wild("rattata level=50")
        helper.level.addFreshEntity(foe)
        val battle = (BattleBuilder.pve(player, foe) as? SuccessfulBattleStart)?.battle ?: return helper.fail("battle did not start")
        val leadUuid = battle.actors.first { it.type == ActorType.PLAYER }.pokemonList.first { it.originalPokemon.uuid == lead.uuid }.effectedPokemon.uuid
        helper.runAfterDelay(20) {
            try {
                val js = """(function(){
                    const b = battleMap.get('${battle.battleId}').battle;
                    let p = null, f = null;
                    for (const s of b.sides) for (const m of s.pokemon) { if (m.uuid === '$leadUuid') p = m; else if (m.isActive) f = m; }
                    if (!p || !f) return JSON.stringify({error: 'missing'});
                    const move = b.dex.getActiveMove('tackle');
                    const r = {};
                    for (const s of ['atk', 'def', 'spa', 'spd', 'spe']) r[s] = p.getStat(s, false, false) / p.getStat(s, false, true);
                    r.crit = b.runEvent('ModifyCritRatio', p, f, move, 1);
                    r.accuracy = b.runEvent('ModifyAccuracy', f, p, move, 100);
                    r.evasion = b.runEvent('ModifyAccuracy', p, f, move, 100);
                    r.power = b.runEvent('ModifyDamage', p, f, move, 100);
                    r.reduction = b.runEvent('ModifyDamage', f, p, move, 100);
                    // quick is a chance (the shipped cap is 50%), so roll it many times.
                    r.quickWins = 0;
                    for (let i = 0; i < 40; i++) if (b.runEvent('FractionalPriority', p, null, move, 0) === 0.1) r.quickWins++;
                    r.quickChance = globalThis.cobbleBoostersCards.get(p.uuid).quick;
                    r.balloon = b.runEvent('Immunity', p, null, null, 'Ground');
                    r.foeBalloon = b.runEvent('Immunity', f, null, null, 'Ground');
                    p.hp = p.maxhp;
                    r.sash = b.runEvent('Damage', p, f, move, p.maxhp + 50);
                    r.maxhp = p.maxhp;
                    p.hp = Math.floor(p.maxhp / 2);
                    const half = p.hp;
                    Dex.data.Rulesets.cobbleboosters.onResidual.call(b);
                    r.regen = p.hp - half;
                    return JSON.stringify(r);
                })()"""
                val r = com.google.gson.JsonParser.parseString(graal().eval("js", js).asString()).asJsonObject
                helper.check(!r.has("error")) { "Pokémon not found in Showdown" }
                val failures = mutableListOf<String>()
                fun near(key: String, expected: Double, tolerance: Double = 0.03) {
                    val got = r.get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
                    if (got == null || abs(got - expected) > tolerance) failures += "$key: got ${r.get(key)}, expected $expected"
                }
                for (s in listOf("atk", "def", "spa", "spd", "spe")) near(s, 1.1)
                near("crit", 2.0, 0.0)
                near("accuracy", 120.0, 1.0)
                near("evasion", 100 / 1.2, 1.0)
                near("power", 120.0, 1.0)
                near("reduction", 80.0, 1.0)
                val quickWins = r.get("quickWins").asInt
                val expectedWins = 40 * r.get("quickChance").asDouble
                if (quickWins !in (expectedWins * 0.4).toInt()..minOf(40, (expectedWins * 1.6).toInt() + 1)) {
                    failures += "quick: moved first $quickWins of 40 times, expected about ${expectedWins.toInt()}"
                }
                if (r.get("balloon")?.asBoolean != false) failures += "balloon: still hit by Ground (${r.get("balloon")})"
                // Not immune: Showdown passes the type name back; immune: false.
                if (r.get("foeBalloon")?.let { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean && !it.asBoolean } != false) {
                    failures += "balloon: the opponent (no card) became immune"
                }
                near("sash", r.get("maxhp").asDouble - 1, 0.0)
                if ((r.get("regen")?.asDouble ?: 0.0) <= 0) failures += "regen: healed ${r.get("regen")}"
                helper.check(failures.isEmpty()) { "battle stats broken:\n" + failures.joinToString("\n") }
            } finally {
                battle.end()
                wear(player, null)
            }
            helper.succeed()
        }
    }

    private fun graal() = (ShowdownService.service as GraalShowdownService).context
}
