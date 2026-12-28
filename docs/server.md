# Server setup

This page is for people running a server or putting together a modpack. It covers the config files and the commands. For changing cards, boosters and prices, see [data.md](data.md) and [economy.md](economy.md).

Install the mod and its dependencies (see the [README](../README.md)) on both the server and the clients.

## Server config: `config/cobbleboosters.json`

Created with the defaults on first start. It is read again on server start and on `/reload`. Missing fields use the default, so you only need to keep the parts you change, except `binder_tiers`: a `binder_tiers` in the file replaces the whole default list, so list every tier you want. The mod writes the file back with every field filled in.

```json
{
  "stacking": { "max_cards": 0, "falloff": 1.0 },
  "perks": { "stacking": "data", "max_level": 0, "strength": 1.0 },
  "wild_effects": { "natural_spawns": true },
  "potion_effects": { "show_icons": false, "show_curse_icons": false },
  "riding": { "max_bonus": 0.25 },
  "team_badges": { "enabled": true, "max_shared": 0, "same_dimension": false },
  "spawn_lure": { "max_active": 3, "max_total": 60, "cooldown_seconds": 60, "radius": 8, "min_distance": 4 },
  "binder_tiers": {
    "leather":   { "name": "Leather Binder",   "color": "#8A5A34", "pages": 1, "trainer_slots": 1, "item_slots": 2 },
    "iron":      { "name": "Iron Binder",      "color": "#C8CCD0", "pages": 2, "trainer_slots": 2, "item_slots": 3 },
    "gold":      { "name": "Gold Binder",      "color": "#D4A838", "pages": 3, "trainer_slots": 3, "item_slots": 4 },
    "diamond":   { "name": "Diamond Binder",   "color": "#4AD0D0", "pages": 4, "trainer_slots": 4, "item_slots": 5 },
    "netherite": { "name": "Netherite Binder", "color": "#4A4048", "pages": 5, "trainer_slots": 5, "item_slots": 6 }
  },
  "collection": {
    "personal": { "enabled": true, "max_cards": 500 },
    "team":     { "enabled": true, "max_cards": 2000 },
    "binder_tab_without_addon": false,
    "workshop_without_addons": false
  },
  "item_cards": { "pvp": false, "battle_effects": true },
  "effect_limit": { "max": 0, "kinds": ["pokemon", "trainer"], "effects": "player" }
}
```

### `stacking`

How several cards with the same effect add up, for effects whose data doesn't set its own rule.
- `max_cards`: how many cards count, best first. `0` counts all of them.
- `falloff`: each further card counts this much of the one before: the first ×1, the second ×falloff, the third ×falloff², and so on. `1.0` is a plain sum.

### `perks`

