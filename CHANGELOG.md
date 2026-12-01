# Changelog

Notable changes to Field Guide. Version numbers match `version=` in `runelite-plugin.properties`, which is
what the Plugin Hub shows.

## Unreleased

- **Panel polish:** item and NPC names say each part once ("Elven top (white vest)"); long page titles wrap onto a
  second line; what a shop needs wraps onto more lines; a location's drop table has its own line; a lone shop or
  location shows only **Clear path** above it; recipe rows without an icon line up with the rest; equipment bonuses
  sit in one column; long tooltips wrap; one red for losses and penalties; sort drop-downs say what they sort by
  ("By travel time"); recipe and Money makers profits say "gp"; a section header's and a faded row's tooltips show
  over their text too; the scroll bar is always there, so rows don't reflow as sections open; a list sorted by
  travel time sorts again once the times stop arriving, not once per answer.
- **Money makers:** the count shows once prices load; prices already seen show at once when you come back; GE to
  shop names the shop first; a locked deal says what it needs, with its profit greyed; the whole row has the
  tooltip; a shop's name opens its shopkeeper; the filter offers to match shops only in the ways that have them.
- **Navigation:** a Home button opens the start page; Back over search results puts them away; a page you go back
  or forward to opens as you left it (open sections, each list's page, filter and drop-downs, scroll position), and
  a refresh keeps your place too. Enter opens the first search result and Escape clears the box. Pagers read "Page
  1 of 4" and bring the section's top back into view. The start page says how to bookmark while you have none.
- **Wording:** item headers say "Members" or "Free-to-play" as NPC headers do; the buy limit says "per 4 hours"; a
  recipe whose own item has no GE price says "No GE price for this item".

## 0.1.0 (in progress)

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
  output after GE tax ("Cost 9,300 · Profit +2,460 · 28 gp/xp"), and name the parts with no GE price. Turn off
  with **Show recipe profit**.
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
  sets whether they count the 2% GE tax on what sells there (**Include GE tax**) and the nature rune an alch uses
  (**Include nature rune cost**), and the least profit per item worth a line (**Minimum profit**).
- **Shop pay data:** the bundled data records what each shop pays for the items it buys (including ones it
  doesn't stock), the shops that only buy, and each general store's pay rate.
- **Money makers:** a start-page list of ways to make money at GE prices, the most profit per item first, in six
  modes: shop to GE, GE to high alch, shop to high alch, making items from GE materials, and GE to shop and shop to
  shop, selling to the shop that pays the most (general stores pay their share of any tradeable item's value). It
  follows the Profit settings, and **Hide locked shops in Money makers** leaves out shops the account can't trade with yet.
- **NPC pages:** a Combat stats card for each version, drawn as level tiles with skill icons, an accuracy and
  strength table by style, defence bars with the lowest in green, a bar for each max hit, and attack styles and
  immunities as chips (its level tiles stay in view when it's closed); locations with spawn counts, drops by drop
  table, the shop the NPC runs and what can be gathered from it.
- **NPC pictures:** NPC pages and rows show the NPC drawn from its game model. NPCs with no game id (tracked
  kebbits and other NPCs the game never shows) use the Wiki's picture, bundled as a small thumbnail.
- **Bookmarks and recent lookups:** a ribbon on each page header bookmarks it; the start page lists bookmarks and
  the last 10 pages opened, and Back from the first page returns there. Option: **Remember recent lookups**. Kept
  per RuneLite profile; the config panel's Reset leaves them.
- With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while logged in, shop, NPC
  and gathering rows show the travel time and set the destination; **Path to closest** routes to the nearest
  one. Destinations go to GPS instead when it's on.
- A monster's Combat stats open it in [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup)
  with **Best setup**, and Best Gear Setup results can be looked up here. Both need Best Gear Setup 1.1.5 or later.
- Other plugins can ask what shops sell the account (`fieldguide` / `shopAccess`, answered in their own namespace
  and again whenever that changes); Best Gear Setup's **No GE** uses it.
- Members content is marked for free-to-play and logged-out players, and faded on a free-to-play account
  (**Fade members content**).
- Every section opens and closes from its header, on its own, so any number can be open at once. Each page opens
  its first list and every single-row section; search results, Bookmarks and Recent start open, and a closed
  Bookmarks or Recent stays closed when the start page is built again. A section can show a short view under its
  header, open or closed. Sections show a page of rows at a time (**Rows per page**, 5 by default), with a filter box
  on longer lists.
- All data is a bundled OSRS Wiki snapshot: the plugin makes no network requests.
- README with page screenshots (`docs/images/`), the settings named and a Best Gear Setup section.
