package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.FormData
import com.google.gson.JsonObject
import dev.pigalot.cobbleboosters.data.parseId
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation

/**
 * A group of Cobblemon forms cards can come in (`card_forms` in `economy/default.json`), such as regional forms or
 * megas. A card rolled for a species that has forms in a group gets one of them with [chance], if its rarity is in
 * [minRarity]..[maxRarity]. Its effects use the form's types and are worth [effectMultiplier] times as much.
 */
data class CardFormGroup(
    val id: String,
    val forms: Set<String>,
    val chance: Double,
    val minRarity: ResourceLocation? = null,
    val maxRarity: ResourceLocation? = null,
    val effectMultiplier: Double = 1.0,
)

object CardForms {
    /** A form id as Showdown writes it: lower case letters and digits only (null for none). */
    fun normalize(form: String?): String? = form?.lowercase()?.filter { it in 'a'..'z' || it in '0'..'9' }?.ifEmpty { null }

    /** Whether a mod is installed; false where there is no Fabric Loader (unit tests). */
    private fun installed(mod: String): Boolean = runCatching { FabricLoader.getInstance().isModLoaded(mod) }.getOrDefault(false)

    /**
     * Parses `card_forms`: group name to `{ "forms": [...], "chance", "min_rarity", "max_rarity", "effect_multiplier",
     * "requires" }`. A group whose `requires` (a mod id, or a list that must all be installed) isn't met rolls no new
     * cards (chance 0) but keeps its multiplier, so it can ship on for packs with that mod (Mega Showdown's models).
     */
    fun parse(
        o: JsonObject?,
        rarities: Set<ResourceLocation>,
        errors: MutableList<String>,
        modLoaded: (String) -> Boolean = ::installed,
    ): List<CardFormGroup> =
        o?.entrySet()?.mapNotNull { (name, v) ->
            try {
                val g = v.asJsonObject
                fun rarity(key: String) = g.get(key)?.asString?.let(::parseId)?.also { require(it in rarities) { "$key: unknown rarity $it" } }
                val forms = g.getAsJsonArray("forms")?.mapNotNull { normalize(it.asString) }?.toSet()
                    ?: throw IllegalArgumentException("missing \"forms\"")
                val chance = g.get("chance")?.asDouble ?: throw IllegalArgumentException("missing \"chance\"")
                require(chance in 0.0..1.0) { "chance must be between 0 and 1" }
                // Without the mods it needs, no new card takes these forms; cards that already have one keep its
                // multiplier (Cobblemon Cards' Mega cards convert to them even without Mega Showdown).
                val requires = g.get("requires")?.let { req -> if (req.isJsonArray) req.asJsonArray.map { it.asString } else listOf(req.asString) }.orEmpty()
                CardFormGroup(
                    id = name,
                    forms = forms,
                    chance = if (requires.all(modLoaded)) chance else 0.0,
                    minRarity = rarity("min_rarity"),
                    maxRarity = rarity("max_rarity"),
                    effectMultiplier = (g.get("effect_multiplier")?.asDouble ?: 1.0).coerceAtLeast(0.0),
                )
            } catch (e: Exception) {
                errors += "card_forms.$name: ${e.message}"
                null
            }
        } ?: emptyList()

    /** The Cobblemon form [form] of [species], or null (base form, unknown species or form). */
    fun formData(species: ResourceLocation, form: String?): FormData? {
        if (form == null) return null
        return PokemonSpecies.getByIdentifier(species)?.forms?.firstOrNull { it.formOnlyShowdownId() == form }
    }

    /**
     * The card's Pokémon name: the species, or for a form the lang key `cobbleboosters.form.<form>` ("Alolan %s"),
     * falling back to "Species (Form)".
     */
    fun name(card: CardData): Component {
        val species = PokemonSpecies.getByIdentifier(card.species)
        val base: Component = species?.translatedName ?: Component.literal(card.species.path)
        val form = card.form ?: return base
        val formName = formData(card.species, form)?.name ?: form
        return Component.translatableWithFallback("cobbleboosters.form.$form", "%s (${formName.replace("%", "%%")})", base)
    }
}
