package dev.pigalot.cobbleboosters.packtest

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.block.Blocks

/**
 * Pack test only: a wall of item frames holding form cards in front of a player, for a bot's screenshot. Shows which
 * card form groups loaded (Mega Showdown's turn on only with it) and whether each species has the form.
 */
object ShowcaseTools {
    /**
     * Asks Mega Showdown whether a Power Spot is near [player] (its own check, which our mixin answers for the
     * power_spot effect), with and without a binder holding the Power Spot card.
     */
    fun powerSpot(player: ServerPlayer): String {
        val utils = Class.forName("com.github.yajatkaul.mega_showdown.utils.PlayerUtils")
        val method = utils.getMethod("isBlockNearby", ServerPlayer::class.java, TagKey::class.java, Int::class.javaPrimitiveType)
        val tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse("mega_showdown:power_spot"))
        fun near() = method.invoke(null, player, tag, 3) as Boolean
        val slot = AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories
        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        val without = near()
        val card = TrainerCardItem.create(parseId("power_spot"))
            ?: return "cbtest powerspot: no power_spot card (Mega Showdown missing?)"
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        items[BinderMenu.TRAINER_START] = card
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        slot.setItem(0, binder)
        ActiveCardEffects.update(player)
        val with = near()
        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        return "cbtest powerspot: without=$without with=$with"
    }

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
