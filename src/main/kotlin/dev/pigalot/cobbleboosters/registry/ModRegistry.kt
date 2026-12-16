package dev.pigalot.cobbleboosters.registry

import dev.pigalot.cobbleboosters.binder.BinderItem
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.parseId
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Rarity
import net.minecraft.world.item.component.ItemContainerContents

object ModComponents {
    val CARD: DataComponentType<CardData> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("card"),
        DataComponentType.builder<CardData>().persistent(CardData.CODEC).networkSynchronized(CardData.STREAM_CODEC).build(),
    )

    val BINDER_CONTENTS: DataComponentType<ItemContainerContents> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("binder_contents"),
        DataComponentType.builder<ItemContainerContents>()
            .persistent(ItemContainerContents.CODEC)
            .networkSynchronized(ItemContainerContents.STREAM_CODEC)
            .cacheEncoding()
            .build(),
    )

    val TRAINER_CARD: DataComponentType<TrainerCardData> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("trainer_card"),
        DataComponentType.builder<TrainerCardData>().persistent(TrainerCardData.CODEC).networkSynchronized(TrainerCardData.STREAM_CODEC).build(),
    )

    val ITEM_CARD: DataComponentType<TrainerCardData> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("item_card"),
        DataComponentType.builder<TrainerCardData>().persistent(TrainerCardData.CODEC).networkSynchronized(TrainerCardData.STREAM_CODEC).build(),
    )

    val META_CARD: DataComponentType<TrainerCardData> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("meta_card"),
        DataComponentType.builder<TrainerCardData>().persistent(TrainerCardData.CODEC).networkSynchronized(TrainerCardData.STREAM_CODEC).build(),
    )

    /** Grade, finish, shiny, locked and foil effects of a card (see CardStatus). */
    val CARD_STATUS: DataComponentType<dev.pigalot.cobbleboosters.card.CardStatus> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("card_status"),
        DataComponentType.builder<dev.pigalot.cobbleboosters.card.CardStatus>()
            .persistent(dev.pigalot.cobbleboosters.card.CardStatus.CODEC)
            .networkSynchronized(dev.pigalot.cobbleboosters.card.CardStatus.STREAM_CODEC).build(),
    )

    /** Binder add-ons applied to a binder (ids from `binder_addon/`). */
    val BINDER_ADDONS: DataComponentType<List<ResourceLocation>> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("binder_addons"),
        DataComponentType.builder<List<ResourceLocation>>()
            .persistent(ResourceLocation.CODEC.listOf())
            .networkSynchronized(ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list())).build(),
    )

    /** Which binder add-on an add-on item is. */
    val BINDER_ADDON: DataComponentType<ResourceLocation> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("binder_addon"),
        DataComponentType.builder<ResourceLocation>().persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC).build(),
    )

    /** A binder's tier id (config `binder_tiers`). */
    val BINDER_TIER: DataComponentType<String> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("binder_tier"),
        DataComponentType.builder<String>().persistent(com.mojang.serialization.Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8).build(),
    )

    /** Which booster definition a booster pack item opens. */
    val BOOSTER: DataComponentType<ResourceLocation> = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        parseId("booster"),
        DataComponentType.builder<ResourceLocation>().persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC).build(),
    )

    fun init() = Unit
}

object ModBlocks {
    private fun props() = net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
        .strength(2.5f).sound(net.minecraft.world.level.block.SoundType.WOOD).noOcclusion()

    val WORKBENCH: dev.pigalot.cobbleboosters.economy.CardWorkbenchBlock = Registry.register(
        BuiltInRegistries.BLOCK,
        parseId("card_workbench"),
        dev.pigalot.cobbleboosters.economy.CardWorkbenchBlock(props()),
    )
    val CABINET: dev.pigalot.cobbleboosters.economy.CardCabinetBlock = Registry.register(
        BuiltInRegistries.BLOCK,
        parseId("card_cabinet"),
        dev.pigalot.cobbleboosters.economy.CardCabinetBlock(props()),
    )

    val WORKBENCH_ITEM: net.minecraft.world.item.BlockItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("card_workbench"),
        net.minecraft.world.item.BlockItem(WORKBENCH, Item.Properties()),
    )
    val CABINET_ITEM: net.minecraft.world.item.BlockItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("card_cabinet"),
        net.minecraft.world.item.BlockItem(CABINET, Item.Properties()),
    )

    fun init() = Unit
}

