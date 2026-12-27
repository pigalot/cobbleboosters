package dev.pigalot.cobbleboosters.editor

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.PulledCard
import dev.pigalot.cobbleboosters.booster.SpeciesCatalog
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.set.SetRegistry
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import kotlin.random.Random

/** The editor's admin actions that aren't data edits (each also has a command). */
object AdminTools {
    /** What [find] counts cards by. */
    enum class FindBy { EFFECT, CARD, SET }

    /** How many reachable cards have effect / are card / are marked with set [id] (see CardWalker for "reachable"). */
    fun find(server: MinecraftServer, by: FindBy, id: ResourceLocation): Int {
        var count = 0
        CardWalker.forEach(server) { stack ->
            val match = when (by) {
                FindBy.EFFECT -> {
                    val card = stack.get(ModComponents.CARD)
                    val status = stack.get(ModComponents.CARD_STATUS)
                    card?.effects?.any { it.effect == id } == true ||
                        status?.foilEffects?.any { it.effect == id } == true ||
                        CustomCardKind.entries.any { k -> stack.get(k.component)?.effects?.any { it.effect == id } == true }
                }
                FindBy.CARD -> stack.get(ModComponents.CARD)?.species == id || CustomCardKind.entries.any { stack.get(it.component)?.trainer == id }
                FindBy.SET -> stack.get(ModComponents.CARD)?.set == id
            }
            if (match) count += stack.count
        }
        return count
    }

    /** Opens [booster] [count] times without giving anything: cards by rarity, and how many species came up. */
    fun testBooster(booster: ResourceLocation, count: Int): String? {
        val data = CardDataManager.data
        val def = data.boosters[booster] ?: return null
        val opener = BoosterOpener(data, CardDataManager.roller, CardDataManager.economy.metaTrainerCards) { SetRegistry.get(it)?.slots }
        val rarities = sortedMapOf<String, Int>()
        val species = HashSet<ResourceLocation>()
        var custom = 0
        var cards = 0
        repeat(count) {
            for (pulled in opener.open(def, SpeciesCatalog.all, Random.Default)) {
                cards++
                when (pulled) {
                    is PulledCard.Pokemon -> {
                        species += pulled.card.species
                        rarities.merge(pulled.card.rarity.path, 1, Int::plus)
                    }
                    else -> custom++
                }
            }
        }
        val byRarity = data.rarities.sortedBy { it.order }.mapNotNull { r -> rarities[r.id.path]?.let { "${r.id.path} $it" } }.joinToString(", ")
        return "$count packs, $cards cards ($custom trainer/item/meta), ${species.size} species; $byRarity"
    }

    /**
     * Rerolls the effects of the Pokémon card in [stack] from the current pools, keeping species, rarity, form and set.
     * Returns false for anything else.
     */
    fun reroll(stack: ItemStack): Boolean {
        val card = stack.get(ModComponents.CARD) ?: return false
        val species = PokemonSpecies.getByIdentifier(card.species) ?: return false
        val rarity = CardDataManager.data.raritiesById[card.rarity] ?: return false
        val info = PokemonCardItem.speciesInfo(species).withForm(card.form)
        stack.set(ModComponents.CARD, card.copy(effects = CardDataManager.roller.rollEffects(info, rarity, Random.Default, card.set)))
        return true
    }
}
