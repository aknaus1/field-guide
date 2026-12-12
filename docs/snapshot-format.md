# Snapshot format

`src/main/resources/com/fieldguide/field-guide-data.json.gz` is one gzipped JSON file, written by
`tools/wiki_data.py` and read by `GuideData`. This is the contract between them. Records refer to each other by
**array index**, so there are no name lookups at runtime and every reference is an `int`.

## Where the data comes from

| Bucket table | Gives |
| --- | --- |
| `infobox_item` | name, version, `item_id[]`, examine, value, high alch, weight, buy limit, tradeable, members, removal date |
| `infobox_bonuses` | the 14 equipment bonuses, slot, attack speed and range, combat style |
| `storeline`, `infobox_shop`, `map` | shop stock, price, currency, notes, what the shop pays (`store_buy_price`), location and coordinates; `LeagueRegion` gives the region |
| `recipe` | `production_json`: materials and quantities, tools, facility, skills (level, xp, boostable), output and quantity, ticks, members. Rows with `source_template` `skill info` are gathering methods |
| `dropsline` | source page, item, `drop_json`: rarity text, quantity low/high, rolls, drop type, notes, drop level, and a `rare_drop_table` flag |
| `infobox_monster`, `infobox_npc` | name, version, `id[]`/`npc_id[]`, combat level, hitpoints, examine, members, location text; `infobox_monster` also gives the combat stats |
| `locline` | NPC spawns and selected loose-item pickups with map id, plane, `coordinates[]`, members and region. NPC location names come from the `{{LocLine}}` parameters in page wikitext. Item sites use nearby landmarks or coordinates. |

`tools/coverage-report.md` gives the row counts, join rates and every row the generator dropped or changed.

## Generator rules

