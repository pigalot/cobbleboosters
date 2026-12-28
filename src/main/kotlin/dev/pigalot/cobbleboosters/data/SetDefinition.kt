package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.data.SpeciesSelector.Companion.selector
import net.minecraft.resources.ResourceLocation

/**
 * How a set's cards count:
 * - [OWNED]: the player has had a matching card at all (recorded when it first reaches them; never lost);
 * - [SLOTTED]: the card is in the set's pocket, and can be taken out again;
 * - [LOCKED]: the card is in the set's pocket and never comes out.
 */
enum class SetMode(val id: String) {
    OWNED("owned"),
    SLOTTED("slotted"),
    LOCKED("locked"),
    ;

    companion object {
        fun of(s: String) = entries.firstOrNull { it.id == s } ?: throw IllegalArgumentException("mode must be owned, slotted or locked, not \"$s\"")
    }
}

/** What happens to the card a better one replaces in a pocket: it goes back to the player, or turns to dust. */
enum class ReplacedCard(val id: String) {
    GIVE_BACK("give_back"),
    DUST("dust"),
    ;

    companion object {
        fun of(s: String) = entries.firstOrNull { it.id == s } ?: throw IllegalArgumentException("replaced must be give_back or dust, not \"$s\"")
    }
}

/**
 * One slot of a set as written: a species (with an optional form and rarities) or a hand-made card ([card]: a trainer
 * or item card id). [form]: null is the base form, `"any"` any form. [rarities]: null is any rarity.
 */
data class SetSlotSpec(
    val species: ResourceLocation? = null,
    val form: String? = null,
    val rarities: Set<ResourceLocation>? = null,
    val card: ResourceLocation? = null,
    /** This slot's weight in the rarity score (null: the card's rarity's `set_weight`). */
    val weight: Double? = null,
)

/** A count a completion level needs. */
sealed interface LevelCount {
    data class Slots(val n: Int) : LevelCount
    data class Fraction(val f: Double) : LevelCount
    data object AllSpecies : LevelCount
    data object All : LevelCount

    companion object {
        fun parse(el: JsonElement?): LevelCount {
            if (el == null) return All
            val p = el.asJsonPrimitive
            if (p.isString) {
                return when (p.asString) {
                    "all" -> All
                    "all_species" -> AllSpecies
                    else -> throw IllegalArgumentException("count must be a number, \"all\" or \"all_species\", not \"${p.asString}\"")
                }
            }
            val d = p.asDouble
            require(d > 0) { "count must be above 0" }
            // Below 1 is a share of the slots (0.5: half); 1 and up is a number of slots.
            return if (d < 1.0) Fraction(d) else Slots(d.toInt())
        }
    }
}

/** What a level gives once, the first time a player reaches it. */
data class SetReward(
    /** Item stacks as JSON (`{"id": "minecraft:diamond", "count": 2, "components": {...}}`), read when given. */
    val items: List<JsonObject> = emptyList(),
    val boosters: Map<ResourceLocation, Int> = emptyMap(),
    /** Trainer, item or meta card ids. */
    val cards: List<ResourceLocation> = emptyList(),
    val dust: Long = 0,
    /** Run by the server at permission level 2, `{player}` replaced by the player's name. */
    val commands: List<String> = emptyList(),
) {
    val isEmpty get() = items.isEmpty() && boosters.isEmpty() && cards.isEmpty() && dust == 0L && commands.isEmpty()

    companion object {
        fun parse(o: JsonObject, boosterIds: Set<ResourceLocation>, cardExists: (ResourceLocation) -> Boolean): SetReward = SetReward(
            items = o.getAsJsonArray("items")?.map { el ->
                el.asJsonObject.also { require(it.has("id")) { "a reward item needs an \"id\"" } }
            } ?: emptyList(),
            boosters = o.getAsJsonObject("boosters")?.entrySet()?.associate { (k, v) ->
                val id = parseId(k)
                require(id in boosterIds) { "unknown booster $id" }
                require(v.asInt >= 1) { "booster $id count must be at least 1" }
                id to v.asInt.coerceAtMost(64)
            } ?: emptyMap(),
            cards = o.getAsJsonArray("cards")?.map { el ->
                parseId(el.asString).also { require(cardExists(it)) { "unknown card $it" } }
            } ?: emptyList(),
            dust = (o.get("dust")?.asLong ?: 0).also { require(it >= 0) { "dust can't be negative" } },
            commands = o.get("commands")?.let { c -> if (c.isJsonArray) c.asJsonArray.map { it.asString } else listOf(c.asString) } ?: emptyList(),
        )
    }
}

