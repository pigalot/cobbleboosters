package dev.pigalot.cobbleboosters.effect

import dev.pigalot.cobbleboosters.data.EffectDefinition
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.core.Holder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.effect.MobEffect
import net.minecraft.world.entity.ai.attributes.Attribute
import net.minecraft.world.entity.ai.attributes.AttributeModifier

/**
 * Effect types: the code side of effects. Data files pick one with `"type"`.
 *
 * A type is *active* when code applies it. Types in [PLANNED] can already be used in data (they roll,
 * show on cards and add up in the binder) but do nothing until their hook is written. Any other type is
 * rejected when data loads, to catch typos.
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

    val PLANNED: Set<ResourceLocation> = emptySet()

    val ACTIVE: Set<ResourceLocation> = setOf(
        ATTRIBUTE, MOB_EFFECT, CATCH_RATE, SHINY_CHANCE, EXPERIENCE, SPAWN_LURE, CARD_DROP_CHANCE, CARD_DROP_LUCK,
    )

    fun isActive(type: ResourceLocation) = type in ACTIVE

    /** Checks an effect definition; returns an error message or null. */
    fun validate(def: EffectDefinition): String? = try {
        when (def.type) {
            ATTRIBUTE -> AttributeBinding.of(def).let { null }
            MOB_EFFECT -> mobEffect(def).let { null }
            in ACTIVE, in PLANNED -> null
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
