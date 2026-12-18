package dev.pigalot.cobbleboosters.client

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.effect.SpawnLure
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.resources.ResourceLocation

/**
 * The card icon after a lured Pokémon's name on its name tag. A lured Pokémon carries the aspect [SpawnLure.ASPECT]
 * until it is caught; Cobblemon syncs aspects, so every client can see it. Off with the client setting `lured_icon`.
 */
object LuredIcon {
    private val FONT = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "icons")
    private const val GLYPH = ""

    @JvmStatic
    fun decorate(label: MutableComponent, entity: PokemonEntity): MutableComponent {
        if (!ClientConfig.current.luredIcon || SpawnLure.ASPECT !in entity.aspects) return label
        val icon = Component.literal(GLYPH).withStyle(Style.EMPTY.withFont(FONT).withColor(0xFFFFFF).withBold(false).withItalic(false))
        return if (label.string.isEmpty()) icon else label.append(Component.literal(" ")).append(icon)
    }
}
