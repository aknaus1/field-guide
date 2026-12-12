# Changelog

Notable changes to Field Guide. Version numbers match `version=` in `runelite-plugin.properties`, which is
what the Plugin Hub shows.

## Unreleased

## 0.1.1 (in progress)

- **Money makers:** check membership before choosing shops on either side of a trade.
- **Shopping:** keep unverified members' offers out of confirmed quantities, totals and currency budgets.
- **Search:** prefer exact NPC variant names over partial matches.
- **Drop locations:** distinguish same-named sites and route to the selected one.
- **Navigation:** jump to a page by number and manage bookmarks and individual recent lookups from the lists.
- **Saved lookups:** keep the NPC variant selected in search when reopening a bookmark or recent lookup.
- **Other versions:** compare items on the same Wiki page, including GE cost per dose for potions.
- **Gathering uses:** look up tools and bait to see their methods, products and requirements.
- **Skill browser:** find methods by tool and see unmet secondary skill levels.
- **Recipes:** count coin fees at face value in cost and profit calculations.
- **Shopping list:** show individual costs and keep uncertain offers out of confirmed totals.
- **Money makers:** filter by starting budget or recipe tool and sort by profit, starting cost or name.
- **Shops:** give long locations and prices separate lines so both stay readable.
- **Navigation:** jump to sections, narrow search by result type and open the shopping list from an item or batch.
- **Back:** keep gear comparisons, currency budgets, batch targets, drop odds and chosen drop locations.
- **Compare gear:** find another item for the same slot and compare its equipment bonuses.
- **Spend currency:** browse shop rewards and filter them by the amount of currency you have.
- **Drop locations:** see and route to the locations listed for a specific drop table.
- **Planning:** calculate batches by XP, estimate GE shopping costs and check off quantities with Undo.
- **Money makers:** avoid Wilderness shops, see estimated returns across profitable units and skip unpriced alchs
  when counting nature runes. Uses also waits for a rune price.
- **Search and navigation:** search by page and variant, pick results with the arrow keys and Enter, and return
  to the same results and bookmark filters with Back.
- **Panel:** bring Money makers higher on Home, wrap long names and deal prices, and keep members rows legible.
- **Routing:** Path to closest follows the current region and text filters across all matching pages.
- **Money makers:** compare recipe profits per output, show batch totals and filter by level. Prefer accessible
  stores with slower price drops on ties and flag Wilderness destinations.
- **Shop access:** a known missing requirement blocks a shop even when another requirement is unknown.
- **Drops:** sort sources by chance per attempt and calculate odds for a chosen number of attempts or target chance.
- **Sell to:** compare shop offers for items you own with GE and high alch proceeds.
- **Batch calculator:** plan whole makes, materials, tools, XP and GE totals from a recipe.
- **Shopping list:** add items and recipe materials, then compare shop coverage, costs and travel times.
- **Skill browser:** browse recipes and gathering methods by skill, current level and upcoming unlocks.
- **Spawns:** show static ground item locations and routes from the bundled Wiki snapshot.
- Document planning, version comparisons, budgets, gathering, navigation and pickup data, and add offline renders.

## 0.1.0 (released 2026-12-02)

First release.

- **Lookup:** search the side panel for any item or NPC, or right-click one in the inventory, bank, worn
  equipment, a shop, on the ground or in the game world and choose **Lookup**. Each place can be turned off.
  Every name on a page opens its own page, and **Wiki** opens the page on the OSRS Wiki in your browser.
- **Item pages:** GE price, value, high alch, weight, buy limit, examine text and equipment bonuses; the shops
  that sell it in any currency, sorted by price or travel time and filtered by region; the recipes that make it
  and use it; the monsters that drop it, with quantity and rarity; and how to gather it (Fishing, Hunter,
  Mining, Woodcutting and Thieving), with level and XP.
- **Uses:** item pages open with what stands out about the item, and only what the rest of the page doesn't
  show: hand-written notes for 241 items (`tools/item-uses.json`, checked against the Wiki), less any line Made by,
  Shops, Gathering or Dropped by already covers; for the rest, the gathering methods that use it up and the shops
  that take it as currency. Worn items near the top of their slot show their rank there, and high alch shows when
  it beats selling on the GE after tax. Items with nothing to add have no Uses section.
- **Recipe profit:** Made by and Used in rows show what one make costs and earns at GE prices, selling the
  output after GE tax ("Cost 9,300 gp · Profit +2,460 gp · 28 gp/xp"), and name the parts with no GE price. Turn
  off with **Show recipe profit**.
