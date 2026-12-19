package dev.pigalot.cobbleboosters.packtest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands.argument
import net.minecraft.commands.Commands.literal
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import kotlin.random.Random

/**
 * Test-only tools for the pack test server (pack-test/server). Never part of the CobbleBoosters jar.
 *
 * This class only uses Cobblemon and vanilla, so the tools also load on a server without CobbleBoosters (for
 * comparison runs). Everything that needs CobbleBoosters is in [BinderTools], which is only touched when it is installed.
 *
 * Always available:
 * - `/cbtest party <players>`: a party of six level-50 Pokémon. The species depend only on the player's name, so the
 *   same players get the same Pokémon in every run, with or without CobbleBoosters.
 * - `/cbtest sendout <players>`: send out each player's party lead.
 * - `/cbtest partyteam <owner> <members>`: an FTB Teams party owned by `owner` that `members` join (needs FTB Teams).
 *
 * Need CobbleBoosters:
 * - `/cbtest kit <players>`: `party` plus a Netherite binder with every slot filled, worn.
 * - `/cbtest churn on|off`: every second, swap every kitted player's binder contents (worst case for caching).
 * - `/cbtest strip <players>`: take the binder off.
 * - `/cbtest collection <players> <count>`: fill each player's personal collection.
 * - `/cbtest handbinder <players>`: a binder with Collection Link in hotbar slot 1 (for scripted clients).
 * - `/cbtest teamfill <player> <count>`, `/cbtest teaminfo <player>`: team collection setup and server-side state.
 * - `/cbtest teamstate <team id>`: a team section's state by id (works after its members have left).
 * - `/cbtest status`: kitted players and churn.
 */
object PackTestTools : ModInitializer {
    val hasMod: Boolean = FabricLoader.getInstance().isModLoaded("cobbleboosters")
    var churn = false

