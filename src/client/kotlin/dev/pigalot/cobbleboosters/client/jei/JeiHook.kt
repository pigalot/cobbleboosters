package dev.pigalot.cobbleboosters.client.jei

import net.fabricmc.loader.api.FabricLoader

/**
 * The only way the rest of the client reaches the JEI plugin. Checks that JEI is installed first, so no JEI class is
 * ever loaded without it.
 */
object JeiHook {
    private val installed = FabricLoader.getInstance().isModLoaded("jei")

    /** New binder tiers, add-ons, boosters or meta cards arrived from the server: show them in JEI. */
    fun dataChanged() {
        if (installed) CobbleBoostersJeiPlugin.addLateIngredients()
    }
}
