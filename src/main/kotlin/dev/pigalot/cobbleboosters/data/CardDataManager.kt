package dev.pigalot.cobbleboosters.data

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.effect.EffectTypes
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimplePreparableReloadListener
import net.minecraft.util.profiling.ProfilerFiller

/**
 * Loads card data from datapacks on server start and /reload:
 * `data/<ns>/cobbleboosters/{rarity,effect,effect_pool,species_rule}/<name>.json`.
 */
object CardDataManager : SimplePreparableReloadListener<CardDataSet>(), IdentifiableResourceReloadListener {
    private val ID = parseId("card_data")

    @Volatile
    var data: CardDataSet = CardDataSet.EMPTY
        private set

    @Volatile
    var roller: CardRoller = CardRoller(CardDataSet.EMPTY)
        private set

    override fun getFabricId(): ResourceLocation = ID

    override fun prepare(manager: ResourceManager, profiler: ProfilerFiller): CardDataSet {
        fun read(dir: String): Map<ResourceLocation, JsonElement> {
            val converter = FileToIdConverter.json("${CobbleBoosters.MOD_ID}/$dir")
            return converter.listMatchingResources(manager).mapNotNull { (file, resource) ->
                val id = converter.fileToId(file)
                try {
                    resource.openAsReader().use { id to JsonParser.parseReader(it) }
                } catch (e: Exception) {
                    CobbleBoosters.LOGGER.error("Bad JSON in {}: {}", file, e.message)
                    null
                }
            }.toMap()
        }

        val errors = mutableListOf<String>()
        val set = CardDataSet.build(
            rarityJson = read("rarity"),
            effectJson = read("effect"),
            poolJson = read("effect_pool"),
            ruleJson = read("species_rule"),
            validateEffect = EffectTypes::validate,
            errors = errors,
            boosterJson = read("booster"),
            generatorJson = read("booster_generator"),
            eggGroups = com.cobblemon.mod.common.api.pokemon.egg.EggGroup.entries.map { it.name.lowercase() },
            cardDropJson = read("card_drop"),
            trainerJson = read("trainer_card"),
            itemCardJson = read("item_card"),
        )
        errors.forEach { CobbleBoosters.LOGGER.error("Card data: {}", it) }
        CobbleBoosters.LOGGER.info(
            "Card data loaded: {} rarities, {} effects, {} pools, {} species rules, {} boosters, {} card drop rules, {} trainer cards, {} item cards ({} errors)",
            set.rarities.size, set.effects.size, set.pools.size, set.rules.size, set.boosters.size, set.cardDrops.size,
            set.trainerCards.size, set.itemCards.size, errors.size,
        )
        return set
    }

    override fun apply(set: CardDataSet, manager: ResourceManager, profiler: ProfilerFiller) {
        data = set
        roller = CardRoller(set)
        CardDisplayRegistry.update(CardDisplayRegistry.fromData(set))
    }
}
