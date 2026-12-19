package dev.pigalot.cobbleboosters.packbot

import com.google.gson.GsonBuilder
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.client.BinderScreen
import dev.pigalot.cobbleboosters.client.ClientCollection
import dev.pigalot.cobbleboosters.collection.CollectionActionPayload
import dev.pigalot.cobbleboosters.collection.CollectionMirror
import dev.pigalot.cobbleboosters.registry.ModItems
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import org.slf4j.LoggerFactory
import java.io.File

/**
 * A scripted client for the pack test server. Test-only, never shipped. Driven by system properties:
 *
 * - `cbbot.role`: `worker` keeps taking the first card of the team section and storing it again (each change is a
 *   delta to every teammate); `watcher` only watches.
 * - `cbbot.seconds`: how long to run once the Collection tab is open (default 120).
 * - `cbbot.out`: where to write the report (JSON).
 *
 * Steps: wait for the world and a binder in hand (the orchestrator gives one with `/cbtest handbinder`), open it, go to
 * the Collection tab's team section, run, wait for the last updates to arrive, record the final copy, take a screenshot,
 * write the report and quit. Every second it records its copy's size, version and fingerprint.
 */
object PackBot : ClientModInitializer {
    private val log = LoggerFactory.getLogger("cobbleboosters_packbot")
    private val role = System.getProperty("cbbot.role", "watcher")
    private val seconds = System.getProperty("cbbot.seconds", "120").toInt()
    private val out = System.getProperty("cbbot.out")?.let(::File)

    private enum class Step { WORLD, BINDER, OPEN, TAB, RUN, SETTLE, SHOWCASE, DONE }

    private var step = Step.WORLD
    private var ticks = 0
    private var stepTicks = 0
    private var actions = 0
    private var reopens = 0
    private var holding = false
    private val samples = mutableListOf<Map<String, Any>>()
    private val notes = mutableListOf<String>()

    override fun onInitializeClient() {
        if (out == null) return // not running as a bot
        log.info("Pack bot: role {}, {} s, report {}", role, seconds, out)
        ClientTickEvents.END_CLIENT_TICK.register { mc ->
            try {
                tick(mc)
            } catch (e: Exception) {
                notes += "error at $step: $e"
                log.error("Pack bot failed at {}", step, e)
                finish(mc)
            }
        }
    }

    private fun go(next: Step) {
        log.info("Pack bot: {} -> {} at tick {}", step, next, ticks)
        step = next
        stepTicks = 0
    }

    private fun tick(mc: Minecraft) {
        ticks++
        stepTicks++
        val player = mc.player
        when (step) {
            Step.WORLD -> if (player != null && mc.level != null && stepTicks > 40) go(if (role == "showcase") Step.SHOWCASE else Step.BINDER)
            // Showcase: the server puts cards in front of the player; after [seconds], a screenshot and done.
            Step.SHOWCASE -> if (stepTicks == seconds * 20 - 40) {
                // No HUD or toasts over the cards.
                mc.options.hideGui = true
                mc.toasts.clear()
            } else if (stepTicks == seconds * 20) {
                Screenshot.grab(mc.gameDirectory, "packbot_showcase.png", mc.mainRenderTarget) {}
                // Then Mod Menu's mod list, searched for us, to see the mod icon (Mod Menu is optional: reflection).
                mc.options.hideGui = false
                try {
                    val screen = Class.forName("com.terraformersmc.modmenu.gui.ModsScreen")
                        .getConstructor(net.minecraft.client.gui.screens.Screen::class.java).newInstance(null) as net.minecraft.client.gui.screens.Screen
                    mc.setScreen(screen)
                } catch (e: Exception) {
                    notes += "no Mod Menu: $e"
                }
            } else if (stepTicks == seconds * 20 + 20) {
                try {
                    val field = mc.screen!!.javaClass.getDeclaredField("searchBox").also { it.isAccessible = true }
                    (field.get(mc.screen) as net.minecraft.client.gui.components.EditBox).value = "cobbleboosters"
                } catch (e: Exception) {
                    notes += "Mod Menu search: $e"
                }
            } else if (stepTicks == seconds * 20 + 40) {
                // Select our entry, so the details pane shows the icon large.
                try {
                    val screen = mc.screen!!
                    val list = screen.javaClass.getDeclaredField("modList").also { it.isAccessible = true }.get(screen)
                    val first = (list as net.minecraft.client.gui.components.AbstractSelectionList<*>).children().first()
                    val entryClass = Class.forName("com.terraformersmc.modmenu.gui.widget.entries.ModListEntry")
                    list.javaClass.getMethod("select", entryClass).invoke(list, first)
                } catch (e: Exception) {
                    notes += "Mod Menu select: $e"
                }
            } else if (stepTicks >= seconds * 20 + 60) {
                Screenshot.grab(mc.gameDirectory, "packbot_modmenu.png", mc.mainRenderTarget) {}
                finish(mc)
            }
            Step.BINDER -> {
                if (player == null) return
                if (player.mainHandItem.`is`(ModItems.BINDER)) {
                    go(Step.OPEN)
                } else if (stepTicks > 20 * 600) {
                    fail(mc, "no binder within 10 minutes")
                }
            }
            Step.OPEN -> {
                if (mc.screen is BinderScreen) {
                    go(Step.TAB)
                } else if (stepTicks % 40 == 1) {
                    val result = mc.gameMode!!.useItem(player!!, InteractionHand.MAIN_HAND)
                    notes += "use attempt at tick $ticks: $result; " + diagnose(mc)
                }
                if (stepTicks > 20 * 30) fail(mc, "binder screen did not open")
            }
            Step.TAB -> {
                val screen = mc.screen as? BinderScreen ?: return fail(mc, "binder screen closed")
                if (stepTicks == 5) press(mc, screen, BinderMenu.BUTTON_TAB_COLLECTION)
                if (stepTicks == 10) press(mc, screen, BinderMenu.BUTTON_SECTION_TEAM)
                if (stepTicks > 100 || (stepTicks > 40 && binderMenu(screen).teamSection)) {
                    if (binderMenu(screen).teamSection) return go(Step.RUN)
                    // The team section is decided when the binder opens. If the party didn't exist yet, close and
                    // reopen the binder every 5 s, for up to a minute.
                    if (reopens >= 12) return fail(mc, "no team section (not in a party?)")
                    reopens++
                    mc.player!!.closeContainer()
                    go(Step.OPEN)
                }
            }
            Step.RUN -> {
                if (mc.screen !is BinderScreen) return fail(mc, "binder screen closed while running")
                if (stepTicks % 20 == 0) sample()
                if (role == "worker" && stepTicks % 15 == 0) work(mc)
                if (stepTicks >= seconds * 20) {
                    // Put back a card still in hand, then let the last updates arrive.
                    if (holding) send(CollectionActionPayload.STORE_CARRIED, -1, ItemStack.EMPTY)
                    go(Step.SETTLE)
                }
            }
            Step.SETTLE -> {
                if (stepTicks % 20 == 0) sample()
                if (stepTicks >= 20 * 20) {
                    sample()
                    Screenshot.grab(mc.gameDirectory, "packbot_${player?.scoreboardName}.png", mc.mainRenderTarget) {}
                    finish(mc)
                }
            }
            Step.DONE -> Unit
        }
    }

