package dev.pigalot.cobbleboosters.client

import dev.pigalot.cobbleboosters.card.CardEffect
import dev.pigalot.cobbleboosters.collection.BinderSummaryPayload
import dev.pigalot.cobbleboosters.collection.CollectionChunkPayload
import dev.pigalot.cobbleboosters.collection.CollectionDeltaPayload
import dev.pigalot.cobbleboosters.collection.CollectionInfoPayload
import dev.pigalot.cobbleboosters.collection.CollectionMirror
import dev.pigalot.cobbleboosters.data.CardDisplayRegistry
import dev.pigalot.cobbleboosters.registry.ModComponents
import net.minecraft.world.item.ItemStack

/** Latest collection contents and binder summary from the server, plus the Collection tab's filters. */
object ClientCollection {
    /** What the screens read: both sections, the team name and the two limits. */
    class Contents(val personal: List<ItemStack>, val team: List<ItemStack>, val teamName: String, val limits: List<Int>)

    private val personalMirror = CollectionMirror()
    private val teamMirror = CollectionMirror()
    private var info = CollectionInfoPayload("", listOf(0, 0))

    val contents: Contents get() = Contents(personalMirror.items, teamMirror.items, info.teamName, info.limits)

    fun onInfo(payload: CollectionInfoPayload) {
        info = payload
    }

    /** Returns false when the copy is out of step and a resync should be requested. */
    fun onChunk(payload: CollectionChunkPayload) = (if (payload.team) teamMirror else personalMirror).accept(payload)

    fun onDelta(payload: CollectionDeltaPayload) = (if (payload.team) teamMirror else personalMirror).accept(payload)

    /** Forget everything (on disconnect), so nothing from one server shows on the next. */
    fun reset() {
        personalMirror.clear()
        teamMirror.clear()
        info = CollectionInfoPayload("", listOf(0, 0))
        summary = BinderSummaryPayload(emptyList(), listOf(0, 0, 0, 0, 0, 0, 0, 0))
        filterCache = null
        search = ""
        kind = Kind.ALL
        minRarity = -1
        effect = EffectGroup.ANY
        sort = Sort.RARITY
        page = 0
    }
    var summary = BinderSummaryPayload(emptyList(), listOf(0, 0, 0, 0, 0, 0, 0, 0))

    enum class Kind(val label: String) { ALL("All"), POKEMON("Pokémon"), TRAINER("Trainer"), ITEM("Item") }

    enum class Sort(val label: String) { RARITY("Rarity"), NAME("Name"), NEWEST("Newest") }

    /** "Has effect" filter: groups of effect types. */
    enum class EffectGroup(val label: String, val types: Set<String>) {
        ANY("Any", emptySet()),
        CATCH("Catch rate", setOf("catch_rate")),
        SHINY("Shiny", setOf("shiny_chance")),
        EXP("EXP", setOf("experience", "pokemon_experience", "exp_share")),
        LURE("Lures", setOf("spawn_lure")),
        DROPS("Card drops", setOf("card_drop_chance", "card_drop_luck")),
        POTIONS("Potions", setOf("mob_effect")),
        STATS("Player stats", setOf("attribute")),
        BATTLE("Battle", setOf("battle")),
        TRAINING("Training", setOf("ev_gain", "friendship_gain")),
        COSMETIC("Cosmetic", setOf("cosmetic")),
    }

    var search = ""
    var kind = Kind.ALL
    var minRarity = -1 // index into the rarity list, -1 = any
    var effect = EffectGroup.ANY
    var sort = Sort.RARITY
    var page = 0

    fun effectsOf(stack: ItemStack): List<CardEffect> =
        stack.get(ModComponents.CARD)?.effects
            ?: stack.get(ModComponents.TRAINER_CARD)?.effects
            ?: stack.get(ModComponents.ITEM_CARD)?.effects
            ?: emptyList()

    /** Effect type names an effect counts as for the filters; a perk counts as each of the effects it gives. */
    private fun typesOf(e: CardEffect): List<String> {
        CardDisplayRegistry.perk(e.effect)?.let { perk ->
            return perk.levels.flatten().mapNotNull { CardDisplayRegistry.effect(it.effect)?.type?.path }.distinct()
        }
        return listOfNotNull(CardDisplayRegistry.effect(e.effect)?.type?.path)
    }

