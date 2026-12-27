package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderTiers
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.collection.TeamLookup
import dev.pigalot.cobbleboosters.collection.TeamRef
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetService
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.minecraft.core.Holder
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import java.util.UUID
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Works out which card effects each player has from their worn binder and applies them.
 *
 * - Only a binder worn in the Accessories `card_binder` slot counts.
 * - One card per species: the best card of each species counts (highest rarity, then most effects).
 * - Perks: levels from the counted cards combine per perk (see [Perks]), then add the effects of that level.
 * - Stacking per effect: values sorted best first, only the first `max_cards` count, each further card is
 *   weighted by `falloff`^n, and the total is limited by `cap` (see [stack]).
 *
 * Checked once a second per player. Attribute modifiers and potion effects are only touched when totals change
 * (potion effects are also refreshed before they run out). Other effect types are read through [sum] by hooks.
 */
object ActiveCardEffects {
    const val SLOT = "card_binder"
    private const val INTERVAL_TICKS = 20
    private const val EFFECT_DURATION = 400
    private const val EFFECT_REFRESH_BELOW = 260

    /** Ticks an effect of ours waits after going away early (used up, milk) before it is given again: one minute. */
    private const val REAPPLY_AFTER_GONE = 1200

    private class State(
        val totals: Map<ResourceLocation, Double>,
        val modifiers: List<Pair<Holder<Attribute>, ResourceLocation>>,
        val mobEffects: Map<Holder<MobEffect>, Int>,
        /** Set after a reload: rebuild even if the new totals happen to equal [totals]. */
        val stale: Boolean = false,
        /** Whether the player had potion effects switched off (PlayerToggle.POTIONS) when this was built. */
        val potionsOff: Boolean = false,
        /** Potion effects that come from a curse (their icon follows `potion_effects.show_curse_icons`). */
        val curses: Set<Holder<MobEffect>> = emptySet(),
    ) {
        /** [totals] grouped by effect type, built once, so hooks only look at the effects of their own type. */
        val byType: Map<ResourceLocation, List<Pair<EffectDefinition, Double>>> by lazy {
            val defs = CardDataManager.data.effects
            totals.mapNotNull { (id, v) -> defs[id]?.let { it to v } }.groupBy({ it.first.type })
        }
    }

    private val states = WeakHashMap<ServerPlayer, State>()

    fun register() {
        // Potion tracking holds server tick numbers, which mean nothing to the next server (a new singleplayer world).
        ServerLifecycleEvents.SERVER_STOPPED.register {
            applied.clear()
            teamCache.clear()
        }
        // A respawned player has no effects; that isn't "gone early", so they come back at once (a running wait stays).
        // A player who leaves isn't kept in the team lookups.
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register { _, _ -> teamCache.clear() }
        ServerPlayerEvents.AFTER_RESPAWN.register { _, player, alive -> if (!alive) applied[player.uuid]?.at?.clear() }
        // Each player on their own tick of the second (TickSpread), not everyone on one tick.
        ServerTickEvents.END_SERVER_TICK.register { server ->
            for (player in server.playerList.players) {
                if (!TickSpread.isTurn(player, server.tickCount, INTERVAL_TICKS)) continue
                // One player's bad data must not stop the others' effects or break the server tick.
                try {
                    update(player)
                    WildHooks.tickRepair(player, INTERVAL_TICKS / 20.0)
                    Curses.tick(player, INTERVAL_TICKS / 20.0)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.warn("Card effects failed for {}: {}", player.scoreboardName, e.toString())
                }
            }
        }
    }

    fun totals(player: ServerPlayer): Map<ResourceLocation, Double> = states[player]?.totals ?: emptyMap()

    /** Sum of the player's totals for effects of [type] whose definition passes [filter]. For hooks. */
    fun sum(player: ServerPlayer, type: ResourceLocation, filter: (EffectDefinition) -> Boolean = { true }): Double {
        val entries = states[player]?.byType?.get(type) ?: return 0.0
        return entries.sumOf { (def, value) -> if (filter(def)) value else 0.0 }
    }

    /** The player's effects of [type] with their totals. */
    fun byType(player: ServerPlayer, type: ResourceLocation): List<Pair<EffectDefinition, Double>> = states[player]?.byType?.get(type).orEmpty()

