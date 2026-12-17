package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.booster.pokemonCards
import dev.pigalot.cobbleboosters.booster.trainerCards
import dev.pigalot.cobbleboosters.card.TrainerCardData
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class BoosterTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val rarities = mapOf(
        parseId("common") to json("""{"order":0,"weight":100}"""),
        parseId("uncommon") to json("""{"order":1,"weight":50}"""),
        parseId("rare") to json("""{"order":2,"weight":10}"""),
        parseId("hyper") to json("""{"order":3,"weight":1}"""),
    )

    private fun species(name: String, dex: Int, types: Set<String>, labels: Set<String> = setOf("gen1")) =
        SpeciesEntry(ResourceLocation.parse("cobblemon:$name"), dex, SpeciesInfo("cobblemon:$name", types, labels, emptySet()))

    private val all = listOf(
        species("charmander", 4, setOf("fire")),
        species("vulpix", 37, setOf("fire")),
        species("growlithe", 58, setOf("fire")),
        species("squirtle", 7, setOf("water")),
        species("chikorita", 152, setOf("grass"), setOf("gen2")),
        species("mewtwo", 150, setOf("psychic"), setOf("gen1", "legendary")),
    )

    private fun data(
        boosters: Map<ResourceLocation, String> = emptyMap(),
        generators: Map<ResourceLocation, String> = emptyMap(),
        errors: MutableList<String> = mutableListOf(),
        trainers: Map<ResourceLocation, String> = emptyMap(),
        itemCards: Map<ResourceLocation, String> = emptyMap(),
        modLoaded: (String) -> Boolean = { true },
    ) =
        CardDataSet.build(
            rarityJson = rarities,
            effectJson = mapOf(
                parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent"}"""),
                parseId("catch") to json("""{"type":"cobbleboosters:catch_rate","format":"percent"}"""),
            ),
            poolJson = emptyMap(),
            ruleJson = mapOf(parseId("legendary") to json("""{"selector":{"label":"legendary"},"min_rarity":"rare"}""")),
            errors = errors,
            boosterJson = boosters.mapValues { json(it.value) },
            generatorJson = generators.mapValues { json(it.value) },
            eggGroups = listOf("monster", "dragon"),
            trainerJson = trainers.mapValues { json(it.value) },
            itemCardJson = itemCards.mapValues { json(it.value) },
            modLoaded = modLoaded,
        )

    private val trainerJson = mapOf(
        parseId("researcher") to
            """{"name":"Field Researcher","category":"Supporter","rarity":"uncommon","effects":[{"effect":"exp","value":[0.1,0.2]}],"weight":10}""",
        parseId("crafter") to """{"name":"Ball Crafter","rarity":"rare","effects":[{"effect":"catch","value":0.1}],"weight":5}""",
    )

    @Test
    fun `type generator makes one booster per type`() {
        val set = data(generators = mapOf(parseId("type") to """{"for_each":"type","id_format":"type_%s"}"""))
        assertEquals(18, set.boosters.size)
        val fire = set.boosters.getValue(parseId("type_fire"))
        assertEquals("Fire Booster", fire.name)
        assertEquals(0xEE8130, fire.color)
        val pool = BoosterOpener(set).pool(fire, all).map { it.id.path }.toSet()
        assertEquals(setOf("charmander", "vulpix", "growlithe"), pool)
    }

    @Test
    fun `generation generator selects by gen label and combines with template species`() {
        val set = data(
            generators = mapOf(
                parseId("gen") to """{"for_each":"generation","values":["1","2"],"template":{"species":{"not":{"label":"legendary"}}}}""",
            ),
        )
        assertEquals(setOf("gen_1", "gen_2"), set.boosters.keys.map { it.path }.toSet())
        val gen1 = BoosterOpener(set).pool(set.boosters.getValue(parseId("gen_1")), all).map { it.id.path }.toSet()
        assertEquals(setOf("charmander", "vulpix", "growlithe", "squirtle"), gen1)
        assertEquals("Generation 1 Booster", set.boosters.getValue(parseId("gen_1")).name)
    }

    @Test
    fun `hand written booster replaces generated one with same id`() {
        val set = data(
            boosters = mapOf(parseId("type_fire") to """{"name":"Custom Fire","species":{"type":"fire"}}"""),
            generators = mapOf(parseId("type") to """{"for_each":"type","id_format":"type_%s"}"""),
        )
        assertEquals("Custom Fire", set.boosters.getValue(parseId("type_fire")).name)
    }

    @Test
    fun `slots force rarities and packs have no duplicate species`() {
        val set = data(
            boosters = mapOf(
                parseId("fire") to """{"species":{"type":"fire"},"slots":[{"count":2,"rarity":{"common":1}},{"count":1,"min_rarity":"rare"}]}""",
            ),
        )
        val booster = set.boosters.getValue(parseId("fire"))
        repeat(200) { seed ->
            val cards = BoosterOpener(set).open(booster, all, Random(seed)).pokemonCards()
            assertEquals(3, cards.size)
            assertEquals(3, cards.map { it.species }.toSet().size, "duplicates in $cards")
            assertEquals(listOf("common", "common"), cards.take(2).map { it.rarity.path })
            assertTrue(cards[2].rarity.path in setOf("rare", "hyper"), "slot 3 should be rare+: ${cards[2]}")
        }
    }

    @Test
    fun `species rules beat slot rarity - legendaries never pulled as common`() {
        val set = data(boosters = mapOf(parseId("gen1") to """{"species":{"generation":1},"slots":[{"count":5,"rarity":{"common":1}}]}"""))
        val booster = set.boosters.getValue(parseId("gen1"))
        repeat(200) { seed ->
            val cards = BoosterOpener(set).open(booster, all, Random(seed)).pokemonCards()
            assertTrue(cards.none { it.species.path == "mewtwo" && it.rarity.path == "common" })
        }
    }

    @Test
    fun `weights can exclude species`() {
        val set = data(
            boosters = mapOf(parseId("no_mewtwo") to """{"weights":[{"selector":{"species":"mewtwo"},"multiplier":0}],"slots":[{"count":5}]}"""),
        )
        val booster = set.boosters.getValue(parseId("no_mewtwo"))
        repeat(100) { seed ->
            assertTrue(BoosterOpener(set).open(booster, all, Random(seed)).pokemonCards().none { it.species.path == "mewtwo" })
        }
    }

    @Test
    fun `bad booster is reported and skipped`() {
        val errors = mutableListOf<String>()
        val set = data(boosters = mapOf(parseId("bad") to """{"slots":[{"count":1,"rarity":{"mythic":1}}]}"""), errors = errors)
        assertTrue(set.boosters.isEmpty())
        assertTrue(errors.single().contains("unknown rarity"))
    }

    @Test
    fun `trainer cards parse and roll values in range`() {
        val set = data(trainers = trainerJson)
        val researcher = set.trainerCards.getValue(parseId("researcher"))
        assertEquals("Supporter", researcher.category)
        repeat(50) { seed ->
            val card = TrainerCardData.of(researcher)
            assertEquals(parseId("uncommon"), card.rarity)
            assertTrue(card.effects.single().value in 0.1..0.2)
        }
        val errors = mutableListOf<String>()
        data(trainers = mapOf(parseId("bad") to """{"effects":[{"effect":"nope","value":1}]}"""), errors = errors)
        assertTrue(errors.single().contains("unknown effect"))
    }

    @Test
    fun `trainer slots pull trainer cards with chance, rarity limits and list`() {
        val set = data(
            trainers = trainerJson,
            boosters = mapOf(
                parseId("mixed") to """{"slots":[{"count":2,"rarity":{"common":1}},{"count":1,"kind":"trainer"}]}""",
                parseId("rare_trainer") to """{"slots":[{"count":1,"kind":"trainer","min_rarity":"rare"}]}""",
                parseId("listed") to """{"slots":[{"count":1,"kind":"trainer","trainer_cards":["researcher"]}]}""",
                parseId("sometimes") to """{"slots":[{"count":1,"kind":"trainer","chance":0.25}]}""",
            ),
        )
        val opener = BoosterOpener(set)
        repeat(50) { seed ->
            val mixed = opener.open(set.boosters.getValue(parseId("mixed")), all, Random(seed))
            assertEquals(2, mixed.pokemonCards().size)
            assertEquals(1, mixed.trainerCards().size)
            assertEquals("crafter", opener.open(set.boosters.getValue(parseId("rare_trainer")), all, Random(seed)).trainerCards().single().trainer.path)
            assertEquals("researcher", opener.open(set.boosters.getValue(parseId("listed")), all, Random(seed)).trainerCards().single().trainer.path)
        }
        val hits = (0 until 2000).count { opener.open(set.boosters.getValue(parseId("sometimes")), all, Random(it)).isNotEmpty() }
        assertTrue(hits in 400..600, "chance 0.25 slot hit $hits / 2000")
    }

    @Test
    fun `slot kinds and listed cards are checked`() {
        val errors = mutableListOf<String>()
        val set = data(
            trainers = trainerJson + (parseId("modded") to """{"requires":"somemod","rarity":"rare","weight":5}"""),
            itemCards = mapOf(parseId("band") to """{"rarity":"rare","weight":5}"""),
            modLoaded = { false },
            errors = errors,
            boosters = mapOf(
                parseId("typo_kind") to """{"slots":[{"count":1,"kind":"trainers"}]}""",
                parseId("typo_card") to """{"slots":[{"count":1,"kind":"trainer","trainer_cards":["researcher","reseacher"]}]}""",
                parseId("wrong_list") to """{"slots":[{"count":1,"kind":"trainer","item_cards":["band"]}]}""",
                parseId("item_as_trainer") to """{"slots":[{"count":1,"kind":"trainer","trainer_cards":["band"]}]}""",
                parseId("good") to
                    """{"slots":[{"count":1,"kind":"item","item_cards":["band"]},{"count":1,"kind":"trainer","trainer_cards":["researcher","modded"]}]}""",
                parseId("meta") to """{"slots":[{"count":1,"kind":"meta","meta_cards":["candy","cnady"]}]}""",
            ),
        )
        // A card left out for a missing mod is dropped from lists quietly; the other mistakes skip their booster.
        assertEquals(setOf(parseId("good"), parseId("meta")), set.boosters.keys)
        assertEquals(listOf(parseId("researcher")), set.boosters.getValue(parseId("good")).slots[1].cards)
        assertEquals(4, errors.size, errors.joinToString("\n"))
        assertTrue(errors.any { "typo_kind" in it && "slot kind" in it })
        assertTrue(errors.any { "typo_card" in it && "unknown trainer card cobbleboosters:reseacher" in it })
        assertTrue(errors.any { "wrong_list" in it && "item_cards" in it })
        assertTrue(errors.any { "item_as_trainer" in it && "unknown trainer card cobbleboosters:band" in it })

        // Meta cards are economy data: their ids are checked once it has loaded.
        val checked = set.checkMetaSlots(setOf(parseId("candy")), errors)
        assertEquals(setOf(parseId("good")), checked.boosters.keys)
        assertTrue(errors.last().contains("unknown meta card cobbleboosters:cnady"))
        assertTrue(set.checkMetaSlots(setOf(parseId("candy"), parseId("cnady")), mutableListOf()) === set)
    }
}
