package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.economy.EconomyService
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import java.util.Optional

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
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> =
        EconomyService.useLock(level, player, hand) ?: super.use(level, player, hand)

    override fun getTooltipImage(stack: ItemStack): Optional<TooltipComponent> =
        Optional.ofNullable(stack.get(kind.component)?.let { TrainerCardTooltipData(it, kind, CardStatus.of(stack)) })

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val data = stack.get(kind.component) ?: return
        val display = kind.display(data.trainer)
        val rarity = CardDisplayRegistry.rarity(data.rarity)
        val category = categoryText(display?.category ?: kind.defaultCategory)
        val rarityText = Component.empty()
        if (rarity != null && rarity.symbol.isNotEmpty()) rarityText.append(rarity.symbol + " ")
        rarityText.append(CardDisplayRegistry.rarityName(data.rarity))
        // Meta cards lead with what they are; their rarity matters less.
        val header = if (kind == CustomCardKind.META) {
            Component.empty().append(category).append(" · ").append(rarityText)
        } else {
            rarityText.append(" · ").append(category)
        }
        tooltip += header.withStyle { it.withColor(rarity?.color ?: 0xAAAAAA) }
        CardStatusText.statusLine(CardStatus.of(stack))?.let { tooltip += it }
        // The preview prints the description; without it, show it here. A meta card's action says it instead.
        if (!CardStatusText.previewShown() && kind != CustomCardKind.META) {
            display?.description?.forEach { tooltip += textOrKey(it).copy().withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC) }
        }
        if (!CardStatusText.previewShown()) {
            display?.flavor?.forEach { tooltip += textOrKey(it).copy().withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC) }
        }
        // The editor's draft preview: the stack carries the edit's values, which the data would replace.
        val effects = if (CardDisplayRegistry.isDraft(data.trainer)) data.effects else CardValues.custom(data, kind).effects
        val lines = CardStatusText.effectLines(effects, stack) { effect, line ->
            line.withStyle { it.withColor(CardStatusText.effectColor(effect.effect)) }
        }.toMutableList()
        if (kind == CustomCardKind.META) {
            CardDataManager.economy.metaCards[data.trainer]?.let { meta ->
                val action = Component.translatable(
                    "cobbleboosters.meta_action.${meta.action}",
                    meta.steps,
                    meta.foil?.let { CardStatusText.foilName(it.toString()) } ?: "",
                )
                lines += CardStatusText.bulletLine(action, 0xB8E8E0)
            }
        }
        // Effects, then one note saying how the card is used.
        if (lines.isNotEmpty()) {
            tooltip += CardStatusText.divider()
            tooltip += lines
        }
        when (kind) {
            CustomCardKind.TRAINER -> if (lines.isNotEmpty()) {
                val note = if (display?.teamBadge == true) "tooltip.cobbleboosters.card.team_badge" else "tooltip.cobbleboosters.card.active_when_worn"
                tooltip += CardStatusText.note(note)
            }
            CustomCardKind.ITEM -> tooltip += CardStatusText.note("tooltip.cobbleboosters.item_card.hint")
            CustomCardKind.META -> tooltip += CardStatusText.note("tooltip.cobbleboosters.meta_card.hint")
        }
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

        fun create(id: ResourceLocation, kind: CustomCardKind = CustomCardKind.TRAINER): ItemStack? {
            val def = kind.definitions()[id] ?: return null
            return stack(TrainerCardData.of(def), kind)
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
