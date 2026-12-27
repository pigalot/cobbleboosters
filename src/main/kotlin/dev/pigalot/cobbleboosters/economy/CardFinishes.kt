package dev.pigalot.cobbleboosters.economy

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

/** Making card items with their finish: natural foil and shiny rolls, and foil effects. */
object CardFinishes {
    /** A Pokémon card item for [card], rolling a natural foil finish and shiny chance (economy data). */
    fun pokemonStack(card: CardData, random: Random = Random.Default, shiny: Boolean? = null): ItemStack {
        val economy = CardDataManager.economy
        val isShiny = shiny ?: (economy.shiny.chance > 0 && random.nextDouble() < economy.shiny.chance)
        var status = CardStatus(shiny = isShiny)
        naturalFoil(card.rarity, random)?.let { status = withFoil(card, status, it, random) }
        return ItemStack(ModItems.POKEMON_CARD).also {
            it.set(ModComponents.CARD, card)
            if (status != CardStatus.NONE) it.set(ModComponents.CARD_STATUS, status)
        }
    }

    /** A foil type picked by each finish's chance for [rarity] (first that hits), or null. */
    fun naturalFoil(rarity: ResourceLocation, random: Random): ResourceLocation? =
        CardDataManager.economy.foils.values.sortedBy { it.id.toString() }
            .firstOrNull { f -> (f.chance[rarity] ?: 0.0).let { c -> c > 0 && random.nextDouble() < c } }?.id

    /** [status] with foil [foil] applied, rolling that finish's foil-only effects for a Pokémon card. */
    fun withFoil(card: CardData?, status: CardStatus, foil: ResourceLocation, random: Random): CardStatus {
        val type = CardDataManager.economy.foils[foil] ?: return status
        val extra = if (card == null || type.foilEffects <= 0) {
            emptyList()
        } else {
            val species = PokemonSpecies.getByIdentifier(card.species)
            val rarity = CardDataManager.data.raritiesById[card.rarity]
            if (species == null || rarity == null) {
                emptyList()
            } else {
                CardDataManager.roller.rollFoilEffects(
                    PokemonCardItem.speciesInfo(species).withForm(card.form),
                    rarity,
                    type.foilEffects,
                    random,
                    card.effects.map { it.effect }.toSet(),
                    card.set,
                )
            }
        }
        return status.copy(foil = foil.toString(), foilEffects = extra)
    }
}