    override fun onInitialize() {
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
            fun players(name: String, done: String, action: (ServerPlayer) -> Unit) =
                literal(name).then(
                    argument("targets", EntityArgument.players()).executes { ctx ->
                        forEach(ctx.source, EntityArgument.getPlayers(ctx, "targets"), done, action)
                    },
                )

            fun needsMod(ctx: CommandContext<CommandSourceStack>): Boolean {
                if (!hasMod) ctx.source.sendFailure(Component.literal("cbtest: needs CobbleBoosters"))
                return hasMod
            }

            dispatcher.register(
                literal("cbtest").requires { it.hasPermission(2) }
                    .then(players("party", "gave a party to", ::party))
                    .then(players("sendout", "sent out", ::sendOut))
                    .then(
                        players("kit", "kitted") {
                            party(it)
                            if (hasMod) BinderTools.kit(it)
                        },
                    )
                    .then(players("strip", "stripped") { if (hasMod) BinderTools.strip(it) })
                    .then(
                        literal("potions").then(
                            argument("target", EntityArgument.player()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                val player = EntityArgument.getPlayer(ctx, "target")
                                val ids = BinderTools.wearPotions(player)
                                val missing = ids.filter { id ->
                                    val holder = BuiltInRegistries.MOB_EFFECT.getHolder(
                                        ResourceLocation.parse(id)
                                    )
                                    holder.isEmpty || player.getEffect(holder.get())?.amplifier != 0
                                }
                                ctx.source.sendSuccess({
                                    Component.literal("cbtest potions: ${ids.size - missing.size} of ${ids.size} applied; missing: $missing")
                                }, false)
                                ids.size - missing.size
                            },
                        ),
                    )
                    .then(
                        literal("partyteam").then(
                            argument("owner", EntityArgument.player()).then(
                                argument("members", EntityArgument.players()).executes { ctx ->
                                    if (!FabricLoader.getInstance().isModLoaded("ftbteams")) {
                                        ctx.source.sendFailure(Component.literal("cbtest: needs FTB Teams"))
                                        return@executes 0
                                    }
                                    val owner = EntityArgument.getPlayer(ctx, "owner")
                                    val members = EntityArgument.getPlayers(ctx, "members")
                                    val name = FtbTools.partyTeam(owner, members)
                                    ctx.source.sendSuccess({ Component.literal("cbtest: party $name with ${members.size} players") }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(players("handbinder", "gave a binder to") { if (hasMod) BinderTools.handBinder(it) })
                    .then(players("badges", "gave team badges to") { if (hasMod) BinderTools.badges(it) })
                    .then(
                        literal("boosterroll").then(
                            argument("booster", net.minecraft.commands.arguments.ResourceLocationArgument.id()).then(
                                argument("count", IntegerArgumentType.integer(1, 10000)).executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val text = ShowcaseTools.boosterRoll(
                                        net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "booster"),
                                        IntegerArgumentType.getInteger(ctx, "count"),
                                    )
                                    ctx.source.sendSuccess({ Component.literal(text) }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("forms").executes { ctx ->
                            if (!needsMod(ctx)) return@executes 0
                            ctx.source.sendSuccess({ Component.literal(ShowcaseTools.forms()) }, false)
                            1
                        },
                    )
                    .then(
                        literal("wear").then(
                            argument("target", EntityArgument.player()).then(
                                argument("card", net.minecraft.commands.arguments.ResourceLocationArgument.id()).executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val id = net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx, "card")
                                    val text = ShowcaseTools.wear(EntityArgument.getPlayer(ctx, "target"), id.takeIf { it.path != "nothing" })
                                    ctx.source.sendSuccess({ Component.literal(text) }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("dynamax").then(
                            argument("target", EntityArgument.player()).then(
                                literal("start").then(
                                    argument("card", com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes { ctx ->
                                        if (!needsMod(ctx)) return@executes 0
                                        val p = EntityArgument.getPlayer(ctx, "target")
                                        val text = ShowcaseTools.dynamaxStart(p, com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx, "card"))
                                        ctx.source.sendSuccess({ Component.literal(text) }, false)
                                        1
                                    },
                                ),
                            ).then(
                                literal("check").executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val text = ShowcaseTools.dynamaxCheck(EntityArgument.getPlayer(ctx, "target"))
                                    ctx.source.sendSuccess({ Component.literal(text) }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("powerspot").then(
                            argument("target", EntityArgument.player()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                val text = ShowcaseTools.powerSpot(EntityArgument.getPlayer(ctx, "target"))
                                ctx.source.sendSuccess({ Component.literal(text) }, false)
                                1
                            },
                        ),
                    )
                    .then(
                        literal("showcase").then(
                            argument("target", EntityArgument.player()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                val text = ShowcaseTools.showcase(EntityArgument.getPlayer(ctx, "target"))
                                ctx.source.sendSuccess({ Component.literal(text) }, false)
                                1
                            },
                        ),
                    )
                    .then(
                        literal("legacyfill").then(
                            argument("target", EntityArgument.player()).then(
                                argument("pos", BlockPosArgument.blockPos()).executes { ctx ->
                                    val p = EntityArgument.getPlayer(ctx, "target")
                                    val pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos")
                                    val text = LegacyTools.fill(p, pos)
                                    ctx.source.sendSuccess({ Component.literal(text) }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("legacyreport").then(
                            argument("target", EntityArgument.player()).then(
                                argument("pos", BlockPosArgument.blockPos()).executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val p = EntityArgument.getPlayer(ctx, "target")
                                    val pos = BlockPosArgument.getLoadedBlockPos(ctx, "pos")
                                    ctx.source.sendSuccess({ Component.literal(LegacyTools.report(p, pos)) }, false)
                                    1
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("collection").then(
                            argument("targets", EntityArgument.players()).then(
                                argument("count", IntegerArgumentType.integer(1, 2000)).executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val n = IntegerArgumentType.getInteger(ctx, "count")
                                    forEach(ctx.source, EntityArgument.getPlayers(ctx, "targets"), "filled") { BinderTools.fillCollection(it, n) }
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("teamfill").then(
                            argument("target", EntityArgument.player()).then(
                                argument("count", IntegerArgumentType.integer(1, 2000)).executes { ctx ->
                                    if (!needsMod(ctx)) return@executes 0
                                    val p = EntityArgument.getPlayer(ctx, "target")
                                    val stored = BinderTools.teamFill(p, IntegerArgumentType.getInteger(ctx, "count"))
                                    ctx.source.sendSuccess({ Component.literal("cbtest: stored $stored cards in ${p.scoreboardName}'s team section") }, false)
                                    stored
                                },
                            ),
                        ),
                    )
                    .then(
                        literal("teaminfo").then(
                            argument("target", EntityArgument.player()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                val text = BinderTools.teamInfo(EntityArgument.getPlayer(ctx, "target"))
                                ctx.source.sendSuccess({ Component.literal(text) }, false)
                                1
                            },
                        ),
                    )
                    .then(
                        literal("teamstate").then(
                            argument("team", StringArgumentType.word()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                val id = UUID.fromString(StringArgumentType.getString(ctx, "team"))
                                ctx.source.sendSuccess({ Component.literal(BinderTools.teamState(ctx.source.server, id)) }, false)
                                1
                            },
                        ),
                    )
                    .then(
                        literal("churn").then(
                            argument("state", StringArgumentType.word()).executes { ctx ->
                                if (!needsMod(ctx)) return@executes 0
                                churn = StringArgumentType.getString(ctx, "state") == "on"
                                ctx.source.sendSuccess({ Component.literal("cbtest: churn ${if (churn) "on" else "off"}") }, false)
                                1
                            },
                        ),
                    )
                    .then(
                        literal("status").executes { ctx ->
                            val kitted = if (hasMod) BinderTools.kittedOnline(ctx.source.server) else 0
                            ctx.source.sendSuccess(
                                {
                                    Component.literal(
                                        "cbtest: CobbleBoosters ${if (hasMod) "installed" else "not installed"}, $kitted kitted players online, churn ${if (churn) "on" else "off"}"
                                    )
                                },
                                false,
                            )
                            kitted
                        },
                    ),
            )
        }

        ServerTickEvents.END_SERVER_TICK.register { server ->
            if (!hasMod || !churn || server.tickCount % 20 != 0) return@register
            BinderTools.churn(server, (server.tickCount / 20) % 2 == 0)
        }
    }

    private fun forEach(source: CommandSourceStack, players: Collection<ServerPlayer>, done: String, action: (ServerPlayer) -> Unit): Int {
        var ok = 0
        for (p in players) {
            try {
                action(p)
                ok++
            } catch (e: Exception) {
                source.sendFailure(Component.literal("cbtest: ${p.scoreboardName}: ${e.message}"))
            }
        }
        source.sendSuccess({ Component.literal("cbtest: $done $ok of ${players.size} players") }, false)
        return ok
    }

    /** Six level-50 Pokémon, chosen from the player's name so every run gives the same player the same party. */
    fun party(player: ServerPlayer) {
        val party = Cobblemon.storage.getParty(player)
        party.clearParty()
        val all = PokemonSpecies.implemented.sortedBy { it.resourceIdentifier.toString() }
        all.shuffled(Random(player.scoreboardName.hashCode())).take(6).forEachIndexed { i, s ->
            party.set(i, PokemonProperties.parse("${s.resourceIdentifier} level=50").create())
        }
    }

    fun sendOut(player: ServerPlayer) {
        val lead = Cobblemon.storage.getParty(player).get(0) ?: throw IllegalStateException("empty party")
        if (lead.entity == null) lead.sendOut(player.serverLevel(), player.position().add(1.5, 0.0, 1.5), null)
    }
}
