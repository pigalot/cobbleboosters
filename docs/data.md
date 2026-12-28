# Card data reference

This page is for modpack and datapack makers. It describes every JSON file that defines cards, effects, boosters and card drops. Dust, crafting, grading, finishes, meta cards and binder add-ons are in [economy.md](economy.md). Server settings are in [server.md](server.md). **Every id the mod ships** (all effects with their names, types, values and caps, perks, pools, boosters, cards, finishes) is listed in [reference.md](reference.md).

## How data loads

Files live in a datapack under `data/<namespace>/cobbleboosters/<folder>/<name>.json`. The mod's own files are in [`src/main/resources/data/cobbleboosters/cobbleboosters/`](../src/main/resources/data/cobbleboosters/cobbleboosters/); copy one of them as a starting point.

- To change a default, put a file at the same path in your datapack. To add something, use any namespace.
- An id written without a namespace (`"rare"`, `"luck"`) means `cobbleboosters:`. Species ids without one mean `cobblemon:`.
- Run `/reload` after editing. A file with a mistake is skipped and the reason is logged as `Card data: <folder> <id>: <problem>`; everything else still loads.
- `/cobbleboosters pools <species>` shows what a species can roll at each rarity, so you can check your edits.
- Any file, and any effect pool entry, can say `"requires": ["farmersdelight"]` (mod ids, or one string). Without those mods it is left out quietly, and so is anything that uses it: pool entries, perks, trainer and item cards. The log lists what was left out. The mod's effects from other mods (potions from Farmer's Delight, Farm & Charm, Frostiful, Tough As Nails, Wintertide, Seasons Greetings, Artifacts, APS Plants and Ranged Weapon API; attributes from Artifacts and Thermoo) use this, so they only appear in packs that have those mods.

### Changing the defaults

Everything the mod ships can be changed without touching the jar:

| To... | Do this |
|---|---|
| Change a shipped file (an effect's value or cap, a booster, a pool, a card) | Put a file at the same path in a datapack (`data/cobbleboosters/cobbleboosters/effect/luck.json`). It replaces the shipped file entirely, so copy the original and edit it. |
| Switch a shipped file off | Override it with `{ "disabled": true }`. Works for every folder here and in [economy.md](economy.md). Anything that uses it (pool entries, cards) is left out quietly. |
| Stop an effect appearing on new cards but keep it working on old ones | Override the pools that list it without that entry ([reference.md](reference.md#effects) shows which pools). |
| Retire an effect, card or booster players already own | A `remap` file ([below](#retiring-ids-remapnamejson)). |
| Change dust, crafting, merging, grading, shiny, card forms | Override `economy/default.json` (one file: copy it whole). A section with `"enabled": false` is off. |
| Turn off chest boosters, trader offers, NPC battle boosters | Override the file with `"chance": 0` (or `"rolls": 0` for trader offers), or `"disabled": true`. |
| Change how Cobblemon Cards items convert | Override `legacy/cobblemon_cards.json` ([migration.md](migration.md)). |
| Change binder tiers, stacking, perks, lures, collection limits, item card limits | The server config `config/cobbleboosters.json` ([server.md](server.md)). |
| Change card art, frames, foils, booster art | A resource pack ([resource-packs.md](resource-packs.md)). |

Run `/reload` after a datapack change. A mistake in a file is logged (`Card data: ...`) and only that file, or that entry, is left out.

Effect values are fixed by data, not rolled: two cards with the same effect, rarity, grade and finish always have the same value. A card stores which effects it has; their values are looked up from the effect files, so changing a value applies to cards players already have.

## Rarities: `rarity/<name>.json`

```json
{ "order": 2, "symbol": "★", "color": "#4FA3E0", "weight": 1200, "effect_rolls": 2, "effect_scale": 1.5 }
```

| Field | Meaning |
|---|---|
| `order` | Required. Rank from common (low) to rare (high). `min_rarity` and `max_rarity` everywhere compare this. |
| `weight` | Chance of this rarity when a card's rarity is rolled, relative to the others. `0` (the default) means it is never rolled, only given by boosters that ask for it, merges, meta cards or commands. |
| `effect_rolls` | How many different effects a card of this rarity gets (default 1). `effect_scale` defaults to 1.0. |
| `effect_scale` | Multiplies an effect's `value` on cards of this rarity. |
| `perk_level` | The level of a perk on a card of this rarity (default 1), up to the perk's `max_level`. The defaults: Common and Uncommon 1, Rare and Double Rare 2, Illustration and Ultra Rare 3, Special Illustration Rare 4, Hyper Rare 5. |
| `color`, `symbol` | Frame colour and the symbol printed on the card. |
| `set_weight` | How much a card of this rarity counts towards a set's rarity score (default 1; see [Sets](#sets-setnamejson)). The defaults go from 1 for Common up to 4 for Hyper Rare. |
| `reveal` | How the booster reveal shows a card of this rarity: `none` (default), `glow` (a short pause and a glow in the rarity colour) or `pulse` (the same with a pulsing outer glow). The defaults: Rare to Illustration Rare glow, Ultra Rare and up pulse. |

The name comes from the lang key `cobbleboosters.rarity.<namespace>.<name>`.

The defaults are Common, Uncommon, Rare, Double Rare, Illustration Rare, Ultra Rare, Special Illustration Rare and Hyper Rare.

## Effects: `effect/<name>.json`

An effect file says what an effect does. Pools and cards then refer to it by id.

```json
{ "type": "cobbleboosters:attribute", "attribute": "minecraft:generic.movement_speed",
  "operation": "add_multiplied_base", "format": "percent", "cap": 0.25, "value": 0.02 }
```

| Field | Meaning |
|---|---|
| `type` | What the effect does; see the tables below. |
| `format` | How the value is shown: `percent` shows 0.05 as "+5%", `flat` (the default) shows "+0.05". |
| `value` | The effect's value on a card of a rarity with `effect_scale` 1. On other rarities it is multiplied by their `effect_scale`, then rounded to `step`. Needed for an effect in a pool (or `values`); effects only used by trainer cards, item cards or perks can leave it out, since those give their own values. |
| `values` | Optional fixed values for particular rarities, overriding `value`, for example `{ "ultra_rare": 0.5 }`. With only `values`, other rarities can't have the effect. |
| `step` | Optional rounding step. Default 0.0025 (0.25%) for `percent`, 0.05 for `flat`. |
| `cap` | The most all of a binder's cards together can give, by absolute value. Negative totals are capped too. |
| `stacking` | Optional `{ "max_cards": 5, "falloff": 0.85 }`. Overrides the server's `stacking` setting for this effect (see [server.md](server.md#stacking)). |
| `elemental_type` | Optional, for every player effect type except `attribute`, `mob_effect`, `fishing_lure`, `gear_repair`, `magnet`, `bait` and the curse types (`binder_lock`, `throw_power`, `rain_damage`, `storm_lightning`): only counts for Pokémon of that type (the one caught, spawned, defeated or gaining EXP). |
| `set` | Optional. Ties the effect to a card set: it does nothing until the player reaches a level of that set. See [Set-gated effects](#set-gated-effects). |
| `curse` | Optional, default false. Marks the effect as a curse: the card shows it in red. Curses are meant to be bad, so give them negative values where that applies. |

The text on the card is the lang key `cobbleboosters.effect.<namespace>.<name>`, with `%s` where the value goes, for example `"%s Fire Catch Rate"`.

### Player effects

These come from Pokémon cards and trainer cards in the worn binder.

| Type | Extra fields | Effect of the total |
|---|---|---|
| `cobbleboosters:attribute` | `attribute` (any attribute id), `operation` (`add_value`, `add_multiplied_base`, `add_multiplied_total`) | An attribute modifier on the player. |
| `cobbleboosters:mob_effect` | `effect` (a mob effect id) | A potion effect while the binder is worn. The total, rounded down, is the level: 1.0 is level I, 2.0 is level II. If the effect goes away early (milk, a totem, `/effect clear`) it comes back after a minute. Absorption is given once and not topped up: when its hearts are used up it comes back after a minute; switching potions off and on again doesn't skip that wait, or give a fresh Absorption. |
| `cobbleboosters:catch_rate` | | Catch rate × (1 + total) for the Pokémon being caught. |
| `cobbleboosters:shiny_chance` | | Shiny odds × (1 + total) for Pokémon that Cobblemon spawns for the player. |
| `cobbleboosters:experience` | | EXP gained by the player's Pokémon × (1 + total). |
| `cobbleboosters:spawn_lure` | | Chance per lure attempt to spawn a wild Pokémon nearby. Timing and limits are server config. Lured Pokémon carry the entity tag `cobbleboosters_lured`, and the luring player's UUID in their persistent data (`cobbleboosters_lured_for`), for commands and other mods. Until caught they also have the aspect `cobbleboosters_lured`, which shows a card icon on their name tag. |
| `cobbleboosters:card_drop_chance` | optional `trigger` | Card drop chance × (1 + total); see [card drops](#card-drops-card_dropnamejson). |
| `cobbleboosters:card_drop_luck` | optional `trigger` | Pushes dropped cards towards higher rarities: each rarity's weight × (1 + total) per rank above the lowest. |
| `cobbleboosters:wild_size` | `scale` (required, e.g. 1.5) | Chance that a wild Pokémon spawned for the player is that size. All size effects share one roll, split by their chances. Alpha Pokémon, and Pokémon a spawn already sized on purpose, keep their size. Ships as Giant (1.5) and Tiny (0.75, the smallest size Cobblemon still lets you ride). |
| `cobbleboosters:wild_level` | | Levels added to a wild Pokémon spawned for the player (negative: taken away), between 1 and Cobblemon's max level. It shifts the level range the spawn picks from before the Pokémon is made, so its moves are those of its level. Spawns whose data sets a single level, moves or a moveset builder are left alone. It applies to players' natural spawns (habitat block influences included), Poké Rod and Poké Snack spawns and lure spawns; spawners of other mods (and a habitat block running its own spawner) don't get it. Ships as Humongo (+) and Teensy (-), as Cobblemon Cards Plus had them, each capped at 10 levels. |
| `cobbleboosters:lure_rarity` | | Makes the player's lure spawns rarer: Cobblemon's spawn buckets above common get their weight × (1 + total) per step (uncommon 1, rare 2, ultra-rare 3). Only lure spawns; natural spawning is never changed. With `elemental_type`, counts when a lure of that type fires. Untyped and typed together are capped at 1. Ships as Rare Lure (Plus called it Atypical). |
| `cobbleboosters:hidden_ability` | | Chance that a wild Pokémon spawned for the player has its hidden ability. |
| `cobbleboosters:perfect_ivs` | optional `count` (default 1) | Chance that a wild Pokémon spawned for the player gets 31 IVs in `count` random stats. |
| `cobbleboosters:wild_drops` | | Extra rolls of a defeated wild Pokémon's drops: 0.3 is a 30% chance of one more roll, 1.3 one more plus a 30% chance of another. Counts for battles the player wins and Pokémon they kill directly (Cobblemon credits no player for arrow or pet kills). |
| `cobbleboosters:fishing_lure` | | Added to a Poké Rod's lure level on each cast, so bites come sooner (a fraction is a chance of one more level). Each level is strong: +1 roughly halves the wait. |
| `cobbleboosters:gear_repair` | | Durability points a minute restored to worn armour, the off hand (when not in use) and hotbar items other than the one in hand, the most damaged first. The item in hand is left alone so mining isn't interrupted. |
| `cobbleboosters:magnet` | | Items and experience orbs within this many blocks drift to the player (up to 16; between two magnet players, to the nearer). Sneaking pauses it, and your own dropped items come back once they can be picked up (2 seconds) unless you sneak. Items another nearby player threw, or that can't be picked up yet, are left alone. Ships on the Magnet Collector trainer card. |
| `cobbleboosters:power_spot` | | Mega Showdown only: the player counts as near a Power Spot, so their Pokémon can Dynamax anywhere (they still need a Dynamax Band or Omni Ring, and Mega Showdown's `dynamax` setting must be on; with its `dynamaxAnywhere` on, the cards add nothing). Any value above 0 turns it on. Ships as `power_spot`, on the Power Spot trainer card and the Wild Area Badge team badge (which gives it to the wearer's online team); all three load only with Mega Showdown installed. |
| `cobbleboosters:bait` | `bait`, `subcategory`, optional `card_value`, `chance` or `amount` | A Cobblemon Poké Snack effect on the player's lure spawns, applied by Cobblemon's own bait code. `bait` is one of `cobblemon:ev`, `egg_group`, `typing`, `nature`, `iv`, `gender_chance`, `level_raise`, `shiny_reroll`, `ha_chance`, `alpha_chance`, `mark_chance`, `friendship`, `size`, `drops_reroll` (rarity is the `lure_rarity` effect; bite time and species are Poké Rod only). `subcategory` is written as in Cobblemon's berry files: a stat (`hp`, `atk`, `def`, `spa`, `spd`, `spe`) for `ev`, `iv` (`cobblemon:spd`) and `nature` (not `hp`); `cobblemon:female` or `cobblemon:male` for `gender_chance`; an egg group (`water_1`) or a type (`fire`). It is checked at load, as a typo would stop lure spawns. `card_value` `chance` (the default): the card's value is the effect's chance and `amount` its value; `value`: the card's value is the effect's value and `chance` its chance. What the numbers do, per bait: `ev`, `egg_group`, `typing` are filters, on whenever the card is (chance is ignored); `amount` multiplies the spawn weight of matching Pokémon for `egg_group` and `typing`, and an EV lure leaves out every Pokémon that doesn't give that EV. Only one EV lure and one typing effect count (the strongest). `nature`, `gender_chance`, `alpha_chance`, `ha_chance` use only the chance. `iv`, `level_raise`, `friendship` add their value; `shiny_reroll` and `size` follow Cobblemon's snack rules. An Alpha's level is matched to the player's party, as Cobblemon does. Filters can leave a lure attempt nothing to spawn where no Pokémon fits; the lure tries a few spots first. Only lure spawns: natural spawns are never changed. Ships as: `lure_ev_<stat>`, `lure_egg_<group>` (that egg group 3x the weight), `lure_nature_<stat>`, `lure_iv_<stat>`, `lure_female`, `lure_male`, `lure_alpha` and `lure_friendship`; none are in the shipped pools. |
| `cobbleboosters:binder_lock` | | Curse: a card with this effect (value above 0) can't be taken out of a binder once it is in one. It binds the card to its binder, not the curse to the player: taking the binder off ends the card's effects. Only works as a card effect, not in a perk. |
| `cobbleboosters:throw_power` | | Speed of the player's thrown Poké Balls × (1 + total), between 0.1 and 3. Negative for a curse. |
| `cobbleboosters:rain_damage` | | Curse: damage a second while the player stands in rain. |
| `cobbleboosters:storm_lightning` | | Curse: chance a minute, while a thunderstorm rains on the player, of lightning striking them. The bolt is only for show (no fire, nobody else hurt); the player takes a bolt's damage. |

"Spawned for the player" means Pokémon the player's lure spawns, and Cobblemon's natural spawns around the player and Poké Rod spawns from their bobber unless the server turns natural spawns off (`wild_effects` in the server config). The mod never changes what Cobblemon spawns naturally, only the Pokémon after it is chosen. Like catch rate, these take an optional `elemental_type` (the wild Pokémon's type); the mod ships a type shiny chance for each type as a foil effect in the type pools.

#### Curses

The mod ships some curses, in the spirit of Cobblemon Cards Plus: `curse_of_binder`, `curse_of_hate` (catch rate), `curse_of_weak_arms` (throw power), `curse_hurt_by_rain`, `curse_storm_lightning`, `curse_hunger`, `curse_slowness`, `curse_mining_fatigue`, `curse_unluck`, `curse_weakness`, `curse_levitation`, `curse_less_armor`, `curse_less_health`, `curse_fall_damage` and `curse_heavy`. None of them is in a shipped effect pool, so they never appear on cards unless a datapack adds them to a pool, a trainer card or a perk. Curses always count: the player's Potion effects switch doesn't turn off a curse's potion, and a curse effect on a card counts even when a better card of the same Pokémon or trainer is in the binder (a curse inside a perk doesn't: the perk counts as on any card). `curse_levitation` is very harsh (the player never lands); it is there for packs that want it.

### Party effects

These come from item cards and act on one Pokémon: the one in the party slot matching the binder slot.

| Type | Extra fields | Effect of the value |
|---|---|---|
| `cobbleboosters:battle` | `stat` | In battle only. See the stats below. |
| `cobbleboosters:pokemon_experience` | | EXP it gains × (1 + value). |
| `cobbleboosters:exp_share` | | It also gains value × the battle EXP each other party member gains. |
| `cobbleboosters:ev_gain` | | EVs it gains × (1 + value). |
| `cobbleboosters:friendship_gain` | | Friendship it gains × (1 + value). |
| `cobbleboosters:cosmetic` | `kind`: `particles` (with `particle` and optional `count`), `glow`, or `aspect` (with `aspect`) | Looks only. Aspects are not saved on the Pokémon; resource packs can use them for alternate models or textures. |
| `cobbleboosters:ride_stat` | `stat` (`speed`, `acceleration`, `skill`, `stamina`, `jump`), optional `mode` | Riding that Pokémon, while it is sent out. `mode` `multiply` (the default): its finished riding stat made (1 + value) times better, which can go past what Aprijuice reaches (for stats a riding style measures as a time, such as horse acceleration, that means a shorter time); each stat's total is capped by the server's `riding.max_bonus` (+25% by default). `boost`: value boost points added like Aprijuice, so the stat still stops at the species' maximum. Ships as `ride_speed` (on the Swift Saddle item card), `ride_acceleration`, `ride_skill`, `ride_stamina` and `ride_jump`. The bonus isn't shown in the Pokémon's summary screen, which lists its own stats. |

Battle `stat` values:
- `atk`, `def`, `spa`, `spd`, `spe`: the stat × (1 + value)
- `accuracy`: its moves' accuracy × (1 + value)
- `evasion`: moves aimed at it have accuracy ÷ (1 + value)
- `power`: damage it deals × (1 + value)
- `damage_reduction`: damage it takes × (1 − value)
- `crit`: + value critical-hit stages
- `regen`: heals value × max HP each turn
- `quick`: chance to move first within its priority bracket
- `sash`: survives one hit from full HP, once per battle
- `balloon`: immune to Ground moves until it is hit

There is no flat max HP bonus, because Cobblemon and its battle engine would disagree about the Pokémon's HP. Use `regen` or `damage_reduction` instead.

### How totals add up

- Only a binder in the Card Binder accessory slot counts.
- One card per species counts: the rarest, then the one with the most effects. One card per trainer card counts the same way.
- Grade, finish and shiny multiply a card's values before they are added (see [economy.md](economy.md)).
- Perks: each perk's levels from the counted cards are combined (see [Perks](#perks-perknamejson)), and the perk adds the effects of that level as one more value of each effect.
- Values for the same effect are added under the stacking rule, then limited by `cap`.

## Perks: `perk/<name>.json`

A perk is a named bundle of effects with levels, like an enchantment. A card shows it as its name and level with a description ("Fire Rate Up II: Fire-type Pokémon are easier to catch and turn up more often."), not as the effects behind it. In the binder, hovering a perk in the Equipped list shows what it gives at that level.

```json
{
  "name": "Ember Trail",
  "description": "Fire-type Pokémon are easier to catch and turn up more often.",
  "max_level": 3,
  "stacking": "sum",
  "level_rarities": ["uncommon", "rare", "ultra_rare"],
  "levels": [
    { "catch_rate_fire": 0.03, "spawn_lure_fire": 0.03 },
    { "catch_rate_fire": 0.05, "spawn_lure_fire": 0.05 },
    { "catch_rate_fire": 0.08, "spawn_lure_fire": 0.07 }
  ]
}
```

| Field | Meaning |
|---|---|
| `name`, `description` | Used when there are no lang keys `cobbleboosters.perk.<namespace>.<name>` and `cobbleboosters.perk.<namespace>.<name>.desc`. |
| `levels` | The effects at each level, level 1 first: effect id to value. Values are as written (not scaled by rarity). |
| `per_level` | Instead of `levels`: one set of effects, multiplied by the level. Needs `max_level`. |
| `max_level` | The highest level. Defaults to the number of `levels`, and can't be more than that. |
| `level_rarities` | Optional: the lowest rarity for each level, exactly one per level (`max_level` entries), from lower to higher rarities, e.g. `["common", "rare", "ultra_rare"]` for I from Common, II from Rare and III from Ultra Rare. Cards below the first can't roll the perk. Without it, the level is each rarity's `perk_level`. |
| `stacking` | `"sum"` (default): levels from several cards add up, to `max_level` (I + II = III). `"highest"`: only the best card's level counts. Anything else is an error. |
| `color` | Colour of the perk's line in tooltips and the binder (default gold). |

A perk can't have the same id as an effect. A card stores a perk like an effect, with its level as the value, so the level follows the card's rarity and changes when the rarity's `perk_level` does. A rarity's `perk_level` above a perk's `max_level` gives that perk's `max_level`.

Perk values are not scaled by `effect_scale`, and grade, finish and shiny don't change a perk's level or its effects. In the binder, the effects of each perk's combined level count as one more value of each effect, under that effect's `cap`, `max_cards` and falloff. The Equipped list names the perks, and its effect totals include their share.

A perk's effects must suit the card it is on: perks in effect pools and on trainer cards may only give player effects, and perks on item cards only Pokémon effects (`battle`, `pokemon_experience`, `exp_share`, `ev_gain`, `friendship_gain`, `cosmetic`). A perk on the wrong kind of card is reported as an error when data loads: a pool entry with it is dropped, and a trainer or item card with it doesn't load.

The server config can override every perk's stacking, cap their level and scale their strength (see [server.md](server.md#perks)).

The mod ships a Rate Up perk for each type (catch rate and lure for that type, in the type pools) and Collector (in the general pool), both from Uncommon and with five levels following the default `perk_level`s: I at Uncommon, up to V at Hyper Rare. Mentor (I from Rare, II Illustration Rare, III Special Illustration Rare, IV Hyper Rare) and Shiny Hunter (I from Ultra Rare, II Special Illustration Rare, III Hyper Rare) use `level_rarities`.

## Effect pools: `effect_pool/<name>.json`

A pool lists the effects that species matching its selector can roll.

```json
{
  "selector": { "type": "fire" },
  "entries": [
    { "effect": "catch_rate_fire", "weight": 10 },
    { "effect": "experience", "weight": 3, "min_rarity": "rare" },
    { "effect": "step_height", "weight": 2, "min_rarity": "ultra_rare" }
  ]
}
```

Each entry has an `effect`, a `weight` (default 1), and optionally `min_rarity` and `max_rarity` to limit which rarities can roll it. The value comes from the effect file, so an effect is worth the same whichever pool it came from.

An entry can name a `perk` instead of an `effect`: `{ "perk": "fire_rate_up", "weight": 3, "min_rarity": "uncommon" }`. It takes an effect roll, at the card rarity's `perk_level`.

A new card gathers the entries of every pool whose selector matches its species, then picks `effect_rolls` different effects by weight.

For effects whose file gives no `value` or `values`, an entry can still give its own `base` range (scaled by `effect_scale`) or `values` per rarity, and the value is rolled in that range. This is the one exception to fixed values: such values are rolled once and don't follow later data changes. It is only for older data packs; give effects a `value` instead.

`"guaranteed": true` gives every card the pool covers that effect (still within the entry's `min_rarity` and `max_rarity`), on top of its `effect_rolls`. It can't be combined with `foil_only`. With `effect_rolls: 0` on every rarity, cards get only their guaranteed effects. The server log lists any species and rarity that would get a card with no effects at all.

`"set"` on a pool or on an entry limits it to cards marked with that set. Unmarked cards never roll it.

`"foil_only": true` marks an entry as a foil effect: it is only rolled when a card gets a finish, never as a normal effect. See [economy.md](economy.md#what-a-card-can-have).

## Species rules: `species_rule/<name>.json`

```json
{ "selector": { "label": ["legendary", "mythical"] }, "min_rarity": "rare" }
```

Limits which rarities matching species can be, with `min_rarity` and/or `max_rarity`. The rule applies everywhere a card is made: boosters, drops, crafting and merging.

## Boosters: `booster/<name>.json`

```json
{
  "name": "Standard Booster",
  "color": "#3B6FD8",
  "cover": "pikachu",
  "species": { "always": true },
  "slots": [
    { "count": 5, "rarity": { "common": 1 } },
    { "count": 3, "rarity": { "uncommon": 1 } },
    { "count": 1 },
    { "count": 1, "min_rarity": "rare" },
    { "count": 1, "kind": "trainer", "chance": 0.3 }
  ],
  "weights": [ { "selector": { "label": ["legendary", "mythical"] }, "multiplier": 0.1 } ],
  "duplicates": false
}
```

| Field | Meaning |
|---|---|
| `species` | Which Pokémon can be in the pack (a selector). Default: all. |
| `slots` | Groups of cards, in order. See below. Default: 3 Common, 1 Uncommon, 1 Rare or better. |
| `weights` | Makes matching species more or less likely. `0` leaves them out. |
| `duplicates` | Whether one species can appear twice in a pack. Default `false`. |
| `name` | Used when there is no lang key `cobbleboosters.booster.<namespace>.<name>`. |
| `color` | Colour of the default wrapper. |
| `cover` | The Pokémon on the default wrapper. Default: one of the pack's species. |
| `god_pack` | Optional `{ "chance": 0.01, "rarity": { "ultra_rare": 30, ... }, "shiny": true }`: a chance that the booster opens as a god pack, where every Pokémon card gets its rarity from `rarity` (or `min_rarity` / `max_rarity`) instead of its slot, and is shiny when `shiny` is true (the default). Trainer, item and meta slots are unchanged. The shipped Pokémon boosters have a 1% god pack, as Cobblemon Cards did. A God Pack Charm makes any booster a god pack; one without `god_pack` then uses Double Rare to Hyper Rare, shiny. |

A slot gives `count` cards:
- `rarity` sets weights for the rarities, for example `{ "rare": 3, "double_rare": 1 }`.
- Without `rarity`, `min_rarity` and `max_rarity` use the normal rarity weights within that range.
- With neither, each species rolls its own rarity.
- `chance` (0 to 1) is the chance for each card in the slot to appear.
- `kind` is `pokemon` (the default), or `trainer`, `item` or `meta` for hand-made cards. Each hand-made kind can list the cards to choose from under its own key: `trainer_cards`, `item_cards` or `meta_cards`. Without a list, any card of that kind can appear, picked by its `weight`. The rarity fields then filter by the card's own rarity.
- An unknown `kind`, a list key that doesn't match the slot's `kind`, or an unknown id in a list is a load error, and the booster is left out. Meta card ids are checked once the economy data has loaded; the error names the booster the same way. A listed card that was left out for a missing mod (`requires`) is dropped from the list quietly.

Species rules still apply. If a slot asks for Common, species that can't be Common are skipped for that slot.

A booster is one item with a component: `cobbleboosters:booster_pack[cobbleboosters:booster="cobbleboosters:standard"]`. Use that in loot tables, quests and shops.

The default boosters are `standard`, `legendary`, `trainer` and `item`, plus the generated ones below.

## Booster generators: `booster_generator/<name>.json`

One file that makes a booster for each type, generation, egg group or label.

```json
{ "for_each": "type", "id_format": "type_%s", "name_format": "%s Booster", "template": { "slots": [ { "count": 5 } ] } }
```

- `for_each`: `type` (all 18), `generation` (1 to 9), `egg_group` (all), or `label` (needs `values`).
- `values`: optional list of which values get a booster, for example `["fire", "water"]`.
- `template`: any booster fields. If it has a `species` selector, a generated booster needs both, so `"species": { "not": { "label": "legendary" } }` gives "generation 1 without legendaries".
- `colors`, `covers`: optional maps from value to colour and to cover Pokémon. Types get their usual colours.

A hand-written `booster/<id>.json` with the same id as a generated booster replaces it. To remove all of a generator's boosters, override the generator file with `"values": []`.

The defaults make `type_<type>` and `generation_<n>` boosters.

## Trainer cards: `trainer_card/<name>.json`

Hand-made cards with fixed effects. They go in the binder's trainer slots and give their effects to the player.

```json
{
  "name": "Field Researcher",
  "category": "Supporter",
  "description": ["Notes from the field help your team learn faster."],
  "rarity": "uncommon",
  "effects": [ { "effect": "experience", "value": 0.12 } ],
  "weight": 10,
  "color": "#7FA7C9",
  "icon": "cobblemon:exp_share"
}
```

| Field | Meaning |
|---|---|
| `name` | Used when there is no lang key `cobbleboosters.trainer.<namespace>.<name>`. |
| `category` | Text on the card, such as Supporter or Stadium (default "Trainer"). Translatable as `cobbleboosters.trainer_category.<category>`, the category in lower case with spaces as underscores (`held_item`). |
| `description` | Lines on the card and in the tooltip. A line can be a lang key. |
| `rarity` | The card's rarity (default `common`). |
| `effects` | Effect ids, each with its `value`. (An older `[min, max]` range counts as its midpoint.) A perk is `{ "perk": "mentor", "level": 2 }`. |
| `weight` | How often it is picked for booster slots (default 10). `0` means never. |
| `color` | Tint of the default background. |
| `icon` | Item drawn as the art when there is no art image. |
| `player` | Optional: a player's name or UUID (a UUID is safer: a name lookup that fails is remembered by the game for a while). The card's art is that player's skin as a 3D figure. A player on the server right now is drawn with the skin the game already has (this also works on offline-mode servers with skin plugins); otherwise the skin is looked up from Mojang the way player heads are, and a player who can't be found shows the default skin their name would get. The skin is fixed until a resource reload or rejoining. An art image for the card (resource pack) wins over `player`, and `player` wins over `icon`. Works on trainer, item and meta cards. Without a `name`, a card with a player name is named after the player. |
| `player_art` | With `player`: `body` (the default, the whole figure) or `head` (just the head, larger). |
| `defeat_drop` | Trainer cards with `player` only. When that player loses a Cobblemon battle against other players, each winner tries for this card with this chance (`0.25`). Or an object: `{ "chance": 0.25, "cooldown_minutes": 60 }`. Every try, hit or miss, starts a cooldown (default 60 minutes) for that loser, winner and card, so rebattling until it drops doesn't work; at most one try per pair per cooldown. Cooldowns reset when the server restarts. A forfeit doesn't count, and nor do battles against NPCs or wild Pokémon or a battle cut short by a disconnect. On an online-mode server give a UUID (it survives name changes); on an offline-mode server give the name, as UUIDs there aren't the player's Mojang UUID. |
| `flavor` | Flavour text: one line or a list, in italics under the description, on the card and in the tooltip. A line can be a lang key. Works on trainer, item and meta cards. |
| `team_badge` | Trainer cards only: `true` makes the card's effects count for the wearer's online FTB Teams party members as well (needs FTB Teams; without a party it works for the wearer only). Teammates get them as if the card were in their own trainer slots: one copy per card counts, and each effect's stacking and cap apply. Their category defaults to "Team Badge". Curse effects on a badge aren't shared. The server can limit sharing ([server.md](server.md#team_badges)). |

### Player cards and clan cards

A player card is a trainer card with `player`; its art is that player's skin. A clan card is a team badge with your clan's logo as its art. Neither is tied to a player or team: anyone can wear them.

```json
{
  "name": "Squad Crest",
  "team_badge": true,
  "description": "Squad members find more cards.",
  "flavor": "Founded on the frozen shore, 2026.",
  "rarity": "ultra_rare",
  "weight": 0,
  "color": "#3B6FB6",
  "icon": "minecraft:blue_banner",
  "effects": [{ "effect": "card_drop_chance", "value": 0.2 }]
}
```

Saved as `data/myserver/cobbleboosters/trainer_card/squad_crest.json`, the logo goes in a resource pack at `assets/myserver/textures/cobbleboosters/trainer_art/squad_crest.png` (the art window is 52 × 40; any size is scaled to fit). The art image wins over `player` and `icon`, so the same path also replaces a player card's skin art. `weight: 0` keeps it out of boosters, for cards you hand out with `/cobbleboosters trainer <players> myserver:squad_crest` or a quest. The mod ships four generic badges (Explorer, Scholar, Collector and Ranger Badge) in the trainer boosters.

## Item cards: `item_card/<name>.json`

The same format as trainer cards; `category` defaults to "Held Item", and the name's lang key is `cobbleboosters.item_card.<namespace>.<name>`. They go in the binder's party column, and slot N affects the Pokémon in party slot N. Use the party effect types above.

## Card drops: `card_drop/<name>.json`

Rules for Pokémon dropping their own card.

```json
{
  "trigger": "capture",
  "chance": 0.03,
  "species": { "always": true },
  "chance_multipliers": [ { "selector": { "label": ["legendary", "mythical"] }, "multiplier": 3 } ],
  "shiny_multiplier": 5,
  "min_rarity": "common",
  "deliver": "inventory"
}
```

| Field | Meaning |
|---|---|
| `trigger` | `capture`: the player catches it. `defeat`: it faints in a battle, and every player on the other side rolls each time one faints. `kill`: the player kills a wild Pokémon outside battle. |
| `chance` | Base chance, 0 to 1. |
| `species` | Which Pokémon the rule covers. |
| `chance_multipliers`, `shiny_multiplier` | Change the chance for matching species, or for shiny Pokémon. |
| `rarity`, `min_rarity`, `max_rarity` | The dropped card's rarity, as in booster slots. |
| `include_npc` | `defeat` only: whether NPC trainers' Pokémon count. Default `true`. |
| `deliver` | `inventory`, or `ground` where the Pokémon was. Default: `ground` for `kill`, `inventory` otherwise. |
| `dimensions`, `exclude_dimensions` | Optional lists of dimension ids or regexes (`"the_nether"`, `"mymod:.*"`; no namespace means `minecraft:`). The rule only rolls in those dimensions, or not in the excluded ones. |

Every matching rule rolls separately. The defaults are capture 3% (×5 shiny, ×3 legendary or mythical), defeat 1.5% (×5 shiny) and kill 1%. To turn one off, override its file with `"chance": 0`.

## Booster sources: `booster_source/<name>.json`

Where boosters drop, besides commands, quest rewards and shops. Two kinds:

```json
{ "tables": ["*:chests/*"], "exclude": ["minecraft:chests/spawn_bonus_chest"], "chance": 0.02,
  "boosters": { "standard": 10, "generation_*": 3 } }
```

```json
{ "trigger": "npc_battle_win", "chance": 0.05, "boosters": { "standard": 10, "generation_*": 3 } }
```

| Field | Meaning |
|---|---|
| `tables` | Loot tables that can drop a booster: ids, or patterns where `*` matches anything (`"*:chests/*"` is every mod's chests). Each time one is rolled (a chest is opened, a capsule is opened) there is a `chance` of one booster. A pattern without a namespace means `minecraft:`. |
| `exclude` | Tables left out, same patterns. |
| `trigger` | `loot` (the default, with `tables`) or `npc_battle_win`: each player who wins a battle against an NPC trainer, from any trainer mod, has a `chance` of a booster. |
| `chance` | 0 to 1. |
| `boosters` | Booster id to weight. A key with `*` gives the weight to every booster it matches (`"generation_*"`, `"type_*"`). |
| `dimensions`, `exclude_dimensions` | Optional, as on card drops: only in these dimensions (where the chest is, or where the player is for `npc_battle_win`). |

The mod ships the sources Cobblemon Cards had: chests (2%; tables that other chest tables pull in, such as trial chamber vault rewards, are excluded so one chest can't roll twice) and CobbledGacha capsules (1% to 5% by capsule, only when CobbledGacha is installed). It also ships `npc_battles` turned off (`"chance": 0`), because player-placed trainers such as battle clones could be farmed; give it a chance in a datapack to use it. To turn a source off, put a file at the same path in a datapack with `"chance": 0`.

## Wandering trader offers: `trader_offer/<name>.json`

Offers added to wandering traders. Vanilla can't add trader offers from a datapack, so the mod does it: each new trader gets its vanilla trades as usual, then for each file `rolls` tries with `chance` each of one more offer. Vanilla trades are never replaced. A trader gets its offers once, the first time it is in a world (also after `/summon`), and is tagged `cobbleboosters_offers`.

```json
{ "rolls": 3, "chance": 0.35,
  "sells": { "card": { "rarity": { "common": 450, "uncommon": 300, "rare": 150 } } },
  "prices": { "common": { "item": "cobbleboosters:card_dust", "count": [1, 2] },
              "uncommon": { "item": "cobbleboosters:card_dust", "count": [2, 3] },
              "rare": [ { "item": "cobbleboosters:card_dust", "count": 64 }, { "item": "minecraft:emerald", "count": 4 } ] },
  "max_uses": 1, "xp": 1 }
```

| Field | Meaning |
|---|---|
| `rolls` | Tries per trader, 0 to 16. Default 1. |
| `chance` | Chance each try gives an offer, 0 to 1. Default 1. |
| `sells` | One of: `card` (a random Pokémon card; `rarity` weights, or `min_rarity` / `max_rarity`, as in booster slots), `booster` (booster id to weight, patterns allowed as in booster sources), `trainer_card`, `item_card` or `meta_card` (an id), or `item` (an item id, with `count`). |
| `price` | What it costs: one cost or a list of two (the trader's two input slots). A cost is `item` (an id without a namespace means `cobbleboosters:`) and `count` (1 to 64, or a `[min, max]` range rolled for each offer; cut to the item's stack size). |
| `prices` | For `card` offers: the price by the card's rarity. A rarity not listed uses `price`; without `price`, the offer needs `rarity` weights and a price for each of them. |
| `max_uses` | How many times it can be bought, 1 to 64 (wandering traders never restock). Default 1. |
| `xp`, `price_multiplier` | Passed to the offer as vanilla offers have them (default 1 and 0.05); wandering traders make little use of either. |

The mod ships `cards.json`, Cobblemon Cards' card offers: on average about one card per trader, mostly commons, priced in Card Dust by rarity. To turn it off, put a file at the same path in a datapack with `"rolls": 0`. It is paid in Card Dust items, so it needs `dust.item_value` above 0 (see [economy.md](economy.md)). Offers are made when a trader first appears: `/reload` doesn't change traders that already have theirs, and traders from saves made before the mod was added get offers the first time they load.

## Sets: `set/<name>.json`

A set is a numbered list of cards to collect, like a real card set. Players fill it from the Sets tab of their collection. Sets give nothing by themselves: reaching a level can give a reward, and effects can be tied to a set (see below).

```json
{
  "name": "Tidal Shore",
  "series": "Overworld",
  "mode": "slotted",
  "color": "#3D8BD9",
  "slots": [
    { "species": "squirtle" },
    { "species": "lapras", "rarity": ["ultra_rare", "special_illustration_rare"] },
    { "card": "mypack:shore_master" }
  ],
  "fill": { "selector": { "type": "water", "label": "gen1" } },
  "drop_mark": { "dimensions": ["overworld"], "chance": 0.5 },
  "levels": [
    { "id": "half", "count": 0.5, "reward": { "boosters": { "mypack:tidal": 1 } } },
    { "id": "complete", "count": "all", "reward": { "cards": ["mypack:tide_caller"], "dust": 200 } }
  ]
}
```

| Field | Meaning |
|---|---|
| `name`, `series` | Shown in the Sets tab. Sets with the same `series` are listed together. The name can also come from the lang key `cobbleboosters.set.<namespace>.<name>`. |
| `mode` | `slotted` (default): cards go in the set's pockets and can be taken out again, but a level only counts while its cards are in. `locked`: the same, but a card never comes out once it is in. `owned`: no pockets; a slot fills the first time the player has a fitting card, and stays filled. Rewards are per player, so with `slotted` one lot of cards passed between players earns each of them the rewards; use `locked` where that matters. |
| `replaced` | What happens to the card in a pocket when the player swaps in a higher-rarity card (by clicking the pocket or with Fill): `give_back` (the default for `slotted` sets) returns it to the player; `dust` (the default for `locked` sets) turns it into its dust value (a card worth no dust is given back instead). A swap that dusts needs a second click, by hand or on Fill. Giving cards back in a `locked` set lets one lot of cards earn rewards for several players, as in a `slotted` set. |
| `marked_only` | Default `true`: only cards marked with this set fit its slots. `false`: any card of the species fits. |
| `slots` | The set's cards, in order. Each is a `species` (no namespace means `cobblemon:`), optionally with a `form` (or `"any"`), a `rarity` (one or a list) and a `weight` (how much the slot counts in the rarity score, default 1); or a `card`: a trainer or item card's id. |
| `fill` | Optional. Adds a slot for every species its `selector` matches that isn't listed, by Pokédex number, after `slots`. `rarity` limits those slots like a slot's `rarity`. |
| `max_rarity` | Optional. The highest rarity a set booster gives, and the best rarity the rarity score expects for slots without a `rarity`. |
| `mode` changes | Changing `mode` keeps what it can: cards in the pockets of a set that becomes `owned` count as seen and go back to the player. |
| `drop_mark` | Optional. Cards that drop (see [Card drops](#card-drops-card_dropnamejson)) and fit a slot are marked with the set, in the `dimensions` given (or all dimensions), with `chance` (default 1). When several sets could mark a card, `weight` (default 1) decides. |
| `levels` | The set's levels, in order. Each has an `id` (needed for a level with a reward: rewards are remembered by it). `count` is a number of slots, a share below 1 (`0.5` is half the set), `"all_species"` (every species at least once) or `"all"` (every slot; the default). The default is one level, `complete`. A level's `reward` is given once per player, the first time they reach it. A set with no slots (a `fill` that matches nothing) reaches no level, and the log warns about it. A level's name can be translated with the key `cobbleboosters.set_level.<namespace>.<set>.<level>`. Without that key, a level shows its `name`, or if it has none, its id translated with `cobbleboosters.set_level.<level>` (`half` and `complete` are built in). |

A reward can have `items` (item stacks as JSON, `{ "id": "minecraft:diamond", "count": 2 }`), `boosters` (booster id to count), `cards` (trainer, item or meta card ids), `dust` and `commands`. Commands run as the player (`@s` is them, at their position) at permission level 2; `{player}` becomes the player's name, but a command with `{player}` isn't run for a name that isn't plain letters, digits and `_` (offline-mode servers allow names such as `@a`), so prefer `@s`. Anything that doesn't fit the inventory drops at the player's feet. If one part of a reward fails (an item id from a mod that isn't installed), the log says so and the rest is still given; the level counts as given.

A booster with `"set": "<set id>"` is a set booster. Its Pokémon slots only give cards from the set, marked with it. A slot's rolled rarity goes to a set slot that can be that rarity (the slot takes it, the species can be it, and it isn't above `max_rarity`), preferring slots not pulled yet in the pack. If none can, a slot gets its nearest rarity below.

`/cobbleboosters give <player> <species> [rarity] [set]` gives a marked card. A marked card shows the set's name and its number (`007/010`) in its tooltip and on the card. The Card Workbench won't merge or upgrade a marked card to a rarity its set has no slot for.

If a data change means a card no longer fits its pocket, it moves to another pocket of the same set it fits, or goes back to the player: at once on `/reload`, or when they next join. That also applies to `locked` sets. Cards in a set that has left the data stay saved, and come back if the set does. `owned` progress is kept by what each slot takes, so adding or reordering slots keeps it.

### Set-gated effects

`"set"` on an effect file, or on an effect in a trainer card's `effects`, ties the effect to a set:

```json
"set": { "id": "mypack:tidal_shore", "from": "complete", "scale": "rarity" }
```

The effect does nothing until the player reaches the `from` level (default: the set's last level). Then its value is multiplied by `scale`:

- `rarity` (default): the set's rarity score. Each slot scores its card's rarity `set_weight` against the best rarity the slot takes. A full set of the best rarities scores 1.
- `completion`: the share of slots filled.
- `none`: 1.

A perk ignores the scale and is either on or off. `"set": "<set id>"` is short for the default. On Pokémon cards' effects, `"id": "own"` means the set the card is marked with; an unmarked card doesn't get the effect. Gates work on Pokémon, trainer and item cards, and on team badges (by the wearer's sets). An unknown set or `from` level is reported at load, and the effect stays off.

## Retiring ids: `remap/<name>.json`

When an effect turns out too strong, a card is cut, or a booster is replaced, a remap file changes what players already own instead of leaving dead cards behind:

```json
{ "effects": { "too_strong": "luck", "old_perk": "new_perk", "removed_effect": null },
  "cards": { "old_trainer_card": "new_trainer_card" },
  "boosters": { "old_booster": "standard" } }
```

| Field | Meaning |
|---|---|
| `effects` | An effect or perk on any card (Pokémon, trainer, item, finish effects) becomes another. Its value is the new effect's, from data, at the card's rarity. `null` takes it off. Two effects that become the same one count once. |
| `cards` | A trainer, item or meta card becomes another of the same kind, with that card's effects. A target of another kind is ignored. |
| `boosters` | An unopened booster becomes another. |

All remap files are merged; a later one wins for the same id. Chains are followed (`a` to `b`, `b` to `c`), so a target may be another retired id; otherwise it must exist. An entry with an unknown target, or one that loops, is reported and left out. Cards and boosters change as they load (an inventory, a chest, a binder, a collection) and are saved changed; a finish's effects are remapped when read. Effects count with their new id at once. To only weaken an effect, change its `value` and `cap` instead: values come from data, so every card follows.

## Selectors

Pools, rules, boosters and drops pick species with a selector.

| Selector | Matches |
|---|---|
| `{ "always": true }` | every species |
| `{ "type": "fire" }`, `{ "type": ["fire", "dragon"] }` | species with that type; a list means any of them |
| `{ "label": "legendary" }` | Cobblemon species labels: `legendary`, `mythical`, `ultra_beast`, `paradox`, `gen1`, regional form labels and so on |
| `{ "generation": 1 }`, `{ "generation": [1, 2] }` | species from those generations |
| `{ "egg_group": "dragon" }` | egg groups in lower case: `monster`, `water_1`, `human_like`, `undiscovered` and so on |
| `{ "species": ["charizard", "cobblemon:mew"] }` | those species |
| `{ "any_of": [ ... ] }`, `{ "all_of": [ ... ] }`, `{ "not": { ... } }` | combinations |

Several keys in one object must all match: `{ "type": "fire", "label": "legendary" }` matches fire legendaries only.
