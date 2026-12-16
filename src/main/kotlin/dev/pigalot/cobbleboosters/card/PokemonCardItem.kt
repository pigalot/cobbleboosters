package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import kotlin.random.Random

/** One item for every basic Pokémon card; the species, rarity and effects live in [ModComponents.CARD]. */
class PokemonCardItem(properties: Properties) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val data = stack.get(ModComponents.CARD) ?: return super.getName(stack)
        val speciesName = PokemonSpecies.getByIdentifier(data.species)?.translatedName
            ?: Component.literal(data.species.path)
        val color = CardDisplayRegistry.rarity(data.rarity)?.color ?: 0xFFFFFF
        return Component.translatable("item.cobbleboosters.pokemon_card.named", speciesName)
            .withStyle { it.withColor(color) }
    }

    override fun getTooltipImage(stack: ItemStack): java.util.Optional<net.minecraft.world.inventory.tooltip.TooltipComponent> =
        java.util.Optional.ofNullable(stack.get(ModComponents.CARD)?.let(::CardTooltipData))

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val data = stack.get(ModComponents.CARD) ?: return
        val rarity = CardDisplayRegistry.rarity(data.rarity)
        val rarityLine = Component.empty()
        if (!rarity?.symbol.isNullOrEmpty()) rarityLine.append(rarity!!.symbol + " ")
        rarityLine.append(CardDisplayRegistry.rarityName(data.rarity))
        tooltip += rarityLine.withStyle { it.withColor(rarity?.color ?: 0xAAAAAA) }

        for (effect in data.effects) {
            val line = CardDisplayRegistry.effectLine(effect.effect, effect.value)
            tooltip += if (CardDisplayRegistry.isActive(effect.effect)) {
                line.withStyle(ChatFormatting.BLUE)
            } else {
                line.append(Component.translatable("tooltip.cobbleboosters.effect_inactive")).withStyle(ChatFormatting.DARK_GRAY)
            }
        }
        if (flag.isAdvanced) {
            tooltip += Component.literal(data.species.toString()).withStyle(ChatFormatting.DARK_GRAY)
        }
    }

    companion object {
        fun speciesInfo(species: Species) = SpeciesInfo(
            id = species.resourceIdentifier.toString(),
            types = species.types.map { it.showdownId }.toSet(),
            labels = species.labels.map { it.lowercase() }.toSet(),
            eggGroups = species.eggGroups.map { it.name.lowercase() }.toSet(),
        )

        /** Rolls a new card for [species]. Returns null if no rarities are loaded. */
        fun create(species: Species, random: Random = Random.Default, rarity: Rarity? = null): ItemStack? {
            val data = CardDataManager.roller.roll(speciesInfo(species), species.resourceIdentifier, random, rarity)
                ?: return null
            return ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, data) }
        }
    }
}
