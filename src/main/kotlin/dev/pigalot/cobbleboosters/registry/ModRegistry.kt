package dev.pigalot.cobbleboosters.registry

import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import net.minecraft.resources.ResourceLocation
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.data.parseId
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Rarity
import net.minecraft.world.item.component.ItemContainerContents

object ModComponents {
    val CARD: DataComponentType<CardData> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE, parseId("card"),
        DataComponentType.builder<CardData>().persistent(CardData.CODEC).networkSynchronized(CardData.STREAM_CODEC).build(),
    )

    val BINDER_CONTENTS: DataComponentType<ItemContainerContents> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE, parseId("binder_contents"),
        DataComponentType.builder<ItemContainerContents>()
            .persistent(ItemContainerContents.CODEC)
            .networkSynchronized(ItemContainerContents.STREAM_CODEC)
            .cacheEncoding()
            .build(),
    )

    /** Which booster definition a booster pack item opens. */
    val BOOSTER: DataComponentType<ResourceLocation> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE, parseId("booster"),
        DataComponentType.builder<ResourceLocation>().persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC).build(),
    )

    fun init() = Unit
}

object ModItems {
    val BOOSTER_PACK: BoosterPackItem = Registry.register(
        BuiltInRegistries.ITEM, parseId("booster_pack"),
        BoosterPackItem(Item.Properties().stacksTo(16)),
    )

    val POKEMON_CARD: PokemonCardItem = Registry.register(
        BuiltInRegistries.ITEM, parseId("pokemon_card"),
        PokemonCardItem(Item.Properties().stacksTo(1)),
    )

    val BINDER: BinderItem = Registry.register(
        BuiltInRegistries.ITEM, parseId("binder"),
        BinderItem(
            Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
                .component(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY),
        ),
    )

    val TAB: CreativeModeTab = Registry.register(
        BuiltInRegistries.CREATIVE_MODE_TAB, parseId("main"),
        FabricItemGroup.builder()
            .title(Component.translatable("itemGroup.cobbleboosters"))
            .icon { ItemStack(BINDER) }
            .displayItems { _, out ->
                out.accept(BINDER)
                // One pack per loaded booster (from the synced display data, so it works on clients too).
                CardDisplayRegistry.current.boosters.sortedBy { it.id.toString() }.forEach { b ->
                    out.accept(BoosterPackItem.stack(b.id))
                }
            }
            .build(),
    )

    fun init() = Unit
}

object ModMenus {
    val BINDER: ExtendedScreenHandlerType<BinderMenu, Int> = Registry.register(
        BuiltInRegistries.MENU, parseId("binder"),
        ExtendedScreenHandlerType({ syncId, inventory, lockedSlot -> BinderMenu.client(syncId, inventory, lockedSlot) }, ByteBufCodecs.VAR_INT),
    )

    fun init() = Unit
}
