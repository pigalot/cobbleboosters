package dev.pigalot.cobbleboosters.command

import com.google.gson.JsonParser
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.builder.RequiredArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionProvider
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.editor.AdminTools
import dev.pigalot.cobbleboosters.editor.CardWalker
import dev.pigalot.cobbleboosters.editor.EditorLayer
import dev.pigalot.cobbleboosters.editor.EditorService
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands.argument
import net.minecraft.commands.Commands.literal
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.ResourceLocationArgument
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * `/cobbleboosters editor ...`: the data editor's actions as commands (the editor screen uses the same service), and
 * the admin tools `find`, `cards refresh`, `test_booster` and `reroll`.
 */
object EditorCommands {
    private val FOLDERS = SuggestionProvider<CommandSourceStack> { _, b -> SharedSuggestionProvider.suggest(CardDataManager.FOLDERS, b) }
    private val IDS = SuggestionProvider<CommandSourceStack> { ctx, b ->
        val folder = try {
            StringArgumentType.getString(ctx, "folder")
        } catch (e: Exception) {
            ""
        }
        SharedSuggestionProvider.suggestResource(EditorService.ids(folder), b)
    }
    private val EFFECTS = SuggestionProvider<CommandSourceStack> { _, b -> SharedSuggestionProvider.suggestResource(CardDataManager.data.effects.keys, b) }
    private val BOOSTERS = SuggestionProvider<CommandSourceStack> { _, b -> SharedSuggestionProvider.suggestResource(CardDataManager.data.boosters.keys, b) }
    private val TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    /** Adds the subcommands to `/cobbleboosters` ([root]). */
    fun register(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(
            literal("editor").requires(EditorService::allowed)
                .executes { ctx ->
                    dev.pigalot.cobbleboosters.editor.EditorNet.open(ctx.source.playerOrException)
                    1
                }
                .then(
                    literal("list").then(
                        argument("folder", StringArgumentType.word()).suggests(FOLDERS).executes { list(it, "") }
                            .then(argument("filter", StringArgumentType.greedyString()).executes { list(it, StringArgumentType.getString(it, "filter")) }),
                    ),
                )
                .then(literal("get").then(folderId { it.executes(::get) }))
                .then(literal("set").then(folderId { it.then(argument("json", StringArgumentType.greedyString()).executes(::set)) }))
                .then(literal("disable").then(folderId { it.executes { ctx -> disable(ctx, true) } }))
                .then(literal("enable").then(folderId { it.executes { ctx -> disable(ctx, false) } }))
                .then(
                    literal("clear")
                        .then(literal("all").executes { report(it, EditorService.clearAll(it.source.textName)) })
                        .then(folderId { it.executes { ctx -> report(ctx, EditorService.save(ctx.source.textName, "clear", folder(ctx), id(ctx), null)) } }),
                )
                .then(
                    literal("history").executes { history(it, 10) }
                        .then(argument("count", IntegerArgumentType.integer(1, 200)).executes { history(it, IntegerArgumentType.getInteger(it, "count")) }),
                )
                .then(
                    literal("undo").executes { undo(it, null, false) }
                        .then(
                            argument("save", StringArgumentType.word()).executes { undo(it, StringArgumentType.getString(it, "save"), false) }
                                .then(literal("force").executes { undo(it, StringArgumentType.getString(it, "save"), true) }),
                        ),
                )
                .then(literal("export").executes { export(it, false) }.then(literal("folder").executes { export(it, true) }))
                .then(
                    literal("retire").then(
                        argument("kind", StringArgumentType.word()).suggests { _, b -> SharedSuggestionProvider.suggest(RETIRE.keys, b) }.then(
                            argument("old", ResourceLocationArgument.id())
                                .then(literal("none").executes { retire(it, false) }.then(literal("confirm").executes { retire(it, true) }))
                                .then(
                                    argument("replacement", ResourceLocationArgument.id()).executes { retire(it, false) }
                                        .then(literal("confirm").executes { retire(it, true) }),
                                ),
                        ),
                    ),
                ),
        )
        root.then(
            literal("find").requires(EditorService::allowed)
                .then(literal("effect").then(argument("id", ResourceLocationArgument.id()).suggests(EFFECTS).executes { find(it, AdminTools.FindBy.EFFECT) }))
                .then(literal("card").then(argument("id", ResourceLocationArgument.id()).executes { find(it, AdminTools.FindBy.CARD) }))
                .then(literal("set").then(argument("id", ResourceLocationArgument.id()).executes { find(it, AdminTools.FindBy.SET) })),
        )
        root.then(
            literal("cards").requires(EditorService::allowed).then(
                literal("refresh").executes { ctx ->
                    val n = CardWalker.refresh(ctx.source.server)
                    ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.cards.refresh", n) }, true)
                    n
                },
            ),
        )
        root.then(
            literal("test_booster").requires(EditorService::allowed).then(
                argument("booster", ResourceLocationArgument.id()).suggests(BOOSTERS).executes { testBooster(it, 100) }
                    .then(argument("count", IntegerArgumentType.integer(1, 10000)).executes { testBooster(it, IntegerArgumentType.getInteger(it, "count")) }),
            ),
        )
        root.then(
            literal("reroll").requires(EditorService::allowed)
                .then(
                    literal("held").executes { warnReroll(it) }
                        .then(literal("confirm").executes(::rerollHeld)),
                )
                .then(
                    literal("effect").then(
                        argument("id", ResourceLocationArgument.id()).suggests(EFFECTS).executes { warnReroll(it) }
                            .then(literal("confirm").executes(::rerollEffect)),
                    ),
                ),
        )
    }

