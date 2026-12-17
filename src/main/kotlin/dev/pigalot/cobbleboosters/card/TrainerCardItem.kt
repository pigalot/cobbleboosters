package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import java.util.Optional
import kotlin.random.Random

/**
 * The item for hand-designed cards: trainer cards and item cards (see [CustomCardKind]). The card's data component
 * says which definition it is and holds its rolled effect values.
 */
class TrainerCardItem(properties: Properties, val kind: CustomCardKind = CustomCardKind.TRAINER) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val data = stack.get(kind.component) ?: return super.getName(stack)
        val color = CardDisplayRegistry.rarity(data.rarity)?.color ?: 0xFFFFFF
        return name(data.trainer, kind).copy().withStyle { it.withColor(color) }
    }

    /** Sneak + use: lock or unlock the card (locked cards can't be dusted, merged or traded up). */
    override fun use(level: net.minecraft.world.level.Level, player: net.minecraft.world.entity.player.Player, hand: net.minecraft.world.InteractionHand):
        net.minecraft.world.InteractionResultHolder<ItemStack> =
        dev.pigalot.cobbleboosters.economy.EconomyService.useLock(level, player, hand) ?: super.use(level, player, hand)

    override fun getTooltipImage(stack: ItemStack): Optional<TooltipComponent> =
        Optional.ofNullable(stack.get(kind.component)?.let { TrainerCardTooltipData(it, kind, CardStatus.of(stack)) })

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val data = stack.get(kind.component) ?: return
        val display = kind.display(data.trainer)
        val rarity = CardDisplayRegistry.rarity(data.rarity)
        val header = Component.empty()
        if (rarity != null && rarity.symbol.isNotEmpty()) header.append(rarity.symbol + " ")
        header.append(CardDisplayRegistry.rarityName(data.rarity)).append(" · ").append(categoryText(display?.category ?: kind.defaultCategory))
        tooltip += header.withStyle { it.withColor(rarity?.color ?: 0xAAAAAA) }
        CardStatusText.statusLine(CardStatus.of(stack))?.let { tooltip += it }
        display?.description?.forEach { tooltip += textOrKey(it).copy().withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC) }
        val effects = CardStatusText.effectLines(data.effects, stack) { _, line -> line.withStyle(ChatFormatting.BLUE) }
        if (effects.isNotEmpty()) {
            tooltip += CardStatusText.divider()
            tooltip += effects
        }
        tooltip += CardStatusText.divider()
        when (kind) {
            CustomCardKind.TRAINER -> if (effects.isNotEmpty()) tooltip += CardStatusText.note("tooltip.cobbleboosters.card.active_when_worn")
            CustomCardKind.ITEM -> tooltip += CardStatusText.note("tooltip.cobbleboosters.item_card.active")
            else -> Unit
        }
        if (kind == CustomCardKind.META) {
            dev.pigalot.cobbleboosters.data.CardDataManager.economy.metaCards[data.trainer]?.let { meta ->
                tooltip +=
                    Component.translatable(
                        "cobbleboosters.meta_action.${meta.action}",
                        meta.steps,
                        meta.foil?.let { CardStatusText.foilName(it.toString()) } ?: ""
                    )
                        .withStyle(ChatFormatting.LIGHT_PURPLE)
            }
            tooltip += CardStatusText.note("tooltip.cobbleboosters.meta_card.hint")
        }
        if (kind == CustomCardKind.ITEM) tooltip += CardStatusText.note("tooltip.cobbleboosters.item_card.hint")
        if (flag.isAdvanced) tooltip += Component.literal(data.trainer.toString()).withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        fun name(id: ResourceLocation, kind: CustomCardKind = CustomCardKind.TRAINER): Component {
            val fallback = kind.display(id)?.name?.takeIf { it.isNotEmpty() } ?: id.path
            return Component.translatableWithFallback("${kind.langPrefix}.${id.namespace}.${id.path}", fallback)
        }

        fun categoryText(category: String): Component =
            Component.translatableWithFallback("cobbleboosters.trainer_category.${category.lowercase().replace(' ', '_')}", category)

        /** Description lines may be lang keys; plain text is shown as is. */
        fun textOrKey(s: String): Component = Component.translatableWithFallback(s, s)

        fun create(id: ResourceLocation, kind: CustomCardKind = CustomCardKind.TRAINER, random: Random = Random.Default): ItemStack? {
            val def = kind.definitions()[id] ?: return null
            return stack(TrainerCardData.roll(def, random), kind)
        }

        fun stack(data: TrainerCardData, kind: CustomCardKind = CustomCardKind.TRAINER): ItemStack =
            ItemStack(kind.item).also { it.set(kind.component, data) }
    }
}

/** Tooltip image data for a trainer or item card (large preview on the client). */
data class TrainerCardTooltipData(
    val card: TrainerCardData,
    val kind: CustomCardKind = CustomCardKind.TRAINER,
    val status: CardStatus = CardStatus.NONE,
) : TooltipComponent
