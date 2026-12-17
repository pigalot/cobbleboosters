package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.card.CardStatusText
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component

/**
 * Turns the divider markers in card tooltips ([CardStatusText.DIVIDER]) into thin rules as wide as the tooltip:
 * struck-through spaces, which draw a one-pixel line in the font's own colour. A divider with nothing after it, or
 * two in a row, is dropped.
 */
object TooltipDividers {
    fun apply(lines: MutableList<Component>) {
        val font = Minecraft.getInstance().font
        val isDivider = { c: Component -> c.string == CardStatusText.DIVIDER }
        // Drop doubled and trailing dividers first, so the width is measured on what stays.
        var i = 0
        while (i < lines.size) {
            if (isDivider(lines[i]) && (i == lines.size - 1 || isDivider(lines[i + 1]))) lines.removeAt(i) else i++
        }
        if (lines.none(isDivider)) return
        val widest = lines.filterNot(isDivider).maxOfOrNull { font.width(it) } ?: return
        val space = font.width(" ").coerceAtLeast(1)
        val rule = Component.literal(" ".repeat((widest / space).coerceAtLeast(8))).withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.STRIKETHROUGH)
        for (j in lines.indices) if (isDivider(lines[j])) lines[j] = rule
    }
}
