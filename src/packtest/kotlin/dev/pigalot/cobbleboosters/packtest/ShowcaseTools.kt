package dev.pigalot.cobbleboosters.packtest

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks

/**
 * Pack test only: a wall of item frames holding form cards in front of a player, for a bot's screenshot. Shows which
 * card form groups loaded (Mega Showdown's turn on only with it) and whether each species has the form.
 */
object ShowcaseTools {
    private val CARDS = listOf(
        "charizard" to "megax",
        "venusaur" to "mega",
        "charizard" to "gmax",
        "groudon" to "primal",
        "gengar" to "mega",
        "lucario" to "mega",
        "pikachu" to "gmax",
        "vulpix" to "alola",
    )

    fun showcase(player: ServerPlayer): String {
        val level = player.serverLevel()
        val base = player.blockPosition()
        // A wall 3 blocks north, the player facing it, frames on its south face.
        val wallZ = base.z - 3
        for (x in -3..4) {
            for (y in 0..3) {
                level.setBlock(BlockPos(base.x + x, base.y + y, wallZ), Blocks.SMOOTH_STONE.defaultBlockState(), 3)
                for (z in wallZ + 1..base.z + 1) level.setBlock(BlockPos(base.x + x, base.y + y, z), Blocks.AIR.defaultBlockState(), 3)
            }
        }
        player.teleportTo(level, base.x.toDouble(), base.y.toDouble(), base.z + 0.5, 180f, -8f)
        val notes = mutableListOf<String>()
        CARDS.forEachIndexed { i, (name, form) ->
            val species = ResourceLocation.fromNamespaceAndPath("cobblemon", name)
            val has = PokemonSpecies.getByIdentifier(species)?.forms?.any { it.formOnlyShowdownId() == form } == true
            notes += "$name/$form=${if (has) "yes" else "NO"}"
            val card = CardValues.card(CardData(species, parseId("ultra_rare"), emptyList(), form))
            val stack = ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, card) }
            val pos = BlockPos(base.x - 2 + (i % 4), base.y + 2 - (i / 4), wallZ + 1)
            val frame = ItemFrame(level, pos, Direction.SOUTH)
            frame.setItem(stack, false)
            level.addFreshEntity(frame)
            notes += CardForms.name(card).string
        }
        val groups = CardDataManager.economy.cardForms.map { "${it.id}:${it.chance}" }
        return "cbtest showcase: groups=$groups cards=$notes"
    }
}
