# Development

This page is for people changing the code. It assumes you know Kotlin and have made a Fabric mod before.

## Setup

- JDK 21. Gradle uses the `JAVA_HOME` JDK, so point it at a 21 before running anything.
- The build uses Gradle 9.9 and Architectury Loom 1.17, with official Mojang mappings and split source sets. Loom 1.17 is needed because the FTB mods in the pack were built with it; older Loom refuses their jars.
- Versions are pinned in `gradle.properties` to match the APS Winter Wonderland modpack. Don't bump them unless the pack does.

## Gradle tasks

| Task | What it does |
|---|---|
| `./gradlew build` | Compiles, runs ktlint and the unit tests, and builds the jar in `build/libs`. |
| `./gradlew ktlintFormat` | Fixes the formatting problems ktlint can fix by itself. |
| `./gradlew runGametest` | Starts a headless server and runs the GameTest suite. Ends with `All N required tests passed` or a list of failures. |
| `./gradlew runClientTest` | Starts a client that makes a flat world, runs a script and saves screenshots to `build/clienttest/screenshots/`. It closes itself when done; a step stuck for 2 minutes fails the run. |
| `./gradlew runClient`, `./gradlew runServer` | Normal dev runs. Run the server after changes to check that no client class is used from `src/main`. |
| `./gradlew packtestJar`, `./gradlew packbotJar` | Test-only jars for the pack test setup (`../pack-test`): `/cbtest` server commands and a scripted bot client. Never ship them. |

The dev server doesn't exit after `stop`, because Cobblemon's battle engine thread keeps the JVM running. Stop the process.

## Source sets

| Folder | Contents | In the jar |
|---|---|---|
| `src/main` | Server and shared code, data and assets. Must not touch client classes. | yes |
| `src/client` | Screens, rendering, client networking. | yes |
| `src/test` | JUnit tests for code that doesn't need a running game. | no |
| `src/gametest` | GameTests: real server, mock players. | no |
| `src/clienttest` | The scripted screenshot client. | no |
| `src/packtest` | `/cbtest` commands for load runs on the pack test server (own jar). | no |
| `src/packbot` | The scripted bot client for multiplayer runs (own jar). | no |

Check `build/libs` after editing `build.gradle.kts`: nothing from the test folders may end up in the mod jar.

**Releasing:** upload only `build/libs/cobbleboosters-<version>.jar`. The `-sources`, `-packtest` and `-packbot` jars next to it are not for players.

## Code layout

Package `dev.pigalot.cobbleboosters`:

| Package | Contents |
|---|---|
| `data` | Loading datapack JSON. `CardDataManager` is the reload listener; it builds a `CardDataSet` (rarities, effects, perks, pools, rules, boosters, drops, trainer and item cards) and the `EconomyData`. `PerkDefinition` parses perks. Files with an unmet `requires` are left out quietly (`CardDataSet.skipped`). `CardDisplayRegistry` is the part of the data clients need, sent when a player joins and after `/reload`. |
| `card` | Card items and their data components. `CardRoller` rolls rarity and effects. `CardStatus` is grade, finish, shiny and lock. `CardDrops` handles Pokémon dropping their card. |
| `effect` | Turning cards into effects. `ActiveCardEffects` totals the worn binder once a second and applies attributes and potion effects. `Perks` combines perk levels and expands them into effects. `CobblemonHooks`, `WildHooks` (wild spawns, drops, fishing, gear repair), `ItemCardHooks`, `ItemCardBattles` and `SpawnLure` read those totals from Cobblemon events; `TickSpread` spreads per-player work over the ticks of a second. |
| `binder` | The binder item, its menu, tiers and the upgrade recipe. |
| `collection` | The card collection and the per-player wallet, saved as world data in `CollectionStore`. `TeamLookup` reads FTB Teams by reflection, so the mod jar doesn't depend on it. FTB Teams, FTB Library and Architectury API are on the compile classpath and in dev runs only, so `FtbTeamsGameTests` can check the reflection against real party teams. |
| `booster` | Booster items and `BoosterOpener`, which rolls a pack's contents. |
| `economy` | `EconomyRules` has the dust, merge, trade-up, grading and meta card rules. `EconomyService` applies them to items and wallets. `WorkbenchMenu` and `Workbenches` are the menu and the two blocks. |
| `command`, `config`, `registry` | Commands, the server config file, and registration of items, blocks, components, menus and recipes. |

