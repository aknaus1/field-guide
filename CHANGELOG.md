# Changelog

Notable changes to Field Guide. Version numbers match `version=` in `runelite-plugin.properties`, which is
what the Plugin Hub shows.

## Unreleased

- **Uses:** hand-written notes on what an item is for (`tools/item-uses.json`, checked against the Wiki) lead its
  Uses section in place of the recipe, gathering and currency counts; 244 items so far, the rest keep the counts.

## 0.1.0 (in progress)

First release.

- Look up any item or NPC from the side panel's search, or right-click one in the inventory, bank, worn
  equipment, a shop, on the ground or in the game world and choose **Lookup**. Each place can be turned off.
- **Item pages:** GE price, value, high alch, weight, buy limit and equipment bonuses; the shops that sell it
  in any currency, sorted by price or travel time and filtered by region; the recipes that make it and use it;
  the monsters that drop it, with quantity and rarity; and how to gather it (Fishing, Hunter, Mining,
  Woodcutting and Thieving), with level and XP.
- **NPC pages:** combat stats by version, locations with spawn counts, drops by drop table, the shop it runs
  and what can be gathered from it.
- With [Shortest Path](https://runelite.net/plugin-hub/show/shortest-path) on and while logged in, shop, NPC
  and gathering rows show the travel time and set the destination; **Path to closest** routes to the nearest
  one. Destinations go to GPS instead when it's on.
- A monster's Combat stats open it in [Best Gear Setup](https://runelite.net/plugin-hub/show/best-gear-setup)
  with **Best setup**, and Best Gear Setup results can be looked up here. Both need Best Gear Setup 1.1.5 or later.
- Members content is marked for free-to-play and logged-out players, and faded on a free-to-play account
  (**Dim members content**).
- Sections open and close on their own, so any number can be open at once, and show a page of rows at a time
  (**Page size**, 5 by default), with a filter box on longer lists.
- All data is a bundled OSRS Wiki snapshot: the plugin makes no network requests.
- **Shop access:** shop rows show the price your account pays and say what you still need ("Needs Lunar
  Diplomacy"), the discount you get ("Discount: Lumbridge & Draynor elite diary") or what can't be checked. Your
  quests, real levels and claimed diary rewards are read while logged in and kept per account, so pages stay right
  while logged out. Requirements for 161 shops (every seller of an untradeable and every conditional price) are
  curated from the Wiki in `tools/shop-rules.json`; a requirement it can't check is never assumed met.
- Other plugins can ask what shops sell the account (`fieldguide` / `shopAccess`, answered in their own namespace
  and again whenever it changes); Best Gear Setup's **No GE** uses it.
- Changelog: changes go under **Unreleased** until they merge; each version is marked in progress or released.
- **Uses:** item pages open with what the item is for: the slot it's worn in and how it ranks there on its best
  bonus, the recipes it's an ingredient or tool in (by skill), gathering methods that use it up, shops that take it
  as currency, and high alch against the GE price.
- **Recipe profit:** Made by and Used in rows show what one make costs and earns at GE prices, before GE tax
  ("Cost 9,300 · Profit +2,700 · 31 gp/xp"), and name the parts with no GE price. Turn off with **Show recipe
  profit**.
- **Level checks:** recipe and gathering rows say which levels the account still needs ("Needs 72 Herblore
  (boostable)"), and recipe lists can show **Only levels I have** (real levels; boosts and quests aren't counted).
  A level-up rebuilds the open page only if it checks that skill. Every real level is now read and kept per
  account; a level that isn't known is never shown as missing.
- **Drop odds:** drop rows show the kills (tries, for thieving, chests and other non-combat drops) for a 50% and
  90% chance of at least one at that row's rate; the tooltip adds 99% and the average drops. "~" marks approximate
  rates.
- **Bookmarks and recent lookups:** a ribbon on each page header bookmarks it; the start page lists bookmarks and the
  last 10 pages opened, and Back from the first page returns there. Option: **Remember recent lookups**. Kept per
  RuneLite profile; the config panel's Reset leaves them.
- `shopAccess` is sent again only when what shops sell the account changes, not on every level-up.
- Fixed: the first progress save on an account with no RuneLite RS profile no longer reloads the new, empty
  profile, which sent subscribers "unknown" progress for a tick.
- Fixed: the members star no longer replaces the item icon of a recipe's first material or a gathering row's
  first product; it is drawn after the name.
- Fixed: a recipe row's cost and profit line opens the recipe when clicked, also when GE prices arrive after
  the row is built.
- Tools: a rejected refresh no longer stamps the cache with today's retrieval time.
- Notices: `tools/shop-rules.json` and `tools/coverage-report.md` are listed as Wiki-derived; retrieval times
  are given in UTC only.
- Docs: wording cleanup in the data tools and shop rules; the snapshot format example shows schema 2.
- **NPC pictures:** NPC pages and search, bookmark and recent rows show the NPC drawn from its game model in
  place of the plain figure, which stays until the picture is drawn. NPCs with no game id (tracked kebbits and
  other NPCs the game never shows) use the Wiki's picture, bundled as a small thumbnail in the snapshot.
- Search no longer lists the Wiki's `(interface item)` pictures that no shop, recipe or drop uses, such as the
  Hunter guide's 12 "Kebbit" pictures; the snapshot leaves out all 311. Construction furniture keeps its 287.
- **Combat stats** are drawn rather than listed: level tiles with skill icons, an accuracy and strength table by
  style, defence bars with the lowest in green, a bar for each max hit, and attack styles and immunities as chips.
  Its header folds it down to the level tiles (open to start with).
- Fixed: a negative combat XP bonus no longer reads "+-100%".
