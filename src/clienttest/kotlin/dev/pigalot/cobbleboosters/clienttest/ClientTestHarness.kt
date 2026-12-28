package dev.pigalot.cobbleboosters.clienttest

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.api.riding.RidingStyle
import com.cobblemon.mod.common.api.riding.stats.RidingStat
import com.cobblemon.mod.common.api.storage.party.PartyPosition
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.activestate.SentOutState
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.binder.BinderMenu
import dev.pigalot.cobbleboosters.booster.BoosterPackItem
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.card.CardValues
import dev.pigalot.cobbleboosters.card.CustomCardKind
import dev.pigalot.cobbleboosters.card.PokemonCardItem
import dev.pigalot.cobbleboosters.card.TrainerCardItem
import dev.pigalot.cobbleboosters.client.BinderScreen
import dev.pigalot.cobbleboosters.client.BoosterRevealScreen
import dev.pigalot.cobbleboosters.client.ClientCollection
import dev.pigalot.cobbleboosters.client.ClientConfig
import dev.pigalot.cobbleboosters.client.ClientEditor
import dev.pigalot.cobbleboosters.client.ClientSets
import dev.pigalot.cobbleboosters.client.EditorScreen
import dev.pigalot.cobbleboosters.client.SettingsScreen
import dev.pigalot.cobbleboosters.client.WorkbenchScreen
import dev.pigalot.cobbleboosters.client.editor.ChoicePopup
import dev.pigalot.cobbleboosters.client.editor.FieldKind
import dev.pigalot.cobbleboosters.client.editor.FolderDropdown
import dev.pigalot.cobbleboosters.client.editor.FormSpecs
import dev.pigalot.cobbleboosters.client.editor.IdPopup
import dev.pigalot.cobbleboosters.client.editor.Overlay
import dev.pigalot.cobbleboosters.collection.CollectionService
import dev.pigalot.cobbleboosters.collection.TeamLookup
import dev.pigalot.cobbleboosters.collection.TeamRef
import dev.pigalot.cobbleboosters.data.CardDataManager
import dev.pigalot.cobbleboosters.data.GateScale
import dev.pigalot.cobbleboosters.data.SetGate
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity
import dev.pigalot.cobbleboosters.economy.BinderAddonItem
import dev.pigalot.cobbleboosters.economy.CardFinishes
import dev.pigalot.cobbleboosters.economy.EconomyService
import dev.pigalot.cobbleboosters.economy.WorkbenchMenu
import dev.pigalot.cobbleboosters.economy.WorkbenchOpenData
import dev.pigalot.cobbleboosters.economy.Workbenches
import dev.pigalot.cobbleboosters.editor.EditorLayer
import dev.pigalot.cobbleboosters.editor.EditorService
import dev.pigalot.cobbleboosters.effect.ActiveCardEffects
import dev.pigalot.cobbleboosters.effect.RideBonuses
import dev.pigalot.cobbleboosters.effect.SpawnLure
import dev.pigalot.cobbleboosters.registry.ModBlocks
import dev.pigalot.cobbleboosters.registry.ModComponents
import dev.pigalot.cobbleboosters.registry.ModItems
import dev.pigalot.cobbleboosters.set.SetService
import io.wispforest.accessories.api.AccessoriesCapability
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.minecraft.client.Minecraft
import net.minecraft.client.Screenshot
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Difficulty
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.decoration.ItemFrame
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.GameRules
import net.minecraft.world.level.GameType
import net.minecraft.world.level.LevelSettings
import net.minecraft.world.level.WorldDataConfiguration
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.levelgen.WorldOptions
import net.minecraft.world.level.levelgen.presets.WorldPresets
import org.lwjgl.glfw.GLFW
import org.slf4j.LoggerFactory
import java.io.File
import java.util.UUID

/**
 * Test-only scripted client (not in the mod jar). With `-Dcobbleboosters.clienttest=true` it creates a flat
 * creative world, sets up cards and a worn binder, opens screens, hovers cards, saves screenshots to
 * `<run dir>/screenshots/cbtest_*.png`, writes a result log and quits. Run with `gradlew runClientTest`.
 */
object ClientTestHarness : ClientModInitializer {
    private val LOG = LoggerFactory.getLogger("cobbleboosters-clienttest")
    private const val WORLD = "cbtest"

    private val steps = ArrayDeque<Step>()
    private var waitTicks = 0
    private var stepTicks = 0

    // Riding check: the mount and its stat before the card.
    private var rideEntityId = -1
    private var rideBase = 0.0
    private var rideSavedBinder: ItemStack = ItemStack.EMPTY
    private var rideSavedFirst: Pokemon? = null
    private const val STEP_TIMEOUT = 20 * 120
    private val results = mutableListOf<String>()

    private class Step(val name: String, val delay: Int = 10, val action: (Minecraft) -> Boolean)

    override fun onInitializeClient() {
        if (System.getProperty("cobbleboosters.clienttest") != "true") return
        LOG.info("Client test harness active")
        // The window opens without focus (NoFocusWindowMixin), so the game must not pause for that.
        ClientLifecycleEvents.CLIENT_STARTED.register { it.options.pauseOnLostFocus = false }
        script()
        ClientTickEvents.END_CLIENT_TICK.register(::tick)
        WorldRenderEvents.END.register { perfFrames++ }
    }

    private fun step(name: String, delay: Int = 10, action: (Minecraft) -> Boolean) {
        steps += Step(name, delay, action)
    }

    private fun tick(mc: Minecraft) {
        if (waitTicks > 0) {
            waitTicks--
            return
        }
        val current = steps.firstOrNull() ?: return
        stepTicks++
        if (stepTicks > STEP_TIMEOUT) {
            // A step that never completes (screen never opened etc.): record it and quit instead of hanging.
            results += "FAIL ${current.name}: timed out; screen=${mc.screen?.javaClass?.name}"
            LOG.error("Step '{}' timed out; screen={}", current.name, mc.screen?.javaClass?.name)
            shot(mc, "zz_timeout")
            File(mc.gameDirectory, "cbtest_results.txt").writeText(results.joinToString("\n") + "\n")
            steps.clear()
            mc.stop()
            return
        }
        val done = try {
            current.action(mc)
        } catch (e: Exception) {
            LOG.error("Step '{}' failed", current.name, e)
            results += "FAIL ${current.name}: $e"
            true
        }
        if (done) {
            LOG.info("Step done: {}", current.name)
            steps.removeFirst()
            stepTicks = 0
            pollTicks = 0
            waitTicks = steps.firstOrNull()?.delay ?: 0
        }
    }

    private const val PERF_MANY = 250

    private var perfBase: BlockPos = BlockPos.ZERO
    private var perfFrames = 0
    private var perfStart = 0L
    private val PERF_SPECIES = listOf("pikachu", "charizard", "bulbasaur", "squirtle", "eevee", "gengar", "lucario", "snorlax", "mew", "dragonite")

    /** 10 x 10 spots on the floor 2..11 blocks in front of the player. */
    private fun perfGrid() = (0 until 100).map { i -> perfBase.offset(i % 10 - 5, 0, -2 - i / 10) }

    /** Lets the scene settle, then counts rendered frames for 5 s and records the average. */
    private fun perfMeasure(label: String) {
        step("settle $label", 60) { _ -> true }
        step("start $label", 0) { _ ->
            perfFrames = 0
            perfStart = System.nanoTime()
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.baked = 0
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.missed = 0
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.noSlot = 0
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.failedBakes = 0
            true
        }
        step("read $label", 100) { _ ->
            val seconds = (System.nanoTime() - perfStart) / 1e9
            val fps = perfFrames / seconds
            val baker = dev.pigalot.cobbleboosters.client.card.CardFaceBaker
            results += "faces $label: ${baker.usage()}"
            results += String.format(
                java.util.Locale.ROOT,
                "perf %s: %.1f fps, %.2f ms a frame (faces baked %d, no slot %d, failed %d, live draws %.1f a frame)",
                label,
                fps,
                1000.0 / fps,
                baker.baked,
                baker.noSlot,
                baker.failedBakes,
                baker.missed / perfFrames.toDouble(),
            )
            true
        }
    }

    private fun shot(mc: Minecraft, name: String) {
        Screenshot.grab(mc.gameDirectory, "cbtest_$name.png", mc.mainRenderTarget) { LOG.info("Screenshot {}: {}", name, it.string) }
        results += "screenshot cbtest_$name.png"
    }

    /** Runs [block] on the integrated server thread against the server-side player and waits for it. */
    private fun onServer(mc: Minecraft, block: (ServerPlayer) -> Unit) {
        val server = mc.singleplayerServer ?: throw IllegalStateException("no integrated server")
        val uuid = mc.player!!.uuid
        server.submit { block(server.playerList.getPlayer(uuid)!!) }.join()
    }

    private fun card(species: String, rarity: String): ItemStack {
        val s = PokemonSpecies.getByName(species) ?: throw IllegalStateException("no species $species")
        val r = CardDataManager.data.raritiesById[dev.pigalot.cobbleboosters.data.parseId(rarity)]
        return PokemonCardItem.create(s, rarity = r) ?: throw IllegalStateException("could not roll $species")
    }

    /** Presses a binder menu button the way the screen does. */
    private fun menuButton(mc: Minecraft, id: Int) {
        val menu = (mc.screen as AbstractContainerScreen<*>).menu
        if (menu.clickMenuButton(mc.player!!, id)) mc.gameMode!!.handleInventoryButtonClick(menu.containerId, id)
    }

