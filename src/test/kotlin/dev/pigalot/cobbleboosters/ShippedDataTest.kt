package dev.pigalot.cobbleboosters

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyData
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Lint for the files the mod ships in `src/main/resources`: every JSON file parses, the card and economy data load
 * with no errors through the same parsers the game uses, and every texture our models point at exists.
 *
 * Effect checks that need the game's registries (attributes, potion effects, particles) run in the game test
 * `dataLoads` instead, which fails on any load error.
 */
class ShippedDataTest {
    private val resources = File("src/main/resources")
    private val dataRoot = File(resources, "data/cobbleboosters/cobbleboosters")

    private fun read(dir: String): Map<ResourceLocation, JsonElement> =
        File(dataRoot, dir).walkTopDown().filter { it.isFile && it.extension == "json" }.associate { f ->
            val path = f.relativeTo(File(dataRoot, dir)).invariantSeparatorsPath.removeSuffix(".json")
            ResourceLocation.fromNamespaceAndPath("cobbleboosters", path) to JsonParser.parseString(f.readText())
        }

    @Test
    fun `every json file parses`() {
        val bad = resources.walkTopDown().filter { it.isFile && it.extension == "json" }.mapNotNull { f ->
            runCatching { JsonParser.parseString(f.readText()) }.exceptionOrNull()?.let { "${f.relativeTo(resources)}: ${it.message}" }
        }.toList()
        assertTrue(bad.isEmpty(), bad.joinToString("\n"))
    }

    @Test
    fun `without the pack's mods, their effects are left out quietly`() {
        val errors = mutableListOf<String>()
        val set = CardDataSet.build(
            rarityJson = read("rarity"),
            effectJson = read("effect"),
            poolJson = read("effect_pool"),
            ruleJson = read("species_rule"),
            errors = errors,
            perkJson = read("perk"),
            boosterJson = read("booster"),
            generatorJson = read("booster_generator"),
            eggGroups = listOf("monster", "field", "water1"),
            boosterSourceJson = read("booster_source"),
            modLoaded = { false },
        )
        assertEquals(emptyList<String>(), errors)
        val needsMods = read("effect").filterValues { it.asJsonObject.has("requires") }.keys
        assertTrue(needsMods.isNotEmpty())
        assertTrue(needsMods.none { it in set.effects }, "pack effects loaded without their mods")
        assertTrue(set.pools.flatMap { it.entries }.none { it.effect in needsMods }, "pools still use pack effects")
        val sourcesNeedingMods = read("booster_source").filterValues { it.asJsonObject.has("requires") }.keys
        assertEquals(needsMods.size + sourcesNeedingMods.size, set.skipped.size)
    }

    @Test
    fun `card and economy data load without errors`() {
        val errors = mutableListOf<String>()
        val set = CardDataSet.build(
            rarityJson = read("rarity"),
            effectJson = read("effect"),
            poolJson = read("effect_pool"),
            ruleJson = read("species_rule"),
            errors = errors,
            boosterJson = read("booster"),
            generatorJson = read("booster_generator"),
            eggGroups = listOf("monster", "field", "water1"),
            cardDropJson = read("card_drop"),
            trainerJson = read("trainer_card"),
            itemCardJson = read("item_card"),
            perkJson = read("perk"),
            boosterSourceJson = read("booster_source"),
            traderOfferJson = read("trader_offer"),
        )
        assertEquals(read("perk").size, set.perks.size)
        assertEquals(read("booster_source").size, set.boosterSources.size)
        assertEquals(read("trader_offer").size, set.traderOffers.size)
        assertTrue(read("booster").keys.all { it in set.boosters }, "a shipped booster didn't load")
        val economy = EconomyData.build(
            settings = read("economy")[parseId("default")],
            foilJson = read("foil"),
            metaJson = read("meta_card"),
            addonJson = read("binder_addon"),
            rarities = set.raritiesById.keys,
            errors = errors,
        )
        val checked = set.checkMetaSlots(economy.metaCards.keys, errors)
        assertEquals(emptyList<String>(), errors)
        assertEquals(set.boosters.keys, checked.boosters.keys)
        assertEquals(read("foil").size, economy.foils.size)
        assertEquals(read("meta_card").size, economy.metaCards.size)
        assertEquals(read("binder_addon").size, economy.addons.size)
    }

    @Test
    fun `model textures exist`() {
        val assets = File(resources, "assets/cobbleboosters")
        val missing = File(assets, "models").walkTopDown().filter { it.isFile && it.extension == "json" }.flatMap { f ->
            val textures = JsonParser.parseString(f.readText()).asJsonObject.getAsJsonObject("textures") ?: return@flatMap emptySequence()
            textures.entrySet().asSequence().map { it.value.asString }
                .filter { it.startsWith("cobbleboosters:") }
                .filter { !File(assets, "textures/${it.removePrefix("cobbleboosters:")}.png").exists() }
                .map { "${f.name} -> $it" }
        }.toList()
        assertTrue(missing.isEmpty(), missing.joinToString("\n"))
    }
}
