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

/** Raw data JSON by folder, then by file id. */
typealias RawData = Map<String, Map<ResourceLocation, JsonElement>>

/**
 * Loads card data from datapacks on server start and /reload, from `data/<ns>/cobbleboosters/<dir>/<name>.json`:
 * rarity, effect, perk, effect_pool, species_rule, booster, booster_generator, card_drop, trainer_card, item_card, and the
 * economy (economy/default, foil, meta_card, binder_addon).
 */
object CardDataManager : SimplePreparableReloadListener<CardDataManager.Loaded>(), IdentifiableResourceReloadListener {
    private val ID = parseId("card_data")

    class Loaded(
        val set: CardDataSet,
        val economy: EconomyData,
        val sync: EconomySyncPayload,
        val errors: List<String>,
        val datapacks: RawData = emptyMap(),
        val raw: RawData = emptyMap(),
        /** Errors reading the datapacks' files (bad JSON), kept for rebuilds. */
        val readErrors: List<String> = emptyList(),
        /** The editor layer this was built with. */
        val layer: RawData = emptyMap(),
    )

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

    /** Every data folder, as `data/<ns>/cobbleboosters/<folder>/`. */
    val FOLDERS = listOf(
        "rarity", "effect", "effect_pool", "species_rule", "booster", "booster_generator", "card_drop", "booster_source", "trainer_card",
        "item_card", "perk", "trader_offer", "remap", "legacy", "set", "economy", "foil", "meta_card", "binder_addon",
    )

    /** The datapacks' raw files from the last load, before the editor layer (see EditorLayer). */
    @Volatile
    var datapackRaw: RawData = emptyMap()
        private set

    /** The raw files the current data was built from: [datapackRaw] with the editor layer on top. */
    @Volatile
    var currentRaw: RawData = emptyMap()
        private set

    /** Applies the editor layer (folder to id to JSON) on top of the datapacks' files. */
    var layer: () -> RawData = { emptyMap() }

    override fun prepare(manager: ResourceManager, profiler: ProfilerFiller): Loaded {
        val errors = mutableListOf<String>()
        val raw = FOLDERS.associateWith { dir ->
            val converter = FileToIdConverter.json("${CobbleBoosters.MOD_ID}/$dir")
            converter.listMatchingResources(manager).mapNotNull { (file, resource) ->
                val id = converter.fileToId(file)
                try {
                    resource.openAsReader().use { id to JsonParser.parseReader(it) }
                } catch (e: Exception) {
                    errors += "bad JSON in $file: ${e.message}"
                    null
                }
            }.toMap()
        }
        val layer = layer()
        return build(raw, merge(raw, layer), errors, log = true, readErrors = errors.toList(), layer = layer)
    }

    /** [base] with [over] on top, folder by folder. */
    fun merge(base: RawData, over: RawData): RawData {
        if (over.isEmpty()) return base
        return (base.keys + over.keys).associateWith { f -> base[f].orEmpty() + over[f].orEmpty() }
    }

    /**
     * Builds data from [raw] (already merged). [errors] starts with any read errors. With [log], problems and a summary
     * go to the log, as on a datapack load.
     */
    fun build(
        datapacks: RawData,
        raw: RawData,
        errors: MutableList<String> = mutableListOf(),
        log: Boolean = false,
        readErrors: List<String> = errors.toList(),
        layer: RawData = emptyMap(),
    ): Loaded {
        fun read(dir: String) = raw[dir].orEmpty()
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

        if (log) {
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
        }
        return Loaded(set, economy, sync, errors.toList(), datapacks, raw, readErrors, layer)
    }

    override fun apply(loaded: Loaded, manager: ResourceManager, profiler: ProfilerFiller) {
        // An editor save while this reload was being prepared: build again with the layer as it is now.
        val now = layer()
        if (now !== loaded.layer) {
            install(rebuild(loaded.datapacks, loaded.readErrors, now))
        } else {
            install(loaded)
        }
    }

    /** Data from [datapacks] with the editor [layer] on top. */
    fun rebuild(datapacks: RawData, readErrors: List<String>, layer: RawData, log: Boolean = true): Loaded =
        build(datapacks, merge(datapacks, layer), readErrors.toMutableList(), log = log, readErrors = readErrors, layer = layer)

    /** Errors reading the current datapacks' files. */
    @Volatile
    var readErrors: List<String> = emptyList()
        private set

    /** Makes [loaded] the current data (a datapack load, or a live editor change). */
    fun install(loaded: Loaded) {
        datapackRaw = loaded.datapacks
        currentRaw = loaded.raw
        readErrors = loaded.readErrors
        data = loaded.set
        roller = CardRoller(loaded.set) { economy.cardForms }
        economy = loaded.economy
        economySync = loaded.sync
        loadErrors = loaded.errors
        // The display data (needs Cobblemon's species and the config) is rebuilt by CobbleBoosters.refreshDisplay,
        // on server start and after each reload.
    }
}
