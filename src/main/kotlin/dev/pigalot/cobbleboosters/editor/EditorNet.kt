package dev.pigalot.cobbleboosters.editor

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer

/** Client to server: an editor screen action. Every one is checked against the editor permission on the server. */
data class EditorRequestPayload(val action: String, val folder: String, val id: String, val body: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<EditorRequestPayload>(parseId("editor_request"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, EditorRequestPayload> = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64), EditorRequestPayload::action,
            ByteBufCodecs.stringUtf8(64), EditorRequestPayload::folder,
            ByteBufCodecs.stringUtf8(512), EditorRequestPayload::id,
            ByteBufCodecs.stringUtf8(EditorNet.MAX_REQUEST), EditorRequestPayload::body,
            ::EditorRequestPayload,
        )
    }
}

/** Server to client: an editor reply ([kind]: open, list, entry, result, history) with a JSON body. */
data class EditorReplyPayload(val kind: String, val body: String) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<EditorReplyPayload>(parseId("editor_reply"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, EditorReplyPayload> = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(64),
            EditorReplyPayload::kind,
            ByteBufCodecs.stringUtf8(EditorNet.MAX),
            EditorReplyPayload::body,
            ::EditorReplyPayload,
        )
    }
}

/** The editor screen's server side: answers [EditorRequestPayload]s through [EditorService]. */
object EditorNet {
    /** Reply size in characters; also checked in UTF-8 bytes before sending. */
    const val MAX = 1 shl 20

    /** Request bodies: the screen's box holds at most this. */
    const val MAX_REQUEST = 1 shl 18

    fun register() {
        PayloadTypeRegistry.playC2S().register(EditorRequestPayload.TYPE, EditorRequestPayload.STREAM_CODEC)
        PayloadTypeRegistry.playS2C().register(EditorReplyPayload.TYPE, EditorReplyPayload.STREAM_CODEC)
        ServerPlayNetworking.registerGlobalReceiver(EditorRequestPayload.TYPE) { payload, context ->
            val player = context.player()
            context.server().execute {
                current = payload
                try {
                    handle(player, payload)
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.error("Card data editor: {} from {} failed", payload.action, player.gameProfile.name, e)
                    result(player, false, listOf("server error: $e"))
                } catch (e: StackOverflowError) {
                    // JSON nested too deep to handle.
                    CobbleBoosters.LOGGER.error("Card data editor: {} from {} nested too deep", payload.action, player.gameProfile.name)
                    result(player, false, listOf("server error: $e"))
                } finally {
                    current = null
                }
            }
        }
    }

    private fun allowed(player: ServerPlayer) = EditorService.allowed(player.createCommandSourceStack())

    /** Opens the editor screen for [player] (from `/cobbleboosters editor`). */
    fun open(player: ServerPlayer) {
        if (!allowed(player) || !ServerPlayNetworking.canSend(player, EditorReplyPayload.TYPE)) return
        val o = JsonObject()
        o.add("folders", JsonArray().also { a -> CardDataManager.FOLDERS.forEach(a::add) })
        o.add("boosters", JsonArray().also { a -> CardDataManager.data.boosters.keys.sortedBy { it.toString() }.forEach { a.add(it.toString()) } })
        o.add("effects", JsonArray().also { a -> CardDataManager.data.effects.keys.sortedBy { it.toString() }.forEach { a.add(it.toString()) } })
        send(player, "open", o)
        lists(player)
    }

    /** The ids the form's fields suggest, by source; sent on opening and after every save. */
    private fun lists(player: ServerPlayer) {
        val data = CardDataManager.data
        fun ids(c: Collection<ResourceLocation>) = JsonArray().also { a -> c.map { it.toString() }.sorted().forEach(a::add) }
        val o = JsonObject()
        o.add("effect", ids(data.effects.keys))
        o.add("perk", ids(data.perks.keys))
        o.add("rarity", ids(data.rarities.map { it.id }))
        o.add("set", ids(data.sets.keys))
        o.add("booster", ids(data.boosters.keys))
        o.add("trainer_card", ids(data.trainerCards.keys))
        o.add("item_card", ids(data.itemCards.keys))
        o.add("meta_card", ids(dev.pigalot.cobbleboosters.card.CustomCardKind.META.definitions().keys))
        o.add("card", ids(data.trainerCards.keys + data.itemCards.keys))
        o.add("species", ids(com.cobblemon.mod.common.api.pokemon.PokemonSpecies.implemented.map { it.resourceIdentifier }))
        // Effect types as the effect files name them.
        val types = CardDataManager.currentRaw["effect"].orEmpty().values.mapNotNull {
            (it as? JsonObject)?.get("type")?.takeIf { t -> t.isJsonPrimitive }?.asString
        }
        o.add("effect_type", JsonArray().also { a -> types.distinct().sorted().forEach(a::add) })
        // Species labels and egg groups, for the selector form.
        val species = runCatching { dev.pigalot.cobbleboosters.booster.SpeciesCatalog.all }.getOrDefault(emptyList())
        o.add("label", JsonArray().also { a -> species.flatMap { it.info.labels }.distinct().sorted().forEach(a::add) })
        o.add("egg_group", JsonArray().also { a -> species.flatMap { it.info.eggGroups }.distinct().sorted().forEach(a::add) })
        send(player, "lists", o)
    }

