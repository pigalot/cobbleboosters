package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.world.item.ItemStack

/**
 * Tooltip text for cards: grade, finish, shiny and lock, effects with those applied, dividers and labelled fields.
 *
 * Layout (all card kinds): rarity line, status line, divider, effects (each after a bullet), divider, notes and
 * fields. A divider is a marker line; the client draws it as a rule as wide as the tooltip.
 */
object CardStatusText {
    /** The text of a divider line (a private-use character the client replaces). */
    const val DIVIDER = "\uE000"

    fun divider(): Component = Component.literal(DIVIDER)

    /** "Label: value", the label grey and the value white. */
    fun field(labelKey: String, value: Component): Component =
        Component.translatable(labelKey).withStyle(ChatFormatting.GRAY).append(Component.literal(" ").append(value.copy().withStyle(ChatFormatting.WHITE)))

    /** A dimmed italic note line. */
    fun note(key: String): Component = Component.translatable(key).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC)

    private fun bullet(line: MutableComponent): MutableComponent = Component.literal("\u2726 ").append(line)

    fun foilName(foil: String): Component {
        val id = parseId(foil)
        val fallback = CardDataManager.economy.foils[id]?.name ?: id.path
        return Component.translatableWithFallback("cobbleboosters.foil.${id.namespace}.${id.path}", fallback)
    }

    /** "PSA 9 · Holo · ★ Shiny · 🔒" style line, or null for a plain card. */
    fun statusLine(status: CardStatus): Component? {
        val parts = mutableListOf<Component>()
        if (status.grade > 0) parts += Component.translatable("tooltip.cobbleboosters.card.grade", status.grade).withStyle(ChatFormatting.GOLD)
        if (status.isFoil) {
            val color = CardDataManager.economy.foils[parseId(status.foil)]?.color ?: 0xB8E0FF
            parts += foilName(status.foil).copy().withStyle { it.withColor(color) }
        }
        if (status.shiny) parts += Component.translatable("tooltip.cobbleboosters.card.shiny").withStyle(ChatFormatting.YELLOW)
        if (status.locked) parts += Component.translatable("tooltip.cobbleboosters.card.locked").withStyle(ChatFormatting.RED)
        if (parts.isEmpty()) return null
        val line = Component.empty()
        parts.forEachIndexed { i, p ->
            if (i > 0) line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
            line.append(p)
        }
        return line
    }

    /** Effect lines with the grade/foil/shiny multiplier applied, then foil effects (greyed out if not foil). */
    fun effectLines(effects: List<CardEffect>, stack: ItemStack, style: (CardEffect, MutableComponent) -> Component): List<Component> {
        val status = CardStatus.of(stack)
        val m = CardStatus.multiplier(status)
        val lines = effects.map { e -> style(e, bullet(CardDisplayRegistry.effectLine(e.effect, e.value * m))) }.toMutableList()
        for (e in status.foilEffects) {
            lines += if (status.isFoil) {
                bullet(CardDisplayRegistry.effectLine(e.effect, e.value * m))
                    .append(Component.translatable("tooltip.cobbleboosters.card.foil_effect")).withStyle(ChatFormatting.LIGHT_PURPLE)
            } else {
                bullet(CardDisplayRegistry.effectLine(e.effect, e.value))
                    .append(Component.translatable("tooltip.cobbleboosters.card.needs_foil")).withStyle(ChatFormatting.DARK_GRAY)
            }
        }
        return lines
    }
}
