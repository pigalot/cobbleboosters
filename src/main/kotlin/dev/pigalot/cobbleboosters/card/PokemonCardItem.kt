package dev.pigalot.cobbleboosters.card

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.Species
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.Rarity
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.registry.ModComponents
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

    /** Sneak + use: lock or unlock the card (locked cards can't be dusted, merged or traded up). */
    override fun use(level: net.minecraft.world.level.Level, player: net.minecraft.world.entity.player.Player, hand: net.minecraft.world.InteractionHand):
        net.minecraft.world.InteractionResultHolder<ItemStack> =
        dev.pigalot.cobbleboosters.economy.EconomyService.useLock(level, player, hand) ?: super.use(level, player, hand)

    override fun getTooltipImage(stack: ItemStack): java.util.Optional<net.minecraft.world.inventory.tooltip.TooltipComponent> =
        java.util.Optional.ofNullable(stack.get(ModComponents.CARD)?.let { CardTooltipData(it, CardStatus.of(stack)) })

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val data = stack.get(ModComponents.CARD) ?: return
        val rarity = CardDisplayRegistry.rarity(data.rarity)
        val rarityLine = Component.empty()
        if (rarity != null && rarity.symbol.isNotEmpty()) rarityLine.append(rarity.symbol + " ")
        rarityLine.append(CardDisplayRegistry.rarityName(data.rarity))
        tooltip += rarityLine.withStyle { it.withColor(rarity?.color ?: 0xAAAAAA) }
        CardStatusText.statusLine(CardStatus.of(stack))?.let { tooltip += it }

        val effects = CardStatusText.effectLines(CardValues.card(data).effects, stack) { effect, line ->
            if (CardDisplayRegistry.isActive(effect.effect)) {
                line.withStyle { it.withColor(CardStatusText.effectColor(effect.effect)) }
            } else {
                line.append(Component.translatable("tooltip.cobbleboosters.effect_inactive")).withStyle(ChatFormatting.DARK_GRAY)
            }
        }
        // Effects, then the note that explains them.
        if (effects.isNotEmpty()) {
            tooltip += CardStatusText.divider()
            tooltip += effects
            tooltip += CardStatusText.note("tooltip.cobbleboosters.card.active_when_worn")
        }
        // Number and types are on the preview; without it, say them here.
        if (!CardStatusText.previewShown()) {
            PokemonSpecies.getByIdentifier(data.species)?.let { species ->
                val types = species.types.joinToString(" / ") { it.displayName.string }
                tooltip += Component.literal("#%03d · %s".format(species.nationalPokedexNumber, types)).withStyle(ChatFormatting.GRAY)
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
            return dev.pigalot.cobbleboosters.economy.CardFinishes.pokemonStack(data, random)
        }
    }
}