    private fun send(player: ServerPlayer, kind: String, body: JsonObject) {
        val text = body.toString()
        if (text.length > MAX || text.toByteArray(Charsets.UTF_8).size > MAX) {
            result(player, false, listOf("reply too large to send (${text.length} characters)"))
            return
        }
        ServerPlayNetworking.send(player, EditorReplyPayload(kind, text))
    }

    /** The request being handled (on the server thread), echoed in its result so the screen can match them up. */
    private var current: EditorRequestPayload? = null

    private fun result(player: ServerPlayer, ok: Boolean, messages: List<String>) {
        val o = JsonObject()
        o.addProperty("ok", ok)
        o.addProperty("action", current?.action ?: "")
        o.addProperty("id", current?.id ?: "")
        o.add("messages", JsonArray().also { a -> messages.forEach(a::add) })
        ServerPlayNetworking.send(player, EditorReplyPayload("result", o.toString()))
    }

    private fun report(player: ServerPlayer, r: EditorService.Result, folder: String?, id: ResourceLocation?, saved: Boolean = false) {
        when (r) {
            is EditorService.Result.Ok -> result(player, true, listOf("Saved; live for everyone (${r.changedCards} cards updated)"))
            is EditorService.Result.Refused -> result(player, false, r.reasons)
        }
        if (folder != null) list(player, folder)
        if (folder != null && id != null) entry(player, folder, id, saved && r is EditorService.Result.Ok)
        if (r is EditorService.Result.Ok) lists(player)
    }

    /** The load errors by the entry they start with (`<folder> <id>: ...`, `<folder> <id> level ...`). */
    private fun problemsByEntry(): List<Triple<String, String, String>> = CardDataManager.loadErrors.map { e ->
        val parts = e.split(' ', limit = 3)
        val id = parts.getOrNull(1)?.removeSuffix(":")
        val rl = id?.takeIf { ':' in it }?.let(ResourceLocation::tryParse)
        // Not about one entry (a bad file, economy settings): folder and id left empty.
        if (parts.size < 3 || parts[0] !in CardDataManager.FOLDERS || rl == null) Triple("", "", e) else Triple(parts[0], rl.toString(), e)
    }

    /** Every broken entry's load errors, for the Problems panel. */
    private fun problems(player: ServerPlayer) {
        val a = JsonArray()
        for ((folder, id, message) in problemsByEntry().take(500)) {
            a.add(
                JsonObject().apply {
                    addProperty("folder", folder)
                    addProperty("id", id)
                    addProperty("message", message.take(500))
                },
            )
        }
        send(player, "problems", JsonObject().apply { add("problems", a) })
    }

    private fun list(player: ServerPlayer, folder: String) {
        val broken = problemsByEntry().filter { it.first.isNotEmpty() }.map { it.first to it.second }.toSet()
        val a = JsonArray()
        for (id in EditorService.ids(folder)) {
            val o = JsonObject()
            o.addProperty("id", id.toString())
            o.addProperty("pack", EditorService.datapack(folder, id) != null)
            o.addProperty("edited", EditorLayer.get(folder, id) != null)
            val now = EditorService.current(folder, id)
            o.addProperty("off", now?.isJsonObject == true && now.asJsonObject.get("disabled")?.asBoolean == true)
            o.addProperty("broken", folder to id.toString() in broken)
            a.add(o)
        }
        // Entries and edits in every folder, for the folder dropdown.
        val counts = JsonObject()
        for (f in CardDataManager.FOLDERS) {
            counts.add(
                f,
                JsonArray().apply {
                    add(EditorService.ids(f).size)
                    add(EditorLayer.files[f]?.size ?: 0)
                },
            )
        }
        send(
            player,
            "list",
            JsonObject().apply {
                addProperty("folder", folder)
                add("entries", a)
                add("counts", counts)
            }
        )
    }

