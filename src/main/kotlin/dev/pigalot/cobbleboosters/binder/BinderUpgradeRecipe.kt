package dev.pigalot.cobbleboosters.binder

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.core.HolderLookup
import net.minecraft.core.NonNullList
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingBookCategory
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.item.crafting.RecipeSerializer
import net.minecraft.world.level.Level

/**
 * Shapeless upgrade: a binder of tier [from] plus [ingredients] -> the same binder (all its cards kept) at tier [to].
 *
 * ```json
 * { "type": "cobbleboosters:binder_upgrade", "from": "leather", "to": "iron",
 *   "ingredients": [ {"item": "minecraft:iron_ingot"}, {"item": "minecraft:iron_ingot"} ] }
 * ```
 */
class BinderUpgradeRecipe(val from: String, val to: String, private val inputs: List<Ingredient>) : CraftingRecipe {

    override fun matches(input: CraftingInput, level: Level): Boolean {
        val items = (0 until input.size()).map(input::getItem).filterNot(ItemStack::isEmpty)
        val binders = items.filter { it.item is BinderItem }
        if (binders.size != 1 || (binders[0].get(ModComponents.BINDER_TIER) ?: BinderTiers.DEFAULT) != from) return false
        val rest = items.filterNot { it.item is BinderItem }.toMutableList()
        if (rest.size != inputs.size) return false
        for (ingredient in inputs) {
            val i = rest.indexOfFirst(ingredient::test)
            if (i < 0) return false
            rest.removeAt(i)
        }
        return true
    }

    override fun assemble(input: CraftingInput, registries: HolderLookup.Provider): ItemStack {
        val binder = (0 until input.size()).map(input::getItem).first { it.item is BinderItem }
        return binder.copyWithCount(1).also { it.set(ModComponents.BINDER_TIER, to) }
    }

    override fun canCraftInDimensions(width: Int, height: Int) = width * height >= inputs.size + 1

    override fun getResultItem(registries: HolderLookup.Provider): ItemStack =
        ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, to) }

    override fun getIngredients(): NonNullList<Ingredient> {
        val list = NonNullList.create<Ingredient>()
        list += Ingredient.of(ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, from) })
        list += inputs
        return list
    }

    override fun category() = CraftingBookCategory.MISC

    override fun getSerializer(): RecipeSerializer<*> = Serializer

    object Serializer : RecipeSerializer<BinderUpgradeRecipe> {
        private val CODEC: MapCodec<BinderUpgradeRecipe> = RecordCodecBuilder.mapCodec { i ->
            i.group(
                Codec.STRING.fieldOf("from").forGetter(BinderUpgradeRecipe::from),
                Codec.STRING.fieldOf("to").forGetter(BinderUpgradeRecipe::to),
                Ingredient.CODEC_NONEMPTY.listOf().fieldOf("ingredients").forGetter { it.inputs },
            ).apply(i, ::BinderUpgradeRecipe)
        }
        private val STREAM: StreamCodec<RegistryFriendlyByteBuf, BinderUpgradeRecipe> = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8,
            BinderUpgradeRecipe::from,
            ByteBufCodecs.STRING_UTF8,
            BinderUpgradeRecipe::to,
            Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list()),
            { it.inputs },
            ::BinderUpgradeRecipe,
        )

        override fun codec() = CODEC
        override fun streamCodec() = STREAM
    }
}
