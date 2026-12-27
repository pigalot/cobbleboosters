package dev.pigalot.cobbleboosters.effect

import com.cobblemon.mod.common.api.pokemon.egg.EggGroup
import com.cobblemon.mod.common.api.types.ElementalTypes
import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.core.Holder
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier

/**
 * Effect types: the code side of effects. Data files pick one with `"type"`.
 *
 * Every type in [ACTIVE] is applied by code. Any other type is rejected when data loads, to catch typos.
 */
object EffectTypes {
    /** Vanilla attribute modifier. Params: `attribute`, `operation`. */
    val ATTRIBUTE: ResourceLocation = parseId("attribute")

    /** Potion effect. Params: `effect`. The total value is the level: 1 = level I, 2 = level II (fractions round down). */
    val MOB_EFFECT: ResourceLocation = parseId("mob_effect")

    /** Multiplies Cobblemon catch rate by (1 + total). Optional `elemental_type` limits it to Pokémon of that type. */
    val CATCH_RATE: ResourceLocation = parseId("catch_rate")

    /** Raises the shiny chance of Pokémon generated for the player by (1 + total). Optional `elemental_type`. */
    val SHINY_CHANCE: ResourceLocation = parseId("shiny_chance")

    /** Multiplies EXP the player's Pokémon gain by (1 + total). Optional `elemental_type` (of the Pokémon gaining EXP). */
    val EXPERIENCE: ResourceLocation = parseId("experience")

    /**
     * Chance per lure attempt (config: cooldown) to spawn an extra wild Pokémon near the player, the way Poké
     * Snacks spawn them. Optional `elemental_type` limits it to that type. Lured Pokémon alive at once are capped.
     */
    val SPAWN_LURE: ResourceLocation = parseId("spawn_lure")

    /**
     * Multiplies the chance of card drops (card_drop rules) by (1 + total). Optional `trigger` (capture, defeat,
     * kill) and `elemental_type` (of the Pokémon) limit it.
     */
    val CARD_DROP_CHANCE: ResourceLocation = parseId("card_drop_chance")

    /** Shifts dropped cards towards rarer: each rarity's weight x (1 + total)^rank. Optional `trigger`. */
    val CARD_DROP_LUCK: ResourceLocation = parseId("card_drop_luck")

    /**
     * Chance that a wild Pokémon spawned for the player gets a different size. Param `scale` (required): its size,
     * e.g. 1.5 for Giant, 0.75 for Tiny. Alpha Pokémon keep theirs. Optional `elemental_type`.
     */
    val WILD_SIZE: ResourceLocation = parseId("wild_size")

    /**
     * Levels added to (or, negative, taken from) a wild Pokémon spawned for the player, kept between 1 and Cobblemon's
     * max level. Optional `elemental_type`.
     */
    val WILD_LEVEL: ResourceLocation = parseId("wild_level")

    /**
     * Makes the player's lure spawns rarer: Cobblemon's spawn buckets above common get their weight x (1 + total) per
     * step up (uncommon x1, rare x2, ultra-rare x3 steps). Only for lure spawns. Optional `elemental_type` (counts when a
     * lure of that type fires).
     */
    val LURE_RARITY: ResourceLocation = parseId("lure_rarity")

    // ---- curses: options, in no shipped pool (see Curses) --------------------------------------------------------------

    /** The card can't be taken out of a binder (value 1). */
    val BINDER_LOCK: ResourceLocation = parseId("binder_lock")

    /** Poké Ball throw speed x (1 + total): negative throws shorter. */
    val THROW_POWER: ResourceLocation = parseId("throw_power")

    /** Damage per second while standing in rain. */
    val RAIN_DAMAGE: ResourceLocation = parseId("rain_damage")

    /** Chance per minute, in a thunderstorm, that lightning strikes near the player. */
    val STORM_LIGHTNING: ResourceLocation = parseId("storm_lightning")

    /** Chance that a wild Pokémon spawned for the player has its hidden ability. Optional `elemental_type`. */
    val HIDDEN_ABILITY: ResourceLocation = parseId("hidden_ability")

    /**
     * Chance that a wild Pokémon spawned for the player gets perfect IVs (31) in `count` random stats (default 1).
     * Optional `elemental_type`.
     */
    val PERFECT_IVS: ResourceLocation = parseId("perfect_ivs")

