# CobbleBoosters

A Cobblemon add-on for Fabric 1.21.1. Every Pokémon has a collectable card. Cards you keep in a binder, worn in an Accessories slot, give you bonuses: catch rate, shiny odds, EXP, potion effects, lures, and per-Pokémon battle effects. Rarities follow the Pokémon TCG, and almost everything is data that a modpack can change.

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

FTB Teams is optional. With it, party teams share a team section in the card collection.

## Documentation

Each document is written for one kind of reader.

| You are | Read |
|---|---|
| A player | [docs/playing.md](docs/playing.md): binders, packs, the collection, the Card Workbench. |
| Running a server | [docs/server.md](docs/server.md): config files and commands. |
| Making a modpack or datapack | [docs/data.md](docs/data.md) for cards, effects, boosters and drops; [docs/economy.md](docs/economy.md) for dust, crafting, grading, finishes, meta cards and binder add-ons. |
| Making a resource pack | [docs/resource-packs.md](docs/resource-packs.md): card, foil and booster art. |
| Working on the code | [docs/development.md](docs/development.md): building, tests, lint and how the code is laid out. |

## Building

You need JDK 21.

```
./gradlew build
```

The mod jar is in `build/libs`. See [docs/development.md](docs/development.md) for the test runs.

## Licence

Not decided yet. The placeholder in `fabric.mod.json` is All-Rights-Reserved.
