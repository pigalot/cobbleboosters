# Reference: everything the mod ships

Every id in the mod's own data, for datapacks that change or add to it. Generated from the data files by `tools/reference.py`; don't edit by hand. Ids are written without the `cobbleboosters:` namespace, which is what a file means when it leaves the namespace out. How each kind of file works is in [data.md](data.md) and [economy.md](economy.md).

## Rarities

| id | order | weight | effects | effect scale | perk level |
|---|---|---|---|---|---|
| common | 0 | 5000 | 1 | 1.0 | 1 |
| uncommon | 1 | 2500 | 1 | 1.25 | 1 |
| rare | 2 | 1200 | 2 | 1.5 | 2 |
| double_rare | 3 | 450 | 2 | 2.0 | 2 |
| illustration_rare | 4 | 200 | 2 | 2.25 | 3 |
| ultra_rare | 5 | 100 | 3 | 2.75 | 3 |
| special_illustration_rare | 6 | 35 | 3 | 3.25 | 4 |
| hyper_rare | 7 | 12 | 3 | 4.0 | 5 |

## Effects

300 effects. *Value* is for a card of a rarity with effect scale 1; *cap* is the most all cards together give. *In pools* lists the effect pools that roll it (`(foil)`: only as a finish's extra effect); effects in no pool only come from trainer cards, item cards, perks or datapacks.

### Player effects (Pokémon cards and trainer cards)

| id | shows as | type | settings | value | cap | curse | needs mod | in pools |
|---|---|---|---|---|---|---|---|---|
| `armor` | N Armor | attribute | attribute=minecraft:generic.armor, operation=add_value | 0.75 | 8 |  |  | type_rock, type_steel |
| `armor_toughness` | N Armor Toughness | attribute | attribute=minecraft:generic.armor_toughness, operation=add_value | 0.4 | 4 |  |  | type_ice, type_steel |
| `attack_damage` | N Attack Damage | attribute | attribute=minecraft:generic.attack_damage, operation=add_multiplied_base | 0.03 | 0.4 |  |  | type_dragon, type_fighting, type_fire |
| `attack_knockback` | N Attack Knockback | attribute | attribute=minecraft:generic.attack_knockback, operation=add_value | 0.15 | 1.5 |  |  | type_dark, type_fighting |
| `attack_speed` | N Attack Speed | attribute | attribute=minecraft:generic.attack_speed, operation=add_multiplied_base | 0.03 | 0.3 |  |  | type_bug, type_electric, type_poison |
| `block_reach` | N Block Reach | attribute | attribute=minecraft:player.block_interaction_range, operation=add_value | 0.15 | 2 |  |  | type_psychic |
| `burning_time` | N Burn Time | attribute | attribute=minecraft:generic.burning_time, operation=add_multiplied_base | -0.075 | 0.75 |  |  | type_fire |
| `card_drop_chance` | N Card Drop Chance | card_drop_chance |  | 0.075 | 2.0 |  |  | general |
| `card_drop_chance_bug` | N Bug Card Drop Chance | card_drop_chance | type=bug | 0.115 | 2.0 |  |  | type_bug |
| `card_drop_chance_dark` | N Dark Card Drop Chance | card_drop_chance | type=dark | 0.115 | 2.0 |  |  | type_dark |
| `card_drop_chance_dragon` | N Dragon Card Drop Chance | card_drop_chance | type=dragon | 0.115 | 2.0 |  |  | type_dragon |
| `card_drop_chance_electric` | N Electric Card Drop Chance | card_drop_chance | type=electric | 0.115 | 2.0 |  |  | type_electric |
| `card_drop_chance_fairy` | N Fairy Card Drop Chance | card_drop_chance | type=fairy | 0.115 | 2.0 |  |  | type_fairy |
| `card_drop_chance_fighting` | N Fighting Card Drop Chance | card_drop_chance | type=fighting | 0.115 | 2.0 |  |  | type_fighting |
| `card_drop_chance_fire` | N Fire Card Drop Chance | card_drop_chance | type=fire | 0.115 | 2.0 |  |  | type_fire |
| `card_drop_chance_flying` | N Flying Card Drop Chance | card_drop_chance | type=flying | 0.115 | 2.0 |  |  | type_flying |
| `card_drop_chance_ghost` | N Ghost Card Drop Chance | card_drop_chance | type=ghost | 0.115 | 2.0 |  |  | type_ghost |
| `card_drop_chance_grass` | N Grass Card Drop Chance | card_drop_chance | type=grass | 0.115 | 2.0 |  |  | type_grass |
| `card_drop_chance_ground` | N Ground Card Drop Chance | card_drop_chance | type=ground | 0.115 | 2.0 |  |  | type_ground |
| `card_drop_chance_ice` | N Ice Card Drop Chance | card_drop_chance | type=ice | 0.115 | 2.0 |  |  | type_ice |
| `card_drop_chance_normal` | N Normal Card Drop Chance | card_drop_chance | type=normal | 0.115 | 2.0 |  |  | type_normal |
| `card_drop_chance_poison` | N Poison Card Drop Chance | card_drop_chance | type=poison | 0.115 | 2.0 |  |  | type_poison |
| `card_drop_chance_psychic` | N Psychic Card Drop Chance | card_drop_chance | type=psychic | 0.115 | 2.0 |  |  | type_psychic |
| `card_drop_chance_rock` | N Rock Card Drop Chance | card_drop_chance | type=rock | 0.115 | 2.0 |  |  | type_rock |
| `card_drop_chance_steel` | N Steel Card Drop Chance | card_drop_chance | type=steel | 0.115 | 2.0 |  |  | type_steel |
| `card_drop_chance_water` | N Water Card Drop Chance | card_drop_chance | type=water | 0.115 | 2.0 |  |  | type_water |
| `card_drop_luck` | N Card Drop Luck | card_drop_luck |  | 0.045 | 1.0 |  |  | general, general (foil) |
| `catch_rate` | N Catch Rate | catch_rate |  | 0.015 | 0.25 |  |  | general |
| `catch_rate_bug` | N Bug Catch Rate | catch_rate | type=bug | 0.03 | 0.5 |  |  | type_bug |
| `catch_rate_dark` | N Dark Catch Rate | catch_rate | type=dark | 0.03 | 0.5 |  |  | type_dark |
| `catch_rate_dragon` | N Dragon Catch Rate | catch_rate | type=dragon | 0.03 | 0.5 |  |  | type_dragon |
| `catch_rate_electric` | N Electric Catch Rate | catch_rate | type=electric | 0.03 | 0.5 |  |  | type_electric |
| `catch_rate_fairy` | N Fairy Catch Rate | catch_rate | type=fairy | 0.03 | 0.5 |  |  | type_fairy |
| `catch_rate_fighting` | N Fighting Catch Rate | catch_rate | type=fighting | 0.03 | 0.5 |  |  | type_fighting |
| `catch_rate_fire` | N Fire Catch Rate | catch_rate | type=fire | 0.03 | 0.5 |  |  | type_fire |
| `catch_rate_flying` | N Flying Catch Rate | catch_rate | type=flying | 0.03 | 0.5 |  |  | type_flying |
| `catch_rate_ghost` | N Ghost Catch Rate | catch_rate | type=ghost | 0.03 | 0.5 |  |  | type_ghost |
| `catch_rate_grass` | N Grass Catch Rate | catch_rate | type=grass | 0.03 | 0.5 |  |  | type_grass |
| `catch_rate_ground` | N Ground Catch Rate | catch_rate | type=ground | 0.03 | 0.5 |  |  | type_ground |
| `catch_rate_ice` | N Ice Catch Rate | catch_rate | type=ice | 0.03 | 0.5 |  |  | type_ice |
| `catch_rate_normal` | N Normal Catch Rate | catch_rate | type=normal | 0.03 | 0.5 |  |  | type_normal |
| `catch_rate_poison` | N Poison Catch Rate | catch_rate | type=poison | 0.03 | 0.5 |  |  | type_poison |
| `catch_rate_psychic` | N Psychic Catch Rate | catch_rate | type=psychic | 0.03 | 0.5 |  |  | type_psychic |
| `catch_rate_rock` | N Rock Catch Rate | catch_rate | type=rock | 0.03 | 0.5 |  |  | type_rock |
| `catch_rate_steel` | N Steel Catch Rate | catch_rate | type=steel | 0.03 | 0.5 |  |  | type_steel |
| `catch_rate_water` | N Water Catch Rate | catch_rate | type=water | 0.03 | 0.5 |  |  | type_water |
| `curse_fall_damage` | N Fall Damage | attribute | attribute=minecraft:generic.fall_damage_multiplier, operation=add_multiplied_base | 0.25 | 1 | curse |  |  |
| `curse_heavy` | N Gravity | attribute | attribute=minecraft:generic.gravity, operation=add_multiplied_base | 0.1 | 0.5 | curse |  |  |
| `curse_hunger` | N Hunger level | mob_effect | effect=minecraft:hunger | 1 | 2 | curse |  |  |
| `curse_hurt_by_rain` | Hurt by Rain: N HP a second | rain_damage |  | 0.5 | 4 | curse |  |  |
| `curse_less_armor` | N Armor | attribute | attribute=minecraft:generic.armor, operation=add_value | -2 | 6 | curse |  |  |
| `curse_less_health` | N Max Health | attribute | attribute=minecraft:generic.max_health, operation=add_value | -2 | 6 | curse |  |  |
| `curse_levitation` | N Levitation level | mob_effect | effect=minecraft:levitation | 1 | 2 | curse |  |  |
| `curse_mining_fatigue` | N Mining Fatigue level | mob_effect | effect=minecraft:mining_fatigue | 1 | 2 | curse |  |  |
| `curse_of_binder` | Curse of Binder: can't be taken out of the binder | binder_lock |  | 1 | 1 | curse |  |  |
| `curse_of_hate` | N Catch Rate (Curse of Hate) | catch_rate |  | -0.1 | 0.5 | curse |  |  |
| `curse_of_weak_arms` | N Throw Power (Curse of Weak Arms) | throw_power |  | -0.2 | 0.6 | curse |  |  |
| `curse_slowness` | N Slowness level | mob_effect | effect=minecraft:slowness | 1 | 2 | curse |  |  |
| `curse_storm_lightning` | Storm Lightning: N strikes a minute | storm_lightning |  | 0.5 | 3 | curse |  |  |
| `curse_unluck` | N Bad Luck level | mob_effect | effect=minecraft:unluck | 1 | 2 | curse |  |  |
| `curse_weakness` | N Weakness level | mob_effect | effect=minecraft:weakness | 1 | 2 | curse |  |  |
| `drinking_speed` | N Drinking Speed | attribute | attribute=artifacts:generic.drinking_speed, operation=add_value | 0.25 | 3 |  | artifacts | general |
| `eating_speed` | N Eating Speed | attribute | attribute=artifacts:generic.eating_speed, operation=add_value | 0.25 | 3 |  | artifacts | general |
| `entity_reach` | N Attack Reach | attribute | attribute=minecraft:player.entity_interaction_range, operation=add_value | 0.15 | 1.5 |  |  | type_ghost, type_psychic |
| `environment_frost_resistance` | N Cold Weather Resistance | attribute | attribute=thermoo:generic.environment_frost_resistance, operation=add_value | 0.1 | 0.6 |  | thermoo | type_ice |
| `environment_heat_resistance` | N Hot Weather Resistance | attribute | attribute=thermoo:generic.environment_heat_resistance, operation=add_value | 0.1 | 0.6 |  | thermoo | type_fire |
| `experience` | N Pokémon EXP | experience |  | 0.03 | 0.5 |  |  | general, general (foil), legendary |
| `fall_damage` | N Fall Damage | attribute | attribute=minecraft:generic.fall_damage_multiplier, operation=add_multiplied_base | -0.075 | 0.6 |  |  | type_flying |
| `fishing_lure` | N Fishing Lure | fishing_lure |  | 0.15 | 1.0 |  |  | type_water |
| `flatulence` | N Flatulence | attribute | attribute=artifacts:generic.flatulence, operation=add_value | 0.03 | 1 |  | artifacts | type_poison |
| `frost_resistance` | N Frost Resistance (x10%) | attribute | attribute=thermoo:generic.frost_resistance, operation=add_value | 1 | 6 |  | thermoo | type_ice |
| `gear_repair` | N Gear Repair/min | gear_repair |  | 1.0 | 8.0 |  |  | type_steel |
| `giant` | N Giant Chance | wild_size | scale=1.5 | 0.02 | 0.15 |  |  | general |
| `gravity` | N Gravity | attribute | attribute=minecraft:generic.gravity, operation=add_multiplied_base | -0.05 | 0.3 |  |  | type_flying |
| `heat_resistance` | N Heat Resistance (x10%) | attribute | attribute=thermoo:generic.heat_resistance, operation=add_value | 1 | 6 |  | thermoo | type_fire |
| `hidden_ability` | N Hidden Ability Chance | hidden_ability |  | 0.01 | 0.08 |  |  | general |
| `hidden_ability_bug` | N Bug Hidden Ability Chance | hidden_ability | type=bug | 0.02 | 0.15 |  |  | type_bug |
| `hidden_ability_dark` | N Dark Hidden Ability Chance | hidden_ability | type=dark | 0.02 | 0.15 |  |  | type_dark |
| `hidden_ability_dragon` | N Dragon Hidden Ability Chance | hidden_ability | type=dragon | 0.02 | 0.15 |  |  | type_dragon |
| `hidden_ability_electric` | N Electric Hidden Ability Chance | hidden_ability | type=electric | 0.02 | 0.15 |  |  | type_electric |
| `hidden_ability_fairy` | N Fairy Hidden Ability Chance | hidden_ability | type=fairy | 0.02 | 0.15 |  |  | type_fairy |
| `hidden_ability_fighting` | N Fighting Hidden Ability Chance | hidden_ability | type=fighting | 0.02 | 0.15 |  |  | type_fighting |
| `hidden_ability_fire` | N Fire Hidden Ability Chance | hidden_ability | type=fire | 0.02 | 0.15 |  |  | type_fire |
| `hidden_ability_flying` | N Flying Hidden Ability Chance | hidden_ability | type=flying | 0.02 | 0.15 |  |  | type_flying |
| `hidden_ability_ghost` | N Ghost Hidden Ability Chance | hidden_ability | type=ghost | 0.02 | 0.15 |  |  | type_ghost |
| `hidden_ability_grass` | N Grass Hidden Ability Chance | hidden_ability | type=grass | 0.02 | 0.15 |  |  | type_grass |
| `hidden_ability_ground` | N Ground Hidden Ability Chance | hidden_ability | type=ground | 0.02 | 0.15 |  |  | type_ground |
| `hidden_ability_ice` | N Ice Hidden Ability Chance | hidden_ability | type=ice | 0.02 | 0.15 |  |  | type_ice |
| `hidden_ability_normal` | N Normal Hidden Ability Chance | hidden_ability | type=normal | 0.02 | 0.15 |  |  | type_normal |
| `hidden_ability_poison` | N Poison Hidden Ability Chance | hidden_ability | type=poison | 0.02 | 0.15 |  |  | type_poison |
| `hidden_ability_psychic` | N Psychic Hidden Ability Chance | hidden_ability | type=psychic | 0.02 | 0.15 |  |  | type_psychic |
| `hidden_ability_rock` | N Rock Hidden Ability Chance | hidden_ability | type=rock | 0.02 | 0.15 |  |  | type_rock |
| `hidden_ability_steel` | N Steel Hidden Ability Chance | hidden_ability | type=steel | 0.02 | 0.15 |  |  | type_steel |
| `hidden_ability_water` | N Water Hidden Ability Chance | hidden_ability | type=water | 0.02 | 0.15 |  |  | type_water |
| `humongo` | N Wild Levels | wild_level |  | 1.5 | 10 |  |  | general |
| `invincibility_ticks` | N Invincibility Ticks | attribute | attribute=artifacts:generic.invincibility_ticks, operation=add_value | 1 | 10 |  | artifacts | type_ghost |
| `item_drop` | N Item Drops | wild_drops |  | 0.05 | 2.0 |  |  | general |
| `item_drop_bug` | N Bug Item Drops | wild_drops | type=bug | 0.1 | 2.0 |  |  | type_bug |
| `item_drop_dark` | N Dark Item Drops | wild_drops | type=dark | 0.1 | 2.0 |  |  | type_dark |
| `item_drop_dragon` | N Dragon Item Drops | wild_drops | type=dragon | 0.1 | 2.0 |  |  | type_dragon |
| `item_drop_electric` | N Electric Item Drops | wild_drops | type=electric | 0.1 | 2.0 |  |  | type_electric |
| `item_drop_fairy` | N Fairy Item Drops | wild_drops | type=fairy | 0.1 | 2.0 |  |  | type_fairy |
| `item_drop_fighting` | N Fighting Item Drops | wild_drops | type=fighting | 0.1 | 2.0 |  |  | type_fighting |
| `item_drop_fire` | N Fire Item Drops | wild_drops | type=fire | 0.1 | 2.0 |  |  | type_fire |
| `item_drop_flying` | N Flying Item Drops | wild_drops | type=flying | 0.1 | 2.0 |  |  | type_flying |
| `item_drop_ghost` | N Ghost Item Drops | wild_drops | type=ghost | 0.1 | 2.0 |  |  | type_ghost |
| `item_drop_grass` | N Grass Item Drops | wild_drops | type=grass | 0.1 | 2.0 |  |  | type_grass |
| `item_drop_ground` | N Ground Item Drops | wild_drops | type=ground | 0.1 | 2.0 |  |  | type_ground |
| `item_drop_ice` | N Ice Item Drops | wild_drops | type=ice | 0.1 | 2.0 |  |  | type_ice |
| `item_drop_normal` | N Normal Item Drops | wild_drops | type=normal | 0.1 | 2.0 |  |  | type_normal |
| `item_drop_poison` | N Poison Item Drops | wild_drops | type=poison | 0.1 | 2.0 |  |  | type_poison |
| `item_drop_psychic` | N Psychic Item Drops | wild_drops | type=psychic | 0.1 | 2.0 |  |  | type_psychic |
| `item_drop_rock` | N Rock Item Drops | wild_drops | type=rock | 0.1 | 2.0 |  |  | type_rock |
| `item_drop_steel` | N Steel Item Drops | wild_drops | type=steel | 0.1 | 2.0 |  |  | type_steel |
| `item_drop_water` | N Water Item Drops | wild_drops | type=water | 0.1 | 2.0 |  |  | type_water |
| `jump_strength` | N Jump Strength | attribute | attribute=minecraft:generic.jump_strength, operation=add_multiplied_base | 0.03 | 0.25 |  |  | type_bug, type_flying |
| `knockback_resistance` | N Knockback Resistance | attribute | attribute=minecraft:generic.knockback_resistance, operation=add_value | 0.04 | 0.5 |  |  | type_ice, type_rock |
| `luck` | N Luck | attribute | attribute=minecraft:generic.luck, operation=add_value | 0.4 | 4 |  |  | type_fairy, type_normal |
| `lure_alpha` | N chance lured Pokémon are Alphas (level matched to your party) | bait | bait=cobblemon:alpha_chance, card_value=chance | 0.01 | 0.1 |  |  |  |
| `lure_egg_amorphous` | Lure: Amorphous egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=amorphous, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_bug` | Lure: Bug egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=bug, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_ditto` | Lure: Ditto egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=ditto, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_dragon` | Lure: Dragon egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=dragon, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_fairy` | Lure: Fairy egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=fairy, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_field` | Lure: Field egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=field, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_flying` | Lure: Flying egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=flying, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_grass` | Lure: Grass egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=grass, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_human_like` | Lure: Human-Like egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=human_like, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_mineral` | Lure: Mineral egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=mineral, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_monster` | Lure: Monster egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=monster, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_undiscovered` | Lure: Undiscovered egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=undiscovered, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_water_1` | Lure: Water 1 egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=water_1, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_water_2` | Lure: Water 2 egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=water_2, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_egg_water_3` | Lure: Water 3 egg group Pokémon 3x as likely | bait | bait=cobblemon:egg_group, subcategory=water_3, card_value=chance, amount=3 | 1 | 1 |  |  |  |
| `lure_ev_atk` | Lure: only Pokémon that give Attack EVs | bait | bait=cobblemon:ev, subcategory=atk, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_ev_def` | Lure: only Pokémon that give Defense EVs | bait | bait=cobblemon:ev, subcategory=def, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_ev_hp` | Lure: only Pokémon that give HP EVs | bait | bait=cobblemon:ev, subcategory=hp, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_ev_spa` | Lure: only Pokémon that give Sp. Atk EVs | bait | bait=cobblemon:ev, subcategory=spa, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_ev_spd` | Lure: only Pokémon that give Sp. Def EVs | bait | bait=cobblemon:ev, subcategory=spd, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_ev_spe` | Lure: only Pokémon that give Speed EVs | bait | bait=cobblemon:ev, subcategory=spe, card_value=chance, amount=0 | 1 | 1 |  |  |  |
| `lure_female` | N chance lured Pokémon are female | bait | bait=cobblemon:gender_chance, subcategory=cobblemon:female, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_friendship` | N friendship on lured Pokémon | bait | bait=cobblemon:friendship, card_value=value | 20 | 100 |  |  |  |
| `lure_iv_atk` | N Attack IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:atk, card_value=value | 3 | 15 |  |  |  |
| `lure_iv_def` | N Defense IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:def, card_value=value | 3 | 15 |  |  |  |
| `lure_iv_hp` | N HP IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:hp, card_value=value | 3 | 15 |  |  |  |
| `lure_iv_spa` | N Sp. Atk IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:spa, card_value=value | 3 | 15 |  |  |  |
| `lure_iv_spd` | N Sp. Def IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:spd, card_value=value | 3 | 15 |  |  |  |
| `lure_iv_spe` | N Speed IVs on lured Pokémon | bait | bait=cobblemon:iv, subcategory=cobblemon:spe, card_value=value | 3 | 15 |  |  |  |
| `lure_male` | N chance lured Pokémon are male | bait | bait=cobblemon:gender_chance, subcategory=cobblemon:male, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_nature_atk` | N chance lured Pokémon have a nature raising Attack | bait | bait=cobblemon:nature, subcategory=cobblemon:atk, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_nature_def` | N chance lured Pokémon have a nature raising Defense | bait | bait=cobblemon:nature, subcategory=cobblemon:def, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_nature_spa` | N chance lured Pokémon have a nature raising Sp. Atk | bait | bait=cobblemon:nature, subcategory=cobblemon:spa, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_nature_spd` | N chance lured Pokémon have a nature raising Sp. Def | bait | bait=cobblemon:nature, subcategory=cobblemon:spd, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_nature_spe` | N chance lured Pokémon have a nature raising Speed | bait | bait=cobblemon:nature, subcategory=cobblemon:spe, card_value=chance | 0.15 | 1.0 |  |  |  |
| `lure_rarity` | N Rare Lure | lure_rarity |  | 0.1 | 1.0 |  |  | general |
| `lure_rarity_bug` | N Bug Rare Lure | lure_rarity | type=bug | 0.15 | 1.0 |  |  | type_bug |
| `lure_rarity_dark` | N Dark Rare Lure | lure_rarity | type=dark | 0.15 | 1.0 |  |  | type_dark |
| `lure_rarity_dragon` | N Dragon Rare Lure | lure_rarity | type=dragon | 0.15 | 1.0 |  |  | type_dragon |
| `lure_rarity_electric` | N Electric Rare Lure | lure_rarity | type=electric | 0.15 | 1.0 |  |  | type_electric |
| `lure_rarity_fairy` | N Fairy Rare Lure | lure_rarity | type=fairy | 0.15 | 1.0 |  |  | type_fairy |
| `lure_rarity_fighting` | N Fighting Rare Lure | lure_rarity | type=fighting | 0.15 | 1.0 |  |  | type_fighting |
| `lure_rarity_fire` | N Fire Rare Lure | lure_rarity | type=fire | 0.15 | 1.0 |  |  | type_fire |
| `lure_rarity_flying` | N Flying Rare Lure | lure_rarity | type=flying | 0.15 | 1.0 |  |  | type_flying |
| `lure_rarity_ghost` | N Ghost Rare Lure | lure_rarity | type=ghost | 0.15 | 1.0 |  |  | type_ghost |
| `lure_rarity_grass` | N Grass Rare Lure | lure_rarity | type=grass | 0.15 | 1.0 |  |  | type_grass |
| `lure_rarity_ground` | N Ground Rare Lure | lure_rarity | type=ground | 0.15 | 1.0 |  |  | type_ground |
| `lure_rarity_ice` | N Ice Rare Lure | lure_rarity | type=ice | 0.15 | 1.0 |  |  | type_ice |
| `lure_rarity_normal` | N Normal Rare Lure | lure_rarity | type=normal | 0.15 | 1.0 |  |  | type_normal |
| `lure_rarity_poison` | N Poison Rare Lure | lure_rarity | type=poison | 0.15 | 1.0 |  |  | type_poison |
| `lure_rarity_psychic` | N Psychic Rare Lure | lure_rarity | type=psychic | 0.15 | 1.0 |  |  | type_psychic |
| `lure_rarity_rock` | N Rock Rare Lure | lure_rarity | type=rock | 0.15 | 1.0 |  |  | type_rock |
| `lure_rarity_steel` | N Steel Rare Lure | lure_rarity | type=steel | 0.15 | 1.0 |  |  | type_steel |
| `lure_rarity_water` | N Water Rare Lure | lure_rarity | type=water | 0.15 | 1.0 |  |  | type_water |
| `magnet` | Item Magnet: N blocks | magnet |  |  | 10.0 |  |  |  |
| `max_health` | N Max Health | attribute | attribute=minecraft:generic.max_health, operation=add_value | 0.75 | 10 |  |  | type_dragon, type_fairy, type_grass, type_normal |
| `mining_speed` | N Mining Speed | attribute | attribute=minecraft:player.block_break_speed, operation=add_multiplied_base | 0.045 | 0.4 |  |  | type_ground |
| `mob_experience` | N Mob EXP | attribute | attribute=artifacts:player.entity_experience, operation=add_value | 0.25 | 2.5 |  | artifacts | type_fairy |
| `movement_efficiency` | N Rough Terrain Speed | attribute | attribute=minecraft:generic.movement_efficiency, operation=add_value | 0.075 | 0.5 |  |  | type_grass |
| `movement_speed` | N Movement Speed | attribute | attribute=minecraft:generic.movement_speed, operation=add_multiplied_base | 0.015 | 0.25 |  |  | type_electric |
| `oxygen_bonus` | N Oxygen Bonus | attribute | attribute=minecraft:generic.oxygen_bonus, operation=add_value | 0.4 | 3 |  |  | type_water |
| `perfect_ivs` | N Perfect IV Chance | perfect_ivs | count=1 | 0.015 | 0.3 |  |  | general |
| `potion_absorption` | N Absorption level | mob_effect | effect=minecraft:absorption | 0.3 | 2 |  |  | general |
| `potion_anglers_luck` | N Angler's Luck level | mob_effect | effect=aps_plants:anglers_luck | 0.3 | 1 |  | aps_plants | type_water |
| `potion_climate_clemency` | N Climate Clemency level | mob_effect | effect=toughasnails:climate_clemency | 0.3 | 1 |  | toughasnails | type_ground, type_rock |
| `potion_comfort` | N Comfort level | mob_effect | effect=farmersdelight:comfort | 0.3 | 1 |  | farmersdelight | type_fairy, type_normal |
| `potion_conduit_power` | N Conduit Power level | mob_effect | effect=minecraft:conduit_power | 0.3 | 1 |  |  | type_water |
| `potion_cozy` | N Cozy level | mob_effect | effect=seasonsgreetings:cozy | 0.3 | 1 |  | seasonsgreetings | type_fairy, type_ice |
| `potion_dolphins_grace` | N Dolphin's Grace level | mob_effect | effect=minecraft:dolphins_grace | 0.3 | 1 |  |  | type_water |
| `potion_farmers_blessing` | N Farmer's Blessing level | mob_effect | effect=farm_and_charm:farmers_blessing | 0.3 | 1 |  | farm_and_charm | type_grass, type_ground |
| `potion_feast` | N Feast level | mob_effect | effect=farm_and_charm:feast | 0.3 | 1 |  | farm_and_charm | type_ground, type_normal |
| `potion_fire_resistance` | N Fire Resistance level | mob_effect | effect=minecraft:fire_resistance | 0.3 | 1 |  |  | type_fire |
| `potion_glowing` | N Glowing level | mob_effect | effect=minecraft:glowing | 0.3 | 1 |  |  | general |
| `potion_grandmas_blessing` | N Grandma's Blessing level | mob_effect | effect=farm_and_charm:grandmas_blessing | 0.3 | 1 |  | farm_and_charm | type_fairy, type_normal |
| `potion_haste` | N Haste level | mob_effect | effect=minecraft:haste | 0.3 | 2 |  |  | type_ground, type_steel |
| `potion_health_boost` | N Health Boost level | mob_effect | effect=minecraft:health_boost | 0.3 | 2 |  |  | type_normal |
| `potion_hearthwarmth` | N Hearthwarmth level | mob_effect | effect=wintertide:hearthwarmth | 0.3 | 1 |  | wintertide | type_fire, type_ice |
| `potion_hero_of_the_village` | N Hero of the Village level | mob_effect | effect=minecraft:hero_of_the_village | 0.3 | 1 |  |  | general |
| `potion_ice_resistance` | N Ice Resistance level | mob_effect | effect=toughasnails:ice_resistance | 0.3 | 1 |  | toughasnails | type_ice, type_water |
| `potion_impact` | N Impact level | mob_effect | effect=ranged_weapon:damage | 0.3 | 2 |  | ranged_weapon_api | type_flying, type_normal |
| `potion_internal_chill` | N Internal Chill level | mob_effect | effect=toughasnails:internal_chill | 0.3 | 1 |  | toughasnails | type_ice |
| `potion_internal_warmth` | N Internal Warmth level | mob_effect | effect=toughasnails:internal_warmth | 0.3 | 1 |  | toughasnails | type_fire |
| `potion_invisibility` | N Invisibility level | mob_effect | effect=minecraft:invisibility | 0.3 | 1 |  |  | type_ghost |
| `potion_jump_boost` | N Jump Boost level | mob_effect | effect=minecraft:jump_boost | 0.3 | 2 |  |  | type_bug |
| `potion_luck` | N Luck level | mob_effect | effect=minecraft:luck | 0.3 | 1 |  |  | type_fairy |
| `potion_magnetism` | N Magnetism level | mob_effect | effect=artifacts:magnetism | 0.3 | 1 |  | artifacts | type_electric, type_steel |
| `potion_night_vision` | N Night Vision level | mob_effect | effect=minecraft:night_vision | 0.3 | 1 |  |  | type_dark, type_ghost, type_psychic |
| `potion_nourishment` | N Nourishment level | mob_effect | effect=farmersdelight:nourishment | 0.3 | 1 |  | farmersdelight | type_grass, type_normal |
| `potion_rapid_fire` | N Rapid Fire level | mob_effect | effect=ranged_weapon:haste | 0.3 | 2 |  | ranged_weapon_api | type_electric, type_normal |
| `potion_regeneration` | N Regeneration level | mob_effect | effect=minecraft:regeneration | 0.3 | 1 |  |  | type_grass, type_poison |
| `potion_resistance` | N Resistance level | mob_effect | effect=minecraft:resistance | 0.3 | 1 |  |  | type_ice, type_rock |
| `potion_rested` | N Rested level | mob_effect | effect=farm_and_charm:rested | 0.3 | 1 |  | farm_and_charm | type_normal, type_psychic |
| `potion_satiation` | N Satiation level | mob_effect | effect=farm_and_charm:satiation | 0.3 | 1 |  | farm_and_charm | type_bug, type_normal |
| `potion_saturation` | N Saturation level | mob_effect | effect=minecraft:saturation | 0.3 | 1 |  |  |  |
| `potion_slow_falling` | N Slow Falling level | mob_effect | effect=minecraft:slow_falling | 0.3 | 1 |  |  | type_flying |
| `potion_speed` | N Speed level | mob_effect | effect=minecraft:speed | 0.3 | 2 |  |  | type_electric |
| `potion_strength` | N Strength level | mob_effect | effect=minecraft:strength | 0.3 | 1 |  |  | type_dragon, type_fighting |
| `potion_sustenance` | N Sustenance level | mob_effect | effect=farm_and_charm:sustenance | 0.3 | 1 |  | farm_and_charm | type_bug, type_grass |
| `potion_warmhearted` | N Warmhearted level | mob_effect | effect=frostiful:warmhearted | 0.3 | 1 |  | frostiful | type_fire, type_ice |
| `potion_water_breathing` | N Water Breathing level | mob_effect | effect=minecraft:water_breathing | 0.3 | 1 |  |  | type_water |
| `power_spot` | Power Spot: Dynamax anywhere | power_spot |  |  | 1.0 |  | mega_showdown |  |
| `ride_acceleration` | N Ride Acceleration | ride_stat | stat=acceleration, mode=multiply |  | 0.25 |  |  |  |
| `ride_jump` | N Ride Jump | ride_stat | stat=jump, mode=multiply |  | 0.25 |  |  |  |
| `ride_skill` | N Ride Skill | ride_stat | stat=skill, mode=multiply |  | 0.25 |  |  |  |
| `ride_speed` | N Ride Speed | ride_stat | stat=speed, mode=multiply |  | 0.25 |  |  |  |
| `ride_stamina` | N Ride Stamina | ride_stat | stat=stamina, mode=multiply |  | 0.25 |  |  |  |
| `safe_fall_distance` | N Safe Fall Distance | attribute | attribute=minecraft:generic.safe_fall_distance, operation=add_value | 0.75 | 6 |  |  | type_flying |
| `scale` | N Size | attribute | attribute=minecraft:generic.scale, operation=add_multiplied_base | 0.025 | 0.1 |  |  | type_fairy |
| `shiny_chance` | N Shiny Chance | shiny_chance |  | 0.035 | 1.0 |  |  | general (foil), legendary |
| `shiny_chance_bug` | N Bug Shiny Chance | shiny_chance | type=bug | 0.06 | 1.0 |  |  | type_bug (foil) |
| `shiny_chance_dark` | N Dark Shiny Chance | shiny_chance | type=dark | 0.06 | 1.0 |  |  | type_dark (foil) |
| `shiny_chance_dragon` | N Dragon Shiny Chance | shiny_chance | type=dragon | 0.06 | 1.0 |  |  | type_dragon (foil) |
| `shiny_chance_electric` | N Electric Shiny Chance | shiny_chance | type=electric | 0.06 | 1.0 |  |  | type_electric (foil) |
| `shiny_chance_fairy` | N Fairy Shiny Chance | shiny_chance | type=fairy | 0.06 | 1.0 |  |  | type_fairy (foil) |
| `shiny_chance_fighting` | N Fighting Shiny Chance | shiny_chance | type=fighting | 0.06 | 1.0 |  |  | type_fighting (foil) |
| `shiny_chance_fire` | N Fire Shiny Chance | shiny_chance | type=fire | 0.06 | 1.0 |  |  | type_fire (foil) |
| `shiny_chance_flying` | N Flying Shiny Chance | shiny_chance | type=flying | 0.06 | 1.0 |  |  | type_flying (foil) |
| `shiny_chance_ghost` | N Ghost Shiny Chance | shiny_chance | type=ghost | 0.06 | 1.0 |  |  | type_ghost (foil) |
| `shiny_chance_grass` | N Grass Shiny Chance | shiny_chance | type=grass | 0.06 | 1.0 |  |  | type_grass (foil) |
| `shiny_chance_ground` | N Ground Shiny Chance | shiny_chance | type=ground | 0.06 | 1.0 |  |  | type_ground (foil) |
| `shiny_chance_ice` | N Ice Shiny Chance | shiny_chance | type=ice | 0.06 | 1.0 |  |  | type_ice (foil) |
| `shiny_chance_normal` | N Normal Shiny Chance | shiny_chance | type=normal | 0.06 | 1.0 |  |  | type_normal (foil) |
| `shiny_chance_poison` | N Poison Shiny Chance | shiny_chance | type=poison | 0.06 | 1.0 |  |  | type_poison (foil) |
| `shiny_chance_psychic` | N Psychic Shiny Chance | shiny_chance | type=psychic | 0.06 | 1.0 |  |  | type_psychic (foil) |
| `shiny_chance_rock` | N Rock Shiny Chance | shiny_chance | type=rock | 0.06 | 1.0 |  |  | type_rock (foil) |
| `shiny_chance_steel` | N Steel Shiny Chance | shiny_chance | type=steel | 0.06 | 1.0 |  |  | type_steel (foil) |
| `shiny_chance_water` | N Water Shiny Chance | shiny_chance | type=water | 0.06 | 1.0 |  |  | type_water (foil) |
| `slip_resistance` | N Slip Resistance | attribute | attribute=artifacts:generic.slip_resistance, operation=add_value | 0.1 | 1 |  | artifacts | type_ice |
| `sneaking_speed` | N Sneaking Speed | attribute | attribute=minecraft:player.sneaking_speed, operation=add_value | 0.03 | 0.4 |  |  | type_dark, type_ghost |
| `snow_speed` | N Speed on Snow | attribute | attribute=artifacts:generic.movement_speed_on_snow, operation=add_value | 0.25 | 1 |  | artifacts | type_ice |
| `spawn_lure` | N Pokémon Lure | spawn_lure |  |  | 0.5 |  |  |  |
| `spawn_lure_bug` | N Bug Lure | spawn_lure | type=bug | 0.045 | 0.5 |  |  | type_bug |
| `spawn_lure_dark` | N Dark Lure | spawn_lure | type=dark | 0.045 | 0.5 |  |  | type_dark |
| `spawn_lure_dragon` | N Dragon Lure | spawn_lure | type=dragon | 0.045 | 0.5 |  |  | type_dragon |
| `spawn_lure_electric` | N Electric Lure | spawn_lure | type=electric | 0.045 | 0.5 |  |  | type_electric |
| `spawn_lure_fairy` | N Fairy Lure | spawn_lure | type=fairy | 0.045 | 0.5 |  |  | type_fairy |
| `spawn_lure_fighting` | N Fighting Lure | spawn_lure | type=fighting | 0.045 | 0.5 |  |  | type_fighting |
| `spawn_lure_fire` | N Fire Lure | spawn_lure | type=fire | 0.045 | 0.5 |  |  | type_fire |
| `spawn_lure_flying` | N Flying Lure | spawn_lure | type=flying | 0.045 | 0.5 |  |  | type_flying |
| `spawn_lure_ghost` | N Ghost Lure | spawn_lure | type=ghost | 0.045 | 0.5 |  |  | type_ghost |
| `spawn_lure_grass` | N Grass Lure | spawn_lure | type=grass | 0.045 | 0.5 |  |  | type_grass |
| `spawn_lure_ground` | N Ground Lure | spawn_lure | type=ground | 0.045 | 0.5 |  |  | type_ground |
| `spawn_lure_ice` | N Ice Lure | spawn_lure | type=ice | 0.045 | 0.5 |  |  | type_ice |
| `spawn_lure_normal` | N Normal Lure | spawn_lure | type=normal | 0.045 | 0.5 |  |  | type_normal |
| `spawn_lure_poison` | N Poison Lure | spawn_lure | type=poison | 0.045 | 0.5 |  |  | type_poison |
| `spawn_lure_psychic` | N Psychic Lure | spawn_lure | type=psychic | 0.045 | 0.5 |  |  | type_psychic |
| `spawn_lure_rock` | N Rock Lure | spawn_lure | type=rock | 0.045 | 0.5 |  |  | type_rock |
| `spawn_lure_steel` | N Steel Lure | spawn_lure | type=steel | 0.045 | 0.5 |  |  | type_steel |
| `spawn_lure_water` | N Water Lure | spawn_lure | type=water | 0.045 | 0.5 |  |  | type_water |
| `step_height` | N Step Height | attribute | attribute=minecraft:generic.step_height, operation=add_value | by rarity: ultra_rare 0.5, special_illustration_rare 0.5, hyper_rare 0.5 | 0.5 |  |  | type_ground |
| `submerged_mining_speed` | N Underwater Mining Speed | attribute | attribute=minecraft:player.submerged_mining_speed, operation=add_multiplied_base | 0.15 | 2.0 |  |  | type_water |
| `sweeping_damage` | N Sweeping Damage | attribute | attribute=minecraft:player.sweeping_damage_ratio, operation=add_value | 0.045 | 0.5 |  |  | type_poison |
| `swim_speed` | N Swim Speed | attribute | attribute=artifacts:generic.swim_speed, operation=add_value | 0.25 | 1 |  | artifacts | type_water |
| `teensy` | N Wild Levels | wild_level |  | -1.5 | 10 |  |  | general |
| `tiny` | N Tiny Chance | wild_size | scale=0.75 | 0.02 | 0.15 |  |  | general |
| `villager_reputation` | N Villager Reputation | attribute | attribute=artifacts:player.villager_reputation, operation=add_value | 5 | 75 |  | artifacts | type_normal |
| `water_movement_efficiency` | N Swim Speed | attribute | attribute=minecraft:generic.water_movement_efficiency, operation=add_value | 0.075 | 0.6 |  |  | type_water |

### Party effects (item cards)

| id | shows as | type | settings | value | cap | curse | needs mod | in pools |
|---|---|---|---|---|---|---|---|---|
| `battle_accuracy` | N move accuracy | battle | stat=accuracy |  | 0.3 |  |  |  |
| `battle_atk` | N Attack in battle | battle | stat=atk |  | 0.5 |  |  |  |
| `battle_balloon` | Floats over Ground moves until hit | battle | stat=balloon |  | 1 |  |  |  |
| `battle_crit` | N critical hit stage(s) | battle | stat=crit |  | 3 |  |  |  |
| `battle_damage_reduction` | N less damage taken | battle | stat=damage_reduction |  | 0.4 |  |  |  |
| `battle_def` | N Defense in battle | battle | stat=def |  | 0.5 |  |  |  |
| `battle_evasion` | N evasion | battle | stat=evasion |  | 0.3 |  |  |  |
| `battle_power` | N damage dealt | battle | stat=power |  | 0.3 |  |  |  |
| `battle_quick` | N chance to move first | battle | stat=quick |  | 0.5 |  |  |  |
| `battle_regen` | Heals N of max HP each turn | battle | stat=regen |  | 0.125 |  |  |  |
| `battle_sash` | Survives one hit from full HP | battle | stat=sash |  | 1 |  |  |  |
| `battle_spa` | N Sp. Atk in battle | battle | stat=spa |  | 0.5 |  |  |  |
| `battle_spd` | N Sp. Def in battle | battle | stat=spd |  | 0.5 |  |  |  |
| `battle_spe` | N Speed in battle | battle | stat=spe |  | 0.5 |  |  |  |
| `cosmetic_festive` | Festive look (needs a resource pack) | cosmetic | kind=aspect, aspect=cobbleboosters_festive |  | 1 |  |  |  |
| `cosmetic_flames` | Flame aura | cosmetic | kind=particles, particle=minecraft:small_flame |  | 1 |  |  |  |
| `cosmetic_glow` | Glowing outline | cosmetic | kind=glow |  | 1 |  |  |  |
| `cosmetic_hearts` | Heart aura | cosmetic | kind=particles, particle=minecraft:heart |  | 1 |  |  |  |
| `cosmetic_snow` | Snowflake aura | cosmetic | kind=particles, particle=minecraft:snowflake |  | 1 |  |  |  |
| `cosmetic_sparkles` | Sparkle aura | cosmetic | kind=particles, particle=minecraft:end_rod |  | 1 |  |  |  |
| `ev_gain` | N EV gain | ev_gain |  |  | 1.0 |  |  |  |
| `exp_share` | Shares N of the party's battle EXP | exp_share |  |  | 1.0 |  |  |  |
| `friendship_gain` | N friendship gain | friendship_gain |  |  | 2.0 |  |  |  |
| `pokemon_experience` | N EXP for this Pokémon | pokemon_experience |  |  | 1.0 |  |  |  |

## Perks

Perks are used in pools and on cards like effects (same id space).

| id | name | max level | stacking | gives | needs mod | in pools |
|---|---|---|---|---|---|---|
| `bug_rate_up` | Bug Rate Up | 5 | sum | catch_rate_bug, spawn_lure_bug |  | type_bug |
| `collector` | Collector | 5 | sum | card_drop_chance, card_drop_luck |  | general |
| `dark_rate_up` | Dark Rate Up | 5 | sum | catch_rate_dark, spawn_lure_dark |  | type_dark |
| `dragon_rate_up` | Dragon Rate Up | 5 | sum | catch_rate_dragon, spawn_lure_dragon |  | type_dragon |
| `electric_rate_up` | Electric Rate Up | 5 | sum | catch_rate_electric, spawn_lure_electric |  | type_electric |
| `fairy_rate_up` | Fairy Rate Up | 5 | sum | catch_rate_fairy, spawn_lure_fairy |  | type_fairy |
| `fighting_rate_up` | Fighting Rate Up | 5 | sum | catch_rate_fighting, spawn_lure_fighting |  | type_fighting |
| `fire_rate_up` | Fire Rate Up | 5 | sum | catch_rate_fire, spawn_lure_fire |  | type_fire |
| `flying_rate_up` | Flying Rate Up | 5 | sum | catch_rate_flying, spawn_lure_flying |  | type_flying |
| `ghost_rate_up` | Ghost Rate Up | 5 | sum | catch_rate_ghost, spawn_lure_ghost |  | type_ghost |
| `grass_rate_up` | Grass Rate Up | 5 | sum | catch_rate_grass, spawn_lure_grass |  | type_grass |
| `ground_rate_up` | Ground Rate Up | 5 | sum | catch_rate_ground, spawn_lure_ground |  | type_ground |
| `ice_rate_up` | Ice Rate Up | 5 | sum | catch_rate_ice, spawn_lure_ice |  | type_ice |
| `mentor` | Mentor | 4 | sum | experience |  | general |
| `normal_rate_up` | Normal Rate Up | 5 | sum | catch_rate_normal, spawn_lure_normal |  | type_normal |
| `poison_rate_up` | Poison Rate Up | 5 | sum | catch_rate_poison, spawn_lure_poison |  | type_poison |
| `psychic_rate_up` | Psychic Rate Up | 5 | sum | catch_rate_psychic, spawn_lure_psychic |  | type_psychic |
| `rock_rate_up` | Rock Rate Up | 5 | sum | catch_rate_rock, spawn_lure_rock |  | type_rock |
| `shiny_hunter` | Shiny Hunter | 3 | sum | shiny_chance, spawn_lure |  | general |
| `steel_rate_up` | Steel Rate Up | 5 | sum | catch_rate_steel, spawn_lure_steel |  | type_steel |
| `water_rate_up` | Water Rate Up | 5 | sum | catch_rate_water, spawn_lure_water |  | type_water |

## Effect pools

`*`: foil only.

| id | selector | entries |
|---|---|---|
| `general` | `{"always":true}` | catch_rate, experience, card_drop_chance, card_drop_luck, shiny_chance*, experience*, card_drop_luck*, shiny_hunter, collector, mentor, giant, tiny, item_drop, hidden_ability, perfect_ivs, potion_absorption, potion_glowing, potion_hero_of_the_village, drinking_speed, eating_speed, humongo, teensy, lure_rarity |
| `legendary` | `{"label":["legendary","mythical"]}` | shiny_chance, experience |
| `type_bug` | `{"type":"bug"}` | catch_rate_bug, attack_speed, jump_strength, spawn_lure_bug, potion_jump_boost, card_drop_chance_bug, bug_rate_up, shiny_chance_bug*, potion_sustenance, potion_satiation, lure_rarity_bug, hidden_ability_bug, item_drop_bug |
| `type_dark` | `{"type":"dark"}` | catch_rate_dark, sneaking_speed, attack_knockback, spawn_lure_dark, potion_night_vision, card_drop_chance_dark, dark_rate_up, shiny_chance_dark*, lure_rarity_dark, hidden_ability_dark, item_drop_dark |
| `type_dragon` | `{"type":"dragon"}` | catch_rate_dragon, max_health, attack_damage, spawn_lure_dragon, potion_strength, card_drop_chance_dragon, dragon_rate_up, shiny_chance_dragon*, lure_rarity_dragon, hidden_ability_dragon, item_drop_dragon |
| `type_electric` | `{"type":"electric"}` | catch_rate_electric, movement_speed, attack_speed, spawn_lure_electric, potion_speed, card_drop_chance_electric, electric_rate_up, shiny_chance_electric*, potion_magnetism, potion_rapid_fire, lure_rarity_electric, hidden_ability_electric, item_drop_electric |
| `type_fairy` | `{"type":"fairy"}` | catch_rate_fairy, luck, max_health, spawn_lure_fairy, potion_luck, card_drop_chance_fairy, fairy_rate_up, shiny_chance_fairy*, potion_comfort, potion_cozy, potion_grandmas_blessing, scale, mob_experience, lure_rarity_fairy, hidden_ability_fairy, item_drop_fairy |
| `type_fighting` | `{"type":"fighting"}` | catch_rate_fighting, attack_damage, attack_knockback, spawn_lure_fighting, potion_strength, card_drop_chance_fighting, fighting_rate_up, shiny_chance_fighting*, lure_rarity_fighting, hidden_ability_fighting, item_drop_fighting |
| `type_fire` | `{"type":"fire"}` | catch_rate_fire, attack_damage, burning_time, spawn_lure_fire, potion_fire_resistance, card_drop_chance_fire, fire_rate_up, shiny_chance_fire*, potion_warmhearted, potion_hearthwarmth, potion_internal_warmth, heat_resistance, environment_heat_resistance, lure_rarity_fire, hidden_ability_fire, item_drop_fire |
| `type_flying` | `{"type":"flying"}` | catch_rate_flying, safe_fall_distance, fall_damage, jump_strength, spawn_lure_flying, potion_slow_falling, card_drop_chance_flying, flying_rate_up, shiny_chance_flying*, potion_impact, gravity, lure_rarity_flying, hidden_ability_flying, item_drop_flying |
| `type_ghost` | `{"type":"ghost"}` | catch_rate_ghost, sneaking_speed, entity_reach, spawn_lure_ghost, potion_invisibility, potion_night_vision, card_drop_chance_ghost, ghost_rate_up, shiny_chance_ghost*, invincibility_ticks, lure_rarity_ghost, hidden_ability_ghost, item_drop_ghost |
| `type_grass` | `{"type":"grass"}` | catch_rate_grass, movement_efficiency, max_health, spawn_lure_grass, potion_regeneration, card_drop_chance_grass, grass_rate_up, shiny_chance_grass*, potion_nourishment, potion_sustenance, potion_farmers_blessing, lure_rarity_grass, hidden_ability_grass, item_drop_grass |
| `type_ground` | `{"type":"ground"}` | catch_rate_ground, mining_speed, step_height, spawn_lure_ground, potion_haste, card_drop_chance_ground, ground_rate_up, shiny_chance_ground*, potion_feast, potion_climate_clemency, potion_farmers_blessing, lure_rarity_ground, hidden_ability_ground, item_drop_ground |
| `type_ice` | `{"type":"ice"}` | catch_rate_ice, armor_toughness, knockback_resistance, spawn_lure_ice, potion_resistance, card_drop_chance_ice, ice_rate_up, shiny_chance_ice*, potion_warmhearted, potion_ice_resistance, potion_hearthwarmth, potion_cozy, potion_internal_chill, snow_speed, slip_resistance, frost_resistance, environment_frost_resistance, lure_rarity_ice, hidden_ability_ice, item_drop_ice |
| `type_normal` | `{"type":"normal"}` | catch_rate_normal, max_health, luck, spawn_lure_normal, potion_health_boost, card_drop_chance_normal, normal_rate_up, shiny_chance_normal*, potion_nourishment, potion_comfort, potion_feast, potion_rested, potion_grandmas_blessing, potion_satiation, potion_impact, potion_rapid_fire, villager_reputation, lure_rarity_normal, hidden_ability_normal, item_drop_normal |
| `type_poison` | `{"type":"poison"}` | catch_rate_poison, sweeping_damage, attack_speed, spawn_lure_poison, potion_regeneration, card_drop_chance_poison, poison_rate_up, shiny_chance_poison*, flatulence, lure_rarity_poison, hidden_ability_poison, item_drop_poison |
| `type_psychic` | `{"type":"psychic"}` | catch_rate_psychic, block_reach, entity_reach, spawn_lure_psychic, potion_night_vision, card_drop_chance_psychic, psychic_rate_up, shiny_chance_psychic*, potion_rested, lure_rarity_psychic, hidden_ability_psychic, item_drop_psychic |
| `type_rock` | `{"type":"rock"}` | catch_rate_rock, armor, knockback_resistance, spawn_lure_rock, potion_resistance, card_drop_chance_rock, rock_rate_up, shiny_chance_rock*, potion_climate_clemency, lure_rarity_rock, hidden_ability_rock, item_drop_rock |
| `type_steel` | `{"type":"steel"}` | catch_rate_steel, armor, armor_toughness, spawn_lure_steel, potion_haste, card_drop_chance_steel, steel_rate_up, shiny_chance_steel*, gear_repair, potion_magnetism, lure_rarity_steel, hidden_ability_steel, item_drop_steel |
| `type_water` | `{"type":"water"}` | catch_rate_water, oxygen_bonus, water_movement_efficiency, submerged_mining_speed, spawn_lure_water, potion_water_breathing, potion_dolphins_grace, card_drop_chance_water, water_rate_up, shiny_chance_water*, fishing_lure, potion_ice_resistance, potion_anglers_luck, potion_conduit_power, swim_speed, lure_rarity_water, hidden_ability_water, item_drop_water |

## Species rules

| id | selector | min | max |
|---|---|---|---|
| `legendary_and_mythical` | `{"label":["legendary","mythical"]}` | rare |  |

## Boosters

| id | name | cards | god pack chance |
|---|---|---|---|
| `item` | Held Item Booster | 3 |  |
| `legendary` | Legendary Booster | 3 | 0.01 |
| `standard` | Standard Booster | 13 | 0.01 |
| `trainer` | Trainer Booster | 3 |  |

Generated boosters (one per generation 1-9, or per type):

| id | one per | name |
|---|---|---|
| `generation_<generation>` | generation | %s Booster |
| `type_<type>` | type | %s Booster |

## Trainer cards

| id | name | rarity | effects | needs mod |
|---|---|---|---|---|
| `ball_artisan` | Ball Artisan | rare | catch_rate 0.075 |  |
| `card_collector` | Card Collector | rare | card_drop_chance 0.375, card_drop_luck 0.1 |  |
| `collector_badge` | Collector Badge | double_rare | card_drop_chance 0.15 |  |
| `explorer_badge` | Explorer Badge | double_rare | movement_speed 0.025 |  |
| `field_researcher` | Field Researcher | uncommon | experience 0.115 |  |
| `magnet_collector` | Magnet Collector | rare | magnet 6 |  |
| `night_trekker` | Night Trekker | uncommon | potion_night_vision 1.0 |  |
| `power_spot` | Power Spot | ultra_rare | power_spot 1 | mega_showdown |
| `ranger_badge` | Ranger Badge | double_rare | catch_rate 0.035 |  |
| `scholar_badge` | Scholar Badge | double_rare | experience 0.06 |  |
| `star_gazer` | Star Gazer | ultra_rare | shiny_chance 0.2 |  |
| `sweet_scent` | Sweet Scent | uncommon | spawn_lure 0.075 |  |
| `sweet_treat` | Sweet Treat | double_rare | experience 0.2, max_health 2.0 |  |
| `trail_runner` | Trail Runner | common | movement_speed 0.04, jump_strength 0.04 |  |
| `wild_area_badge` | Wild Area Badge | special_illustration_rare | power_spot 1 | mega_showdown |

## Item cards

| id | name | rarity | effects | needs mod |
|---|---|---|---|---|
| `comfort_bell` | Comfort Bell | common | friendship_gain 1.0 |  |
| `ember_trail` | Ember Trail | uncommon | cosmetic_flames 1 |  |
| `festive_bow` | Festive Bow | uncommon | cosmetic_festive 1 |  |
| `float_balloon` | Float Balloon | uncommon | battle_balloon 1 |  |
| `focus_lenses` | Focus Lenses | uncommon | battle_spa 0.1 |  |
| `guard_charm` | Guard Charm | rare | battle_damage_reduction 0.08 |  |
| `heart_charm` | Heart Charm | common | cosmetic_hearts 1 |  |
| `keen_lens` | Keen Lens | uncommon | battle_accuracy 0.1 |  |
| `last_stand` | Last Stand | double_rare | battle_sash 1 |  |
| `lucky_charm` | Lucky Charm | rare | pokemon_experience 0.325 |  |
| `power_orb` | Power Orb | ultra_rare | battle_power 0.1 |  |
| `quick_reflex` | Quick Reflex | uncommon | battle_quick 0.175 |  |
| `sharp_eye` | Sharp Eye | rare | battle_crit 1 |  |
| `smoke_veil` | Smoke Veil | uncommon | battle_evasion 0.1 |  |
| `snack_pouch` | Snack Pouch | rare | battle_regen 0.0625 |  |
| `snowfall_charm` | Snowfall Charm | uncommon | cosmetic_snow 1 |  |
| `spotlight` | Spotlight | common | cosmetic_glow 1 |  |
| `stardust_ribbon` | Stardust Ribbon | rare | cosmetic_sparkles 1 |  |
| `strength_band` | Strength Band | uncommon | battle_atk 0.1 |  |
| `study_notes` | Study Notes | uncommon | exp_share 0.325 |  |
| `sturdy_vest` | Sturdy Vest | rare | battle_spd 0.1, battle_def 0.05 |  |
| `swift_saddle` | Swift Saddle | double_rare | ride_speed 0.15 |  |
| `swift_scarf` | Swift Scarf | rare | battle_spe 0.125 |  |
| `training_weights` | Training Weights | uncommon | ev_gain 0.5 |  |

## Meta cards

| id | name | action | settings | targets |
|---|---|---|---|---|
| `cosmos_coat` | Cosmos Coat | foil | foil cosmos, min_rarity rare | pokemon, trainer, item |
| `effect_shuffle` | Effect Shuffle | reroll_effects |  | pokemon |
| `god_pack_charm` | God Pack Charm | god_pack |  | booster |
| `grading_gem` | Grading Gem | grade_up | steps 1 | pokemon, trainer, item |
| `holo_coat` | Holo Coat | foil | foil holo | pokemon, trainer, item |
| `rare_candy_card` | Rare Candy Card | rarity_up | steps 1, max_rarity ultra_rare | pokemon |
| `shiny_charm_card` | Shiny Charm Card | make_shiny |  | pokemon |

## Finishes

| id | name | multiplier | dust multiplier | foil effects | pattern |
|---|---|---|---|---|---|
| `cosmos` | Cosmos Holo | 1.15 | 3.0 | 1 | cosmos |
| `etched` | Etched | 1.2 | 4.0 | 2 | etched |
| `gold` | Gold | 1.25 | 5.0 | 2 | gold |
| `holo` | Holo | 1.1 | 2.0 | 1 | sweep |
| `reverse_holo` | Reverse Holo | 1.05 | 1.5 | 1 | reverse |

## Binder add-ons

| id | name | unlocks |
|---|---|---|
| `card_press` | Card Press | merge, trade_up |
| `collection_link` | Collection Link | collection |
| `craft_kit` | Craft Kit | craft |
| `dust_pocket` | Dust Pocket | dust |
| `loupe` | Loupe | grade, apply |

## Card drops

| id | trigger | chance |
|---|---|---|
| `capture` | capture | 0.03 |
| `defeat` | defeat | 0.015 |
| `kill` | kill | 0.01 |

## Booster sources

| id | trigger | tables | chance | needs mod |
|---|---|---|---|---|
| `chests` | loot | *:chests/* | 0.02 |  |
| `gacha_cherish` | loot | cobbledgacha:gacha_capsules/capsule_a5 | 0.05 | cobbledgacha |
| `gacha_great` | loot | cobbledgacha:gacha_capsules/capsule_a2 | 0.02 | cobbledgacha |
| `gacha_master` | loot | cobbledgacha:gacha_capsules/capsule_a4 | 0.04 | cobbledgacha |
| `gacha_poke` | loot | cobbledgacha:gacha_capsules/capsule_a1 | 0.01 | cobbledgacha |
| `gacha_ultra` | loot | cobbledgacha:gacha_capsules/capsule_a3 | 0.03 | cobbledgacha |
| `npc_battles` | npc_battle_win |  | 0.0 |  |

## Wandering trader offers

| id | rolls | chance | sells |
|---|---|---|---|
| `cards` | 3 | 0.35 | card |

## Other files

- `economy/default.json`: dust, crafting, merging, trade-ups, grading, shiny, auto-dust and card forms ([economy.md](economy.md)).
- `legacy/cobblemon_cards.json`: how Cobblemon Cards items convert ([migration.md](migration.md)).
- `remap/`: none shipped; see [data.md](data.md#retiring-ids-remapnamejson).