    /** Extra rolls of a defeated wild Pokémon's drop table: 1.3 is one extra roll, plus a 30% chance of another. */
    val WILD_DROPS: ResourceLocation = parseId("wild_drops")

    /** Added to a Poké Rod's lure level when cast (each level is about one more wait tick per tick); fractions are chances. */
    val FISHING_LURE: ResourceLocation = parseId("fishing_lure")

    /** Durability points per minute repaired on worn armour and held items, most damaged first. */
    val GEAR_REPAIR: ResourceLocation = parseId("gear_repair")

    /** Items and experience orbs within this many blocks drift to the player (paused while sneaking). */
    val MAGNET: ResourceLocation = parseId("magnet")

    /**
     * Mega Showdown (optional): the player counts as near a Power Spot, so their Pokémon can Dynamax anywhere (with a
     * Dynamax Band, as usual). Any total above 0 turns it on. See PowerSpot.
     */
    val POWER_SPOT: ResourceLocation = parseId("power_spot")

    /**
     * A Cobblemon Poké Snack (bait) effect on the player's lure spawns, applied by Cobblemon's own bait code. Params:
     * `bait` (a Cobblemon bait effect id, e.g. `cobblemon:ev`), optional `subcategory` (e.g. `spd`, `water_1`,
     * `cobblemon:female`), `card_value` (`chance`, the default: the card's value is the effect's chance, `amount` its
     * value; or `value`: the card's value is the effect's value, `chance` its chance). See SpawnLure.
     */
    val BAIT: ResourceLocation = parseId("bait")

    /**
     * Cobblemon bait effects that act on a spawn. Not here: `rarity_bucket` (Cobblemon handles it apart from the bait
     * code; the `lure_rarity` effect does that job), `bite_time` and `pokemon_chance` (Poké Rods only).
     */
    val BAIT_EFFECTS = setOf(
        "nature", "iv", "ev", "gender_chance", "level_raise", "typing", "egg_group", "shiny_reroll", "mark_chance",
        "drops_reroll", "ha_chance", "alpha_chance", "friendship", "size",
    ).map { ResourceLocation.fromNamespaceAndPath("cobblemon", it) }.toSet()
    private val BAIT_STATS = setOf("hp", "atk", "def", "spa", "spd", "spe")

    /** Checks a bait effect's `subcategory` the way Cobblemon reads it; a typo there would silently stop lure spawns. */
    private fun baitSubcategory(bait: String, sub: ResourceLocation?, cardValue: String, amount: Double?): String? {
        fun need() = "bait $bait needs a \"subcategory\""
        return when (bait) {
            "ev", "iv" -> if (sub == null) {
                need()
            } else if (sub.path !in BAIT_STATS) {
                "bait $bait subcategory must be one of $BAIT_STATS"
            } else {
                null
            }
            "nature" -> if (sub == null) {
                need()
            } else if (sub.path !in BAIT_STATS - "hp") {
                "bait nature subcategory must be one of ${BAIT_STATS - "hp"}"
            } else {
                null
            }
            "gender_chance" -> if (sub?.toString() !in
                setOf("cobblemon:female", "cobblemon:male")
            ) {
                "bait gender_chance subcategory must be cobblemon:female or cobblemon:male"
            } else {
                null
            }
            "egg_group" -> when {
                sub == null -> need()
                EggGroup.fromIdentifier(sub.path) == null -> "unknown egg group ${sub.path}"
                cardValue == "chance" && (amount ?: 0.0) <= 0.0 -> "bait egg_group needs an \"amount\" above 0 (the weight multiplier)"
                else -> null
            }
            "typing" -> when {
                sub == null -> need()
                ElementalTypes.get(sub.path) == null -> "unknown type ${sub.path}"
                cardValue == "chance" && (amount ?: 0.0) <= 0.0 -> "bait typing needs an \"amount\" above 0 (the weight multiplier)"
                else -> null
            }
            else -> null
        }
    }

    // ---- Pokémon effects: only on item cards, they act on the Pokémon in the card's party slot --------------------

