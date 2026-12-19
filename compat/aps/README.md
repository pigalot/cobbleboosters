# APS Winter Wonderland compatibility datapack

The Cobblemon Cards Plus 1.0.4 APS packs (Christmas, Legends, Frost, Midwinter and others) as CobbleBoosters boosters
with the same Pokémon, slot sizes and rarity odds. Old APS pack items open as the matching booster instead of the
nearest shipped one. Generated from Cards Plus's own pack data by `tools/aps_compat.py`; run it again if the packs
change:

    python tools/aps_compat.py <path to cobblecards-plus jar>

Differences from Cards Plus:
- Rarities map as the migration maps them: epic is Double Rare, legendary Ultra Rare, mythic Special Illustration Rare.
- A pack's listed forms (`deerling_winter`, `darmanitan_galarian`) are its species; forms roll as usual.
- Cards Plus custom cards, per-pack shiny chances and buff levels have no counterpart. The Planets pack (custom cards
  only) and the Mystery pack keep the shipped mapping.

Install: zip the folder's contents (`pack.mcmeta` and `data/`) or copy the folder into the world's `datapacks` folder,
or the pack's global datapacks folder.