- **Dropped:** the shop rows of other game modes and events (Leagues, Deadman, Speedrun, historic: their
  currencies and sellers; their items and NPCs keep records under the Wiki's names); reclaim-only sellers such
  as Diango; stock rows with no default stock; and removed items (`removal_date` set), with their recipes, drops
  and stock rows.
- **Kept:** non-coin currencies. Noted variants are one row per shop. A row the shop only buys, or doesn't
  stock by default, still gives a `buys` row, and a shop that only buys is still a shop (with no stock rows).
- **Every name referenced** by a recipe, drop or stock row becomes an item record, even with no item infobox.
  Such a "stub" has only a name and no ids, so the plugin shows it without an icon and still links to it.
- **Drop sources that aren't NPCs** (chests, caskets, minigames) become NPC records of kind `other`. Their page
  shows drops only.
- **Map ids:** places on a `mapID` other than 0 (Keldagrim, Zanaris, Prifddinas, Dorgesh-Kaan) have real game
  coordinates, so the plugin routes to every coordinate, whatever its map.

## Format

Small or optional fields use objects with short keys. Leave out a key that has
no value; don't write `null` or `""`. The two big tables are positional arrays.

```jsonc
{
  "schema": 2,
  "generated": "2026-11-24T12:00:00Z",
  "source": "Old School RuneScape Wiki (oldschool.runescape.wiki), CC BY-NC-SA 3.0",

  // One record per item page+version. Index = item key.
  "items": [
    { "n": "Rune scimitar",          // display name
      "p": "Rune scimitar",          // wiki page
      "v": "Cracked",                // version anchor, omitted if none
      "ids": [1333],                 // game item ids; ids[0] is the icon id. Omitted for stubs
      "m": 1,                        // members
      "ex": "A vicious, curved sword.",
      "val": 25600, "ha": 15360, "w": 1.814, "t": 1, "bl": 70,
      "eq": { "slot": "weapon", "ab": [7,45,-2,0,0], "db": [0,0,0,0,0],
              "str": 44, "rstr": 0, "mdmg": 0.0, "pray": 0,
              "spd": 4, "rng": "1", "style": "Slash Sword" },
      "use": [["Alchemy", "Each cast of ..."]],  // curated [lead, text] lines from tools/item-uses.json, on every
                                     // record of the page; omitted for most items
      // Optional "loc" for ground pickups, e.g. on Spade:
      // [{"name":"Near Draynor Manor","region":"Misthalin","map":0,"pl":0,"pts":[[3120,3359]],"m":0}]
      "stub": 1                      // only on name-only stubs
    }
  ],

  // One record per wiki page, with monster/NPC versions inside. Index = npc key.
  "npcs": [
    { "n": "Hill Giant", "p": "Hill Giant",
      "k": "npc",                    // "npc", or "other" for non-NPC drop sources
      "m": 0, "ex": "A very large foe.",
      "ver": [ { "v": "", "ids": [2098, 2099], "cb": 28, "hp": 35,
                 "st": { ... } } ],     // monster combat stats, omitted if none (see "Monster stats" below)
      "loc": [ { "name": "Edgeville Dungeon", "region": "Misthalin",
                 "map": 0, "pl": 0, "pts": [[3117, 9845], [3110, 9840]], "m": 0,
                 "dv": "Post-quest" } ]   // drop version(s) this location belongs to, comma-separated
                                          // when several ("Drop table 1,Drop table 2", no space); omitted if none
      // "q": spawn count, one per LocLine coordinate (before de-duplicating pts). Omitted for infobox-only
      // places (an infobox map gives places, and polygons become one centroid) and for bucket-only rows cut at 100.
      // A location with only a text location has no map/pl/pts.
      // "img": the Wiki's infobox picture as a base64 PNG thumbnail that fits 36x32, only for an NPC whose
      // versions have no ids (the client can draw the others from their game models). Omitted if none.
    }
  ],

  // One record per shop page. Each entry in places is one row in the UI.
  "shops": [
    { "n": "Lumbridge General Store", "p": "Lumbridge General Store",
      "owner": 12,                   // npc index, or omitted
      "m": 0,
      "places": [ { "label": "Lumbridge", "region": "Misthalin",
                    "map": 0, "x": 3212, "y": 3246, "pl": 0 } ],
      "req": [3],                    // requirements (indexes into reqs) the shop needs, all of them; [] if none
      "gen": [400, 30]               // general stores only, which buy any tradeable item: [rate, delta], what it
                                     // pays per mille of value and how far that falls per one it holds, per mille
                                     // of value. The rate is what the Wiki says it pays for items worth 1,000+,
                                     // not its multiplier field (Rasolo's says 50, he pays 100). Omitted otherwise
    }
  ],

  // Positional: [shop, item, price, currency, stock, delta, notes, offers]
  //   currency: an item index (Coins, Tokkul, ...), or -1 with the name in notes
  //   stock: default stock; -1 = infinite, -2 = unknown
  //   delta: Wiki store_delta, or 0. notes: "" when none
  //   offers: the row's prices and what each needs, [[price, currency, req], ...] with req an index into
  //   reqs or -1. The player pays the cheapest one they meet; none met, the shop doesn't sell it to them.
  //   [] when the row's own price needs nothing beyond the shop.
  "stock": [[0, 5, 1, 7, 5, 0, "", []]],

  // Positional: [shop, item, pay, currency, delta], what a shop pays for an item at its default stock
  //   pay: the Wiki's store_buy_price; 0 is a price. A shop that won't buy an item ("N/A") has no row
  //   currency: an item index; a row paid in a currency that isn't an item is left out
  //   delta: Wiki store_delta, or 0. As in stock, the row without a note sets the pay
  //   An older snapshot without buys reads as having none.
  "buys": [[0, 5, 10240, 7, 30]],

  // Shop requirements, from tools/shop-rules.json (curated from the Wiki, which has no such Bucket field).
  // Composites refer to earlier entries. "vb" is the diary reward varbit, 1 once claimed.
  "reqs": [
    { "k": "quest", "q": "LUNAR_DIPLOMACY" },              // a RuneLite Quest constant, finished
    { "k": "skill", "s": "ATTACK", "l": 99 },              // a real level
    { "k": "diary", "r": "LUMBRIDGE", "t": "ELITE", "vb": 4538 },
    { "k": "all", "of": [0, 2] },                          // also "any", and "count" with "n"
    { "k": "unknown", "why": "White Knight rank Master" }  // real, but not checkable: never assumed met
  ],

  // One record per recipe.
  "recipes": [
    { "out": [5, 1],                       // [item, quantity]
      "mat": [[9, 2]],                     // [item, quantity]
      "tools": [11],                       // item indices
      "fac": "Anvil",                      // facility text, omitted if none
      "sk": [["Smithing", 90, 150.0, 1]],  // [skill, level, xp, boostable 0/1]
      "ticks": 5, "m": 0 }
  ],

  // Positional: [npc, item, qtyLow, qtyHigh, rarityText, rarity, rolls, flags, notes, version]
  //   rarity: probability as a double (1/128 -> 0.0078125; "Always" -> 1.0),
  //   or -1 if rarityText ("Varies", "2 x 1/128") doesn't parse to one number
  //   flags: bit 1 = from the rare drop table, bit 2 = approximate, bit 4 = noted
  //   notes: drop type (left out when it is the default "combat") plus
  //   name/rarity notes, "" when none
  //   version: the source's drop version (e.g. "Post-quest" for Vorkath#Post-quest),
  //   "" when the row applies to the whole page. Only sometimes matches loc[].dv
  //   (182 of 623 versions); sometimes ver[].v instead, so the plugin filters drops by these strings.
  "drops": [[0, 5, 1, 1, "1/128", 0.0078125, 1, 0, "", ""]],

  // One record per gathering method and source (see "Gathering methods" below).
  "gather": [
    { "sk": [["Fishing", 40, 90.0, 0]],   // [skill, level, xp, boostable] as in recipes; the first is the
                                          // gathering skill, later ones are extra requirements (Strength)
      "tool": "Lobster pot",              // tool or trap text; omitted when none is needed
      "src": 1998,                        // source npc index (creature, fishing spot, rock, tree, stall, NPC)
      "dv": "Cage",                       // the source's drop version that yields the products, if just one
      "out": [11211] }                    // item indexes it yields
  ]
}
```

The plugin builds the reverse indexes at load time (item → shops, recipes made
by and used in, dropped by, gathered from; npc → drops, shops owned, gathered
here). They aren't stored. A snapshot without `gather` reads as having none.

### Ground pickups (`items[].loc`)

The cached `locline` table also includes scenery, crops and quest objects. The generator limits pickup sites to
the loose-item pages listed in `PICKUP_PAGES`. Each must match a single unversioned item with one game ID by
exact page title. It skips shared NPC pages, uncertain regions, invalid planes, truncated coordinate lists
and unfamiliar coordinate annotations. It discards quantities and respawn times and de-duplicates tiles within
each row. Members-only items or sites set `m` to 1.

The table lacks item location names and access conditions. A label such as **Near Draynor Manor** uses an NPC
location point within 12 tiles of every pickup tile on the same map and plane. Otherwise the label shows the
first tile and plane. Routing can target any of the row's points. A site describes a possible pickup, with no
claim about access, current availability or quantity. Items with no such data omit `loc`, as do older snapshots.

### Monster stats (`ver[].st`)

Each `infobox_monster` version carries its infobox combat stats in `st`
(`GuideData.Stats`). The object is left out when the row has none, and
`infobox_npc` versions never have it. Inside `st`, a key is left out when the
Wiki leaves the field blank or writes "N/A". Ints include real 0 and negative
values. Flags are `1`, or left out when false or not stated. Each key has one
JSON type, which `check()` enforces.

```jsonc
"st": {
  "atk": 560, "str": 308, "def": 214, "mag": 150, "rng": 308,  // levels (hp stays in ver[].hp)
  "mh": "30 (Magic), 32 (Melee), 80 (Dragonfire)",  // max hit: always a string, Wiki entries joined by ", "
  "spd": 5,                 // attack speed in ticks; the Wiki's -1 and 0 (non-attacking monsters) are left out
  "sty": "Slash, Magic, Ranged, Dragonfire",        // attack styles joined by ", "; "None" is left out
  "ag": 1, "agn": "Yes, unless wearing an Armadyl-affiliated item",  // aggressive; note only when the
  "po": 1, "pon": "Yes (venom)",                    // text says more than Yes/No ("Varies", "Disease (10)")
  "ipo": 1, "ive": 1,       // immune to poison / venom (resistance >= 100, the Wiki's own threshold)
  "vpo": 1,                 // venom poisons it instead (venom_resistance "Poisons", e.g. TzTok-Jad)
  "ica": 1, "ith": 1,       // immune to cannons / thralls
  "aatk": 16, "astr": 0, "amag": 150, "amdmg": 56, "arng": 78, "arstr": 0,  // aggressive: melee accuracy,
                            // strength, magic, magic damage %, ranged, ranged strength
  "dstab": 26, "dslash": 108, "dcrush": 108, "dmag": 240,  // defensive
  "dlight": 26, "dstd": 26, "dheavy": 26,           // ranged defence: light, standard, heavy
  "ew": "Fire", "ewp": 40,  // elemental weakness (Fire, Earth, Water, Air) and its percent
  "slvl": 85, "sxp": 750,   // slayer level and XP (sxp may be fractional: 13.5)
  "sz": 7, "xpb": 2.5       // size in tiles, combat XP bonus % (fractional or negative)
}
```

The Bucket table has no plain ranged defence (`range_defence_bonus` is empty on
every row) and no stab, slash or crush attack bonuses, so those aren't in the
snapshot. Burn immunity and monster attributes (demon, dragon, undead) are
downloaded to the cache but not written.

### Gathering methods (`gather`)

Each `gather` row is one way to gather with Hunter, Fishing, Mining,
Woodcutting or Thieving at one source (`GuideData.Gather`, indexes
`itemGathering` and `npcGathering`). The rows come from the Wiki's
`{{Skill info}}` template, which the `recipe` Bucket table stores with
`source_template` `skill info`. The template is on either page:

- **On a product's item page** (Raw lobster, Iron ore, Logs): the row yields
  that item at each `uses_facility` page. There is one gather row per facility,
  so Raw tuna's harpoon row becomes two rows (Fishing spot (cage, harpoon) and
  the Piscatoris spot).
