package dev.pigalot.cobbleboosters.set

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.LevelCount
import dev.pigalot.cobbleboosters.data.SetDefinition
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.SetLevel
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.data.SetReward
import dev.pigalot.cobbleboosters.data.SetSlotSpec
import dev.pigalot.cobbleboosters.data.parseId
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation

/**
 * Server -> client: every set with its slots worked out, as JSON (see [SetRegistry.toJson]), and which effects are
 * tied to sets ([gates], see [SetRegistry.gatesJson]), for card tooltips.
 */
data class SetSyncPayload(val json: String, val gates: String = "{}") : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<SetSyncPayload>(parseId("sets"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetSyncPayload> = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(MAX_JSON),
            SetSyncPayload::json,
            ByteBufCodecs.stringUtf8(MAX_JSON),
            SetSyncPayload::gates,
            ::SetSyncPayload,
        )

        /** Up to 1 MiB of JSON (the plain string codec stops at 32767 characters: a few big sets). */
        const val MAX_JSON = 1 shl 20
    }
}

/**
 * The server's loaded sets with their slots worked out, rebuilt when data loads (species are needed for `fill`).
 * Clients keep their own copy from [SetSyncPayload] (ClientSets): in singleplayer both run in one JVM, and the
 * client's copy lacks server-only parts (drop marks, commands).
 */
object SetRegistry {
    @Volatile
    var sets: Map<ResourceLocation, ResolvedSet> = emptyMap()
        private set(value) {
            field = value
            owned = value.values.filter { it.def.mode == dev.pigalot.cobbleboosters.data.SetMode.OWNED }
        }

    /** The `owned` sets (checked on every inventory change, so kept apart). */
    @Volatile
    var owned: List<ResolvedSet> = emptyList()
        private set

    @Volatile
    var sync: SetSyncPayload = SetSyncPayload("{}")
        private set

    fun get(id: ResourceLocation?): ResolvedSet? = id?.let { sets[it] }

    fun bySeries(): Map<String, List<ResolvedSet>> = sets.values.sortedBy { it.id.toString() }.groupBy { it.def.series ?: "" }

    fun rebuild(data: CardDataSet, species: List<SpeciesEntry>) {
        val known = species.map { it.id }.toSet()
        sets = data.sets.values.sortedBy { it.id.toString() }.associate { it.id to ResolvedSet(it, it.resolve(species)) }
        // A slot for a species that isn't in the game can never be filled, so `all` levels would be out of reach.
        if (known.isNotEmpty()) {
            for (s in sets.values) {
                val missing = s.slots.mapNotNull { it.species }.filter { it !in known }
                if (missing.isNotEmpty()) CobbleBoosters.LOGGER.warn("Card set {}: slots for species that aren't in the game: {}", s.id, missing)
                for (l in s.def.levels) {
                    val count = l.count
                    if (count is LevelCount.Slots && count.n > s.size) {
                        CobbleBoosters.LOGGER.warn("Card set {} level {}: needs {} slots but the set has {}", s.id, l.id, count.n, s.size)
                    }
                }
                if (s.size == 0) CobbleBoosters.LOGGER.warn("Card set {} has no slots", s.id)
            }
        }
        sync = SetSyncPayload(toJson(sets.values).toString(), gatesJson(data).toString())
    }

    /**
     * Set gates for clients: `effects` (effect id to gate, from effect files) and `cards` (trainer or item card id to
     * its entries' gates, by entry index). A gate is `{"set": id or "own", "from": level, "scale": ...}`.
     */
    fun gatesJson(data: CardDataSet): JsonObject = JsonObject().also { root ->
        fun gate(g: SetGate) = JsonObject().apply {
            addProperty("set", g.set?.toString() ?: "own")
            g.from?.let { addProperty("from", it) }
            addProperty("scale", g.scale.name.lowercase())
        }
        root.add("effects", JsonObject().also { o -> data.effects.values.forEach { e -> e.setGate?.let { o.add(e.id.toString(), gate(it)) } } })
        root.add(
            "cards",
            JsonObject().also { o ->
                (data.trainerCards.values + data.itemCards.values).forEach { c ->
                    if (c.effects.none { it.gate != null }) return@forEach
                    o.add(
                        c.id.toString(),
                        JsonArray().also { a ->
                            c.effects.forEach { e ->
                                a.add(
                                    JsonObject().apply {
                                        addProperty("effect", e.effect.toString())
                                        e.gate?.let { add("gate", gate(it)) }
                                    },
                                )
                            }
                        },
                    )
                }
            },
        )
    }

    /** Reads [gatesJson]: effect gates, and each card's entry gates (null: none) in entry order. */
    fun gatesFromJson(json: String): Pair<Map<ResourceLocation, SetGate>, Map<ResourceLocation, List<Pair<ResourceLocation, SetGate?>>>> {
        val root = JsonParser.parseString(json).asJsonObject
        fun gate(o: JsonObject) = SetGate(
            o.get("set").asString.let { if (it == "own") null else ResourceLocation.parse(it) },
            o.get("from")?.asString,
            GateScale.valueOf(o.get("scale").asString.uppercase()),
        )
        val effects = root.getAsJsonObject("effects")?.entrySet()?.associate { (k, v) -> ResourceLocation.parse(k) to gate(v.asJsonObject) }.orEmpty()
        val cards = root.getAsJsonObject("cards")?.entrySet()?.associate { (k, v) ->
            ResourceLocation.parse(k) to v.asJsonArray.map { el ->
                val o = el.asJsonObject
                ResourceLocation.parse(o.get("effect").asString) to o.getAsJsonObject("gate")?.let(::gate)
            }
        }.orEmpty()
        return effects to cards
    }

