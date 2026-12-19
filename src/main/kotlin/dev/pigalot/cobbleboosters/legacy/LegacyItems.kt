package dev.pigalot.cobbleboosters.legacy

import com.mojang.serialization.Codec
import com.mojang.serialization.Dynamic
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.resource.ResourceManagerHelper
import net.fabricmc.fabric.api.resource.ResourcePackActivationType
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.ChatFormatting
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level

/**
 * Stand-ins for Cobblemon Cards and Cobblemon Cards Plus items, so a world that had those mods keeps their items (and
 * the data on them) after they are removed. [LegacyConverter] turns them into this mod's items. Registered only when
 * Cobblemon Cards isn't installed.
 */
object LegacyItems {
    const val CARDS = "cobblemon-cards"
    const val PLUS = "cobblecards_plus"

    /** Every item Cobblemon Cards (2.1) and Cards Plus registered, blocks' items included. */
    private val CARDS_ITEMS = listOf(
        "booster_pack", "card", "card_dex", "card_dust", "card_dust_pouch", "card_structure_disk", "champion_ribbon",
        "leather_binder", "iron_binder", "gold_binder", "diamond_binder", "netherite_binder", "master_album",
        "frame_common", "frame_uncommon", "frame_rare", "frame_epic", "frame_legendary", "frame_shiny",
        "god_pack_ticket", "grading_station_bypass", "instant_dex",
        "grading_station", "card_recycler", "card_restorer", "card_dust_sack", "holo_projector", "advanced_holo_projector",
        "mini_holo_projector", "card_cabinet",
    ) + (1..9).map { "booster_pack_gen$it" } + listOf(
        "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground", "flying", "psychic", "bug", "rock", "ghost",
        "dragon", "steel", "fairy", "dark", "normal",
    ).map { "booster_pack_$it" }
    private val PLUS_ITEMS = listOf("card_pack")
    private val SINGLE = setOf("master_album", "card_dex", "instant_dex", "card_structure_disk")

    /** Cobblemon Cards' data components, read back as plain data. */
    var cardData: DataComponentType<Dynamic<*>>? = null
        private set
    var binderContents: DataComponentType<List<ItemStack>>? = null
        private set
    var customBoosterData: DataComponentType<List<ItemStack>>? = null
        private set

    val active get() = cardData != null

    fun register() {
        if (FabricLoader.getInstance().isModLoaded(CARDS)) return
        fun component(path: String) = ResourceLocation.fromNamespaceAndPath(CARDS, path)
        fun dynamic(path: String): DataComponentType<Dynamic<*>> = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            component(path),
            DataComponentType.builder<Dynamic<*>>().persistent(Codec.PASSTHROUGH).networkSynchronized(ByteBufCodecs.fromCodec(Codec.PASSTHROUGH)).build(),
        )
        fun stacks(path: String): DataComponentType<List<ItemStack>> = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            component(path),
            DataComponentType.builder<List<ItemStack>>()
                .persistent(ItemStack.OPTIONAL_CODEC.listOf())
                .networkSynchronized(ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list()))
                .build(),
        )
        cardData = dynamic("card_data")
        dynamic("disk_data")
        binderContents = stacks("binder_contents")
        customBoosterData = stacks("custom_booster_data")

        // Same stack sizes as Cobblemon Cards had: one-of-a-kind items don't stack.
        for (path in CARDS_ITEMS) {
            val props = Item.Properties().stacksTo(
                when {
                    path == "card" || path.endsWith("binder") || path in SINGLE -> 1
                    path == "god_pack_ticket" -> 16
                    else -> 64
                },
            )
            if (path == "netherite_binder") props.fireResistant()
            Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath(CARDS, path), LegacyItem(props))
        }
        // Cards Plus can't be installed without Cobblemon Cards, so its pack is registered here too.
        PLUS_ITEMS.forEach { Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath(PLUS, it), LegacyItem(Item.Properties())) }
        // Its placed blocks too (swapped for ours when their chunk loads).
        LegacyBlocks.register()
        // Cobblemon Cards' accessory slot, with no room: Accessories then still loads what players wore there and hands
        // it back to them (where it converts) instead of dropping it with the unknown slot.
        ResourceManagerHelper.registerBuiltinResourcePack(
            ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "legacy_slot"),
            FabricLoader.getInstance().getModContainer(CobbleBoosters.MOD_ID).get(),
            Component.literal("Cobblemon Cards binder slot"),
            ResourcePackActivationType.ALWAYS_ENABLED,
        ).also { if (!it) CobbleBoosters.LOGGER.warn("Couldn't add the Cobblemon Cards binder slot data pack") }
        CobbleBoosters.LOGGER.info("Cobblemon Cards isn't installed: its items will be converted to CobbleBoosters items")
    }
}

/** An item left from Cobblemon Cards or Cards Plus; it turns into this mod's item in a player's inventory. */
class LegacyItem(properties: Properties) : Item(properties) {
    override fun inventoryTick(stack: ItemStack, level: Level, entity: Entity, slot: Int, selected: Boolean) {
        // Once a second is plenty (and a stand-in that stays, such as a frame, doesn't cost a check every tick).
        if (!level.isClientSide && entity is ServerPlayer && entity.tickCount % 20 == 0) LegacyConverter.queue(entity)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        tooltip += Component.translatable("tooltip.cobbleboosters.legacy").withStyle(ChatFormatting.GRAY)
        tooltip += Component.translatable("tooltip.cobbleboosters.legacy.note").withStyle(ChatFormatting.DARK_GRAY)
    }
}