    /** Matches effects with no `elemental_type`, or one of [types]. */
    fun typeFilter(types: Collection<String>): (EffectDefinition) -> Boolean = { def ->
        val t = def.elementalType
        t == null || t in types
    }

    /** Forces every player's effects to be rebuilt on the next check (after /reload). */
    fun invalidateAll() {
        generation++
        states.entries.forEach { it.setValue(State(emptyMap(), it.value.modifiers, it.value.mobEffects, stale = true)) }
    }

    /** Goes up on every data reload, so cached results from old data are never reused. */
    @Volatile
    private var generation = 0

    /**
     * What a binder's effects depend on: its contents, its tier, the loaded data and the config (stacking, tier sizes;
     * a reload makes a new config object). Component values are immutable, so an unchanged binder gives an equal key
     * without rescanning its 195 positions.
     */
    data class BinderKey(val contents: Any?, val tier: String?, val generation: Int, val config: ModConfig)

    fun keyOf(binder: ItemStack?): BinderKey? =
        binder?.let { BinderKey(it.get(ModComponents.BINDER_CONTENTS), it.get(ModComponents.BINDER_TIER), generation, ModConfig.current) }

    /** What a player's totals depend on: the worn binder, teammates' badges, and the effects they switched off. */
    private data class TotalsKey(val binder: BinderKey?, val shared: List<TrainerCardData>, val off: Set<ResourceLocation>, val sets: Int)

    private val totalsCache = WeakHashMap<ServerPlayer, Pair<TotalsKey, Map<ResourceLocation, Double>>>()

    /**
     * The worn binder's totals, with the team badges online teammates wear; recomputed only when the binder, those
     * badges or the data changed.
     */
    private fun currentTotals(player: ServerPlayer): Map<ResourceLocation, Double> {
        val binder = wornBinder(player)
        val shared = if (binder != null) teamBadges(player) else emptyList()
        val off = CollectionStore.get(player.server).wallet(player.uuid).offEffects.toSet()
        val key = TotalsKey(keyOf(binder), shared, off, SetService.version(player))
        val cached = totalsCache[player]
        cached?.let { (k, v) -> if (k == key) return v }
        // A teammate put a badge on or took one off: an open binder's summary shows it.
        if (cached != null && cached.first.shared != shared) (player.containerMenu as? BinderMenu)?.onContentsChanged?.invoke()
        val totals = binder?.let {
            val (pokemon, own) = SetService.gate(player, cards(it), trainerCards(it))
            val trainers = own + shared
            val data = CardDataManager.data
            limit(pokemon, trainers, computeTotals(pokemon, data, ModConfig.current.stacking, trainers), data, ModConfig.current.effectLimit, off).active
        } ?: emptyMap()
        totalsCache[player] = key to totals
        return totals
    }

    /**
     * The cards of [binder] as they count for [player]: set-gated effects scaled by their sets, and, when [binder] is
     * the one they wear, the team badges teammates share.
     */
    fun counted(player: ServerPlayer, binder: ItemStack): Pair<List<CardData>, List<TrainerCardData>> {
        val (pokemon, own) = SetService.gate(player, cards(binder), trainerCards(binder))
        val worn = wornBinder(player)
        val shared = if (worn != null && ItemStack.matches(worn, binder)) teamBadges(player) else emptyList()
        return pokemon to own + shared
    }

    /** How an effect in a binder stands under the player's switches and the `effect_limit` config. */
    enum class EffectState { ACTIVE, OFF, WAITING }

    /** [active]: the totals that apply. [states]: every effect of the binder's totals, in their order. */
    class Limited(val active: Map<ResourceLocation, Double>, val states: Map<ResourceLocation, EffectState>, val max: Int, val used: Int)