    /**
     * In battle (Showdown), for that Pokémon. Param `stat`:
     * - `atk`, `def`, `spa`, `spd`, `spe`: stat x (1 + value)
     * - `accuracy`, `evasion`: accuracy of its moves x (1 + value) / accuracy of moves against it / (1 + value)
     * - `power`: damage it deals x (1 + value); `damage_reduction`: damage it takes x (1 - value)
     * - `crit`: + crit stages; `regen`: heals value x max HP each turn; `quick`: chance to move first in its bracket
     * - `sash`: survives one hit from full HP; `balloon`: immune to Ground moves until hit (value >= 1 turns these on)
     */
    val BATTLE: ResourceLocation = parseId("battle")
    val BATTLE_STATS = setOf("atk", "def", "spa", "spd", "spe", "accuracy", "evasion", "power", "damage_reduction", "crit", "regen", "quick", "sash", "balloon")

    /** EXP that Pokémon gains x (1 + value). */
    val POKEMON_EXPERIENCE: ResourceLocation = parseId("pokemon_experience")

    /** That Pokémon also gains value x the battle EXP the rest of the party gains (an Exp. Share for one Pokémon). */
    val EXP_SHARE: ResourceLocation = parseId("exp_share")

    /** EVs that Pokémon gains x (1 + value). */
    val EV_GAIN: ResourceLocation = parseId("ev_gain")

    /** Friendship that Pokémon gains x (1 + value). */
    val FRIENDSHIP_GAIN: ResourceLocation = parseId("friendship_gain")

    /**
     * Looks only. Param `kind`: `particles` (with `particle`, a particle type id, and optional `count`), `glow`
     * (outline while sent out), or `aspect` (with `aspect`: a Cobblemon aspect a resource pack can use; not saved).
     */
    val COSMETIC: ResourceLocation = parseId("cosmetic")

    /**
     * Riding, while that Pokémon is sent out. Param `stat`: speed, acceleration, skill, stamina or jump. Param `mode`:
     * `multiply` (default; the finished stat x (1 + value), capped by the server's `riding.max_bonus`) or `boost`
     * (value boost points, like Aprijuice, up to the species' maximum). See RideBonuses.
     */
    val RIDE_STAT: ResourceLocation = parseId("ride_stat")
    val RIDE_STATS = setOf("speed", "acceleration", "skill", "stamina", "jump")

    val POKEMON_TYPES: Set<ResourceLocation> = setOf(BATTLE, POKEMON_EXPERIENCE, EXP_SHARE, EV_GAIN, FRIENDSHIP_GAIN, COSMETIC, RIDE_STAT)

    val ACTIVE: Set<ResourceLocation> = setOf(
        ATTRIBUTE,
        MOB_EFFECT,
        CATCH_RATE,
        SHINY_CHANCE,
        EXPERIENCE,
        SPAWN_LURE,
        CARD_DROP_CHANCE,
        CARD_DROP_LUCK,
        WILD_SIZE,
        WILD_LEVEL,
        LURE_RARITY,
        BINDER_LOCK,
        THROW_POWER,
        RAIN_DAMAGE,
        STORM_LIGHTNING,
        HIDDEN_ABILITY,
        PERFECT_IVS,
        WILD_DROPS,
        FISHING_LURE,
        GEAR_REPAIR,
        MAGNET,
        BAIT,
        POWER_SPOT,
    ) + POKEMON_TYPES

    fun isPokemonEffect(type: ResourceLocation) = type in POKEMON_TYPES

    /**
     * Player effects that act on the player themselves (attributes, potions, gear repair, magnet, throw power), as
     * opposed to the Cobblemon side (catching, spawns, EXP, drops). The `effect_limit` config can limit just these.
     */
    val PLAYER_SIDE_TYPES = setOf(ATTRIBUTE, MOB_EFFECT, GEAR_REPAIR, MAGNET, THROW_POWER)

    fun isPlayerSide(type: ResourceLocation) = type in PLAYER_SIDE_TYPES