/** How a set-gated effect's value follows the set: the rarity score, the share of slots filled, or not at all. */
enum class GateScale { RARITY, COMPLETION, NONE }

/**
 * An effect tied to a set (`"set"` on an effect file or a trainer card's effect entry): it does nothing until the
 * player reaches [from] (a level id; null: the set's last level), then counts times [scale]. [set] null means the
 * set the card is marked with (`"own"`, Pokémon cards only).
 */
data class SetGate(val set: ResourceLocation?, val from: String?, val scale: GateScale) {
    companion object {
        fun parse(el: JsonElement): SetGate {
            if (el.isJsonPrimitive) return SetGate(own(el.asString), null, GateScale.RARITY)
            val o = el.asJsonObject
            val set = own(o.get("id")?.asString ?: throw IllegalArgumentException("set needs an \"id\""))
            val scale = o.get("scale")?.asString?.let { s ->
                GateScale.entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
                    ?: throw IllegalArgumentException("set scale must be rarity, completion or none, not \"$s\"")
            } ?: GateScale.RARITY
            return SetGate(set, o.get("from")?.asString, scale)
        }

        private fun own(s: String): ResourceLocation? = if (s == "own") null else parseId(s)
    }
}

data class SetLevel(val id: String, val count: LevelCount, val name: String?, val reward: SetReward?)

/** Cards that drop in [dimensions] and fit the set get its mark, with [chance]; [weight] picks between sets that fit. */
data class DropMark(val dimensions: DimensionFilter, val chance: Double, val weight: Double)

/**
 * A card set like a real TCG set: an ordered list of slots, from `data/<ns>/cobbleboosters/set/<name>.json`. Slots made
 * from `fill` (a species selector) are added once species are known (see [resolve]).
 */