Overrides for every perk at once, for balancing without editing each perk file (see [data.md](data.md#perks-perknamejson)).
- `stacking`: `"data"` uses each perk's own rule; `"sum"` adds levels from several cards (up to the perk's `max_level`); `"highest"` counts only the best card's level. Anything else is logged as an error and treated as `"data"`.
- `max_level`: the highest level any perk can reach on a player. `0` uses each perk's own `max_level`; a perk never goes above its own. Cards above the cap show the capped level.
- `strength`: multiplies the effects every perk gives. `1.0` is as written in data, `0` turns perks off.

### `wild_effects`

- `natural_spawns`: whether card effects on wild Pokémon (size, level, hidden ability, IVs) also apply to Cobblemon's natural spawns near a player (`true`, the default), or only to Pokémon the player's own lure effects spawn (`false`). "Natural" here means every spawn Cobblemon makes for the player: around them, from their Poké Rod, Poké Snacks and habitat blocks. Either way the mod never changes what spawns naturally, only the Pokémon that was chosen.

### `potion_effects`

- `show_icons`: whether potion effects from cards show their icon at the top of the screen (default `false`; the binder's Equipped list shows what cards give). The inventory screen lists every active effect either way.
- `show_curse_icons`: the same for potion effects from curses (default `false`).

A change applies as effects refresh, within a few seconds; an Absorption from cards keeps its icon setting until it is given again.

### `riding`

- `max_bonus`: the most item cards can raise (or lower) a mount's riding stat in the `multiply` mode of `ride_stat` effects: `0.25` is +25%, past what Aprijuice allows. Keep it modest: very fast mounts can outrun chunk loading or clip through blocks. `boost` mode effects aren't limited by it; they stop at the species' maximum.

### `team_badges`

Trainer cards with `team_badge` share their effects with the wearer's online FTB Teams party ([data.md](data.md#player-cards-and-clan-cards)).

- `enabled`: `false` keeps every badge to its wearer.
- `max_shared`: the most badges one player gets from teammates (the strongest first); `0` is no limit. The same badge from several teammates counts once either way, and each effect's stacking and cap still apply. A limit stops a party (or one player's alt accounts) stacking many badges onto one player.
- `same_dimension`: only teammates in the same dimension share.

A badge's curse effects stay with its wearer.

### `spawn_lure`

Lure effects spawn extra wild Pokémon near the player.
- `max_active`: the most lured Pokémon alive at once, per player.
- `max_total`: the most lured Pokémon alive at once on the whole server (`0` for no limit). Every lured Pokémon is a wild Pokémon the server has to run, so on a busy server this matters more than `max_active`: 60 players at 3 each would be 180.
- `cooldown_seconds`: time between lure attempts, per player. Each attempt waits a random extra 0–25%, so players drift apart.
- `radius`, `min_distance`: lured Pokémon spawn within `radius` blocks of the player (4 to 16), but no closer than `min_distance`. Each attempt searches that area for spawn spots, so a bigger radius costs more; 8 is the same area as a Poké Snack.

The server runs at most one lure search per tick, and checks each player on their own tick of the second rather than everyone at once.

### `binder_tiers`

The binder sizes, in upgrade order. The first tier is the one the base recipe makes.
- `pages`: 1 to 20. Each page holds 9 Pokémon cards.
- `trainer_slots`: 0 to 9.
- `item_slots`: 0 to 6. Slot N boosts party slot N.
- `name`, `color`: the item name and the cover colour. A lang key `item.cobbleboosters.binder.<tier>` overrides the name, and the five default tiers have one, so `name` only shows for tiers you add (change a default tier's name in a resource pack's lang file).
- A binder whose tier is no longer in the list acts as the first tier.

To add a tier, add it here and add an upgrade recipe to a datapack:

```json
{ "type": "cobbleboosters:binder_upgrade", "from": "netherite", "to": "mythic",
  "ingredients": [ { "item": "minecraft:nether_star" } ] }
```

The upgrade keeps the cards and add-ons in the binder. If you make a tier smaller, cards that no longer fit go back to the player the next time they open that binder.

### `collection`

- `personal`, `team`: each section can be turned off and has a card limit. The team section needs FTB Teams and is per party team. With both sections off there is no collection at all, and spare cards stay in inventories.
- `binder_tab_without_addon`: give every binder the Collection tab. When off, a binder needs the Collection Link add-on; the Card Cabinet block always works.
- `workshop_without_addons`: give every binder a Workshop with all the Card Workbench actions.

The collection, dust balances and pity counters are saved with the world in `data/cobbleboosters_collection.dat`.

Set progress is saved in `data/cobbleboosters_sets.dat`.

### `effect_limit`

A limit on how many different effects a binder gives at once. Off with `max: 0` (the default).

- `max`: how many different effects count. The rest wait, in the binder's order, and show greyed out.
- `kinds`: which cards the limit covers, `pokemon` and/or `trainer`.
- `effects`: which effects count: `player` (player effects: attributes, potion effects, gear repair, magnet and throw power), `cobblemon` (the rest) or `all`.

Curses always count and never take a place. A player can switch an effect off by clicking it in the binder's effect list, which frees its place for a waiting one, and switch it back on while there is room.

### `editor`

- `permission_level` (2 to 4, default 2): the permission level needed for the data editor and the admin tools below.

### `item_cards`

- `pvp`: whether item card battle effects apply in player-vs-player battles. Off by default.
- `battle_effects`: set to `false` to turn off all item card battle effects. EXP, EV, friendship and cosmetic effects still work.

## Client config: `config/cobbleboosters-client.json`

Players can change these in game: **Mod Menu → CobbleBoosters → Config** (when Mod Menu is installed). Without Mod Menu, edit the file.

Each player's own file, read when the game starts.

```json
{ "card_preview": "shift", "card_preview_scale": 1.5, "models_in_inventory": true, "lured_icon": true }
```

- `card_preview`: when a card's tooltip shows the full card: `always`, `shift` or `never`.
- `card_preview_scale`: how big that card is drawn.
- `models_in_inventory`: set to `false` if screens with many cards are slow. Inventory icons then leave out the 3D Pokémon.
- `lured_icon`: a small card icon after the name of wild Pokémon that cards drew in (default `true`).

## Commands

All commands need permission level 2. Names without a namespace mean `cobbleboosters:` for cards, boosters and rarities, and `cobblemon:` for species.

| Command | Does |
|---|---|
| `/cobbleboosters give <players> <species> [rarity] [set]` | A newly rolled card, marked with a card set when one is given. |
| `/cobbleboosters random <players> [count]` | Cards of random species. |
| `/cobbleboosters booster <players> <booster> [count]` | Booster packs. |
| `/cobbleboosters boosters` | Lists every booster and how many species it can contain. |
| `/cobbleboosters trainer <players> <trainer_card>` | A trainer card. |
| `/cobbleboosters item_card <players> <item_card>` | An item card. |
| `/cobbleboosters meta <players> <meta_card>` | A meta card. |
| `/cobbleboosters addon <players> <addon>` | A binder add-on. |
| `/cobbleboosters dust get <player>` | Shows a player's dust. |
| `/cobbleboosters dust add <players> <amount>` | Adds dust; a negative amount takes it away. |
| `/cobbleboosters dust set <players> <amount>` | Sets dust. |
| `/cobbleboosters effects [player]` | The effect totals from a player's worn binder. |
| `/cobbleboosters pools <species>` | What a species' cards can roll at each rarity. Use it to check data edits. |
| `/cobbleboosters sets <player>` | A player's progress in every card set: cards in it out of its size, and the levels reached. |
| `/cobbleboosters sets reset <players> [set]` | Clears a player's progress in one set, or in all of them: cards in its pockets (locked ones too) go back to the player, and owned slots and reached levels are forgotten, so level rewards are given again when reached again. An `owned` set fills again at once from the cards the player still has, and gives those rewards again straight away. The set can be one no longer in the data, to give back the cards still kept for it (`sets <player>` lists them). |
| `/cobbleboosters sets complete <players> <set>` | Fills every open slot of the set with a new card that fits it, for support tickets: the slot's lowest allowed rarity (or a rolled one), its form, marked with the set; a hand-made card slot gets that card. `owned` sets record them as had. Nothing is given to the player except level rewards, which follow as usual. Slots no card can be made for (an unknown species, a form no rarity allows) are listed. |

## Data editor

CobbleBoosters' data can be changed in game, live, without `/reload` or a restart. An edit is checked by the same code that loads datapacks, so an edit the loader would reject (an unknown effect, a bad field) is refused with the loader's error and nothing changes.

- **Where edits go.** Each edited entry is saved as a JSON file in `<world>/cobbleboosters/editor/<namespace>/<folder>/<name>.json`, in the same layout and format as a datapack's `data/<namespace>/cobbleboosters/`. These files go on top of the datapacks every time card data loads, so they survive restarts and `/reload` (files changed by hand are picked up on `/reload` too). An id must work as a file name: no empty, `.` or `..` parts. A file replaces the datapack entry with the same id, and `"disabled": true` switches an entry off.
- **Going live.** Saving rebuilds only CobbleBoosters' data, with the edits included, and sends it to every player. Effect totals, tooltips, boosters and sets follow at once. Cards players are carrying, have in ender chests, worn binders, collections and set pockets are updated to the new values, foil effects included; other cards update when they next load.
- **Two admins on one entry.** The editor screen sends a fingerprint of what it opened. If the entry changed since then, the save is refused and names who changed it.
- **History.** Every save is logged in `<world>/cobbleboosters/editor_history.jsonl` with an id: who, when, what, and each file before and after. Undo puts a save's files back as they were before it (all of them, for a `clear all`), as a new save. Undo again goes one save further back; it doesn't undo the undo. A save whose files were changed again later is only undone with `force`, so later edits aren't lost by accident.
- **Export.** Writes the edits as a datapack zip in `<world>/cobbleboosters/editor_exports/`, ready to ship in a modpack. Load it above the datapacks it changes, clear the editor layer, and the data is the same.

### The editor screen

`/cobbleboosters editor` (as a player) opens the editor screen. It fits any GUI scale: the list is on the left, the open entry in the middle, and on wider screens (840 GUI pixels and up, for example 1440p at GUI scale 2 or 3, or 1080p at scale 2) the preview, problems, Tools and History sit beside the entry instead of in place of it.

- **The folder button** (top left, with the entry count) opens a list of the data folders in groups, each with its entry count, `✎` and the number of edited entries, and `●` and the number with unsaved edits; click one, or use the arrow keys, a letter and Enter. **Search** filters the entries (Ctrl+F). Each entry starts with a mark: `·` from a datapack, `✎` edited, `+` made in the editor, `○` disabled, `!` broken (it failed to load). On a narrow list the entries are grouped by namespace. On a very small screen (under 400 GUI pixels wide) there is no list: the entry button at the top opens search and the list as a dropdown, and New and Duplicate move to the bottom row.
- Click an entry to open it. **Form** shows it as fields, for each of the folder's settings (from this page and data.md):
  - Short fields share a row (two, or three on a wide screen). Id fields suggest ids as you type (Tab or click to take one, Escape to close the list). Lines (description, flavor) have ✕ to remove one and + to add one.
  - Lists of objects (card effects, set slots and levels, booster slots, pool entries) are tables, a row per item. Click a row to edit it in place, with the cursor in the cell you clicked; its other fields open under it. The buttons above the table add a row after the selected one, copy it, move it up or down, remove it, or paste rows (a JSON list of objects, or one per line: a list of species becomes a slot each). In a row's box, Up and Down select the row above or below, Alt+Up and Alt+Down move the row, Ctrl+D copies it, and Enter in the last column adds a row. Shift-click a row, or Shift+Up and Shift+Down, to select several rows: copy, move and remove then act on all of them, and Ctrl+Shift+C copies them as JSON (paste them into another table with ⎘). Big tables (a set's slots) have a filter box.
  - Nested values are a one-line JSON box with **…** beside it. For a set level's reward, an effect's set gate, a set's `fill` and `drop_mark`, a booster's `god_pack`, and selectors (pools, species rules, a booster's `species`, card drops), and weights lists, **…** opens the value as a form of its own: Done puts it back, Cancel or Escape drops it (asking if you changed something), **JSON** edits it as text. Values inside it with forms (a `not` selector, say) open over it the same way. Any other value opens on several lines as text (Done is greyed while it isn't valid JSON; Ctrl+Enter is Done).
