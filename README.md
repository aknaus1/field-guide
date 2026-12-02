# Field Guide

Look up any item or NPC without leaving RuneLite. See where to buy it, how to make it, what drops it, where to find
it and the quickest way there.

## Getting started

1. Install **Field Guide** from the Plugin Hub.
2. Open the **Field Guide** sidebar panel and search for an item or NPC, or right-click one in the game and choose
   **Lookup**.
3. Optional: install [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) for travel times and
   routes, and [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup) for the best gear against
   any monster.

Every item and NPC name on a page opens its own page. The arrows beside the search box go back and forward, and the
house returns to the start page. A page you go back to opens as you left it: the same sections open, each list on the
same page with the same filter and drop-down choices, scrolled to the same place. In the search box, Enter opens the first result and Escape clears it.
**Wiki** opens the same page on the OSRS Wiki in your browser.

## Features

- **Item pages** show the GE price, value, high alch, weight, buy limit, examine text and equipment bonuses.
- **Uses** sum up what stands out about an item, and only what the rest of the page doesn't show: hand-written
  notes for some items, the bait or currency it's used as, gear near the top of its slot, and high alching when it
  beats selling on the GE. Items with nothing to add skip the section.
- **Shops** that sell the item in any currency, showing the price your account pays (quest and diary discounts
  included) and what you still need where you can't buy yet. Sort by price or travel time, or pick one region.
  Coin shops that undercut the GE show how far to buy the stock down and still profit selling there, here and
  on the shopkeeper's page.
- **Recipes both ways:** what makes the item and what it's used in. Each row shows its cost and profit at GE prices
  and the levels you still need. **Only levels I have** hides the rest.
- **Drops** with quantity, rarity and the kills for a 50% and 90% chance at that rate (hover for 99%).
- **Gathering:** fishing spots, hunter creatures, rocks, trees and thieving targets, with level, XP and bait.
- **NPC pages:** combat stats for each version (levels, bonuses, defences, max hits, weakness, Slayer level and
  immunities), locations with spawn counts, drops by table and the shop the NPC runs, with what it sells each
  item for and what it pays for one.
- **Money makers** on the start page list ways to turn coins into more at GE prices, the most profit per item first:
  buying from shops to sell on the GE, buying on the GE or from shops to high alch, making items from GE
  materials, and selling to the shop that pays the most (general stores included), bought on the GE or from
  another shop. Hover a row for where its numbers come from; click it to open the item, or a shop's name to
  open its shopkeeper.
- **Bookmarks and recent lookups** on the start page. Bookmark any page with the ribbon in its header.
- **Right-click Lookup** on items in your inventory, bank, worn equipment, shops and on the ground, and on NPCs.
- **Knows your account:** quests, levels and diaries are read while logged in and remembered, so shop prices and
  level checks stay right after you log out.
- **Members content** has a star for free-to-play and logged-out players, and is faded on a free-to-play account.
- **Works with Best Gear Setup** and **Shortest Path** (see below).

![An item page (Rune scimitar), an NPC page (Vorkath's Combat stats, Locations and Drops) and the start page with a bookmark and recent lookups](https://raw.githubusercontent.com/aknaus1/field-guide/main/docs/images/pages.png)

Each page opens its first list and every section with a single row. Click any section's header to open or close
it, and keep as many open as you like. Long lists come a page at a time with a filter box. **Settings** covers
where **Lookup** appears, **Rows per page** (5 by default), **Fade members content** and **Remember recent
lookups**. **Profit** turns the flip, high alch and recipe profit lines on or off, sets whether they count the GE
tax and the nature rune, whether Money makers hides shops your account can't use yet, and the least profit per item
worth showing.

## Routing with Shortest Path

With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while you're logged in, every
shop, NPC location and gathering spot shows how long it takes to get there. Click the time to set it as Shortest
Path's destination, or use **Path to closest** to route to the nearest one. **Clear path** removes the path.

If the GPS plugin is on, destinations go to GPS instead, so you never get two routes at once.

## Gear with Best Gear Setup

With [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup) 1.1.5 or later on, the two plugins
work together:

- **Best setup** in a monster's Combat stats opens Best Gear Setup on that version of the monster.
- Items in Best Gear Setup's results can be looked up here, to see where to buy them or what drops them.

## Good to know

- All data is bundled, so the plugin makes no network requests (the **Wiki** button only opens your browser).
- The data is a snapshot of the [Old School RuneScape Wiki](https://oldschool.runescape.wiki/) and can lag behind
  game updates. The start page shows its date.
- Prices come from RuneLite and follow its price setting. Profit figures count the 2% GE tax on whatever sells on
  the GE unless **Include GE tax** is off, except on the items the GE doesn't tax (bonds, energy potions, basic
  tools, low-level food, ammunition and teleports).

## Support

Report bugs and wrong data on the [issue tracker](https://github.com/aknaus1/field-guide/issues). Include the item
or NPC, the section, and a link to the Wiki page if it disagrees, but not your account name.

## License

Code is under the [BSD 2-Clause licence](LICENSE). Item, NPC, shop, recipe, drop and location data comes from the
[Old School RuneScape Wiki](https://oldschool.runescape.wiki/) contributors under
[CC BY-NC-SA 3.0](https://creativecommons.org/licenses/by-nc-sa/3.0/); see
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md). Not affiliated with Jagex or the OSRS Wiki.
To build from source, see [CONTRIBUTING.md](CONTRIBUTING.md).
