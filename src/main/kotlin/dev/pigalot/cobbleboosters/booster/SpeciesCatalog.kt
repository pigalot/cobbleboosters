package dev.pigalot.cobbleboosters.booster

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.card.PokemonCardItem

/** Every implemented Cobblemon species as a [SpeciesEntry], cached until [invalidate] (data reload). */
object SpeciesCatalog {
    @Volatile
    private var cached: List<SpeciesEntry>? = null

    val all: List<SpeciesEntry>
        get() = cached ?: PokemonSpecies.implemented.map { s ->
            SpeciesEntry(s.resourceIdentifier, s.nationalPokedexNumber, PokemonCardItem.speciesInfo(s))
        }.also { if (it.isNotEmpty()) cached = it }

    fun invalidate() {
        cached = null
    }
}
