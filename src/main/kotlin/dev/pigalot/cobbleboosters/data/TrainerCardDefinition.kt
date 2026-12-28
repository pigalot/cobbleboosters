package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import net.minecraft.resources.ResourceLocation
import java.util.UUID

/** One effect on a trainer or item card, at a fixed value. */
data class TrainerEffect(val effect: ResourceLocation, val value: Double, val gate: SetGate? = null)

/**
 * A trainer card: a hand-designed card with fixed effect values, worn in the binder's trainer slots.
 * File: `data/<ns>/cobbleboosters/trainer_card/<name>.json`.
 *
 * @property category free text shown on the card, e.g. "Supporter", "Item", "Stadium".
 * @property description lines shown on the card and tooltip (plain text, or lang keys if they exist).
 * @property weight how likely it is to be picked for a trainer slot in boosters.
 * @property icon item drawn as the card's art when no art image is provided.
 * @property player a player (name or UUID) whose skin is the card's art instead, as a 3D figure, or just the head
 *   with [playerHead].
 * @property flavor flavour text: italic lines under the description, on the card and tooltip (text or lang keys).
 * @property teamBadge a trainer card whose effects also count for the wearer's online party teammates.
 * @property defeatDrop for a card about a player: when that player loses a battle to other players, each winner gets
 *   this card with this chance (see PlayerCardDrops).
 */
data class TrainerCardDefinition(
    val id: ResourceLocation,
    val name: String?,
    val category: String,
    val description: List<String>,
    val rarity: ResourceLocation,
    val effects: List<TrainerEffect>,
    val weight: Int,
    val color: Int,
    val icon: ResourceLocation?,
    val player: String? = null,
    val playerHead: Boolean = false,
    val defeatDrop: DefeatDrop? = null,
    val flavor: List<String> = emptyList(),
    val teamBadge: Boolean = false,
) {
    /** [chance] per winner; the same loser and winner can't drop this card again for [cooldownMinutes]. */
    data class DefeatDrop(val chance: Double, val cooldownMinutes: Int)

    companion object {
        private val PLAYER_NAME = Regex("[A-Za-z0-9_]{1,16}")

        /** Minutes before the same loser and winner can drop the same card again (stops two friends farming it). */
        const val DEFAULT_DROP_COOLDOWN = 60

        /** A team badge's category when the file doesn't set one. */
        const val TEAM_BADGE_CATEGORY = "Team Badge"

        /** A year: long enough for any use, and far from overflowing. */
        const val MAX_DROP_COOLDOWN = 525_600

        fun parse(
            id: ResourceLocation,
            o: JsonObject,
            rarityIds: Set<ResourceLocation>,
            effectIds: Set<ResourceLocation>,
            perks: Map<ResourceLocation, PerkDefinition> = emptyMap(),
            defaultCategory: String = "Trainer",
        ): TrainerCardDefinition {
            val rarity = parseId(o.get("rarity")?.asString ?: "common").also { require(it in rarityIds) { "unknown rarity $it" } }
            val effects = o.getAsJsonArray("effects")?.mapIndexed { i, el ->
                located("effect", i) {
                    val e = el.asJsonObject
                    // A perk at a set level: {"perk": "fire_rate_up", "level": 2}.
                    e.get("perk")?.asString?.let { name ->
                        val perk = perks[parseId(name)] ?: throw IllegalArgumentException("unknown perk ${parseId(name)}")
                        val level = e.get("level")?.asInt ?: 1
                        require(level in 1..perk.maxLevel) { "perk ${perk.id} level must be between 1 and ${perk.maxLevel}" }
                        // A perk can be tied to a set too: it is on or off, it doesn't scale.
                        val gate = e.get("set")?.let(SetGate::parse)?.also { require(it.set != null) { "\"own\" sets are for Pokémon cards only" } }
                        return@mapIndexed TrainerEffect(perk.id, level.toDouble(), gate)
                    }
                    val effect = parseId(e.get("effect")?.asString ?: throw IllegalArgumentException("effect entry missing \"effect\""))
                    require(effect in effectIds) { "unknown effect $effect" }
                    // A legacy [min, max] range counts as its midpoint: values are fixed.
                    val r = parseRange(e.get("value") ?: throw IllegalArgumentException("effect $effect missing \"value\""))
                    val gate = e.get("set")?.let(SetGate::parse)?.also { require(it.set != null) { "\"own\" sets are for Pokémon cards only" } }
                    TrainerEffect(effect, Math.round((r.start + r.endInclusive) / 2 * 10_000) / 10_000.0, gate)
                }
            } ?: emptyList()
            return TrainerCardDefinition(
                id = id,
                name = o.get("name")?.asString ?: o.get("player")?.asString?.takeIf { PLAYER_NAME.matches(it.trim()) }?.trim(),
                category = o.get("category")?.asString ?: if (o.get("team_badge")?.asBoolean == true) TEAM_BADGE_CATEGORY else defaultCategory,
                description = when (val d = o.get("description")) {
                    null -> emptyList()
                    else -> if (d.isJsonArray) d.asJsonArray.map { it.asString } else listOf(d.asString)
                },
                flavor = when (val f = o.get("flavor")) {
                    null -> emptyList()
                    else -> if (f.isJsonArray) f.asJsonArray.map { it.asString } else listOf(f.asString)
                },
                teamBadge = o.get("team_badge")?.asBoolean ?: false,
                rarity = rarity,
                effects = effects,
                weight = o.get("weight")?.asInt ?: 10,
                color = o.get("color")?.asString?.let(::parseColor) ?: 0x8FA3B8,
                icon = o.get("icon")?.asString?.let(ResourceLocation::parse),
                player = o.get("player")?.asString?.trim()?.also {
                    require(PLAYER_NAME.matches(it) || runCatching { UUID.fromString(it) }.isSuccess) {
                        "player must be a Minecraft name (up to 16 letters, digits or _) or a UUID, not \"$it\""
                    }
                },
                defeatDrop = o.get("defeat_drop")?.let { d ->
                    require(o.has("player")) { "defeat_drop needs \"player\": the player whose defeat drops the card" }
                    val obj = if (d.isJsonObject) d.asJsonObject else null
                    require(obj == null || obj.has("chance")) { "defeat_drop needs \"chance\"" }
                    fun number(e: JsonElement?, name: String): Double? {
                        if (e == null) return null
                        require(e.isJsonPrimitive && e.asJsonPrimitive.isNumber) { "defeat_drop $name must be a number" }
                        return e.asDouble
                    }
                    val chance = if (obj != null) number(obj.get("chance"), "chance")!! else number(d, "chance")!!
                    require(chance in 0.0..1.0) { "defeat_drop chance must be between 0 and 1" }
                    val cooldown = number(obj?.get("cooldown_minutes"), "cooldown_minutes") ?: DEFAULT_DROP_COOLDOWN.toDouble()
                    require(cooldown in 0.0..MAX_DROP_COOLDOWN.toDouble() && cooldown == Math.floor(cooldown)) {
                        "defeat_drop cooldown_minutes must be a whole number from 0 to $MAX_DROP_COOLDOWN"
                    }
                    DefeatDrop(chance, cooldown.toInt())
                },
                playerHead = when (val art = o.get("player_art")?.asString ?: "body") {
                    "body" -> false
                    "head" -> true
                    else -> throw IllegalArgumentException("player_art must be body or head, not \"$art\"")
                },
            )
        }
    }
}
