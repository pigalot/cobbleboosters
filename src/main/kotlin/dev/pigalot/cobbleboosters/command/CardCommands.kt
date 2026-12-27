package dev.pigalot.cobbleboosters.command

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType
import com.mojang.brigadier.suggestion.SuggestionProvider
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.BoosterDefinition
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.SpawnLure
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.set.SetRegistry
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands.argument
import net.minecraft.commands.Commands.literal
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.ResourceLocationArgument
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/**
 * `/cobbleboosters` admin and data-authoring commands (op level 2):
 * - `give <players> <species> [rarity]` — a freshly rolled card
 * - `random <players> [count]` — cards for random species
 * - `booster <players> <booster> [count]` — booster packs; `boosters` lists every booster and its size
 * - `trainer <players> <trainer_card>`, `item_card <players> <item_card>` — hand-made cards
 * - `effects [player]` — the player's active binder totals
 * - `pools <species>` — what a species can roll, per rarity (for editing data)
 * - `dust get|add|set` — a player's dust balance
 * - `meta <players> <meta_card>`, `addon <players> <addon>` — economy items
 *
 * Ids without a namespace are read as `cobbleboosters:` ids, species as `cobblemon:`.
 */
object CardCommands {
    private val UNKNOWN_SPECIES = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_species", it) }
    private val UNKNOWN_RARITY = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_rarity", it) }

