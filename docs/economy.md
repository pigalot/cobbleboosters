# Economy reference

This page is for modpack and datapack makers. It covers the data behind dust, crafting, merging, trade-ups, grading, card finishes, meta cards and binder add-ons. How players use these is in [playing.md](playing.md). Data loading works as described in [data.md](data.md#how-data-loads).

Every crafting action has an `enabled` switch in `economy/default.json`; dusting is off when `dust.value` is left out. Binders get actions per binder with add-ons.

## Where each action is available

- **Card Workbench block:** every action that `economy/default.json` turns on. Add-ons put in the Apply tab go on the binder in the target slot.
- **A binder's Workshop:** the actions its add-ons unlock. The server setting `collection.workshop_without_addons` gives every binder all of them. With the Apply tab, add-ons go on that binder itself.
- **Card Cabinet block:** the collection only.

Dust is a balance per player, saved with the world. The Card Dust item (`cobbleboosters:card_dust`) is dust in item form, worth `dust.item_value` each, so it can be traded, sold in shops or given as a quest reward.

## What a card can have

Stored in the `cobbleboosters:card_status` component (missing means a plain card):

| Field | Values | Effect |
|---|---|---|
| `grade` | 0 (ungraded) or 1–10 | Effect values × grade multiplier; dust value × (1 + `grade_bonus` × grade). |
| `foil` | `""` or a finish id | Effect values × the finish's `multiplier`; turns on the card's foil effects; shine on the card. |
| `foil_effects` | extra effects | Rolled from pool entries with `"foil_only": true` when the card gets a finish. They only work while the card is foil. |
| `shiny` | true / false | Shiny model art; effect values × `shiny.multiplier`; dust × `dust.shiny_multiplier`. |
| `locked` | true / false | Can't be dusted, merged, traded up, rerolled or auto-dusted. Players toggle it by sneaking and using the card, or with the Lock button on the Grade and Apply tabs. |

An effect's value is its value from data (see [data.md](data.md#effects-effectnamejson)) × grade × foil × shiny multipliers, then the effect's cap and stacking rules apply as usual. Tooltips show the multiplied values. Perk levels are not multiplied. Trainer and item cards can be graded, foiled and made shiny too, but get no foil-only effects; only Pokémon cards roll a natural finish or shiny.

New cards (packs, drops, crafts) roll a natural finish and the shiny chance:
- **Finish:** each finish's `chance` for the card's rarity is tried in id order; the first hit wins.
- **Shiny:** `shiny.chance`, or always shiny when a shiny Pokémon drops its card and `shiny.from_shiny_catch` is on.

## Settings: `economy/default.json`

One file; a datapack replaces it by shipping the same path. A section that is missing or has `"enabled": false` is off. A value the mod doesn't know (a typo in `merge.keep` or `craft_pokedex.requires`, a `dust.kind_multiplier` key that isn't a card kind, an unknown rarity) is reported as a load error and ignored: the setting keeps its default, or the map leaves out that entry. The rest of the file still loads.

