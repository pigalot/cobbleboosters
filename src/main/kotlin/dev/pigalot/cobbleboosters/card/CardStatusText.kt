package dev.pigalot.cobbleboosters.card

import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.resources.ResourceLocation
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

    /**
     * Whether the large card preview is showing in the tooltip right now (client: config and Shift). The text then
     * leaves out what the preview already shows. Always false on a server, where tooltips aren't built.
     */
    @JvmStatic
    var previewShown: () -> Boolean = { false }

    /** A colour per effect category, shared with the binder screen's Equipped list. */
    fun effectColor(id: ResourceLocation): Int {
        CardDisplayRegistry.perk(id)?.let { return it.color }
        if (CardDisplayRegistry.effect(id)?.curse == true) return CURSE_COLOR
        val type = CardDisplayRegistry.effect(id)?.type?.path ?: id.path
        return when {
            type.contains("catch") || type.contains("shiny") -> 0x7FE0A0
            type == "mob_effect" -> 0xFF8ADF
            type == "attribute" -> 0x8FD3FF
            type.contains("lure") -> 0xFFB86B
            type.contains("card_drop") -> 0xF2D06B
            type.contains("exp") || type.contains("friendship") || type.contains("ev_") -> 0xC9A8FF
            else -> 0xB8E8E0
        }
    }

    /** Colour of curse effects. */
    const val CURSE_COLOR = 0xFF6060

    fun divider(): Component = Component.literal(DIVIDER)

    /** "Label: value", the label grey and the value white. */
    fun field(labelKey: String, value: Component): Component =
        Component.translatable(labelKey).withStyle(ChatFormatting.GRAY).append(Component.literal(" ").append(value.copy().withStyle(ChatFormatting.WHITE)))

    /** An italic note line saying how the card is used. */
    fun note(key: String): Component = Component.translatable(key).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC)

    /** A bulleted line in an effect colour (also used for a meta card's action). */
    fun bulletLine(text: Component, color: Int): Component = bullet(text.copy()).withStyle { it.withColor(color) }

    private fun bullet(line: MutableComponent): MutableComponent = Component.literal("\u2726 ").append(line)

    fun foilName(foil: String): Component {
        val id = parseId(foil)
        val fallback = CardDataManager.economy.foils[id]?.name ?: id.path
        return Component.translatableWithFallback("cobbleboosters.foil.${id.namespace}.${id.path}", fallback)
    }

    /** "PSA 9 · Holo · ★ Shiny · 🔒" style line, or null for a plain card. */
    fun statusLine(status: CardStatus): Component? {
        val parts = mutableListOf<Component>()
        if (status.grade > 0) {
            parts += Component.translatable("tooltip.cobbleboosters.card.grade_label").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(" ${status.grade}").withStyle(ChatFormatting.WHITE))
        }
        if (status.isFoil) {
            val color = CardDataManager.economy.foils[parseId(status.foil)]?.color ?: 0xB8E0FF
            parts += Component.translatable("tooltip.cobbleboosters.card.foil", foilName(status.foil)).withStyle { it.withColor(color) }
        }
        if (status.shiny) parts += Component.translatable("tooltip.cobbleboosters.card.shiny").withStyle(ChatFormatting.YELLOW)
        if (status.locked) parts += Component.translatable("tooltip.cobbleboosters.card.locked").withStyle(ChatFormatting.GRAY)
        if (parts.isEmpty()) return null
        val line = Component.empty()
        parts.forEachIndexed { i, p ->
            if (i > 0) line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
            line.append(p)
        }
        return line
    }

    /**
     * Effect lines with the grade/foil/shiny multiplier applied, then foil effects (greyed out if not foil). A perk shows
     * as its name and level, with its description on the next line.
     */
    fun effectLines(effects: List<CardEffect>, stack: ItemStack, style: (CardEffect, MutableComponent) -> Component): List<Component> {
        val raw = CardStatus.of(stack)
        val status = stack.get(ModComponents.CARD)?.let { CardValues.status(raw, it.rarity) } ?: raw
        val m = CardStatus.multiplier(status) * CardDataManager.economy.formMultiplier(stack.get(ModComponents.CARD)?.form)
        val lines = mutableListOf<Component>()
        for (e in effects) {
            val s = e.scaled(m)
            lines += style(e, bullet(CardDisplayRegistry.effectLine(s.effect, s.value)))
            lines += perkDescription(e)
        }
        for (e in status.foilEffects) {
            lines += if (status.isFoil) {
                val s = e.scaled(m)
                bullet(CardDisplayRegistry.effectLine(s.effect, s.value))
                    .append(Component.translatable("tooltip.cobbleboosters.card.foil_effect")).withStyle(ChatFormatting.LIGHT_PURPLE)
            } else {
                bullet(CardDisplayRegistry.effectLine(e.effect, e.value))
                    .append(Component.translatable("tooltip.cobbleboosters.card.needs_foil")).withStyle(ChatFormatting.DARK_GRAY)
            }
            lines += perkDescription(e)
        }
        return lines
    }

    /** A perk's description, indented under its name and wrapped to a tooltip's width; empty for a plain effect. */
    fun perkDescription(e: CardEffect): List<Component> {
        if (CardDisplayRegistry.perk(e.effect) == null) return emptyList()
        val text = CardDisplayRegistry.perkDescription(e.effect)?.string ?: return emptyList()
        return wrap(text, DESCRIPTION_CHARS).map { Component.literal("   $it").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC) }
    }

    /** Characters per wrapped description line (tooltips don't wrap by themselves). */
    private const val DESCRIPTION_CHARS = 36

    /** Splits [text] into lines of at most [width] characters at spaces (a longer word gets a line of its own). */
    fun wrap(text: String, width: Int): List<String> {
        val lines = mutableListOf<String>()
        var line = StringBuilder()
        for (word in text.split(' ').filter { it.isNotEmpty() }) {
            if (line.isNotEmpty() && line.length + 1 + word.length > width) {
                lines += line.toString()
                line = StringBuilder()
            }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) lines += line.toString()
        return lines
    }
}
