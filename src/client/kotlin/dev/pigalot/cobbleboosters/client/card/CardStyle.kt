package dev.pigalot.cobbleboosters.client.card

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.pigalot.cobbleboosters.CobbleBoosters
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager

/** A rectangle in card pixels (the card is [CardStyle.width] x [CardStyle.height], y down). */
data class Rect(val x: Float, val y: Float, val w: Float, val h: Float)

/** Per-species camera for the 3D model art. File: `assets/<ns>/cobbleboosters/card_model/<species>.json`. */
data class ModelView(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationY: Float = 0f,
    val aspects: Set<String> = emptySet(),
)

/**
 * Everything about how cards look, from client resources, so resource packs can change all of it.
 *
 * Layout and colours: `assets/cobbleboosters/cobbleboosters/card_style.json` (the highest-priority pack wins).
 * Textures, all optional, found by naming convention (see docs/resource-packs.md):
 * - `textures/cobbleboosters/card_full/<species>[/<rarity>].png` in the species' namespace: whole card face
 * - `textures/cobbleboosters/card_art/<species>[/<rarity>].png` in the species' namespace: art window image
 * - `cobbleboosters:textures/card/frame/<rarity>.png` (else `default.png`, tinted with the rarity colour)
 * - `cobbleboosters:textures/card/background/<type>.png` (else `default.png`, tinted with the type colour)
 */
