# Playing with CobbleBoosters

This page is for players. It explains how to get cards, how the binder works and what the Card Workbench does. Numbers here are the defaults; your modpack may have changed them.

## Cards

Each Pokémon species has one kind of card. A card has a rarity, shown by its frame colour and symbol, and one or more effects picked when the card was made. Rarer cards have more effects, and stronger ones: an effect is always worth the same on cards of the same rarity and grade. The rarities follow the TCG, from Common up to Hyper Rare.

Hover over a card to see its effects. Hold Shift to see the full card.

Effects cover catching (catch rate, shiny chance, lures), wild Pokémon that spawn near you (Giant or Tiny sizes, higher or lower levels with Humongo and Teensy, hidden abilities, perfect IVs, extra item drops), rarer Pokémon from your lures, fishing with a Poké Rod, card drops, your Pokémon's EXP, your own stats and potion effects, and slowly repairing your armour and tools.

Some cards carry a **perk** instead of a plain effect, such as Fire Rate Up II. A perk is a set of effects with a name and a level: the tooltip shows its name and what it does, and hovering it in the binder's Equipped list shows exactly what it gives. Rarer cards have higher levels. Cards with the same perk add their levels together, up to the perk's highest level (Fire Rate Up I and Fire Rate Up II make Fire Rate Up III). Grading, finishes and shiny don't change a perk.

There are three other kinds of card:
- **Trainer cards** give effects to you, like Pokémon cards do.
- **Item cards** work like held items: they boost one Pokémon in your party.
- **Meta cards** are used up on another card to change it, for example to raise its rarity or give it a holo finish.

## Getting cards

- **Catching, defeating and killing Pokémon.** When you catch a Pokémon there is a 3% chance you get its card. It's 1.5% when you defeat one in battle, and 1% when you kill a wild one outside battle. A shiny Pokémon is five times as likely to drop its card when caught or defeated, and the card is shiny. Legendary and mythical Pokémon are three times as likely when caught.
- **Booster packs.** Use a pack to open it. Each pack type has its own mix: one type, one generation, legendary Pokémon, trainer cards or item cards. How you get packs depends on the modpack (quests, shops, chest loot). Wandering traders also sell the odd card for Card Dust. Now and then a pack is a **God Pack**: every Pokémon card in it is rare and shiny. A **God Pack Charm** (a rare meta card) makes any pack a God Pack: use it on the pack at the Workbench's Apply tab. Some cards come as a regional form (Alolan, Galarian, Hisuian, Paldean) or a Mega: they show that form and their effects are stronger. A card dropped by a regional Pokémon is of its form.
- **Crafting with dust** at a Card Workbench (below).

## The binder

Craft a binder from a book, leather and string. Use it to open it, and put cards in:
- **Pokémon cards** go on the pages, 9 to a page.
- **Trainer cards** go in the column on the left.
- **Item cards** go in the party column on the right. Slot 1 boosts the first Pokémon in your party, slot 2 the second, and so on. If you reorder your party, the boost follows the slot.

The cards only count while the binder is worn in the **Card Binder** accessory slot. To put it on, open the Accessories screen and place the binder in that slot. Right-clicking a binder always opens it; it never puts it on.

At the foot of the **Equipped** list are three switches for your worn cards: **Card spawns** (Pokémon your lure cards bring), **Potion effects**, and **Wild Pokémon changes** (sizes, levels, hidden abilities and IVs of wild Pokémon near you). Turn one off to stop it without taking the cards out. Curses can't be switched off.

Wild Pokémon that cards drew in have a small card icon after their name until they are caught (you can hide it in the settings: Mod Menu → CobbleBoosters → Config). Potion effects from cards don't show icons at the top of the screen by default; the Equipped list shows what your cards give.

To open the binder you are wearing, use the **Open Card Binder** key. It has no key by default: set one in Options, Controls, Key Binds, under CobbleBoosters. Changes you make take effect straight away. The **Equipped** list on the left of the binder screen shows the perks and totals the binder gives.

Only one card per Pokémon species counts: the rarest, then the one with the most effects. The same goes for trainer cards. Most effects have a cap, so stacking the same effect stops helping after a point.

### Binder tiers

A bigger binder holds more cards. Upgrade it in a crafting grid with the binder and the upgrade material; the cards inside are kept.

| Tier | Pages | Trainer slots | Party slots | Upgrade from the previous tier with |
|---|---|---|---|---|
| Leather | 1 | 1 | 2 | (book, leather and string) |
| Iron | 2 | 2 | 3 | 4 iron ingots |
| Gold | 3 | 3 | 4 | 4 gold ingots |
| Diamond | 4 | 4 | 5 | 2 diamonds |
| Netherite | 5 | 5 | 6 | 1 netherite ingot |

## The collection

You can store spare cards in your collection instead of carrying them. It has a personal section and, if you are in an FTB Teams party, a team section your teammates share.

You can open it two ways:
- the **Card Cabinet** block
- the **Collection** tab of a binder that has the **Collection Link** add-on

