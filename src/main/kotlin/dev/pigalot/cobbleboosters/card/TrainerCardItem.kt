package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import java.util.Optional
import kotlin.random.Random

/** One item for every trainer card; [ModComponents.TRAINER_CARD] says which. Goes in the binder's trainer slots. */
class TrainerCardItem(properties: Properties) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val data = stack.get(ModComponents.TRAINER_CARD) ?: return super.getName(stack)
        val color = CardDisplayRegistry.rarity(data.rarity)?.color ?: 0xFFFFFF
        return name(data.trainer).copy().withStyle { it.withColor(color) }
    }

    override fun getTooltipImage(stack: ItemStack): Optional<TooltipComponent> =
        Optional.ofNullable(stack.get(ModComponents.TRAINER_CARD)?.let(::TrainerCardTooltipData))

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val data = stack.get(ModComponents.TRAINER_CARD) ?: return
        val display = CardDisplayRegistry.trainer(data.trainer)
        val rarity = CardDisplayRegistry.rarity(data.rarity)
        val header = Component.empty()
        if (!rarity?.symbol.isNullOrEmpty()) header.append(rarity!!.symbol + " ")
        header.append(CardDisplayRegistry.rarityName(data.rarity)).append(" · ").append(categoryText(display?.category ?: "Trainer"))
        tooltip += header.withStyle { it.withColor(rarity?.color ?: 0xAAAAAA) }
        display?.description?.forEach { tooltip += textOrKey(it).copy().withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC) }
        for (effect in data.effects) {
            tooltip += CardDisplayRegistry.effectLine(effect.effect, effect.value).withStyle(ChatFormatting.BLUE)
        }
        if (flag.isAdvanced) tooltip += Component.literal(data.trainer.toString()).withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        fun name(id: ResourceLocation): Component {
            val fallback = CardDisplayRegistry.trainer(id)?.name?.takeIf { it.isNotEmpty() } ?: id.path
            return Component.translatableWithFallback("cobbleboosters.trainer.${id.namespace}.${id.path}", fallback)
        }

        fun categoryText(category: String): Component =
            Component.translatableWithFallback("cobbleboosters.trainer_category.${category.lowercase().replace(' ', '_')}", category)

        /** Description lines may be lang keys; plain text is shown as is. */
        fun textOrKey(s: String): Component = Component.translatableWithFallback(s, s)

        fun create(id: ResourceLocation, random: Random = Random.Default): ItemStack? {
            val def = CardDataManager.data.trainerCards[id] ?: return null
            return stack(TrainerCardData.roll(def, random))
        }

        fun stack(data: TrainerCardData): ItemStack =
            ItemStack(ModItems.TRAINER_CARD).also { it.set(ModComponents.TRAINER_CARD, data) }
    }
}

/** Tooltip image data for a trainer card (large preview on the client). */
data class TrainerCardTooltipData(val card: TrainerCardData) : TooltipComponent