    /**
     * Applies the player's switched-off effects ([off]) and the `effect_limit` config to a binder's [totals]:
     * - a curse always applies and can't be switched off;
     * - an effect in [off] doesn't apply;
     * - of the effects the limit covers (its `effects` kind, from one of its `kinds` of card), the first `max` in the
     *   binder's order apply and the rest wait; with `max` 0 there is no limit.
     */
    fun limit(
        pokemon: List<CardData>,
        trainers: List<TrainerCardData>,
        totals: Map<ResourceLocation, Double>,
        data: CardDataSet,
        config: ModConfig.EffectLimit,
        off: Set<ResourceLocation>,
    ): Limited {
        val covered = if (config.max > 0) coveredEffects(pokemon, trainers, data, config) else emptySet()
        val states = linkedMapOf<ResourceLocation, EffectState>()
        var used = 0
        for (id in totals.keys) {
            val def = data.effects[id]
            states[id] = when {
                def?.curse == true -> EffectState.ACTIVE
                id in off -> EffectState.OFF
                id !in covered -> EffectState.ACTIVE
                used < config.max -> EffectState.ACTIVE.also { used++ }
                else -> EffectState.WAITING
            }
        }
        return Limited(totals.filterKeys { states[it] == EffectState.ACTIVE }, states, config.max, used)
    }

    /** Effects the limit covers: those of its `effects` kind that come from cards of one of its `kinds`. */
    private fun coveredEffects(
        pokemon: List<CardData>,
        trainers: List<TrainerCardData>,
        data: CardDataSet,
        config: ModConfig.EffectLimit
    ): Set<ResourceLocation> {
        val kinds = config.kinds.map { it.lowercase() }
        val ids = mutableSetOf<ResourceLocation>()
        val none = ModConfig.Stacking()
        // With both kinds, effects only a combined perk level gives count too.
        if ("pokemon" in kinds && "trainer" in kinds) ids += computeTotals(pokemon, data, none, trainers).keys
        if ("pokemon" in kinds) ids += computeTotals(pokemon, data, none).keys
        if ("trainer" in kinds) ids += computeTotals(emptyList(), data, none, trainers).keys
        return ids.filterTo(mutableSetOf()) { id ->
            val def = data.effects[id] ?: return@filterTo false
            when (config.effects.lowercase()) {
                "all" -> true
                "cobblemon" -> !EffectTypes.isPlayerSide(def.type)
                else -> EffectTypes.isPlayerSide(def.type)
            }
        }
    }

    /**
     * Team badges (trainer cards with `team_badge`) that [player]'s online party teammates wear. They count like the
     * player's own trainer cards: one per card id (the best), under each effect's stacking. Needs a worn binder.
     */
    fun teamBadges(player: ServerPlayer): List<TrainerCardData> {
        val config = ModConfig.current.teamBadges
        if (!config.enabled) return emptyList()
        val team = TeamLookup.teamOf(player.uuid) ?: return emptyList()
        val worn = wornByTeam(player, team)
        val shared = worn.asSequence().filter { (mate, _) -> mate.uuid != player.uuid && (!config.sameDimension || mate.level() === player.level()) }
            .flatMap { it.second }
            // One per badge (the best, as in the binder), so copies can't add up.
            .groupBy { it.trainer }.values.map { same -> same.maxBy { c -> c.effects.sumOf { abs(it.value) } } }
            .sortedByDescending { c -> c.effects.sumOf { abs(it.value) } }
        return if (config.maxShared > 0) shared.take(config.maxShared) else shared
    }

    private val badgeCache = WeakHashMap<ServerPlayer, Pair<Pair<BinderKey?, Int>, List<TrainerCardData>>>()

    private class TeamBadges(val tick: Int, val members: Set<UUID>, val worn: List<Pair<ServerPlayer, List<TrainerCardData>>>)

    /** Each team's online members and the badges they wear, looked up at most once a second per team. */
    private val teamCache = HashMap<UUID, TeamBadges>()

    private fun wornByTeam(player: ServerPlayer, team: TeamRef): List<Pair<ServerPlayer, List<TrainerCardData>>> {
        val now = player.server.tickCount
        teamCache[team.id]?.let { if (now - it.tick in 0 until INTERVAL_TICKS && it.members == team.members) return it.worn }
        val worn = team.members.mapNotNull { player.server.playerList.getPlayer(it) }.map { it to badgesWorn(it) }.filter { it.second.isNotEmpty() }
        if (teamCache.size > MAX_TEAMS_CACHED) teamCache.clear()
        teamCache[team.id] = TeamBadges(now, team.members, worn)
        return worn
    }

    private const val MAX_TEAMS_CACHED = 256

    /** Forgets the team badge lookups (game tests change binders within one tick). */
    fun forgetTeams() = teamCache.clear()

