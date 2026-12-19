package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.minecraft.resources.ResourceLocation

/**
 * How items from Cobblemon Cards and Cobblemon Cards Plus become this mod's. Files:
 * `data/<ns>/cobbleboosters/legacy/<name>.json`, all merged (a later file wins for the same key). See docs/migration.md.
 */
data class LegacyMapping(
    /** Old item id to what it becomes. Items not listed stay as they are (and keep their data). */
    val items: Map<ResourceLocation, Target> = emptyMap(),
    /** Old rarity name to ours. */
    val rarities: Map<String, ResourceLocation> = emptyMap(),
    /** Old card stat (`fire_spawn`) to our effect; null drops it. */
    val stats: Map<String, ResourceLocation?> = emptyMap(),
    /** Cards Plus buff (`effect|minecraft:speed`) to our effect; null drops it. Unlisted buffs are matched by potion or attribute. */
    val buffs: Map<String, ResourceLocation?> = emptyMap(),
    /** Cards Plus pack id to booster. */
    val packs: Map<String, ResourceLocation> = emptyMap(),
    /** Old custom card (`custom_...`) to a trainer card. */
    val customCards: Map<String, ResourceLocation> = emptyMap(),
    /** Old card form suffix (`alolan`) to the Cobblemon form (`alola`). */
    val forms: Map<String, String> = emptyMap(),
    /** The finish an old card with a holo effect gets (null: none). */
    val holoFinish: ResourceLocation? = null,
    /** Whether a converted card gets more effects rolled, up to its rarity's number. */
    val fillEffects: Boolean = true,
    /** Old custom cards with no `custom_cards` entry: paid out as dust (true) or kept as old cards (false). */
    val customCardsToDust: Boolean = true,
    /** Old placed blocks to ours (a block that held items becomes a barrel with them and this block's item). */
    val blocks: Map<ResourceLocation, ResourceLocation> = emptyMap(),
    /** Old items with no `items` entry: kept as "Old" items (null), or each paid as this much dust (0: just removed). */
    val unmappedDust: Int? = null,
) {
    sealed interface Target {
        data class Item(val item: ResourceLocation, val count: Int) : Target
        data class Booster(val booster: ResourceLocation) : Target
        data class MetaCard(val card: ResourceLocation) : Target
        data class Binder(val tier: String) : Target

        /** Dust in the player's wallet, per item. */
        data class Dust(val amount: Int) : Target

        /** An old card (Pokémon or custom). */
        data object Card : Target

        /** An old Cards Plus pack (its pack id picks the booster from `packs`). */
        data class Pack(val fallback: ResourceLocation?) : Target

        /** Taken away with nothing in return. */
        data object Remove : Target
    }

    val isEmpty get() = items.isEmpty()

    companion object {
        val EMPTY = LegacyMapping()

        /**
         * Merges [files] in order. Ids are checked against [rarityIds], [effectIds] (effects; perks can't come from a
         * single old stat) and [boosterIds]; bad entries are reported in [errors] and left out.
         */
        fun build(
            files: Map<ResourceLocation, JsonObject>,
            rarityIds: Set<ResourceLocation>,
            effectIds: Set<ResourceLocation>,
            boosterIds: Set<ResourceLocation>,
            errors: MutableList<String>,
            itemExists: (ResourceLocation) -> Boolean = { true },
            binderTiers: Set<String>? = null,
            blockExists: (ResourceLocation) -> Boolean = { true },
        ): LegacyMapping {
            // The mod's own files first, then everyone else's by id: a datapack's mapping wins over the shipped one
            // (the game lists files by path before namespace, so its order can't be relied on).
            val ordered = files.entries.sortedWith(compareBy({ it.key.namespace != CobbleBoosters.MOD_ID }, { it.key.toString() }))
            val items = linkedMapOf<ResourceLocation, Target>()
            val rarities = linkedMapOf<String, ResourceLocation>()
            val stats = linkedMapOf<String, ResourceLocation?>()
            val buffs = linkedMapOf<String, ResourceLocation?>()
            val packs = linkedMapOf<String, ResourceLocation>()
            val customCards = linkedMapOf<String, ResourceLocation>()
            val forms = linkedMapOf<String, String>()
            var holo: ResourceLocation? = null
            var fill = true
            var customDust = true
            var unmappedDust: Int? = null
            val blocks = linkedMapOf<ResourceLocation, ResourceLocation>()
            for ((file, o) in ordered) {
                try {
                    fun bad(what: String) {
                        errors += "legacy $file: $what"
                    }
                    fun checked(key: String, id: String, known: Set<ResourceLocation>): ResourceLocation? =
                        parseId(id).takeIf { it in known } ?: null.also { bad("$key: unknown $id") }

                    o.getAsJsonObject("items")?.entrySet()?.forEach { (k, v) ->
                        val old = ResourceLocation.tryParse(k) ?: return@forEach bad("items: bad id $k")
                        try {
                            val t = v.asJsonObject
                            items[old] = when {
                                t.has("booster") -> Target.Booster(checked("items.$k", t.get("booster").asString, boosterIds) ?: return@forEach)
                                t.has("pack") -> Target.Pack(t.get("pack").takeIf { !it.isJsonNull }?.asString?.let { checked("items.$k", it, boosterIds) })
                                t.has("meta_card") -> Target.MetaCard(parseId(t.get("meta_card").asString))
                                t.has("binder") -> Target.Binder(
                                    t.get("binder").asString.also { tier ->
                                        if (binderTiers != null &&
                                            tier !in binderTiers
                                        ) {
                                            return@forEach bad("items.$k: unknown binder tier $tier")
                                        }
                                    },
                                )
                                t.has("dust") -> Target.Dust(t.get("dust").asInt.coerceAtLeast(0))
                                t.get("remove")?.asBoolean == true -> Target.Remove
                                t.has("card") -> Target.Card
                                t.has("item") -> Target.Item(
                                    parseId(t.get("item").asString).also { item -> if (!itemExists(item)) return@forEach bad("items.$k: unknown item $item") },
                                    (t.get("count")?.asInt ?: 1).coerceIn(1, 64),
                                )
                                else -> return@forEach bad("items.$k: needs one of item, booster, pack, meta_card, binder, dust, card, remove")
                            }
                        } catch (e: Exception) {
                            bad("items.$k: ${e.message}")
                        }
                    }
                    fun each(key: String, action: (String, com.google.gson.JsonElement) -> Unit) = o.getAsJsonObject(key)?.entrySet()?.forEach { (k, v) ->
                        try {
                            action(k, v)
                        } catch (e: Exception) {
                            bad("$key.$k: ${e.message}")
                        }
                    }
                    each("rarities") { k, v -> checked("rarities.$k", v.asString, rarityIds)?.let { rarities[k.lowercase()] = it } }
                    each("stats") { k, v ->
                        if (v.isJsonNull) stats[k] = null else checked("stats.$k", v.asString, effectIds)?.let { stats[k] = it }
                    }
                    each("buffs") { k, v ->
                        if (v.isJsonNull) buffs[k] = null else checked("buffs.$k", v.asString, effectIds)?.let { buffs[k] = it }
                    }
                    each("packs") { k, v -> checked("packs.$k", v.asString, boosterIds)?.let { packs[k] = it } }
                    each("custom_cards") { k, v -> customCards[k] = parseId(v.asString) }
                    each("forms") { k, v -> forms[k] = v.asString }
                    if (o.has("holo_finish")) holo = o.get("holo_finish").takeIf { !it.isJsonNull }?.asString?.let(::parseId)
                    if (o.has("fill_effects")) fill = o.get("fill_effects").asBoolean
                    if (o.has("unmapped_custom_cards")) {
                        customDust = when (val v = o.get("unmapped_custom_cards").asString) {
                            "dust" -> true
                            "keep" -> false
                            else -> customDust.also { bad("unmapped_custom_cards: \"$v\" isn't dust or keep") }
                        }
                    }
                    o.getAsJsonObject("unmapped_items")?.let { u ->
                        unmappedDust = when (val action = u.get("action")?.asString ?: "keep") {
                            "keep" -> null
                            "remove" -> 0
                            "dust" -> (u.get("dust")?.asInt ?: 0).also { if (it < 0) bad("unmapped_items.dust: must be 0 or more") }.coerceAtLeast(0)
                            else -> unmappedDust.also { bad("unmapped_items.action: \"$action\" isn't keep, dust or remove") }
                        }
                    }
                    each("blocks") { k, v ->
                        val old = ResourceLocation.tryParse(k) ?: return@each bad("blocks: bad id $k")
                        // null: no block of ours (it becomes a barrel with its contents and its old item).
                        if (v.isJsonNull) {
                            blocks.remove(old)
                            return@each
                        }
                        val block = parseId(v.asString)
                        if (blockExists(block)) blocks[old] = block else bad("blocks.$k: unknown block $block")
                    }
                } catch (e: Exception) {
                    errors += "legacy $file: ${e.message}"
                }
            }
            return LegacyMapping(items, rarities, stats, buffs, packs, customCards, forms, holo, fill, customDust, blocks, unmappedDust)
        }
    }
}
