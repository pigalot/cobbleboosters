package dev.pigalot.cobbleboosters.data

import com.cobblemon.mod.common.api.pokemon.egg.EggGroup
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import dev.pigalot.cobbleboosters.card.CardRoller
import dev.pigalot.cobbleboosters.config.ModConfig
import dev.pigalot.cobbleboosters.economy.EconomyData
import dev.pigalot.cobbleboosters.economy.EconomySyncPayload
import dev.pigalot.cobbleboosters.effect.EffectTypes
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimplePreparableReloadListener
import net.minecraft.util.profiling.ProfilerFiller

/**
 * Loads card data from datapacks on server start and /reload, from `data/<ns>/cobbleboosters/<dir>/<name>.json`:
 * rarity, effect, perk, effect_pool, species_rule, booster, booster_generator, card_drop, trainer_card, item_card, and the
 * economy (economy/default, foil, meta_card, binder_addon).
 */
object CardDataManager : SimplePreparableReloadListener<CardDataManager.Loaded>(), IdentifiableResourceReloadListener {
    private val ID = parseId("card_data")

    class Loaded(val set: CardDataSet, val economy: EconomyData, val sync: EconomySyncPayload, val errors: List<String>)

    @Volatile
    var data: CardDataSet = CardDataSet.EMPTY
        private set

    @Volatile
    var roller: CardRoller = CardRoller(CardDataSet.EMPTY)
        private set

    /** Economy settings; on clients this is set from [EconomySyncPayload]. */
    @Volatile
    var economy: EconomyData = EconomyData.EMPTY

    /** Problems found in the last data load (also logged). */
    @Volatile
    var loadErrors: List<String> = emptyList()
        private set

    @Volatile
    var economySync: EconomySyncPayload = EconomySyncPayload("{}", "{}", "{}", "{}")
        private set

    override fun getFabricId(): ResourceLocation = ID

    override fun prepare(manager: ResourceManager, profiler: ProfilerFiller): Loaded {
        val errors = mutableListOf<String>()

        fun read(dir: String): Map<ResourceLocation, JsonElement> {
            val converter = FileToIdConverter.json("${CobbleBoosters.MOD_ID}/$dir")
            return converter.listMatchingResources(manager).mapNotNull { (file, resource) ->
                val id = converter.fileToId(file)
                try {
                    resource.openAsReader().use { id to JsonParser.parseReader(it) }
                } catch (e: Exception) {
                    errors += "bad JSON in $file: ${e.message}"
                    null
                }
            }.toMap()
        }

        val built = CardDataSet.build(
            rarityJson = read("rarity"),
            effectJson = read("effect"),
            poolJson = read("effect_pool"),
            ruleJson = read("species_rule"),
            validateEffect = EffectTypes::validate,
            errors = errors,
            boosterJson = read("booster"),
            generatorJson = read("booster_generator"),
            eggGroups = EggGroup.entries.map { it.name.lowercase() },
            cardDropJson = read("card_drop"),
            boosterSourceJson = read("booster_source"),
            trainerJson = read("trainer_card"),
            itemCardJson = read("item_card"),
            perkJson = read("perk"),
            modLoaded = FabricLoader.getInstance()::isModLoaded,
            traderOfferJson = read("trader_offer"),
            itemExists = BuiltInRegistries.ITEM::containsKey,
            blockExists = BuiltInRegistries.BLOCK::containsKey,
            remapJson = read("remap"),
            legacyJson = read("legacy"),
            binderTiers = ModConfig.current.binderTiers.keys,
            setJson = read("set"),
        )

        val settings = read("economy")[parseId("default")]
        val foils = read("foil")
        val metas = read("meta_card")
        val addons = read("binder_addon")
        val economy = EconomyData.build(settings, foils, metas, addons, built.raritiesById.keys, errors)
        val set = built.checkMetaSlots(economy.metaCards.keys, errors)
        fun json(map: Map<ResourceLocation, JsonElement>) = JsonObject().also { o -> map.forEach { (k, v) -> o.add(k.toString(), v) } }.toString()
        val sync = EconomySyncPayload(settings?.toString() ?: "{}", json(foils), json(metas), json(addons))

        errors.forEach { CobbleBoosters.LOGGER.error("Card data: {}", it) }
        if (set.skipped.isNotEmpty()) {
            CobbleBoosters.LOGGER.info("Card data: {} files left out (switched off, or a mod they need isn't installed): {}", set.skipped.size, set.skipped)
        }
        CobbleBoosters.LOGGER.info(
            "Card data loaded: {} rarities, {} effects, {} perks, {} pools, {} boosters, {} card drop rules, {} trainer cards, {} item cards, " +
                "{} finishes, {} meta cards, {} binder add-ons, {} sets ({} errors)",
            set.rarities.size, set.effects.size, set.perks.size, set.pools.size, set.boosters.size, set.cardDrops.size,
            set.trainerCards.size, set.itemCards.size, economy.foils.size, economy.metaCards.size, economy.addons.size, set.sets.size, errors.size,
        )
        return Loaded(set, economy, sync, errors.toList())
    }

    override fun apply(loaded: Loaded, manager: ResourceManager, profiler: ProfilerFiller) {
        data = loaded.set
        roller = CardRoller(loaded.set) { economy.cardForms }
        economy = loaded.economy
        economySync = loaded.sync
        loadErrors = loaded.errors
        // The display data (needs Cobblemon's species and the config) is rebuilt by CobbleBoosters.refreshDisplay,
        // on server start and after each reload.
    }
}