- **The selector form** has type, label, generation, egg group and species (each takes one or several, comma separated, with suggestions), always, `not`, and `any_of` / `all_of` as tables of selectors. Under it, a line says how many species match now, with the first few.
  - Less used fields sit in groups that close: **Art** (colour, icon, player art), **More** (weight, drops, disabled) and **Other fields** (keys the form doesn't know). They start open on tall screens and closed on short ones; a group with an error opens itself.
  - Sets, boosters and effect pools have pages: **General**, and a page for each big list (a set's slots and levels), so a long list gets the whole form.
  - An error shows in red under the field it names, and as a red `!` on table rows and page tabs. Errors about a list item say which one (`slot 3:`, `effect 2:`, `entry 4:`), so the right row is marked.
  - Fields a file has that the form doesn't know are listed under Other fields, so nothing is hidden or lost; **Add field** adds one by name.
- **JSON** shows the whole file as text; the edit carries across.
- The line above the entry shows its id and state, and `● unsaved` while your edit differs from the server's copy (`⚠ changed on server` if someone else saved it meanwhile; the line under the entry names who). Then the line under the entry offers **Take theirs** (load their version, dropping your edit) or **Keep mine** (your next Save goes over theirs).
- **Save** (Ctrl+S) checks the edit with the data loader and makes it live; a refused save changes nothing. The line under the entry shows the last result; click it for all of it, and click an error there to go to its field. **Next ▸** goes from one field with an error to the next (switching page and selecting the table row). **Revert** goes back to the datapack version (or removes an entry made in the editor). **Disable** / **Enable**. **Test ×100** (boosters only) opens the booster 100 times without giving anything and shows the counts in Tools.
- Opening another entry or changing folder keeps your unsaved edit: the entry shows `●` in the list, and opening it again puts the edit back (if someone saved it meanwhile, you get Take theirs / Keep mine). Edits are kept until you close the screen; closing with unsaved edits lists them and offers **Go to one**, **Discard all and close** or **Cancel** (with only the open entry unsaved: **Save**, **Discard** or **Cancel**). A new entry that was never saved is asked about before you leave it.
- **New** and **Duplicate** ask for the id (Duplicate fills in the open id with `_copy`, ready to rename). Nothing is saved until you press Save.
- **History** (a tab, or a panel on wide screens) shows the latest saves in columns; click **Undo** on one to undo it (Shift-click to undo over later edits), or click a save to open the entry it changed. **This entry only** narrows it to the open entry. **Export zip** writes the edits as a datapack zip.
- **Tools** runs the admin commands below from the screen, with their output shown there: type a command (what follows `/cobbleboosters`) and press Run or Enter, or click a preset to fill one in with the open entry's id. The presets fit the folder (find, give, retire, test, reroll, a player's sets); **All ▾** lists every preset (plus a pool check, applying remaps and exporting as a folder). Retire and reroll run as a dry run first: read the count, then press **Run with confirm** to do it. Up and Down in the box go through the last 10 commands. The commands check permissions as usual.
- **Preview:** trainer, item and meta cards and boosters show the card as players get it: in its own panel on wider screens, or as an icon at the top right (hover it for the full card, or click it to pin the card in place of the entry list; ✕ or another click brings the list back). While you edit, it follows your edit a moment after you stop typing (`your edit`; `updating…` while it catches up). If the edit can't be built yet, it shows the saved version and says why. A tall card is shrunk to fit its panel, down to half size; hover it for the full card.
- **Problems** (a panel on wide screens) lists the open entry's errors (click one to go to its field), then every broken entry in the data with its first errors; click one to open it. Errors not about one entry (a file that isn't valid JSON) are listed at the end.
- On wide screens, **»** folds the side panels away to give the entry more room, and **«** brings them back.