    /** `<folder> <id>`, with [leaf] adding what follows the id. */
    private fun folderId(
        leaf: (RequiredArgumentBuilder<CommandSourceStack, ResourceLocation>) -> RequiredArgumentBuilder<CommandSourceStack, ResourceLocation>,
    ) = argument("folder", StringArgumentType.word()).suggests(FOLDERS).then(leaf(argument("id", ResourceLocationArgument.id()).suggests(IDS)))

    private fun folder(ctx: CommandContext<CommandSourceStack>) = StringArgumentType.getString(ctx, "folder")

    private fun id(ctx: CommandContext<CommandSourceStack>): ResourceLocation = ResourceLocationArgument.getId(ctx, "id")

    private fun msg(ctx: CommandContext<CommandSourceStack>, text: String, broadcast: Boolean = false) =
        ctx.source.sendSuccess({ Component.literal(text) }, broadcast)

    private fun report(ctx: CommandContext<CommandSourceStack>, result: EditorService.Result): Int = when (result) {
        is EditorService.Result.Ok -> {
            ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.editor.saved", result.changedCards) }, true)
            1
        }
        is EditorService.Result.Refused -> {
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.editor.refused"))
            result.reasons.take(8).forEach { ctx.source.sendFailure(Component.literal("  $it")) }
            0
        }
    }

    private fun list(ctx: CommandContext<CommandSourceStack>, filter: String): Int {
        val folder = folder(ctx)
        val ids = EditorService.ids(folder).filter { filter.isEmpty() || filter in it.toString() }
        msg(ctx, "$folder: ${ids.size}")
        ids.take(50).forEach { id ->
            val tag = when {
                EditorLayer.get(folder, id) == null -> ""
                EditorService.datapack(folder, id) == null -> " [editor]"
                else -> " [edited]"
            }
            val off = if (EditorService.current(folder, id)?.asJsonObjectOrNull()?.get("disabled")?.asBoolean == true) " [off]" else ""
            msg(ctx, "  $id$tag$off")
        }
        if (ids.size > 50) msg(ctx, "  ... ${ids.size - 50} more; add a filter")
        return ids.size
    }

    private fun com.google.gson.JsonElement.asJsonObjectOrNull() = if (isJsonObject) asJsonObject else null

    private fun get(ctx: CommandContext<CommandSourceStack>): Int {
        val json = EditorService.current(folder(ctx), id(ctx))
        if (json == null) {
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.editor.no_entry", "${folder(ctx)} ${id(ctx)}"))
            return 0
        }
        msg(ctx, "${folder(ctx)} ${id(ctx)} (fingerprint ${EditorService.fingerprint(json)})")
        msg(ctx, json.toString())
        return 1
    }

    private fun set(ctx: CommandContext<CommandSourceStack>): Int {
        val json = try {
            JsonParser.parseString(StringArgumentType.getString(ctx, "json"))
        } catch (e: Exception) {
            ctx.source.sendFailure(Component.literal("Bad JSON: ${e.message}"))
            return 0
        }
        return report(ctx, EditorService.save(ctx.source.textName, "save", folder(ctx), id(ctx), json))
    }

