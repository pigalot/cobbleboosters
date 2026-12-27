package dev.pigalot.cobbleboosters.booster

import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardStatusText
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.GodPack
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.giveOrDrop
import dev.pigalot.cobbleboosters.progress.CardDex
import dev.pigalot.cobbleboosters.progress.ModStats
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResultHolder
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.level.Level
import kotlin.random.Random

/**
 * One item for every booster; [ModComponents.BOOSTER] says which booster definition it opens. Opening rolls the
 * cards on the server and gives them straight away (nothing is held back, so nothing can be lost), then tells the
 * client to show the reveal screen.
 *
 * Datapacks and commands can make any pack: `cobbleboosters:booster_pack[cobbleboosters:booster="cobbleboosters:type_fire"]`.
 */
class BoosterPackItem(properties: Properties) : Item(properties) {

    override fun getName(stack: ItemStack): Component {
        val id = stack.get(ModComponents.BOOSTER) ?: return super.getName(stack)
        return name(id)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResultHolder<ItemStack> {
        val stack = player.getItemInHand(hand)
        if (player !is ServerPlayer) return InteractionResultHolder.sidedSuccess(stack, true)
        val id = stack.get(ModComponents.BOOSTER)?.let { CardDataManager.data.remap.booster(it) }
        val booster = id?.let { CardDataManager.data.boosters[it] }
        if (booster == null) {
            player.displayClientMessage(Component.translatable("message.cobbleboosters.booster.unknown", id.toString()).withStyle(ChatFormatting.RED), true)
            return InteractionResultHolder.fail(stack)
        }
        // A god pack: by the booster's own chance, or always when a God Pack Charm was put on it.
        val charmed = stack.getOrDefault(ModComponents.GOD_PACK, false)
        val godPack = when {
            charmed -> booster.godPack ?: GodPack.DEFAULT
            booster.godPack != null && Random.nextDouble() < booster.godPack.chance -> booster.godPack
            else -> null
        }
        val cards = BoosterOpener(CardDataManager.data, CardDataManager.roller, CardDataManager.economy.metaTrainerCards) {
            dev.pigalot.cobbleboosters.set.SetRegistry.get(it)?.slots
        }
            .open(booster, SpeciesCatalog.all, Random.Default, godPack)
        if (cards.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.cobbleboosters.booster.empty").withStyle(ChatFormatting.RED), true)
            return InteractionResultHolder.fail(stack)
        }
        stack.consume(1, player)
        val items = cards.map(::toStack)
        if (godPack?.shiny == true) {
            items.filter { it.has(ModComponents.CARD) }.forEach { it.set(ModComponents.CARD_STATUS, CardStatus.of(it).copy(shiny = true)) }
        }
        for (item in items) player.giveOrDrop(item.copy())
        ModStats.add(player, ModStats.BOOSTERS_OPENED)
        if (godPack != null) ModStats.add(player, ModStats.GOD_PACKS_OPENED)
        ModStats.add(player, ModStats.CARDS_PULLED, items.size)
        CardDex.TRIGGER.boosterOpened(player, godPack != null)
        level.playSound(null, player.x, player.y, player.z, SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 1f, 1.2f)
        if (ServerPlayNetworking.canSend(player, BoosterRevealPayload.TYPE)) {
            ServerPlayNetworking.send(player, BoosterRevealPayload(booster.id, items, godPack != null))
        }
        return InteractionResultHolder.consume(stack)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        val id = stack.get(ModComponents.BOOSTER) ?: return
        val display = CardDisplayRegistry.booster(id)
        if (display != null) {
            tooltip +=
                CardStatusText.field("tooltip.cobbleboosters.booster.cards_label", Component.literal("${display.cardCount}"))
        }
        if (stack.getOrDefault(ModComponents.GOD_PACK, false)) {
            tooltip += Component.translatable("tooltip.cobbleboosters.booster.god_pack").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
        }
        tooltip += CardStatusText.note("tooltip.cobbleboosters.booster.hint")
        if (flag.isAdvanced) tooltip += Component.literal(id.toString()).withStyle(ChatFormatting.DARK_GRAY)
    }

    companion object {
        fun toStack(card: PulledCard): ItemStack = when (card) {
            is PulledCard.Pokemon -> CardFinishes.pokemonStack(card.card)
            is PulledCard.Trainer -> TrainerCardItem.stack(card.card)
            is PulledCard.Item -> TrainerCardItem.stack(card.card, CustomCardKind.ITEM)
            is PulledCard.Meta -> TrainerCardItem.stack(card.card, CustomCardKind.META)
        }

        fun stack(id: ResourceLocation, count: Int = 1): ItemStack =
            ItemStack(ModItems.BOOSTER_PACK, count).also { it.set(ModComponents.BOOSTER, id) }

        fun name(id: ResourceLocation): Component {
            val fallback = CardDisplayRegistry.booster(id)?.name?.takeIf { it.isNotEmpty() } ?: id.path
            return Component.translatableWithFallback("cobbleboosters.booster.${id.namespace}.${id.path}", fallback)
        }
    }
}

/** Server -> client: the cards (Pokémon and trainer card items) just pulled from a booster, for the reveal screen. */
data class BoosterRevealPayload(val booster: ResourceLocation, val cards: List<ItemStack>, val godPack: Boolean = false) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<BoosterRevealPayload>(parseId("booster_reveal"))
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, BoosterRevealPayload> = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            BoosterRevealPayload::booster,
            ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()),
            BoosterRevealPayload::cards,
            ByteBufCodecs.BOOL,
            BoosterRevealPayload::godPack,
            ::BoosterRevealPayload,
        )
    }
}
