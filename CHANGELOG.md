# Changelog

Notable changes to Field Guide. Version numbers match `version=` in `runelite-plugin.properties`, which is
what the Plugin Hub shows.

## Unreleased

- **Shop access:** shop rows show the price your account pays and say what you still need ("Needs Lunar
  Diplomacy"), the discount you get ("Discount: Lumbridge & Draynor elite diary") or what can't be checked. Your
  quests, real levels and claimed diary rewards are read while logged in and kept per account, so pages stay right
  while logged out. Requirements for 161 shops (every seller of an untradeable and every conditional price) are
  curated from the Wiki in `tools/shop-rules.json`; a requirement it can't check is never assumed met.
- Other plugins can ask what shops sell the account (`fieldguide` / `shopAccess`, answered in their own namespace
  and again whenever it changes); Best Gear Setup's **No GE** uses it.
- Changelog: changes go under **Unreleased** until they merge; each version is marked in progress or released.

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
- Sections open one at a time and show a page of rows at a time (**Page size**, 5 by default), with a filter
  box on longer lists.
- All data is a bundled OSRS Wiki snapshot: the plugin makes no network requests.
