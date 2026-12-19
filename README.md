# CobbleBoosters

A Cobblemon add-on for Fabric 1.21.1. Every Pokémon has a collectable card. Cards you keep in a binder, worn in an Accessories slot, give you bonuses. Rarities follow the Pokémon TCG, and almost everything is data that a modpack can change.

- **Effects:** catch rate and shiny odds (overall or per type), lures that bring Pokémon to you, EXP, card drops, wild spawns that are bigger, smaller, higher or lower level, or have hidden abilities or perfect IVs, rarer lure spawns, extra item drops, faster Poké Rod bites, gear that repairs itself, player attributes and potion effects (including effects from other mods in the pack, used only when those mods are installed).
- **Perks:** named, levelled effect bundles such as Fire Rate Up II, shown on the card by name and description.
- **Fixed values:** an effect is always worth the same on cards of the same rarity and grade, and balance changes in data apply to cards players already have.
- **Trainer and item cards:** trainer cards boost the player; item cards boost one Pokémon in the party, in and out of battle.
- **Boosters and drops:** packs by generation, type and more, opened with a reveal; Pokémon can drop their card when caught or defeated.
- **Economy:** the Card Workbench turns spare cards into dust and dust into crafted, merged, traded-up and graded cards; finishes (Holo, Cosmos, Etched, Gold), shiny cards and meta cards; binder tiers and add-ons that bring the Workbench into the binder.
- **Collection:** a personal card store, and a shared team store with FTB Teams, through the Card Cabinet or a binder.

It was written for the APS Winter Wonderland modpack, to replace Cobblemon Cards and Cobblemon Cards Plus. It is a separate design and shares no code or assets with those mods.

Not affiliated with Cobblemon, The Pokémon Company, Nintendo or Game Freak.

## Requirements

| Mod | Needs | Built and tested with |
|---|---|---|
| Minecraft | 1.21.1 | 1.21.1 |
| Fabric Loader | 0.20.1 or newer | 0.20.1 |
| Fabric API | any 1.21.1 build | 0.116.19+1.21.1 |
| Fabric Language Kotlin | 1.14.4 or newer | 1.14.4+kotlin.2.5.0 |
| Cobblemon | 1.8.4 up to (not including) 1.9 | 1.8.4 |
| Accessories | 1.1.0-beta.54 or newer | 1.1.0-beta.54 |

Optional:
- **FTB Teams:** party teams share a team section in the card collection.
- **JEI:** shows the Workbench, Cabinet, binder and add-on recipes.

## Installing

Put `cobbleboosters-<version>.jar` in the `mods` folder of both the client and the server, with the mods above. Single player needs it on the client only.

## Documentation

Each document is written for one kind of reader.

| You are | Read |
|---|---|
| A player | [docs/playing.md](docs/playing.md): binders, packs, the collection, the Card Workbench. |
| Running a server | [docs/server.md](docs/server.md): config files and commands. |
| What changed | [CHANGELOG.md](CHANGELOG.md). |
| Switching from Cobblemon Cards | [docs/migration.md](docs/migration.md): how old cards, binders and boosters convert, and the mapping data. |
| Making a modpack or datapack | [docs/data.md](docs/data.md) for cards, effects, boosters and drops (and how to change or switch off any default); [docs/reference.md](docs/reference.md) for every effect, perk, pool, booster and card id the mod ships; [docs/economy.md](docs/economy.md) for dust, crafting, grading, finishes, meta cards and binder add-ons; [docs/progress.md](docs/progress.md) for the Card Dex, statistics, advancements and quests. |
| Making a resource pack | [docs/resource-packs.md](docs/resource-packs.md): card, foil and booster art. |
| Working on the code | [docs/development.md](docs/development.md): building, tests, lint and how the code is laid out. |

## Building

You need JDK 21.

```
./gradlew build
```

The mod jar is `build/libs/cobbleboosters-<version>.jar` (the `-sources`, `-packtest` and `-packbot` jars beside it are not for players). See [docs/development.md](docs/development.md) for the test runs.

## Licence

[Mozilla Public License 2.0](LICENSE), the same licence as Cobblemon's code. You can use CobbleBoosters in modpacks and build on it; if you change its files and share the result, those changed files stay under the MPL. CobbleBoosters ships no Cobblemon assets: cards draw the Pokémon models from the player's own Cobblemon install.
