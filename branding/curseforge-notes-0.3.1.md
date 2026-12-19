- A mod icon (shown in Mod Menu and the mod list).
- Mega Showdown listed as a suggested mod.

### 0.3.0

**Compatibility:** client and server must run the same version (new blocks, the Card Display, card text and badge data sent to clients).

#### Quests, goals and the Card Dex
- Card Dex: every species a player has had a card of, credited from what they already own on joining.
- Statistics (boosters opened, God Packs, cards pulled, card drops, dusted, graded, crafted, Card Dex size) and a CobbleBoosters advancement tab, with a `cobbleboosters:card` trigger for pack-made goals ("complete Gen 1"). FTB Quests' Stat and Advancement tasks use them with no extra setup (see docs/progress.md).

#### Cards and blocks
- Card Display: a pedestal showing one card (facing one way, or turning).
- Cards in the world (item frames, dropped, Card Displays) draw from baked faces: 100 cards in item frames cost about 0.3 ms a frame instead of about 12.
- Team badges: trainer cards with `team_badge` whose effects also count for the wearer's online FTB Teams party (server settings `team_badges`). Four generic badges ship (Explorer, Scholar, Collector, Ranger); a server can add its own clan badges with a logo as the art (see "Player cards and clan cards" in data.md).
- `flavor` text for trainer, item and meta cards: italic lines under the description, on the card and in the tooltip.

#### Mega Showdown (optional)
- With it installed, cards can be Mega, Mega X/Y/Z, Primal (16% from Rare up, 20% stronger) or Gigantamax (8% from Double Rare up, 30% stronger), drawn with Mega Showdown's models. Card form groups take `requires`: without those mods a group rolls no new cards, and cards that already have its forms keep their multiplier.
- Power Spot: the `power_spot` effect lets the wearer Dynamax anywhere, as if a Power Spot block were near. Ships on the Power Spot trainer card and the Wild Area Badge team badge (for the whole online team).
- A card dropped by a Pokémon keeps its form only within that form group's rarity bounds (no Common Mega or Gigantamax cards); Meowstic's Mega cards are named Male and Female.


#### Fixes
- No more "missing textures" warnings for the card and booster models in the client log.
- An open binder's summary updates when a teammate changes badges.