    /**
     * The team badges [player] wears, as teammates get them: without curse effects (a badge's curse stays with its
     * wearer). Cached by the binder, as this runs for every teammate every second.
     */
    private fun badgesWorn(player: ServerPlayer): List<TrainerCardData> {
        val binder = wornBinder(player)
        val key = keyOf(binder) to SetService.version(player)
        badgeCache[player]?.let { (k, v) -> if (k == key) return v }
        val data = CardDataManager.data
        val worn = binder?.let(::trainerCards).orEmpty().filter { data.trainerCards[it.trainer]?.teamBadge == true }
        // A badge's set-gated effects follow its wearer's sets.
        val badges = SetService.gate(player, emptyList(), worn).second
            .map { badge -> badge.copy(effects = badge.effects.filter { data.effects[it.effect]?.curse != true }) }
        badgeCache[player] = key to badges
        return badges
    }

    fun update(player: ServerPlayer) {
        val data = CardDataManager.data
        val totals = currentTotals(player)
        val potionsOff = PlayerToggle.isOff(player, PlayerToggle.POTIONS)
        val old = states[player]
        if (old != null && !old.stale && old.totals == totals && old.potionsOff == potionsOff) {
            refreshMobEffects(player, old.mobEffects, old.curses)
            return
        }

        old?.modifiers?.forEach { (attribute, id) -> player.getAttribute(attribute)?.removeModifier(id) }
        // First check since login: a given-once effect of ours saved with the player that no longer applies is removed.
        val stale = if (old ==
            null
        ) {
            player.activeEffects.filter { givenOnce(it.effect) && it.isAmbient && !it.isVisible && it.isInfiniteDuration }
        } else {
            emptyList()
        }

        val modifiers = mutableListOf<Pair<Holder<Attribute>, ResourceLocation>>()
        val mobEffects = mutableMapOf<Holder<MobEffect>, Int>()
        val curses = mutableSetOf<Holder<MobEffect>>()
        for ((effectId, value) in totals) {
            val def = data.effects[effectId] ?: continue
            when (def.type) {
                EffectTypes.ATTRIBUTE -> {
                    val binding = runCatching { AttributeBinding.of(def) }.getOrNull() ?: continue
                    val instance = player.getAttribute(binding.attribute) ?: continue
                    val modifierId = ResourceLocation.fromNamespaceAndPath("cobbleboosters", "card/${effectId.namespace}/${effectId.path}")
                    instance.addOrUpdateTransientModifier(AttributeModifier(modifierId, value, binding.operation))
                    modifiers += binding.attribute to modifierId
                }
                EffectTypes.MOB_EFFECT -> {
                    // The switch is for the player's comfort; curses stay on.
                    if (potionsOff && !def.curse) continue
                    val effect = runCatching { EffectTypes.mobEffect(def) }.getOrNull() ?: continue
                    val level = Perks.level(value)
                    if (level >= 1) {
                        mobEffects.merge(effect, level - 1, ::maxOf)
                        if (def.curse) curses += effect
                    }
                }
            }
        }
        // Only potions that went away or changed level are removed: the rest stay as they are (a used-up Absorption
        // isn't refreshed by swapping some other card).
        old?.mobEffects?.forEach { (effect, amplifier) -> if (mobEffects[effect] != amplifier) removeOurEffect(player, effect, amplifier) }
        stale.forEach { if (mobEffects[it.effect] != it.amplifier) removeOurEffect(player, it.effect, it.amplifier) }
        refreshMobEffects(player, mobEffects, curses)
        if (player.health > player.maxHealth) player.health = player.maxHealth
        states[player] = State(totals, modifiers, mobEffects, potionsOff = potionsOff, curses = curses)
    }

    /**
     * Whether [instance] is one we applied: ambient, no particles, our level. Beacons and conduits are ambient too, but
     * show particles, so theirs are left alone.
     */
    private fun isOurs(instance: MobEffectInstance, amplifier: Int) = instance.isAmbient && !instance.isVisible && instance.amplifier == amplifier

    /** When each player was last given each of our potion effects, and effects waiting after being used up. */
    private class Applied(val at: MutableMap<Holder<MobEffect>, Int> = HashMap(), val waitUntil: MutableMap<Holder<MobEffect>, Int> = HashMap())

    /** By UUID, so logging out and back in doesn't skip a wait. */
    private val applied = HashMap<UUID, Applied>()

