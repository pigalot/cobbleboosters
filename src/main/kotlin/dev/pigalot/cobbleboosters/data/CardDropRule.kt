package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation

enum class DropTrigger(val id: String) {
    /** The player catches the Pokémon. */
    CAPTURE("capture"),

    /** The Pokémon faints in a battle against the player (wild, or an NPC trainer's if `include_npc`). */
    DEFEAT("defeat"),

    /** The player kills a wild Pokémon outside battle. */
    KILL("kill");

    companion object {
        fun of(s: String) = entries.firstOrNull { it.id == s } ?: throw IllegalArgumentException("trigger must be capture, defeat or kill")
    }
}

enum class DropDelivery(val id: String) { INVENTORY("inventory"), GROUND("ground") }

/**
 * A chance for a Pokémon to drop its own card. File: `data/<ns>/cobbleboosters/card_drop/<name>.json`.
 * Every rule whose trigger and species match rolls on its own.
 */
data class CardDropRule(
    val id: ResourceLocation,
    val trigger: DropTrigger,
    val chance: Double,
    val selector: SpeciesSelector,
    val multipliers: List<SpeciesWeight>,
    val shinyMultiplier: Double,
    val rarity: BoosterSlot,
    val includeNpc: Boolean,
    val delivery: DropDelivery,
) {
    companion object {
        fun parse(id: ResourceLocation, o: JsonObject, rarityIds: Set<ResourceLocation>): CardDropRule {
            fun rarity(s: String) = parseId(s).also { require(it in rarityIds) { "unknown rarity $it" } }
            val trigger = DropTrigger.of(o.get("trigger")?.asString ?: throw IllegalArgumentException("missing \"trigger\""))
            val chance = o.get("chance")?.asDouble ?: throw IllegalArgumentException("missing \"chance\"")
            require(chance in 0.0..1.0) { "chance must be between 0 and 1" }
            return CardDropRule(
                id = id,
                trigger = trigger,
                chance = chance,
                selector = o.get("species")?.let(SpeciesSelector::parse) ?: SpeciesSelector.Always,
                multipliers = o.getAsJsonArray("chance_multipliers")?.map { w ->
                    val wo = w.asJsonObject
                    SpeciesWeight(SpeciesSelector.parse(wo.get("selector")), wo.get("multiplier")?.asDouble ?: 1.0)
                } ?: emptyList(),
                shinyMultiplier = o.get("shiny_multiplier")?.asDouble ?: 1.0,
                rarity = BoosterSlot(
                    count = 1,
                    rarityWeights = o.getAsJsonObject("rarity")?.entrySet()?.associate { (k, v) -> rarity(k) to v.asInt },
                    minRarity = o.get("min_rarity")?.asString?.let(::rarity),
                    maxRarity = o.get("max_rarity")?.asString?.let(::rarity),
                ),
                includeNpc = o.get("include_npc")?.asBoolean ?: true,
                delivery = o.get("deliver")?.asString?.let { d ->
                    DropDelivery.entries.firstOrNull { it.id == d } ?: throw IllegalArgumentException("deliver must be inventory or ground")
                } ?: if (trigger == DropTrigger.KILL) DropDelivery.GROUND else DropDelivery.INVENTORY,
            )
        }
    }
}
