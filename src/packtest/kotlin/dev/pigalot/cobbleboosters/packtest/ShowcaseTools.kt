package dev.pigalot.cobbleboosters.packtest

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardForms
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.block.Blocks

/**
 * Pack test only: a wall of item frames holding form cards in front of a player, for a bot's screenshot. Shows which
 * card form groups loaded (Mega Showdown's turn on only with it) and whether each species has the form.
 */
object ShowcaseTools {
    /**
     * Rolls [count] of [booster] (no items given) and checks every form card against its form group's rarity bounds.
     * Reports cards, species seen, form cards by group, and any card outside its bounds.
     */
    fun boosterRoll(booster: ResourceLocation, count: Int): String {
        val data = CardDataManager.data
        val def = data.boosters[booster] ?: return "cbtest boosterroll: no booster $booster"
        val opener = dev.pigalot.cobbleboosters.booster.BoosterOpener(data, CardDataManager.roller, CardDataManager.economy.metaTrainerCards)
        val groups = CardDataManager.economy.cardForms
        val species = mutableSetOf<ResourceLocation>()
        val forms = sortedMapOf<String, Int>()
        val bad = mutableListOf<String>()
        var cards = 0
        repeat(count) {
            for (pulled in opener.open(def, dev.pigalot.cobbleboosters.booster.SpeciesCatalog.all, kotlin.random.Random.Default)) {
                val card = (pulled as? dev.pigalot.cobbleboosters.booster.PulledCard.Pokemon)?.card ?: continue
                cards++
                species += card.species
                val form = card.form ?: continue
                val group = groups.firstOrNull { form in it.forms }
                forms.merge(group?.id ?: "none:$form", 1, Int::plus)
                val order = data.raritiesById[card.rarity]?.order ?: -1
                val min = group?.minRarity?.let { data.raritiesById[it]?.order } ?: Int.MIN_VALUE
                if (order < min) bad += "${card.species.path}/$form@${card.rarity.path}"
            }
        }
        return "cbtest boosterroll: booster=$booster packs=$count cards=$cards species=${species.size} forms=$forms out_of_bounds=${bad.take(10)}"
    }

    /** Every form id in the card form groups, and how many species have it (0: the id matches nothing). */
    fun forms(): String {
        val all = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.implemented
        val counts = CardDataManager.economy.cardForms.flatMap { g ->
            g.forms.map { f -> "${g.id}:$f=${all.count { s -> s.forms.any { it.formOnlyShowdownId() == f } }}" }
        }
        return "cbtest forms: $counts"
    }

    /** A worn Netherite binder holding [trainer] in its first trainer slot (or nothing). */
    fun wear(player: ServerPlayer, trainer: ResourceLocation?): String {
        val slot = io.wispforest.accessories.api.AccessoriesCapability.get(
            player
        )!!.containers[dev.pigalot.cobbleboosters.effect.ActiveCardEffects.SLOT]!!.accessories
        if (trainer == null) {
            slot.setItem(0, ItemStack.EMPTY)
        } else {
            val items = MutableList(dev.pigalot.cobbleboosters.binder.BinderMenu.STORAGE) { ItemStack.EMPTY }
            // "empty": a binder with no cards.
            if (trainer.path != "empty") {
                items[dev.pigalot.cobbleboosters.binder.BinderMenu.TRAINER_START] =
                    dev.pigalot.cobbleboosters.card.TrainerCardItem.create(trainer) ?: return "cbtest wear: no trainer card $trainer"
            }
            slot.setItem(
                0,
                ItemStack(ModItems.BINDER).also {
                    it.set(ModComponents.BINDER_CONTENTS, net.minecraft.world.item.component.ItemContainerContents.fromItems(items))
                    it.set(ModComponents.BINDER_TIER, "netherite")
                },
            )
        }
        dev.pigalot.cobbleboosters.effect.ActiveCardEffects.forgetTeams()
        dev.pigalot.cobbleboosters.effect.ActiveCardEffects.update(player)
        return "cbtest wear: ${player.scoreboardName} ${trainer ?: "nothing"}"
    }

