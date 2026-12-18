package dev.pigalot.cobbleboosters.client

import com.terraformersmc.modmenu.api.ConfigScreenFactory
import com.terraformersmc.modmenu.api.ModMenuApi

/** Mod Menu's Config button for CobbleBoosters. Loaded only when Mod Menu is installed (its own entrypoint). */
class ModMenuEntry : ModMenuApi {
    override fun getModConfigScreenFactory(): ConfigScreenFactory<*> = ConfigScreenFactory { parent -> SettingsScreen(parent) }
}
