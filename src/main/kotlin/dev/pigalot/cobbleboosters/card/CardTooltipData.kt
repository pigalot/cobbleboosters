package dev.pigalot.cobbleboosters.card

import net.minecraft.world.inventory.tooltip.TooltipComponent

/** Tooltip image data for a card; the client turns it into the large card preview. */
data class CardTooltipData(val card: CardData, val status: CardStatus = CardStatus.NONE) : TooltipComponent
