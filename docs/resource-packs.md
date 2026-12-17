# Card and pack art

This page is for resource pack makers. Every part of a card's look can be replaced by putting a PNG at the right path; anything you don't replace keeps the default. Press F3+T in game to reload resource packs.

## How a Pokémon card is drawn

A card is 64 × 88 "card pixels". Your images can be any size with the same shape (for example 256 × 352); they are stretched to fit. The layers, back to front:

1. **Background**, tinted with the Pokémon's first type colour.
2. **Art**: your image if there is one, otherwise a picture of the Cobblemon 3D model, rendered once and cached.
3. **Foil shine**, if the card has a finish: Holo and Cosmos on the art; Reverse, Etched and Gold on the card around it.
4. **Plates**: the dark name and info plates (`textures/card/plates.png`, not tinted).
5. **Frame**, tinted with the rarity colour, in the rarity's frame weight, plus `frame/<weight>_overlay.png` if there is one (not tinted).
6. **Marks on the art's corners**: shiny sparkle (top left), grade badge (top right), padlock (bottom left), rarity symbol (bottom right).
7. **Text**: name and Pokédex number; types; up to three effects. In item frames only the name and types are drawn.

The card back shows from behind, for example when held.

## Pokémon cards

| To replace | Put the file at | Notes |
|---|---|---|
| The whole face, one rarity | `assets/<ns>/textures/cobbleboosters/card_full/<species>/<rarity>.png` | Replaces background, art, plates, frame, marks and text. A finish's shine is still drawn over it. |
| The whole face, every rarity | `assets/<ns>/textures/cobbleboosters/card_full/<species>.png` | |
| The art, one rarity | `assets/<ns>/textures/cobbleboosters/card_art/<species>/<rarity>.png` | For special art on Illustration Rares and the like. Fills the art window (52 × 40 by default). |
| The art, every rarity | `assets/<ns>/textures/cobbleboosters/card_art/<species>.png` | Used instead of the 3D model. |
| A form | any of the above with `<species>_<form>` for `<species>` (`vulpix_alola`) | Tried first for a form card (see `card_forms` in [economy.md](economy.md)), then the species' images. |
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

- **Foil shine:** `assets/cobbleboosters/textures/card/foil/<pattern>.png`, 64 × 88, tinted with the finish's `shine` colour. It scrolls sideways, so make it tile left to right. Where it is drawn is set by the finish's `placement` in data: on the art window only (Holo, Cosmos), or on the card body around the art, under the plates and frame (Reverse Holo, Etched, Gold).
  A finish's data chooses its pattern and placement (see [economy.md](economy.md#finishes-foilnamejson)), so you can add new pattern files and point a finish at them.
- **Shiny:** the art shows the shiny model, and a sparkle mark sits on the art's top-left corner.
- **Grade and lock:** every full card face shows the grade on a badge at the art's top-right corner (tinted gold, silver or bronze by grade) and a padlock at its bottom-left corner when the card is locked.

## Booster packs

| To replace | Put the file at |
|---|---|
| One booster's whole face | `assets/<ns>/textures/cobbleboosters/booster/<booster>.png` |
| The default wrapper, tinted with the booster colour | `assets/cobbleboosters/textures/booster/wrapper.png` |
| The default overlay: crimps, shine and window border (not tinted) | `assets/cobbleboosters/textures/booster/overlay.png` |

A pack is 48 × 80 "pack pixels". The booster `type_fire` has the id `cobbleboosters:type_fire`, so its image is `assets/cobbleboosters/textures/cobbleboosters/booster/type_fire.png`.

Without an image, the default wrapper shows the booster's cover Pokémon in its window: `card_art/<species>/booster.png` if there is one, else that species' `card_art/<species>.png`, else the 3D model. The cover is chosen in the booster's data (`"cover"`).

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

`assets/cobbleboosters/cobbleboosters/card_style.json`. The highest resource pack that has this file wins. Keys you leave out keep the mod's values (shown here), and `type_colors` and `rarity_frames` only need the entries you change, so a pack can be as small as `{ "rarity_frames": { "rare": "studded" } }`.

```json
{
  "width": 64, "height": 88,
  "art": [6, 13, 52, 40],
  "name": [8, 3, 48, 10],
  "info": [7, 56, 50, 25],
  "text_color": "#F4F4F4",
  "grade_badges": { "1": "#C08850", "9": "#C8CCD4", "10": "#E8B93A" },
  "model_scale": 1.0,
  "type_colors": { "fire": "#EE8130" },
  "rarity_frames": {
    "common": "thin", "uncommon": "thin", "rare": "thick", "double_rare": "thick",
    "illustration_rare": "studded", "ultra_rare": "studded", "special_illustration_rare": "studded", "hyper_rare": "hyper"
  },
  "booster_size": [48, 80],
  "booster_art": [4, 26, 40, 31]
}
```

- Rectangles are `[x, y, width, height]` in card pixels, with y going down.
- The name bar shows the name and the dex number (on trainer, item and meta cards, a glyph for the kind: `textures/card/kind_trainer.png`, `kind_item.png`, `kind_meta.png`, tinted). The info box shows the types (or the card's category) on its first line, then the effects (or the card's description).
- `text_color` is for the name; the other lines use type, effect and rarity colours. Text sits on the dark plates in `textures/card/plates.png`, which are not tinted.
- `rarity_frames` picks the frame weight per rarity: `textures/card/frame/<weight>.png`, tinted with the rarity colour. The mod ships `thin`, `thick`, `studded` and `hyper`; a rarity not listed uses `frame/default.png`. A `frame/<rarity>.png` is used as it is, not tinted.
- If you move the art window, change your frame and plate textures to match.
- `type_colors` only needs the types you want to change.
- The grade badge is `textures/card/badge.png` (grey), tinted by `grade_badges`: each entry is the lowest grade that gets that colour (bronze from 1, silver from 9, gold at 10); the padlock and shiny sparkle are `lock.png` and `sparkle.png` (drawn as they are). Inventory icons use a simpler layout: larger art, no plates or text, the rarity colour along the bottom.
- The file also sets the pack size (`booster_size`) and the cover window (`booster_art`).

## Translations

All text the mod shows comes from `assets/cobbleboosters/lang/<locale>.json`; copy `en_us.json` and translate it. Names that come from data (effects, perks, rarities, trainer and item cards, finishes, boosters) use the lang keys listed in [data.md](data.md) and [economy.md](economy.md), and fall back to the name in the data file when a key is missing. Effect lines use `%s` for the value, for example `"cobbleboosters.effect.cobbleboosters.catch_rate": "%s Catch Rate"`.

Rarity colours and symbols come from the rarity data, not from resource packs; see [data.md](data.md#rarities-raritynamejson).