Client code (`src/client`, package `...client`): the screens, `CardRenderer` and `CardStyle` for drawing cards, and `ModelArtBaker`, which renders a Cobblemon model to a texture once so cards don't draw 3D models every frame. `client.jei` is the optional JEI plugin (recipes for the workbench and binder upgrades); it only loads when JEI is installed.

Screens follow Cobblemon's look and are drawn in code, not from texture files, using `client.ui`:
- `Paint` draws plates, wells, buttons, dot fills and icons as pixel art. A screen paints its static background once into a `PaintedTexture`, and repaints it only when something it shows changes (tier, page, party, add-ons). Buttons are drawn every frame.
- `ScaledContainerScreen` lays a screen out at a fixed size in GUI pixels and draws it at the player's GUI Scale. When it doesn't fit, it uses the largest whole number of screen pixels per GUI pixel that does fit, so the pixel art and text stay crisp. Small labels use 3/4 size only where that lands on whole pixels.
- `binder.BinderLayout` holds the binder screen's positions. The menu's slots and the screen's drawing both read it. Card slots are drawn and hit-tested at card size: the screen overrides `renderSlot` and `isHovering`.

## Rules the code follows

- **The server decides.** Rolls, crafting, grading and collection changes all happen on the server. The client sends a button press or a payload, and the server checks it before acting.
- **Item data is data components**, each with a codec and a network stream codec, registered in `ModComponents`.
- **Tuning is data, not code.** If a number could reasonably differ between modpacks, it belongs in a JSON file or the config, with the default in `src/main/resources`.
- **Rules without game state go in plain classes** (`CardRoller`, `BoosterOpener`, `EconomyRules`, `CardDropRoller`) so they can be unit tested. Code that touches players, items or the world calls into them.
- **Prefer Cobblemon events, then Fabric events.** Mixins only when neither works.
- **Optional mods** are reached by reflection or a class that only loads when the mod is present, never as a hard dependency.

## Networking, caching and cleanup

These rules come from problems found in review; `RobustnessGameTests` checks most of them.