    private fun disable(ctx: CommandContext<CommandSourceStack>, off: Boolean) =
        report(ctx, EditorService.setDisabled(ctx.source.textName, folder(ctx), id(ctx), off))

    private fun history(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val list = EditorService.history().takeLast(count)
        if (list.isEmpty()) msg(ctx, "No editor changes yet")
        for (c in list) {
            val undid = c.undoes?.let { " (undid $it)" } ?: ""
            msg(ctx, "${c.batch}: ${TIME.format(Instant.ofEpochMilli(c.time))} ${c.who} ${c.action} ${c.folder} ${c.id}$undid")
        }
        return list.size
    }

    private val RETIRE = mapOf("effect" to "effects", "card" to "cards", "booster" to "boosters")

    private fun retire(ctx: CommandContext<CommandSourceStack>, confirm: Boolean): Int {
        val section = RETIRE[StringArgumentType.getString(ctx, "kind")] ?: run {
            ctx.source.sendFailure(Component.literal("Retire an effect, card or booster"))
            return 0
        }
        // No replacement argument: the "none" branch.
        val replacement = try {
            ResourceLocationArgument.getId(ctx, "replacement")
        } catch (e: IllegalArgumentException) {
            null
        }
        val old = ResourceLocationArgument.getId(ctx, "old")
        if (!confirm) {
            // Cards are changed straight away and Undo only brings back the remap file, so ask first.
            val by = when (section) {
                "effects" -> AdminTools.FindBy.EFFECT
                "cards" -> AdminTools.FindBy.CARD
                else -> null
            }
            val reach = by?.let { " (${AdminTools.find(ctx.source.server, it, old)} reachable cards now)" } ?: ""
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.retire.confirm", old.toString(), reach))
            return 0
        }
        return report(ctx, EditorService.retire(ctx.source.textName, section, old, replacement))
    }

    private fun undo(ctx: CommandContext<CommandSourceStack>, save: String?, force: Boolean): Int {
        val batch = save ?: EditorService.lastUndoable()
        if (batch == null) {
            ctx.source.sendFailure(Component.literal("Nothing to undo"))
            return 0
        }
        return report(ctx, EditorService.undo(ctx.source.textName, batch, force))
    }

    private fun export(ctx: CommandContext<CommandSourceStack>, folder: Boolean): Int {
        val path = EditorService.export(folder)
        if (path == null) {
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.editor.export_empty"))
            return 0
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.editor.exported", path.toString()) }, true)
        return 1
    }

    private fun find(ctx: CommandContext<CommandSourceStack>, by: AdminTools.FindBy): Int {
        val n = AdminTools.find(ctx.source.server, by, id(ctx))
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.find", n, id(ctx).toString()) }, false)
        return n
    }

    private fun testBooster(ctx: CommandContext<CommandSourceStack>, count: Int): Int {
        val id = ResourceLocationArgument.getId(ctx, "booster")
        val text = AdminTools.testBooster(id, count)
        if (text == null) {
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.unknown_booster", id.toString()))
            return 0
        }
        msg(ctx, "$id: $text")
        return 1
    }

    private fun warnReroll(ctx: CommandContext<CommandSourceStack>): Int {
        ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.reroll.confirm"))
        return 0
    }

    private fun rerollHeld(ctx: CommandContext<CommandSourceStack>): Int {
        val player = ctx.source.playerOrException
        if (!AdminTools.reroll(player.mainHandItem)) {
            ctx.source.sendFailure(Component.translatable("commands.cobbleboosters.reroll.not_card"))
            return 0
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.reroll.done", 1) }, true)
        return 1
    }

    private fun rerollEffect(ctx: CommandContext<CommandSourceStack>): Int {
        val effect = id(ctx)
        var n = 0
        CardWalker.update(ctx.source.server) { stack ->
            val did =
                stack.get(dev.pigalot.cobbleboosters.registry.ModComponents.CARD)?.effects?.any { it.effect == effect } == true && AdminTools.reroll(stack)
            if (did) n++
            did
        }
        ctx.source.sendSuccess({ Component.translatable("commands.cobbleboosters.reroll.done", n) }, true)
        return n
    }
}
