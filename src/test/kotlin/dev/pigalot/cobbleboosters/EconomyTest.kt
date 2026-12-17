package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.booster.BoosterOpener
import dev.pigalot.cobbleboosters.booster.PulledCard
import dev.pigalot.cobbleboosters.booster.SpeciesEntry
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.card.CardStatus
import dev.pigalot.cobbleboosters.data.BoosterDefinition
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.economy.EconomyRules
import dev.pigalot.cobbleboosters.economy.MergeKeep
import dev.pigalot.cobbleboosters.economy.Outcome
import dev.pigalot.cobbleboosters.economy.PokemonCard
import dev.pigalot.cobbleboosters.effect.EffectTypes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class EconomyTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val pikachu = SpeciesInfo("cobblemon:pikachu", setOf("electric"), setOf("gen1"), setOf("field"))
    private val mew = SpeciesInfo("cobblemon:mew", setOf("psychic"), setOf("mythical"), setOf("undiscovered"))
    private val pikachuId = parseId("cobblemon:pikachu")

    private val data: CardDataSet = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":1,"effect_scale":1.0}"""),
            parseId("uncommon") to json("""{"order":1,"weight":50,"effect_rolls":1,"effect_scale":2.0}"""),
            parseId("rare") to json("""{"order":2,"weight":10,"effect_rolls":2,"effect_scale":3.0}"""),
            parseId("ultra") to json("""{"order":3,"weight":1,"effect_rolls":2,"effect_scale":4.0}"""),
        ),
        effectJson = mapOf(
            parseId("catch") to json("""{"type":"cobbleboosters:catch_rate","format":"percent"}"""),
            parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent"}"""),
            parseId("shiny") to json("""{"type":"cobbleboosters:shiny_chance","format":"percent"}"""),
        ),
        poolJson = mapOf(
            parseId("all") to json(
                """{"selector":{"always":true},"entries":[
                    {"effect":"catch","weight":5,"base":[0.01,0.02]},
                    {"effect":"exp","weight":5,"base":[0.02,0.04]},
                    {"effect":"shiny","weight":1,"base":[0.1,0.2],"foil_only":true}
                ]}""",
            ),
        ),
        ruleJson = mapOf(parseId("myth") to json("""{"selector":{"label":"mythical"},"min_rarity":"rare"}""")),
        validateEffect = EffectTypes::validate,
        errors = mutableListOf(),
    )

    private val rarities = data.raritiesById.keys

    private val settings = json(
        """{
          "dust": {"value": {"common": 5, "uncommon": 10, "rare": 25, "ultra": 100},
                   "kind_multiplier": {"pokemon": 1.0, "trainer": 2.0}, "grade_bonus": 0.1, "shiny_multiplier": 3.0, "item_value": 10},
          "craft_random": {"cost": 150, "pity": {"after": 3, "min_rarity": "rare"}},
          "craft_pokedex": {"requires": "seen", "cost": {"common": 60}},
          "merge": {"keep": "best_effects", "steps": {"common": {"count": 2, "dust": 10}, "uncommon": {"count": 3, "dust": 20}}},
          "trade_up": {"enabled": false, "steps": {"common": 5}},
          "grading": {"cost": 100, "odds": {"7": 1, "9": 1}, "multiplier": {"1": 0.9, "5": 1.0, "9": 1.2},
                      "upgrade": {"7": {"cost": 50, "success": 1.0}, "8": {"cost": 80, "success": 0.0}}},
          "shiny": {"chance": 0.01, "multiplier": 1.1},
          "auto_dust_duplicates": {"allowed": true, "keep": 1}
        }""",
    )

    private val economy: EconomyData = EconomyData.build(
        settings,
        foilJson = mapOf(parseId("holo") to json("""{"name":"Holo","multiplier":1.5,"dust_multiplier":2.0,"foil_effects":1,"chance":{"rare":0.5}}""")),
        metaJson = mapOf(
            parseId("candy") to json(
                """{"name":"Candy","rarity":"rare","action":{"type":"rarity_up","steps":5,"targets":["pokemon"],"max_rarity":"rare"},"dust_cost":300}""",
            ),
            parseId("coat") to json("""{"rarity":"rare","action":{"type":"foil","foil":"holo","targets":["pokemon","trainer"]}}"""),
            parseId("gem") to json("""{"rarity":"rare","action":{"type":"grade_up","requires_foil":true}}"""),
            parseId("broken") to json("""{"rarity":"rare","action":{"type":"foil","foil":"missing"}}"""),
        ),
        addonJson = mapOf(parseId("press") to json("""{"name":"Press","unlocks":["merge","trade_up"],"min_tier":"iron"}""")),
        rarities = rarities,
    )

    private val rules = EconomyRules(economy, data)

    @Test
    fun `settings parse, sections off when absent or disabled`() {
        assertTrue(economy.craftRandomEnabled)
        assertEquals(3, economy.pityAfter)
        assertEquals(parseId("rare"), economy.pityMinRarity)
        assertTrue(economy.craftPokedexEnabled)
        assertEquals("seen", economy.craftPokedexRequires)
        assertTrue(economy.mergeEnabled)
        assertFalse(economy.tradeUpEnabled)
        assertTrue(economy.gradingEnabled)
        assertEquals(10, economy.dustItemValue)
        assertEquals(setOf(parseId("candy"), parseId("coat"), parseId("gem")), economy.metaCards.keys) // broken one skipped
        assertEquals(300, economy.metaCards.getValue(parseId("candy")).dustCost)
        assertEquals(setOf("merge", "trade_up"), economy.addons.getValue(parseId("press")).unlocks)
        val none = EconomyData.build(json("{}"), emptyMap(), emptyMap(), emptyMap(), rarities)
        assertFalse(none.craftRandomEnabled || none.mergeEnabled || none.gradingEnabled || none.craftPokedexEnabled)
    }

    @Test
    fun `dust value multiplies kind, grade, foil and shiny`() {
        assertEquals(25, rules.dustValue("pokemon", parseId("rare"), CardStatus.NONE))
        assertEquals(50, rules.dustValue("trainer", parseId("rare"), CardStatus.NONE))
        // 25 * (1 + 0.1 * 10) * 2 (holo) * 3 (shiny) = 300
        assertEquals(300, rules.dustValue("pokemon", parseId("rare"), CardStatus(grade = 10, foil = "cobbleboosters:holo", shiny = true)))
        assertEquals(0, rules.dustValue("pokemon", parseId("missing"), CardStatus.NONE))
    }

    @Test
    fun `grade multiplier uses the highest listed grade at or below`() {
        assertEquals(1.0, economy.gradeMultiplier(0))
        assertEquals(0.9, economy.gradeMultiplier(3))
        assertEquals(1.0, economy.gradeMultiplier(8))
        assertEquals(1.2, economy.gradeMultiplier(10))
    }

    @Test
    fun `active effects apply multipliers and foil effects only while foil`() {
        val base = listOf(CardEffect(parseId("catch"), 0.1))
        val foilFx = listOf(CardEffect(parseId("shiny"), 0.2))
        val graded = CardStatus.activeEffects(base, CardStatus(grade = 9, foilEffects = foilFx), economy)
        assertEquals(listOf(parseId("catch")), graded.map { it.effect })
        assertEquals(0.12, graded.single().value, 1e-9)
        val foil = CardStatus.activeEffects(base, CardStatus(foil = "cobbleboosters:holo", foilEffects = foilFx), economy)
        assertEquals(listOf(0.15, 0.3), foil.map { it.value }.map { Math.round(it * 1000) / 1000.0 })
    }

    @Test
    fun `merge moves the best copy to the next rarity`() {
        val weak = CardData(pikachuId, parseId("common"), listOf(CardEffect(parseId("catch"), 0.01)))
        val strong = CardData(pikachuId, parseId("common"), listOf(CardEffect(parseId("catch"), 0.02)))
        val r = rules.merge(pikachu, listOf(PokemonCard(weak), PokemonCard(strong)), Random(1))
        val merged = (r as Outcome.Ok).value
        assertEquals(parseId("uncommon"), merged.rarity)
        // top of the common range (0.02) lands at the top of the uncommon range (0.04)
        assertEquals(0.04, merged.effects.single { it.effect == parseId("catch") }.value, 1e-9)
    }

    @Test
    fun `merge checks count, match, locks and limits`() {
        val c = CardData(pikachuId, parseId("common"), emptyList())
        assertEquals("merge.count", (rules.merge(pikachu, listOf(PokemonCard(c)), Random(1)) as Outcome.Fail).reason)
        val other = c.copy(species = parseId("cobblemon:eevee"))
        assertEquals("merge.mismatch", (rules.merge(pikachu, listOf(PokemonCard(c), PokemonCard(other)), Random(1)) as Outcome.Fail).reason)
        val locked = PokemonCard(c, CardStatus(locked = true))
        assertEquals("locked", (rules.merge(pikachu, listOf(PokemonCard(c), locked), Random(1)) as Outcome.Fail).reason)
        val rare = c.copy(rarity = parseId("rare"))
        assertEquals("merge.no_step", (rules.merge(pikachu, listOf(PokemonCard(rare), PokemonCard(rare)), Random(1)) as Outcome.Fail).reason)
    }

    @Test
    fun `combine keeps the best value of every effect`() {
        val combine = EconomyRules(economy.copy(mergeKeep = MergeKeep.COMBINE), data)
        val a = CardData(pikachuId, parseId("uncommon"), listOf(CardEffect(parseId("catch"), 0.03)))
        val b = CardData(pikachuId, parseId("uncommon"), listOf(CardEffect(parseId("exp"), 0.08)))
        val c = CardData(pikachuId, parseId("uncommon"), listOf(CardEffect(parseId("catch"), 0.04)))
        val merged = (combine.merge(pikachu, listOf(a, b, c).map(::PokemonCard), Random(2)) as Outcome.Ok).value
        assertEquals(parseId("rare"), merged.rarity)
        assertEquals(setOf(parseId("catch"), parseId("exp")), merged.effects.map { it.effect }.toSet())
        // catch 0.04 = top of uncommon -> top of rare (0.06); exp 0.08 = top -> 0.12
        assertEquals(0.06, merged.effects.first { it.effect == parseId("catch") }.value, 1e-9)
        assertEquals(0.12, merged.effects.first { it.effect == parseId("exp") }.value, 1e-9)
    }

    @Test
    fun `pity forces the minimum rarity and resets`() {
        val species = listOf(SpeciesEntry(pikachuId, 25, pikachu))
        assertFalse(rules.isPity(0))
        assertTrue(rules.isPity(2))
        repeat(20) { seed ->
            val card = (rules.craftRandom(species, pity = 2, random = Random(seed)) as Outcome.Ok).value
            assertTrue(data.raritiesById.getValue(card.rarity).order >= 2)
        }
        assertEquals(0, rules.pityAfter(5, parseId("ultra")))
        assertEquals(6, rules.pityAfter(5, parseId("common")))
    }

    @Test
    fun `pokedex craft respects species limits`() {
        assertEquals(60, rules.pokedexCost(parseId("common")))
        assertEquals(null, rules.pokedexCost(parseId("rare")))
        val ok = rules.craftPokedex(pikachu, pikachuId, parseId("common"), Random(1))
        assertEquals(parseId("common"), (ok as Outcome.Ok).value.rarity)
        val mewFail = rules.craftPokedex(mew, parseId("cobblemon:mew"), parseId("common"), Random(1))
        assertEquals("species_rarity", (mewFail as Outcome.Fail).reason)
    }

    @Test
    fun `grading uses the odds and upgrades follow their success`() {
        repeat(30) { seed -> assertTrue(rules.rollGrade(Random(seed)) in setOf(7, 9)) }
        assertEquals("grade.already", (rules.grade(CardStatus(grade = 5), Random(1)) as Outcome.Fail).reason)
        assertEquals(8, (rules.upgradeGrade(CardStatus(grade = 7), Random(1)) as Outcome.Ok).value.grade)
        assertEquals(8, (rules.upgradeGrade(CardStatus(grade = 8), Random(1)) as Outcome.Ok).value.grade) // 0% success keeps it
        assertEquals("grade.max", (rules.upgradeGrade(CardStatus(grade = 9), Random(1)) as Outcome.Fail).reason)
        assertEquals("grade.ungraded", (rules.upgradeGrade(CardStatus.NONE, Random(1)) as Outcome.Fail).reason)
    }

    @Test
    fun `meta cards check their conditions and apply`() {
        val candy = economy.metaCards.getValue(parseId("candy"))
        val coat = economy.metaCards.getValue(parseId("coat"))
        val gem = economy.metaCards.getValue(parseId("gem"))
        val card = PokemonCard(CardData(pikachuId, parseId("common"), listOf(CardEffect(parseId("catch"), 0.015))))

        // rarity_up +5 is capped at max_rarity (rare)
        val up = (rules.applyMeta(candy, pikachu, card, Random(1)) as Outcome.Ok).value
        assertEquals(parseId("rare"), up.card.rarity)
        assertEquals(
            "meta.too_high",
            (rules.applyMeta(candy, pikachu, up.copy(card = up.card.copy(rarity = parseId("ultra"))), Random(1)) as Outcome.Fail).reason
        )
        assertEquals("meta.target", rules.metaProblem(candy, "trainer", parseId("common"), CardStatus.NONE)?.reason)

        // foil adds the finish and rolls a foil-only effect
        val holo = (rules.applyMeta(coat, pikachu, card, Random(1)) as Outcome.Ok).value
        assertEquals("cobbleboosters:holo", holo.status.foil)
        assertEquals(listOf(parseId("shiny")), holo.status.foilEffects.map { it.effect })
        assertEquals("meta.already", rules.metaProblem(coat, "pokemon", parseId("common"), holo.status)?.reason)

        // grade_up needs foil (requires_foil) and a grade
        assertEquals("meta.needs_foil", rules.metaProblem(gem, "pokemon", parseId("common"), CardStatus(grade = 5))?.reason)
        assertEquals("grade.ungraded", rules.metaProblem(gem, "pokemon", parseId("common"), holo.status)?.reason)
        val graded = holo.copy(status = holo.status.copy(grade = 9))
        assertEquals(10, (rules.applyMeta(gem, pikachu, graded, Random(1)) as Outcome.Ok).value.status.grade)
    }

    @Test
    fun `auto-dust only takes plain spare copies`() {
        val section = listOf(CardData(pikachuId, parseId("rare"), emptyList()))
        val common = PokemonCard(CardData(pikachuId, parseId("common"), emptyList()))
        assertTrue(rules.autoDust(common, section))
        assertFalse(rules.autoDust(common.copy(status = CardStatus(locked = true)), section))
        assertFalse(rules.autoDust(common.copy(status = CardStatus(shiny = true)), section))
        assertFalse(rules.autoDust(PokemonCard(CardData(pikachuId, parseId("ultra"), emptyList())), section)) // better than kept
        assertFalse(rules.autoDust(common, emptyList()))
    }

    @Test
    fun `booster meta slots pull meta cards`() {
        val booster = BoosterDefinition.parse(
            parseId("meta_pack"),
            json("""{"slots":[{"count":2,"kind":"meta","meta_cards":["candy"]}]}""").asJsonObject,
            rarities,
        )
        val opener = BoosterOpener(data, metaCards = economy.metaTrainerCards)
        val pulled = opener.open(booster, listOf(SpeciesEntry(pikachuId, 25, pikachu)), Random(1))
        assertEquals(2, pulled.size)
        assertTrue(pulled.all { it is PulledCard.Meta && it.card.trainer == parseId("candy") })
    }

    @Test
    fun `broken settings are reported, not thrown`() {
        val errors = mutableListOf<String>()
        val broken = EconomyData.build(json("""{"craft_random": {"cost": "lots"}}"""), emptyMap(), emptyMap(), emptyMap(), rarities, errors)
        assertFalse(broken.craftRandomEnabled)
        assertTrue(errors.single().startsWith("economy settings"))
    }

    @Test
    fun `typos in economy data are reported and fall back or skip the file`() {
        val errors = mutableListOf<String>()
        val typo = EconomyData.build(
            json(
                """{"dust": {"kind_multiplier": {"pokemon": 1.0, "trainers": 2.0}},
                    "craft_random": {"pity": {"after": 3, "min_rarity": "rar"}},
                    "craft_pokedex": {"requires": "cought"},
                    "merge": {"keep": "best_effect"}}""",
            ),
            foilJson = mapOf(
                parseId("holo") to json("""{"chance":{"rare":0.5}}"""),
                parseId("typo_chance") to json("""{"chance":{"rar":0.5}}"""),
                parseId("typo_shine") to json("""{"shine":"#B8E0FG"}"""),
            ),
            metaJson = mapOf(
                parseId("typo_type") to json("""{"rarity":"rare","action":{"type":"rarity_upp"}}"""),
                parseId("typo_target") to json("""{"rarity":"rare","action":{"type":"make_shiny","targets":["pokemon","trainers"]}}"""),
            ),
            addonJson = mapOf(
                parseId("typo_unlock") to json("""{"unlocks":["merge","trade-up"]}"""),
                parseId("all") to json("""{"unlocks":["collection","dust","craft","merge","trade_up","grade","apply"]}"""),
            ),
            rarities = rarities,
            errors = errors,
        )
        // Settings fall back to their defaults; bad files are left out.
        assertEquals(mapOf("pokemon" to 1.0), typo.kindMultiplier)
        assertEquals(null, typo.pityMinRarity)
        assertEquals("caught", typo.craftPokedexRequires)
        assertEquals(MergeKeep.BEST_EFFECTS, typo.mergeKeep)
        assertEquals(setOf(parseId("holo")), typo.foils.keys)
        assertTrue(typo.metaCards.isEmpty())
        assertEquals(setOf(parseId("all")), typo.addons.keys)
        val expected = listOf(
            "dust.kind_multiplier: unknown card kind \"trainers\"",
            "craft_random.pity.min_rarity: unknown rarity cobbleboosters:rar",
            "craft_pokedex.requires: unknown value \"cought\"",
            "merge.keep: unknown value \"best_effect\"",
            "foil cobbleboosters:typo_chance: chance: unknown rarity cobbleboosters:rar",
            "foil cobbleboosters:typo_shine: colour must be hex",
            "meta_card cobbleboosters:typo_type: unknown action type \"rarity_upp\"",
            "meta_card cobbleboosters:typo_target: unknown target \"trainers\"",
            "binder_addon cobbleboosters:typo_unlock: unknown unlock \"trade-up\"",
        )
        assertEquals(expected.size, errors.size, errors.joinToString("\n"))
        for (e in expected) assertTrue(errors.any { it.startsWith(e) }, "no error starting \"$e\" in:\n${errors.joinToString("\n")}")
    }

    @Test
    fun `merge keep values parse`() {
        for (keep in MergeKeep.entries) {
            val parsed = EconomyData.build(json("""{"merge": {"keep": "${keep.id}"}}"""), emptyMap(), emptyMap(), emptyMap(), rarities)
            assertEquals(keep, parsed.mergeKeep)
        }
    }
}
