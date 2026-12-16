package dev.pigalot.cobbleboosters.collection

import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.loader.api.FabricLoader
import java.util.Optional
import java.util.UUID

/** A player's FTB Teams *party* team. */
data class TeamRef(val id: UUID, val name: String, val members: Set<UUID>)

/**
 * Finds a player's FTB Teams party team, through reflection: FTB Teams is optional, and its jars can't be a compile
 * dependency (built with a newer Loom). Uses FTBTeamsAPI.api().getManager().getTeamForPlayerID(uuid) and the Team
 * methods isPartyTeam / getId / getShortName / getMembers. Any failure means "no team" (personal collection only).
 *
 * [override] lets game tests stand in for FTB Teams.
 */
object TeamLookup {
    var override: ((UUID) -> TeamRef?)? = null

    private val available: Boolean by lazy { FabricLoader.getInstance().isModLoaded("ftbteams") }
    private var failed = false

    fun teamOf(player: UUID): TeamRef? {
        override?.let { return it(player) }
        if (!available || failed) return null
        return try {
            val apiClass = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI")
            val api = apiClass.getMethod("api").invoke(null)
            if (api.javaClass.getMethod("isManagerLoaded").invoke(api) != true) return null
            val manager = api.javaClass.getMethod("getManager").invoke(api)
            val managerIface = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager")
            val result = managerIface.getMethod("getTeamForPlayerID", UUID::class.java).invoke(manager, player) as Optional<*>
            val team = result.orElse(null) ?: return null
            val teamIface = Class.forName("dev.ftb.mods.ftbteams.api.Team")
            if (teamIface.getMethod("isPartyTeam").invoke(team) != true) return null
            @Suppress("UNCHECKED_CAST")
            TeamRef(
                id = teamIface.getMethod("getId").invoke(team) as UUID,
                name = teamIface.getMethod("getShortName").invoke(team) as String,
                members = (teamIface.getMethod("getMembers").invoke(team) as Set<UUID>).toSet(),
            )
        } catch (e: Exception) {
            failed = true
            CobbleBoosters.LOGGER.error("FTB Teams lookup failed; team collections are off until restart", e)
            null
        }
    }
}
