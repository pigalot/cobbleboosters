# Changelog

## 0.4.0

**Compatibility:** client and server must run the same version (new set, editor and sync packets). Saved data from 0.3 loads as it is.

### Card sets
- Sets (`set/<id>.json`): numbered lists of cards to collect, grouped by series. Slots name a species (with form and rarities) or a hand-made card; `fill` adds a slot for every species a selector matches. See "Sets" in docs/data.md.
- Three modes: `slotted` (cards go in the set's pockets and can come out), `locked` (they never come out) and `owned` (a slot fills the first time the player has a fitting card).
- Levels (half, complete, any count or share) with rewards given once per player: boosters, cards, items, dust, commands.
- A higher-rarity card can be swapped into a filled pocket, by clicking it or with Fill. The old card comes back (`slotted`) or turns to dust (`locked`), set by the new `replaced` field.
- Set marks: cards that drop in a set's dimensions are marked with it (`drop_mark`), set boosters pull from a set's slots, and marked cards show their set number on the face. The Workbench won't take a marked card to a rarity its set has no slot for.
- Set-gated effects: an effect or a trainer card's effect entry can stay off until a set level, then scale with the set's rarity score (each rarity has a `set_weight`), its completion, or not at all. Card tooltips show whether it is on and how strong.
- The Sets tab in binders and the Card Cabinet: the set list by series, numbered pockets, levels with progress and rewards, Fill from collection.
- Quests: the `cobbleboosters:card` trigger gets `set_level`; new statistics `set_levels` and `sets_completed`.
- Commands: `/cobbleboosters sets <player>` (progress, listed by series), `sets reset`, `sets complete` (fills a player's open slots, for support tickets).

### Card data
- Effect pool entries can be `guaranteed`: every matching card gets them, outside `effect_rolls`.
- Card drop rules and booster sources take `dimensions` / `exclude_dimensions`.
- Server config `effect_limit` (how many effects count, of which card kinds and effects), with switches per effect in the binder's Equipped list.
- A load warning for species and rarities whose cards would roll no effects.

### Data editor
- `/cobbleboosters editor` (permission level from `editor.permission_level`, default 2) opens an in-game editor for every CobbleBoosters data folder. Saves go live without `/reload`, are checked by the loader first, and are kept in the world as a datapack layer over the installed datapacks.
- Each entry is a form built for its folder: tables for lists, pages for set slots and levels, booster slots and pool entries, suggestions for ids, and sub-forms for rewards, set gates, selectors (with a live count of the species they match), fills and drop marks. The JSON view is always there.
- Errors are shown at the field and row they are about, with a problems list for every broken entry and Next to go from one to the next.
- A card preview shows trainer, item and meta cards and boosters as players get them, following unsaved edits.
- Unsaved edits are kept per entry while you look at others. If someone else saved the entry meanwhile, you choose Take theirs or Keep mine.
- History with undo, disable and enable, revert, and export as a datapack zip or folder.
- Tools: find, refresh and reroll cards, test a booster, retire an effect, card or booster (remapping cards players have), and command presets for the open entry.
- Works at every GUI scale, from a 320-wide screen up to 1440p.

### Fixes
- Per-set level names translate by level id (`half`, `complete`) when a level has no name.
- A `"set"` gate on a trainer card's perk entry was ignored; perks can now be tied to a set, as the docs said.
- Merging or ranking up a card no longer keeps an effect that only another set's pools give.
- Set files report a negative reward `dust`, a reward booster count below 1 and a `drop_mark.weight` of 0 or below, instead of accepting them.

## 0.3.1

- A mod icon (shown in Mod Menu and the mod list).
- Mega Showdown listed as a suggested mod.

## 0.3.0

**Compatibility:** client and server must run the same version (new blocks, the Card Display, card text and badge data sent to clients). Back up the world before switching from Cobblemon Cards.

### Quests, goals and the Card Dex
- Card Dex: every species a player has had a card of, credited from what they already own on joining.
- Statistics (boosters opened, God Packs, cards pulled, card drops, dusted, graded, crafted, Card Dex size) and a CobbleBoosters advancement tab, with a `cobbleboosters:card` trigger for pack-made goals ("complete Gen 1"). FTB Quests' Stat and Advancement tasks use them with no extra setup (see docs/progress.md).

### Cards and blocks
- Card Display: a pedestal showing one card (facing one way, or turning).
- Cards in the world (item frames, dropped, Card Displays) draw from baked faces: 100 cards in item frames cost about 0.3 ms a frame instead of about 12.
- Team badges: trainer cards with `team_badge` whose effects also count for the wearer's online FTB Teams party (server settings `team_badges`). Four generic badges ship (Explorer, Scholar, Collector, Ranger); a server can add its own clan badges with a logo as the art (see "Player cards and clan cards" in data.md).
- `flavor` text for trainer, item and meta cards: italic lines under the description, on the card and in the tooltip.

### Mega Showdown (optional)
- With it installed, cards can be Mega, Mega X/Y/Z, Primal (16% from Rare up, 20% stronger) or Gigantamax (8% from Double Rare up, 30% stronger), drawn with Mega Showdown's models. Card form groups take `requires`: without those mods a group rolls no new cards, and cards that already have its forms keep their multiplier.
- Power Spot: the `power_spot` effect lets the wearer Dynamax anywhere, as if a Power Spot block were near. Ships on the Power Spot trainer card and the Wild Area Badge team badge (for the whole online team).
- A card dropped by a Pokémon keeps its form only within that form group's rarity bounds (no Common Mega or Gigantamax cards); Meowstic's Mega cards are named Male and Female.

### Switching from Cobblemon Cards
- Placed Cobblemon Cards blocks are kept (before, the game deleted them and what they held). Each is swapped when its chunk loads: an empty cabinet or station becomes ours, a holo projector showing one card a Card Display, and a block holding items a barrel with them and the new block's item. Set by `blocks` in the legacy data.
- Cobblemon Cards Plus 1.0.4 (APS Winter Wonderland 1.1): its APS packs convert to the nearest shipped booster instead of all becoming the standard one, and the APS compatibility datapack (separate download) makes them exact.
- Cards Plus custom cards with no `custom_cards` mapping are paid out as dust (`unmapped_custom_cards`: `dust` or `keep`).
- Old items with no mapping (frames, Champion Ribbon, Instant Dex and others) can be cleared: `unmapped_items` pays dust for each or removes them (default: kept); one item can be mapped to `{"remove": true}`.
- Old cards with more than one part after the species (`darmanitan_galarian_zen`, `calyrex_ice_rider`) now convert.
- A datapack's legacy mapping always overrides the shipped one.

### Fixes
- No more "missing textures" warnings for the card and booster models in the client log.
- An open binder's summary updates when a teammate changes badges.

## 0.2.2

**Compatibility:** no network changes: 0.2.1 clients can join a 0.2.2 server, though updating clients too is best.

- Typed lures no longer recalculate every spawn entry's types at every spot (the 0.2.1 lure was about twice as costly on busy servers).
- Player cards can drop for the winner when their player loses a battle against other players (`defeat_drop` on a trainer card: a chance, with a cooldown per loser and winner that starts on every try). Forfeits don't count.

## 0.2.1

**Compatibility:** client and server must run the same version (ride bonuses, player cards and the lured icon add network data).

- Wild Pokémon that cards drew in show a small card icon after their name until caught (client setting `lured_icon`).
- Client settings screen in Mod Menu (card preview, preview size, 3D models on card icons, lured icon).
- Potion effects from cards and curses no longer show icons at the top of the screen (server `potion_effects` settings turn them back on).
- `ride_stat` item card effects: faster, quicker, better jumping mounts, as a bonus past Aprijuice (capped by server `riding.max_bonus`) or as temporary boost points; the Swift Saddle item card.
- `bait` effects: Cobblemon Poké Snack effects on lure spawns, done by Cobblemon's own bait code. Ships EV-yield lures (only Pokémon that give a chosen EV), egg group lures, natures, IVs, gender, alpha and friendship effects (not in the shipped pools).
- Trainer cards about a player: `"player": "<name or UUID>"` draws that player's skin as the card art (a 3D figure, or just the head with `"player_art": "head"`).
- `magnet` trainer card effect: nearby items and experience drift to you (sneak to pause); the Magnet Collector trainer card.

## 0.2.0

First public release. CobbleBoosters replaces Cobblemon Cards and Cobblemon Cards Plus, and converts their items (see [docs/migration.md](docs/migration.md)).

**Compatibility:** the client and the server must run the same version. Cards and two network packets carry more data than 0.1.0 (card forms, god packs, player switches).

### Cards and binders
- Pokémon cards for every Cobblemon species, with rarities, effects and perks from data; values come from data, so balance changes apply to cards players already own.
- Trainer cards, item cards (effects for one party Pokémon) and meta cards (change another card or a booster).
- Regional form cards (Alolan, Galarian, Hisuian, Paldean): the form's model, name and types, stronger effects; cards dropped by a regional Pokémon keep its form. Mega cards are ready but off until a pack adds Mega models.
- Binders worn as an accessory, in tiers, with pages of pockets, trainer and item slots, and add-ons; a personal and team collection.
- Binder switches for card spawns, potion effects and wild Pokémon changes.
- Curses as options (not in the shipped pools): Curse of Binder, weak arms, rain and storm, negative potions and attributes.

### Effects
- 257 effects: attributes, potion effects (including the pack's mods), catch rate, shiny chance, EXP, card drops, spawn lures by type, lure rarity, wild size and level (Humongo, Teensy), hidden abilities, perfect IVs, extra drops, fishing, gear repair, and battle, EXP, EV, friendship and cosmetic effects for item cards. The full list is in [docs/reference.md](docs/reference.md).

### Boosters and economy
- Data-driven boosters and booster generators (one per generation and type), with art and a reveal screen.
- God packs (1% per booster) and the God Pack Charm.
- Boosters in chest loot and CobbledGacha capsules; optional boosters for NPC battle wins.
- Wandering traders sell cards for Card Dust.
- Dust, random and Pokédex crafting, merging, trade-ups, grading, finishes and auto-dust, all set in data.

### For pack makers and admins
- Every default can be overridden or switched off (`"disabled": true`) from a datapack; see [docs/data.md](docs/data.md#changing-the-defaults).
- `remap` data retires an effect, perk, card or booster and swaps it for another on cards players already own.
- `legacy` data sets how Cobblemon Cards items convert.
- Server config for binder tiers, stacking, perks, lures, wild effects, collections and item cards.
- JEI plugin, resource pack support for card, frame, foil and booster art, and lured Pokémon tagged `cobbleboosters_lured`.

## 0.1.0

Internal test builds.
