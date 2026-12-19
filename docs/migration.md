# Moving from Cobblemon Cards

This page is for server owners and modpack makers replacing Cobblemon Cards and Cobblemon Cards Plus with CobbleBoosters in an existing world.

## What happens

Remove Cobblemon Cards and Cards Plus and add CobbleBoosters. When Cobblemon Cards isn't installed, CobbleBoosters registers stand-ins for every Cards and Cards Plus item, so those items aren't lost when the world loads. They show as "Old ..." items and keep all their data.

A stand-in turns into a CobbleBoosters item:

- when it is in a player's inventory, or worn in an accessory slot (checked when the player joins). A binder worn in Cobblemon Cards' own accessory slot is handed back to the player (CobbleBoosters keeps that slot, with no room, so Accessories doesn't drop what was in it) and converts;
- when it is in a container a player has open (a chest, a barrel, another mod's storage). A slot that can't be taken from, or doesn't keep what is put in it, is skipped.

Items on the ground convert once picked up; items inside a bundle or a shulker box item convert once taken out or the box is placed and opened. Nothing is converted while nobody is looking at it, so a world converts as people play. Extra cards from a container (a binder's overflow, a custom booster's cards) go to the player who opened it. Extra cards go to the player's collection when it can take them, else their inventory; a large overflow is packed into top-tier binders, and old cards that couldn't convert into shulker boxes, so nothing spills over the ground.

What each item becomes is set by data (below). The mod ships a mapping that covers the usual setup:

| Old item | Becomes |
|---|---|
| Card | A Pokémon card: same species (regional forms kept; other forms, such as Cards Plus's `deerling_winter` or `calyrex_ice_rider`, become the base form), rarity mapped, its stat (and Plus buffs) as effects, topped up to the rarity's number of effects; shiny and grade kept; a holo effect becomes the Holo finish. Values come from CobbleBoosters data. |
| Leather to Netherite Binder | A binder of the same tier with the cards in its pockets. Cards that don't fit go to the player's collection; if that is off or full, into new top-tier binders in their inventory. |
| Master Album | A Netherite binder, the rest as above. A Card Cabinet item made from an album keeps its cards the same way. |
| Booster packs (standard, generation, type) | The matching CobbleBoosters booster. A custom booster (fixed cards) gives its cards. |
| Cards Plus card packs | The booster for that pack: each type pack its type booster; the APS packs of Cards Plus 1.0.4 the nearest shipped booster (Legends packs the legendary booster, Christmas, Frost, Deep Freeze and Midwinter the Ice booster, Coal the Fire booster, Mystery, Planets and Starter the standard booster). A pack maker can recreate a pack's exact Pokémon list as a booster (`species` in [data.md](data.md)) and map the pack to it. |
| God Pack Ticket | A God Pack Charm. |
| Card Dust, Pouch, Sack | 1, 9 and 81 dust in the player's dust balance. |
| Card Cabinet | A Card Cabinet. Grading Station, Recycler and Restorer become a Card Workbench. |
| Cards Plus custom cards (`custom_...`) | A trainer card if `custom_cards` maps it; otherwise dust in the player's balance, what a trainer card of its rarity (as mapped), grade and shine dusts for (`unmapped_custom_cards`). |

Placed blocks are kept too. When a chunk with an old block loads, the block is swapped:

| Old block | Becomes |
|---|---|
| Empty Card Cabinet | A Card Cabinet, facing the same way. |
| Empty Grading Station, Recycler or Restorer | A Card Workbench, facing the same way. |
| One of those holding items | A barrel holding them and the new block's item (to place where you like). |
| A holo projector showing one card | A Card Display showing that card. |
| A holo projector holding more (mini, advanced) | A barrel holding the cards and a Card Display item. |
| The Card Dust Sack | A barrel holding its old item (dust when taken). |

A Card Restorer's stored dust is kept as old dust items in its barrel. Until it is swapped, an old block can't be broken or blown up. One holding an item that can't be read (from another removed mod) is left as it is, with a warning in the log. Old cards in a barrel convert when a player opens it, like any container. A cabinet holds up to 12,000 cards, more than a barrel: big contents go into old Master Albums in the barrel, which convert to binders and the opener's collection. Nothing is dropped on the ground, where it could despawn.

Items with no mapping (Card Dex, Instant Dex, frames, Champion Ribbon, Grading Station Bypass, structure disks) stay as "Old ..." items with their data by default; a later mapping can still convert them. To clear them out instead, set `unmapped_items` (below) to pay a fixed amount of dust for each, or to remove them. Cards stored on such an item are kept either way.

Not converted:

- Blocks in a chunk that was loaded without Cobblemon Cards and without CobbleBoosters 0.2.3 or later: the game deleted them then.

- The Card Dex, advancements and per-player Cards data.

What is not kept: custom item names on old cards, the old stat values (values come from CobbleBoosters data), Cards Plus "cured" curses, and dust stored in structure disks. An old card whose Pokémon can't be found (cosmetic and fakemon cards) stays an "Old Card".

The server and every player must agree: either all have Cobblemon Cards installed, or none do. CobbleBoosters only adds its stand-ins when Cobblemon Cards isn't installed.

Keep a backup of the world before switching.

## The mapping: `legacy/<name>.json`

`data/<ns>/cobbleboosters/legacy/<name>.json`, all files merged: the shipped file first, then datapacks' files by id, a later file winning for the same key (so a datapack's entries override the shipped ones). The shipped one is `cobbleboosters:legacy/cobblemon_cards`; copy it to change it.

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
  "unmapped_custom_cards": "dust",
  "blocks": { "cobblemon-cards:card_cabinet": "cobbleboosters:card_cabinet", "cobblemon-cards:holo_projector": null },
  "unmapped_items": { "action": "dust", "dust": 5 },
  "forms": { "alolan": "alola", "mega_x": "megax" },
  "holo_finish": "cobbleboosters:holo",
  "fill_effects": true
}
```

| Field | Meaning |
|---|---|
| `items` | Old item id to what it becomes: `card` (an old card), `booster`, `pack` (a Cards Plus pack: the booster from `packs` by its pack id, else this one), `meta_card`, `binder` (a tier id), `dust` (dust per item, paid into the player's balance), or `item` with `count` (per old item). Cards stored on any old item are kept. |
| `rarities` | Old rarity to ours. A card whose rarity isn't listed rolls one for its species. |
| `stats` | Old card stat to our effect; `null` drops it. |
| `buffs` | Cards Plus buffs (`effect|<potion>`, `attribute|<attribute>|<op>`, `power|<id>`) to our effect; `null` drops it. Unlisted potion and attribute buffs are matched to our effect for the same potion or attribute. |
| `packs` | Cards Plus pack id to booster. |
| `custom_cards` | An old custom card id (`custom_...`) to a trainer card. |
| `unmapped_custom_cards` | What an old custom card that `custom_cards` doesn't map becomes: `dust` (the default) or `keep` (it stays an "Old Card", for a later mapping). |
| `blocks` | An old placed block to one of ours (see above); `null` or unlisted: a barrel with its contents and its old item. |
| `unmapped_items` | What happens to old items `items` doesn't map: `{"action": "keep"}` (the default: they stay "Old" items), `{"action": "dust", "dust": 5}` (each pays that much dust into the balance of the player who has it) or `{"action": "remove"}`. One item can also be mapped to `{"remove": true}`. |
| `forms` | Old card id suffixes to Cobblemon forms, added to the defaults: `alolan`, `galarian`, `hisuian`, `paldean`, `paldean_combat`, `paldean_blaze`, `paldean_aqua`, `mega`, `mega_x`, `mega_y`. |
| `holo_finish` | The finish an old card with any holo effect gets; `null` for none. |
| `fill_effects` | Whether a converted card gets effects rolled to reach its rarity's number (true), or keeps only its mapped stats. |

Effect values always come from CobbleBoosters data: the old card's stat value isn't kept. A stat whose value was 0 (Cards Plus clears it on cards with buffs) is skipped.

## Matching the old setup

CobbleBoosters can be set up to play much like Cobblemon Cards:

- Chest boosters at 2% and CobbledGacha capsule boosters ship as `booster_source` data ([data.md](data.md#booster-sources-booster_sourcenamejson)).
- Wandering traders sell cards for dust (`trader_offer`, [data.md](data.md#wandering-trader-offers-trader_offernamejson)).
- God packs (1% per booster) and the God Pack Charm.
- Regional form cards, 20% stronger, 12% of the time (`card_forms`, [economy.md](economy.md)).
- Lure effects per type, catch rate, shiny chance, EXP and the attribute stats as effects; Cards Plus potion and attribute buffs as effects; Humongo and Teensy level effects; curses as options.
- Spawns work differently: CobbleBoosters lures spawn Pokémon near the player rather than changing natural spawns.

To change an effect or card later without breaking cards players own, use `remap` ([data.md](data.md#retiring-ids-remapnamejson)).