object ModItems {
    val TRAINER_CARD: TrainerCardItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("trainer_card"),
        TrainerCardItem(Item.Properties().stacksTo(1)),
    )

    val ITEM_CARD: TrainerCardItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("item_card"),
        TrainerCardItem(Item.Properties().stacksTo(1), CustomCardKind.ITEM),
    )

    val META_CARD: TrainerCardItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("meta_card"),
        TrainerCardItem(Item.Properties().stacksTo(16), CustomCardKind.META),
    )

    /** Card Dust: the economy's currency as an item (deposit at the Workbench for your dust balance). */
    val CARD_DUST: Item = Registry.register(BuiltInRegistries.ITEM, parseId("card_dust"), Item(Item.Properties()))

    val BINDER_ADDON: dev.pigalot.cobbleboosters.economy.BinderAddonItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("binder_addon"),
        dev.pigalot.cobbleboosters.economy.BinderAddonItem(Item.Properties().stacksTo(1)),
    )

    val BOOSTER_PACK: BoosterPackItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("booster_pack"),
        BoosterPackItem(Item.Properties().stacksTo(16)),
    )

    val POKEMON_CARD: PokemonCardItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("pokemon_card"),
        PokemonCardItem(Item.Properties().stacksTo(1)),
    )

    val BINDER: BinderItem = Registry.register(
        BuiltInRegistries.ITEM,
        parseId("binder"),
        BinderItem(
            Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON)
                .component(ModComponents.BINDER_CONTENTS, ItemContainerContents.EMPTY)
                .component(ModComponents.BINDER_TIER, "leather"),
        ),
    )

    val TAB: CreativeModeTab = Registry.register(
        BuiltInRegistries.CREATIVE_MODE_TAB,
        parseId("main"),
        FabricItemGroup.builder()
            .title(Component.translatable("itemGroup.cobbleboosters"))
            .icon { ItemStack(BINDER) }
            .displayItems { _, out ->
                // One binder per tier.
                val tiers = CardDisplayRegistry.current.binderTiers.map { it.id }.ifEmpty { listOf("leather") }
                tiers.forEach { tier -> out.accept(ItemStack(BINDER).also { it.set(ModComponents.BINDER_TIER, tier) }) }
                // One pack per loaded booster (from the synced display data, so it works on clients too).
                CardDisplayRegistry.current.boosters.sortedBy { it.id.toString() }.forEach { b ->
                    out.accept(BoosterPackItem.stack(b.id))
                }
                // One of each trainer card, with mid-range effect values.
                CardDisplayRegistry.current.trainers.sortedBy { it.id.toString() }.forEach { t ->
                    out.accept(TrainerCardItem.stack(TrainerCardData(t.id, t.rarity, t.effects)))
                }
                CardDisplayRegistry.current.itemCards.sortedBy { it.id.toString() }.forEach { t ->
                    out.accept(TrainerCardItem.stack(TrainerCardData(t.id, t.rarity, t.effects), CustomCardKind.ITEM))
                }
                // Economy: blocks, dust, meta cards and binder add-ons (economy data is synced to clients).
                out.accept(ModBlocks.WORKBENCH_ITEM)
                out.accept(ModBlocks.CABINET_ITEM)
                out.accept(CARD_DUST)
                val economy = dev.pigalot.cobbleboosters.data.CardDataManager.economy
                economy.metaCards.values.sortedBy { it.id.toString() }.forEach { m ->
                    out.accept(TrainerCardItem.stack(TrainerCardData(m.id, m.card.rarity, emptyList()), CustomCardKind.META))
                }
                economy.addons.keys.sortedBy { it.toString() }.forEach { out.accept(dev.pigalot.cobbleboosters.economy.BinderAddonItem.stack(it)) }
            }
            .build(),
    )

    fun init() = Unit
}

object ModRecipes {
    val BINDER_UPGRADE: net.minecraft.world.item.crafting.RecipeSerializer<dev.pigalot.cobbleboosters.binder.BinderUpgradeRecipe> =
        Registry.register(BuiltInRegistries.RECIPE_SERIALIZER, parseId("binder_upgrade"), dev.pigalot.cobbleboosters.binder.BinderUpgradeRecipe.Serializer)

    fun init() = Unit
}

object ModMenus {
    val WORKBENCH: ExtendedScreenHandlerType<dev.pigalot.cobbleboosters.economy.WorkbenchMenu, dev.pigalot.cobbleboosters.economy.WorkbenchOpenData> =
        Registry.register(
            BuiltInRegistries.MENU,
            parseId("workbench"),
            ExtendedScreenHandlerType(
                { syncId, inventory, data -> dev.pigalot.cobbleboosters.economy.WorkbenchMenu.client(syncId, inventory, data) },
                dev.pigalot.cobbleboosters.economy.WorkbenchOpenData.STREAM_CODEC,
            ),
        )

    val BINDER: ExtendedScreenHandlerType<BinderMenu, BinderOpenData> = Registry.register(
        BuiltInRegistries.MENU,
        parseId("binder"),
        ExtendedScreenHandlerType({ syncId, inventory, data -> BinderMenu.client(syncId, inventory, data) }, BinderOpenData.STREAM_CODEC),
    )

    fun init() = Unit
}
