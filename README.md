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
same page with the same filter and drop-down choices, scrolled to the same place. Search by name, Wiki title or
variant, such as `Vorkath post-quest`. Use Up and Down to move through results, Enter to open the highlighted
result and Escape to clear the search. Back returns to your selection. A matching NPC version is selected in
Combat stats and Drops where the version names agree. Narrow results to **Items**, **NPCs** or non-NPC
**Drop sources**. On pages with three or more sections, **Jump to section** opens a section and scrolls to it.
**Wiki** opens the same page on the OSRS Wiki in your browser.

## Features

- **Item pages** show the GE price, value, high alch, weight, buy limit, examine text and equipment bonuses.
- **Other versions** compares forms listed on the same Wiki page. For potions with a known dose count,
  compare the GE price per dose across bottle sizes. Click another version to see its sources.
- **Compare gear** under Equipment bonuses lets you search for a second item in the same slot. See which
  bonuses change, plus speed and range where known. Comparing a two-handed weapon excludes off-hand bonuses.
- **Spend currency** lists shop rewards for items such as marks of grace. Enter a budget to see open offers
  within that amount for one purchase at default stock. Clear the budget to include locked and uncertain offers.
- **Uses** sum up what stands out about an item, and only what the rest of the page doesn't show: hand-written
  notes for some items, the bait or currency it's used as, gear near the top of its slot, and high alching when it
  beats selling on the GE. Items with nothing to add skip the section.
- **Shops** that sell the item in any currency, showing the price your account pays (quest and diary discounts
  included) and what you still need where you can't buy yet. Sort by price or travel time, or pick one region.
  Coin shops that undercut the GE show how far to buy the stock down and still profit selling there, here and
  on the shopkeeper's page.
- **Sell to** compares coin offers for items you already have. See the price for the first and next sale at
  default stock, check requirements and compare with GE proceeds and high alching. The best general store's
  offer is an estimate when calculated from the item's value. Actual prices depend on the shop's current stock.
- **Spawns** shows static ground pickup sites for 99 items. Hover a location for coordinates. Names beginning
  with “Near” are nearby landmarks. Access and whether the item is on the ground right now are unknown.
- **Recipes both ways:** what makes the item and what it's used in. Each row shows its cost and profit at GE prices
  and the levels you still need. Costs include coin fees at face value. **Only levels I have** hides the rest.
- **Drops** with quantity, rarity and the kills for a 50% and 90% chance at that rate (hover for 99%). **Dropped by**
  sorts by the chance of at least one drop per attempt, counting all rolls on that row. You can also sort by
  rarity per roll or name. Expand **Calculate** below the odds to enter an attempt count or target percentage.
  Each calculation uses one row independently. Past attempts don't change the odds on the next one.
  Where the snapshot links a location to that specific drop table, expand **Locations** in **Dropped by**
  to choose a site and route to it.
- **Gathering:** fishing spots, hunter creatures, rocks, trees and thieving targets, with level, XP and bait.
- **Gathering uses** on a tool or bait page shows what you can gather, where and how much XP each skill
  earns. Only unambiguous tool names match. When several inputs are listed they may be alternatives.
- **NPC pages:** combat stats for each version (levels, bonuses, defences, max hits, weakness, Slayer level and
  immunities), locations with spawn counts, drops by table and the shop the NPC runs, with what it sells each
  item for and what it pays for one.
- **Money makers** on the start page list ways to turn coins into more at GE prices, the most profit per item first:
  buying from shops to sell on the GE, buying on the GE or from shops to high alch, making items from GE
  materials, and selling to the shop that pays the most (general stores included), bought on the GE or from
  another shop. Hover a row for where its numbers come from; click it to open the item, or a shop's name to
  open its shopkeeper. **Make and sell** ranks and filters by profit per output item. Multi-output recipes
  also show the quantity made and total profit per make. Choose **Only levels I have** to hide recipes
  above the account's known levels. Shop deals show estimated profit across profitable units at default stock.
  **Avoid Wilderness** excludes shops marked Wilderness when choosing buyers and sellers. Routes can still
  cross the Wilderness. When counting nature runes, alch profit needs a known rune price.
  Sort by profit per item, lowest starting cost or name. **Max gp** limits the cost of the first purchase
  or one whole make, including a nature rune when enabled. Recipes count whole ingredients up front and
  exclude reusable tools. Filter by tool name to find a particular method. Batch totals assume you can
  buy all the listed units.
- **Bookmarks and recent lookups** remember the NPC variant you selected in search. Toggle a bookmark
  with the ribbon on a search result, page header or bookmark row. Use **×** to remove one recent lookup.
- **Right-click Lookup** on items in your inventory, bank, worn equipment, shops and on the ground, and on NPCs.
- **Knows your account:** quests, levels and diaries are read while logged in and remembered, so shop prices and
  level checks stay right after you log out.
- **Members content** has a star for free-to-play and logged-out players, and is faded on a free-to-play account.
- **Works with Best Gear Setup** and **Shortest Path** (see below).

![An item page (Rune scimitar), an NPC page (Vorkath's Combat stats, Locations and Drops) and the start page with a bookmark and recent lookups](https://raw.githubusercontent.com/aknaus1/field-guide/main/docs/images/pages.png)

Each page opens its first main list and single-row sections. Secondary lists such as **Other versions**,
**Gathering uses**, **Spend currency**, **Sell to** and **Spawns** start closed. Click any section's header
to open or close it. In a long list, click the page count between **Prev** and **Next**, type a page number
and press Enter to jump there. Escape cancels. **Settings** covers
where **Lookup** appears, **Rows per page** (5 by default), **Fade members content** and **Remember recent
lookups**. **Profit** turns the flip, high alch and recipe profit lines on or off, sets whether they count the GE
tax and the nature rune, whether Money makers hides shops your account can't use yet, and the least profit per item
worth showing.

## Planning

- Expand **Plan batch** on a recipe. Choose an output quantity or XP to gain in a listed skill. Enter the
  amount and press Enter or **Calculate**.
  The plan rounds up to whole makes, shows any extra output and totals the materials, XP and GE figures.
  Tools are reusable. For example, 20 steel platebodies take 100 steel bars and one hammer at an anvil.
  Open **How to make** on a material to compare its recipes. Each plan has its own **Add materials to list**
  button. Adding the ingredients for the bars leaves the original plan unchanged.
- Use **Add to shopping list** on an item or add a recipe's materials. Click **View list** or open
  **Home → Planning tools → Shopping list**. The GE estimate flags any items missing prices.
  **Set** replaces a quantity and **Got it** subtracts the amount you enter. **Undo** reverses the last edit.
  The list lasts until the plugin stops.
- Compare shops by full and partial coverage at default stock, access and travel time. Each shop shows
  individual prices and totals by currency for confirmed items only. A tilde marks estimates.
  Click a travel time to route to one shop. After shopping, check off
  the listed quantities in one step. This skips offers with unverified requirements or unknown stock.
- In **Home → Planning tools**, choose **Skill browser**. Use your real level or enter a custom one, then
  browse methods up to that level, the next five levels or all levels. Only the selected skill is filtered.
  Search by tool or secondary skill, such as `Magic 80`. Other skill requirements are checked against
  your account even when you use a custom level. Click a method to open its item or gathering source.

## Routing with Shortest Path

With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while you're logged in, every
shop, NPC location and gathering spot shows how long it takes to get there. Click the time to set it as Shortest
Path's destination, or use **Path to closest** to route to the quickest matching destination across all pages.
Region and text filters apply. For shops, it skips known locks and prefers confirmed access over uncertain
access. **Clear path** removes the path.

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
