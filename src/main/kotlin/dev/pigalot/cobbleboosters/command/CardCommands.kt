package dev.pigalot.cobbleboosters.command

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType
import com.mojang.brigadier.suggestion.SuggestionProvider
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.data.BoosterDefinition
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.SpawnLure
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
 * - `effects [player]` — the player's active binder totals
 * - `pools <species>` — what a species can roll, per rarity (for editing data)
 * - `dust get|add|set` — a player's dust balance
 * - `meta <players> <meta_card>`, `addon <players> <addon>` — economy items
 */
object CardCommands {
    private val UNKNOWN_SPECIES = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_species", it) }
    private val UNKNOWN_RARITY = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_rarity", it) }

    private val SPECIES_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(PokemonSpecies.implemented.map { it.resourceIdentifier }, builder)
    }
    private val UNKNOWN_TRAINER = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_trainer", it) }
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
    private val RARITY_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.data.rarities.map { it.id }, builder)
    }

    private val META_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.economy.metaCards.keys, builder)
    }
    private val ADDON_SUGGESTIONS = SuggestionProvider<CommandSourceStack> { _, builder ->
        SharedSuggestionProvider.suggestResource(CardDataManager.economy.addons.keys, builder)
    }
    private val UNKNOWN_ECONOMY = DynamicCommandExceptionType { Component.translatable("commands.cobbleboosters.unknown_economy", it) }

    private fun dustGet(ctx: CommandContext<CommandSourceStack>): Int {
        val p = EntityArgument.getPlayer(ctx, "target")
        val dust = dev.pigalot.cobbleboosters.economy.EconomyService.wallet(p).dust
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.dust.get", p.displayName, dust) }, false)
        return dust.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private fun dustChange(ctx: CommandContext<CommandSourceStack>, set: Boolean): Int {
        val amount = IntegerArgumentType.getInteger(ctx, "amount")
        val players = EntityArgument.getPlayers(ctx, "targets")
        val economy = dev.pigalot.cobbleboosters.economy.EconomyService
        for (p in players) {
            if (set) economy.wallet(p).dust = 0
            economy.addDust(p, amount.toLong())
            economy.sendWallet(p)
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.dust.changed", players.size) }, true)
        return players.size
    }

    private fun giveMeta(ctx: CommandContext<CommandSourceStack>): Int {
        val raw = ResourceLocationArgument.getId(ctx, "meta_card")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        if (id !in CardDataManager.economy.metaCards) throw UNKNOWN_ECONOMY.create(id.toString())
        val players = EntityArgument.getPlayers(ctx, "targets")
        for (p in players) {
            val stack = TrainerCardItem.create(id, dev.pigalot.cobbleboosters.card.CustomCardKind.META) ?: continue
            if (!p.inventory.add(stack)) p.drop(stack, false)
        }
        return players.size
    }

    private fun giveAddon(ctx: CommandContext<CommandSourceStack>): Int {
        val raw = ResourceLocationArgument.getId(ctx, "addon")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        if (id !in CardDataManager.economy.addons) throw UNKNOWN_ECONOMY.create(id.toString())
        val players = EntityArgument.getPlayers(ctx, "targets")
        for (p in players) {
            val stack = dev.pigalot.cobbleboosters.economy.BinderAddonItem.stack(id)
            if (!p.inventory.add(stack)) p.drop(stack, false)
        }
        return players.size
    }

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        dispatcher.register(
            literal("cobbleboosters").requires { it.hasPermission(2) }
                .then(
                    literal("give").then(
                        argument("targets", EntityArgument.players()).then(
                            argument("species", ResourceLocationArgument.id()).suggests(SPECIES_SUGGESTIONS)
                                .executes { give(it, null) }
                                .then(
                                    argument("rarity", ResourceLocationArgument.id()).suggests(RARITY_SUGGESTIONS)
                                        .executes { give(it, rarity(it)) },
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
                    literal("pools").then(
                        argument("species", ResourceLocationArgument.id()).suggests(SPECIES_SUGGESTIONS).executes(::pools),
                    ),
                ),
        )
    }

    private fun species(ctx: CommandContext<CommandSourceStack>): Species {
        val raw = ResourceLocationArgument.getId(ctx, "species")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobblemon", raw.path) else raw
        return PokemonSpecies.getByIdentifier(id) ?: throw UNKNOWN_SPECIES.create(id.toString())
    }

    private fun rarity(ctx: CommandContext<CommandSourceStack>): Rarity {
        val raw = ResourceLocationArgument.getId(ctx, "rarity")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        return CardDataManager.data.raritiesById[id] ?: throw UNKNOWN_RARITY.create(id.toString())
    }

    private fun give(ctx: CommandContext<CommandSourceStack>, rarity: Rarity?): Int {
        val species = species(ctx)
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) {
            val card = PokemonCardItem.create(species, rarity = rarity) ?: return noData(ctx)
            giveTo(player, card)
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.give", species.translatedName, targets.size) }, true)
        return targets.size
    }

    private fun random(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) {
            repeat(count) {
                val card = PokemonCardItem.create(PokemonSpecies.random()) ?: return noData(ctx)
                giveTo(player, card)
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
        val raw = ResourceLocationArgument.getId(ctx, "booster")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        return CardDataManager.data.boosters[id] ?: throw UNKNOWN_BOOSTER.create(id.toString())
    }

    private fun giveBooster(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val booster = booster(ctx)
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) giveTo(player, BoosterPackItem.stack(booster.id, count))
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.booster", count, BoosterPackItem.name(booster.id), targets.size) }, true)
        return targets.size
    }

    private fun giveTrainer(ctx: CommandContext<CommandSourceStack>): Int {
        val raw = ResourceLocationArgument.getId(ctx, "trainer_card")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        if (id !in CardDataManager.data.trainerCards) throw UNKNOWN_TRAINER.create(id.toString())
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) TrainerCardItem.create(id)?.let { giveTo(player, it) }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.trainer", TrainerCardItem.name(id), targets.size) }, true)
        return targets.size
    }

    private fun giveItemCard(ctx: CommandContext<CommandSourceStack>): Int {
        val raw = ResourceLocationArgument.getId(ctx, "item_card")
        val id = if (raw.namespace == ResourceLocation.DEFAULT_NAMESPACE) ResourceLocation.fromNamespaceAndPath("cobbleboosters", raw.path) else raw
        if (id !in CardDataManager.data.itemCards) throw UNKNOWN_TRAINER.create(id.toString())
        val kind = dev.pigalot.cobbleboosters.card.CustomCardKind.ITEM
        val targets = EntityArgument.getPlayers(ctx, "targets")
        for (player in targets) TrainerCardItem.create(id, kind)?.let { giveTo(player, it) }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.trainer", TrainerCardItem.name(id, kind), targets.size) }, true)
        return targets.size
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

    private fun giveTo(player: ServerPlayer, stack: ItemStack) {
        if (!player.inventory.add(stack)) player.drop(stack, false)
    }

    private fun noData(ctx: CommandContext<CommandSourceStack>): Int {
        ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.no_data"))
        return 0
    }
}