    private val SPECIES_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(PokemonSpecies.implemented.map { it.resourceIdentifier }, builder)
    }
    private val UNKNOWN_TRAINER = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_trainer", it) }
    private val UNKNOWN_ITEM_CARD = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_item_card", it) }
    private val TRAINER_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.trainerCards.keys, builder)
    }
    private val ITEM_CARD_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.itemCards.keys, builder)
    }
    private val UNKNOWN_BOOSTER = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_booster", it) }
    private val BOOSTER_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.boosters.keys, builder)
    }
    private val SET_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.sets.keys, builder)
    }

    private val RARITY_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.rarities.map { it.id }, builder)
    }

    private val META_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.economy.metaCards.keys, builder)
    }
    private val ADDON_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.economy.addons.keys, builder)
    }
    private val UNKNOWN_SET = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_set", it) }
    private val NOT_IN_SET = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.not_in_set", it) }
    private val UNKNOWN_ECONOMY = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_economy", it) }

    private fun dustGet(ctx: CommandContext<CommandSourceStack>): Int {
        val p = EntityArgument.getPlayer(ctx, "target")
        val dust = EconomyService.wallet(p).dust
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.dust.get", p.displayName, dust) }, false)
        return dust.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun dustChange(ctx: CommandContext<CommandSourceStack>, set: Boolean): Int {
        val amount = IntegerArgumentType.getInteger(ctx, "amount")
        val players = EntityArgument.getPlayers(ctx, "targets")
        val economy = EconomyService
        for (p in players) {
            if (set) economy.wallet(p).dust = 0
            economy.addDust(p, amount.toLong())
            economy.sendWallet(p)
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.dust.changed", players.size) }, true)
        return players.size
    }

    /** The id argument [name]; an id without a namespace gets [namespace] (by default ours). */
    private fun idArgument(ctx: CommandContext<CommandSourceStack>, name: String, namespace: String = CobbleBoosters.MOD_ID): ResourceLocation {
        val raw = ResourceLocationArgument.getId(ctx, name)
        return if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath(namespace, raw.path) else raw
    }

    /** Gives every target the stack [make] returns (skipping a null) and reports "Gave [name] to N player(s)". */
    private fun giveEach(ctx: CommandContext<CommandSourceStack>, name: Component, make: () -> ItemStack?): Int {
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) make()?.let(player::giveOrDrop)
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.gave", name, targets.size) }, true)
        return targets.size
    }

    private fun giveMeta(ctx: CommandContext<CommandSourceStack>): Int {
        val id = idArgument(ctx, "meta_card")
        if (id !in CardDataManager.economy.metaCards) throw UNKNOWN_ECONOMY.create(id.toString())
        return giveEach(ctx, TrainerCardItem.name(id, CustomCardKind.META)) { TrainerCardItem.create(id, CustomCardKind.META) }
    }

    private fun giveAddon(ctx: CommandContext<CommandSourceStack>): Int {
        val id = idArgument(ctx, "addon")
        if (id !in CardDataManager.economy.addons) throw UNKNOWN_ECONOMY.create(id.toString())
        return giveEach(ctx, BinderAddonItem.name(id)) { BinderAddonItem.stack(id) }
    }

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        val root = literal("cobbleboosters").requires { it.hasPermission(2) }
        EditorCommands.register(root)
        dispatcher.register(
            root
                .then(
                    literal("give").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("species", ResourceLocationArgument.id()).suggests(SPECIES_SUGGESTIONS)
                                .executes { give(it, null) }
                                .then(
                                    argument("rarity", ResourceLocationArgument.id()).suggests(RARITY_SUGGESTIONS)
                                        .executes { give(it, rarity(it)) }
                                        .then(
                                            argument("set", ResourceLocationArgument.id()).suggests(SET_SUGGESTIONS)
                                                .executes { give(it, rarity(it), setArgument(it)) },
                                        ),
                                ),
                        ),
                    ),
                )
                .then(
                    literal("random").then(
                        argument("targets", EntityArgument.players())
                            .executes { random(it, 1) }
                            .then(
                                argument("count", IntegerArgumentType.integer(1, 64))
                                    .executes { random(it, IntegerArgumentType.getInteger(it, "count")) },
                            ),
                    ),
                )
                .then(
                    literal("effects")
                        .executes { effects(it, it.source.playerOrException) }
                        .then(argument("target", EntityArgument.player()).executes { effects(it, EntityArgument.getPlayer(it, "target")) }),
                )
                .then(
                    literal("booster").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("booster", ResourceLocationArgument.id()).suggests(BOOSTER_SUGGESTIONS)
                                .executes { giveBooster(it, 1) }
                                .then(
                                    argument("count", IntegerArgumentType.integer(1, 64))
                                        .executes { giveBooster(it, IntegerArgumentType.getInteger(it, "count")) },
                                ),
                        ),
                    ),
                )
                .then(literal("boosters").executes(::listBoosters))
                .then(
                    literal("item_card").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("item_card", ResourceLocationArgument.id()).suggests(ITEM_CARD_SUGGESTIONS).executes(::giveItemCard),
                        ),
                    ),
                )
                .then(
                    literal("trainer").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("trainer_card", ResourceLocationArgument.id()).suggests(TRAINER_SUGGESTIONS).executes(::giveTrainer),
                        ),
                    ),
                )
                .then(
                    literal("dust")
                        .then(literal("get").then(argument("target", EntityArgument.player()).executes(::dustGet)))
                        .then(
                            literal("add").then(
                                argument("targets", EntityArgument.players()).then(
                                    argument("amount", IntegerArgumentType.integer()).executes { dustChange(it, set = false) },
                                ),
                            ),
                        )
                        .then(
                            literal("set").then(
                                argument("targets", EntityArgument.players()).then(
                                    argument("amount", IntegerArgumentType.integer(0)).executes { dustChange(it, set = true) },
                                ),
                            ),
                        ),
                )
                .then(
                    literal("meta").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("meta_card", ResourceLocationArgument.id()).suggests(META_SUGGESTIONS).executes(::giveMeta),
                        ),
                    ),
                )
                .then(
                    literal("addon").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("addon", ResourceLocationArgument.id()).suggests(ADDON_SUGGESTIONS).executes(::giveAddon),
                        ),
                    ),
                )
                .then(
                    literal("sets")
                        .then(argument("target", EntityArgument.player()).executes(::listSets))
                        .then(
                            literal("reset").then(
                                argument("targets", EntityArgument.players())
                                    .executes { resetSets(it, null) }
                                    .then(
                                        argument("set", ResourceLocationArgument.id()).suggests(SET_SUGGESTIONS).executes {
                                            resetSets(it, idArgument(it, "set"))
                                        }
                                    ),
                            ),
                        )
                        .then(
                            literal("complete").then(
                                argument("targets", EntityArgument.players()).then(
                                    argument("set", ResourceLocationArgument.id()).suggests(SET_SUGGESTIONS).executes(::completeSets),
                                ),
                            ),
                        ),
                )
                .then(
                    literal("pools").then(
                        argument("species", ResourceLocationArgument.id()).suggests(SPECIES_SUGGESTIONS).executes(::pools),
                    ),
                ),
        )
    }

    private fun listSets(ctx: CommandContext<CommandSourceStack>): Int {
        val player = EntityArgument.getPlayer(ctx, "target")
        val sets = dev.pigalot.cobbleboosters.set.SetRegistry.sets.values.sortedWith(compareBy({ it.def.series ?: "" }, { it.id.toString() }))
        if (sets.isEmpty()) {
            ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.sets.none") }, false)
            return 0
        }
        val reached = dev.pigalot.cobbleboosters.set.SetService.reachedLevels(player).groupBy({ it.first }, { it.second })
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.sets.header", player.displayName) }, false)
        for (set in sets) {
            val count = dev.pigalot.cobbleboosters.set.SetService.fill(player, set).count
            val levels = set.def.levels.filter { it.id in reached[set.id].orEmpty() }
                .joinToString(", ") { dev.pigalot.cobbleboosters.set.SetService.levelName(set.def, it).string }
            ctx.source.sendSuccess(
                {
                    Component.literal("  ").append(dev.pigalot.cobbleboosters.set.SetService.setName(set.def))
                        .append(Component.literal(" (${set.def.mode.name.lowercase()}) $count/${set.size}${if (levels.isEmpty()) "" else ": $levels"}"))
                },
                false,
            )
        }
        // Progress kept for sets no longer in the data (their cards come back with `sets reset <player> <set>`).
        val store = dev.pigalot.cobbleboosters.set.SetStore.get(player.server).peek(player.uuid)
        val gone = store?.let { (it.pockets.filterValues { m -> m.values.any { s -> !s.isEmpty } }.keys + it.claimed.keys + it.owned.keys) }
            .orEmpty().filter { dev.pigalot.cobbleboosters.set.SetRegistry.get(it) == null }.distinct()
        for (id in gone) {
            val cards = store?.pockets?.get(id)?.values?.count { !it.isEmpty } ?: 0
            ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.sets.gone", id.toString(), cards) }, false)
        }
        return sets.size
    }

    private fun completeSets(ctx: CommandContext<CommandSourceStack>): Int {
        val id = idArgument(ctx, "set")
        val set = SetRegistry.get(id) ?: throw UNKNOWN_SET.create(id.toString())
        val targets = EntityArgument.getPlayers(ctx, "targets")
        var filled = 0
        val skipped = sortedSetOf<Int>()
        for (player in targets) {
            val r = dev.pigalot.cobbleboosters.set.SetService.complete(player, set)
            filled += r.filled
            skipped += r.skipped
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.sets.complete", id.toString(), targets.size, filled) }, true)
        if (skipped.isNotEmpty()) {
            // Slot numbers as players see them (from 1).
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.sets.complete_skipped", skipped.joinToString(", ") { "${it + 1}" }))
        }
        return targets.size
    }

    private fun resetSets(ctx: CommandContext<CommandSourceStack>, set: ResourceLocation?): Int {
        val targets = EntityArgument.getPlayers(ctx, "targets")
        var cards = 0
        for (player in targets) cards += dev.pigalot.cobbleboosters.set.SetService.reset(player, set)
        val what = set?.toString() ?: "all sets"
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.sets.reset", what, targets.size, cards) }, true)
        return targets.size
    }

    private fun species(ctx: CommandContext<CommandSourceStack>): Species {
        val id = idArgument(ctx, "species", namespace = "cobblemon")
        return PokemonSpecies.getByIdentifier(id) ?: throw UNKNOWN_SPECIES.create(id.toString())
    }

    private fun rarity(ctx: CommandContext<CommandSourceStack>): Rarity {
        val id = idArgument(ctx, "rarity")
        return CardDataManager.data.raritiesById[id] ?: throw UNKNOWN_RARITY.create(id.toString())
    }

    private fun setArgument(ctx: CommandContext<CommandSourceStack>): ResourceLocation {
        val id = idArgument(ctx, "set")
        if (id !in CardDataManager.data.sets) throw UNKNOWN_SET.create(id.toString())
        return id
    }

    private fun give(ctx: CommandContext<CommandSourceStack>, rarity: Rarity?, set: ResourceLocation? = null): Int {
        val species = species(ctx)
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) {
            if (set != null && SetRegistry.get(set)?.slots?.none { it.species == species.resourceIdentifier } != false) {
                throw NOT_IN_SET.create(set.toString())
            }
            val card = PokemonCardItem.create(species, rarity = rarity, set = set) ?: return noData(ctx)
            player.giveOrDrop(card)
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.give", species.translatedName, targets.size) }, true)
        return targets.size
    }

    private fun random(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) {
            repeat(count) {
                val card = PokemonCardItem.create(PokemonSpecies.random()) ?: return noData(ctx)
                player.giveOrDrop(card)
            }
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.random", count, targets.size) }, true)
        return count * targets.size
    }

    private fun effects(ctx: CommandContext<CommandSourceStack>, player: ServerPlayer): Int {
        ActiveCardEffects.update(player)
        val totals = ActiveCardEffects.totals(player)
        if (totals.isEmpty()) {
            ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.effects.none", player.displayName) }, false)
            return 0
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.effects.header", player.displayName) }, false)
        for ((id, value) in totals) {
            ctx.source.sendSuccess({ Component.literal("  ").append(CardDisplayRegistry.effectLine(id, value)) }, false)
        }
        val lured = SpawnLure.activeCount(player)
        if (lured > 0) {
            ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.effects.lured", lured, ModConfig.current.spawnLure.maxActive) }, false)
        }
        return totals.size
    }

    private fun pools(ctx: CommandContext<CommandSourceStack>): Int {
        val species = species(ctx)
        val info = PokemonCardItem.speciesInfo(species)
        val roller = CardDataManager.roller
        val src = ctx.source
        src.sendSuccess({ Component.literal("${info.id} types=${info.types} labels=${info.labels} egg_groups=${info.eggGroups}") }, false)
        val pools = CardDataManager.data.pools.filter { it.selector.test(info) }.map { it.id }
        src.sendSuccess({ Component.literal("Matching pools: $pools") }, false)
        for (rarity in roller.allowedRarities(info)) {
            val options = roller.candidates(info, rarity.id).joinToString { (e, r) ->
                "${e.effect.path} ${fmt(r.start)}..${fmt(r.endInclusive)} (w${e.weight})"
            }
            src.sendSuccess({
                CardDisplayRegistry.rarityName(rarity.id).withStyle { it.withColor(rarity.color) }
                    .append(Component.literal(" x${rarity.effectRolls}: ${options.ifEmpty { "-" }}"))
            }, false)
        }
        return 1
    }

    private fun booster(ctx: CommandContext<CommandSourceStack>): BoosterDefinition {
        val id = idArgument(ctx, "booster")
        return CardDataManager.data.boosters[id] ?: throw UNKNOWN_BOOSTER.create(id.toString())
    }

    private fun giveBooster(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val booster = booster(ctx)
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) player.giveOrDrop(BoosterPackItem.stack(booster.id, count))
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.booster", count, BoosterPackItem.name(booster.id), targets.size) }, true)
        return targets.size
    }

    private fun giveTrainer(ctx: CommandContext<CommandSourceStack>): Int {
        val id = idArgument(ctx, "trainer_card")
        if (id !in CardDataManager.data.trainerCards) throw UNKNOWN_TRAINER.create(id.toString())
        return giveEach(ctx, TrainerCardItem.name(id)) { TrainerCardItem.create(id) }
    }

    private fun giveItemCard(ctx: CommandContext<CommandSourceStack>): Int {
        val id = idArgument(ctx, "item_card")
        if (id !in CardDataManager.data.itemCards) throw UNKNOWN_ITEM_CARD.create(id.toString())
        return giveEach(ctx, TrainerCardItem.name(id, CustomCardKind.ITEM)) { TrainerCardItem.create(id, CustomCardKind.ITEM) }
    }

    private fun listBoosters(ctx: CommandContext<CommandSourceStack>): Int {
        val opener = BoosterOpener(CardDataManager.data)
        val boosters = CardDataManager.data.boosters.values.sortedBy { it.id.toString() }
        for (b in boosters) {
            val species = opener.pool(b, SpeciesCatalog.all).size
            ctx.source.sendSuccess({ Component.literal("${b.id}: ${b.cardCount} cards from $species species") }, false)
        }
        return boosters.size
    }

    private fun fmt(v: Double) = "%.3f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.')

    private fun noData(ctx: CommandContext<CommandSourceStack>): Int {
        ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.no_data"))
        return 0
    }
}
