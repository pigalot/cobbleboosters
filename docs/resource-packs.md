# Card and pack art

This page is for resource pack makers. Every part of a card's look can be replaced by putting a PNG at the right path; anything you don't replace keeps the default. Press F3+T in game to reload resource packs.

## How a Pokémon card is drawn

A card is 64 × 88 "card pixels". Your images can be any size with the same shape (for example 256 × 352); they are stretched to fit. The layers, back to front:

1. **Background**, tinted with the Pokémon's first type colour.
2. **Art**: your image if there is one, otherwise a picture of the Cobblemon 3D model, rendered once and cached.
3. **Foil shine**, if the card has a finish (some finishes draw it in a different layer; see [Finishes](#finishes-shiny-and-grade)).
4. **Frame**, tinted with the rarity colour.
5. **Text**, only on the large preview: name, Pokédex number, types and the rarity symbol.

The card back shows from behind, for example when held.

## Pokémon cards

| To replace | Put the file at | Notes |
|---|---|---|
| The whole face, one rarity | `assets/<ns>/textures/cobbleboosters/card_full/<species>/<rarity>.png` | Replaces background, art, frame and text. |
| The whole face, every rarity | `assets/<ns>/textures/cobbleboosters/card_full/<species>.png` | |
| The art, one rarity | `assets/<ns>/textures/cobbleboosters/card_art/<species>/<rarity>.png` | For special art on Illustration Rares and the like. Fills the art window (52 × 40 by default). |
| The art, every rarity | `assets/<ns>/textures/cobbleboosters/card_art/<species>.png` | Used instead of the 3D model. |
| The frame, one rarity | `assets/cobbleboosters/textures/card/frame/<rarity>.png` | Not tinted. Leave the art window transparent. |
| The frame, default | `assets/cobbleboosters/textures/card/frame/default.png` | Tinted with the rarity colour; white parts take the full colour. |
| The background, one type | `assets/cobbleboosters/textures/card/background/<type>.png` | Not tinted. |
| The background, default | `assets/cobbleboosters/textures/card/background/default.png` | Tinted with the type colour. |
| The card back | `assets/cobbleboosters/textures/card/back.png` | |

`<ns>` and `<species>` come from the species id. Pikachu is `cobblemon:pikachu`, so its files go under `assets/cobblemon/` and are named `pikachu`. `<rarity>` is the rarity name, such as `hyper_rare`.

The game uses the first of these that exists: full card for the rarity, full card, art for the rarity, art, then the 3D model.

## Trainer, item and meta cards

| To replace | Put the file at |
|---|---|
| The whole face | `assets/<ns>/textures/cobbleboosters/trainer_full/<card>.png` |
| The art | `assets/<ns>/textures/cobbleboosters/trainer_art/<card>.png` |
| The background of one card (not tinted) | `assets/cobbleboosters/textures/card/trainer/<card>.png` |
| The default background (tinted with the card's `color`) | `assets/cobbleboosters/textures/card/trainer/default.png` |

Item cards use `item_full/`, `item_art/` and `card/item/`. Meta cards use `meta_full/`, `meta_art/` and `card/meta/`; their default background is a colour gradient and is not tinted.

Without an art image, the card shows its `icon` item. These cards use the same rarity frames as Pokémon cards.

## Finishes, shiny and grade

- **Foil shine:** `assets/cobbleboosters/textures/card/foil/<pattern>.png`, 64 × 88, tinted with the finish's `shine` colour. It scrolls sideways, so make it tile left to right. Where it is drawn depends on the pattern name:
  - `reverse`: behind the art, so only the card body shines
  - `etched` and `gold`: over the whole card, frame included
  - any other name, including `sweep` and `cosmos`: over the art, under the frame

  A finish's data chooses its pattern (see [economy.md](economy.md#finishes-foilnamejson)), so you can add new pattern files and point a finish at them.
- **Shiny:** the art shows the shiny model.
- **Grade and lock:** the large preview shows the grade on a gold plate in the top right of the art window, and a red lock in the top left.

## Booster packs

| To replace | Put the file at |
|---|---|
| One booster's whole face | `assets/<ns>/textures/cobbleboosters/booster/<booster>.png` |
| The default wrapper, tinted with the booster colour | `assets/cobbleboosters/textures/booster/wrapper.png` |
| The default overlay: crimps, shine and window border (not tinted) | `assets/cobbleboosters/textures/booster/overlay.png` |

A pack is 48 × 80 "pack pixels". The booster `type_fire` has the id `cobbleboosters:type_fire`, so its image is `assets/cobbleboosters/textures/cobbleboosters/booster/type_fire.png`.

Without an image, the default wrapper shows the booster's cover Pokémon in its window: the 3D model, or that species' `card_art` image if you made one. The cover is chosen in the booster's data (`"cover"`).

## Camera for the 3D art

`assets/<ns>/cobbleboosters/card_model/<species>.json` adjusts how one species' model is framed:

```json
{ "scale": 0.8, "offset_x": 0, "offset_y": -2, "rotation_y": 20, "aspects": ["alolan"] }
```

- `scale`: multiplies the default size, which fits the art window's height.
- `offset_x`, `offset_y`: in card pixels; a positive `offset_y` moves the model down.
- `rotation_y`: turns the model, in degrees.
- `aspects`: Cobblemon aspects to draw, such as `alolan` or `female`. Shiny cards add `shiny` themselves.

## Layout and colours

`assets/cobbleboosters/cobbleboosters/card_style.json`. The highest resource pack that has this file wins.

```json
{
  "width": 64, "height": 88,
  "art": [6, 13, 52, 40],
  "name": [6, 4, 52, 8],
  "info": [6, 56, 52, 24],
  "rarity_symbol": [44, 80, 16, 6],
  "text_color": "#202020",
  "model_scale": 1.0,
  "type_colors": { "fire": "#EE8130" }
}
```

- Rectangles are `[x, y, width, height]` in card pixels, with y going down.
- If you move the art window, change your frame texture to match.
- `type_colors` only needs the types you want to change.
- The file also sets the pack size (`booster_size`) and the cover window (`booster_art`).

Rarity colours and symbols come from the rarity data, not from resource packs; see [data.md](data.md#rarities-raritynamejson).