- **Level checks:** recipe and gathering rows say which levels the account still needs ("Needs 72 Herblore
  (boostable)"), and recipe lists can show **Only levels I have** (real levels; boosts and quests aren't counted).
  A level that isn't known is never shown as missing.
- **Drop odds:** drop rows show the kills (tries, for thieving, chests and other non-combat drops) for a 50% and
  90% chance of at least one at that row's rate; the tooltip adds 99% and the average drops. "~" marks approximate
  rates.
- **Shop access:** shop rows show the price your account pays and say what you still need ("Needs Lunar
  Diplomacy"), the discount you get ("Discount: Lumbridge & Draynor elite diary") or what can't be checked. Your
  quests, real levels and claimed diary rewards are read while logged in and kept per account, so pages stay right
  while logged out. Requirements for 161 shops (every seller of an untradeable and every conditional price) are
  curated from the Wiki in `tools/shop-rules.json`; a requirement it can't check is never assumed met.
- **Store flips:** Shops rows in coins, on item pages and shopkeepers' pages, show how far to buy the stock down
  and still profit selling on the GE after its 2% tax ("Flip: buy down to 7 left, +2,340 gp"), from the Wiki's
  per-unit price rise.
- **Profit settings:** the **Profit** section turns the flip, high alch and recipe profit lines on or off, and
  sets whether they count the 2% GE tax on what sells there (**Include GE tax**; items the GE doesn't tax, such as
  bonds, energy potions, basic tools, low-level food, ammunition and teleports, are never charged it) and the
  nature rune an alch uses (**Include nature rune cost**), and the least profit per item worth a line (**Minimum
  profit**).
- **Shop pay data:** the bundled data records what each shop pays for the items it buys (including ones it
  doesn't stock), the shops that only buy, and each general store's pay rate. A shopkeeper's page says what the
  shop pays for each item it sells ("Buys for 120 gp").
- **Money makers:** a start-page list of ways to make money at GE prices, the most profit per item first, in six
  modes: shop to GE, GE to high alch, shop to high alch, making items from GE materials, and GE to shop and shop to
  shop, selling to the shop that pays the most (general stores pay their share of the value of any tradeable item
  that can be alched). It follows the Profit settings, and **Hide locked shops in Money makers** leaves out shops
  the account can't trade with yet; a locked deal says what it needs, with its profit greyed. A shop's name on a
  row opens its shopkeeper.
- **NPC pages:** a Combat stats card for each version, drawn as level tiles with skill icons, an accuracy and
  strength table by style, defence bars with the lowest in green, a bar for each max hit, and attack styles and
  immunities as chips (its level tiles stay in view when it's closed); locations with spawn counts, drops by drop
  table, the shop the NPC runs and what can be gathered from it.
- **NPC pictures:** NPC pages and rows show the NPC drawn from its game model. NPCs with no game id (tracked
  kebbits and other NPCs the game never shows) use the Wiki's picture, bundled as a small thumbnail.
- **Bookmarks and recent lookups:** a ribbon on each page header bookmarks it; the start page (the house button)
  lists bookmarks and the last 10 pages opened, and Back from the first page returns there. Option: **Remember
  recent lookups**. Kept per RuneLite profile; the config panel's Reset leaves them.
- **Navigation:** Back and Forward step through the pages opened, and a page you go back or forward to opens as you
  left it: open sections, each list's page, filter and drop-downs, and scroll position. Back over search results
  puts them away; Enter opens the first result and Escape clears the box.
- With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while logged in, shop, NPC
  and gathering rows show the travel time and set the destination; **Path to closest** routes to the nearest
  one. Destinations go to GPS instead when it's on.
- A monster's Combat stats open it in [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup)
  with **Best setup**, and Best Gear Setup results can be looked up here. Both need Best Gear Setup 1.1.5 or later;
  with an older one, **Best setup** isn't shown.
- Other plugins can ask what shops sell the account (`fieldguide` / `shopAccess`, answered in their own namespace
  and again whenever that changes); Best Gear Setup's **No GE** uses it.
- Members content is marked for free-to-play and logged-out players, and faded on a free-to-play account
  (**Fade members content**).
- Every section opens and closes from its header, on its own, so any number can be open at once. Each page opens
  its first list and every single-row section; search results, Bookmarks and Recent start open, and a closed
  Bookmarks or Recent stays closed when the start page is built again. A section can show a short view under its
  header, open or closed. Sections show a page of rows at a time (**Rows per page**, 5 by default; "Page 1 of 4"),
  with a filter box on longer lists; a list never gets shorter as its pages turn. Long page titles and tooltips
  wrap.
- All data is a bundled OSRS Wiki snapshot: the plugin makes no network requests.
- README with page screenshots (`docs/images/`), the settings named and a Best Gear Setup section.
