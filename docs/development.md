# Development

This page is for people changing the code. It assumes you know Kotlin and have made a Fabric mod before.

## Setup

- JDK 21. Gradle uses the `JAVA_HOME` JDK, so point it at a 21 before running anything.
- The build uses Architectury Loom with official Mojang mappings and split source sets.
- Versions are pinned in `gradle.properties` to match the APS Winter Wonderland modpack. Don't bump them unless the pack does.

## Gradle tasks

| Task | What it does |
|---|---|
| `./gradlew build` | Compiles, runs ktlint and the unit tests, and builds the jar in `build/libs`. |
| `./gradlew ktlintFormat` | Fixes the formatting problems ktlint can fix by itself. |
| `./gradlew runGametest` | Starts a headless server and runs the GameTest suite. Ends with `All N required tests passed` or a list of failures. |
| `./gradlew runClientTest` | Starts a client that makes a flat world, runs a script and saves screenshots to `build/clienttest/screenshots/`. It closes itself when done; a step stuck for 2 minutes fails the run. |
| `./gradlew runClient`, `./gradlew runServer` | Normal dev runs. Run the server after changes to check that no client class is used from `src/main`. |

The dev server doesn't exit after `stop`, because Cobblemon's battle engine thread keeps the JVM running. Stop the process.

## Source sets

| Folder | Contents | In the jar |
|---|---|---|
| `src/main` | Server and shared code, data and assets. Must not touch client classes. | yes |
| `src/client` | Screens, rendering, client networking. | yes |
| `src/test` | JUnit tests for code that doesn't need a running game. | no |
| `src/gametest` | GameTests: real server, mock players. | no |
| `src/clienttest` | The scripted screenshot client. | no |

Check `build/libs` after editing `build.gradle.kts`: nothing from the three test folders may end up in the jar.

## Code layout

Package `dev.pigalot.cobbleboosters`:

| Package | Contents |
|---|---|
| `data` | Loading datapack JSON. `CardDataManager` is the reload listener; it builds a `CardDataSet` (rarities, effects, pools, rules, boosters, drops, trainer and item cards) and the `EconomyData`. `CardDisplayRegistry` is the part of the data clients need, sent when a player joins and after `/reload`. |
| `card` | Card items and their data components. `CardRoller` rolls rarity and effects. `CardStatus` is grade, finish, shiny and lock. `CardDrops` handles Pokémon dropping their card. |
| `effect` | Turning cards into effects. `ActiveCardEffects` totals the worn binder once a second and applies attributes and potion effects. `CobblemonHooks`, `ItemCardHooks`, `ItemCardBattles` and `SpawnLure` read those totals from Cobblemon events. |
| `binder` | The binder item, its menu, tiers and the upgrade recipe. |
| `collection` | The card collection and the per-player wallet, saved as world data in `CollectionStore`. `TeamLookup` reads FTB Teams by reflection, so FTB Teams isn't a build dependency. |
| `booster` | Booster items and `BoosterOpener`, which rolls a pack's contents. |
| `economy` | `EconomyRules` has the dust, merge, trade-up, grading and meta card rules. `EconomyService` applies them to items and wallets. `WorkbenchMenu` and `Workbenches` are the menu and the two blocks. |
| `command`, `config`, `registry` | Commands, the server config file, and registration of items, blocks, components, menus and recipes. |

Client code (`src/client`, package `...client`): the screens, `CardRenderer` and `CardStyle` for drawing cards, and `ModelArtBaker`, which renders a Cobblemon model to a texture once so cards don't draw 3D models every frame.

## Rules the code follows

- **The server decides.** Rolls, crafting, grading and collection changes all happen on the server. The client sends a button press or a payload, and the server checks it before acting.
- **Item data is data components**, each with a codec and a network stream codec, registered in `ModComponents`.
- **Tuning is data, not code.** If a number could reasonably differ between modpacks, it belongs in a JSON file or the config, with the default in `src/main/resources`.
- **Rules without game state go in plain classes** (`CardRoller`, `BoosterOpener`, `EconomyRules`, `CardDropRoller`) so they can be unit tested. Code that touches players, items or the world calls into them.
- **Prefer Cobblemon events, then Fabric events.** Mixins only when neither works.
- **Optional mods** are reached by reflection or a class that only loads when the mod is present, never as a hard dependency.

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