- **Packet size.** Minecraft drops the connection for a custom payload over 1 MiB, and `ByteBufCodecs.STRING_UTF8` stops at 32,767 characters. Anything that grows with a modpack's data or a player's cards must be chunked or use a bigger string codec. `syncPacketsStayWellUnderTheLimit` measures the real encoded sizes against a 256 KiB budget.
- **The collection** is sent as a chunked full copy when a binder or cabinet opens (only for sections the client doesn't already hold at the current revision), then as one small delta per change. Every section has a revision number; a client that gets a delta it can't apply asks for a fresh copy (`RESYNC`, answered at most once a second). `CollectionMirror` is the client side and is tested on its own.
- **Client state is reset on disconnect** (collection, wallet, economy data), so nothing from one server or world shows on the next.
- **Per-player caches** are `WeakHashMap`s keyed by `ServerPlayer`, or are cleared on disconnect. Binder results are cached by `ActiveCardEffects.BinderKey` (contents, tier, data reload count, config object), so an unchanged binder is never re-read and any change is seen at once.
- **Every start needs an end.** Per-battle state is cleared on `BATTLE_ENDED`, which Cobblemon also fires when a player flees. A battle removed without that event (a crash, another mod) is purged when the next battle starts. `fleeingClearsBattleState` starts a real battle and lets Cobblemon's own flee check end it; `vanishedBattlesArePurged` leaves a stand-in entry behind and starts a real battle to clear it.
- **Screens draw every frame.** Anything that scans a list (collection filters, the Pokédex list) is cached and rebuilt only when its inputs change.
- **Bad data never stops a load.** Each file is parsed on its own, and a failure is reported in `CardDataManager.loadErrors` and the log.

## Load

`LoadGameTests.sixtyHeavyPlayersStayCheap` gives 60 players a full Netherite binder each (45 Pokémon cards with finishes and grades, 5 trainer cards, 6 item cards including cosmetics) and a full party. It then runs the mod's per-player work for a simulated minute. It times only this mod, not Cobblemon or Minecraft, and logs a `Load test:` line. On the dev machine (December 2026):

| What | Time | Budget in the test |
|---|---|---|
| Steady play, 60 players | about 0.08 ms per tick (0.2% of a tick) | 1 ms |
| Every binder changing every second | about 0.37 ms per tick | 5 ms |
| Preparing a full collection sync (2,500 cards), server thread | about 0.4 ms | 5 ms |
| Encoding it (network thread, off the main thread) | 13–18 ms, 378 KB | not checked |

A full collection copy is only sent when the client's copy is out of date. Opening a binder again with nothing changed sends a few bytes, not 378 KB.

Not covered: lure spawns (Cobblemon's spawner, at most one attempt per player per cooldown) and particles from sent-out Pokémon (one `sendParticles` call per carded Pokémon every 10 ticks).

### On the real pack

`../pack-test` has a server copy of the pack with Carpet and the test-only `/cbtest` tools. `load_run.py` spawns 60 Carpet players and measures Spark's tick times through several phases. `--without-mod` runs the same steps with CobbleBoosters removed, and `--jfr` records a flight recording, which `analyze_jfr.py` turns into our share of the server thread and a breakdown of the slow ticks. Runs use a fresh world with a fixed seed, so runs with and without the mod are comparable.

Results on 2026-12-16 (60 players, median ms per tick over a minute):

| Phase | With CobbleBoosters | Without |
|---|---|---|
| Players only | 10.4 | 12.5 |
| Party, plus a full binder with the mod | 10.8 | 10.8 |
| Every player's lead Pokémon out | 64–71 | 62–70 |

CobbleBoosters was 0.56% of the server thread's time. The lag with 60 Pokémon out is the pack's and Cobblemon's: it's the same without the mod.

Repeated on 2026-12-17 after perks, the wild-spawn and repair effects and the pre-release clean-up: 0.47% of the server thread, with tick times inside the run-to-run spread above (the phase with every lead Pokémon out varies from about 56 to 79 ms between runs of the same build).

These runs found the spawn lure freezing the server (every player's lure search on one tick, and no server-wide cap). That's fixed in the lure itself (see `SpawnLure` and `TickSpread`).

## Game test batches

Game tests run side by side in one world. Cobblemon won't spawn into chunks that already hold enough Pokémon, so the tests that depend on spawning share the `spawn_lure` batch and run apart from the rest, and battle tests run in the `battles` batch. The real FTB Teams tests run in `ftb_teams`, apart from the tests that stand in for FTB Teams with `TeamLookup.override`. A test that puts Pokémon in the world removes them when it ends.

The test server sometimes logs a `ConcurrentModificationException` from chunk unloading after all tests have passed. It happened on the commit before the battle tests too, comes from Minecraft's shutdown, and doesn't affect results.

## Adding things

**A new effect type:** add an id to `EffectTypes` and give it a check in `EffectTypes.validate`. Then read its total where it applies: `ActiveCardEffects.sum(player, type)` for player effects, `PartyCardEffects.sum(...)` for item card effects. Add a default effect file, a lang line, and a game test that shows the effect working.

**A new card data folder:** read it in `CardDataManager.prepare`, parse it in its own `parse` function that throws `IllegalArgumentException` with a short message on bad input, and add the folder to `ShippedDataTest`.

**A new screen:** add steps to `ClientTestHarness` that open it and take screenshots, and look at them.

## Tests and lint

- Unit tests (`src/test`) cover the roll and economy rules and parse every shipped data file (`ShippedDataTest`).
- Game tests (`src/gametest`) cover features end to end. Every feature gets at least one, and `dataLoads` fails on any data error.
- ktlint runs as part of `build`, with the rules in `.editorconfig`. Kotlin warnings fail the build. If a warning can't be fixed, suppress it at the narrowest place with a comment saying why.

## Commits

- One feature or fix per commit.
- The first line says what changed, in under about 70 characters, with a short body if needed.
- Run `./gradlew build` and `./gradlew runGametest` before committing.

## Generated docs

`docs/reference.md` lists every id in the shipped data. After changing data files, regenerate it with `python tools/reference.py`; the unit test `ShippedDataTest` fails while it is out of date.