    /**
     * Effects that do their work when given (vanilla runs `onEffectStarted` on every re-apply, so re-applying Absorption
     * fills its hearts). These are given once, for good, and not refreshed; if they go away (the hearts are used up)
     * they wait [REAPPLY_AFTER_GONE] ticks.
     */
    private fun givenOnce(effect: Holder<MobEffect>) = effect == MobEffects.ABSORPTION

    /**
     * (Re)applies our potion effects unless the player has a stronger or longer one of their own. An effect of ours
     * that went away before it ran out (Absorption whose hearts were used up, a bucket of milk) waits
     * [REAPPLY_AFTER_GONE] ticks before it comes back, so it can't be a fresh shield every second.
     */
    private fun refreshMobEffects(player: ServerPlayer, effects: Map<Holder<MobEffect>, Int>, curses: Set<Holder<MobEffect>>) {
        val icons = ModConfig.current.potionEffects
        val now = player.server.tickCount
        val track = applied.getOrPut(player.uuid) { Applied() }
        for ((effect, amplifier) in effects) {
            val existing = player.getEffect(effect)
            val once = givenOnce(effect)
            if (existing == null) {
                if ((track.waitUntil[effect] ?: Int.MIN_VALUE) > now) continue
                val last = track.at[effect]
                if (last != null && (once || now - last < EFFECT_DURATION)) {
                    track.waitUntil[effect] = now + REAPPLY_AFTER_GONE
                    track.at.remove(effect)
                    continue
                }
            }
            val ours = existing == null || isOurs(existing, amplifier)
            if (existing != null && !ours) continue
            // A given-once effect saved with the player has no record yet: start one, so using it up starts the wait.
            if (existing != null && ours && once) track.at.putIfAbsent(effect, now)
            if (existing != null && (once || existing.duration > EFFECT_REFRESH_BELOW)) continue
            val duration = if (once) MobEffectInstance.INFINITE_DURATION else EFFECT_DURATION
            // The icon at the top of the screen: off by default (the binder lists what cards give).
            val icon = if (effect in curses) icons.showCurseIcons else icons.showIcons
            player.addEffect(MobEffectInstance(effect, duration, amplifier, true, false, icon))
            track.at[effect] = now
        }
    }

    private fun removeOurEffect(player: ServerPlayer, effect: Holder<MobEffect>, amplifier: Int) {
        // Removed by us, not used up: no wait before it can be given again, unless one is already running (switching
        // potions off and on doesn't skip it). Absorption is the exception: taking it off and on would be a fresh shield.
        val track = applied[player.uuid]
        track?.at?.remove(effect)
        val existing = player.getEffect(effect) ?: return
        if (isOurs(existing, amplifier) && (existing.isInfiniteDuration || existing.duration <= EFFECT_DURATION)) {
            player.removeEffect(effect)
            if (givenOnce(effect) && track != null) {
                track.waitUntil.merge(effect, player.server.tickCount + REAPPLY_AFTER_GONE, ::maxOf)
            }
        }
    }

    /** The binder in the player's Accessories `card_binder` slot, if any. */
    fun wornBinder(player: Player): ItemStack? {
        val container = AccessoriesCapability.get(player)?.containers?.get(SLOT) ?: return null
        val items = container.accessories
        return (0 until items.containerSize).map { items.getItem(it) }.firstOrNull { it.item is BinderItem }
    }

    /** This list less one occurrence of each of [picked]. */
    private fun <T> List<T>.withoutOne(picked: List<T>): List<T> {
        val rest = toMutableList()
        picked.forEach { rest.remove(it) }
        return rest
    }

    /** Pokémon cards in the binder's pockets (only as many pages as its tier has), with grade/foil/shiny applied. */
    fun cards(binder: ItemStack): List<CardData> {
        val items = BinderMenu.contents(binder)
        val tier = BinderTiers.of(binder)
        return (0 until tier.pockets).mapNotNull { CardStatus.effectiveCard(items[BinderMenu.POCKET_START + it]) }
    }

    /** Trainer cards in the binder's trainer slots (as many as its tier has). */
    fun trainerCards(binder: ItemStack): List<TrainerCardData> {
        val items = BinderMenu.contents(binder)
        val tier = BinderTiers.of(binder)
        return (0 until tier.trainerSlots).mapNotNull {
            CardStatus.effectiveCustom(items[BinderMenu.TRAINER_START + it], ModComponents.TRAINER_CARD)
        }
    }

