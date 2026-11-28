# Field Guide

Look up any item or NPC without leaving RuneLite: where to buy it, how to make it, what drops it, where to find
it, and the quickest way there.

## Getting started

1. Install **Field Guide** from the Plugin Hub.
2. Open the **Field Guide** sidebar panel and search for an item or NPC, or right-click one in the game and
   choose **Lookup**.
3. For travel times and routes, install [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) too,
   and log in.

Every item and NPC name on a page opens its own page, the arrows beside the search box go back and forward, and
**Wiki** opens the same page on the OSRS Wiki in your browser.

## Features

- **Item pages:** the GE price (RuneLite's own), value, high alch, weight, buy limit, examine text and equipment
  bonuses.
- **Shops** that sell the item in any currency, with price, stock, region and location, the price your account
  pays (quest and diary discounts included), and what you still need where you can't buy yet. Sort by price or
  by travel time, and show one region at a time.
- **Recipes** both ways: what makes the item (**Made by**) and what it's used in (**Used in**), with each material
  shown as a clickable icon.
- **Dropped by**, with quantity and rarity, and **Gathering**: fishing spots, hunter creatures, rocks, trees and
  thieving targets, with the method, level, XP and bait.
- **NPC pages:** combat stats for each version (levels, aggressive and defensive bonuses, max hit, attack speed,
  weakness, Slayer level and XP, immunities), **Locations** with spawn counts, **Drops** by drop table, and the
  shop the NPC runs.
- **Right-click Lookup** on items in the inventory, bank, worn equipment and shops, on items on the ground, and on
  NPCs. Each place can be turned off in the settings.
- **Members content** has a star for free-to-play and logged-out players, and is faded on a free-to-play account
  (turn off with **Dim members content**).
- **Best Gear Setup:** with [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup) on, **Best
  setup** in a monster's Combat stats finds gear for that version, and Best Gear Setup's results can be looked up
  here (Best Gear Setup 1.1.5 or later).

Each page opens its first section, and opening another closes it, so long pages stay short. Sections with a
single row stay open at the top. Long lists come a page at a time (**Page size**, 5 rows by default) with a filter
box.

## Routing with Shortest Path

With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while you're logged in:

- each shop, NPC location and gathering spot shows how long it takes to get there; click the time to set that
  place as Shortest Path's destination;
- **Path to closest** routes to whichever shop or location is nearest, and **Clear path** removes the path.

If the GPS plugin is on, destinations go to GPS instead, so you never get two routes at once. Travel times still
come from Shortest Path.

## Good to know

- All data ships with the plugin, so it makes no network requests (the Wiki button only opens your browser). It is
  a snapshot of the [Old School RuneScape Wiki](https://oldschool.runescape.wiki/), so it can lag behind game
  updates; the start page shows its date.
- Prices come from RuneLite, so they follow RuneLite's own price setting.

## Support

Report bugs and wrong data on the [issue tracker](https://github.com/aknaus1/field-guide/issues). Include the
item or NPC, the section, and a link to the Wiki page if it disagrees, but not your account name.

## License

Code is under the [BSD 2-Clause licence](LICENSE). Item, NPC, shop, recipe, drop and location data comes from the
[Old School RuneScape Wiki](https://oldschool.runescape.wiki/) contributors under
[CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/); see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Not affiliated with Jagex or the OSRS Wiki.
To build from source, see [CONTRIBUTING.md](CONTRIBUTING.md).
