package dev.pigalot.cobbleboosters.progress

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.Dynamic
import com.mojang.serialization.JsonOps
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.SpeciesSelector
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.advancements.critereon.ContextAwarePredicate
import net.minecraft.advancements.critereon.EntityPredicate
import net.minecraft.advancements.critereon.SimpleCriterionTrigger
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import java.util.Optional

/**
 * The `cobbleboosters:card` advancement trigger. Its conditions pick one event:
 * - `"event": "obtained"` (the default): a Pokémon card reaches the player's inventory. Optional `min_rarity`,
 *   `shiny`, `form` (a form id, a card form group such as `mega`, or `any`) and `species` (a species selector).
 * - `"event": "booster_opened"`: optional `god_pack`.
 * - `"event": "dex"`: the player's Card Dex has at least `count` species, of those matching optional `species`.
 * - `"event": "set_level"`: the player has reached at least `count` card set levels, of those matching optional
 *   `set` and `level` (ids). Checked when a level is reached and on joining, so levels reached earlier count.
 */
class CardTrigger : SimpleCriterionTrigger<CardTrigger.Instance>() {
    override fun codec(): Codec<Instance> = Instance.CODEC

    fun obtained(player: ServerPlayer, card: CardData, status: CardStatus) = trigger(player) { it.conditions.obtained(card, status) }

    fun boosterOpened(player: ServerPlayer, godPack: Boolean) = trigger(player) { it.conditions.booster(godPack) }

    fun dex(player: ServerPlayer, species: Collection<ResourceLocation>) = trigger(player) { it.conditions.dex(species) }

    /** [levels]: every set level the player has reached, as (set, level id). */
    fun setLevels(player: ServerPlayer, levels: Collection<Pair<ResourceLocation, String>>) = trigger(player) { it.conditions.setLevels(levels) }

    class Instance(private val player: Optional<ContextAwarePredicate>, val conditions: Conditions) : SimpleInstance {
        override fun player(): Optional<ContextAwarePredicate> = player

        companion object {
            val CODEC: Codec<Instance> = Codec.PASSTHROUGH.comapFlatMap({ dynamic ->
                val json = dynamic.convert(JsonOps.INSTANCE).value
                try {
                    val o = if (json.isJsonObject) json.asJsonObject else JsonObject()
                    // With the incoming ops (registry access), as vanilla triggers parse it: entity type, item and
                    // biome predicates need the registries.
                    val player = dynamic.get("player").result().map { p ->
                        EntityPredicate.ADVANCEMENT_CODEC.parse(p).getOrThrow { IllegalArgumentException("player: $it") }
                    }
                    DataResult.success(Instance(player, Conditions.parse(o)))
                } catch (e: Exception) {
                    DataResult.error { "cobbleboosters:card: ${e.message}" }
                }
            }, { instance -> Dynamic(JsonOps.INSTANCE, instance.conditions.json as JsonElement) })
        }
    }

    /** Parsed conditions; kept as plain data so they can be unit tested. */
    class Conditions(
        val event: String,
        val minRarity: ResourceLocation?,
        val shiny: Boolean?,
        val form: String?,
        val species: SpeciesSelector?,
        val godPack: Boolean?,
        val count: Int,
        val json: JsonObject,
        val set: ResourceLocation? = null,
        val level: String? = null,
    ) {
        fun setLevels(levels: Collection<Pair<ResourceLocation, String>>): Boolean {
            if (event != SET_LEVEL) return false
            return levels.count { (s, l) -> (set == null || s == set) && (level == null || l == level) } >= count
        }

        fun obtained(card: CardData, status: CardStatus): Boolean {
            if (event != OBTAINED) return false
            if (shiny != null && status.shiny != shiny) return false
            if (minRarity != null) {
                val rarities = CardDataManager.data.raritiesById
                val need = rarities[minRarity]?.order ?: return false
                if ((rarities[card.rarity]?.order ?: -1) < need) return false
            }
            if (form != null && !formMatches(card.form)) return false
            return species == null || info(card.species)?.let { species.test(it.withForm(card.form)) } == true
        }

        private fun formMatches(cardForm: String?): Boolean {
            if (cardForm == null) return false
            if (form == "any" || form == cardForm) return true
            return CardDataManager.economy.cardForms.any { it.id == form && cardForm in it.forms }
        }

        fun booster(godPack: Boolean): Boolean = event == BOOSTER && (this.godPack == null || this.godPack == godPack)

        fun dex(entries: Collection<ResourceLocation>): Boolean {
            if (event != DEX) return false
            val matching = if (species == null) entries.size else entries.count { id -> info(id)?.let(species::test) == true }
            return matching >= count
        }

        private fun info(id: ResourceLocation): SpeciesInfo? =
            PokemonSpecies.getByIdentifier(id)?.let(PokemonCardItem::speciesInfo)

        companion object {
            const val OBTAINED = "obtained"
            const val BOOSTER = "booster_opened"
            const val DEX = "dex"
            const val SET_LEVEL = "set_level"

            fun parse(o: JsonObject): Conditions {
                val event = o.get("event")?.asString ?: OBTAINED
                require(event in setOf(OBTAINED, BOOSTER, DEX, SET_LEVEL)) { "event must be obtained, booster_opened, dex or set_level, not $event" }
                val count = o.get("count")?.asInt ?: 1
                require(count >= 1) { "count must be 1 or more" }
                return Conditions(
                    event = event,
                    minRarity = o.get("min_rarity")?.asString?.let(::parseId),
                    shiny = o.get("shiny")?.asBoolean,
                    form = o.get("form")?.asString,
                    species = o.get("species")?.let(SpeciesSelector::parse),
                    godPack = o.get("god_pack")?.asBoolean,
                    count = count,
                    json = o,
                    set = o.get("set")?.asString?.let(::parseId),
                    level = o.get("level")?.asString,
                )
            }
        }
    }
}
