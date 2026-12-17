# Moving from Cobblemon Cards

This page is for server owners and modpack makers replacing Cobblemon Cards and Cobblemon Cards Plus with CobbleBoosters in an existing world.

## What happens

Remove Cobblemon Cards and Cards Plus and add CobbleBoosters. When Cobblemon Cards isn't installed, CobbleBoosters registers stand-ins for every Cards and Cards Plus item, so those items aren't lost when the world loads. They show as "Old ..." items and keep all their data.

A stand-in turns into a CobbleBoosters item:

- when it is in a player's inventory or worn in an accessory slot;
- when it is in a container a player has open (a chest, a barrel, a shulker box, another mod's storage).

Items on the ground convert once picked up. Nothing is converted while nobody is looking at it, so a world converts as people play.

What each item becomes is set by data (below). The mod ships a mapping that covers the usual setup:

| Old item | Becomes |
|---|---|
| Card | A Pokémon card: same species (regional forms kept), rarity mapped, its stat (and Plus buffs) as effects, topped up to the rarity's number of effects; shiny and grade kept; a holo effect becomes the Holo finish. Values come from CobbleBoosters data. |
| Leather to Netherite Binder | A binder of the same tier with the cards in its pockets. Cards that don't fit go to the player's collection (or inventory). |
| Master Album | A Netherite binder, the rest in the collection. |
| Booster packs (standard, generation, type) | The matching CobbleBoosters booster. A custom booster (fixed cards) gives its cards. |
| Cards Plus card packs | The booster for that pack (`fire_pack` is the Fire booster; others the standard booster). |
| God Pack Ticket | A God Pack Charm. |
| Card Dust, Pouch, Sack | 1, 9 and 81 dust in the player's dust balance. |
| Card Cabinet | A Card Cabinet. Grading Station, Recycler and Restorer become a Card Workbench. |

Items with no mapping (Card Dex, Instant Dex, frames, Champion Ribbon, Grading Station Bypass, holo projectors, structure disks) stay as "Old ..." items with their data; a later mapping can still convert them.

Not converted:

- Blocks placed in the world. Cabinets, projectors and stations that are placed are lost with their contents when Cobblemon Cards is removed: have players empty and break them first.
- Binders worn in Cobblemon Cards' accessory slot. That slot goes away with the mod; Accessories normally hands such items back to the player, and they then convert. To be safe, have players take their binders off first.
- The Card Dex, advancements and per-player Cards data.

Keep a backup of the world before switching.

## The mapping: `legacy/<name>.json`

`data/<ns>/cobbleboosters/legacy/<name>.json`, all files merged (a later file wins for the same key). The shipped one is `cobbleboosters:legacy/cobblemon_cards`; copy it to change it.

```json
{
  "items": {
    "cobblemon-cards:card": { "card": true },
    "cobblemon-cards:card_dust_pouch": { "dust": 9 },
    "cobblemon-cards:booster_pack_fire": { "booster": "type_fire" },
    "cobblemon-cards:god_pack_ticket": { "meta_card": "god_pack_charm" },
    "cobblemon-cards:gold_binder": { "binder": "gold" },
    "cobblemon-cards:card_cabinet": { "item": "cobbleboosters:card_cabinet", "count": 1 },
    "cobblecards_plus:card_pack": { "pack": "standard" }
  },
  "rarities": { "common": "common", "epic": "double_rare", "mythic": "special_illustration_rare" },
  "stats": { "fire_spawn": "spawn_lure_fire", "exp_boost": "experience", "hp_yield": null },
  "buffs": { "power|cobblesafari:some_power": "luck" },
  "packs": { "fire_pack": "type_fire", "aps_mystery": "standard" },
  "custom_cards": { "custom_my_card": "my_trainer_card" },
  "forms": { "alolan": "alola", "mega_x": "megax" },
  "holo_finish": "cobbleboosters:holo",
  "fill_effects": true
}
```

| Field | Meaning |
|---|---|
| `items` | Old item id to what it becomes: `card` (an old card), `booster`, `pack` (a Cards Plus pack: the booster from `packs` by its pack id, else this one), `meta_card`, `binder` (a tier id), `dust` (dust per item, paid into the player's balance), or `item` with `count` (per old item). |
| `rarities` | Old rarity to ours. A card whose rarity isn't listed rolls one for its species. |
| `stats` | Old card stat to our effect; `null` drops it. |
| `buffs` | Cards Plus buffs (`effect|<potion>`, `attribute|<attribute>|<op>`, `power|<id>`) to our effect; `null` drops it. Unlisted potion and attribute buffs are matched to our effect for the same potion or attribute. |
| `packs` | Cards Plus pack id to booster. |
| `custom_cards` | An old custom card id (`custom_...`) to a trainer card. |
| `forms` | Old card id suffixes to Cobblemon forms. Default: `alolan`, `galarian`, `hisuian`, `paldean`, `mega`, `mega_x`, `mega_y`. |
| `holo_finish` | The finish an old card with any holo effect gets; `null` for none. |
| `fill_effects` | Whether a converted card gets effects rolled to reach its rarity's number (true), or keeps only its mapped stats. |

Effect values always come from CobbleBoosters data: the old card's stat value isn't kept.

## Matching the old setup

CobbleBoosters can be set up to play much like Cobblemon Cards:

- Chest boosters at 2% and CobbledGacha capsule boosters ship as `booster_source` data ([data.md](data.md#booster-sources-booster_sourcenamejson)).
- Wandering traders sell cards for dust (`trader_offer`, [data.md](data.md#wandering-trader-offers-trader_offernamejson)).
- God packs (1% per booster) and the God Pack Charm.
- Regional form cards, 20% stronger, 12% of the time (`card_forms`, [economy.md](economy.md)).
- Lure effects per type, catch rate, shiny chance, EXP and the attribute stats as effects; Cards Plus potion and attribute buffs as effects; Humongo and Teensy level effects; curses as options.
- Spawns work differently: CobbleBoosters lures spawn Pokémon near the player rather than changing natural spawns.

To change an effect or card later without breaking cards players own, use `remap` ([data.md](data.md#retiring-ids-remapnamejson)).