    /** Checks an effect definition; returns an error message or null. */
    fun validate(def: EffectDefinition): String? = try {
        when (def.type) {
            ATTRIBUTE -> AttributeBinding.of(def).let { null }
            MOB_EFFECT -> mobEffect(def).let { null }
            PERFECT_IVS -> {
                val count = def.params.get("count")
                if (count == null || (count.isJsonPrimitive && count.asJsonPrimitive.isNumber && count.asInt in 1..6)) {
                    null
                } else {
                    "perfect_ivs \"count\" must be a number from 1 to 6"
                }
            }
            CARD_DROP_CHANCE, CARD_DROP_LUCK -> {
                val trigger = def.params.get("trigger")
                if (trigger == null || (trigger.isJsonPrimitive && trigger.asString in setOf("capture", "defeat", "kill"))) {
                    null
                } else {
                    "\"trigger\" must be capture, defeat or kill"
                }
            }
            WILD_SIZE -> {
                val scale = def.params.get("scale")?.asFloat
                if (scale != null && scale > 0) null else "wild_size effect needs \"scale\" above 0"
            }
            BAIT -> {
                val bait = def.params.get("bait")?.asString?.let(ResourceLocation::tryParse)
                val cardValue = def.params.get("card_value")?.asString ?: "chance"
                when {
                    bait == null -> "bait effect needs \"bait\": a Cobblemon bait effect such as cobblemon:ev"
                    bait.namespace == "cobblemon" && bait !in BAIT_EFFECTS ->
                        "Cobblemon bait effect $bait doesn't work on lure spawns (allowed: ${BAIT_EFFECTS.joinToString { it.path }})"
                    cardValue !in setOf("chance", "value") -> "bait \"card_value\" must be chance or value"
                    bait.namespace == "cobblemon" -> baitSubcategory(
                        bait.path,
                        def.params.get("subcategory")?.asString?.let(ResourceLocation::tryParse),
                        cardValue,
                        def.params.get("amount")?.asDouble,
                    )
                    else -> null
                }
            }
            RIDE_STAT -> {
                val stat = def.params.get("stat")?.asString
                val mode = def.params.get("mode")?.asString ?: "multiply"
                when {
                    stat !in RIDE_STATS -> "ride_stat effect needs \"stat\": one of $RIDE_STATS"
                    mode !in setOf("multiply", "boost") -> "ride_stat \"mode\" must be multiply or boost"
                    else -> null
                }
            }
            BATTLE -> {
                val stat = def.params.get("stat")?.asString
                if (stat in BATTLE_STATS) null else "battle effect needs \"stat\": one of $BATTLE_STATS"
            }
            COSMETIC -> when (def.params.get("kind")?.asString) {
                "glow" -> null
                "aspect" -> if (def.params.get("aspect")?.asString.isNullOrBlank()) "cosmetic aspect needs \"aspect\"" else null
                "particles" -> {
                    val id = ResourceLocation.parse(
                        def.params.get("particle")?.asString ?: throw IllegalArgumentException("cosmetic particles need \"particle\"")
                    )
                    val type = BuiltInRegistries.PARTICLE_TYPE.get(id) ?: throw IllegalArgumentException("unknown particle $id")
                    if (type !is SimpleParticleType) "particle $id needs extra options; use a simple particle" else null
                }
                else -> "cosmetic effect needs \"kind\": particles, glow or aspect"
            }
            in ACTIVE -> null
            else -> "unknown effect type ${def.type}"
        }
    } catch (e: Exception) {
        e.message
    }

    fun mobEffect(def: EffectDefinition): Holder<MobEffect> {
        val id = ResourceLocation.parse(def.params.get("effect")?.asString ?: throw IllegalArgumentException("missing \"effect\""))
        return BuiltInRegistries.MOB_EFFECT.getHolder(id).orElseThrow { IllegalArgumentException("unknown mob effect $id") }
    }
}

/**
 * `"type": "cobbleboosters:attribute"` — a vanilla attribute modifier on the player.
 * Params: `attribute` (e.g. `minecraft:generic.movement_speed`) and `operation`
 * (`add_value`, `add_multiplied_base` or `add_multiplied_total`).
 */
data class AttributeBinding(val attribute: Holder<Attribute>, val operation: AttributeModifier.Operation) {
    companion object {
        fun of(def: EffectDefinition): AttributeBinding {
            val id = ResourceLocation.parse(def.params.get("attribute")?.asString ?: throw IllegalArgumentException("missing \"attribute\""))
            val holder = BuiltInRegistries.ATTRIBUTE.getHolder(id).orElseThrow { IllegalArgumentException("unknown attribute $id") }
            val opName = def.params.get("operation")?.asString ?: "add_value"
            val op = AttributeModifier.Operation.entries.firstOrNull { it.serializedName == opName }
                ?: throw IllegalArgumentException("unknown operation $opName")
            return AttributeBinding(holder, op)
        }
    }
}
