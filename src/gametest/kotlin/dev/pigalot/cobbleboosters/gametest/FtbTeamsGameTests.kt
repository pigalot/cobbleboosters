package dev.pigalot.cobbleboosters.gametest

import dev.ftb.mods.ftblibrary.icon.Color4I
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI
import dev.ftb.mods.ftbteams.data.PartyTeam
import dev.ftb.mods.ftbteams.data.TeamManagerImpl
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.binder.BinderOpenData
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.CollectionStore
import dev.pigalot.cobbleboosters.collection.TeamLookup
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack

/**
 * The team collection against the real FTB Teams (in the dev runtime, same version as the pack), through the
 * reflection in TeamLookup. Own batch: other tests stand in for FTB Teams with TeamLookup.override.
 */
class FtbTeamsGameTests : FabricGameTest {

    private fun GameTestHelper.check(condition: Boolean, message: () -> String) {
        if (!condition) fail(message())
    }

    /** A mock player that FTB Teams knows about (it normally learns of players when they log in). */
    private fun GameTestHelper.player(): ServerPlayer {
        @Suppress("DEPRECATION") // vanilla marks the mock player "for tests only"
        val player = makeMockServerPlayerInLevel()
        TeamManagerImpl.INSTANCE.playerLoggedIn(player, player.uuid, player.scoreboardName)
        return player
    }

    /** A party team owned by [owner], joined by [others]. Named uniquely: the test world keeps teams between runs. */
    private fun party(owner: ServerPlayer, vararg others: ServerPlayer): PartyTeam {
        val name = "Squad ${owner.uuid.toString().take(8)}"
        val team = FTBTeamsAPI.api().manager.createPartyTeam(owner, name, "", Color4I.WHITE) as PartyTeam
        if (others.isNotEmpty()) team.invite(owner, others.map { it.gameProfile })
        for (p in others) team.join(p)
        return team
    }

    private fun card(species: String): ItemStack = ItemStack(ModItems.POKEMON_CARD).also {
        it.set(ModComponents.CARD, CardData(ResourceLocation.parse("cobblemon:$species"), parseId("rare"), emptyList()))
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, batch = "ftb_teams")
    fun realPartyTeamsAreFound(helper: GameTestHelper) {
        TeamLookup.override = null
        val a = helper.player()
        val b = helper.player()
        val solo = helper.player()
        val team = party(a, b)
        val ref = TeamLookup.teamOf(a.uuid)
        helper.check(ref != null) { "TeamLookup found no team for the party owner (reflection failed?)" }
        helper.check(ref!!.id == team.id) { "team id ${ref.id} != ${team.id}" }
        helper.check(ref.name == team.shortName) { "team name ${ref.name} != ${team.shortName}" }
        helper.check(ref.members == setOf(a.uuid, b.uuid)) { "members ${ref.members}" }
        helper.check(TeamLookup.teamOf(b.uuid)?.id == team.id) { "the member who joined is in the same team" }
        // A player on their own has only FTB's personal team, which is not a party: no team section.
        helper.check(TeamLookup.teamOf(solo.uuid) == null) { "a solo player has no party team" }
        helper.succeed()
    }

    @GameTest(template = FabricGameTest.EMPTY_STRUCTURE, batch = "ftb_teams")
    fun teammatesShareTheTeamSection(helper: GameTestHelper) {
        TeamLookup.override = null
        val a = helper.player()
        val b = helper.player()
        val team = party(a, b)
        val store = CollectionStore.get(helper.level.server)

        helper.check(CollectionService.store(a, card("pikachu"), team = true).isEmpty) { "A stores in the team section" }
        helper.check(CollectionService.store(b, card("eevee"), team = true).isEmpty) { "B stores in the team section" }
        helper.check(store.list(team.id, true).size == 2) { "both cards in one team list, got ${store.list(team.id, true).size}" }
        helper.check(store.list(a.uuid, false).isEmpty() && store.list(b.uuid, false).isEmpty()) { "personal sections untouched" }

        // B takes A's card out through a binder's Collection tab.
        val data = BinderOpenData(0, "leather", 1, 1, 2, personal = true, team = true, teamName = team.shortName)
        val book = ItemStack(ModItems.BINDER).also { it.set(ModComponents.BINDER_TIER, "leather") }
        b.inventory.setItem(0, book)
        val menu = BinderMenu.server(1, b.inventory, book, 0, data)
        b.containerMenu = menu
        val pikachu = store.list(team.id, true).first { it.get(ModComponents.CARD)!!.species.path == "pikachu" }
        CollectionService.handle(b, CollectionActionPayload(0, true, 0, pikachu))
        helper.check(menu.carried.get(ModComponents.CARD)?.species?.path == "pikachu") { "B now holds A's card" }
        helper.check(store.list(team.id, true).size == 1) { "one card left in the team section" }
        b.containerMenu = b.inventoryMenu

        // After leaving, B has no team section; A still sees the remaining card.
        team.leave(b.uuid)
        helper.check(CollectionService.teamFor(b) == null) { "B left the party" }
        helper.check(CollectionService.teamFor(a)?.id == team.id && store.list(team.id, true).size == 1) { "A keeps the team section" }
        helper.succeed()
    }
}
