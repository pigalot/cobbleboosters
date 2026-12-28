package dev.pigalot.cobbleboosters

import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.card.CardData
import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.data.CardDataSet
import dev.pigalot.cobbleboosters.data.LevelCount
import dev.pigalot.cobbleboosters.data.ReplacedCard
import dev.pigalot.cobbleboosters.data.SetMode
import dev.pigalot.cobbleboosters.data.SetReward
import dev.pigalot.cobbleboosters.data.SpeciesInfo
import dev.pigalot.cobbleboosters.data.parseId
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.economy.EconomyRules
import dev.pigalot.cobbleboosters.economy.Outcome
import dev.pigalot.cobbleboosters.economy.PokemonCard
import dev.pigalot.cobbleboosters.set.ResolvedSet
import dev.pigalot.cobbleboosters.set.SetRegistry
import net.minecraft.resources.ResourceLocation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/** Set files: what is rejected, what is accepted, what survives the client sync, and set marks through merges and rerolls. */
class SetsParseTest {
    private fun json(s: String) = JsonParser.parseString(s)

    private val booster = parseId("b1")
    private val coach = parseId("coach")

    private fun data(
        sets: Map<String, String>,
        errors: MutableList<String> = mutableListOf(),
        metaCardExists: (ResourceLocation) -> Boolean = { false },
    ) = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100}"""),
            parseId("rare") to json("""{"order":1,"weight":10}"""),
            parseId("hyper") to json("""{"order":2,"weight":1}"""),
        ),
        effectJson = mapOf(parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent","value":0.02}""")),
        poolJson = emptyMap(),
        ruleJson = emptyMap(),
        errors = errors,
        boosterJson = mapOf(booster to json("""{"slots":[{"count":1,"rarity":{"common":1}}]}""")),
        trainerJson = mapOf(coach to json("""{"name":"Coach","rarity":"common","effects":[{"effect":"exp","value":0.1}]}""")),
        setJson = sets.mapKeys { parseId(it.key) }.mapValues { json(it.value) },
        metaCardExists = metaCardExists,
    )

    // ---- rejected ------------------------------------------------------------------------------------------------

    @Test
    fun `level counts of 0, below 0 or an unknown word are refused`() {
        for (bad in listOf("0", "-1", "-0.5", "\"most\"")) {
            assertThrows(IllegalArgumentException::class.java, { LevelCount.parse(json(bad)) }, "count $bad")
        }
    }

    @Test
    fun `bad rewards are refused`() {
        val boosters = setOf(booster)
        val known: (ResourceLocation) -> Boolean = { it == coach }
        assertThrows(IllegalArgumentException::class.java) { SetReward.parse(json("""{"items":[{"count":2}]}""").asJsonObject, boosters, known) }
        assertThrows(IllegalArgumentException::class.java) { SetReward.parse(json("""{"boosters":{"nope":1}}""").asJsonObject, boosters, known) }
        assertThrows(IllegalArgumentException::class.java) { SetReward.parse(json("""{"cards":["no_such_card"]}""").asJsonObject, boosters, known) }
    }

    @Test
    fun `each bad set file is reported and left out`() {
        val slot = """"slots":[{"species":"squirtle"}]"""
        val bad = mapOf(
            "count_zero" to """{$slot,"levels":[{"id":"a","count":0}]}""",
            "count_negative" to """{$slot,"levels":[{"id":"a","count":-2}]}""",
            "count_word" to """{$slot,"levels":[{"id":"a","count":"most"}]}""",
            "item_no_id" to """{$slot,"levels":[{"id":"a","reward":{"items":[{"count":1}]}}]}""",
            "unknown_booster" to """{$slot,"levels":[{"id":"a","reward":{"boosters":{"nope":1}}}]}""",
            "unknown_card" to """{$slot,"levels":[{"id":"a","reward":{"cards":["no_such_card"]}}]}""",
            "replaced_burn" to """{$slot,"replaced":"burn"}""",
            "species_and_card" to """{"slots":[{"species":"squirtle","card":"coach"}]}""",
            "negative_weight" to """{"slots":[{"species":"squirtle","weight":-1}]}""",
            "mark_chance" to """{$slot,"drop_mark":{"dimensions":"overworld","chance":2}}""",
            "max_rarity" to """{$slot,"max_rarity":"mythic"}""",
        )
        for ((name, body) in bad) {
            val errors = mutableListOf<String>()
            val set = data(mapOf(name to body), errors)
            assertTrue(set.sets.isEmpty(), "$name was accepted")
            assertEquals(1, errors.count { it.startsWith("set ${parseId(name)}") }, "$name: $errors")
        }
    }

    // ---- accepted ------------------------------------------------------------------------------------------------

    @Test
    fun `counts below 1 are a share, 1 and up a number of slots`() {
        assertEquals(LevelCount.Fraction(0.99), LevelCount.parse(json("0.99")))
        assertEquals(LevelCount.Slots(1), LevelCount.parse(json("1")))
        assertEquals(LevelCount.Slots(1), LevelCount.parse(json("1.5")))
        assertEquals(LevelCount.All, LevelCount.parse(null))
        assertEquals(LevelCount.AllSpecies, LevelCount.parse(json("\"all_species\"")))
    }

    @Test
    fun `reward commands can be one string, booster counts are capped at 64`() {
        val boosters = setOf(booster)
        val one = SetReward.parse(json("""{"commands":"say hi {player}"}""").asJsonObject, boosters) { false }
        assertEquals(listOf("say hi {player}"), one.commands)
        val many = SetReward.parse(json("""{"commands":["a","b"]}""").asJsonObject, boosters) { false }
        assertEquals(listOf("a", "b"), many.commands)
        assertEquals(64, SetReward.parse(json("""{"boosters":{"b1":100}}""").asJsonObject, boosters) { false }.boosters[booster])
        // Fewer than 1 is an error, not quietly 1; a negative dust reward too.
        for (bad in listOf("""{"boosters":{"b1":0}}""", """{"boosters":{"b1":-5}}""", """{"dust":-1}""")) {
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) { SetReward.parse(json(bad).asJsonObject, boosters) { false } }
        }
    }

    @Test
    fun `a reward card may be a trainer card or a meta card`() {
        val errors = mutableListOf<String>()
        val set = data(
            mapOf(
                "trainer" to """{"slots":[{"species":"squirtle"}],"levels":[{"id":"a","reward":{"cards":["coach"]}}]}""",
                "meta" to """{"slots":[{"species":"squirtle"}],"levels":[{"id":"a","reward":{"cards":["candy"]}}]}""",
            ),
            errors,
            metaCardExists = { it == parseId("candy") },
        )
        assertEquals(setOf(parseId("trainer"), parseId("meta")), set.sets.keys, "$errors")
    }

    @Test
    fun `the replaced card follows the mode unless the file says`() {
        val slot = """"slots":[{"species":"squirtle"}]"""
        val set = data(
            mapOf(
                "locked" to """{$slot,"mode":"locked"}""",
                "slotted" to """{$slot,"mode":"slotted"}""",
                "plain" to """{$slot}""",
                "locked_back" to """{$slot,"mode":"locked","replaced":"give_back"}""",
                "slotted_dust" to """{$slot,"mode":"slotted","replaced":"dust"}""",
            ),
        )
        fun of(id: String) = set.sets.getValue(parseId(id))
        assertEquals(ReplacedCard.DUST, of("locked").replacedCard)
        assertNull(of("locked").replaced)
        assertEquals(ReplacedCard.GIVE_BACK, of("slotted").replacedCard)
        assertEquals(SetMode.SLOTTED, of("plain").mode, "slotted is the default mode")
        assertEquals(ReplacedCard.GIVE_BACK, of("plain").replacedCard)
        assertEquals(ReplacedCard.GIVE_BACK, of("locked_back").replacedCard)
        assertEquals(ReplacedCard.DUST, of("slotted_dust").replacedCard)
    }

    @Test
    fun `replaced, slot weights and card slots survive the client sync`() {
        val errors = mutableListOf<String>()
        val set = data(
            mapOf(
                "s" to """{"mode":"slotted","replaced":"dust","max_rarity":"rare",
                    "slots":[{"species":"squirtle","weight":2.5,"rarity":["rare"]},{"card":"coach"},{"species":"psyduck","form":"any"}]}""",
            ),
            errors,
        )
        val def = set.sets.getValue(parseId("s"))
        val resolved = ResolvedSet(def, def.resolve(emptyList()))
        val back = SetRegistry.fromJson(SetRegistry.toJson(listOf(resolved)).toString()).getValue(parseId("s"))
        assertEquals(resolved.slots, back.slots, "$errors")
        assertEquals(2.5, back.slots[0].weight)
        assertEquals(coach, back.slots[1].card)
        assertNull(back.slots[1].species)
        assertEquals("any", back.slots[2].form)
        assertEquals(ReplacedCard.DUST, back.def.replaced)
        assertEquals(ReplacedCard.DUST, back.def.replacedCard)
        assertEquals(parseId("rare"), back.def.maxRarity)
        // A mode default written out comes back the same.
        val locked = data(mapOf("l" to """{"mode":"locked","slots":[{"species":"squirtle"}]}""")).sets.getValue(parseId("l"))
        val lockedBack = SetRegistry.fromJson(SetRegistry.toJson(listOf(ResolvedSet(locked, locked.slots))).toString()).getValue(parseId("l"))
        assertEquals(ReplacedCard.DUST, lockedBack.def.replacedCard)
    }

    // ---- marks through merges and rerolls ------------------------------------------------------------------------

    private val markData = CardDataSet.build(
        rarityJson = mapOf(
            parseId("common") to json("""{"order":0,"weight":100,"effect_rolls":1}"""),
            parseId("uncommon") to json("""{"order":1,"weight":50,"effect_rolls":1}"""),
        ),
        effectJson = mapOf(
            parseId("exp") to json("""{"type":"cobbleboosters:experience","format":"percent","value":0.02}"""),
            parseId("tide") to json("""{"type":"cobbleboosters:catch_rate","format":"percent","value":0.02}"""),
        ),
        poolJson = mapOf(
            parseId("all") to json("""{"selector":{"always":true},"entries":[{"effect":"exp"}]}"""),
            parseId("s_only") to json("""{"selector":{"always":true},"set":"s","entries":[{"effect":"tide","guaranteed":true}]}"""),
        ),
        ruleJson = emptyMap(),
        setJson = mapOf(parseId("s") to json("""{"slots":[{"species":"eevee"}]}""")),
    )
    private val eevee = SpeciesInfo("cobblemon:eevee", setOf("normal"), emptySet(), emptySet())
    private val tide = parseId("tide")
    private val s = parseId("s")

    private fun rules(keep: String) = EconomyRules(
        EconomyData.build(
            json("""{"merge": {"keep": "$keep", "steps": {"common": {"count": 2, "dust": 0}}}}"""),
            emptyMap(),
            mapOf(parseId("reroll") to json("""{"rarity":"common","action":{"type":"reroll_effects"}}""")),
            emptyMap(),
            markData.raritiesById.keys,
        ),
        markData,
    )

    private fun card(set: ResourceLocation?, vararg effects: String) = PokemonCard(
        CardData(
            parseId("cobblemon:eevee"),
            parseId("common"),
            effects.map { CardEffect(parseId(it), 0.02) },
            set = set,
        ),
    )

    @Test
    fun `a merge of cards of one set keeps the mark and the set's guaranteed effects`() {
        for (keep in listOf("reroll", "best_effects", "combine")) {
            repeat(10) { seed ->
                val merged = rules(keep).merge(eevee, listOf(card(s, "exp", "tide"), card(s, "exp", "tide")), Random(seed))
                val c = (merged as Outcome.Ok).value
                assertEquals(s, c.set, "$keep: mark lost")
                assertEquals(parseId("uncommon"), c.rarity)
                assertTrue(c.effects.any { it.effect == tide }, "$keep: set-only guaranteed effect lost: ${c.effects}")
            }
        }
    }

    @Test
    fun `a merge of differently marked cards drops the mark`() {
        for (keep in listOf("reroll", "best_effects", "combine")) {
            repeat(10) { seed ->
                // The unmarked copy is the strongest, so best_effects doesn't carry the marked copy's effects over.
                val merged = rules(keep).merge(eevee, listOf(card(s), card(null, "exp")), Random(seed))
                val c = (merged as Outcome.Ok).value
                assertNull(c.set, "$keep: mixed marks kept a mark")
                assertFalse(c.effects.any { it.effect == tide }, "$keep: an unmarked card got a set-only effect: ${c.effects}")
            }
        }
    }

    @Test
    fun `a reroll keeps the mark and its set-only effects, unmarked cards never get them`() {
        val r = rules("reroll")
        val meta = EconomyData.build(
            json("{}"),
            emptyMap(),
            mapOf(parseId("reroll") to json("""{"rarity":"common","action":{"type":"reroll_effects"}}""")),
            emptyMap(),
            markData.raritiesById.keys,
        ).metaCards.getValue(parseId("reroll"))
        repeat(10) { seed ->
            val marked = (r.applyMeta(meta, eevee, card(s, "exp", "tide"), Random(seed)) as Outcome.Ok).value.card
            assertEquals(s, marked.set)
            assertTrue(marked.effects.any { it.effect == tide }, "marked reroll: ${marked.effects}")
            val plain = (r.applyMeta(meta, eevee, card(null, "exp"), Random(seed)) as Outcome.Ok).value.card
            assertNull(plain.set)
            assertFalse(plain.effects.any { it.effect == tide }, "unmarked reroll: ${plain.effects}")
        }
    }
}
