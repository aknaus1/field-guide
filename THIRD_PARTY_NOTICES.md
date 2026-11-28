# Third-party notices

Field Guide's own code is released under the BSD 2-Clause licence (see `LICENSE`). That licence doesn't
cover the OSRS Wiki data bundled with the plugin, which keeps its own terms.

The Plugin Hub only ships the plugin JAR, so `LICENSE` and this file are included in it too, as
`META-INF/LICENSE` and `META-INF/THIRD_PARTY_NOTICES.md`.

## OSRS Wiki data

The bundled game data comes from the [Old School RuneScape Wiki](https://oldschool.runescape.wiki/) and its
contributors, and is published under **CC BY-NC-SA 3.0**
([licence](https://creativecommons.org/licenses/by-nc-sa/3.0/deed.en),
[legal code](https://creativecommons.org/licenses/by-nc-sa/3.0/legalcode.en),
[Wiki copyright page](https://oldschool.runescape.wiki/w/RuneScape:Copyrights)). Its attribution,
non-commercial and share-alike terms apply to this data, not the plugin's BSD licence.

| File | Where it comes from |
| --- | --- |
| `field-guide-data.json.gz` | Built by `tools/wiki_data.py` from the Wiki's `infobox_item`, `infobox_bonuses`, `storeline`, `infobox_shop`, `map`, `recipe`, `dropsline`, `infobox_monster`, `infobox_npc` and `locline` buckets, with location names and coordinates read from the `{{LocLine}}` and `{{Map}}` templates in page wikitext, retrieved between `2026-11-25T04:38:50Z` and `2026-11-26T00:55:32Z` (the monster combat stats and NPC pages were downloaded again last). Items removed from the game are left out with their shop, recipe and drop rows, as are other game modes and events (Leagues, Deadman, Speedrun), reclaim-only sellers and stock rows with no default stock. Names are resolved to record indexes, and names with no item infobox become name-only records. `tools/coverage-report.md` lists every change the generator makes to the source data. |

Retrieval times are in UTC; in Pacific time, the snapshot was taken on 24 and 25 November 2026. If you redistribute
the data, keep its `source` and `generated` fields with it.