    /** For game tests: sets as given. */
    fun set(resolved: Collection<ResolvedSet>) {
        sets = resolved.associateBy { it.id }
    }

    // ---- wire format: what clients need to show sets, nothing more (commands are left out) ----------------------

    fun toJson(sets: Collection<ResolvedSet>): JsonObject = JsonObject().also { root ->
        for (s in sets) {
            val d = s.def
            root.add(
                s.id.toString(),
                JsonObject().apply {
                    d.name?.let { addProperty("name", it) }
                    d.series?.let { addProperty("series", it) }
                    d.symbol?.let { addProperty("symbol", it.toString()) }
                    addProperty("color", d.color)
                    addProperty("mode", d.mode.id)
                    addProperty("marked_only", d.markedOnly)
                    addProperty("replaced", d.replacedCard.id)
                    d.maxRarity?.let { addProperty("max_rarity", it.toString()) }
                    add(
                        "slots",
                        JsonArray().also { arr ->
                            s.slots.forEach { slot ->
                                arr.add(
                                    JsonObject().apply {
                                        slot.species?.let { addProperty("species", it.toString()) }
                                        slot.form?.let { addProperty("form", it) }
                                        slot.card?.let { addProperty("card", it.toString()) }
                                        slot.weight?.let { addProperty("weight", it) }
                                        slot.rarities?.let { r -> add("rarity", JsonArray().also { a -> r.forEach { a.add(it.toString()) } }) }
                                    },
                                )
                            }
                        },
                    )
                    add(
                        "levels",
                        JsonArray().also { arr ->
                            d.levels.forEach { l ->
                                arr.add(
                                    JsonObject().apply {
                                        addProperty("id", l.id)
                                        l.name?.let { addProperty("name", it) }
                                        when (val c = l.count) {
                                            is LevelCount.Slots -> addProperty("count", c.n)
                                            is LevelCount.Fraction -> addProperty("count", c.f)
                                            LevelCount.AllSpecies -> addProperty("count", "all_species")
                                            LevelCount.All -> addProperty("count", "all")
                                        }
                                        l.reward?.let { r -> add("reward", rewardJson(r)) }
                                    },
                                )
                            }
                        },
                    )
                },
            )
        }
    }

    private fun rewardJson(r: SetReward) = JsonObject().apply {
        if (r.boosters.isNotEmpty()) add("boosters", JsonObject().also { o -> r.boosters.forEach { (k, v) -> o.addProperty(k.toString(), v) } })
        if (r.cards.isNotEmpty()) add("cards", JsonArray().also { a -> r.cards.forEach { a.add(it.toString()) } })
        if (r.items.isNotEmpty()) add("items", JsonArray().also { a -> r.items.forEach { a.add(it) } })
        if (r.dust > 0) addProperty("dust", r.dust)
    }

    /** Reads [toJson]'s output (on clients). */
    fun fromJson(json: String): Map<ResourceLocation, ResolvedSet> {
        val root = JsonParser.parseString(json).asJsonObject
        return root.entrySet().associate { (key, el) ->
            val o = el.asJsonObject
            val id = ResourceLocation.parse(key)
            val slots = o.getAsJsonArray("slots").map { se ->
                val so = se.asJsonObject
                SetSlotSpec(
                    species = so.get("species")?.asString?.let(ResourceLocation::parse),
                    form = so.get("form")?.asString,
                    rarities = so.getAsJsonArray("rarity")?.map { ResourceLocation.parse(it.asString) }?.toSet(),
                    card = so.get("card")?.asString?.let(ResourceLocation::parse),
                    weight = so.get("weight")?.asDouble,
                )
            }
            val levels = o.getAsJsonArray("levels").map { le ->
                val lo = le.asJsonObject
                val reward = lo.getAsJsonObject("reward")?.let { r ->
                    SetReward(
                        items = r.getAsJsonArray("items")?.map { it.asJsonObject } ?: emptyList(),
                        boosters = r.getAsJsonObject("boosters")?.entrySet()?.associate { (k, v) -> ResourceLocation.parse(k) to v.asInt } ?: emptyMap(),
                        cards = r.getAsJsonArray("cards")?.map { ResourceLocation.parse(it.asString) } ?: emptyList(),
                        dust = r.get("dust")?.asLong ?: 0,
                    )
                }
                SetLevel(lo.get("id").asString, LevelCount.parse(lo.get("count")), lo.get("name")?.asString, reward)
            }
            val def = SetDefinition(
                id = id,
                name = o.get("name")?.asString,
                series = o.get("series")?.asString,
                symbol = o.get("symbol")?.asString?.let(ResourceLocation::parse),
                color = o.get("color")?.asInt ?: 0x5A7FB8,
                mode = SetMode.of(o.get("mode")?.asString ?: "slotted"),
                markedOnly = o.get("marked_only")?.asBoolean ?: true,
                slots = slots,
                fill = null,
                fillRarities = null,
                maxRarity = o.get("max_rarity")?.asString?.let(ResourceLocation::parse),
                dropMark = null,
                levels = levels,
                replaced = o.get("replaced")?.asString?.let(dev.pigalot.cobbleboosters.data.ReplacedCard::of),
            )
            id to ResolvedSet(def, slots)
        }
    }
}