```json
{
  "dust": {
    "value": { "common": 5, "uncommon": 10, "rare": 25, "double_rare": 60, "illustration_rare": 120,
               "ultra_rare": 200, "special_illustration_rare": 400, "hyper_rare": 800 },
    "kind_multiplier": { "pokemon": 1.0, "trainer": 1.5, "item": 1.5, "meta": 2.0 },
    "grade_bonus": 0.1, "shiny_multiplier": 3.0, "item_value": 10
  },
  "craft_random":  { "enabled": true, "cost": 150, "pity": { "after": 25, "min_rarity": "double_rare" } },
  "craft_pokedex": { "enabled": true, "requires": "caught", "cost": { "common": 60, "uncommon": 120, "rare": 300, "double_rare": 700 } },
  "merge": { "enabled": true, "keep": "best_effects",
             "steps": { "common": { "count": 2, "dust": 10 }, "uncommon": { "count": 2, "dust": 25 },
                        "rare": { "count": 3, "dust": 60 }, "double_rare": { "count": 3, "dust": 150 } } },
  "trade_up": { "enabled": true, "dust": 0, "steps": { "common": 10, "uncommon": 8, "rare": 6, "double_rare": 5 } },
  "grading": {
    "enabled": true, "cost": 100,
    "odds": { "6": 20, "7": 30, "8": 25, "9": 18, "10": 7 },
    "multiplier": { "1": 0.9, "5": 1.0, "8": 1.1, "9": 1.15, "10": 1.25 },
    "upgrade": { "5": { "cost": 100, "success": 0.9 }, "6": { "cost": 100, "success": 0.9 }, "7": { "cost": 150, "success": 0.75 },
                 "8": { "cost": 250, "success": 0.6 }, "9": { "cost": 800, "success": 0.2 } }
  },
  "shiny": { "chance": 0.004, "from_shiny_catch": true, "multiplier": 1.1 },
  "auto_dust_duplicates": { "allowed": true, "keep": 1 }
}
```