object CardStyle : SimpleSynchronousResourceReloadListener {
    private val ID = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "card_style")
    private val STYLE_FILE = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "cobbleboosters/card_style.json")

    /** Frame weight per rarity id path, as shipped; a style file adds to or overrides these. */
    private val DEFAULT_RARITY_FRAMES = mapOf(
        "common" to "thin",
        "uncommon" to "thin",
        "rare" to "thick",
        "double_rare" to "thick",
        "illustration_rare" to "studded",
        "ultra_rare" to "studded",
        "special_illustration_rare" to "studded",
        "hyper_rare" to "hyper",
    )

    private val DEFAULT_GRADE_BADGES = mapOf(1 to 0xC08850, 9 to 0xC8CCD4, 10 to 0xE8B93A)

    private val DEFAULT_TYPE_COLORS = mapOf(
        "normal" to 0xA8A77A, "fire" to 0xEE8130, "water" to 0x6390F0, "grass" to 0x7AC74C, "electric" to 0xF7D02C,
        "ice" to 0x96D9D6, "fighting" to 0xC22E28, "poison" to 0xA33EA1, "ground" to 0xE2BF65, "flying" to 0xA98FF3,
        "psychic" to 0xF95587, "bug" to 0xA6B91A, "rock" to 0xB6A136, "ghost" to 0x735797, "dragon" to 0x6F35FC,
        "dark" to 0x705746, "steel" to 0xB7B7CE, "fairy" to 0xD685AD,
    )

    var width = 64f
        private set
    var height = 88f
        private set
    var art = Rect(6f, 13f, 52f, 40f)
        private set
    var name = Rect(8f, 3f, 48f, 10f)
        private set
    var info = Rect(7f, 56f, 50f, 25f)
        private set
    var textColor = 0xF4F4F4
        private set

    /** Grade badge tint by lowest grade: the highest entry not above a card's grade wins (10 gold, 9 silver, else bronze). */
    var gradeBadges: Map<Int, Int> = DEFAULT_GRADE_BADGES
        private set(value) {
            field = value
            badgeSteps = value.entries.sortedByDescending { it.key }.map { it.key to it.value }
        }

    /** [gradeBadges] highest grade first, so a lookup is a short scan with no allocation (it runs per card per frame). */
    private var badgeSteps: List<Pair<Int, Int>> = DEFAULT_GRADE_BADGES.entries.sortedByDescending { it.key }.map { it.key to it.value }

    fun gradeBadgeColor(grade: Int): Int {
        for ((from, color) in badgeSteps) if (grade >= from) return color
        return badgeSteps.lastOrNull()?.second ?: 0xC08850
    }

    /** Frame weight per rarity (rarity id path -> `textures/card/frame/<weight>.png`); unlisted: `default`. */
    var rarityFrames: Map<String, String> = DEFAULT_RARITY_FRAMES
        private set
    var modelScale = 1f
        private set
    var typeColors: Map<String, Int> = DEFAULT_TYPE_COLORS
        private set
    var boosterWidth = 48f
        private set
    var boosterHeight = 80f
        private set
    var boosterArt = Rect(4f, 26f, 40f, 31f)
        private set

    private var manager: ResourceManager? = null
    private val exists = HashMap<ResourceLocation, Boolean>()
    private val views = HashMap<ResourceLocation, ModelView>()

    override fun getFabricId() = ID

    override fun onResourceManagerReload(manager: ResourceManager) {
        this.manager = manager
        exists.clear()
        resolved.clear()
        views.clear()
        ModelArtBaker.clear()
        CardFaceBaker.clear()
        reset()
        manager.getResource(STYLE_FILE).ifPresent { res ->
            try {
                res.openAsReader().use { apply(JsonParser.parseReader(it).asJsonObject) }
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Bad card style {}: {}", STYLE_FILE, e.message)
            }
        }
    }

    private fun reset() {
        width = 64f
        height = 88f
        art = Rect(6f, 13f, 52f, 40f)
        name = Rect(8f, 3f, 48f, 10f)
        info = Rect(7f, 56f, 50f, 25f)
        textColor = 0xF4F4F4
        gradeBadges = DEFAULT_GRADE_BADGES
        rarityFrames = DEFAULT_RARITY_FRAMES
        modelScale = 1f
        typeColors = DEFAULT_TYPE_COLORS
        boosterWidth = 48f
        boosterHeight = 80f
        boosterArt = Rect(4f, 26f, 40f, 31f)
    }

    private fun apply(o: JsonObject) {
        o.get("width")?.let { width = it.asFloat }
        o.get("height")?.let { height = it.asFloat }
        fun rect(key: String) = o.getAsJsonArray(key)?.let { a -> Rect(a[0].asFloat, a[1].asFloat, a[2].asFloat, a[3].asFloat) }
        rect("art")?.let { art = it }
        rect("name")?.let { name = it }
        rect("info")?.let { info = it }
        o.get("text_color")?.let { textColor = color(it.asString) }
        o.getAsJsonObject("grade_badges")?.let { gb -> gradeBadges = gb.entrySet().associate { (k, v) -> k.toInt() to color(v.asString) } }
        // Like type_colors, a pack only lists the rarities it changes.
        o.getAsJsonObject("rarity_frames")?.let { rf -> rarityFrames = DEFAULT_RARITY_FRAMES + rf.entrySet().associate { (k, v) -> k to v.asString } }
        o.get("model_scale")?.let { modelScale = it.asFloat }
        o.getAsJsonArray("booster_size")?.let {
            boosterWidth = it[0].asFloat
            boosterHeight = it[1].asFloat
        }
        rect("booster_art")?.let { boosterArt = it }
        o.getAsJsonObject("type_colors")?.let { tc ->
            typeColors = DEFAULT_TYPE_COLORS + tc.entrySet().associate { (k, v) -> k.lowercase() to color(v.asString) }
        }
    }

    private fun color(s: String) = s.removePrefix("#").toInt(16)

    fun has(texture: ResourceLocation): Boolean =
        exists.getOrPut(texture) { manager?.getResource(texture)?.isPresent ?: false }

    private fun firstExisting(vararg candidates: ResourceLocation) = candidates.firstOrNull(::has)

    /**
     * Texture lookups by what they are for (kind, species, rarity...), so drawing a card doesn't build and check the
     * same resource ids every frame. Cleared on resource reload, with [exists].
     */
    private val resolved = HashMap<Any, Any>()
    private val NOTHING = Any()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> memo(key: Any, compute: () -> T?): T? {
        val v = resolved.getOrPut(key) { compute() ?: NOTHING }
        return if (v === NOTHING) null else v as T
    }

    private data class Lookup(val what: String, val a: Any?, val b: Any? = null)

    private fun speciesTexture(kind: String, species: ResourceLocation, rarity: ResourceLocation): ResourceLocation? =
        firstExisting(
            ResourceLocation.fromNamespaceAndPath(species.namespace, "textures/cobbleboosters/$kind/${species.path}/${rarity.path}.png"),
            ResourceLocation.fromNamespaceAndPath(species.namespace, "textures/cobbleboosters/$kind/${species.path}.png"),
        )

    /** A whole-card image that replaces the drawn card for this species (and rarity), if a pack has one. */
    fun fullCard(species: ResourceLocation, rarity: ResourceLocation): ResourceLocation? =
        memo(Lookup("card_full", species, rarity)) { speciesTexture("card_full", species, rarity) }

    /** An image for the art window, if a pack has one; otherwise the 3D model is drawn. */
    fun artImage(species: ResourceLocation, rarity: ResourceLocation): ResourceLocation? =
        memo(Lookup("card_art", species, rarity)) { speciesTexture("card_art", species, rarity) }

    /**
     * Frame texture and whether to tint it with the rarity colour. A pack's own `frame/<rarity>.png` is used as is;
     * otherwise the rarity's frame weight from [rarityFrames] (thin, thick, studded, hyper), tinted.
     */
    fun frame(rarity: ResourceLocation): Pair<ResourceLocation, Boolean> = memo(Lookup("frame", rarity)) { findFrame(rarity) }!!

    private fun findFrame(rarity: ResourceLocation): Pair<ResourceLocation, Boolean> {
        val specific = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/frame/${rarity.path}.png")
        if (has(specific)) return specific to false
        val weight = rarityFrames[rarity.path] ?: return FRAME_DEFAULT to true
        val tex = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/frame/$weight.png")
        return (if (has(tex)) tex else FRAME_DEFAULT) to true
    }

    /** An untinted overlay drawn over the frame (`frame/<weight>_overlay.png`), if the rarity's weight has one. */
    fun frameOverlay(rarity: ResourceLocation): ResourceLocation? = memo(Lookup("frame_overlay", rarity)) {
        rarityFrames[rarity.path]?.let { weight ->
            ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/frame/${weight}_overlay.png").takeIf(::has)
        }
    }

    /** Background texture and whether to tint it (only the default background is tinted). */
    fun background(type: String?): Pair<ResourceLocation, Boolean> = memo(Lookup("background", type)) { findBackground(type) }!!

    private fun findBackground(type: String?): Pair<ResourceLocation, Boolean> {
        if (type != null) {
            val specific = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/background/$type.png")
            if (has(specific)) return specific to false
        }
        return BACKGROUND_DEFAULT to true
    }

    fun modelView(species: ResourceLocation): ModelView = views.getOrPut(species) {
        val file = ResourceLocation.fromNamespaceAndPath(species.namespace, "cobbleboosters/card_model/${species.path}.json")
        manager?.getResource(file)?.map { res ->
            try {
                res.openAsReader().use { r ->
                    val o = JsonParser.parseReader(r).asJsonObject
                    ModelView(
                        scale = o.get("scale")?.asFloat ?: 1f,
                        offsetX = o.get("offset_x")?.asFloat ?: 0f,
                        offsetY = o.get("offset_y")?.asFloat ?: 0f,
                        rotationY = o.get("rotation_y")?.asFloat ?: 0f,
                        aspects = o.getAsJsonArray("aspects")?.map { it.asString }?.toSet() ?: emptySet(),
                    )
                }
            } catch (e: Exception) {
                CobbleBoosters.LOGGER.error("Bad card model view {}: {}", file, e.message)
                ModelView()
            }
        }?.orElse(null) ?: ModelView()
    }

    /**
     * A trainer/item card's whole-face image: `<ns>:textures/cobbleboosters/trainer_full/<name>.png`
     * (item cards: `item_full/`).
     */
    fun trainerFull(trainer: ResourceLocation, kind: String = "trainer"): ResourceLocation? = memo(Lookup("${kind}_full", trainer)) {
        ResourceLocation.fromNamespaceAndPath(trainer.namespace, "textures/cobbleboosters/${kind}_full/${trainer.path}.png").takeIf(::has)
    }

    /** Art-window image: `<ns>:textures/cobbleboosters/trainer_art/<name>.png` (item cards: `item_art/`), else its icon item. */
    fun trainerArt(trainer: ResourceLocation, kind: String = "trainer"): ResourceLocation? = memo(Lookup("${kind}_art", trainer)) {
        ResourceLocation.fromNamespaceAndPath(trainer.namespace, "textures/cobbleboosters/${kind}_art/${trainer.path}.png").takeIf(::has)
    }

    /**
     * Background: `cobbleboosters:textures/card/trainer/<name>.png` (item cards: `card/item/`), not tinted;
     * else that folder's `default.png`, tinted with the card's colour.
     */
    fun trainerBackground(trainer: ResourceLocation, kind: String = "trainer"): Pair<ResourceLocation, Boolean> =
        memo(Lookup("${kind}_background", trainer)) { findTrainerBackground(trainer, kind) }!!

    private fun findTrainerBackground(trainer: ResourceLocation, kind: String): Pair<ResourceLocation, Boolean> {
        val specific = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/$kind/${trainer.path}.png")
        return if (has(specific)) {
            specific to false
        } else {
            ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/$kind/default.png") to
                (kind != "meta") // meta: special art colours
        }
    }

    /** A pack's own image (whole face), if a resource pack has one: `<ns>:textures/cobbleboosters/booster/<name>.png`. */
    fun boosterImage(booster: ResourceLocation): ResourceLocation? = memo(Lookup("booster", booster)) {
        ResourceLocation.fromNamespaceAndPath(booster.namespace, "textures/cobbleboosters/booster/${booster.path}.png").takeIf(::has)
    }

    val BOOSTER_WRAPPER: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/booster/wrapper.png")
    val BOOSTER_OVERLAY: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/booster/overlay.png")
    val BACK: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/back.png")
    val PLATES: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/plates.png")
    val BADGE: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/badge.png")
    val LOCK: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/lock.png")
    val SPARKLE: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/sparkle.png")
    val KIND_TRAINER: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/kind_trainer.png")
    val KIND_ITEM: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/kind_item.png")
    val KIND_META: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/kind_meta.png")
    val SOLID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/solid.png")
    val FRAME_DEFAULT: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/frame/default.png")
    val BACKGROUND_DEFAULT: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobbleBoosters.MOD_ID, "textures/card/background/default.png")
}