- **On the source's page** (Crimson swift, Iron rocks, a fishing spot, a stall
  or a pickpocket NPC): the row yields the source's `drops` rows of the skill's
  drop type (`hunter`, `fishing`, `mining`, `woodcutting` or `thieving`) whose
  rarity is Always. Rare extras such as clue nests and pets stay in `drops`.
  When those drops have drop versions, the row takes the version its anchor
  names (Sq'irk tree#Winter) plus unversioned drops. Without such an anchor it
  takes only unversioned drops (Gold rocks: not Witchaven's 'perfect' gold ore),
  or the only version there is. When several versions hold them it takes none:
  Fishing spot (river) has Bream and Leechfin, each at its own level.

It isn't one-to-one:

- A fishing spot has a row per fish and option (Fishing spot (cage, harpoon):
  lobster by cage; tuna and swordfish by harpoon; each fish barehanded), so
  group a spot's rows by `tool` or `dv`.
- A creature row can yield several items (Crimson swift: Bones, Raw bird meat,
  Red feather).
- A creature can have several methods (Young impling: `v` Net and
  Bare-handed).
- An item can come from many sources: Logs from 13 trees, and Coins from 54
  pickpocket targets.

Every key, from several rows (`xpt` only comes with an xp of -1, and `at` only
without `src`):

```jsonc
{ "sk": [["Fishing", 55, 80.0, 0], ["Strength", 35, 8.0, 0]],
  "xpt": "1,950–2,461",   // with "sk": [["Hunter", 80, -1.0, 0]] (Herbiboar): xp text when the first xp is -1
                          // (a range or "Varies"); levels such as "80 (boostable)" keep their number, "Varies" is -1
  "tool": "Harpoon",      // plain text of the Wiki's tools ("Insect net or Magic insect net", "Spiked pit")
  "mat": [[7996, 1]],     // [item, quantity] per bait or material used up (Fishing bait, Impling jar);
                          // names that aren't an item record are left out, never stubs
  "src": 1998,            // npc index of the source; kind "other" records (rocks, trees, stalls) included
  "at": "Sweetgrub Mound",  // never with src: a facility with no npc record, by name
  "out": [11258],         // products; omitted when none is known (an impling's loot is its drop table)
  "v": "Barehanded",      // the Skill info row's anchor: a method ("Barehanded", "Net") or a version ("GWD");
                          // omitted when it names the product's own item version (Granite#2kg)
  "dv": "Harpoon",        // only with src: the source's drop version holding the products ("Cage", "Small net")
  "m": 1 }                // members: the Wiki's flag, a members source, or a members product
```

Every row has `src` or `out`. When an item page's row and the source page's row
describe the same method, source, products and facts, they are merged (Iron ore
and Iron rocks). A row is dropped when a row with a source npc and the same
facts covers its products: a row with no source (Raw guanic bat (0) next to
Guanic bat), or one with the same source and fewer products (Fishing spot
(river)'s own row next to Raw bream's). These rows are dropped as well:

- pages that are neither an item nor an npc record (doors, cages, vines, ore
  veins: 87 rows);
- source pages with no drops of the skill: kind `other` records, and NPC pages
  that give no xp (quest steps);
- event pages, and The Node. The Node is assumed to be Grid Master's hub, but
  this wasn't checked against its Wiki categories. Its tree, oak and iron rock
  rows give 0 xp.

`check()` enforces the shape: known keys, 4-field `sk` entries, a gathering
first skill, and references in range.