    /** A binder of [tier] holding these cards in the right storage positions. */
    private fun binderStack(tier: String, pokemon: List<ItemStack>, trainers: List<ItemStack> = emptyList(), items: List<ItemStack> = emptyList()): ItemStack {
        val all = MutableList(BinderMenu.STORAGE) { ItemStack.EMPTY }
        pokemon.forEachIndexed { i, s -> all[BinderMenu.POCKET_START + i] = s }
        trainers.forEachIndexed { i, s -> all[BinderMenu.TRAINER_START + i] = s }
        items.forEachIndexed { i, s -> all[BinderMenu.ITEM_START + i] = s }
        return ItemStack(ModItems.BINDER).also {
            it.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(all))
            it.set(ModComponents.BINDER_TIER, tier)
        }
    }

    /** Moves the mouse to a menu slot so the screen draws its tooltip. */
    private fun hover(mc: Minecraft, screen: AbstractContainerScreen<*>, slotIndex: Int) {
        val slot = screen.menu.slots[slotIndex]
        val left = field<Int>(screen, AbstractContainerScreen::class.java, "leftPos")
        val top = field<Int>(screen, AbstractContainerScreen::class.java, "topPos")
        val scale = mc.window.guiScale
        val x = (left + slot.x + 8) * scale
        val y = (top + slot.y + 8) * scale
        GLFW.glfwSetCursorPos(mc.window.window, x, y)
        setField(mc.mouseHandler, "xpos", x)
        setField(mc.mouseHandler, "ypos", y)
    }

    /** Moves the mouse over pocket [index] of the Sets tab's grid (first row). */
    private fun pointAtPocket(mc: Minecraft, index: Int) {
        val screen = mc.screen as AbstractContainerScreen<*>
        val left = field<Int>(screen, AbstractContainerScreen::class.java, "leftPos")
        val top = field<Int>(screen, AbstractContainerScreen::class.java, "topPos")
        // The binder screen draws at its own pixel scale, not the GUI scale.
        val scale = field<Int>(screen, dev.pigalot.cobbleboosters.client.ui.ScaledContainerScreen::class.java, "pixelScale").toDouble()
        val x = (left + dev.pigalot.cobbleboosters.binder.BinderLayout.CENTRE_X + 8 + index * 18 + 8) * scale
        val y = (top + dev.pigalot.cobbleboosters.binder.BinderLayout.FRAME_Y + 6 + 8) * scale
        GLFW.glfwSetCursorPos(mc.window.window, x, y)
        setField(mc.mouseHandler, "xpos", x)
        setField(mc.mouseHandler, "ypos", y)
    }

    private fun <T> field(obj: Any, cls: Class<*>, name: String): T {
        val f = cls.getDeclaredField(name).also { it.isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return f.get(obj) as T
    }

    private fun setField(obj: Any, name: String, value: Double) {
        val f = obj.javaClass.getDeclaredField(name).also { it.isAccessible = true }
        f.setDouble(obj, value)
    }

    // ---- waiting, the editor and the Sets tab -------------------------------------------------------------------------

    /** Ticks the current waiting step has waited (reset when a step ends). */
    private var pollTicks = 0

    /** A step that waits for [ready] (at most [limit] ticks, then a FAIL), then runs [then]. */
    private fun waitStep(name: String, delay: Int = 5, limit: Int = 400, ready: (Minecraft) -> Boolean, then: (Minecraft) -> Unit) {
        step(name, delay) { mc ->
            val ok = ready(mc)
            if (!ok && ++pollTicks < limit) return@step false
            if (!ok) results += "FAIL $name: timed out"
            then(mc)
            true
        }
    }

    private const val PROF = "cbclient:kanto_professor"
    private const val DUP = "cbclient:kanto_professor_dup"
    private const val KANTO = "cbclient:kanto_starters"
    private const val NETHER = "cbclient:nether_relics"

    private fun editorScreen(mc: Minecraft) = mc.screen as EditorScreen

    private fun editorButton(screen: Screen, key: String): Button? =
        screen.children().filterIsInstance<Button>().firstOrNull { it.message.string == Component.translatable(key).string }

    private fun nameOf(json: String): String? = try {
        JsonParser.parseString(json).asJsonObject.get("name")?.asString
    } catch (e: Exception) {
        null
    }

    private fun sameJson(a: String, b: String): Boolean = try {
        JsonParser.parseString(a) == JsonParser.parseString(b)
    } catch (e: Exception) {
        false
    }

    /** The top-level keys whose values differ, for a failure line. */
    private fun jsonDiff(form: String, server: String): String {
        val a = runCatching { JsonParser.parseString(form) }.getOrNull()
        val b = runCatching { JsonParser.parseString(server) }.getOrNull()
        if (a !is JsonObject || b !is JsonObject) return "form ${form.take(200)} / server ${server.take(200)}"
        return (a.keySet() + b.keySet()).filter { a.get(it) != b.get(it) }.take(4).joinToString("; ") { k ->
            "$k: form ${a.get(k)?.toString()?.take(150)} / server ${b.get(k)?.toString()?.take(150)}"
        }
    }

    /** Types the open entry's name into its name box; false if there is none. */
    private fun setNameBox(screen: EditorScreen, name: String): Boolean {
        val now = nameOf(screen.editTextForTest()) ?: return false
        val box = screen.children().filterIsInstance<EditBox>().firstOrNull { it.value == now } ?: return false
        box.value = name
        return true
    }

    /** The trainer card [PROF]'s name on the server. */
    private fun serverName(mc: Minecraft): String? {
        var name: String? = null
        onServer(mc) { _ -> name = EditorService.current("trainer_card", parseId(PROF))?.asJsonObject?.get("name")?.asString }
        return name
    }

    /** Someone else (not this screen) saves [PROF] with [name]. */
    private fun renameOnServer(mc: Minecraft, name: String) {
        onServer(mc) { _ ->
            val now = EditorService.current("trainer_card", parseId(PROF))!!.asJsonObject.deepCopy()
            now.addProperty("name", name)
            val r = EditorService.save("Rival", "save", "trainer_card", parseId(PROF), now)
            if (r !is EditorService.Result.Ok) results += "FAIL rename $PROF on the server: $r"
        }
    }

    /** The editor layer and the history length, to tell whether anything changed. */
    private fun layerSnapshot(): String = EditorLayer.files.toSortedMap().entries.joinToString("\n") { (f, m) ->
        f + ": " + m.entries.sortedBy { it.key.toString() }.joinToString { "${it.key}=${it.value}" }
    } + "\nhistory " + EditorService.history(5000).size

    private var layerBefore = ""

    /** Entries for the form round-trip (folder, id), and whether the first has been asked for. */
    private val roundTrip = ArrayDeque<Pair<String, String>>()
    private var roundTripAsked = false

    /** [PROF] before the editor flows, put back after them. */
    private var flowOriginal = ""

    /**
     * The open entry's form, untouched, must be the server's JSON on every page; then every box set to its own text
     * (a click and an edit that changes nothing) should be too (a WARN: a value the form shows but can't write back).
     */
    private fun checkRoundTrip(screen: EditorScreen, folder: String, id: String) {
        val server = ClientEditor.json
        if (!screen.formShownForTest()) {
            results += "form round-trip $folder $id: not shown as a form (JSON only)"
            return
        }
        val pages = FormSpecs.of(folder).filter { (it.kind as? FieldKind.Objects)?.page == true }.map { it.key }
        var bad = 0
        for (page in listOf<String?>(null) + pages) {
            screen.formPage(page)
            val text = screen.editTextForTest()
            if (!sameJson(text, server)) {
                bad++
                results += "FAIL form round-trip $folder $id (${page ?: "general"} page): ${jsonDiff(text, server)}"
            } else {
                for (b in screen.children().filterIsInstance<EditBox>().toList()) {
                    val same = b.value
                    b.value = same
                }
                val touched = screen.editTextForTest()
                if (!sameJson(touched, server)) results += "WARN form touch $folder $id (${page ?: "general"} page): ${jsonDiff(touched, server)}"
            }
            screen.dropEditForTest()
        }
        screen.formPage(null)
        if (bad == 0) results += "form round-trip $folder $id: ok (${pages.size + 1} pages)"
    }

    private fun binderScreen(mc: Minecraft) = mc.screen as BinderScreen

    private fun clickAt(mc: Minecraft, p: Pair<Double, Double>) {
        binderScreen(mc).mouseClicked(p.first, p.second, 0)
    }

    /** [set]'s pockets on the server: slot to the card's data. */
    private fun serverPockets(mc: Minecraft, set: String): Map<Int, CardData?> {
        var out: Map<Int, CardData?> = emptyMap()
        onServer(mc) { player -> out = SetService.store(player).pockets[parseId(set)]?.mapValues { it.value.get(ModComponents.CARD) }.orEmpty() }
        return out
    }

    private fun serverCarried(mc: Minecraft): ItemStack {
        var out = ItemStack.EMPTY
        onServer(mc) { player -> out = player.containerMenu.carried.copy() }
        return out
    }

    /** Puts a new [species] card of [rarity] in the server player's hand (the cursor) in the open menu. */
    private fun carry(mc: Minecraft, species: String, rarity: String) {
        onServer(mc) { player ->
            player.containerMenu.setCarried(card(species, rarity))
            player.containerMenu.broadcastChanges()
        }
    }

    /** The Nether Relics pocket the Sets tab test locks a card into. */
    private var lockPocket = -1
    private var fillBefore = 0

    private fun script() {
        step("wait for title screen", 0) { mc ->
            // Always show the big card preview in tooltips so screenshots capture it (after the mod loaded its config).
            ClientConfig.current.cardPreview = ClientConfig.Preview.ALWAYS
            val screen = mc.screen
            if (screen != null && screen !is TitleScreen && screen.javaClass.simpleName.contains("Onboarding")) {
                // Fresh game dirs open the accessibility onboarding screen first.
                mc.options.onboardAccessibility = false
                mc.options.save()
                mc.setScreen(TitleScreen())
            }
            mc.screen is TitleScreen
        }

        step("create flat creative world", 20) { mc ->
            File(mc.gameDirectory, "saves/$WORLD").deleteRecursively()
            val settings = LevelSettings(
                WORLD,
                GameType.CREATIVE,
                false,
                Difficulty.PEACEFUL,
                true,
                GameRules(),
                WorldDataConfiguration.DEFAULT,
            )
            mc.createWorldOpenFlows().createFreshLevel(
                WORLD,
                settings,
                WorldOptions(42L, false, false),
                { registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions() },
                TitleScreen(),
            )
            true
        }

        step("wait for world", 0) { mc -> mc.player != null && mc.level != null && mc.screen == null }

        step("set up player", 100) { mc ->
            onServer(mc) { player ->
                player.setGameMode(GameType.SURVIVAL)
                player.serverLevel().setDayTime(6000)
                player.inventory.clearContent()
                val cards = listOf(
                    card("pikachu", "common"),
                    card("charizard", "illustration_rare"),
                    card("mewtwo", "hyper_rare"),
                    card("squirtle", "uncommon"),
                    card("gengar", "ultra_rare"),
                    card("eevee", "double_rare"),
                )
                cards.forEachIndexed { i, c -> player.inventory.setItem(i, c) }
                val worn = binderStack("gold", cards.map { it.copy() } + listOf(card("onix", "rare"), card("lapras", "special_illustration_rare")))
                AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, worn)
                // Held binder: Gold (3 pages) with a page and a half of cards, trainers and party items, to show it all.
                val more = listOf("bulbasaur", "charmander", "jigglypuff", "psyduck", "snorlax", "dragonite", "lapras", "onix", "vulpix", "glaceon")
                    .map { card(it, listOf("common", "uncommon", "rare", "double_rare").random()) }
                val trainers = listOf("card_collector", "field_researcher").map {
                    TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId(it))!!
                }
                val itemCards = listOf("snowfall_charm", "swift_scarf", "strength_band").map {
                    TrainerCardItem.create(
                        dev.pigalot.cobbleboosters.data.parseId(it),
                        CustomCardKind.ITEM
                    )!!
                }
                val held = binderStack("gold", cards.map { it.copy() } + more, trainers, itemCards)
                // Add-ons: the Collection tab, and a Workshop with dusting and grading.
                held.set(ModComponents.BINDER_ADDONS, listOf("collection_link", "dust_pocket", "loupe").map { dev.pigalot.cobbleboosters.data.parseId(it) })
                // Collection: 30 personal cards, and a stand-in FTB party team (FTB Teams isn't in the dev client).
                val team = TeamRef(
                    UUID.nameUUIDFromBytes("cbtest".toByteArray()),
                    "Snowball Squad",
                    setOf(player.uuid)
                )
                TeamLookup.override = { if (it == player.uuid) team else null }
                val names = listOf(
                    "pikachu", "charizard", "growlithe", "vulpix", "magikarp", "eevee", "gengar", "abra", "machop", "geodude",
                    "ponyta", "slowpoke", "magnemite", "seel", "shellder", "gastly", "onix", "drowzee", "krabby", "voltorb"
                )
                for (n in names + names.take(
                    10
                )) {
                    CollectionService.store(
                        player,
                        card(n, listOf("common", "uncommon", "rare", "ultra_rare").random()),
                        false
                    )
                }
                for (n in names.take(8)) CollectionService.store(player, card(n, "rare"), true)
                player.inventory.setItem(8, held)
                player.inventory.selected = 8
                ActiveCardEffects.update(player)
                results += "server totals: ${ActiveCardEffects.totals(player)}"
            }
            true
        }

        step("hotbar in world", 40) { mc ->
            mc.toasts.clear()
            shot(mc, "01_world")
            true
        }

        // A wild Pokémon that cards drew in, in front of the player: its name tag shows the card icon.
        step("spawn lured pokemon", 40) { mc ->
            onServer(mc) { player ->
                val pokemon = PokemonProperties.parse("eevee level=10").create()
                pokemon.forcedAspects = pokemon.forcedAspects + SpawnLure.ASPECT
                val entity = PokemonEntity(player.serverLevel(), pokemon)
                val look = player.lookAngle
                entity.moveTo(player.x + look.x * 4, player.y, player.z + look.z * 4, player.yRot + 180f, 0f)
                entity.setNoAi(true)
                player.serverLevel().addFreshEntity(entity)
            }
            true
        }
        // Look down at it: Cobblemon draws a wild Pokémon's name tag while you look at it.
        step("look at lured pokemon", 20) { mc ->
            mc.player!!.xRot = 22f
            true
        }
        step("shot lured name tag", 5) { mc ->
            shot(mc, "01b_lured_name_tag")
            mc.player!!.xRot = 0f
            true
        }
        step("open settings", 10) { mc ->
            mc.setScreen(SettingsScreen(null))
            true
        }
        step("shot settings", 5) { mc ->
            shot(mc, "01c_settings")
            mc.setScreen(null)
            true
        }

        // Riding: a Swift Saddle (+15% ride speed) on the first party Pokémon must reach this client, and riding works.
        step("ride: send out arcanine", 20) { mc ->
            onServer(mc) { player ->
                val pokemon = PokemonProperties.parse("arcanine level=50").create()
                val party = Cobblemon.storage.getParty(player)
                // First in the party (the binder's first item card slot); whoever was there comes back afterwards.
                val first = PartyPosition(0)
                rideSavedFirst = party.get(0)
                party.set(first, pokemon)
                val entity = PokemonEntity(player.serverLevel(), pokemon)
                val look = player.lookAngle
                entity.moveTo(player.x + look.x * 4, player.y, player.z + look.z * 4, player.yRot + 180f, 0f)
                player.serverLevel().addFreshEntity(entity)
                pokemon.state = SentOutState(entity)
                rideEntityId = entity.id
            }
            true
        }
        step("ride: stat before the card", 0) { mc ->
            val entity = mc.level?.getEntity(rideEntityId) as? PokemonEntity ?: return@step false
            rideBase = entity.getRideStat(RidingStat.SPEED, RidingStyle.LAND, 0.0, 1.0)
            rideBase > 0
        }
        step("ride: wear the saddle", 5) { mc ->
            onServer(mc) { player ->
                val slot = AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories
                rideSavedBinder = slot.getItem(0).copy()
                val binder = rideSavedBinder.copy()
                val contents = BinderMenu.contents(binder)
                contents[BinderMenu.ITEM_START] =
                    TrainerCardItem.create(
                        dev.pigalot.cobbleboosters.data.parseId("swift_saddle"),
                        CustomCardKind.ITEM,
                    )!!
                binder.set(ModComponents.BINDER_CONTENTS, ItemContainerContents.fromItems(contents))
                slot.setItem(0, binder)
                ActiveCardEffects.update(player)
                RideBonuses.update(player)
            }
            true
        }
        // Waits until the bonus arrives (a step that never finishes fails the run after 2 minutes).
        step("ride: bonus reached the client", 0) { mc ->
            val entity = mc.level?.getEntity(rideEntityId) as? PokemonEntity ?: return@step false
            val now = entity.getRideStat(RidingStat.SPEED, RidingStyle.LAND, 0.0, 1.0)
            val ratio = now / rideBase
            if (kotlin.math.abs(ratio - 1.15) < 1e-6) {
                results += "ride bonus on the client: speed x" + String.format(java.util.Locale.ROOT, "%.4f", ratio)
                true
            } else {
                false
            }
        }
        step("ride: mount", 20) { mc ->
            onServer(mc) { player ->
                val entity = player.serverLevel().getEntity(rideEntityId) ?: return@onServer
                results += "mounted: " + player.startRiding(entity, true)
            }
            true
        }
        step("ride: shot", 5) { mc ->
            shot(mc, "01d_riding")
            true
        }
        step("ride: clean up", 10) { mc ->
            onServer(mc) { player ->
                player.stopRiding()
                val entity = player.serverLevel().getEntity(rideEntityId) as? PokemonEntity
                val party = Cobblemon.storage.getParty(player)
                entity?.let { party.remove(it.pokemon) }
                rideSavedFirst?.let { party.set(PartyPosition(0), it) }
                entity?.discard()
                AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, rideSavedBinder)
                ActiveCardEffects.update(player)
            }
            true
        }

        step("open inventory", 5) { mc ->
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        // InventoryMenu: hotbar slots are 36..44
        for ((i, name) in listOf(0 to "pikachu", 1 to "charizard", 2 to "mewtwo", 4 to "gengar")) {
            step("hover $name", 10) { mc ->
                hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + i)
                true
            }
            step("shot $name", 5) { mc ->
                shot(mc, "02_inventory_$name")
                true
            }
        }
        step("hover binder", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 44)
            true
        }
        step("shot binder tooltip", 5) { mc ->
            shot(mc, "03_binder_tooltip")
            true
        }
        step("close inventory", 5) { mc ->
            mc.setScreen(null)
            true
        }

        step("open held binder", 5) { mc ->
            onServer(mc) { player -> ModItems.BINDER.use(player.serverLevel(), player, InteractionHand.MAIN_HAND) }
            true
        }
        step("wait for binder screen", 0) { mc -> mc.screen is AbstractContainerScreen<*> }
        step("binder screen", 10) { mc ->
            shot(mc, "04_binder")
            true
        }
        step("hover card in binder", 5) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 2)
            true
        }
        step("binder card tooltip", 5) { mc ->
            shot(mc, "05_binder_card_tooltip")
            true
        }
        step("next spread", 5) { mc ->
            menuButton(mc, BinderMenu.BUTTON_NEXT)
            true
        }
        step("binder spread 2", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 70)
            shot(mc, "05b_binder_spread2")
            true
        }
        step("collection tab", 5) { mc ->
            menuButton(mc, BinderMenu.BUTTON_TAB_COLLECTION)
            true
        }
        step("collection personal", 15) { mc ->
            shot(mc, "05c_collection_personal")
            true
        }
        step("collection team", 5) { mc ->
            menuButton(mc, BinderMenu.BUTTON_SECTION_TEAM)
            true
        }
        step("collection team shot", 15) { mc ->
            shot(mc, "05d_collection_team")
            true
        }
        step("collection filter", 5) { mc ->
            ClientCollection.effect = ClientCollection.EffectGroup.CATCH
            true
        }
        step("collection filter shot", 5) { mc ->
            shot(mc, "05e_collection_filtered")
            true
        }
        step("sets tab", 5) { mc ->
            ClientCollection.effect = ClientCollection.EffectGroup.ANY
            onServer(mc) { player ->
                val set = dev.pigalot.cobbleboosters.data.parseId("cbclient:kanto_starters")
                listOf(card("bulbasaur", "common"), card("charmander", "rare"), card("charizard", "ultra_rare"), card("squirtle", "uncommon"))
                    .forEach { dev.pigalot.cobbleboosters.set.SetService.place(player, it, set) }
                dev.pigalot.cobbleboosters.set.SetService.see(player, listOf(card("pikachu", "rare")))
            }
            menuButton(mc, BinderMenu.BUTTON_TAB_SETS)
            ClientPlayNetworking.send(
                dev.pigalot.cobbleboosters.set.SetActionPayload(0, dev.pigalot.cobbleboosters.data.parseId("cbclient:kanto_starters"), -1, false),
            )
            true
        }
        step("point at a pocket", 20) { mc ->
            pointAtPocket(mc, 2)
            true
        }
        step("sets tab shot", 5) { mc ->
            shot(mc, "05f_sets")
            true
        }
        step("gated card", 5) { mc ->
            onServer(mc) { player ->
                val kind = dev.pigalot.cobbleboosters.card.CustomCardKind.TRAINER
                player.inventory.setItem(7, TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("cbclient:kanto_professor"), kind)!!)
            }
            true
        }
        step("hover gated card", 10) { mc ->
            val screen = mc.screen as AbstractContainerScreen<*>
            hover(mc, screen, screen.menu.slots.indexOfFirst { it.container is net.minecraft.world.entity.player.Inventory && it.containerSlot == 7 })
            true
        }
        step("gated card off shot", 5) { mc ->
            shot(mc, "05h_gated_off")
            true
        }
        step("finish the set", 5) { mc ->
            onServer(mc) { player ->
                val set = dev.pigalot.cobbleboosters.data.parseId("cbclient:kanto_starters")
                listOf(
                    card("ivysaur", "common"),
                    card("venusaur", "ultra_rare"),
                    card("charmeleon", "common"),
                    card("wartortle", "common"),
                    card("blastoise", "hyper_rare"),
                    card("pikachu", "common"),
                ).forEach { dev.pigalot.cobbleboosters.set.SetService.place(player, it, set) }
            }
            true
        }
        step("gated card on shot", 20) { mc ->
            shot(mc, "05i_gated_on")
            true
        }
        // The finished set as the client has it: the gate's multiplier and the pockets are the server's.
        step("finished set on the client", 5) { mc ->
            val gate = ClientSets.cardGates[parseId(PROF)]?.firstNotNullOfOrNull { it.second }
                ?: SetGate(parseId(KANTO), null, GateScale.RARITY).also { results += "FAIL set gate of $PROF not synced to the client" }
            var server = -1.0
            var pockets: Map<Int, CardData?> = emptyMap()
            onServer(mc) { player ->
                server = SetService.multiplier(player, gate, null)
                pockets = SetService.store(player).pockets[parseId(KANTO)]?.mapValues { it.value.get(ModComponents.CARD) }.orEmpty()
            }
            val client = ClientSets.multiplier(gate, null)
            val view = ClientSets.view?.takeIf { it.set == parseId(KANTO) }?.pockets?.mapValues { it.value.get(ModComponents.CARD) }
            val ok = server > 0 && kotlin.math.abs(client - server) < 1e-9 && view == pockets
            if (!ok && ++pollTicks < 200) return@step false
            if (ok) {
                results += "finished set on the client: multiplier $client, ${pockets.size} pockets"
            } else {
                results += "FAIL finished set on the client: multiplier client $client server $server; pockets client ${view?.keys} server ${pockets.keys}"
            }
            true
        }
        step("marked card", 5) { mc ->
            onServer(mc) { player ->
                val marked = card("squirtle", "rare")
                marked.set(ModComponents.CARD, marked.get(ModComponents.CARD)!!.copy(set = dev.pigalot.cobbleboosters.data.parseId("cbclient:kanto_starters")))
                player.inventory.setItem(6, marked)
            }
            true
        }
        step("hover marked card", 10) { mc ->
            val screen = mc.screen as AbstractContainerScreen<*>
            hover(mc, screen, screen.menu.slots.indexOfFirst { it.container is net.minecraft.world.entity.player.Inventory && it.containerSlot == 6 })
            true
        }
        step("marked card shot", 5) { mc ->
            shot(mc, "05j_marked_card")
            true
        }
        step("owned set", 5) { mc ->
            ClientPlayNetworking.send(
                dev.pigalot.cobbleboosters.set.SetActionPayload(0, dev.pigalot.cobbleboosters.data.parseId("cbclient:seen_it_all"), -1, false)
            )
            true
        }
        step("point at an owned pocket", 20) { mc ->
            pointAtPocket(mc, 1)
            true
        }
        step("owned set shot", 5) { mc ->
            shot(mc, "05g_sets_owned")
            true
        }
        // Clicks on the Sets tab, through mouseClicked: the set list, a slotted pocket, a locked set, a dust swap, Fill.
        step("sets click: pick a set in the list", 5) { mc ->
            val p = binderScreen(mc).setRowPointForTest(parseId(KANTO))
            if (p == null) {
                results += "FAIL sets click: $KANTO not in the set list"
            } else {
                clickAt(mc, p)
                if (ClientSets.selected != parseId(KANTO)) results += "FAIL sets click: a click on a set's row didn't select it (${ClientSets.selected})"
            }
            true
        }
        waitStep("sets click: set viewed", 5, 200, { _ -> ClientSets.view?.set == parseId(KANTO) }) { mc ->
            if (!binderScreen(mc).menu.carried.isEmpty) results += "FAIL sets click: something in the hand before the slotted test"
            // Empty hand on a filled pocket of a slotted set: the card comes out to the hand.
            clickAt(mc, binderScreen(mc).pocketPointForTest(0))
        }
        waitStep("sets click: taken out", 5, 200, { mc -> !binderScreen(mc).menu.carried.isEmpty && 0 !in serverPockets(mc, KANTO) }) { mc ->
            val held = binderScreen(mc).menu.carried.get(ModComponents.CARD)?.species?.path
            if (held != "bulbasaur") results += "FAIL sets click: took out '$held', not pocket 1's bulbasaur"
            // Carried onto the open pocket: one click puts it back.
            clickAt(mc, binderScreen(mc).pocketPointForTest(0))
        }
        waitStep("sets click: put back", 5, 200, { mc -> binderScreen(mc).menu.carried.isEmpty && 0 in serverPockets(mc, KANTO) }) { _ -> }
        // A locked set: the first click only arms the pocket; the second locks the card in.
        step("sets click: carry a fire card", 5) { mc ->
            carry(mc, "charmander", "common")
            true
        }
        waitStep("sets click: open the locked set", 5, 200, { mc -> !binderScreen(mc).menu.carried.isEmpty }) { mc ->
            val p = binderScreen(mc).setRowPointForTest(parseId(NETHER))
            if (p == null) results += "FAIL sets click: $NETHER not in the set list" else clickAt(mc, p)
        }
        waitStep("sets click: locked set viewed", 5, 200, { _ -> ClientSets.view?.set == parseId(NETHER) }) { mc ->
            lockPocket = ClientSets.get(parseId(NETHER))?.slots?.indexOfFirst { it.species?.path == "charmander" } ?: -1
            if (lockPocket < 0) {
                results += "FAIL sets click: no charmander pocket in $NETHER"
            } else {
                clickAt(mc, binderScreen(mc).pocketPointForTest(lockPocket))
                if (binderScreen(mc).pendingLockForTest() != lockPocket) results += "FAIL sets click: a first click on a locked pocket didn't arm it"
            }
        }
        step("sets click: first click sent nothing", 15) { mc ->
            if (lockPocket >= 0) {
                if (serverPockets(mc, NETHER).isNotEmpty() || serverCarried(mc).isEmpty) {
                    results += "FAIL sets click: one click on a locked pocket locked the card in"
                }
                clickAt(mc, binderScreen(mc).pocketPointForTest(lockPocket))
            }
            true
        }
        waitStep("sets click: locked in", 5, 200, { mc -> lockPocket < 0 || lockPocket in serverPockets(mc, NETHER) }) { mc ->
            if (lockPocket >= 0 && !serverCarried(mc).isEmpty) results += "FAIL sets click: the card stayed in the hand after locking in"
        }
        // A better card onto the locked (dust) pocket: also two clicks, and the old card turns to dust.
        step("sets click: carry a better card", 5) { mc ->
            carry(mc, "charmander", "rare")
            true
        }
        waitStep("sets click: swap first click", 5, 200, { mc ->
            binderScreen(mc).menu.carried.get(ModComponents.CARD)?.rarity?.path == "rare"
        }) { mc ->
            if (lockPocket >= 0) {
                clickAt(mc, binderScreen(mc).pocketPointForTest(lockPocket))
                if (binderScreen(mc).pendingLockForTest() != lockPocket) {
                    results += "FAIL sets click: a swap that dusts the old card didn't ask for a second click"
                }
            }
        }
        step("sets click: swap first click sent nothing", 15) { mc ->
            if (lockPocket >= 0) {
                val now = serverPockets(mc, NETHER)[lockPocket]?.rarity?.path
                if (now != "common") results += "FAIL sets click: one click swapped the locked card (now $now)"
                clickAt(mc, binderScreen(mc).pocketPointForTest(lockPocket))
            }
            true
        }
        waitStep("sets click: swapped", 5, 200, { mc -> lockPocket < 0 || serverPockets(mc, NETHER)[lockPocket]?.rarity?.path == "rare" }) { mc ->
            val back = serverCarried(mc)
            if (lockPocket >= 0 && !back.isEmpty) results += "FAIL sets click: the swapped-out card came back (${back.hoverName.string}); a dust set dusts it"
        }
        // Fill on a locked set: the first click arms it and sends nothing; picking a set in the list disarms it.
        step("sets click: fill arms first", 5) { mc ->
            fillBefore = serverPockets(mc, NETHER).size
            clickAt(mc, binderScreen(mc).fillPointForTest())
            if (binderScreen(mc).pendingLockForTest() != -2) results += "FAIL sets click: Fill on a locked set didn't ask for a second click"
            true
        }
        step("sets click: fill sent nothing", 15) { mc ->
            if (serverPockets(mc, NETHER).size != fillBefore) results += "FAIL sets click: one click on Fill filled a locked set"
            val p = binderScreen(mc).setRowPointForTest(parseId(KANTO))
            if (p != null) clickAt(mc, p)
            if (binderScreen(mc).pendingLockForTest() != -1) results += "FAIL sets click: picking a set didn't disarm Fill"
            true
        }
        waitStep("sets click: back on kanto", 5, 200, { _ -> ClientSets.view?.set == parseId(KANTO) }) { _ -> }
        step("close binder", 5) { mc ->
            ClientCollection.effect = ClientCollection.EffectGroup.ANY
            mc.player!!.closeContainer()
            true
        }

        step("effects command", 5) { mc ->
            mc.player!!.connection.sendCommand("cobbleboosters effects")
            true
        }
        step("chat", 20) { mc ->
            shot(mc, "06_effects_chat")
            true
        }

        // The card data editor: open, pick an entry, save an edit live, a refused save, history, then put it back.
        step("open editor", 5) { mc ->
            mc.player!!.connection.sendCommand("cobbleboosters editor")
            true
        }
        step("editor open", 10) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (mc.screen is dev.pigalot.cobbleboosters.client.EditorScreen && e.entries.isNotEmpty()) {
                e.send("get", id = "cbclient:kanto_professor")
                true
            } else {
                false
            }
        }
        step("editor entry", 10) { mc ->
            dev.pigalot.cobbleboosters.client.ClientEditor.id == "cbclient:kanto_professor" && ClientEditorWait.settled(mc)
        }
        step("editor entry shot", 5) { mc ->
            shot(mc, "13a_editor_entry")
            true
        }
        step("editor save", 5) { _ ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            e.messages = emptyList()
            e.send("save", id = "cbclient:kanto_professor", body = e.fingerprint + "\n" + e.json.replace("\"value\": 0.05", "\"value\": 0.07"))
            true
        }
        step("editor saved", 10) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.messages.isEmpty()) return@step false
            if (!e.ok) {
                results += "FAIL editor save: ${e.messages}"
                return@step true
            }
            // The entry comes after the result.
            "0.07" in e.json && ClientEditorWait.settled(mc)
        }
        step("editor saved shot", 5) { mc ->
            shot(mc, "13b_editor_saved")
            true
        }
        step("editor form edit", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            // The form is the default view: the catch rate value box, changed and saved with the Save button.
            // Select the catch rate effect's row in the effects table; its value box is then in view.
            screen.formSelect("/effects", 1)
            val boxes = screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>()
            val value = boxes.firstOrNull { it.value == "0.07" || it.value == "0.05" }
            if (value == null) {
                results += "FAIL editor form: no value box (${boxes.map { it.value }})"
                return@step true
            }
            value.value = "0.08"
            dev.pigalot.cobbleboosters.client.ClientEditor.messages = emptyList()
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.save").string }
                .onPress()
            true
        }
        step("editor form saved", 5) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.messages.isEmpty()) return@step false
            if (!e.ok) {
                results += "FAIL editor form save: ${e.messages}"
                return@step true
            }
            "0.08" in e.json && ClientEditorWait.settled(mc)
        }
        step("editor form shot", 5) { mc ->
            shot(mc, "13g_editor_form")
            true
        }
        step("editor form remove line", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            repeat(20) { screen.mouseScrolled(screen.width - 40.0, 120.0, 0.0, 1.0) }
            val buttons = { screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>() }
            // Add a description line, then remove it with a real click, then press Space: the removed button must not fire again.
            // The description's + is the first + (it sits on the last line's row); the new line's ✕ is just left of it.
            buttons().first { it.message.string == "+" }.onPress()
            val plus = buttons().first { it.message.string == "+" }
            val lineX = plus.x - 22
            val crosses = buttons().filter { it.message.string == "✕" && it.x == lineX }
            val remove = crosses.maxByOrNull { it.y } ?: error("no remove button")
            val before = crosses.size
            screen.mouseClicked(remove.x + 5.0, remove.y + 5.0, 0)
            val after = buttons().count { it.message.string == "✕" && it.x == lineX }
            if (after != before - 1) results += "FAIL editor form remove: a click on a line's ✕ left $after of $before"
            screen.keyPressed(32, 0, 0)
            screen.keyPressed(257, 0, 0)
            dev.pigalot.cobbleboosters.client.ClientEditor.messages = emptyList()
            buttons().first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.save").string }.onPress()
            true
        }
        step("editor form removed line saved", 5) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.messages.isEmpty() || !ClientEditorWait.settled(mc)) return@step false
            val lines = com.google.gson.JsonParser.parseString(e.json).asJsonObject.get("description")
            if (!e.ok ||
                lines == null ||
                !lines.isJsonArray ||
                lines.asJsonArray.size() != 1
            ) {
                results += "FAIL editor form lines: ok=${e.ok} ${e.messages} $lines"
            }
            true
        }
        step("editor bad save", 5) { _ ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            e.messages = emptyList()
            e.send(
                "save",
                id = "cbclient:kanto_professor",
                body =
                e.fingerprint + "\n" + e.json.replace("cobbleboosters:catch_rate", "cobbleboosters:no_such_effect")
            )
            true
        }
        step("editor refused", 10) { _ ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.messages.isEmpty()) return@step false
            if (e.ok || e.messages.none { "no_such_effect" in it }) results += "FAIL editor bad save: ok=${e.ok} ${e.messages}"
            true
        }
        step("editor refused shot", 5) { mc ->
            shot(mc, "13c_editor_refused")
            true
        }
        step("editor error jump", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            // The refusal says "effect 2: unknown effect ...": Next selects that row with the cursor in its effect box.
            if (!screen.formNext()) {
                results += "FAIL editor error jump: Next found nothing"
                return@step true
            }
            val box = screen.focused as? net.minecraft.client.gui.components.EditBox
            if (box?.value != "cobbleboosters:catch_rate") results += "FAIL editor error jump: focused ${box?.value}"
            true
        }
        step("editor error jump shot", 5) { mc ->
            shot(mc, "13o_editor_error_jump")
            // Up in a table row's box selects the row above, cursor in the same column.
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(265, 0, 0)
            true
        }
        step("editor table key", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val box = screen.focused as? net.minecraft.client.gui.components.EditBox
            if (box?.value != "cobbleboosters:experience") results += "FAIL editor table key: focused ${box?.value}"
            true
        }
        step("editor history", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.history").string }
                .onPress()
            true
        }
        step("editor history shown", 5) { mc ->
            dev.pigalot.cobbleboosters.client.ClientEditor.history.isNotEmpty() && ClientEditorWait.settled(mc)
        }
        step("editor history shot", 5) { mc ->
            shot(mc, "13d_editor_history")
            true
        }
        step("editor export", 5) { mc ->
            val b = editorButton(editorScreen(mc), "screen.cobbleboosters.editor.export")
            if (b == null) {
                results += "FAIL editor export: no button"
            } else {
                ClientEditor.messages = emptyList()
                b.onPress()
            }
            true
        }
        waitStep("editor exported", 5, 200, { mc ->
            ClientEditor.lastAction == "export" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { _ ->
            val e = ClientEditor
            val line = e.messages.firstOrNull().orEmpty()
            val path = line.removePrefix("Exported to ").trim()
            if (!e.ok || !line.startsWith("Exported to ") || !File(path).isFile) results += "FAIL editor export: ok=${e.ok} '$line'"
            e.messages = emptyList()
        }
        step("editor tools", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.tools").string }
                .onPress()
            dev.pigalot.cobbleboosters.client.ClientEditor.toolLines = emptyList()
            dev.pigalot.cobbleboosters.client.ClientEditor.send("tool", body = "test_booster cobbleboosters:standard 50")
            true
        }
        step("editor tool output", 5) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.toolLines.isEmpty() || !ClientEditorWait.settled(mc)) return@step false
            if (!e.toolOk || e.toolLines.none { "50 packs" in it }) results += "FAIL editor tool: ${e.toolLines}"
            true
        }
        step("editor tools shot", 5) { mc ->
            shot(mc, "13e_editor_tools")
            true
        }
        // Only the listed commands run from Tools, and none longer than 512 characters; nothing changes.
        step("editor tools refused: before", 5) { mc ->
            onServer(mc) { _ -> layerBefore = layerSnapshot() }
            true
        }
        for ((label, cmd) in listOf("clear all" to "editor clear all", "op" to "op x", "600 characters" to "find card " + "a".repeat(590))) {
            step("editor tools refused: $label", 5) { _ ->
                ClientEditor.toolLines = emptyList()
                ClientEditor.send("tool", body = cmd)
                true
            }
            waitStep("editor tools refused: $label reply", 5, 200, { mc -> ClientEditor.toolLines.isNotEmpty() && ClientEditorWait.settled(mc) }) { _ ->
                val e = ClientEditor
                if (e.toolOk || e.toolLines.none { "not a tool command" in it }) {
                    results += "FAIL editor tools ran '$label': ok=${e.toolOk} ${e.toolLines.take(3)}"
                }
            }
        }
        step("editor tools refused: nothing changed", 5) { mc ->
            var after = ""
            onServer(mc) { _ -> after = layerSnapshot() }
            if (after != layerBefore) results += "FAIL editor tools: a refused command changed the editor layer or history"
            true
        }
        // All ▾: every preset by folder; Enter picks the first, which fills the box with the open entry's id.
        step("editor tools all", 5) { mc ->
            val screen = editorScreen(mc)
            val all = editorButton(screen, "screen.cobbleboosters.editor.tools.all")
            if (all == null) {
                results += "FAIL editor tools all: no button"
                return@step true
            }
            all.onPress()
            if (screen.overlayObjectForTest() !is FolderDropdown) results += "FAIL editor tools all: no list (${screen.overlayObjectForTest()})"
            true
        }
        step("editor tools all pick", 5) { mc ->
            val screen = editorScreen(mc)
            screen.keyPressed(257, 0, 0)
            val want = "find effect ${ClientEditor.id}"
            if (screen.overlayForTest()) results += "FAIL editor tools all: Enter left the list open"
            val box = screen.children().filterIsInstance<EditBox>().firstOrNull { it.value == want }
            if (box == null) results += "FAIL editor tools all: the box doesn't hold '$want'"
            box?.value = ""
            true
        }
        step("editor preview hover", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            if (dev.pigalot.cobbleboosters.client.ClientEditor.preview.isEmpty) results += "FAIL editor preview empty"
            // Back to the form, mouse on the preview icon (the tab row's right end).
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.tab.form").string }
                .onPress()
            val (ix, iy) = screen.previewIcon() ?: (0 to 0).also { results += "FAIL editor preview icon not shown" }
            val scale = mc.window.guiScale
            val x = (ix + 8.0) * scale
            val y = (iy + 8.0) * scale
            GLFW.glfwSetCursorPos(mc.window.window, x, y)
            setField(mc.mouseHandler, "xpos", x)
            setField(mc.mouseHandler, "ypos", y)
            true
        }
        step("editor preview shot", 10) { mc ->
            shot(mc, "13f_editor_preview")
            true
        }
        // Popups: unsaved changes on close, Duplicate's id, the folder dropdown. Escape closes each.
        step("editor unsaved popup", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val name = screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().firstOrNull { it.value == "Kanto Professor" }
            if (name == null) {
                results += "FAIL editor unsaved: no name box"
                return@step true
            }
            name.value = "Kanto Professor X"
            screen.onClose()
            true
        }
        step("editor unsaved shot", 5) { mc ->
            shot(mc, "13i_editor_unsaved")
            val screen = mc.screen
            if (screen !is dev.pigalot.cobbleboosters.client.EditorScreen) {
                results += "FAIL editor unsaved: closed without asking"
                return@step true
            }
            screen.keyPressed(256, 0, 0)
            if (mc.screen !is dev.pigalot.cobbleboosters.client.EditorScreen) results += "FAIL editor unsaved: Escape on the popup closed the editor"
            screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().firstOrNull { it.value == "Kanto Professor X" }?.value =
                "Kanto Professor"
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string == net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.duplicate").string }
                .onPress()
            true
        }
        step("editor duplicate shot", 5) { mc ->
            shot(mc, "13j_editor_duplicate")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(256, 0, 0)
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>()
                .first { it.message.string.startsWith("trainer_card") }
                .onPress()
            true
        }
        step("editor folders shot", 5) { mc ->
            shot(mc, "13k_editor_folders")
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).keyPressed(256, 0, 0)
            true
        }
        // Under 640: the preview icon pins the card over the list.
        step("editor pin preview", 5) { mc ->
            if (!(mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).pinPreviewForTest()) results += "FAIL editor pin: no preview icon"
            true
        }
        step("editor pin preview shot", 5) { mc ->
            shot(mc, "13r_editor_pinned")
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).pinPreviewForTest()
            // Under 400 wide (as on a small window): the entry dropdown in place of the list.
            mc.screen!!.resize(mc, 360, 240)
            true
        }
        step("editor narrow", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val entry = screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>().firstOrNull {
                it.message.string.contains("kanto_professor")
            }
            if (entry == null) results += "FAIL editor narrow: no entry button"
            screen.openEntriesForTest()
            true
        }
        step("editor narrow shot", 5) { mc ->
            shot(mc, "13s_editor_narrow")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(256, 0, 0)
            screen.resize(mc, mc.window.guiScaledWidth, mc.window.guiScaledHeight)
            true
        }
        // Drafts: an edit is kept when another entry opens (no popup) and put back on coming back; the preview follows it.
        step("editor draft edit", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val name = screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().firstOrNull { it.value == "Kanto Professor" }
            if (name == null) {
                results += "FAIL editor draft: no name box"
                return@step true
            }
            name.value = "Kanto Draft Professor"
            screen.openForTest("cbclient:clan_crest")
            if (screen.overlayForTest()) results += "FAIL editor draft: switching entries asked"
            true
        }
        step("editor draft away", 10) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            if (dev.pigalot.cobbleboosters.client.ClientEditor.id != "cbclient:clan_crest") results += "FAIL editor draft: clan_crest didn't open"
            if (!screen.draftedForTest("cbclient:kanto_professor")) results += "FAIL editor draft: kanto_professor's edit not kept"
            screen.openForTest("cbclient:kanto_professor")
            true
        }
        step("editor draft back", 40) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            if (screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().none { it.value == "Kanto Draft Professor" }) {
                results += "FAIL editor draft: the edit wasn't put back"
            }
            screen.pinPreviewForTest()
            true
        }
        step("editor draft preview shot", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val caption = screen.previewCaptionForTest()
            if (caption != net.minecraft.network.chat.Component.translatable("screen.cobbleboosters.editor.preview.draft").string) {
                results += "FAIL editor draft preview: caption '$caption'"
            }
            shot(mc, "13t_editor_draft_preview")
            screen.pinPreviewForTest()
            // A folder change keeps the edit too.
            screen.openElsewhereForTest("set", "cbclient:kanto_starters")
            true
        }
        step("editor draft folder away", 15) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            if (dev.pigalot.cobbleboosters.client.ClientEditor.folder != "set") results += "FAIL editor draft folder: didn't change folder"
            screen.openElsewhereForTest("trainer_card", "cbclient:kanto_professor")
            true
        }
        step("editor draft folder back", 15) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val box = screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().firstOrNull { it.value == "Kanto Draft Professor" }
            if (box == null) results += "FAIL editor draft folder: the edit wasn't kept across a folder change"
            box?.value = "Kanto Professor"
            true
        }
        // Range selection: Shift+Down takes two effect rows; Ctrl+D copies both.
        step("editor range select", 5) { mc ->
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).formSelect("/effects", 0)
            true
        }
        step("editor range extend", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            // The row's effect box has the cursor, as after a click.
            val box = screen.children().filterIsInstance<net.minecraft.client.gui.components.EditBox>().firstOrNull { it.value == "cobbleboosters:experience" }
            if (box == null) results += "FAIL editor range: no effect box in the row"
            screen.focused = box
            screen.keyPressed(264, 0, 1)
            true
        }
        step("editor range shot", 5) { mc ->
            shot(mc, "13w_editor_range")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(68, 0, 2)
            val n = com.google.gson.JsonParser.parseString(screen.editTextForTest()).asJsonObject.getAsJsonArray("effects")?.size() ?: 0
            if (n !=
                4
            ) {
                results +=
                    "FAIL editor range: Ctrl+D on two rows gave $n effects, not 4 (focused ${(screen.focused as? net.minecraft.client.gui.components.EditBox)?.value ?: screen.focused})"
            }
            screen.dropEditForTest()
            true
        }
        // Sub-forms: an effect's set gate opens as a form; a pool's selector as the selector builder, with its species count.
        step("editor gate select", 5) { mc ->
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).formSelect("/effects", 0)
            true
        }
        step("editor gate open", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val more = screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>().firstOrNull { it.message.string == "…" }
            if (more == null) {
                results += "FAIL editor gate: no … button"
                return@step true
            }
            more.onPress()
            val o = screen.overlayObjectForTest()
            if (!dev.pigalot.cobbleboosters.client.editor.ObjectPopup.isOn(o, "@gate")) results += "FAIL editor gate: no gate form ($o)"
            if (dev.pigalot.cobbleboosters.client.editor.ObjectPopup.valueOf(o)?.has("id") != true) results += "FAIL editor gate: no id in the form"
            true
        }
        step("editor gate shot", 5) { mc ->
            shot(mc, "13u_editor_gate_form")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(256, 0, 0)
            if (screen.overlayForTest()) results += "FAIL editor gate: Escape didn't close the form"
            screen.openElsewhereForTest("effect_pool", "cobbleboosters:legendary")
            true
        }
        step("editor selector open", 15) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            val more = screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>().firstOrNull { it.message.string == "…" }
            if (more == null) {
                results += "FAIL editor selector: no … button"
                return@step true
            }
            more.onPress()
            if (!dev.pigalot.cobbleboosters.client.editor.ObjectPopup.isOn(screen.overlayObjectForTest(), "@selector")) {
                results +=
                    "FAIL editor selector: no selector form"
            }
            true
        }
        step("editor selector shot", 40) { mc ->
            val line = dev.pigalot.cobbleboosters.client.ClientEditor.selectorLine
            if (!line.startsWith("Matches")) results += "FAIL editor selector: count line '$line'"
            shot(mc, "13v_editor_selector")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.keyPressed(256, 0, 0)
            screen.openElsewhereForTest("trainer_card", "cbclient:kanto_professor")
            true
        }
        step("editor back to card", 15) { _ -> true }
        // Every folder's form, opened with no edit, must give back the server's JSON (else Save would change the entry).
        step("editor round-trip pick", 5) { mc ->
            roundTrip.clear()
            roundTripAsked = false
            onServer(mc) { _ ->
                for (folder in CardDataManager.FOLDERS) {
                    // The biggest shipped entry not edited in the editor (more fields), small enough to send.
                    val pick = EditorService.ids(folder)
                        .filter { EditorService.datapack(folder, it) != null && EditorLayer.get(folder, it) == null }
                        .map { it to (EditorService.current(folder, it)?.toString()?.length ?: 0) }
                        .filter { it.second < 60_000 }
                        .maxByOrNull { it.second }?.first
                    if (pick == null) results += "form round-trip $folder: no shipped entry" else roundTrip += folder to pick.toString()
                }
            }
            true
        }
        step("editor form round-trip", 5) { mc ->
            val (folder, id) = roundTrip.firstOrNull() ?: return@step true
            val screen = editorScreen(mc)
            if (!roundTripAsked) {
                roundTripAsked = true
                pollTicks = 0
                screen.openElsewhereForTest(folder, id)
                return@step false
            }
            val e = ClientEditor
            val ready = e.folder == folder && e.id == id && e.json.isNotEmpty() && ClientEditorWait.settled(mc)
            if (!ready && ++pollTicks < 100) return@step false
            if (ready) checkRoundTrip(screen, folder, id) else results += "FAIL form round-trip $folder $id: the entry didn't open (${e.messages})"
            pollTicks = 0
            roundTripAsked = false
            roundTrip.removeFirst()
            roundTrip.isEmpty()
        }
        step("editor round-trip done", 5) { mc ->
            editorScreen(mc).openElsewhereForTest("trainer_card", PROF)
            true
        }
        waitStep("editor round-trip back", 5, 200, { mc ->
            ClientEditor.folder == "trainer_card" && ClientEditor.id == PROF && ClientEditorWait.settled(mc)
        }) { mc ->
            val screen = editorScreen(mc)
            if (screen.unsavedForTest()) results += "FAIL editor round-trip: $PROF came back with an unsaved edit"
            flowOriginal = ClientEditor.json
        }

        // Conflict: the entry is saved elsewhere while this screen has an edit. Save is refused; Take theirs drops the edit.
        step("editor conflict: theirs saved", 5) { mc ->
            if (!setNameBox(editorScreen(mc), "Kanto Mine")) results += "FAIL editor conflict: no name box"
            renameOnServer(mc, "Kanto Theirs")
            ClientEditor.send("get", id = PROF)
            true
        }
        waitStep("editor conflict shown", 5, 200, { mc -> nameOf(ClientEditor.json) == "Kanto Theirs" && ClientEditorWait.settled(mc) }) { mc ->
            val screen = editorScreen(mc)
            if (!screen.conflictForTest()) results += "FAIL editor conflict: no conflict after the entry changed under an edit"
            if (nameOf(screen.editTextForTest()) != "Kanto Mine") results += "FAIL editor conflict: the edit was replaced"
            shot(mc, "13x_editor_conflict")
            ClientEditor.messages = emptyList()
            editorButton(screen, "screen.cobbleboosters.editor.save")!!.onPress()
        }
        waitStep("editor conflict save refused", 5, 200, { mc ->
            ClientEditor.lastAction == "save" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            if (e.ok || e.messages.none { "changed by" in it }) results += "FAIL editor conflict: a stale save wasn't refused (${e.messages})"
            if (serverName(mc) != "Kanto Theirs") results += "FAIL editor conflict: the stale save overwrote the server's copy"
            val screen = editorScreen(mc)
            screen.dropEditForTest()
            if (screen.conflictForTest() || screen.unsavedForTest() || nameOf(screen.editTextForTest()) != "Kanto Theirs") {
                results += "FAIL editor conflict: Take theirs left '${nameOf(screen.editTextForTest())}' conflict=${screen.conflictForTest()}"
            }
        }
        // Keep mine: the edit stays and the next Save goes through over their change.
        step("editor conflict: keep mine", 5) { mc ->
            if (!setNameBox(editorScreen(mc), "Kanto Mine")) results += "FAIL editor keep mine: no name box"
            renameOnServer(mc, "Kanto Theirs 2")
            ClientEditor.send("get", id = PROF)
            true
        }
        waitStep("editor conflict keep mine shown", 5, 200, { mc -> nameOf(ClientEditor.json) == "Kanto Theirs 2" && ClientEditorWait.settled(mc) }) { mc ->
            val screen = editorScreen(mc)
            if (!screen.conflictForTest()) results += "FAIL editor keep mine: no conflict"
            screen.keepMineForTest()
            if (screen.conflictForTest() || nameOf(screen.editTextForTest()) != "Kanto Mine") {
                results += "FAIL editor keep mine: '${nameOf(screen.editTextForTest())}' conflict=${screen.conflictForTest()}"
            }
            ClientEditor.messages = emptyList()
            editorButton(screen, "screen.cobbleboosters.editor.save")!!.onPress()
        }
        waitStep("editor conflict mine saved", 5, 200, { mc ->
            ClientEditor.lastAction == "save" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            if (!e.ok || nameOf(e.json) != "Kanto Mine" || serverName(mc) != "Kanto Mine") {
                results += "FAIL editor keep mine save: ok=${e.ok} ${e.messages} server '${serverName(mc)}'"
            }
        }
        // Undo from History: the newest change (the save above) is undone by its row's Undo.
        step("editor undo: history", 5) { mc ->
            val screen = editorScreen(mc)
            editorButton(screen, "screen.cobbleboosters.editor.history")?.onPress() ?: screen.showPanel("HISTORY")
            true
        }
        waitStep("editor undo: click", 5, 200, { mc ->
            val top = ClientEditor.history.firstOrNull()
            top != null && top.id == PROF && top.action == "save" && !top.undone && ClientEditorWait.settled(mc)
        }) { mc ->
            val screen = editorScreen(mc)
            val p = screen.historyUndoPointForTest(0)
            if (p == null) {
                results += "FAIL editor undo: no Undo on the newest History row"
            } else {
                ClientEditor.messages = emptyList()
                screen.mouseClicked(p.first, p.second, 0)
            }
        }
        waitStep("editor undone", 5, 200, { mc ->
            ClientEditor.lastAction == "undo" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            if (!e.ok || nameOf(e.json) != "Kanto Theirs 2" || serverName(mc) != "Kanto Theirs 2") {
                results += "FAIL editor undo: ok=${e.ok} ${e.messages} name '${nameOf(e.json)}' server '${serverName(mc)}'"
            }
            if (e.history.firstOrNull()?.action != "undo") results += "FAIL editor undo: History's newest row is ${e.history.firstOrNull()?.action}"
            editorButton(editorScreen(mc), "screen.cobbleboosters.editor.tab.form")?.onPress()
        }
        // Disable, then Enable (the same button).
        step("editor disable", 5) { mc ->
            ClientEditor.messages = emptyList()
            editorButton(editorScreen(mc), "screen.cobbleboosters.editor.disable")?.onPress() ?: run { results += "FAIL editor disable: no button" }
            true
        }
        waitStep("editor disabled", 5, 200, { mc ->
            ClientEditor.lastAction == "disable" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            val off = e.entries.firstOrNull { it.id == PROF }?.off == true
            val flag = runCatching { JsonParser.parseString(e.json).asJsonObject.get("disabled")?.asBoolean }.getOrNull() == true
            if (!e.ok || !off || !flag) results += "FAIL editor disable: ok=${e.ok} ${e.messages} off=$off disabled=$flag"
            e.messages = emptyList()
            val enable = editorButton(editorScreen(mc), "screen.cobbleboosters.editor.enable")
            if (enable == null) results += "FAIL editor disable: the button didn't turn into Enable" else enable.onPress()
        }
        waitStep("editor enabled", 5, 200, { mc ->
            ClientEditor.lastAction == "enable" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { _ ->
            val e = ClientEditor
            val off = e.entries.firstOrNull { it.id == PROF }?.off == true
            val has = runCatching { JsonParser.parseString(e.json).asJsonObject.has("disabled") }.getOrDefault(true)
            if (!e.ok || off || has) results += "FAIL editor enable: ok=${e.ok} ${e.messages} off=$off disabled key=$has"
        }
        // Duplicate: a taken id is refused in the popup; a new one opens as a new entry that Save creates; Revert removes it.
        step("editor duplicate: id taken", 5) { mc ->
            val screen = editorScreen(mc)
            editorButton(screen, "screen.cobbleboosters.editor.duplicate")!!.onPress()
            if (screen.overlayObjectForTest() !is IdPopup) results += "FAIL editor duplicate: no id popup"
            // The name after the colon is selected: typing replaces it.
            "clan_crest".forEach { screen.charTyped(it, 0) }
            val why = screen.idCheckForTest("cbclient:clan_crest")
            if (why != Component.translatable("screen.cobbleboosters.editor.popup.exists").string) results += "FAIL editor duplicate: taken id check '$why'"
            screen.keyPressed(257, 0, 0)
            if (screen.overlayObjectForTest() !is IdPopup || ClientEditor.id != PROF) {
                results += "FAIL editor duplicate: Enter took a taken id (${ClientEditor.id})"
            }
            screen.keyPressed(256, 0, 0)
            true
        }
        step("editor duplicate: new id", 5) { mc ->
            val screen = editorScreen(mc)
            if (screen.overlayForTest()) results += "FAIL editor duplicate: Escape left the popup open"
            editorButton(screen, "screen.cobbleboosters.editor.duplicate")!!.onPress()
            "kanto_professor_dup".forEach { screen.charTyped(it, 0) }
            screen.keyPressed(257, 0, 0)
            val e = ClientEditor
            if (screen.overlayForTest() || e.id != DUP || e.fingerprint != "none" || !screen.unsavedForTest()) {
                results += "FAIL editor duplicate: id ${e.id} fingerprint ${e.fingerprint} unsaved=${screen.unsavedForTest()}"
            }
            if (nameOf(screen.editTextForTest()) != nameOf(flowOriginal) && nameOf(screen.editTextForTest()) != "Kanto Theirs 2") {
                results += "FAIL editor duplicate: not a copy (${nameOf(screen.editTextForTest())})"
            }
            e.messages = emptyList()
            editorButton(screen, "screen.cobbleboosters.editor.save")!!.onPress()
            true
        }
        waitStep("editor duplicate saved", 5, 200, { mc ->
            ClientEditor.lastAction == "save" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            val entry = e.entries.firstOrNull { it.id == DUP }
            var there = false
            onServer(mc) { _ -> there = EditorService.current("trainer_card", parseId(DUP)) != null }
            if (!e.ok || entry == null || entry.pack || !there) results += "FAIL editor new entry save: ok=${e.ok} ${e.messages} listed=$entry on server=$there"
            // The same id as a new entry again ("none": no entry yet), as a second New would send it: refused.
            e.messages = emptyList()
            e.send("save", id = DUP, body = "none\n" + e.json)
        }
        waitStep("editor duplicate again refused", 5, 200, { mc ->
            ClientEditor.lastAction == "save" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            if (e.ok) results += "FAIL editor new entry: a second new entry with the same id was saved (${e.messages})"
            e.messages = emptyList()
            editorButton(editorScreen(mc), "screen.cobbleboosters.editor.clear")!!.onPress()
        }
        waitStep("editor duplicate removed", 5, 200, { mc ->
            ClientEditor.lastAction == "clear" && ClientEditor.messages.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { mc ->
            val e = ClientEditor
            var there = true
            onServer(mc) { _ -> there = EditorService.current("trainer_card", parseId(DUP)) != null }
            if (!e.ok || e.entries.any { it.id == DUP } || there) results += "FAIL editor revert new entry: ok=${e.ok} ${e.messages} on server=$there"
            editorScreen(mc).openForTest(PROF)
        }
        waitStep("editor back from the copy", 5, 200, { mc ->
            ClientEditor.id == PROF && ClientEditor.json.isNotEmpty() && ClientEditorWait.settled(mc)
        }) { _ -> }
        // The unsaved popup on close: Save (Enter) saves and closes.
        step("editor unsaved: save", 5) { mc ->
            val screen = editorScreen(mc)
            if (!setNameBox(screen, "Kanto Popup")) results += "FAIL editor unsaved save: no name box"
            screen.onClose()
            if (screen.overlayObjectForTest() !is ChoicePopup) results += "FAIL editor unsaved save: no popup (${screen.overlayObjectForTest()})"
            ClientEditor.messages = emptyList()
            screen.keyPressed(257, 0, 0)
            true
        }
        waitStep("editor unsaved: saved and closed", 5, 200, { mc -> mc.screen !is EditorScreen }) { mc ->
            if (serverName(mc) != "Kanto Popup") results += "FAIL editor unsaved save: server has '${serverName(mc)}' (${ClientEditor.messages})"
            if (mc.screen is EditorScreen) mc.setScreen(null)
            mc.player!!.connection.sendCommand("cobbleboosters editor")
        }
        waitStep("editor unsaved: reopened", 5, 200, { mc -> mc.screen is EditorScreen && ClientEditor.entries.isNotEmpty() }) { _ ->
            ClientEditor.send("get", id = PROF)
        }
        waitStep("editor unsaved: entry", 5, 200, { mc -> ClientEditor.id == PROF && ClientEditorWait.settled(mc) }) { _ -> }
        // Discard closes without saving.
        step("editor unsaved: discard", 5) { mc ->
            val screen = editorScreen(mc)
            if (!setNameBox(screen, "Kanto Discard")) results += "FAIL editor unsaved discard: no name box"
            screen.onClose()
            val popup = screen.overlayObjectForTest()
            val discard = popup?.let { field<List<AbstractWidget>>(it, Overlay::class.java, "widgets") }
                ?.filterIsInstance<Button>()
                ?.firstOrNull { it.message.string == Component.translatable("screen.cobbleboosters.editor.popup.discard").string }
            if (discard == null) {
                results += "FAIL editor unsaved discard: no Discard button ($popup)"
            } else {
                screen.mouseClicked(discard.x + 4.0, discard.y + 4.0, 0)
            }
            if (mc.screen is EditorScreen) {
                results += "FAIL editor unsaved discard: the editor stayed open"
                mc.setScreen(null)
            }
            if (serverName(mc) != "Kanto Popup") results += "FAIL editor unsaved discard: the server has '${serverName(mc)}'"
            mc.player!!.connection.sendCommand("cobbleboosters editor")
            true
        }
        waitStep("editor discard: reopened", 5, 200, { mc -> mc.screen is EditorScreen && ClientEditor.entries.isNotEmpty() }) { _ ->
            ClientEditor.send("get", id = PROF)
        }
        waitStep("editor discard: entry", 5, 200, { mc -> ClientEditor.id == PROF && ClientEditorWait.settled(mc) }) { _ -> }
        // The entry as it was before these flows, for the screenshots after.
        step("editor flows: put back", 5) { mc ->
            onServer(mc) { _ ->
                val r = EditorService.save("cbtest", "save", "trainer_card", parseId(PROF), JsonParser.parseString(flowOriginal))
                if (r !is EditorService.Result.Ok) results += "FAIL editor flows: couldn't put $PROF back: $r"
            }
            ClientEditor.send("get", id = PROF)
            true
        }
        waitStep("editor flows: back", 5, 200, { mc -> sameJson(ClientEditor.json, flowOriginal) && ClientEditorWait.settled(mc) }) { _ -> }
        // Other GUI scales: 960×540 (dock: preview, problems, Tools and History beside the form) and 640×360 (preview column).
        step("editor scale 2", 5) { mc ->
            editorScaleBefore = mc.options.guiScale().get()
            mc.options.guiScale().set(2)
            mc.resizeDisplay()
            true
        }
        step("editor scale 2 shot", 5) { mc ->
            shot(mc, "13l_editor_960x540")
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.showPanel("PROBLEMS")
            // The JSON popup behind the set cell's … (row 1's set is an object).
            screen.formSelect("/effects", 0)
            screen.children().filterIsInstance<net.minecraft.client.gui.components.Button>().firstOrNull { it.message.string == "…" }?.onPress()
                ?: run { results += "FAIL editor json popup: no … button" }
            true
        }
        step("editor json popup shot", 5) { mc ->
            shot(mc, "13q_editor_json_popup")
            // Escape cancels it, changing nothing.
            mc.screen?.keyPressed(256, 0, 0)
            true
        }
        step("editor problems shot", 5) { mc ->
            shot(mc, "13p_editor_problems")
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).showPanel("PREVIEW")
            mc.options.guiScale().set(3)
            mc.resizeDisplay()
            true
        }
        step("editor scale 3 shot", 5) { mc ->
            shot(mc, "13m_editor_640x360")
            mc.options.guiScale().set(editorScaleBefore)
            mc.resizeDisplay()
            true
        }
        step("editor set form", 5) { _ ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            e.folder = "set"
            e.send("get", folder = "set", id = "cbclient:kanto_starters")
            true
        }
        step("editor set form open", 5) { mc ->
            dev.pigalot.cobbleboosters.client.ClientEditor.id == "cbclient:kanto_starters" && ClientEditorWait.settled(mc)
        }
        step("editor set form shot", 5) { mc ->
            shot(mc, "13h_editor_set_form")
            (mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen).formPage("slots")
            true
        }
        step("editor set slots shot", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            screen.formSelect("/slots", 2)
            true
        }
        step("editor set slots shown", 5) { mc ->
            val screen = mc.screen as dev.pigalot.cobbleboosters.client.EditorScreen
            shot(mc, "13n_editor_set_slots")
            screen.formPage(null)
            dev.pigalot.cobbleboosters.client.ClientEditor.folder = "trainer_card"
            true
        }
        step("editor revert", 5) { _ ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            e.messages = emptyList()
            e.send("clear", folder = "trainer_card", id = "cbclient:kanto_professor")
            true
        }
        step("editor reverted", 5) { mc ->
            val e = dev.pigalot.cobbleboosters.client.ClientEditor
            if (e.messages.isEmpty() || !ClientEditorWait.settled(mc)) return@step false
            if (!e.ok || e.edited) results += "FAIL editor revert: ${e.messages} edited=${e.edited}"
            mc.setScreen(null)
            true
        }

        // Card art in the world: held in hand and in an item frame.
        step("hold mewtwo card + item frame", 5) { mc ->
            mc.player!!.inventory.selected = 2
            onServer(mc) { player ->
                player.inventory.selected = 2
                player.connection.teleport(player.x, player.y, player.z, 0f, 10f)
                val level = player.serverLevel()
                val front = player.blockPosition().south(3).above()
                level.setBlockAndUpdate(front, Blocks.STONE.defaultBlockState())
                val frame = ItemFrame(level, front.north(), Direction.NORTH)
                frame.setItem(card("charizard", "illustration_rare"))
                level.addFreshEntity(frame)
            }
            mc.toasts.clear()
            mc.gui.chat.clearMessages(false)
            true
        }
        step("hand and frame", 40) { mc ->
            shot(mc, "07_hand_and_frame")
            true
        }

        // Override textures shipped only by the test harness: squirtle has art-window art, eevee a full-card image.
        step("override cards", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.setItem(3, card("squirtle", "uncommon"))
                player.inventory.setItem(5, card("eevee", "double_rare"))
            }
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        step("hover squirtle override", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 3)
            true
        }
        step("shot squirtle override", 5) { mc ->
            shot(mc, "08_override_art_squirtle")
            true
        }
        step("hover eevee full override", 5) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 5)
            true
        }
        step("shot eevee full override", 5) { mc ->
            shot(mc, "09_override_full_eevee")
            true
        }
        step("close", 5) { mc ->
            mc.setScreen(null)
            true
        }

        // Boosters: packs in the inventory (type_water has a test-only replacement image), then open one.
        step("give boosters", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.clearContent()
                listOf("type_fire", "type_water", "legendary", "generation_1", "standard").forEachIndexed { i, b ->
                    player.inventory.setItem(i, BoosterPackItem.stack(dev.pigalot.cobbleboosters.data.parseId(b), 3))
                }
                player.inventory.selected = 0
            }
            mc.player!!.inventory.selected = 0
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        step("hover fire booster", 20) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36)
            true
        }
        step("shot boosters", 5) { mc ->
            shot(mc, "10_boosters_inventory")
            true
        }
        step("close inventory 2", 5) { mc ->
            mc.setScreen(null)
            true
        }
        step("boosters in hand", 20) { mc ->
            mc.toasts.clear()
            shot(mc, "11_booster_in_hand")
            true
        }
        step("open fire booster", 5) { mc ->
            onServer(mc) { player -> ModItems.BOOSTER_PACK.use(player.serverLevel(), player, InteractionHand.MAIN_HAND) }
            true
        }
        step("wait for reveal screen", 0) { mc -> mc.screen is BoosterRevealScreen }
        step("reveal half way", 18) { mc ->
            shot(mc, "12_reveal_flipping")
            true
        }
        step("reveal done", 40) { mc ->
            shot(mc, "13_reveal_done")
            true
        }
        step("open standard booster", 5) { mc ->
            mc.setScreen(null)
            onServer(mc) { player ->
                player.inventory.selected = 4
                ModItems.BOOSTER_PACK.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            true
        }
        step("wait for reveal screen 2", 0) { mc -> mc.screen is BoosterRevealScreen }
        step("standard reveal done", 100) { mc ->
            shot(mc, "14_reveal_standard")
            true
        }
        step("close reveal", 5) { mc ->
            mc.setScreen(null)
            true
        }

        // Trainer cards: binder with the trainer column, trainer card preview, trainer booster reveal.
        step("trainer setup", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.clearContent()
                val ids = listOf("field_researcher", "card_collector", "star_gazer", "sweet_scent")
                val trainers = ids.map { TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId(it))!! }
                val book = binderStack("gold", listOf(card("pikachu", "common"), card("charizard", "rare"), card("snorlax", "uncommon")), trainers.take(3))
                player.inventory.setItem(0, book)
                player.inventory.setItem(1, trainers[3])
                player.inventory.setItem(2, BoosterPackItem.stack(dev.pigalot.cobbleboosters.data.parseId("trainer")))
                player.inventory.selected = 0
                ModItems.BINDER.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            mc.player!!.inventory.selected = 0
            true
        }
        step("wait for trainer binder", 0) { mc -> mc.screen is AbstractContainerScreen<*> }
        step("binder with trainer column", 20) { mc ->
            shot(mc, "15_binder_trainer_column")
            true
        }
        step("hover trainer in binder", 5) { mc ->
            hover(
                mc,
                mc.screen as AbstractContainerScreen<*>,
                BinderMenu.MENU_TRAINER + 1
            )
            true
        }
        step("trainer card preview", 10) { mc ->
            shot(mc, "16_trainer_card_preview")
            true
        }
        step("close trainer binder", 5) { mc ->
            mc.player!!.closeContainer()
            true
        }
        // Trainer cards about a player: their skin as a figure, or just their head (looked up like a player head).
        step("player cards", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.setItem(3, TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("cbclient:player_body"))!!)
                player.inventory.setItem(4, TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("cbclient:player_head"))!!)
            }
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        // Skins come from Mojang's servers: give them time.
        step("hover player figure card", 300) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 3)
            true
        }
        step("shot player figure card", 20) { mc ->
            shot(mc, "16b_player_figure_card")
            true
        }
        step("hover player head card", 5) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 4)
            true
        }
        step("shot player head card", 20) { mc ->
            shot(mc, "16c_player_head_card")
            mc.setScreen(null)
            true
        }
        // Team badges: a shipped one (icon art, flavour text) and a clan one with a logo from a resource pack.
        step("team badges", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.setItem(3, TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("scholar_badge"))!!)
                player.inventory.setItem(4, TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("cbclient:clan_crest"))!!)
            }
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        step("hover shipped badge", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 3)
            true
        }
        step("shot shipped badge", 20) { mc ->
            shot(mc, "16d_team_badge")
            true
        }
        step("hover clan badge", 5) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + 4)
            true
        }
        step("shot clan badge", 20) { mc ->
            shot(mc, "16e_clan_badge_logo")
            mc.setScreen(null)
            true
        }
        step("open trainer booster", 10) { mc ->
            onServer(mc) { player ->
                player.inventory.selected = 2
                ModItems.BOOSTER_PACK.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            true
        }
        step("wait for trainer reveal", 0) { mc -> mc.screen is BoosterRevealScreen }
        step("trainer reveal", 50) { mc ->
            shot(mc, "17_trainer_booster_reveal")
            true
        }
        step("close trainer reveal", 5) { mc ->
            mc.setScreen(null)
            true
        }

        // Item cards: binder party column, item card preview, cosmetics on sent-out Pokémon.
        step("item card setup", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.clearContent()
                val kind = CustomCardKind.ITEM
                fun item(id: String) = TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId(id), kind)!!
                val book = binderStack("netherite", emptyList(), emptyList(), listOf("snowfall_charm", "spotlight", "strength_band", "snack_pouch").map(::item))
                // Wear a copy (effects) and hold one (to open the screen).
                AccessoriesCapability.get(player)!!.containers[ActiveCardEffects.SLOT]!!.accessories.setItem(0, book.copy())
                player.inventory.setItem(0, book)
                player.inventory.setItem(1, item("last_stand"))
                player.inventory.selected = 0
                val party = Cobblemon.storage.getParty(player)
                party.clearParty()
                party.set(0, PokemonProperties.parse("eevee level=20").create())
                party.set(1, PokemonProperties.parse("pikachu level=20").create())
                ModItems.BINDER.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            mc.player!!.inventory.selected = 0
            true
        }
        step("wait for item binder", 0) { mc -> mc.screen is AbstractContainerScreen<*> }
        step("binder party column", 20) { mc ->
            shot(mc, "18_binder_party_column")
            true
        }
        step("hover item card", 5) { mc ->
            val screen = mc.screen as AbstractContainerScreen<*>
            hover(mc, screen, BinderMenu.MENU_ITEMS + 3)
            true
        }
        step("item card preview", 10) { mc ->
            shot(mc, "19_item_card_preview")
            true
        }
        step("close item binder", 5) { mc ->
            mc.player!!.closeContainer()
            true
        }
        step("send out party", 5) { mc ->
            onServer(mc) { player ->
                val party = Cobblemon.storage.getParty(player)
                val level = player.serverLevel()
                party.get(0)?.sendOut(level, player.position().add(-1.5, 0.0, 3.0), null)
                party.get(1)?.sendOut(level, player.position().add(1.5, 0.0, 3.0), null)
                player.connection.teleport(player.x, player.y, player.z, 0f, 20f)
            }
            mc.toasts.clear()
            true
        }
        step("cosmetics in world", 80) { mc ->
            shot(mc, "20_item_card_cosmetics")
            true
        }

        // Economy: finishes in the inventory, the Workbench tabs, the Workshop and the Card Cabinet.
        step("economy setup", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.clearContent()
                fun finished(species: String, rarity: String, status: CardStatus): ItemStack {
                    val c = card(species, rarity)
                    val data = c.get(ModComponents.CARD)!!
                    val withFoil = if (status.isFoil) {
                        CardFinishes.withFoil(
                            data,
                            status,
                            dev.pigalot.cobbleboosters.data.parseId(status.foil),
                            kotlin.random.Random(3),
                        )
                    } else {
                        status
                    }
                    c.set(ModComponents.CARD_STATUS, withFoil)
                    return c
                }
                player.inventory.setItem(
                    0,
                    finished("charizard", "illustration_rare", CardStatus(foil = "cobbleboosters:holo"))
                )
                player.inventory.setItem(1, finished("pikachu", "common", CardStatus(foil = "cobbleboosters:reverse_holo")))
                player.inventory.setItem(2, finished("gengar", "double_rare", CardStatus(foil = "cobbleboosters:cosmos")))
                player.inventory.setItem(
                    3,
                    finished("mewtwo", "ultra_rare", CardStatus(foil = "cobbleboosters:etched", grade = 9))
                )
                player.inventory.setItem(
                    4,
                    finished("rayquaza", "hyper_rare", CardStatus(foil = "cobbleboosters:gold", grade = 10, locked = true))
                )
                player.inventory.setItem(5, finished("vulpix", "rare", CardStatus(shiny = true)))
                val meta = CustomCardKind.META
                player.inventory.setItem(
                    6,
                    TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("rare_candy_card"), meta)!!
                )
                player.inventory.setItem(
                    7,
                    TrainerCardItem.create(dev.pigalot.cobbleboosters.data.parseId("holo_coat"), meta)!!
                )
                player.inventory.setItem(8, BinderAddonItem.stack(dev.pigalot.cobbleboosters.data.parseId("card_press")))
                player.inventory.setItem(9, ItemStack(ModItems.CARD_DUST, 24))
                player.inventory.setItem(10, ItemStack(ModBlocks.WORKBENCH_ITEM))
                player.inventory.setItem(11, ItemStack(ModBlocks.CABINET_ITEM))
                for (i in 0 until 6) player.inventory.setItem(18 + i, card(listOf("bulbasaur", "oddish", "zubat")[i % 3], "common"))
                EconomyService.wallet(player).dust = 2450
                EconomyService.wallet(player).pity = 7
                // The two blocks, in front of the player.
                val pos = player.blockPosition().relative(player.direction, 2)
                player.serverLevel().setBlockAndUpdate(
                    pos,
                    ModBlocks.WORKBENCH.defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, player.direction.opposite)
                )
                player.serverLevel().setBlockAndUpdate(
                    pos.relative(player.direction.clockWise),
                    ModBlocks.CABINET.defaultBlockState()
                        .setValue(HorizontalDirectionalBlock.FACING, player.direction.opposite)
                )
                player.connection.teleport(player.x, player.y, player.z, player.yRot, 25f)
            }
            mc.player!!.inventory.selected = 0
            true
        }
        step("blocks in world", 30) { mc ->
            mc.toasts.clear()
            shot(mc, "21_workbench_cabinet_blocks")
            true
        }
        step("open inventory finishes", 5) { mc ->
            mc.setScreen(InventoryScreen(mc.player!!))
            true
        }
        for ((i, name) in listOf(0 to "holo", 1 to "reverse", 2 to "cosmos", 3 to "etched_graded", 4 to "gold_locked", 5 to "shiny", 6 to "meta")) {
            step("hover $name", 10) { mc ->
                hover(mc, mc.screen as AbstractContainerScreen<*>, 36 + i)
                true
            }
            step("shot $name", 5) { mc ->
                shot(mc, "22_finish_$name")
                true
            }
        }
        step("close finishes", 5) { mc ->
            mc.setScreen(null)
            true
        }

        fun workbenchMenu(player: ServerPlayer) = player.containerMenu as WorkbenchMenu
        step("open workbench", 5) { mc ->
            onServer(mc) { player ->
                Workbenches.open(
                    player,
                    WorkbenchOpenData(WorkbenchOpenData.ALL, -1, true),
                    Component.translatable("block.cobbleboosters.card_workbench"),
                    { true },
                )
            }
            true
        }
        step("wait for workbench", 0) { mc -> mc.screen is WorkbenchScreen }
        step("fill dust grid", 5) { mc ->
            onServer(mc) { player ->
                val m = workbenchMenu(player)
                for (i in 0 until 4) m.put(i, player.inventory.removeItem(18 + i, 1))
                m.put(4, player.inventory.removeItem(9, 8))
                m.broadcastChanges()
            }
            true
        }
        step("workbench dust", 10) { mc ->
            shot(mc, "23_workbench_dust")
            true
        }
        step("do dust", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_DUST)
            true
        }
        step("workbench dusted", 10) { mc ->
            shot(mc, "24_workbench_dusted")
            true
        }
        step("craft tab", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_TAB + 1)
            true
        }
        step("craft random", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_CRAFT_RANDOM)
            true
        }
        step("workbench craft", 10) { mc ->
            shot(mc, "25_workbench_craft")
            true
        }
        step("merge tab", 5) { mc ->
            onServer(mc) { player ->
                val m = workbenchMenu(player)
                val out = m.item(WorkbenchMenu.OUTPUT)
                if (!out.isEmpty) {
                    player.inventory.add(out.copy())
                    m.put(WorkbenchMenu.OUTPUT, ItemStack.EMPTY)
                }
                m.put(0, card("bulbasaur", "common"))
                m.put(1, card("bulbasaur", "common"))
                m.broadcastChanges()
            }
            menuButton(mc, WorkbenchMenu.BUTTON_TAB + 2)
            true
        }
        step("workbench merge ready", 10) { mc ->
            shot(mc, "26_workbench_merge")
            true
        }
        step("do merge", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_MERGE)
            true
        }
        step("workbench merged", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, WorkbenchMenu.OUTPUT)
            shot(mc, "27_workbench_merged")
            true
        }
        step("grade tab", 5) { mc ->
            onServer(mc) { player ->
                val m = workbenchMenu(player)
                m.put(WorkbenchMenu.TARGET, card("snorlax", "double_rare").also { it.remove(ModComponents.CARD_STATUS) })
                m.broadcastChanges()
            }
            menuButton(mc, WorkbenchMenu.BUTTON_TAB + 4)
            true
        }
        step("do grade", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_GRADE)
            true
        }
        step("workbench graded", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, WorkbenchMenu.TARGET)
            shot(mc, "28_workbench_grade")
            true
        }
        step("apply tab", 5) { mc ->
            onServer(mc) { player ->
                val m = workbenchMenu(player)
                m.put(WorkbenchMenu.TOOL, player.inventory.removeItem(7, 1))
                m.broadcastChanges()
            }
            menuButton(mc, WorkbenchMenu.BUTTON_TAB + 5)
            true
        }
        step("workbench apply ready", 10) { mc ->
            shot(mc, "29_workbench_apply")
            true
        }
        step("do apply", 5) { mc ->
            menuButton(mc, WorkbenchMenu.BUTTON_APPLY)
            true
        }
        step("workbench applied", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, WorkbenchMenu.TARGET)
            shot(mc, "30_workbench_applied_holo")
            true
        }
        step("close workbench", 5) { mc ->
            mc.player!!.closeContainer()
            true
        }

        step("open cabinet", 5) { mc ->
            onServer(mc) { player ->
                Workbenches.openCabinet(
                    player,
                    Component.translatable("block.cobbleboosters.card_cabinet"),
                ) { true }
            }
            true
        }
        step("wait for cabinet", 0) { mc -> mc.screen is BinderScreen }
        step("cabinet", 15) { mc ->
            shot(mc, "31_card_cabinet")
            true
        }
        step("close cabinet", 5) { mc ->
            mc.player!!.closeContainer()
            true
        }

        step("workshop binder", 5) { mc ->
            onServer(mc) { player ->
                player.inventory.clearContent()
                val book = binderStack("gold", listOf(card("pikachu", "rare")))
                book.set(ModComponents.BINDER_ADDONS, listOf("collection_link", "dust_pocket", "loupe").map { dev.pigalot.cobbleboosters.data.parseId(it) })
                player.inventory.setItem(0, book)
                player.inventory.selected = 0
                ModItems.BINDER.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            mc.player!!.inventory.selected = 0
            true
        }
        step("wait for workshop binder", 0) { mc -> mc.screen is BinderScreen }
        step("binder with workshop", 10) { mc ->
            shot(mc, "32_binder_workshop_button")
            true
        }
        step("open workshop", 5) { mc ->
            menuButton(mc, BinderMenu.BUTTON_WORKSHOP)
            true
        }
        step("wait for workshop", 0) { mc -> mc.screen is WorkbenchScreen }
        step("workshop", 10) { mc ->
            shot(mc, "33_binder_workshop")
            true
        }
        step("close workshop", 5) { mc ->
            mc.player!!.closeContainer()
            true
        }

        // Perks: cards carrying Fire Rate Up and Mentor, in a held binder; the tooltip and the Equipped list.
        step("give perk binder", 5) { mc ->
            fun perkCard(species: String, rarity: String, vararg effects: Pair<String, Double>) = ItemStack(ModItems.POKEMON_CARD).also {
                // Values come from data, as they would on a card loaded from disk.
                val data = CardData(
                    ResourceLocation.parse("cobblemon:$species"),
                    dev.pigalot.cobbleboosters.data.parseId(rarity),
                    effects.map { (id, v) -> CardEffect(dev.pigalot.cobbleboosters.data.parseId(id), v) },
                )
                it.set(ModComponents.CARD, CardValues.card(data))
            }
            onServer(mc) { player ->
                val cards = listOf(
                    perkCard("vulpix", "rare", "fire_rate_up" to 2.0, "catch_rate" to 0.0),
                    perkCard("charmander", "uncommon", "fire_rate_up" to 1.0),
                    perkCard("growlithe", "ultra_rare", "mentor" to 3.0, "card_drop_chance" to 0.0, "movement_speed" to 0.0),
                )
                player.inventory.setItem(0, binderStack("netherite", cards))
                player.inventory.selected = 0
                ModItems.BINDER.use(player.serverLevel(), player, InteractionHand.MAIN_HAND)
            }
            mc.player!!.inventory.selected = 0
            true
        }
        step("wait for perk binder", 0) { mc -> mc.screen is BinderScreen }
        step("hover perk card", 10) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 0)
            true
        }
        step("perk card tooltip", 5) { mc ->
            shot(mc, "34_perk_card_tooltip")
            true
        }
        step("hover mentor card", 5) { mc ->
            hover(mc, mc.screen as AbstractContainerScreen<*>, 2)
            true
        }
        step("mentor card tooltip", 5) { mc ->
            shot(mc, "35_perk_mentor_tooltip")
            mc.player!!.closeContainer()
            true
        }

        // Card Display cost: frame rate with nothing, 100 cards in item frames (what players use now) and 100 Card
        // Displays, on the same floor grid in front of the player. Uncapped frame rate, no HUD, vsync off.
        step("perf setup", 5) { mc ->
            mc.setScreen(null)
            mc.options.framerateLimit().set(260)
            mc.options.enableVsync().set(false)
            mc.options.hideGui = true
            onServer(mc) { player ->
                val level = player.serverLevel()
                val base = player.blockPosition()
                for (x in -7..7) {
                    for (z in -14..1) {
                        level.setBlock(base.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3)
                        for (y in 0..3) level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3)
                    }
                }
                player.teleportTo(level, base.x + 0.5, base.y.toDouble(), base.z + 0.5, 180f, 35f)
                perfBase = base
            }
            true
        }
        perfMeasure("nothing")
        step("place item frames", 5) { mc ->
            onServer(mc) { player ->
                val level = player.serverLevel()
                perfGrid().forEachIndexed { i, pos ->
                    val frame = ItemFrame(level, pos, Direction.UP)
                    frame.setItem(card(PERF_SPECIES[i % PERF_SPECIES.size], "rare"), false)
                    level.addFreshEntity(frame)
                }
            }
            true
        }
        perfMeasure("100 item frames")
        step("place card displays", 5) { mc ->
            onServer(mc) { player ->
                val level = player.serverLevel()
                level.getEntitiesOfClass(ItemFrame::class.java, player.boundingBox.inflate(20.0)).forEach { it.discard() }
                perfGrid().forEachIndexed { i, pos ->
                    level.setBlock(pos, ModBlocks.DISPLAY.defaultBlockState(), 3)
                    (
                        level.getBlockEntity(
                            pos
                        ) as CardDisplayBlockEntity
                        ).put(card(PERF_SPECIES[i % PERF_SPECIES.size], "rare"))
                }
            }
            true
        }
        perfMeasure("100 card displays")
        step("shot card displays", 5) { mc ->
            shot(mc, "40_card_displays")
            true
        }
        // More distinct cards on screen than the baked-face atlas holds (276): faces on screen aren't replaced, the
        // rest are drawn live; it must not thrash (baking and evicting without end).
        step("place many distinct displays", 5) { mc ->
            onServer(mc) { player ->
                val level = player.serverLevel()
                val species = listOf("pikachu", "charizard", "bulbasaur", "squirtle", "eevee", "gengar", "lucario", "snorlax", "mew", "dragonite")
                // The 100 displays go first (taken out, then removed).
                for (pos in perfGrid()) {
                    (level.getBlockEntity(pos) as? dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity)?.take()
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3)
                }
                // A wider floor, cleared above, for a 25 x 10 grid.
                for (x in -14..14) {
                    for (z in -14..6) {
                        level.setBlock(perfBase.offset(x, -1, z), net.minecraft.world.level.block.Blocks.SMOOTH_STONE.defaultBlockState(), 3)
                        for (y in 0..8) level.setBlock(perfBase.offset(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3)
                    }
                }
                for (i in 0 until PERF_MANY) {
                    val pos = perfBase.offset(i % 25 - 12, 0, -2 - i / 25)
                    level.setBlock(pos, dev.pigalot.cobbleboosters.registry.ModBlocks.DISPLAY.defaultBlockState(), 3)
                    // Distinct for sure: each card's luck value is its index.
                    val distinct = card(species[i % species.size], "rare").also { c ->
                        c.set(
                            dev.pigalot.cobbleboosters.registry.ModComponents.CARD,
                            c.get(dev.pigalot.cobbleboosters.registry.ModComponents.CARD)!!.copy(
                                effects = listOf(dev.pigalot.cobbleboosters.card.CardEffect(dev.pigalot.cobbleboosters.data.parseId("luck"), 0.001 * (i + 1))),
                            ),
                        )
                    }
                    (level.getBlockEntity(pos) as dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity).put(distinct)
                }
                // Hovering above and behind the grid, looking down at all of it.
                player.abilities.mayfly = true
                player.abilities.flying = true
                player.onUpdateAbilities()
                player.teleportTo(level, perfBase.x + 0.5, perfBase.y + 7.0, perfBase.z + 5.5, 180f, 38f)
            }
            true
        }
        perfMeasure("$PERF_MANY distinct card displays")
        // The atlas full of faces on screen (held to 40 here): the rest are drawn live and baking settles, rather
        // than evicting faces still on screen and baking them again without end.
        step("limit the atlas", 0) { _ ->
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.faceLimitForTest = 40
            dev.pigalot.cobbleboosters.client.card.CardFaceBaker.clear()
            true
        }
        perfMeasure("$PERF_MANY cards, atlas held to 40")
        step("check no thrash", 0) { _ ->
            val baker = dev.pigalot.cobbleboosters.client.card.CardFaceBaker
            if (baker.noSlot == 0) results += "FAIL a full atlas never ran out of slots"
            if (baker.baked > 40) results += "FAIL baked faces thrash: ${baker.baked} bakes in 5 s with the atlas full"
            baker.faceLimitForTest = null
            true
        }
        step("shot many displays", 5) { mc ->
            shot(mc, "41_card_displays_250")
            true
        }
        // The same scene with the cards taken out: what the cards themselves cost.
        step("empty the displays", 5) { mc ->
            onServer(mc) { player ->
                val level = player.serverLevel()
                for (i in 0 until PERF_MANY) {
                    (
                        level.getBlockEntity(
                            perfBase.offset(i % 25 - 12, 0, -2 - i / 25)
                        ) as? dev.pigalot.cobbleboosters.display.CardDisplayBlockEntity
                        )?.take()
                }
            }
            true
        }
        perfMeasure("$PERF_MANY empty displays")
        step("perf done", 5) { mc ->
            mc.options.hideGui = false
            true
        }

        step("write results and quit", 20) { mc ->
            File(mc.gameDirectory, "cbtest_results.txt").writeText(results.joinToString("\n") + "\n")
            mc.stop()
            true
        }
    }
}

/** Waits a few ticks after the editor's last reply, so the screen has taken it. */
private var editorScaleBefore = 0

private object ClientEditorWait {
    private var rev = -1
    private var ticks = 0

    fun settled(mc: net.minecraft.client.Minecraft): Boolean {
        val r = dev.pigalot.cobbleboosters.client.ClientEditor.revision
        if (r != rev) {
            rev = r
            ticks = 0
        }
        return ++ticks > 3 && mc.screen != null
    }
}