    private fun rarityOf(stack: ItemStack) =
        stack.get(ModComponents.CARD)?.rarity ?: stack.get(ModComponents.TRAINER_CARD)?.rarity ?: stack.get(ModComponents.ITEM_CARD)?.rarity

    fun rarityOrder(stack: ItemStack) = rarityOf(stack)?.let { CardDisplayRegistry.rarity(it)?.order } ?: -1

    /** Entries of a section after filters and sort, with their index in the server list (for take requests). */
    /**
     * Goes up whenever the server sends new display or economy data (join, /reload), so anything cached from that
     * data (filters, labels, screen backgrounds) is worked out again.
     */
    @Volatile
    var dataRevision = 0

    private data class FilterKey(
        val data: Int,
        val team: Boolean,
        val version: Int,
        val search: String,
        val kind: Kind,
        val minRarity: Int,
        val effect: EffectGroup,
        val sort: Sort
    )

    private var filterCache: Pair<FilterKey, List<Pair<Int, ItemStack>>>? = null

    /** Entries of a section after filters and sort. Cached: screens call this every frame. */
    fun filtered(team: Boolean): List<Pair<Int, ItemStack>> {
        val key = FilterKey(dataRevision, team, (if (team) teamMirror else personalMirror).version, search, kind, minRarity, effect, sort)
        filterCache?.let { (k, v) -> if (k == key) return v }
        return computeFiltered(team).also { filterCache = key to it }
    }

    private fun computeFiltered(team: Boolean): List<Pair<Int, ItemStack>> {
        val list = if (team) teamMirror.items else personalMirror.items
        val query = search.trim().lowercase()
        val rarities = CardDisplayRegistry.current.rarities.sortedBy { it.order }
        val minOrder = rarities.getOrNull(minRarity)?.order
        val result = list.withIndex().filter { (_, stack) ->
            val kindOk = when (kind) {
                Kind.ALL -> true
                Kind.POKEMON -> stack.has(ModComponents.CARD)
                Kind.TRAINER -> stack.has(ModComponents.TRAINER_CARD)
                Kind.ITEM -> stack.has(ModComponents.ITEM_CARD)
            }
            if (!kindOk) return@filter false
            if (minOrder != null && rarityOrder(stack) < minOrder) return@filter false
            val effects = effectsOf(stack)
            if (effect != EffectGroup.ANY &&
                effects.none { e -> typesOf(e).any { it in effect.types } }
            ) {
                return@filter false
            }
            if (query.isEmpty()) return@filter true
            stack.hoverName.string.lowercase().contains(query) ||
                effects.any { CardDisplayRegistry.effectLine(it.effect, it.value).string.lowercase().contains(query) }
        }.map { it.index to it.value }
        return when (sort) {
            Sort.RARITY -> result.sortedWith(compareByDescending<Pair<Int, ItemStack>> { rarityOrder(it.second) }.thenBy { it.second.hoverName.string })
            Sort.NAME -> result.sortedBy { it.second.hoverName.string }
            Sort.NEWEST -> result.sortedByDescending { it.first }
        }
    }

    fun nextRarity(): String {
        val rarities = CardDisplayRegistry.current.rarities.sortedBy { it.order }
        minRarity = if (minRarity + 1 >= rarities.size) -1 else minRarity + 1
        return rarityLabel()
    }

    private var rarityLabelCache: Triple<Int, Int, String>? = null

    /** The rarity filter's label, e.g. "Rare+". Cached: drawn every frame. */
    fun rarityLabel(): String {
        rarityLabelCache?.let { (rev, min, text) -> if (rev == dataRevision && min == minRarity) return text }
        val r = CardDisplayRegistry.current.rarities.sortedBy { it.order }.getOrNull(minRarity)
        val text = if (r == null) "Any" else CardDisplayRegistry.rarityName(r.id).string + "+"
        rarityLabelCache = Triple(dataRevision, minRarity, text)
        return text
    }
}