| Setting | Meaning |
|---|---|
| `dust.value` | Dust for one card of each rarity. Cards of rarities not listed give nothing and are left alone. |
| `dust.kind_multiplier` | Per card kind: `pokemon`, `trainer`, `item`, `meta`. Kinds not listed use 1.0. |
| `dust.item_value` | Dust per Card Dust item; `0` turns dust items off. |
| `craft_random` | A random card of any species for `cost`. **Pity:** counted per player; after `after` crafts without `min_rarity` or better, the next is at least `min_rarity`. Without a known `min_rarity` there is no pity. |
| `craft_pokedex` | A card of a chosen species at a chosen rarity, priced per rarity (rarities not listed can't be chosen). `requires`: `caught` (the default) or `seen` in the player's Pokédex. Species rarity rules still apply. |
| `merge.steps` | Per rarity: how many copies of one species at that rarity (`count`) and the dust they cost for one card of the next rarity. |
| `merge.keep` | The merged card's effects: `best_effects` (the default: the strongest copy's effects at the new rarity's values, plus new picks if the new rarity has more), `reroll`, or `combine` (the different effects of all copies, up to the larger effect count of the two rarities). The result keeps a shiny or foil finish from any copy, but not a grade or lock. |
| `trade_up.steps` | Per rarity: how many Pokémon cards of that rarity (any species) give one random card of the next rarity. `dust`: extra cost. |
| `grading.odds` | Weights for the grade an ungraded card gets (empty: uniform 1–10). |
| `grading.multiplier` | Effect multiplier per grade: the value for the highest listed grade at or below the card's grade (1.0 below all). |
| `grading.upgrade` | Keyed by the *current* grade: the cost and chance to go up one. A failed roll keeps the grade (the dust is spent). |
| `auto_dust_duplicates` | `allowed`: whether players may turn auto-dust on (the Spares switch beside the inventory in the Workbench). Then a plain card going into the collection is dusted when the section already holds `keep` copies of that species at the same rarity or better. Locked, foil, shiny and graded cards are never auto-dusted. |
| `card_forms` | Groups of Cobblemon forms cards can come in (see below). Missing: every card is of the base form. |

### Card forms

```json
"card_forms": {
  "regional": { "forms": ["alola", "galar", "hisui", "paldea", "paldeacombat", "paldeablaze", "paldeaaqua"], "chance": 0.12, "effect_multiplier": 1.2 },
  "mega": { "forms": ["mega", "megax", "megay", "megaz", "mmega", "fmega", "primal"], "chance": 0.16, "min_rarity": "rare", "effect_multiplier": 1.2, "requires": "mega_showdown" },
  "gigantamax": { "forms": ["gmax", "lowkeygmax", "rapidstrikegmax", "eternamax"], "chance": 0.08, "min_rarity": "double_rare", "effect_multiplier": 1.3, "requires": "mega_showdown" }
}
```

A new card (from a booster, crafting, a trade-up, a trader) for a species that has forms in a group gets one of them with the group's `chance`, if its rarity is between the group's optional `min_rarity` and `max_rarity`. Groups are tried in order; the first that wins its roll decides. Forms are Cobblemon's form names in lower case without spaces or dashes, as Showdown writes them (`alola`, `galar`, `hisui`, `paldeacombat`, `mega`, `megax`, `gmax`, ...). A card a Pokémon drops is of that Pokémon's form when the form is in a group and the card's rarity is within that group's `min_rarity` and `max_rarity`; otherwise it is of the base form.

A form card shows the form's model and types, is named with the lang key `cobbleboosters.form.<form>` (`"Alolan %s"`), rolls its effects from the pools for the form's types, and its effects are worth `effect_multiplier` times as much. A card dropped by a Pokémon (capture, defeat, kill) is of that Pokémon's form when the form is in a group, and of the base form otherwise. Merging needs copies of the same form, and keeps it; auto-dust only counts copies of the same form. A form card counts as its species: only one card per species counts in a binder.

The defaults follow Cobblemon Cards: a 12% chance of a regional form, 20% stronger. A group with `requires` (a mod id, or a list that must all be installed) rolls no new cards when that mod isn't there; cards that already have its forms keep its multiplier. The `mega` and `gigantamax` groups require Mega Showdown, which adds the Mega, Primal and Gigantamax models; without it Cobblemon has those forms' data but no models, so the cards would show the base Pokémon. With it, a card from Rare up has a 16% chance to be a Mega (or Primal) form, 20% stronger, and from Double Rare up an 8% chance to be Gigantamax, 30% stronger (for species with those forms; groups are tried in order, so a Charizard card is Mega before it is Gigantamax). A few regional forms also have no model of their own yet (Hisuian Growlithe and Arcanine, the Galarian birds, Galarian Darumaka and Darmanitan); their cards show the base model with the form's name and types.

## Finishes: `foil/<name>.json`

```json
{ "name": "Holo", "multiplier": 1.1, "dust_multiplier": 2.0, "foil_effects": 1,
  "shine": "#B8E0FF", "pattern": "sweep", "chance": { "rare": 0.25, "double_rare": 0.5 } }
```

| Field | Meaning |
|---|---|
| `multiplier` / `dust_multiplier` | Effect values and dust value while the card has this finish. |
| `foil_effects` | How many foil-only effects to roll when a card gets this finish. |
| `chance` | Per rarity, the chance a newly made card has this finish. An unknown rarity is a load error and the finish is left out. |
| `shine` / `pattern` | The look: tint colour (hex, `"#RRGGBB"`), and which shine texture `textures/card/foil/<pattern>.png` to draw. Built in: `sweep` and `cosmos` (on the art), `reverse`, `etched` and `gold` (on the card body around the art). A resource pack can replace these or add patterns. |
| `placement` | Where the shine goes: `art` (the art window) or `body` (the card around it, under the plates and frame). Without it, `reverse`, `etched` and `gold` patterns go on the body and others on the art. |

Defaults: Holo, Reverse Holo, Cosmos Holo, Etched, Gold. Names can come from lang keys `cobbleboosters.foil.<ns>.<name>`.

**Foil-only effects:** add `"foil_only": true` to an `effect_pool` entry. Such entries are only rolled as foil effects, never as normal effects.

## Meta cards: `meta_card/<name>.json`

Consumable cards, used on another card in the Apply tab. They take the trainer card fields (`name`, `category`, `rarity`, `color`, `icon`, `weight`, `description`) plus:

```json
{
  "name": "Rare Candy Card", "rarity": "illustration_rare", "icon": "cobblemon:rare_candy", "weight": 6,
  "description": ["Raises a card's rarity one step, up to Ultra Rare."],
  "action": { "type": "rarity_up", "steps": 1, "targets": ["pokemon"], "max_rarity": "ultra_rare" },
  "dust_cost": 900
}
```

| `action` field | Meaning |
|---|---|
| `type` | `rarity_up` (Pokémon cards; effects move to the new rarity), `foil` (gives `foil`), `grade_up` (+`steps`, graded cards only), `reroll_effects` (Pokémon cards), `make_shiny`, `god_pack` (boosters: it opens as a god pack; needs `"targets": ["booster"]`). Anything else is a load error and the card is left out. |
| `steps` | For `rarity_up` / `grade_up` (default 1). Rarity stops at the top rarity and at `max_rarity`. |
| `foil` | The finish id for `foil`. |
| `targets` | What it works on: any of `pokemon`, `trainer`, `item` (default `pokemon`), or `booster` for `god_pack`. An unknown kind is a load error and the card is left out. |
| `min_rarity` / `max_rarity` | Rarity limits on the target card. |
| `requires_foil` / `requires_grade` | The target must already be foil / graded. |

- **Crafting:** `dust_cost` makes it craftable on the Craft tab. Leave it out for pack-only cards.
- **Boosters:** a `"kind": "meta"` slot gives meta cards (`meta_cards` lists ids; otherwise any, picked by `weight`). A booster that lists an unknown meta card is reported and left out.
- **Names:** from lang keys `cobbleboosters.meta_card.<ns>.<name>`.
- **Art:** the `icon` item on the special-art background, unless a resource pack supplies art (see [resource-packs.md](resource-packs.md#trainer-item-and-meta-cards)).

Defaults: Rare Candy Card, Holo Coat, Cosmos Coat, Grading Gem, Effect Shuffle, Shiny Charm Card and God Pack Charm (both pack only: the meta card slot of the Standard booster; the God Pack Charm is the rarest).

## Binder add-ons: `binder_addon/<name>.json`

```json
{ "name": "Card Press", "description": "Merge and trade up cards from the binder's Workshop.",
  "color": "#E08A3C", "unlocks": ["merge", "trade_up"], "min_tier": "iron" }
```

- **`unlocks`:** any of `collection`, `dust`, `craft`, `merge`, `trade_up`, `grade`, `apply`. Anything else is a load error and the add-on is left out.
- **`min_tier`:** the lowest binder tier (in config order) it can go on. Tiers come from the server config, not data, so this isn't checked at load: a tier the config doesn't have puts no limit on the add-on.
- **`color`:** hex, `"#RRGGBB"`. A colour that isn't hex is a load error, as it is in every data file.
- **The item:** `cobbleboosters:binder_addon[cobbleboosters:binder_addon="cobbleboosters:card_press"]`, tinted with `color`. The recipe is an ordinary datapack recipe with that component on the result:

  ```json
  { "type": "minecraft:crafting_shaped", "pattern": ["III", "IPI", "III"],
    "key": { "I": { "item": "minecraft:iron_ingot" }, "P": { "item": "minecraft:piston" } },
    "result": { "id": "cobbleboosters:binder_addon", "count": 1,
                "components": { "cobbleboosters:binder_addon": "cobbleboosters:card_press" } } }
  ```
- **Applying:** at a Card Workbench, put the binder in the Apply tab's left slot and the add-on in the right slot; or in a binder's Workshop that has the Apply tab, put the add-on in the right slot to fit it to that binder. Binder upgrades keep add-ons.

Defaults:

| Add-on | Unlocks | Minimum tier |
|---|---|---|
| Collection Link | Collection tab | any |
| Dust Pocket | Dust | any |
| Card Press | Merge, Trade-up | iron |
| Loupe | Grade, Apply | gold |
| Craft Kit | Craft | diamond |

## Commands

Dust, meta card and add-on commands are listed in [server.md](server.md#commands).
