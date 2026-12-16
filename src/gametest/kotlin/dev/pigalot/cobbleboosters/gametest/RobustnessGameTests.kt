package dev.pigalot.cobbleboosters.gametest

import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.collection.CollectionChunkPayload
import dev.pigalot.cobbleboosters.collection.CollectionDeltaPayload
import dev.pigalot.cobbleboosters.collection.CollectionMirror
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.data.CardDisplaySyncPayload
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomySyncPayload
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.PartyCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.netty.buffer.Unpooled
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import java.util.UUID
import kotlin.math.abs

/** Network sizes, client copies staying in step with the server, and caches that must notice changes. */
class RobustnessGameTests : FabricGameTest {

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    /** A card as heavy as the game makes them: three effects, a finish with two foil effects, grade, shiny. */
    private fun heavyCard(species: String): ItemStack = ItemStack(ModItems.POKEMON_CARD).also {
        val effects = listOf("catch_rate_fire", "experience", "card_drop_luck").map { CardEffect(parseId(it), 0.123456) }
        it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId("special_illustration_rare"), effects))
        it.set(ModComponents.CARD_STATUS, CardStatus(9, "cobbleboosters:cosmos", true, true, effects.take(2)))
    }

    private fun <T : Any> GameTestHelper.encodedSize(codec: StreamCodec<RegistryFriendlyByteBuf, T>, value: T): Int {
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        codec.encode(buf, value)
        return buf.readableBytes()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun syncPacketsStayWellUnderTheLimit(helper: GameTestHelper) {
        // Minecraft refuses custom payloads over 1 MiB. Leave a wide margin for big modpacks.
        val budget = 256 * 1024
        val display = helper.encodedSize(CardDisplaySyncPayload.STREAM_CODEC, CardDisplayRegistry.current)
        val economy = helper.encodedSize(EconomySyncPayload.STREAM_CODEC, CardDataManager.economySync)
        val chunk = CollectionChunkPayload.chunks(false, UUID.randomUUID(), 1, List(CollectionChunkPayload.CHUNK) { heavyCard("charizard") }).single()
        val chunkSize = helper.encodedSize(CollectionChunkPayload.STREAM_CODEC, chunk)
        helper.check(display < budget) { "display sync is $display bytes" }
        helper.check(economy < budget) { "economy sync is $economy bytes" }
        helper.check(chunkSize < 64 * 1024) { "a collection chunk of heavy cards is $chunkSize bytes" }

        // Economy JSON over the old 32,767-character string limit still encodes.
        val big = "{" + (1..400).joinToString(",") { "\"cobbleboosters:m$it\":{\"name\":\"${"x".repeat(80)}\"}" } + "}"
        val bigSize = helper.encodedSize(EconomySyncPayload.STREAM_CODEC, EconomySyncPayload("{}", "{}", big, "{}"))
        helper.check(bigSize > 32767) { "test JSON should be over the old limit" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun collectionMirrorFollowsTheServer(helper: GameTestHelper) {
        val owner = UUID.randomUUID()
        val cards = (1..150).map { heavyCard(if (it % 2 == 0) "pikachu" else "eevee") }
        val mirror = CollectionMirror()
        val chunks = CollectionChunkPayload.chunks(true, owner, 5, cards)
        helper.check(chunks.size == 3) { "150 cards in ${chunks.size} chunks" }
        chunks.forEach { helper.check(mirror.accept(it)) { "chunk rejected" } }
        helper.check(mirror.items.size == 150 && mirror.revision == 5 && mirror.owner == owner) { "full copy assembled" }

        helper.check(mirror.accept(CollectionDeltaPayload(true, owner, 6, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "remove" }
        helper.check(mirror.accept(CollectionDeltaPayload(true, owner, 7, CollectionDeltaPayload.ADD, 0, heavyCard("mew")))) { "add" }
        helper.check(mirror.items.size == 150 && mirror.items.last().get(ModComponents.CARD)!!.species.path == "mew") { "deltas applied in order" }

        // Out of step: a skipped revision, another owner, a bad index. Each must ask for a resync and change nothing.
        helper.check(!mirror.accept(CollectionDeltaPayload(true, owner, 9, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "gap" }
        helper.check(!mirror.accept(CollectionDeltaPayload(true, UUID.randomUUID(), 8, CollectionDeltaPayload.REMOVE, 0, ItemStack.EMPTY))) { "owner" }
        helper.check(!mirror.accept(CollectionDeltaPayload(true, owner, 8, CollectionDeltaPayload.REMOVE, 999, ItemStack.EMPTY))) { "index" }
        helper.check(mirror.items.size == 150 && mirror.revision == 7) { "copy unchanged after rejected deltas" }

        // A chunk that doesn't belong to a copy in progress is refused; an empty section is one chunk.
        helper.check(!CollectionMirror().accept(chunks[1])) { "a middle chunk alone is refused" }
        val empty = CollectionMirror()
        helper.check(empty.accept(CollectionChunkPayload.chunks(false, owner, 0, emptyList()).single()) && empty.revision == 0) { "empty section" }
        helper.check(!CollectionMirror().accept(CollectionChunkPayload(false, owner, 0, Int.MAX_VALUE, 0, emptyList()))) { "absurd size refused" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE)
    fun cachedBinderEffectsNoticeChanges(helper: GameTestHelper) {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = helper.makeMockServerPlayerInLevel()
        val base = player.getAttributeValue(Attributes.MAX_HEALTH)
        val slot = AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories

        fun binderWith(health: Double, itemCardSlot0: ItemStack = ItemStack.EMPTY): ItemStack {
            val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
            items[BinderMenu.POCKET_START] = ItemStack(ModItems.POKEMON_CARD).also {
                it.set(
                    ModComponents.CARD,
                    CardData(ResourceLocation.parse("cobblemon:bulbasaur"), parseId("common"), listOf(CardEffect(parseId("max_health"), health)))
                )
            }
            items[BinderMenu.ITEM_START] = itemCardSlot0
            return ItemStack(ModItems.BINDER).also {
                it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
                it.set(ModComponents.BINDER_TIER, "netherite")
            }
        }

        val binder = binderWith(2.0)
        slot.setItem(0, binder)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 2.0) < 1e-6) { "first total" }

        // Same binder stack, contents changed in place (what the binder menu does).
        binder.set(ModComponents.BINDER_CONTENTS, binderWith(4.0).get(ModComponents.BINDER_CONTENTS)!!)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 4.0) < 1e-6) { "changed contents are seen" }

        // A grade added to the card counts too.
        val graded = binderWith(4.0)
        val items = BinderMenu.contents(graded)
        items[BinderMenu.POCKET_START].set(ModComponents.CARD_STATUS, CardStatus(grade = 10))
        binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base - 5.0) < 1e-6) { "grade change is seen (x1.25)" }

        // Party effects follow the same cache rules.
        helper.check(PartyCardEffects.forPlayer(player).isEmpty()) { "no item card yet" }
        val itemCard = dev.pigalot.cobbleboosters.card.TrainerCardItem.create(parseId("strength_band"), dev.pigalot.cobbleboosters.card.CustomCardKind.ITEM)!!
        binder.set(ModComponents.BINDER_CONTENTS, binderWith(4.0, itemCard).get(ModComponents.BINDER_CONTENTS)!!)
        helper.check(PartyCardEffects.forPlayer(player).containsKey(0)) { "item card seen at once" }

        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        helper.check(abs(player.getAttributeValue(Attributes.MAX_HEALTH) - base) < 1e-6) { "removed binder clears effects" }
        helper.check(PartyCardEffects.forPlayer(player).isEmpty()) { "and party effects" }
        helper.succeed()
    }
}