    /** What a binder's counted cards carry: each perk's combined level, and each plain effect's values (one per card). */
    class Breakdown(val perks: Map<ResourceLocation, Int>, val effects: Map<ResourceLocation, List<Double>>)

    /** One card per species and one per trainer count (the best: highest rarity, then most effects / biggest values). */
    fun breakdown(
        cards: List<CardData>,
        data: CardDataSet,
        trainers: List<TrainerCardData> = emptyList(),
        perkConfig: ModConfig.Perks = ModConfig.current.perks,
    ): Breakdown {
        // Highest rarity, then most effects, then the strongest (values already carry grade, finish and form).
        val best = cards.groupBy { it.species }.values.map { same ->
            same.maxWith(
                compareBy<CardData>(
                    { data.raritiesById[it.rarity]?.order ?: -1 },
                    { it.effects.size },
                    { it.effects.filter { e -> !e.isPerk }.sumOf { e -> abs(e.value) } },
                ),
            )
        }
        val bestTrainers = trainers.groupBy { it.trainer }.values.map { same ->
            same.maxWith(
                compareBy<TrainerCardData>({
                    data.raritiesById[it.rarity]?.order ?: -1
                }, { it.effects.filter { e -> e.effect !in data.perks }.sumOf { e -> abs(e.value) } })
            )
        }
        // Curses on the other cards count too, so a better copy of the same Pokémon or trainer can't hide one.
        // (By position, not equality: two identical cards are two cards.)
        val otherCurses = (
            cards.withoutOne(best).flatMap { it.effects } + trainers.withoutOne(bestTrainers).flatMap { it.effects }
            ).filter { data.effects[it.effect]?.curse == true }
        val values = linkedMapOf<ResourceLocation, MutableList<Double>>()
        val perkLevels = linkedMapOf<ResourceLocation, MutableList<Int>>()
        for (effect in best.flatMap { it.effects } + bestTrainers.flatMap { it.effects } + otherCurses) {
            when (effect.effect) {
                in data.perks -> perkLevels.getOrPut(effect.effect) { mutableListOf() } += Perks.level(effect.value)
                in data.effects -> values.getOrPut(effect.effect) { mutableListOf() } += effect.value
            }
        }
        return Breakdown(Perks.combine(perkLevels, data, perkConfig), values)
    }

    /**
     * Each effect's total. Perks count as one more value of each effect they give (after the perk levels are combined),
     * so an effect's `max_cards`, `falloff` and `cap` apply to them too.
     */
    fun computeTotals(
        cards: List<CardData>,
        data: CardDataSet,
        defaults: ModConfig.Stacking,
        trainers: List<TrainerCardData> = emptyList(),
        perkConfig: ModConfig.Perks = ModConfig.current.perks,
    ): Map<ResourceLocation, Double> {
        val b = breakdown(cards, data, trainers, perkConfig)
        val values = linkedMapOf<ResourceLocation, MutableList<Double>>()
        b.effects.forEach { (id, list) -> values[id] = list.toMutableList() }
        for ((id, v) in Perks.expand(b.perks, data, perkConfig)) {
            if (id in data.effects) values.getOrPut(id) { mutableListOf() } += v
        }
        return stackAll(values, data, defaults)
    }

    /** Stacks each effect's values by its own (or the default) rules. */
    fun stackAll(values: Map<ResourceLocation, List<Double>>, data: CardDataSet, defaults: ModConfig.Stacking): Map<ResourceLocation, Double> =
        values.filterKeys { it in data.effects }.mapValues { (id, list) ->
            val def = data.effects.getValue(id)
            stack(list, def.maxCards ?: defaults.maxCards, def.falloff ?: defaults.falloff, def.cap)
        }

    /** Best values first; keep [maxCards] (0 = all); weight the n-th by falloff^n; then cap by absolute value. */
    fun stack(values: List<Double>, maxCards: Int, falloff: Double, cap: Double?): Double {
        val sorted = values.sortedByDescending { abs(it) }
        val counted = if (maxCards > 0) sorted.take(maxCards) else sorted
        val sum = counted.withIndex().sumOf { (i, v) -> v * falloff.pow(i) }
        return if (cap != null && abs(sum) > cap) cap * sign(sum) else sum
    }
}