    /**
     * Mega Showdown Dynamax in a real battle: [player] gets a Charizard, a Dynamax Band (in an accessory slot) and,
     * with [withCard], a worn binder holding the Power Spot card; a battle with a wild Pokémon starts. Read the
     * result with [dynamaxCheck] a few seconds later.
     */
    fun dynamaxStart(player: ServerPlayer, withCard: Boolean): String {
        val party = com.cobblemon.mod.common.Cobblemon.storage.getParty(player)
        party.clearParty()
        party.set(0, com.cobblemon.mod.common.api.pokemon.PokemonProperties.parse("charizard level=50").create())
        val accessories = io.wispforest.accessories.api.AccessoriesCapability.get(player)!!
        val band = ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse("mega_showdown:dynamax_band")))
        val equipped = accessories.attemptToEquipAccessory(band) != null
        // Without the card: an empty binder (a player needs a worn binder to get teammates' badges).
        wear(player, parseId(if (withCard) "power_spot" else "empty"))
        val wild = com.cobblemon.mod.common.api.pokemon.PokemonProperties.parse("rattata level=5").createEntity(player.serverLevel())
        wild.moveTo(player.x + 2, player.y, player.z, 0f, 0f)
        player.serverLevel().addFreshEntity(wild)
        val result = com.cobblemon.mod.common.battles.BattleBuilder.pve(player, wild)
        return "cbtest dynamax start: card=$withCard band_equipped=$equipped battle=${result is com.cobblemon.mod.common.battles.SuccessfulBattleStart}"
    }

    fun dynamaxCheck(player: ServerPlayer): String {
        val battle = com.cobblemon.mod.common.battles.BattleRegistry.getBattleByParticipatingPlayer(player)
            ?: return "cbtest dynamax check: no battle"
        val actor = battle.actors.first { it.uuid == player.uuid }
        val active = actor.request?.active?.firstOrNull()
        val text = "cbtest dynamax check: request=${actor.request != null} canDynamax=${active?.canDynamax} maxMoves=${active?.maxMoves?.size}"
        battle.stop()
        player.serverLevel().getEntitiesOfClass(
            com.cobblemon.mod.common.entity.pokemon.PokemonEntity::class.java,
            player.boundingBox.inflate(10.0),
        ).forEach { it.discard() }
        return text
    }

    /**
     * Asks Mega Showdown whether a Power Spot is near [player] (its own check, which our mixin answers for the
     * power_spot effect), with and without a binder holding the Power Spot card.
     */
    fun powerSpot(player: ServerPlayer): String {
        val utils = Class.forName("com.github.yajatkaul.mega_showdown.utils.PlayerUtils")
        val method = utils.getMethod("isBlockNearby", ServerPlayer::class.java, TagKey::class.java, Int::class.javaPrimitiveType)
        val tag = TagKey.create(Registries.BLOCK, ResourceLocation.parse("mega_showdown:power_spot"))
        fun near() = method.invoke(null, player, tag, 3) as Boolean
        val slot = AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories
        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        val without = near()
        val card = TrainerCardItem.create(parseId("power_spot"))
            ?: return "cbtest powerspot: no power_spot card (Mega Showdown missing?)"
        val items = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        items[BinderMenu.TRAINER_START] = card
        val binder = ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(items))
            it.set(ModComponents.BINDER_TIER, "netherite")
        }
        slot.setItem(0, binder)
        ActiveCardEffects.update(player)
        val with = near()
        slot.setItem(0, ItemStack.EMPTY)
        ActiveCardEffects.update(player)
        return "cbtest powerspot: without=$without with=$with"
    }

    private val CARDS = listOf(
        "charizard" to "megax",
        "venusaur" to "mega",
        "charizard" to "gmax",
        "groudon" to "primal",
        "gengar" to "mega",
        "lucario" to "mega",
        "pikachu" to "gmax",
        "vulpix" to "alola",
    )

    fun showcase(player: ServerPlayer): String {
        val level = player.serverLevel()
        val base = player.blockPosition()
        // A wall 3 blocks north, the player facing it, frames on its south face.
        val wallZ = base.z - 3
        for (x in -3..4) {
            for (y in 0..3) {
                level.setBlock(BlockPos(base.x + x, base.y + y, wallZ), Blocks.SMOOTH_STONE.defaultBlockState(), 3)
                for (z in wallZ + 1..base.z + 1) level.setBlock(BlockPos(base.x + x, base.y + y, z), Blocks.AIR.defaultBlockState(), 3)
            }
        }
        player.teleportTo(level, base.x.toDouble(), base.y.toDouble(), base.z + 0.5, 180f, -8f)
        val notes = mutableListOf<String>()
        CARDS.forEachIndexed { i, (name, form) ->
            val species = ResourceLocation.fromNamespaceAndPath("cobblemon", name)
            val has = PokemonSpecies.getByIdentifier(species)?.forms?.any { it.formOnlyShowdownId() == form } == true
            notes += "$name/$form=${if (has) "yes" else "NO"}"
            val card = CardValues.card(CardData(species, parseId("ultra_rare"), emptyList(), form))
            val stack = ItemStack(ModItems.POKEMON_CARD).also { it.set(ModComponents.CARD, card) }
            val pos = BlockPos(base.x - 2 + (i % 4), base.y + 2 - (i / 4), wallZ + 1)
            val frame = ItemFrame(level, pos, Direction.SOUTH)
            frame.setItem(stack, false)
            level.addFreshEntity(frame)
            notes += CardForms.name(card).string
        }
        val groups = CardDataManager.economy.cardForms.map { "${it.id}:${it.chance}" }
        return "cbtest showcase: groups=$groups cards=$notes"
    }
}
