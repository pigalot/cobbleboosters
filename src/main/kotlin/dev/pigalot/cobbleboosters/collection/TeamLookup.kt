package dev.pigalot.cobbleboosters.collection

import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.loader.api.FabricLoader
import java.lang.reflect.Method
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

    /** The reflected FTB Teams methods, looked up once (team lookups happen on every collection change). */
    private class Api {
        val api: Any = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null)

        // Looked up on the public API interface, not the (possibly non-public) class that implements it.
        private val apiInterface = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI\$API")
        val isManagerLoaded: Method = apiInterface.getMethod("isManagerLoaded")
        val getManager: Method = apiInterface.getMethod("getManager")
        val getTeamForPlayerID: Method = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamForPlayerID", UUID::class.java)
        private val team = Class.forName("dev.ftb.mods.ftbteams.api.Team")
        val isPartyTeam: Method = team.getMethod("isPartyTeam")
        val getId: Method = team.getMethod("getId")
        val getShortName: Method = team.getMethod("getShortName")
        val getMembers: Method = team.getMethod("getMembers")
    }

    private var reflected: Api? = null

    fun teamOf(player: UUID): TeamRef? {
        override?.let { return it(player) }
        if (!available || failed) return null
        return try {
            val r = reflected ?: Api().also { reflected = it }
            if (r.isManagerLoaded.invoke(r.api) != true) return null
            val manager = r.getManager.invoke(r.api)
            val team = (r.getTeamForPlayerID.invoke(manager, player) as Optional<*>).orElse(null) ?: return null
            if (r.isPartyTeam.invoke(team) != true) return null
            @Suppress("UNCHECKED_CAST")
            TeamRef(
                id = r.getId.invoke(team) as UUID,
                name = r.getShortName.invoke(team) as String,
                members = (r.getMembers.invoke(team) as Set<UUID>).toSet(),
            )
        } catch (e: Throwable) {
            // LinkageError and friends too: a changed FTB Teams must turn team collections off, not break the caller.
            if (e is VirtualMachineError) throw e
            failed = true
            CobbleBoosters.LOGGER.error("FTB Teams lookup failed; team collections are off until restart", e)
            null
        }
    }
}