Every action is checked on the server against `editor.permission_level`; the screen only asks.

| Command | Does |
|---|---|
| `/cobbleboosters editor` | Opens the editor screen. |
| `/cobbleboosters editor list <folder> [filter]` | Entries in a data folder (`set`, `trainer_card`, `effect`, ...). `[edited]` marks an edited datapack entry, `[editor]` one made in the editor, `[off]` a disabled one. |
| `/cobbleboosters editor get <folder> <id>` | The entry's JSON as it is now, and its fingerprint. |
| `/cobbleboosters editor set <folder> <id> <json>` | Saves the whole entry (from the console: chat commands are limited to 256 characters). |
| `/cobbleboosters editor disable <folder> <id>`, `enable ...` | Switches an entry off or on. |
| `/cobbleboosters editor clear <folder> <id>`, `clear all` | Back to the datapack version (removes the edit). |
| `/cobbleboosters editor history [count]` | The latest changes, each with its save id. |
| `/cobbleboosters editor undo [save] [force]` | Undoes a save by its id (default: the newest one not undone yet). |
| `/cobbleboosters editor export [folder]` | Exports the edits as a datapack zip, or with `folder` as a plain datapack folder. |
| `/cobbleboosters editor retire effect\|card\|booster <old> <new>\|none confirm` | Retires an id that's no longer in the data (disable it first) in one step: writes the remap (`<new>`, or `none` to take an effect off; cards and boosters need a replacement) to the `cobbleboosters:editor_retired` remap file in the editor layer, and updates every reachable card at once. Without `confirm` it only says how many reachable cards would change: Undo brings back the remap file, not the cards. |
| `/cobbleboosters find effect\|card\|set <id>` | Counts reachable cards (as above) with an effect, of a species or hand-made card, or marked with a set. Check the reach of a change before making it. |
| `/cobbleboosters cards refresh` | Updates every reachable card to the current data (values, remaps) now, instead of when it next loads. |
| `/cobbleboosters test_booster <booster> [count]` | Opens a booster `count` times (default 100) without giving anything, and shows the cards by rarity and how many species came up. |
| `/cobbleboosters reroll held confirm`, `reroll effect <id> confirm` | Rerolls the effects of the Pokémon card in your hand, or of every reachable card with that effect, from the current pools. Without `confirm` it only warns: players lose their rolls. |

The editor changes CobbleBoosters' data only. Cobblemon species and spawns, textures, and card art (a resource pack) stay with their own tools.

## Items for loot tables, quests and shops

Cards and packs are single items told apart by data components:
- a booster pack: `cobbleboosters:booster_pack[cobbleboosters:booster="cobbleboosters:standard"]`
- a binder add-on: `cobbleboosters:binder_addon[cobbleboosters:binder_addon="cobbleboosters:loupe"]`
- a binder of a given tier: `cobbleboosters:binder[cobbleboosters:binder_tier="gold"]`
- dust: `cobbleboosters:card_dust`

Pokémon cards have randomly picked effects (their values come from data), so give cards with the commands above rather than writing the components by hand.