In the collection, click a card to take it, and click an empty spot while holding a card to store it. In a binder, the right-hand column shows one of its pages, so you can move cards between the binder and the collection; the arrows above it turn the page. Shift-click a card in your inventory to store it, or press **Deposit cards** to store every card you are carrying. The filters on the left search by name or effect, kind, rarity and effect type, and **Sort** changes the order.

## Card sets

If the server or modpack has card sets, the Card Cabinet and binders with the Collection tab also have a **Sets** tab. A set is a numbered list of cards to collect, like a real card set. Sets are grouped by series on the left; pick one to see its pockets in order. An empty pocket shows its Pokémon faded; hover it to see its number and any rarity or form it needs. Some sets only take cards marked with that set: a marked card shows the set's name and number in its tooltip.

Sets come in three kinds:
- **Slotted**: click a pocket while carrying a card to put it in (if it doesn't fit that pocket, it goes in another one it fits), and click a filled pocket to take the card back out. Click a filled pocket while carrying a higher-rarity card that fits it to swap them: yours goes in, and the old card comes back to your hand. Shift-click a card in your inventory to put it in the set you are looking at. A card only counts while it is in the set.
- **Locked**: a card that goes in never comes out. Click the pocket twice to put a card in (the first click only marks it), and press **Fill from collection** twice too. You can still swap in a higher-rarity card the same way (two clicks), but the card it replaces turns to dust (on most servers; the pocket's tooltip says what happens). Shift-click doesn't put cards into a locked set.
- **Owned**: nothing goes in. A pocket fills the first time you have a fitting card, and stays filled. The coloured bar under it shows the best rarity you have had.

**Fill from collection** puts every fitting card from your inventory and personal collection into the set. It also swaps in better cards: each filled pocket gets the highest-rarity card you have that fits it, if that beats the one in it (no higher than the set counts, so your best cards aren't used where they add nothing). Where replaced cards turn to dust, Fill and a swap by hand both need a second click. Cards it takes out go to your collection (or to dust, in a locked set). Workbench-locked cards are never used.

The right-hand column lists the set's levels. Reaching a level for the first time can give a reward; it is only given once. Some card effects only work once you reach a level of a set, and get stronger with better cards in it.

## The Card Workbench

The Card Workbench block turns spare cards into dust and dust into better cards. Your dust balance is shown at the top and stays with you.

The Card Workbench, the Card Cabinet, binder upgrades and the add-ons are all crafted; with JEI installed you can look up their recipes in game.

| Tab | What it does |
|---|---|
| Dust | Put cards in the grid and press Dust to turn them into dust. Rarer, graded, foil and shiny cards are worth more. You can also turn dust into Card Dust items (10 dust each, 64 at a time) to carry or trade, and back. |
| Craft | Make a random card for dust. After 25 random crafts without a Double Rare or better, the next one is at least Double Rare. You can also pay more to make a card of a Pokémon you have caught, at a rarity you choose, or craft some meta cards. |
| Merge | Two copies of the same Pokémon at the same rarity make one card of the next rarity; Rares and Double Rares need three. The new card keeps the effects of the best copy, at the new rarity's values. Merging goes up to Illustration Rare by default. |
| Trade-up | Ten Commons of any Pokémon make one random Uncommon. Fewer cards are needed at higher rarities, up to Double Rares into an Illustration Rare. |
| Grade | Pay dust to have a card graded. Grades run from 6 to 10 at first; 8 and above make its effects stronger. You can pay to try to raise the grade; if the attempt fails, the grade stays the same and the dust is spent. |
| Apply | Use a meta card on a card, or fit a binder add-on to a binder. |

**Locking a card** stops it from being dusted, merged or traded up by mistake. Sneak and use the card while holding it, or press Lock on the Grade or Apply tab.

**Auto-dust** (the Spares switch beside your inventory, in a Workbench or a Workshop that can dust) dusts plain spare copies as they go into your collection, when you already have a copy of that Pokémon at the same rarity or better. Locked, foil, shiny and graded cards are never auto-dusted.

### Finishes and shiny cards

Some cards come with a finish: Holo, Reverse Holo, Cosmos Holo, Etched or Gold. A finish makes the card's effects stronger, and on Pokémon cards adds one or two extra effects that only work while the card has the finish (Etched and Gold add two). Trainer and item cards can be given a finish for the stronger effects, but get no extra ones. Only Pokémon cards come with a finish or as shiny by themselves. Shiny cards show the shiny Pokémon and have slightly stronger effects.

### Binder add-ons

Add-ons are fitted to a binder on the Workbench's Apply tab: binder on the left, add-on on the right. They let the binder do some of the Workbench's jobs from its **Workshop** button.

A binder whose Workshop has the Apply tab (the Loupe) can also fit add-ons to itself: put the add-on on the right and press Apply. The binder you have open is the one that gets it. Reopen the binder to use what the new add-on unlocks.

| Add-on | Gives the binder | Needs at least |
|---|---|---|
| Collection Link | the Collection tab | any binder |
| Dust Pocket | dusting | any binder |
| Card Press | merging and trade-ups | Iron |
| Loupe | grading and meta cards | Gold |
| Craft Kit | crafting with dust | Diamond |

A binder keeps its add-ons when you upgrade it.