    /**
     * The open binder's menu, read through Minecraft's own screen class. This jar is remapped without our client
     * classes on the classpath, so a call to the inherited getter on BinderScreen itself keeps its dev name and fails
     * in the real game (NoSuchMethodError, found on the pack test clients).
     */
    private fun binderMenu(screen: BinderScreen): BinderMenu =
        (screen as AbstractContainerScreen<*>).menu as BinderMenu

    private fun press(mc: Minecraft, screen: BinderScreen, id: Int) {
        val menu = binderMenu(screen)
        if (menu.clickMenuButton(mc.player!!, id)) mc.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    private fun send(action: Int, index: Int, expect: ItemStack) {
        ClientPlayNetworking.send(CollectionActionPayload(action, true, index, expect))
        actions++
    }

    /** Alternates taking the first team card and storing it again. */
    private fun work(mc: Minecraft) {
        val menu = binderMenu(mc.screen as BinderScreen)
        if (holding || !menu.carried.isEmpty) {
            send(CollectionActionPayload.STORE_CARRIED, -1, ItemStack.EMPTY)
            holding = false
        } else {
            val team = ClientCollection.contents.team
            if (team.isEmpty()) return
            send(CollectionActionPayload.TAKE, 0, team[0])
            holding = true
        }
    }

    private fun sample() {
        val team = ClientCollection.contents.team
        samples += mapOf("tick" to ticks, "size" to team.size, "fingerprint" to CollectionMirror.fingerprint(team))
    }

    private fun fail(mc: Minecraft, why: String) {
        notes += "failed at $step: $why"
        notes += diagnose(mc)
        log.error("Pack bot: {}", why)
        finish(mc)
    }

    /** What the client sees when something goes wrong: hand, binder slot, open screen. */
    private fun diagnose(mc: Minecraft): String {
        val player = mc.player ?: return "no player"
        val worn = runCatching {
            AccessoriesCapability.get(player)?.containers?.get("card_binder")?.accessories?.getItem(0)
        }.getOrNull()
        return "main hand: ${player.mainHandItem}, binder slot: $worn, screen: ${mc.screen?.javaClass?.name}, " +
            "menu: ${player.containerMenu.javaClass.name}, sneaking: ${player.isShiftKeyDown}"
    }

    private fun finish(mc: Minecraft) {
        if (step == Step.DONE) return
        val reached = step
        step = Step.DONE
        val team = ClientCollection.contents.team
        val report = mapOf(
            "player" to (mc.player?.scoreboardName ?: "?"),
            "role" to role,
            "reached" to reached.name,
            "ok" to notes.none { it.startsWith("failed") || it.startsWith("error") },
            "actions_sent" to actions,
            "final_size" to team.size,
            "final_fingerprint" to CollectionMirror.fingerprint(team),
            "notes" to notes,
            "samples" to samples,
        )
        out!!.parentFile?.mkdirs()
        out.writeText(GsonBuilder().setPrettyPrinting().create().toJson(report))
        log.info("Pack bot: report written to {}", out)
        mc.execute {
            mc.level?.disconnect()
            mc.stop()
        }
    }
}