    /** Sends an entry; [saved] marks it as the result of this player's own Save of the box. */
    private fun entry(player: ServerPlayer, folder: String, id: ResourceLocation, saved: Boolean = false) {
        val now = EditorService.current(folder, id)
        val o = JsonObject()
        o.addProperty("folder", folder)
        o.addProperty("id", id.toString())
        o.addProperty("json", now?.let(EditorLayer::pretty) ?: "")
        o.addProperty("fingerprint", EditorService.fingerprint(now))
        o.addProperty("pack", EditorService.datapack(folder, id) != null)
        o.addProperty("edited", EditorLayer.get(folder, id) != null)
        o.addProperty("saved", saved)
        // Who changed it last (the conflict line names them).
        EditorService.lastChange(folder, id)?.let { o.addProperty("by", it.who) }
        preview(player, folder, id)?.let { o.addProperty("preview", it) }
        // Load errors naming this id (the whole id, not a longer one starting with it).
        val named = Regex("(^|\\s)" + Regex.escape(id.toString()) + "($|[:\\s])")
        o.add("errors", JsonArray().also { a -> CardDataManager.loadErrors.filter { named.containsMatchIn(it) }.take(20).forEach(a::add) })
        send(player, "entry", o)
    }

    private fun history(player: ServerPlayer) {
        val a = JsonArray()
        val undone = EditorService.history(5000).mapNotNull { it.undoes }.toSet()
        for (c in EditorService.history(100).asReversed()) {
            a.add(
                JsonObject().apply {
                    addProperty("batch", c.batch)
                    addProperty("time", c.time)
                    addProperty("who", c.who)
                    addProperty("action", c.action)
                    addProperty("folder", c.folder)
                    addProperty("id", c.id.toString())
                    addProperty("undone", c.batch in undone || c.batch.isEmpty())
                },
            )
        }
        send(player, "history", JsonObject().apply { add("changes", a) })
    }

    /** The commands the Tools panel can run (after `cobbleboosters `). */
    private val TOOLS = listOf(
        "find ", "cards refresh", "editor export", "test_booster ", "reroll effect ", "pools ", "sets ", "editor retire ", "give ",
        "booster ", "trainer ", "item_card ", "meta ", "addon ",
    )

    /**
     * Runs a CobbleBoosters command for the Tools panel as [player], with its output sent back to the screen instead of
     * chat. Only the commands in [TOOLS]; the command tree checks permissions as usual.
     */
    private fun tool(player: ServerPlayer, command: String) {
        val cmd = command.trim().removePrefix("/").removePrefix("cobbleboosters ").trim()
        if (cmd.length > 512 || TOOLS.none { cmd.startsWith(it) || cmd == it.trim() }) {
            toolReply(player, cmd, false, listOf("not a tool command: $cmd"))
            return
        }
        // Tool commands don't tell other admins (the output comes back here), so they're logged.
        CobbleBoosters.LOGGER.info("Card data editor: {} ran /cobbleboosters {}", player.gameProfile.name, cmd)
        val lines = mutableListOf<String>()
        // Worked only if the command ran and returned more than 0: parse errors and refusals leave this false.
        var ok = false
        val sink = object : net.minecraft.commands.CommandSource {
            override fun sendSystemMessage(component: net.minecraft.network.chat.Component) {
                if (lines.size < 200) lines += component.string
            }
            override fun acceptsSuccess() = true
            override fun acceptsFailure() = true
            override fun shouldInformAdmins() = false
        }
        val source = player.createCommandSourceStack().withSource(sink).withCallback { success, result -> ok = success && result > 0 }
        player.server.commands.performPrefixedCommand(source, "cobbleboosters $cmd")
        toolReply(player, cmd, ok, lines)
    }

    private fun toolReply(player: ServerPlayer, cmd: String, ok: Boolean, lines: List<String>) {
        val o = JsonObject()
        o.addProperty("command", cmd)
        o.addProperty("ok", ok)
        o.add("lines", JsonArray().also { a -> lines.forEach(a::add) })
        send(player, "tool", o)
    }

