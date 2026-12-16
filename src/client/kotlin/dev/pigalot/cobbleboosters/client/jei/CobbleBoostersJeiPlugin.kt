package dev.pigalot.cobbleboosters.client.jei

import dev.pigalot.cobbleboosters.binder.BinderUpgradeRecipe
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import mezz.jei.api.IModPlugin
import mezz.jei.api.constants.VanillaTypes
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder
import mezz.jei.api.gui.ingredient.ICraftingGridHelper
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter
import mezz.jei.api.ingredients.subtypes.UidContext
import mezz.jei.api.recipe.IFocusGroup
import mezz.jei.api.recipe.category.extensions.vanilla.crafting.ICraftingCategoryExtension
import mezz.jei.api.registration.IExtraIngredientRegistration
import mezz.jei.api.registration.ISubtypeRegistration
import mezz.jei.api.registration.IVanillaCategoryExtensionRegistration
import mezz.jei.api.runtime.IJeiRuntime
import net.minecraft.core.component.DataComponentType
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder

/**
 * JEI support (loaded only when JEI is installed).
 *
 * - Binder tiers, binder add-ons, booster packs and meta cards are separate JEI entries (one item each, told apart by
 *   a data component). Pokémon, trainer and item cards stay one entry each: there are too many rolled variants.
 * - Binder upgrade recipes show in the crafting view as "binder of tier X + materials = binder of tier Y".
 * - The binder tiers and add-ons come from the server and can arrive after JEI has built its list, so they are also
 *   added when that data arrives ([addLateIngredients], called from the client's sync handlers).
 */
object CobbleBoostersJeiPlugin : IModPlugin {
    override fun getPluginUid(): ResourceLocation = parseId("jei")

    private fun <T : Any> byComponent(component: DataComponentType<T>) = object : ISubtypeInterpreter<ItemStack> {
        override fun getSubtypeData(stack: ItemStack, context: UidContext): Any? = stack.get(component)

        // Deprecated in JEI but still abstract, so it has to be implemented.
        @Suppress("OVERRIDE_DEPRECATION")
        override fun getLegacyStringSubtypeInfo(stack: ItemStack, context: UidContext): String = stack.get(component)?.toString() ?: ""
    }

    private fun metaId(stack: ItemStack) = stack.get(ModComponents.META_CARD)?.trainer

    override fun registerItemSubtypes(registration: ISubtypeRegistration) {
        registration.registerSubtypeInterpreter(ModItems.BINDER, byComponent(ModComponents.BINDER_TIER))
        registration.registerSubtypeInterpreter(ModItems.BINDER_ADDON, byComponent(ModComponents.BINDER_ADDON))
        registration.registerSubtypeInterpreter(ModItems.BOOSTER_PACK, byComponent(ModComponents.BOOSTER))
        registration.registerSubtypeInterpreter(
            ModItems.META_CARD,
            object : ISubtypeInterpreter<ItemStack> {
                override fun getSubtypeData(stack: ItemStack, context: UidContext): Any? = metaId(stack)

                // Deprecated in JEI but still abstract, so it has to be implemented.
                @Suppress("OVERRIDE_DEPRECATION")
                override fun getLegacyStringSubtypeInfo(stack: ItemStack, context: UidContext): String = metaId(stack)?.toString() ?: ""
            },
        )
    }

    /** One stack per binder tier, add-on, booster and meta card in the data this client has. */
    fun variantStacks(): List<ItemStack> {
        val display = CardDisplayRegistry.current
        val economy = CardDataManager.economy
        return buildList {
            display.binderTiers.forEach { tier -> add(binder(tier.id)) }
            economy.addons.keys.sortedBy { it.toString() }.forEach { add(BinderAddonItem.stack(it)) }
            display.boosters.sortedBy { it.id.toString() }.forEach { add(BoosterPackItem.stack(it.id)) }
            economy.metaCards.values.sortedBy { it.id.toString() }.forEach {
                add(TrainerCardItem.stack(TrainerCardData(it.id, it.card.rarity, emptyList()), CustomCardKind.META))
            }
        }
    }

    private fun binder(tier: String) = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, tier) }

    override fun registerExtraIngredients(registration: IExtraIngredientRegistration) {
        registration.addExtraItemStacks(variantStacks())
    }

    override fun registerVanillaCategoryExtensions(registration: IVanillaCategoryExtensionRegistration) {
        registration.craftingCategory.addExtension(
            BinderUpgradeRecipe::class.java,
            object : ICraftingCategoryExtension<BinderUpgradeRecipe> {
                override fun setRecipe(
                    recipeHolder: RecipeHolder<BinderUpgradeRecipe>,
                    builder: IRecipeLayoutBuilder,
                    craftingGridHelper: ICraftingGridHelper,
                    focuses: IFocusGroup,
                ) {
                    val recipe = recipeHolder.value()
                    val inputs = listOf(listOf(binder(recipe.from))) + recipe.inputs.map { it.items.toList() }
                    craftingGridHelper.createAndSetInputs(builder, inputs, 0, 0)
                    craftingGridHelper.createAndSetOutputs(builder, listOf(binder(recipe.to)))
                }
            },
        )
    }

    private var runtime: IJeiRuntime? = null
    private val added = HashSet<String>()

    override fun onRuntimeAvailable(jeiRuntime: IJeiRuntime) {
        runtime = jeiRuntime
        added.clear()
        addLateIngredients()
    }

    override fun onRuntimeUnavailable() {
        runtime = null
    }

    /** Adds variant stacks JEI doesn't have yet (the server's data can arrive after JEI starts). */
    fun addLateIngredients() {
        val manager = runtime?.ingredientManager ?: return
        val helper = manager.getIngredientHelper(VanillaTypes.ITEM_STACK)
        val known = manager.getAllItemStacks().map { helper.getUid(it, UidContext.Ingredient).toString() }.toSet()
        val missing = variantStacks().filter { stack ->
            val uid = helper.getUid(stack, UidContext.Ingredient).toString()
            uid !in known && added.add(uid)
        }
        if (missing.isNotEmpty()) manager.addIngredientsAtRuntime(VanillaTypes.ITEM_STACK, missing)
    }
}