data class SetDefinition(
    val id: ResourceLocation,
    val name: String?,
    val series: String?,
    val symbol: ResourceLocation?,
    val color: Int,
    val mode: SetMode,
    val markedOnly: Boolean,
    val slots: List<SetSlotSpec>,
    val fill: SpeciesSelector?,
    val fillRarities: Set<ResourceLocation>?,
    val maxRarity: ResourceLocation?,
    val dropMark: DropMark?,
    val levels: List<SetLevel>,
    /** As written (null: the mode's default); see [replacedCard]. */
    val replaced: ReplacedCard? = null,
) {
    /** What a card replaced by a better one does: given back in `slotted` sets, dust in `locked` ones, unless set. */
    val replacedCard: ReplacedCard get() = replaced ?: if (mode == SetMode.LOCKED) ReplacedCard.DUST else ReplacedCard.GIVE_BACK

    /** The slots in order: [slots], then one per species [fill] matches (by Pokédex number) that isn't listed already. */
    fun resolve(species: List<SpeciesEntry>): List<SetSlotSpec> {
        val f = fill ?: return slots
        val listed = slots.mapNotNull { it.species }.toSet()
        return slots + species.filter { it.id !in listed && f.test(it.info) }.sortedBy { it.dex }.map { SetSlotSpec(it.id, rarities = fillRarities) }
    }

    companion object {
        private fun rarities(el: JsonElement?, rarityIds: Set<ResourceLocation>): Set<ResourceLocation>? = el?.let { r ->
            val list = if (r.isJsonArray) r.asJsonArray.map { it.asString } else listOf(r.asString)
            list.map(::parseId).onEach { require(it in rarityIds) { "unknown rarity $it" } }.toSet()
        }

        /** A species id; no namespace means `cobblemon:`. */
        private fun speciesId(s: String): ResourceLocation =
            if (':' in s) ResourceLocation.parse(s.lowercase()) else ResourceLocation.fromNamespaceAndPath("cobblemon", s.lowercase())

        fun parse(
            id: ResourceLocation,
            o: JsonObject,
            rarityIds: Set<ResourceLocation>,
            customCards: Set<ResourceLocation>,
            boosterIds: Set<ResourceLocation>,
            rewardCardExists: (ResourceLocation) -> Boolean,
        ): SetDefinition {
            val slots = o.getAsJsonArray("slots")?.mapIndexed { i, el ->
                try {
                    val s = el.asJsonObject
                    val card = s.get("card")?.asString?.let(::parseId)
                    val species = s.get("species")?.asString?.let(::speciesId)
                    require((card == null) != (species == null)) { "a slot needs either \"species\" or \"card\"" }
                    card?.let { require(it in customCards) { "unknown trainer or item card $it" } }
                    SetSlotSpec(
                        species = species,
                        form = s.get("form")?.asString?.let { f -> if (f.equals("any", ignoreCase = true)) "any" else CardForms.normalize(f) },
                        rarities = rarities(s.get("rarity"), rarityIds),
                        card = card,
                        weight = s.get("weight")?.asDouble?.also { require(it >= 0) { "weight can't be negative" } },
                    )
                } catch (e: Exception) {
                    throw IllegalArgumentException("slot ${i + 1}: ${e.message}")
                }
            } ?: emptyList()
            val fill = o.getAsJsonObject("fill")
            require(slots.isNotEmpty() || fill != null) { "a set needs \"slots\" or \"fill\"" }
            val levels = o.getAsJsonArray("levels")?.mapIndexed { i, el ->
                val l = el.asJsonObject
                val levelId = l.get("id")?.asString ?: "level_${i + 1}"
                // Rewards are remembered by level id: one made up from the position would move when levels are added.
                require(l.has("id") || !l.has("reward")) { "level ${i + 1} has a reward, so it needs an \"id\"" }
                SetLevel(
                    id = levelId,
                    count = LevelCount.parse(l.get("count")),
                    name = l.get("name")?.asString,
                    reward = l.getAsJsonObject("reward")?.let {
                        try {
                            SetReward.parse(it, boosterIds, rewardCardExists)
                        } catch (e: Exception) {
                            throw IllegalArgumentException("level $levelId reward: ${e.message}")
                        }
                    },
                )
            }?.ifEmpty { null } ?: listOf(SetLevel("complete", LevelCount.All, null, null))
            require(levels.map { it.id }.distinct().size == levels.size) { "two levels have the same id" }
            val mark = o.getAsJsonObject("drop_mark")?.let { m ->
                val chance = m.get("chance")?.asDouble ?: 1.0
                require(chance in 0.0..1.0) { "drop_mark.chance must be between 0 and 1" }
                val weight = m.get("weight")?.asDouble ?: 1.0
                require(weight > 0) { "drop_mark.weight must be above 0" }
                DropMark(DimensionFilter.parse(m), chance, weight)
            }
            return SetDefinition(
                id = id,
                name = o.get("name")?.asString,
                series = o.get("series")?.asString,
                symbol = o.get("symbol")?.asString?.let(ResourceLocation::parse),
                color = o.get("color")?.asString?.let(::parseColor) ?: 0x5A7FB8,
                mode = SetMode.of(o.get("mode")?.asString ?: "slotted"),
                markedOnly = o.get("marked_only")?.asBoolean ?: true,
                slots = slots,
                fill = fill?.selector(),
                fillRarities = fill?.let { rarities(it.get("rarity"), rarityIds) },
                maxRarity = o.get("max_rarity")?.asString?.let(::parseId)?.also { require(it in rarityIds) { "unknown rarity $it" } },
                dropMark = mark,
                levels = levels,
                replaced = o.get("replaced")?.asString?.let(ReplacedCard::of),
            )
        }
    }
}
