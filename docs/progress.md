# Card Dex, statistics, advancements and quests

This page is for modpack makers who want quests, goals or rewards around cards. Nothing here needs another mod: FTB Quests (or any quest mod) reads the statistics and advancements below with its own tasks.

## Card Dex

Each player has a Card Dex: every species they have had a Pokémon card of. A card counts as soon as it reaches their inventory, on its own or in a binder, however it got there (booster, drop, crafting, trade, picking it up). When a player joins, everything they already have counts too: inventory, worn binder and collection. It is saved with the world in `data/cobbleboosters_card_dex.dat`.

## Statistics

Shown in the vanilla Statistics screen, under General.

| Statistic | Counts |
|---|---|
| `cobbleboosters:boosters_opened` | Booster packs opened. |
| `cobbleboosters:god_packs_opened` | God Packs opened. |
| `cobbleboosters:cards_pulled` | Cards that came out of boosters. |
| `cobbleboosters:card_drops` | Cards Pokémon dropped for the player. |
| `cobbleboosters:cards_dusted` | Cards turned into dust (by hand or auto-dust). |
| `cobbleboosters:cards_graded` | Cards graded at the Workbench. |
| `cobbleboosters:cards_crafted` | Pokémon cards made at the Workbench: random and Pokédex crafts, merges, trade-ups. |
| `cobbleboosters:card_dex` | Species in the player's Card Dex (its current size). |
| `cobbleboosters:set_levels` | Card set levels the player has reached, across all sets. |
| `cobbleboosters:sets_completed` | Card sets the player has had every slot of filled at some point (taking cards out again doesn't lower it). |

`card_dex`, `set_levels` and `sets_completed` follow the current value, but never go down (a set reset or a removed set leaves them where they were).

## The `cobbleboosters:card` advancement trigger

```json
{
  "criteria": {
    "kanto": {
      "trigger": "cobbleboosters:card",
      "conditions": { "event": "dex", "count": 151, "species": { "generation": 1 } }
    }
  }
}
```

| `event` | Fires when | Other conditions |
|---|---|---|
| `obtained` (the default) | A Pokémon card reaches the player's inventory, on its own or in a binder (and, on joining, for the cards they already have). | `min_rarity` (a rarity id; that one or rarer), `shiny` (true or false), `form` (a Showdown form id such as `alola`, a card form group from economy data such as `regional` or `mega`, or `any`), `species` (a species selector, as in pools: `{"type": "fire"}`, `{"label": "legendary"}`, `{"species": ["pikachu"]}`). |
| `booster_opened` | The player opens a booster. | `god_pack` (true or false). |
| `dex` | The player's Card Dex changes, and once on joining. | `count` (default 1): at least this many species, of those matching the optional `species` selector. |
| `set_level` | The player reaches a card set level, any set change, and once on joining (so levels reached before the advancement existed count). | `set` (a set id), `level` (a level id from that set's `levels`), `count` (default 1): at least this many reached levels, of those matching `set` and `level`. |

All conditions given must match. `player` (an entity predicate) works as in vanilla triggers.

## Shipped advancements

A CobbleBoosters tab: first card, first booster, God Pack, an Ultra Rare or rarer card, a shiny card, a form card, a Mega or Primal card and a Gigantamax card (these two only with Mega Showdown), and Card Dex goals of 25, 100 and 300 species and all of Generation 1. Override any of them from a datapack at `data/cobbleboosters/advancement/<name>.json`, or switch one off with Fabric's load conditions.

## FTB Quests

- **Stat task:** pick a statistic above, for example "Open 10 boosters" with `cobbleboosters:boosters_opened` and value 10, or "Have 50 species in your Card Dex" with `cobbleboosters:card_dex`.
- **Advancement task:** any shipped advancement or one of your own using the trigger above, for set goals such as "every Fire type". For card sets (see [data.md](data.md#sets-setnamejson)), use `"event": "set_level"`, for example `{"event": "set_level", "set": "myserver:kanto", "level": "complete"}` to finish a quest when the player completes that set.
- **Quest-only cards:** give a trainer card with `weight: 0` from a command reward, `/cobbleboosters trainer {p} myserver:guzzlords_feast`; it never shows up in boosters.
- **Item task:** hand in Card Dust, a binder, or any card item. Cards of one species can't be told apart from others by item id alone; use an advancement for that.
- **Rewards:** an item reward with a booster pack (see [server.md](server.md#items-for-loot-tables-quests-and-shops) for the component), or a command reward such as `/cobbleboosters booster {p} cobbleboosters:legendary`.
