package dev.pigalot.cobbleboosters.packtest

import dev.ftb.mods.ftblibrary.icon.Color4I
import dev.ftb.mods.ftbteams.api.FTBTeamsAPI
import dev.ftb.mods.ftbteams.data.PartyTeam
import net.minecraft.server.level.ServerPlayer

/** FTB Teams setup for test runs. Only used when FTB Teams is installed (it's the pack's). */
object FtbTools {
    /** A party team owned by [owner] that [members] join; returns the team's name. */
    fun partyTeam(owner: ServerPlayer, members: Collection<ServerPlayer>): String {
        val name = "Squad ${owner.scoreboardName}"
        val team = FTBTeamsAPI.api().manager.createPartyTeam(owner, name, "", Color4I.WHITE) as PartyTeam
        val others = members.filter { it != owner }
        if (others.isNotEmpty()) team.invite(owner, others.map { it.gameProfile })
        for (p in others) team.join(p)
        return team.shortName
    }
}