    /** A card of [folder] entry [id] as players get it, encoded for the screen's preview, or null. */
    private fun preview(player: ServerPlayer, folder: String, id: ResourceLocation): String? {
        val stack = when (folder) {
            "trainer_card" -> dev.pigalot.cobbleboosters.card.TrainerCardItem.create(id, dev.pigalot.cobbleboosters.card.CustomCardKind.TRAINER)
            "item_card" -> dev.pigalot.cobbleboosters.card.TrainerCardItem.create(id, dev.pigalot.cobbleboosters.card.CustomCardKind.ITEM)
            "meta_card" -> dev.pigalot.cobbleboosters.card.TrainerCardItem.create(id, dev.pigalot.cobbleboosters.card.CustomCardKind.META)
            "booster" -> if (id in CardDataManager.data.boosters) dev.pigalot.cobbleboosters.booster.BoosterPackItem.stack(id) else null
            else -> null
        } ?: return null
        val ops = player.server.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE)
        return net.minecraft.world.item.ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null)?.toString()
    }

    /**
     * The screen's draft preview: [body] is "<token>\n<json>". Builds the data with the unsaved JSON in place (nothing is
     * saved) and sends the card as it would look, with its look encoded, or why it can't be shown.
     */
    private fun draftPreview(player: ServerPlayer, folder: String, id: ResourceLocation, body: String) {
        val o = JsonObject()
        o.addProperty("folder", folder)
        o.addProperty("id", id.toString())
        o.addProperty("token", body.substringBefore('\n'))
        fun fail(why: String) {
            o.addProperty("error", why.take(300))
            send(player, "preview", o)
        }
        val json = try {
            JsonParser.parseString(body.substringAfter('\n'))
        } catch (e: Exception) {
            return fail("not JSON yet")
        }
        if (folder !in PREVIEW_FOLDERS) return fail("no preview for $folder")
        try {
            draftPreviewOf(player, folder, id, json, o)
        } catch (e: Exception) {
            fail("can't be shown: $e")
        } catch (e: StackOverflowError) {
            fail("nested too deep")
        }
    }

    private val PREVIEW_FOLDERS = setOf("trainer_card", "item_card", "meta_card", "booster")

    private fun draftPreviewOf(player: ServerPlayer, folder: String, id: ResourceLocation, json: com.google.gson.JsonElement, o: JsonObject) {
        fun fail(why: String) {
            o.addProperty("error", why.take(300))
            send(player, "preview", o)
        }
        val built = EditorService.preview(folder, id, json) ?: return fail("can't be built")
        val set = built.set
        val buf = io.netty.buffer.Unpooled.buffer()
        val stack = when (folder) {
            "trainer_card", "item_card", "meta_card" -> {
                val kind = when (folder) {
                    "trainer_card" -> dev.pigalot.cobbleboosters.card.CustomCardKind.TRAINER
                    "item_card" -> dev.pigalot.cobbleboosters.card.CustomCardKind.ITEM
                    else -> dev.pigalot.cobbleboosters.card.CustomCardKind.META
                }
                val def = when (kind) {
                    dev.pigalot.cobbleboosters.card.CustomCardKind.TRAINER -> set.trainerCards[id]
                    dev.pigalot.cobbleboosters.card.CustomCardKind.ITEM -> set.itemCards[id]
                    dev.pigalot.cobbleboosters.card.CustomCardKind.META -> built.economy.metaTrainerCards[id]
                }
                def?.let {
                    dev.pigalot.cobbleboosters.data.TrainerDisplay.STREAM_CODEC.encode(
                        buf,
                        dev.pigalot.cobbleboosters.data.CardDisplayRegistry.customDisplay(it)
                    )
                    o.addProperty("look", "trainer")
                    dev.pigalot.cobbleboosters.card.TrainerCardItem.stack(dev.pigalot.cobbleboosters.card.TrainerCardData.of(it), kind)
                }
            }
            "booster" -> set.boosters[id]?.let { b ->
                val species = runCatching { dev.pigalot.cobbleboosters.booster.SpeciesCatalog.all }.getOrDefault(emptyList())
                val cover = dev.pigalot.cobbleboosters.booster.BoosterOpener(set).cover(b, species)?.toString() ?: ""
                dev.pigalot.cobbleboosters.data.BoosterDisplay.STREAM_CODEC.encode(
                    buf,
                    dev.pigalot.cobbleboosters.data.BoosterDisplay(b.id, b.name ?: "", b.color, b.cardCount, cover),
                )
                o.addProperty("look", "booster")
                dev.pigalot.cobbleboosters.booster.BoosterPackItem.stack(id)
            }
            else -> return fail("no preview for $folder")
        }
        if (stack == null) {
            // Left out of the data: say why (its first load error).
            val named = Regex("(^|\\s)" + Regex.escape(id.toString()) + "($|[:\\s])")
            return fail(built.errors.firstOrNull { named.containsMatchIn(it) } ?: "not in the data")
        }
        val bytes = ByteArray(buf.readableBytes())
        buf.readBytes(bytes)
        o.addProperty("display", java.util.Base64.getEncoder().encodeToString(bytes))
        val ops = player.server.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE)
        net.minecraft.world.item.ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null)?.let { o.addProperty("stack", it.toString()) }
        send(player, "preview", o)
    }

    /** The selector form's count: [body] is "<token>\n<selector json>"; replies with how many species match, and some. */
    private fun selectorCount(player: ServerPlayer, body: String) {
        val o = JsonObject()
        o.addProperty("token", body.substringBefore('\n'))
        try {
            val selector = dev.pigalot.cobbleboosters.data.SpeciesSelector.parse(JsonParser.parseString(body.substringAfter('\n')))
            val hits = dev.pigalot.cobbleboosters.booster.SpeciesCatalog.all.filter { selector.test(it.info) }.sortedBy { it.dex }
            o.addProperty("count", hits.size)
            o.add("some", JsonArray().also { a -> hits.take(8).forEach { a.add(it.id.path) } })
        } catch (e: Exception) {
            o.addProperty("error", (e.message ?: e.toString()).take(200))
        }
        send(player, "selector", o)
    }

    fun handle(player: ServerPlayer, p: EditorRequestPayload) {
        if (!allowed(player)) return
        val who = player.gameProfile.name
        val id = if (p.id.isEmpty()) null else ResourceLocation.tryParse(p.id)
        fun needId(): ResourceLocation? = id ?: null.also { result(player, false, listOf("not an id: ${p.id}")) }
        when (p.action) {
            "open" -> open(player)
            "list" -> list(player, p.folder)
            "get" -> needId()?.let { i ->
                // Not there (a new entry since removed): say so instead of opening an empty one.
                if (i in EditorService.ids(p.folder)) entry(player, p.folder, i) else result(player, false, listOf("${p.folder} $i doesn't exist any more"))
            }
            "save" -> needId()?.let { i ->
                val json = try {
                    JsonParser.parseString(p.body.substringAfter('\n'))
                } catch (e: Exception) {
                    result(player, false, listOf("bad JSON: ${e.message}"))
                    return
                }
                // The body is "<fingerprint>\n<json>"; an empty fingerprint is a new entry.
                val fingerprint = p.body.substringBefore('\n').ifEmpty { null }
                report(player, EditorService.save(who, "save", p.folder, i, json, fingerprint), p.folder, i, saved = true)
            }
            "disable", "enable" -> needId()?.let { report(player, EditorService.setDisabled(who, p.folder, it, p.action == "disable"), p.folder, it) }
            "clear" -> needId()?.let { report(player, EditorService.save(who, "clear", p.folder, it, null), p.folder, it) }
            "history" -> history(player)
            "problems" -> problems(player)
            "undo", "undo_force" -> {
                // id is the entry open on the screen (or empty), to send it again after the undo.
                report(player, EditorService.undo(who, p.body, force = p.action == "undo_force"), p.folder, id)
                history(player)
            }
            "export" -> {
                val path = EditorService.export()
                result(player, path != null, listOf(path?.let { "Exported to $it" } ?: "Nothing to export: no edits"))
            }
            "find" -> needId()?.let { i ->
                val by = AdminTools.FindBy.entries.firstOrNull { it.name.equals(p.body, true) } ?: AdminTools.FindBy.EFFECT
                result(player, true, listOf("${AdminTools.find(player.server, by, i)} reachable cards with $i"))
            }
            "test_booster" -> needId()?.let { i ->
                val n = p.body.toIntOrNull()?.coerceIn(1, 10000) ?: 100
                val text = AdminTools.testBooster(i, n)
                result(player, text != null, listOf(text?.let { "$i: $it" } ?: "Unknown booster $i"))
            }
            "refresh_cards" -> result(player, true, listOf("${CardWalker.refresh(player.server)} cards updated"))
            "tool" -> tool(player, p.body)
            "preview" -> needId()?.let { draftPreview(player, p.folder, it, p.body) }
            "selector" -> selectorCount(player, p.body)
        }
    }
}
