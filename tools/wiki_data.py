"""Generate the Field Guide item and NPC snapshot from the OSRS Wiki, plus a coverage report.

Inputs are Old School RuneScape Wiki Bucket tables and page wikitext (CC BY-NC-SA 3.0). Every download is
cached under tools/cache, so a second run sends no requests. The snapshot follows the contract in
docs/snapshot-format.md; records refer to each other by array index.

  python -I tools/wiki_data.py            # offline from the cache (downloads only what is missing)
  python -I tools/wiki_data.py --refresh  # download everything again (set FIELD_GUIDE_WIKI_CONTACT)
  python -I tools/wiki_data.py --refresh-table infobox_monster  # download one Bucket table again
  python -I tools/wiki_data.py --out PATH # snapshot path (default tools/out/field-guide-data.json.gz)

Wiki content is untrusted data: it is parsed with regular expressions and json, never evaluated.
"""
import argparse
import base64
import collections
import gzip
import html
import json
import math
import pathlib
import re
import sys
import time

TOOLS = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS))
import wiki_api  # noqa: E402

CACHE = TOOLS / "cache"
OUT = TOOLS / "out" / "field-guide-data.json.gz"
REPORT = TOOLS / "coverage-report.md"
META = CACHE / "meta.json"
TOOL = "wiki_data.py"
PAGE = 5000  # Bucket rows per request (checked: limit(5000) returns 5000 rows; storeline pages to its 6,400)
SCHEMA = 2
SOURCE = "Old School RuneScape Wiki (oldschool.runescape.wiki), CC BY-NC-SA 3.0"

DATASETS = {
    "infobox_item": ["page_name", "page_name_sub", "item_name", "item_id", "version_anchor", "default_version",
                     "is_members_only", "examine", "high_alchemy_value", "value", "weight", "buy_limit", "tradeable",
                     "removal_date"],
    "infobox_bonuses": ["page_name", "page_name_sub", "stab_attack_bonus", "slash_attack_bonus",
                        "crush_attack_bonus", "range_attack_bonus", "magic_attack_bonus", "stab_defence_bonus",
                        "slash_defence_bonus", "crush_defence_bonus", "range_defence_bonus", "magic_defence_bonus",
                        "strength_bonus", "ranged_strength_bonus", "prayer_bonus", "magic_damage_bonus",
                        "equipment_slot", "weapon_attack_speed", "weapon_attack_range", "combat_style"],
    # Combat stat field names checked against Bucket:Infobox_monster (2026-11-25).
    "infobox_monster": ["page_name", "page_name_sub", "name", "id", "version_anchor", "default_version",
                        "combat_level", "hitpoints", "examine", "is_members_only",
                        "attack_level", "strength_level", "defence_level", "magic_level", "ranged_level",
                        "max_hit", "attack_speed", "attack_style", "is_aggressive", "poisonous",
                        "poison_resistance", "venom_resistance", "cannon_immune", "thrall_immune", "burn_immune",
                        "attack_bonus", "strength_bonus", "magic_attack_bonus", "magic_damage_bonus",
                        "range_attack_bonus", "range_strength_bonus", "stab_attack_bonus", "slash_attack_bonus",
                        "crush_attack_bonus", "stab_defence_bonus", "slash_defence_bonus", "crush_defence_bonus",
                        "magic_defence_bonus", "range_defence_bonus", "light_range_defence_bonus",
                        "standard_range_defence_bonus", "heavy_range_defence_bonus", "elemental_weakness",
                        "elemental_weakness_percent", "slayer_level", "slayer_experience", "size",
                        "experience_bonus", "attribute"],
    # infobox_npc has no version_anchor field (checked against Bucket:Infobox_npc); the version is in page_name_sub.
    "infobox_npc": ["page_name", "page_name_sub", "npc_name", "npc_id", "default_version", "examine", "location",
                    "is_members_only"],
    "locline": ["page_name", "page_name_sub", "members", "mapid", "plane", "coordinates", "leagueregion"],
    "storeline": ["page_name", "page_name_sub", "sold_by", "sold_item", "store_buy_price", "store_sell_price",
                  "store_currency", "store_delta", "store_stock", "store_notes", "sold_item_json"],
    "infobox_shop": ["page_name", "page_name_sub", "shop_name", "shop_version", "location", "owner",
                     "is_members_only"],
    "map": ["page_name", "page_name_sub", "features", "options", "is_historic"],
    "recipe": ["page_name", "page_name_sub", "uses_material", "uses_tool", "uses_facility", "is_members_only",
               "uses_skill", "source_template", "production_json"],
    "dropsline": ["page_name", "page_name_sub", "item_name", "drop_json", "rare_drop_table"],
}
# A refresh smaller than this is a broken download; the previous cache is kept.
MINIMUM = {"infobox_item": 10000, "infobox_bonuses": 3000, "infobox_monster": 1000, "infobox_npc": 3000,
           "locline": 3000, "storeline": 5000, "infobox_shop": 300, "map": 1000, "recipe": 1000,
           "dropsline": 20000, "pages-locline": 500, "pages-npc": 2000, "categories-sellers": 300, "redirects": 50, "pages-shops": 1,
           "npc-images": 100}

# --- Shop rules (docs/snapshot-format.md, "Generator rules") ------------------------------------------------
MODE_CURRENCIES = {"league points", "deadman points", "speedrun points", "event points"}
LEAGUE_NOTE = re.compile(r"League", re.I)
# Seller categories of other game modes (a Deadman-only seller such as Nigel trades in blood money).
MODE_CATEGORY = re.compile(r" League$|^Deadman|^Grid Master$|^Quest Speedrunning$|^Beta|[Ss]helved content|"
                           r"^Discontinued content$")
# Reclaim-only sellers, dropped after review: Diango's holiday items can only be reclaimed by players who had them.
RECLAIM_SELLERS = {"Diango"}
# The Wiki's sell price for an item a shop buys but never sells.
NOT_SOLD_PRICE = 10_000_000_000
# The seller category of the shops that buy any tradeable item, at a share of its value.
GENERAL_STORES = "General stores"
INFINITE_STOCK = -1  # the snapshot's stock int for "∞" (see the coverage report)
UNKNOWN_STOCK = -2  # the stock int for "N/A" or "Unknown" on a row the shop does sell
# Bonus field order inside "ab" and "db": stab, slash, crush, magic, ranged (the in-game equipment screen order).
ATTACK = ["stab_attack_bonus", "slash_attack_bonus", "crush_attack_bonus", "magic_attack_bonus",
          "range_attack_bonus"]
DEFENCE = ["stab_defence_bonus", "slash_defence_bonus", "crush_defence_bonus", "magic_defence_bonus",
           "range_defence_bonus"]
# Monster combat stats, the "st" object of a ver entry: (key, Bucket field), written whenever the Wiki gives an
# int (0 and negative values included) and left out when blank.
STAT_LEVELS = [("atk", "attack_level"), ("str", "strength_level"), ("def", "defence_level"),
               ("mag", "magic_level"), ("rng", "ranged_level")]
STAT_BONUSES = [("aatk", "attack_bonus"), ("astr", "strength_bonus"), ("amag", "magic_attack_bonus"),
                ("amdmg", "magic_damage_bonus"), ("arng", "range_attack_bonus"), ("arstr", "range_strength_bonus"),
                ("dstab", "stab_defence_bonus"), ("dslash", "slash_defence_bonus"),
                ("dcrush", "crush_defence_bonus"), ("dmag", "magic_defence_bonus"),
                ("dlight", "light_range_defence_bonus"), ("dstd", "standard_range_defence_bonus"),
                ("dheavy", "heavy_range_defence_bonus")]
IMMUNE = 100  # Module:Infobox Monster: a poison or venom resistance of 100 or more is immunity
# The JSON type of every "st" key; GuideData.Stats declares the same (int -> Integer or int, float -> Double).
STAT_TYPES = {**{k: int for k, _ in STAT_LEVELS + STAT_BONUSES},
              "mh": str, "spd": int, "sty": str, "ag": int, "agn": str, "po": int, "pon": str, "ipo": int,
              "ive": int, "vpo": int, "ica": int, "ith": int, "ew": str, "ewp": int, "slvl": int, "sxp": float,
              "sz": int, "xpb": float}
STAT_FLAGS = {"ag", "po", "ipo", "ive", "vpo", "ica", "ith"}  # 1, or left out when false
# Gathering methods: the Wiki's {{Skill info}} rows (recipe rows with source_template "skill info") whose first
# skill is one of these. Each skill's drops on the source page use the skill's name, lower case, as Drop type.
GATHER_SKILLS = ("Hunter", "Fishing", "Mining", "Woodcutting", "Thieving")
NO_TOOL = {"", "none", "n/a", "no", "nothing", "see container"}
LEADING_INT = re.compile(r"\s*(\d+)\b")
# Event pages, and The Node, which SUSPICIOUS doesn't name: taken to be Grid Master's hub (not checked against
# the Wiki's categories; its tree, oak and iron rock rows give 0 xp).
GATHER_OTHER_MODE = re.compile(r"event\)|\bThe Node\b", re.I)
# Names whose pages suggest content outside the main game; listed for review, not dropped.
SUSPICIOUS = re.compile(r"\((?:beta|Last Man Standing|Deadman Mode|Deadman|historical|Leagues?|Grid Master)\)|"
                        r"Deadman|League", re.I)


# --- Downloads ----------------------------------------------------------------------------------------------

def load_meta():
    return json.loads(META.read_text(encoding="utf-8")) if META.exists() else {}


def record_meta(name, requests, seconds):
    meta = load_meta()
    meta[name] = {"requests": requests, "seconds": round(seconds, 1),
                  "retrieved": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())}
    wiki_api.write_atomic(META, json.dumps(meta, indent=1, sort_keys=True))


def timed_cache(name, path, refresh, fetch):
    """`wiki_api.cached`, recording a download's request count and wall time in the cache metadata only once the
    download has replaced the cache: a rejected one leaves the previous retrieval time in place."""
    measured = []

    def run():
        before, start = wiki_api.REQUESTS, time.monotonic()
        data = fetch()
        measured.append((wiki_api.REQUESTS - before, time.monotonic() - start))
        return data
    data = wiki_api.cached(path, refresh, run, minimum=MINIMUM[name])
    if measured:
        record_meta(name, *measured[0])
    return data


def bucket(name, refresh):
    return timed_cache(name, CACHE / f"{name}.json", refresh,
                       lambda: wiki_api.bucket_all(name, DATASETS[name], TOOL, page=PAGE))


def query_page_list(data):
    found = data.get("query", {}).get("pages") if isinstance(data, dict) else None
    if not isinstance(found, list):
        raise wiki_api.WikiError(f"Query response has no page list: {json.dumps(data)[:300]}")
    return found


def fetch_wikitext(titles):
    """Main-slot wikitext of each title, 50 per request; a page that doesn't exist maps to None."""
    pages = {}
    titles = sorted(titles)
    for i in range(0, len(titles), 50):
        data = wiki_api.get_json({"action": "query", "prop": "revisions", "rvprop": "content", "rvslots": "main",
                                  "formatversion": 2, "titles": "|".join(titles[i:i + 50])}, TOOL)
        for page in query_page_list(data):
            revisions = page.get("revisions")
            pages[page["title"]] = revisions[0]["slots"]["main"]["content"] if revisions else None
        time.sleep(wiki_api.BATCH_PAUSE)
    for title in titles:
        pages.setdefault(title, None)
    return pages


def fetch_categories(titles):
    """Category names (without the namespace) of each title, 50 titles per request."""
    categories = {title: [] for title in titles}
    titles = sorted(titles)
    for i in range(0, len(titles), 50):
        extra = {}
        while True:
            data = wiki_api.get_json({"action": "query", "prop": "categories", "cllimit": "max",
                                      "formatversion": 2, "titles": "|".join(titles[i:i + 50]), **extra}, TOOL)
            for page in query_page_list(data):
                categories.setdefault(page["title"], []).extend(
                    c["title"].split(":", 1)[1] for c in page.get("categories", []))
            if "continue" not in data:
                break
            extra = data["continue"]
            time.sleep(wiki_api.BATCH_PAUSE)
        time.sleep(wiki_api.BATCH_PAUSE)
    return categories


def per_title(name, titles, refresh, fetch):
    """A {title: value} cache; offline runs fetch only titles the cache lacks and add them to it."""
    path = CACHE / f"{name}.json"
    data = timed_cache(name, path, refresh, lambda: fetch(titles))
    missing = sorted(set(titles) - set(data))
    if missing:
        before, start = wiki_api.REQUESTS, time.monotonic()
        data.update(fetch(missing))
        wiki_api.write_atomic(path, json.dumps(data))
        meta = load_meta().get(name, {"requests": 0, "seconds": 0})
        record_meta(name, meta["requests"] + wiki_api.REQUESTS - before,
                    meta["seconds"] + time.monotonic() - start)
    return data



# The panel's NPC icon (NpcIcons.WIDTH x HEIGHT): Wiki pictures are fetched as thumbnails that fit it.
NPC_IMAGE_BOX = (36, 32)
NPC_IMAGE_PAUSE = 0.25
INFOBOX_IMAGE = re.compile(r"\|\s*image1?\s*=\s*\[\[\s*File\s*:\s*([^|\]]+)", re.I)
PNG = b"\x89PNG\r\n\x1a\n"


def npc_image_files(raw):
    """The infobox picture of each NPC page whose infoboxes give no game id (so the client has no model to
    draw), by normalised page name."""
    has_ids = collections.defaultdict(bool)
    for row in raw["infobox_monster"]:
        has_ids[row["page_name"]] |= bool(parse_ids(row.get("id")))
    for row in raw["infobox_npc"]:
        has_ids[row["page_name"]] |= bool(parse_ids(row.get("npc_id")))
    texts = {**raw.get("pages-locline", {}), **raw.get("pages-npc", {})}
    files = {}
    for page, has in has_ids.items():
        found = None if has else INFOBOX_IMAGE.search(texts.get(page) or "")
        if found:
            files[norm_name(page)] = found.group(1).strip().replace("_", " ")
    return files


def fetch_npc_images(files):
    """Each Wiki file as a base64 PNG thumbnail fitted to NPC_IMAGE_BOX; None where the Wiki has no such file."""
    out = {}
    for i in range(0, len(files), 50):
        batch = files[i:i + 50]
        data = wiki_api.get_json({"action": "query", "prop": "imageinfo", "iiprop": "url",
                                  "iiurlwidth": NPC_IMAGE_BOX[0], "iiurlheight": NPC_IMAGE_BOX[1],
                                  "formatversion": 2, "titles": "|".join("File:" + f for f in batch)}, TOOL)
        renamed = {n["to"]: n["from"] for n in data.get("query", {}).get("normalized", [])}
        for page in query_page_list(data):
            title = renamed.get(page["title"], page["title"]).split(":", 1)[1]
            info = page.get("imageinfo") or [{}]
            url = info[0].get("thumburl")
            image = wiki_api.get_bytes(url, TOOL) if url else None
            out[title] = base64.b64encode(image).decode("ascii") if image and image.startswith(PNG) else None
            if url:
                time.sleep(NPC_IMAGE_PAUSE)
        time.sleep(wiki_api.BATCH_PAUSE)
    for title in files:
        out.setdefault(title, None)
    return out

def fetch_redirects(titles):
    """Where each title redirects ("Page" or "Page#Fragment"), or None when it is not a redirect. Titles that
    can't be page names are answered None without a request, so the cache never sees them as missing."""
    out = {title: None for title in titles}
    titles = sorted(t for t in titles if t and not set(t) & set("|[]{}<>#"))
    for i in range(0, len(titles), 50):
        batch = titles[i:i + 50]
        data = wiki_api.get_json({"action": "query", "redirects": 1, "formatversion": 2,
                                  "titles": "|".join(batch)}, TOOL)
        query_page_list(data)
        normalized = {n["from"]: n["to"] for n in data["query"].get("normalized", [])}
        redirects = {r["from"]: r["to"] + ("#" + r["tofragment"] if r.get("tofragment") else "")
                     for r in data["query"].get("redirects", [])}
        for title in batch:
            out[title] = redirects.get(normalized.get(title, title))
        time.sleep(wiki_api.BATCH_PAUSE)
    return out


def referenced_names(raw):
    """Every item name a stock row, currency, recipe or drop refers to, and every shop owner page."""
    items = [r.get("sold_item") for r in raw["storeline"]] + [r.get("store_currency") for r in raw["storeline"]]
    for row in raw["recipe"]:
        try:
            production = json.loads(row.get("production_json") or "{}")
        except ValueError:
            continue
        output = production.get("output")
        if isinstance(output, dict):
            items.append(output.get("name"))
        items += [m.get("name") for m in production.get("materials") or [] if isinstance(m, dict)]
        items += list(row.get("uses_tool") or [])
    items += [r.get("item_name") for r in raw["dropsline"]]
    owners = [link_target(r.get("owner")) for r in raw["infobox_shop"] if r.get("owner")]
    return [n for n in items if n and str(n).strip()], [split_name(o)[0] for o in owners if o]


def download(refresh, only=()):
    """Every dataset, from the cache unless `refresh`; the Bucket tables named in `only` are downloaded again."""
    raw = {}
    for name in DATASETS:
        raw[name] = bucket(name, refresh or name in only)
    # LocLine names live only in page wikitext; fetch it for the monster and NPC pages that have locline rows.
    npc_pages = {r["page_name"] for r in raw["infobox_monster"]} | {r["page_name"] for r in raw["infobox_npc"]}
    titles = sorted({r["page_name"] for r in raw["locline"]} & npc_pages)
    raw["pages-locline"] = per_title("pages-locline", titles, refresh, fetch_wikitext)
    # The other monster and NPC pages give their location in the infobox ({{Map}} in map=, and location=).
    rest = sorted(npc_pages - set(titles))
    raw["pages-npc"] = per_title("pages-npc", rest, refresh, fetch_wikitext)
    # NPCs without a game id have no model the client can draw; their Wiki picture is bundled instead.
    files = sorted(set(npc_image_files(raw).values()))
    raw["npc-images"] = per_title("npc-images", files, refresh, fetch_npc_images)
    # Seller categories flag other-mode, beta and discontinued shops.
    sellers = sorted({r["sold_by"] for r in raw["storeline"] if r.get("sold_by")})
    raw["categories-sellers"] = per_title("categories-sellers", sellers, refresh, fetch_categories)
    # Shops with more infobox versions than map rows (Construction supplies: 4 versions, 1 map row) carry the
    # other places only in their infobox wikitext.
    versions = collections.Counter(r["page_name"] for r in raw["infobox_shop"])
    mapped = collections.Counter(r["page_name"] for r in raw["map"] if not flag(r, "is_historic"))
    shop_titles = sorted(p for p in sellers if versions[p] > mapped[p])
    raw["pages-shops"] = per_title("pages-shops", shop_titles, refresh, fetch_wikitext)
    # Names that match no item page, version or display name may be redirects ("Herb tea mix (guam)").
    items = build_items(raw, Stats())
    names, owners = referenced_names(raw)
    unresolved = {split_name(n)[0] for n in names if items.find(n)[0] == "missing"}
    unresolved |= {o for o in owners if o not in {norm_name(p) for p in npc_pages}}
    raw["redirects"] = per_title("redirects", sorted(unresolved), refresh, fetch_redirects)
    return raw


# --- Text and value parsers (pure; covered by test_wiki_data.py) --------------------------------------------

UNIQ = re.compile("\x7f'\"`UNIQ--.*?-QINU`\"'\x7f", re.S)
COMMENT = re.compile(r"<!--.*?(?:-->|$)", re.S)
REF = re.compile(r"<ref[^>]*/>|<ref[^>]*>.*?</ref>", re.S | re.I)
# "[sic]" markers and the US half of the Wiki's floor-number spans.
NOPRINT = re.compile(r'<sup class="(?:noprint|floornumber-help)[^"]*"[^>]*>.*?</sup>', re.S)
FLOOR_US = re.compile(r'<span class="floornumber-us[^"]*"[^>]*>.*?</span>', re.S)
BR = re.compile(r"<br\s*/?>", re.I)
TAG = re.compile(r"</?[A-Za-z][^>]*>")
FILE_LINK = re.compile(r"\[\[(?:File|Image):(?:[^\[\]]|\[\[[^\]]*\]\])*\]\]", re.I)
LINK = re.compile(r"\[\[:?([^\[\]|]*)(?:\|([^\[\]]*))?\]\]")
TEMPLATE = re.compile(r"\{\{([^{}]*)\}\}")
SPACES = re.compile(r"[ \t\u00a0\u2009\u200a\u202f]+")


def ordinal(n):
    suffix = "th" if 10 <= n % 100 <= 20 else {1: "st", 2: "nd", 3: "rd"}.get(n % 10, "th")
    return f"{n}{suffix}"


def _template_text(match):
    """Plain text for the few inline templates seen in names and locations; any other template is removed."""
    parts = [p.strip() for p in match.group(1).split("|")]
    name = parts[0].lower()
    named = {k.strip().lower(): v.strip() for k, eq, v in (p.partition("=") for p in parts[1:]) if eq}
    positional = [p for p in parts[1:] if "=" not in p]
    if name == "floornumber":
        uk = number(named.get("uk") or (positional[0] if positional else None))
        if uk is None and number(named.get("us")) is not None:
            uk = number(named["us"]) - 1
        if not isinstance(uk, int):
            return ""
        return "ground floor" if uk == 0 else f"{ordinal(uk)} floor"
    if name in ("plink", "plinkp", "plinkt", "plural") and positional:
        return named.get("txt") or positional[0]
    if name == "scp" and len(positional) >= 2:
        return f"{positional[1]} {positional[0]}"
    if name in ("coins", "nowrap", "nobr") and positional:
        return positional[0]
    return ""


def plain(text):
    """Wikitext or rendered HTML to display text: links to their labels, tags and most templates removed."""
    if text is None:
        return ""
    if isinstance(text, list):
        text = ", ".join(str(t) for t in text)
    text = str(text)
    text = UNIQ.sub("", text)
    text = COMMENT.sub("", text)
    text = REF.sub("", text)
    text = NOPRINT.sub("", text)
    text = FLOOR_US.sub("", text)
    text = BR.sub("\n", text)
    text = TAG.sub("", text)
    text = FILE_LINK.sub("", text)
    text = LINK.sub(lambda m: m.group(2) if m.group(2) is not None else m.group(1), text)
    previous = None
    while previous != text:
        previous, text = text, TEMPLATE.sub(_template_text, text)
    text = text.replace("'''", "").replace("''", "")
    text = html.unescape(text)
    lines = [SPACES.sub(" ", line).strip() for line in text.split("\n")]
    return "\n".join(line for line in lines if line)


def link_target(text):
    """The page of the first [[link]] in wikitext, or the plain text when there is no link."""
    match = LINK.search(str(text or ""))
    return norm_name(match.group(1)) if match else norm_name(plain(text))


def norm_name(name):
    """A Wiki page name as stored: entities decoded, underscores as spaces, first letter upper case."""
    name = SPACES.sub(" ", html.unescape(str(name or "")).replace("_", " ")).strip()
    return name[:1].upper() + name[1:]


def split_name(name):
    """("Page", "Version") from "Page#Version"; the version is "" when there is none."""
    page, _, version = norm_name(name).partition("#")
    return page.strip(), version.strip()


def number(value):
    """int when integral, float otherwise, None when not a number. Accepts "1,000", "1.5" and ".46"."""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        result = float(value)
    else:
        text = str(value).replace(",", "").strip()
        if not re.fullmatch(r"[+-]?(?:\d+(?:\.\d*)?|\.\d+)", text):
            return None
        result = float(text)
    return int(result) if result.is_integer() else result


def flag(row, key):
    """Bucket BOOLEAN fields are present (as '') when true and absent when false."""
    return 1 if row.get(key, None) not in (None, False) else 0


def parse_ids(values):
    """Game ids from a Bucket id list; "hist1234", "beta25490", "removed" and "N/A" entries are not ids."""
    ids = []
    for value in values if isinstance(values, list) else [values] if values is not None else []:
        text = str(value).strip()
        if text.isdigit() and int(text) not in ids:
            ids.append(int(text))
    return ids


FRACTION = re.compile(r"\s*(\d[\d,]*(?:\.\d+)?|\.\d+)\s*/\s*(\d[\d,]*(?:\.\d+)?|\.\d+)\s*")


def parse_rarity(text):
    """A drop rate as a probability ("1/128" -> 0.0078125, "3/513", "1/2,773.33", "Always" -> 1.0), or -1.0 when
    the text is not one fraction ("Varies", "Common", "2 x 1/128")."""
    if str(text or "").strip().lower() == "always":
        return 1.0
    match = FRACTION.fullmatch(str(text or ""))
    if not match:
        return -1.0
    numerator, denominator = number(match.group(1)), number(match.group(2))
    if not numerator or not denominator:
        return -1.0
    probability = numerator / denominator
    return float(probability) if 0 < probability <= 1 else -1.0


def parse_stock(text):
    """Default stock: an int, INFINITE_STOCK for "∞", None when unknown ("N/A", "", "Unknown")."""
    text = plain(text)
    if text.startswith("∞"):
        return INFINITE_STOCK
    value = number(text)
    return value if isinstance(value, int) else None


def parse_coord(text):
    """(x, y, plane or None) from "x:3094,y:3849", "3094,3849", "x : 1,y : 2,plane : 1", "npcid:5,x:1,y:2" or
    "3094,3849,notes:..." ; None when there is no x/y pair."""
    fields, bare = {}, []
    for part in str(text).split(","):
        key, sep, value = part.partition(":")
        if sep:
            fields[key.strip().lower()] = value.strip()
        elif part.strip():
            bare.append(part.strip())
    x = number(fields.get("x", bare[0] if bare else None))
    y = number(fields.get("y", bare[1] if len(bare) > 1 else None))
    if not isinstance(x, int) or not isinstance(y, int):
        return None
    plane = number(fields.get("plane", bare[2] if len(bare) > 2 else None))
    return x, y, plane if isinstance(plane, int) else None


def templates(text, name_pattern):
    """(name, named, positional) for each template whose name matches name_pattern, in document order.

    The splitter tracks nesting, so "|" inside [[A|B]] or a nested {{...}} doesn't split a parameter.
    Named keys are lower case; values and positional parameters are stripped.
    """
    out = []
    start_re = re.compile(r"\{\{\s*(" + name_pattern + r")\s*(?=[|}])", re.I)
    position = 0
    while True:
        match = start_re.search(text, position)
        if not match:
            return out
        depth_t, depth_l, i, start, parts = 1, 0, match.end(), match.end(), []
        while i < len(text):
            pair = text[i:i + 2]
            if pair == "{{":
                depth_t += 1
                i += 2
            elif pair == "}}":
                depth_t -= 1
                if depth_t == 0:
                    parts.append(text[start:i])
                    i += 2
                    break
                i += 2
            elif pair == "[[":
                depth_l += 1
                i += 2
            elif pair == "]]":
                depth_l = max(0, depth_l - 1)
                i += 2
            else:
                if text[i] == "|" and depth_t == 1 and depth_l == 0:
                    parts.append(text[start:i])
                    start = i + 1
                i += 1
        named, positional = {}, []
        for part in parts[1:] if parts and not parts[0].strip() else parts:
            key, eq, value = part.partition("=")
            if eq and re.fullmatch(r"\s*[\w ]+\s*", key):
                named[key.strip().lower()] = value.strip()
            elif part.strip():
                positional.append(part.strip())
        out.append((match.group(1), named, positional))
        position = i


def loclines(text):
    """The {{LocLine}}, {{ObjectLocLine}} and {{NPCLocLine}} entries of a page, in document order."""
    out = []
    for _, named, positional in templates(COMMENT.sub("", text or ""), r"(?:Object|NPC)?LocLine"):
        points = [c for c in (parse_coord(p) for p in positional) if c]
        out.append({"location": named.get("location", ""), "mapid": number(named.get("mapid")),
                    "plane": number(named.get("plane")), "points": points,
                    "dropversion": named.get("dropversion", "")})
    return out


def yes(value):
    return 1 if str(value or "").strip().lower() in ("yes", "y", "true", "1") else 0


def stat_text(value):
    """Monster infobox text (one value or a repeated field) as one line: entries, <br> lines and plainlist
    bullets joined with ", "; "" when blank or "N/A"."""
    parts = []
    for entry in value if isinstance(value, list) else [value]:
        for line in plain(entry).split("\n"):
            line = line.lstrip("*").strip()
            if line and line.lower() != "n/a":
                parts.append(line)
    return ", ".join(parts)


def yes_note(value):
    """(1 if the text says yes, else 0; the text itself when it says more than a plain Yes or No, else "")."""
    text = stat_text(value)
    return (1 if text.lower().startswith("yes") else 0), ("" if text.lower() in ("", "yes", "no") else text)


def immune(value):
    """1 for "Immune" or a resistance of IMMUNE or more (poison_resistance and venom_resistance), else 0."""
    resistance = number(value)
    if resistance is not None:
        return 1 if resistance >= IMMUNE else 0
    return 1 if stat_text(value).lower().startswith("immune") else 0


def map_points(value):
    """(mapID, plane, points) from the {{Map}} templates in an infobox map= value; polygons and lines become
    their rounded centroid, since their vertices are outlines, not places to stand."""
    out = []
    for _, named, positional in templates(value or "", r"Map"):
        points = [c for c in (parse_coord(p) for p in positional) if c]
        x, y = number(named.get("x")), number(named.get("y"))
        if isinstance(x, int) and isinstance(y, int):
            points.append((x, y, None))
        if not points:
            continue
        plane = number(named.get("plane"))
        plane = plane if isinstance(plane, int) else (points[0][2] if points[0][2] is not None else 0)
        mapid = number(named.get("mapid"))
        mapid = mapid if isinstance(mapid, int) else 0  # Module:Map defaults mapID to 0
        if named.get("mtype", "").strip().lower() in ("polygon", "line") and len(points) > 1:
            points = [(round(sum(p[0] for p in points) / len(points)), round(sum(p[1] for p in points) / len(points)))]
        out.append((mapid, plane, [list(p[:2]) for p in dict.fromkeys(tuple(p[:2]) for p in points)]))
    return out


NO_LOCATION = {"", "n/a", "none", "no", "?", "unknown"}


def infobox_locations(text):
    """Locations from monster and NPC infoboxes: one per {{Map}} in map= or mapN=, named by location= or
    locationN=, with leagueRegion and members the same way. A location text without a map is a name-only entry."""
    out = []
    for _, named, _ in templates(COMMENT.sub("", text or ""), r"Infobox (?:NPC|Monster)"):
        def param(key, suffix):
            return named.get(key + suffix) or named.get(key, "")
        maps = sorted((m.group(1), v) for k, v in named.items() for m in [re.fullmatch(r"map(\d*)", k)] if m)
        found = False
        for suffix, value in maps:
            for mapid, plane, points in map_points(value):
                found = True
                location = {"name": plain(param("location", suffix)), "region": region_text(param("leagueregion",
                                                                                                   suffix)),
                            "map": mapid, "pl": plane, "pts": points, "m": yes(param("members", suffix))}
                out.append({k: v for k, v in location.items() if v != ""})
        if not found:
            names = sorted({(k[len("location"):], plain(v)) for k, v in named.items()
                            if re.fullmatch(r"location\d*", k) and plain(v).lower() not in NO_LOCATION})
            for suffix, name in names:
                location = {"name": name, "region": region_text(param("leagueregion", suffix)),
                            "m": yes(param("members", suffix))}
                out.append({k: v for k, v in location.items() if v != ""})
    unique = []
    for location in out:
        if location not in unique:
            unique.append(location)
    return unique


REGIONS = ("Asgarnia", "Desert", "Fremennik", "General", "Kandarin", "Karamja", "Kourend", "Misthalin",
           "Morytania", "Tirannwn", "Varlamore", "Wilderness")


def region_text(values):
    """The known League region names in the values, in first-seen order, joined with ", ".

    The Wiki combines regions with "," and "&" ("Asgarnia&Desert, Asgarnia&Fremennik") and has the odd
    malformed value; the plugin only needs which regions a place belongs to, so anything else is dropped.
    """
    if isinstance(values, str):
        values = [values]
    known = {r.lower(): r for r in REGIONS}
    out = []
    for value in values or []:
        for token in re.split(r"[,&()]", plain(value)):
            region = known.get(token.strip().lower())
            if region and region not in out:
                out.append(region)
    return ", ".join(out)


def most_common(values):
    counts = collections.Counter(v for v in values if v)
    return counts.most_common(1)[0][0] if counts else ""


def drop_notes(drop):
    """The contract's drop notes: drop type (left out when it is the default "combat"), then name and rarity
    notes, joined with "; "."""
    kind = plain(drop.get("Drop type"))
    parts = [kind if kind.lower() != "combat" else "", plain(drop.get("Name Notes")),
             plain(drop.get("Rarity Notes")).lstrip(";").strip()]
    return "; ".join(p for p in parts if p)


# --- Item name index ----------------------------------------------------------------------------------------

class Items:
    """Item records plus the name joins: live item, removed only (row dropped), or unknown (stub)."""

    def __init__(self, records, defaults, removed_names, redirects=None):
        self.records = records
        self.defaults = defaults
        self.redirects = redirects or {}
        self.by_sub = collections.defaultdict(list)
        self.by_page = collections.defaultdict(list)
        self.by_name = collections.defaultdict(list)
        self.lower_sub = collections.defaultdict(list)
        self.lower_page = collections.defaultdict(list)
        self.lower_name = collections.defaultdict(list)
        for index, record in enumerate(records):
            sub = record["p"] + ("#" + record["v"] if "v" in record else "")
            for table, lower, key in ((self.by_sub, self.lower_sub, sub), (self.by_page, self.lower_page, record["p"]),
                                      (self.by_name, self.lower_name, record["n"])):
                table[key].append(index)
                lower[key.lower()].append(index)
        live = {k.lower() for k in list(self.by_sub) + list(self.by_page) + list(self.by_name)}
        self.removed = {name.lower() for name in removed_names} - live
        self.stubs = {}  # name -> index
        self.how = collections.Counter()
        self.ambiguous = collections.Counter()

    def _pick(self, candidates, name):
        """One record among several: same display name, then one with game ids, then the default version, then
        the first. (A beta copy of a page shares the live item's display name but has no ids.)"""
        pool = candidates
        for narrow in (lambda i: self.records[i]["n"] == name, lambda i: "ids" in self.records[i],
                       lambda i: self.defaults[i]):
            if len(pool) == 1:
                return pool[0]
            pool = [i for i in pool if narrow(i)] or pool
        if len(pool) > 1:
            self.ambiguous[name] += 1
        return pool[0]

    def _lookup(self, full):
        page, version = split_name(full)
        steps = []
        if version:
            steps += [("page#version", self.by_sub, f"{page}#{version}"),
                      ("page#version, any case", self.lower_sub, f"{page}#{version}".lower())]
        steps += [("page", self.by_page, page), ("display name", self.by_name, full),
                  ("page, any case", self.lower_page, page.lower()), ("display name, any case", self.lower_name,
                                                                       full.lower())]
        for how, table, key in steps:
            candidates = table.get(key)
            if candidates:
                return how, self._pick(candidates, full)
        return None, None

    def find(self, name):
        """(kind, index): kind is "item" with a record index, or "removed" / "missing" with None.

        Order: exact page#version, page, display name, the same ignoring case, then the Wiki redirect of the page.
        """
        full = norm_name(name)
        page, _ = split_name(full)
        how, index = self._lookup(full)
        if how is None and self.redirects.get(page):
            how, index = self._lookup(self.redirects[page])
            how = how and "redirect, then " + how
        if how is not None:
            self.how[how] += 1
            return "item", index
        target = self.redirects.get(page) or ""
        if {full.lower(), page.lower(), target.lower(), split_name(target)[0].lower()} & self.removed:
            self.how["removed"] += 1
            return "removed", None
        self.how["missing"] += 1
        return "missing", None

    def ref(self, name):
        """An item index for name, creating a stub when no item infobox has it; None when it is removed only."""
        kind, index = self.find(name)
        if kind == "item":
            return index
        if kind == "removed":
            return None
        full = norm_name(name)
        if full not in self.stubs:
            page, version = split_name(full)
            record = {"n": full if not version else page, "p": page, "stub": 1}
            if version:
                record["v"] = version
            self.stubs[full] = len(self.records)
            self.records.append(record)
            self.defaults.append(False)
        return self.stubs[full]

    def has_ids(self, index):
        return "ids" in self.records[index]


# --- Build --------------------------------------------------------------------------------------------------

class Stats:
    def __init__(self):
        self.fetched = collections.Counter()
        self.kept = collections.Counter()
        self.dropped = collections.defaultdict(collections.Counter)
        self.joins = collections.defaultdict(lambda: [0, 0])
        self.review = collections.defaultdict(collections.Counter)
        self.counts = collections.Counter()

    def join(self, name, ok):
        self.joins[name][0] += 1 if ok else 0
        self.joins[name][1] += 1


def build_items(raw, stats):
    # Pages in name order; within a page the Bucket keeps the page's own infobox order (a stable sort keeps it).
    rows = sorted(raw["infobox_item"], key=lambda r: r["page_name"])
    stats.fetched["items"] = len(rows)
    bonuses = collections.defaultdict(list)
    for row in raw["infobox_bonuses"]:
        bonuses[row.get("page_name_sub") or row["page_name"]].append(row)
    stats.fetched["bonuses"] = len(raw["infobox_bonuses"])
    item_pages = collections.defaultdict(list)
    records, defaults, removed, used_bonus = [], [], set(), set()
    for row in rows:
        page = norm_name(row["page_name"])
        sub = row.get("page_name_sub") or page
        if row.get("removal_date"):
            stats.dropped["items"]["removed from the game (removal_date set)"] += 1
            removed.update({sub, page, plain(row.get("item_name")) or page})
            continue
        version = plain(row.get("version_anchor")) or split_name(sub)[1]
        record = {"n": plain(row.get("item_name")) or page, "p": page}
        if version:
            record["v"] = version
        ids = parse_ids(row.get("item_id"))
        if ids:
            record["ids"] = ids
        else:
            stats.review["items without a numeric game id"][record["n"]] += 1
        record["m"] = flag(row, "is_members_only")
        examine = plain(row.get("examine"))
        if examine:
            record["ex"] = examine
        for key, field in (("val", "value"), ("ha", "high_alchemy_value"), ("w", "weight")):
            value = number(row.get(field))
            if value is not None:
                record[key] = value
        record["t"] = flag(row, "tradeable")
        limit = number(row.get("buy_limit"))
        if limit is not None:
            record["bl"] = limit
        bonus = bonuses.get(sub)
        if bonus:
            used_bonus.add(sub)
            record["eq"] = equipment(bonus[0])
        if SUSPICIOUS.search(page):
            stats.review["item pages whose name suggests another game mode or beta (kept)"][page] += 1
        item_pages[page].append(len(records))
        records.append(record)
        defaults.append(bool(flag(row, "default_version")))
    # A bonus row stored once for a page whose item versions have no bonus row of their own applies to them all.
    for sub, rows_ in bonuses.items():
        if sub in used_bonus:
            continue
        page, version = split_name(sub)
        targets = [i for i in item_pages.get(page, []) if "eq" not in records[i]] if not version else []
        if targets:
            for i in targets:
                records[i]["eq"] = equipment(rows_[0])
            used_bonus.add(sub)
            stats.review["bonus rows applied to every version of their page"][sub] += len(targets)
        elif page in removed or sub in removed:
            stats.dropped["bonuses"]["item removed from the game"] += len(rows_)
        else:
            stats.dropped["bonuses"]["no item infobox with this page and version"] += len(rows_)
            stats.review["unmatched bonus rows"][sub] += 1
    stats.kept["bonuses"] = sum(len(bonuses[s]) for s in used_bonus)
    stats.kept["items"] = len(records)
    stats.counts["page#version pairs with several item infoboxes"] = sum(
        1 for n in collections.Counter(r.get("page_name_sub") for r in rows if not r.get("removal_date")).values()
        if n > 1)
    return Items(records, defaults, removed, raw.get("redirects"))


def equipment(row):
    eq = {"slot": row.get("equipment_slot") or ""}
    if not eq["slot"]:
        del eq["slot"]
    eq["ab"] = [number(row.get(f)) or 0 for f in ATTACK]
    eq["db"] = [number(row.get(f)) or 0 for f in DEFENCE]
    eq["str"] = number(row.get("strength_bonus")) or 0
    eq["rstr"] = number(row.get("ranged_strength_bonus")) or 0
    eq["mdmg"] = float(number(row.get("magic_damage_bonus")) or 0)
    eq["pray"] = number(row.get("prayer_bonus")) or 0
    speed = number(row.get("weapon_attack_speed"))
    if speed is not None:
        eq["spd"] = speed
    reach = plain(row.get("weapon_attack_range"))
    if reach:
        eq["rng"] = reach
    style = plain(row.get("combat_style"))
    if style:
        eq["style"] = style
    return eq


def monster_stats(row):
    """The "st" object of an infobox_monster row; {} when the row has no stats."""
    st = {}

    def put(key, value, kinds=(int,)):
        value = number(value)
        if isinstance(value, kinds):
            st[key] = value
    for key, field in STAT_LEVELS:
        put(key, row.get(field))
    max_hit = stat_text(row.get("max_hit"))
    if max_hit:
        st["mh"] = max_hit
    speed = number(row.get("attack_speed"))
    if isinstance(speed, int) and speed > 0:  # -1 and 0 are on monsters that don't attack (Pest Control portals)
        st["spd"] = speed
    style = stat_text(row.get("attack_style"))
    if style and style.lower() != "none":
        st["sty"] = style
    for key, field in (("ag", "is_aggressive"), ("po", "poisonous")):
        says_yes, note = yes_note(row.get(field))
        if says_yes:
            st[key] = 1
        if note:
            st[key + "n"] = note
    for key, field in (("ipo", "poison_resistance"), ("ive", "venom_resistance"), ("ica", "cannon_immune"),
                       ("ith", "thrall_immune")):
        if immune(row.get(field)):
            st[key] = 1
    if stat_text(row.get("venom_resistance")).lower() == "poisons":  # poisoned instead of envenomed
        st["vpo"] = 1
    for key, field in STAT_BONUSES:
        put(key, row.get(field))
    weakness = stat_text(row.get("elemental_weakness"))
    if weakness and weakness.lower() != "none":
        st["ew"] = weakness[:1].upper() + weakness[1:].lower()
        put("ewp", row.get("elemental_weakness_percent"))
    put("slvl", row.get("slayer_level"))
    put("sxp", row.get("slayer_experience"), (int, float))
    put("sz", row.get("size"))
    put("xpb", row.get("experience_bonus"), (int, float))
    return st


def build_npcs(raw, stats, drop_sources):
    pages = collections.defaultdict(list)
    for row in raw["infobox_monster"]:
        pages[norm_name(row["page_name"])].append(("monster", row))
    for row in raw["infobox_npc"]:
        pages[norm_name(row["page_name"])].append(("npc", row))
    stats.fetched["npcs"] = len(raw["infobox_monster"]) + len(raw["infobox_npc"])
    files, images = npc_image_files(raw), raw.get("npc-images", {})
    npcs, index = [], {}
    for page in sorted(pages):
        # Monster infoboxes first, each in the page's own order: the page's first default version is the main one.
        rows = pages[page]
        default = next((r for _, r in rows if flag(r, "default_version")), rows[0][1])
        name = plain(default.get("name") or default.get("npc_name")) or page
        record = {"n": name, "p": page, "k": "npc", "m": flag(default, "is_members_only")}
        examine = plain(default.get("examine")) or next((plain(r.get("examine")) for _, r in rows
                                                         if plain(r.get("examine"))), "")
        if examine:
            record["ex"] = examine
        versions, seen = [], {}
        for kind, row in rows:
            version = plain(row.get("version_anchor")) or split_name(row.get("page_name_sub") or page)[1]
            ids = parse_ids(row.get("id") if kind == "monster" else row.get("npc_id"))
            entry = {}
            if version:
                entry["v"] = version
            if ids:
                entry["ids"] = ids
            for key, field in (("cb", "combat_level"), ("hp", "hitpoints")):
                value = number(row.get(field))
                if isinstance(value, int):
                    entry[key] = value
            st = monster_stats(row) if kind == "monster" else {}
            if st:
                entry["st"] = st
            key = (version, tuple(ids))
            if key in seen:
                for k, v in entry.items():
                    seen[key].setdefault(k, v)
                stats.dropped["npcs"]["same version and ids as another infobox on the page (merged)"] += 1
                continue
            seen[key] = entry
            versions.append(entry)
        record["ver"] = versions
        image = images.get(files.get(page)) if not any("ids" in v for v in versions) else None
        if image:
            record["img"] = image
        index[page] = len(npcs)
        npcs.append(record)
    stats.kept["npcs"] = sum(len(n["ver"]) for n in npcs)
    stats.counts["NPC pictures bundled (no game id)"] = sum(1 for n in npcs if "img" in n)
    stats.counts["NPCs without a game id or picture"] = sum(1 for n in npcs if "img" not in n
                                                             and not any("ids" in v for v in n["ver"]))
    for page in sorted(set(drop_sources) - set(index)):
        index[page] = len(npcs)
        npcs.append({"n": page, "p": page, "k": "other"})
    return npcs, index


def build_locations(raw, stats, npcs, npc_index):
    """NPC locations: name from the page's LocLine wikitext, coordinates from the same template.

    The locline bucket truncates coordinates[] at 100 entries (Module:LocLine) and has no location name, so the
    wikitext is the source; bucket rows are matched by order and used for members, plane, map id and region.
    """
    rows = collections.defaultdict(list)
    for row in raw["locline"]:
        rows[norm_name(row["page_name"])].append(row)
    stats.fetched["locations"] = len(raw["locline"])
    pages = raw["pages-locline"]
    for page, bucket_rows in sorted(rows.items()):
        if page not in npc_index or npcs[npc_index[page]]["k"] != "npc":
            stats.dropped["locations"]["page is not a monster or NPC page (item spawns, scenery, ...)"] += \
                len(bucket_rows)
            continue
        entries = loclines(pages.get(page))
        if len(entries) != len(bucket_rows):
            stats.review["pages whose LocLine count differs from the bucket"][page] += 1
            entries = []
        locations = []
        for position, row in enumerate(bucket_rows):
            bucket_points = [c[:2] for c in (parse_coord(c) for c in row.get("coordinates") or []) if c]
            entry = entries[position] if entries else None
            if entry is not None:
                points = [p[:2] for p in entry["points"]]
                same = points[:len(bucket_points)] == bucket_points and (len(points) > 100 or points == bucket_points)
                stats.join("LocLine wikitext matches the bucket row (order and coordinates)", same)
                if len(points) > len(bucket_points):
                    stats.review["locations with more than the bucket's 100 coordinates"][page] += 1
            else:
                points = bucket_points
            unique = list(dict.fromkeys(tuple(p) for p in points))
            location = {}
            name = plain(entry["location"]) if entry else ""
            if name:
                location["name"] = name
            region = region_text(row.get("leagueregion"))
            if region:
                location["region"] = region
            mapid = number(row.get("mapid"))
            location["map"] = mapid if isinstance(mapid, int) else 0  # Module:Map defaults mapID to 0
            plane = number(row.get("plane"))
            location["pl"] = plane if isinstance(plane, int) else 0
            if unique:
                location["pts"] = [list(p) for p in unique]
                # Each LocLine coordinate is one spawn (the Wiki's Spawns column counts them). A bucket-only row
                # cut at 100 coordinates can't say how many more there are, so it gets no count.
                if entry is not None or len(bucket_points) < 100:
                    location["q"] = len(points)
            else:
                stats.review["locations without coordinates"][page] += 1
            location["m"] = flag(row, "members")
            # Module:LocLine stores the row under its dropversion, as DropsLine does, so the two versions match.
            version = split_name(row.get("page_name_sub") or page)[1]
            if version:
                location["dv"] = ",".join(part.strip() for part in version.split(",") if part.strip())
                stats.review["locations tied to a drop version (dv)"][page] += 1
            locations.append(location)
        npcs[npc_index[page]]["loc"] = locations
        stats.kept["locations"] += len(locations)
        stats.review["location sources"]["LocLine templates"] += len(locations)
    # Pages without a LocLine: the infobox's {{Map}} and location text (not in the locline bucket's counts).
    stats.counts["NPC pages read for infobox locations"] = len(raw.get("pages-npc", {}))
    stats.fetched["locations from infoboxes"] = len(raw.get("pages-npc", {}))
    for page, text in sorted(raw.get("pages-npc", {}).items()):
        page = norm_name(page)
        if page not in npc_index or npcs[npc_index[page]].get("loc") is not None:
            stats.dropped["locations from infoboxes"]["page already has LocLine locations"] += 1
            continue
        locations = infobox_locations(text)
        if not locations:
            stats.dropped["locations from infoboxes"]["page has no infobox map or location text"] += 1
            continue
        npcs[npc_index[page]]["loc"] = locations
        stats.kept["locations from infoboxes"] += len(locations)
        for location in locations:
            stats.review["location sources"]["infobox map" if "pts" in location else
                                              "infobox location text only (no coordinates)"] += 1


# LocLine also describes pickable crops, scenery and quest objects. Only join ordinary loose-item pages
# explicitly listed here. Exact titles keep variants (e.g. Rope (Olaf's Quest)) separate.
PICKUP_PAGES = {
    "Air rune", "Amulet mould", "Ashes", "Beer", "Beer glass", "Big bones", "Big fishing net", "Bird snare",
    "Blood rune", "Blue dragon scale", "Body rune", "Bones", "Bowl", "Bowl of water", "Box trap", "Bracelet mould",
    "Brass key", "Bread", "Bronze axe", "Bronze bar", "Bronze nails", "Bronze pickaxe", "Bucket", "Bucket of milk",
    "Bucket of sand", "Bucket of water", "Burnt bones", "Cake tin", "Chaos rune", "Cheese", "Chisel", "Chocolate bar",
    "Clay", "Coins", "Cooked meat", "Cosmic rune", "Death rune", "Earth rune", "Egg", "Empty sack", "Feather",
    "Fire rune", "Fishing bait", "Fishing rod", "Fly fishing rod", "Glassblowing pipe", "Gold bar", "Gold necklace",
    "Gold ore", "Gold ring", "Hammer", "Harpoon", "Holy mould", "Iron axe", "Iron bar", "Iron nails", "Iron pickaxe",
    "Iron spit", "Jug", "Jug of water", "Jug of wine", "Knife", "Leather boots", "Leather gloves", "Lobster pot",
    "Lockpick", "Logs", "Mind rune", "Mithril pickaxe", "Nature rune", "Necklace mould", "Needle", "Papyrus",
    "Pestle and mortar", "Pie dish", "Plank", "Pot", "Rake", "Red spiders' eggs", "Ring mould", "Rope", "Saw",
    "Shears", "Snape grass", "Soft clay", "Spade", "Steel bar", "Steel pickaxe", "Steel platebody", "Steel platelegs",
    "Swamp tar", "Thread", "Tiara mould", "Tinderbox", "Vial", "Vial of water", "Water rune", "White berries", "Wolf bones",
}
PICKUP_POINT = re.compile(r"(\d{1,5}),\s*(\d{1,5})(?:,qty:\s*\d+(?:-\d+)?)?(?:,respawn:\d+)?")
LANDMARK_RADIUS = 12


def valid_tile(point):
    return isinstance(point, list) and len(point) == 2 and all(type(c) is int and 0 < c < 16384 for c in point)


def pickup_points(coords):
    """Reject a truncated row, a bad tile or unexpected annotations rather than losing a condition or plane."""
    if not isinstance(coords, list) or not 0 < len(coords) < 100:
        return []
    points = []
    for coord in coords:
        match = PICKUP_POINT.fullmatch(coord) if isinstance(coord, str) else None
        if not match:
            return []
        point = [int(value) for value in match.groups()]
        if not valid_tile(point):
            return []
        if point not in points:
            points.append(point)
    return points


def pickup_name(landmarks, points, plane):
    """A nearby NPC landmark on this map and plane, only if all the pickup tiles are within 12 tiles of it."""
    x, y = points[0]
    nearby = []
    for a in range(x - LANDMARK_RADIUS, x + LANDMARK_RADIUS + 1):
        for b in range(y - LANDMARK_RADIUS, y + LANDMARK_RADIUS + 1):
            if (a, b) in landmarks:
                distance = max(max(abs(px - a), abs(py - b)) for px, py in points)
                if distance <= LANDMARK_RADIUS:
                    nearby.append((distance, landmarks[a, b]))
    return "Near " + min(nearby)[1] if nearby else f"{x}, {y} · Plane {plane}"


def build_pickups(raw, stats, records, npcs):
    """Join the cached item LocLine rows directly. The Bucket has no names or access conditions."""
    items = collections.defaultdict(list)
    for item in records:
        items[item["p"]].append(item)
    landmarks = collections.defaultdict(dict)
    npc_pages = {npc["p"] for npc in npcs}
    for npc in npcs:
        for loc in npc.get("loc", []):
            name = loc.get("name", "")
            if (not name[:1].isupper() or len(name) > 28 or "\n" in name or "," in name
                    or re.match(r"(?:Near|Around|Scattered|See) |[-\w ]+ of ", name)):
                continue
            for point in loc.get("pts", []):
                landmarks[loc["map"], loc["pl"]].setdefault(tuple(point), name)
    for row in raw["locline"]:
        page = norm_name(row["page_name"])
        if page not in items or page in npc_pages:
            continue
        stats.fetched["item pickups"] += 1
        item = items[page][0]
        region = region_text(row.get("leagueregion"))
        plane, mapid = row.get("plane"), row.get("mapid", 0)
        dropped = stats.dropped["item pickups"]
        if page not in PICKUP_PAGES:
            dropped["outside the loose-item list"] += 1
            continue
        if (len(items[page]) != 1 or len(item.get("ids", [])) != 1 or "v" in item or item["n"] != page
                or norm_name(row.get("page_name_sub") or page) != page):
            dropped["ambiguous item or version"] += 1
            continue
        if (not region or region == "General" or "," in region or type(plane) is not int or not 0 <= plane <= 3
                or type(mapid) is not int or not -1 <= mapid < 2**31):
            dropped["unknown region, map or plane"] += 1
            continue
        points = pickup_points(row.get("coordinates"))
        if not points:
            dropped["missing, truncated or unrecognised coordinates"] += 1
            continue
        name = pickup_name(landmarks[mapid, plane], points, plane)
        site = {"name": name, "region": region, "map": mapid, "pl": plane,
                "pts": points, "m": item["m"] or flag(row, "members")}
        if site in item.setdefault("loc", []):
            dropped["duplicate site"] += 1
            continue
        item["loc"].append(site)
        stats.kept["item pickups"] += 1


# --- Shop requirements --------------------------------------------------------------------------------------
# What a player needs before a shop sells them something, and which conditions give a cheaper price. The Wiki's
# Bucket tables don't have this, so it is hand-curated in tools/shop-rules.json, each shop with the Wiki page and
# quote it comes from. A rule names its requirements as strings:
#   quest:<ENUM>            a quest or miniquest finished (RuneLite's Quest constant)
#   skill:<SKILL>:<level>   a real skill level
#   diary:<REGION>:<TIER>   an achievement diary tier, its reward claimed
#   count:<n>:<a>,<b>,...   at least n of the listed requirements
#   any:<a>|<b>|...         any one of them
#   unknown:<why>           a real requirement the plugin can't check (minigame ranks, all music tracks)
# A rule's optional "currency" replaces the one the Wiki gives every row of the shop, for reward shops it lists in
# Coins (Mixology Rewards); a name that isn't an item is written as currency -1 with the name in notes.
RULES = TOOLS / "shop-rules.json"
DIARY_TIERS = ("EASY", "MEDIUM", "HARD", "ELITE")
# Each diary tier's reward varbit (RuneLite's gameval VarbitID *_REWARD, as Quest Helper reads them): 1 once claimed.
DIARY_VARBITS = {
    "ARDOUGNE": (4499, 4500, 4501, 4502), "DESERT": (4523, 4524, 4525, 4526), "FALADOR": (4503, 4504, 4505, 4506),
    "FREMENNIK": (4531, 4532, 4533, 4534), "KANDARIN": (4515, 4516, 4517, 4518), "KARAMJA": (3577, 3598, 3610, 4567),
    "KOUREND": (7929, 7930, 7931, 7932), "LUMBRIDGE": (4535, 4536, 4537, 4538), "MORYTANIA": (4527, 4528, 4529, 4530),
    "VARROCK": (4519, 4520, 4521, 4522), "WESTERN": (4511, 4512, 4513, 4514), "WILDERNESS": (4507, 4508, 4509, 4510),
}
SKILLS = {"ATTACK", "DEFENCE", "STRENGTH", "HITPOINTS", "RANGED", "PRAYER", "MAGIC", "COOKING", "WOODCUTTING",
          "FLETCHING", "FISHING", "FIREMAKING", "CRAFTING", "SMITHING", "MINING", "HERBLORE", "AGILITY", "THIEVING",
          "SLAYER", "FARMING", "RUNECRAFT", "HUNTER", "CONSTRUCTION", "SAILING"}


def load_rules(path=RULES):
    """The curated shop rules by seller page, or none when the file is missing."""
    return json.loads(path.read_text(encoding="utf-8")).get("shops", {}) if path.exists() else {}


# --- Curated item uses --------------------------------------------------------------------------------------
# What an item is for, in a few hand-written lines for the top of its page. The Wiki has no such field, so it is
# curated in tools/item-uses.json by item page (every version of the page shares it), each entry with the Wiki page
# it was checked against. A line is [lead, text]: a short label ("Alchemy") and one sentence in our own words.
USES = TOOLS / "item-uses.json"
USE_LEAD_MAX, USE_TEXT_MAX = 16, 140


def load_uses(path=USES):
    """The curated item uses by item page, or none when the file is missing."""
    return json.loads(path.read_text(encoding="utf-8")).get("items", {}) if path.exists() else {}


def apply_uses(records, uses, stats):
    """Writes each page's curated lines to its item records as `use`. A page no record has, or a malformed line, is
    a ValueError, so a renamed Wiki page can't lose its note without anyone noticing."""
    pages = collections.defaultdict(list)
    for record in records:
        pages[record["p"]].append(record)
    problems = [f"{page}: no item record has this page" for page in sorted(uses) if page not in pages]
    for page, entry in sorted(uses.items()):
        lines = entry.get("uses") or []
        if not lines:
            problems.append(f"{page}: no uses")
        for line in lines:
            if (not isinstance(line, list) or len(line) != 2 or not all(isinstance(s, str) and s.strip() for s in line)
                    or len(line[0]) > USE_LEAD_MAX or len(line[1]) > USE_TEXT_MAX):
                problems.append(f"{page}: bad line {line!r} (want [lead <= {USE_LEAD_MAX}, text <= {USE_TEXT_MAX}])")
        if not str(entry.get("wiki", "")).startswith("https://oldschool.runescape.wiki/w/"):
            problems.append(f"{page}: no wiki source")
    if problems:
        raise ValueError("tools/item-uses.json:\n  " + "\n  ".join(problems))
    for page, entry in uses.items():
        for record in pages[page]:
            record["use"] = [list(line) for line in entry["uses"]]
        stats.review["item pages with curated uses (tools/item-uses.json)"][page] += len(pages[page])
        if entry.get("unsure"):
            stats.review["curated item uses marked unsure"][page] += 1


class Requirements:
    """The snapshot's reqs table. Each requirement string is parsed once; composites refer to their parts by index."""

    def __init__(self):
        self.records, self.index = [], {}

    def _add(self, key, record):
        if key not in self.index:
            self.index[key] = len(self.records)
            self.records.append(record)
        return self.index[key]

    def ref(self, text):
        """The index of one requirement string; a malformed string is a ValueError."""
        text = text.strip()
        if text in self.index:
            return self.index[text]
        kind, _, rest = text.partition(":")
        if kind == "quest" and re.fullmatch(r"[A-Z0-9_]+", rest):
            return self._add(text, {"k": "quest", "q": rest})
        if kind == "skill":
            skill, _, level = rest.partition(":")
            if skill in SKILLS and level.isdigit() and 1 <= int(level) <= 99:
                return self._add(text, {"k": "skill", "s": skill, "l": int(level)})
        if kind == "diary":
            region, _, tier = rest.partition(":")
            if region in DIARY_VARBITS and tier in DIARY_TIERS:
                return self._add(text, {"k": "diary", "r": region, "t": tier,
                                        "vb": DIARY_VARBITS[region][DIARY_TIERS.index(tier)]})
        if kind == "count":
            n, _, parts = rest.partition(":")
            members = [self.ref(part) for part in parts.split(",") if part.strip()]
            if n.isdigit() and 0 < int(n) <= len(members):
                return self._add(text, {"k": "count", "n": int(n), "of": members})
        if kind == "any":
            members = [self.ref(part) for part in rest.split("|") if part.strip()]
            if members:
                return self._add(text, {"k": "any", "of": members})
        if kind == "unknown" and rest.strip():
            return self._add(text, {"k": "unknown", "why": rest.strip()})
        raise ValueError(f"malformed shop requirement {text!r}")

    def all_of(self, texts):
        """One index for a list of requirements that are all needed, or -1 for none."""
        texts = sorted({t.strip() for t in texts if t and t.strip()})
        if not texts:
            return -1
        if len(texts) == 1:
            return self.ref(texts[0])
        return self._add("all:" + "&".join(texts), {"k": "all", "of": [self.ref(t) for t in texts]})


def build_shops(raw, stats, items, npcs, npc_index, rules=None, reqs=None):
    stats.fetched["stock"] = len(raw["storeline"])
    categories = raw["categories-sellers"]
    infos = collections.defaultdict(list)
    for row in raw["infobox_shop"]:
        infos[norm_name(row["page_name"])].append(row)
    maps = collections.defaultdict(list)
    for row in raw["map"]:
        maps[norm_name(row["page_name"])].append(row)
    seller_rows = collections.Counter(norm_name(r["sold_by"]) for r in raw["storeline"])
    stats.fetched["shops"] = len(seller_rows)
    for seller, count in seller_rows.items():
        if seller not in infos and count > 5:
            stats.review["NPC sellers (no shop infobox) with more than 5 stock rows"][seller] = count
    kept = collections.defaultdict(list)  # seller -> rows
    buying = collections.defaultdict(list)  # seller -> rows the shop pays for, sold or not
    rules = {} if rules is None else rules
    for row in raw["storeline"]:
        seller = norm_name(row["sold_by"])
        info = json.loads(row.get("sold_item_json") or "{}")
        # A curated currency replaces the Wiki's, which says "Coins" for some reward shops (Mixology Rewards).
        wiki_currency = plain(row.get("store_currency"))
        currency = (rules.get(seller) or {}).get("currency") or wiki_currency
        if currency != wiki_currency:
            stats.review["rows whose currency tools/shop-rules.json replaces"][
                f"{seller}: {wiki_currency} -> {currency}"] += 1
        notes = plain(row.get("store_notes"))
        price = number(row.get("store_sell_price"))
        stats.review["currencies (all rows)"][currency] += 1
        stock = parse_stock(row.get("store_stock"))
        if currency.lower() in MODE_CURRENCIES:
            reason = "other game mode or event currency (League, Deadman, Speedrun, event points)"
        elif LEAGUE_NOTE.search(notes):
            reason = "note names a League"
        elif any(MODE_CATEGORY.search(c) for c in categories.get(seller, [])):
            reason = "seller is in an other-game-mode category (Deadman Mode)"
        elif seller in RECLAIM_SELLERS:
            reason = "reclaim-only seller (Diango)"
        else:
            reason = None
        item = None
        if reason is None:
            item = items.ref(row["sold_item"])
            if item is None:
                reason = "item removed from the game"
        # What the shop pays at its default stock: "N/A" when it doesn't buy the item, which is not the same as
        # 0. Rows it only buys, or doesn't stock, still count here.
        pay = number(row.get("store_buy_price"))
        if reason is None and isinstance(pay, int) and pay >= 0:
            buying[seller].append({"row": row, "info": info, "item": item, "pay": pay, "currency": currency,
                                   "notes": notes})
        if reason is None and (not isinstance(price, int) or price >= NOT_SOLD_PRICE):
            reason = "not sold: the Wiki's 10,000,000,000 sell price marks an item the shop only buys"
        elif reason is None and stock == 0:
            reason = "zero default stock"
        if reason:
            stats.dropped["stock"][reason] += 1
            continue
        if stock is None:
            stats.review["stock rows with unknown default stock (written as -2)"][plain(row.get("store_stock"))] += 1
        kept[seller].append({"row": row, "info": info, "item": item, "price": price, "currency": currency,
                             "notes": notes, "stock": stock if stock is not None else UNKNOWN_STOCK})

    shops, stock, buys = [], [], []
    currency_cache = {}
    reqs = Requirements() if reqs is None else reqs

    def currency_index(name):
        if name not in currency_cache:
            index = None
            for candidate in (name, name[:-1] if name.endswith("s") else None):
                if candidate:
                    kind, found = items.find(candidate)
                    if kind == "item":
                        index = found
                        break
            currency_cache[name] = index
            stats.join("distinct currencies -> item", index is not None)
        return currency_cache[name]

    for seller in sorted(set(kept) | set(buying)):
        # A shop that only buys is placed and labelled from the rows it buys.
        rows = kept.get(seller) or buying[seller]
        shop_infos = sorted(infos.get(seller, []), key=lambda r: r.get("page_name_sub") or "")
        first = shop_infos[0] if shop_infos else None
        record = {"n": plain(first.get("shop_name")) if first and plain(first.get("shop_name")) else seller,
                  "p": seller}
        owner = None
        if first is not None:
            owner_text = plain(first.get("owner"))
            if owner_text and owner_text.lower() not in ("none", "n/a"):
                target = split_name(link_target(first.get("owner")))[0]
                redirect = split_name(raw.get("redirects", {}).get(target) or "")[0]
                owner = npc_index.get(target, npc_index.get(redirect))
                stats.join("shop owner -> npc (shops with an infobox owner)", owner is not None)
                if owner is None:
                    stats.review["unjoined shop owners"][target] += 1
        else:
            owner = npc_index.get(seller)
            stats.join("NPC seller page -> npc", owner is not None)
        if owner is not None:
            record["owner"] = owner
        if first is not None:
            record["m"] = flag(first, "is_members_only")
        else:
            members = [m for r in rows for m in (r["info"].get("Members") if isinstance(r["info"].get("Members"), list)
                                                 else [r["info"].get("Members")])]
            record["m"] = 1 if "Yes" in members else 0
        # League region per place: a row of a multi-version shop lists its versions ("(1)", "(2)", ...) and one
        # region per version, in the same order; other rows have one region for the whole shop.
        regions, by_version = [], collections.defaultdict(list)
        for r in rows:
            value, versions = r["info"].get("LeagueRegion"), r["info"].get("Shop version")
            values = [region_text(v) for v in value] if isinstance(value, list) else [region_text(value)]
            regions += values
            if isinstance(versions, list) and len(versions) == len(values):
                for version, region in zip(versions, values):
                    by_version[str(version).strip()].append(region)
        shop_region = most_common(regions)

        def region_for(version, shop_region=shop_region, by_version=by_version):
            return most_common(by_version.get(version, [])) or shop_region
        if len(set(r for r in regions if r)) > 1:
            stats.review["shops whose rows name several League regions (region is set per place)"][seller] = \
                len(set(r for r in regions if r))
        record["places"] = places(seller, shop_infos, rows, maps.get(seller, []), npcs, owner, stats,
                                  raw.get("pages-shops", {}).get(seller), region_for)
        rule = rules.get(seller)
        if rule is None:
            stats.review["shops without a curated rule in tools/shop-rules.json (no requirement assumed)"][seller] += 1
            rule = {}
        record["req"] = [reqs.ref(text) for text in rule.get("req") or []]
        if any(c == GENERAL_STORES for c in categories.get(seller, [])):
            rate = general_rate(seller, buying.get(seller, []), items, stats)
            if rate:
                record["gen"] = rate
        shop_index = len(shops)
        shops.append(record)
        groups = collections.OrderedDict()
        for r in kept.get(seller, []):
            groups.setdefault(r["item"], []).append(r)
        for item, variants in groups.items():
            # The row without a note sets the price. With one, noted variants matter only when they change the
            # price; without one, every note is a condition (White Knight ranks, RFD subquests) and all are kept.
            unconditional = next((v for v in variants if not v["notes"]), None)
            primary = unconditional or variants[0]
            currency = currency_index(primary["currency"])
            notes = [primary["currency"]] if currency is None else []
            if currency is None:
                stats.review["currencies that are not items (stock currency -1, name in notes)"][
                    primary["currency"]] += 1
            if primary["notes"]:
                notes.append(primary["notes"])
            seen = {(primary["notes"], primary["price"], primary["currency"])}
            for other in variants:
                if other is primary:
                    continue
                key = (other["notes"], other["price"], other["currency"])
                if key in seen:
                    stats.dropped["stock"]["duplicate of another row (same note, price and currency; shop "
                                           "versions)"] += 1
                    continue
                seen.add(key)
                stats.dropped["stock"]["note variant folded into its shop's row (kept in notes)"] += 1
                priced = (other["price"], other["currency"]) != (primary["price"], primary["currency"])
                if priced:
                    text = f"{other['notes'] or 'also'}: {other['price']} {other['currency']}"
                elif unconditional is None:
                    text = other["notes"]
                else:
                    continue
                if text not in notes:
                    notes.append(text)
            delta = number(primary["row"].get("store_delta"))
            stock.append([shop_index, item, primary["price"], -1 if currency is None else currency,
                          primary["stock"], delta if delta is not None else 0, "; ".join(notes),
                          offers(seller, rule, item, variants, currency_index, reqs, items, stats)])
            stats.join("stock item -> item with ids", items.has_ids(item))
            stats.join("stock item -> item infobox (not a stub)", not items.records[item].get("stub"))
            if not items.has_ids(item):
                stats.review["unjoined stock items (stubs or no ids)"][items.records[item]["n"]] += 1
        bought = collections.OrderedDict()
        for r in buying.get(seller, []):
            bought.setdefault(r["item"], []).append(r)
        for item, variants in bought.items():
            # As for stock, the row without a note sets the price the shop pays.
            primary = next((v for v in variants if not v["notes"]), variants[0])
            currency = currency_index(primary["currency"])
            if currency is None:
                stats.dropped["buys"]["paid in a currency that isn't an item"] += 1
                continue
            noted = "note variant of another row (the row without a note sets the pay)"
            stats.dropped["buys"][noted] += len(variants) - 1
            delta = number(primary["row"].get("store_delta"))
            buys.append([shop_index, item, primary["pay"], currency, delta if delta is not None else 0])
    stats.kept["shops"] = len(shops)
    stats.kept["stock"] = len(stock)
    stats.kept["buys"] = len(buys)
    stats.counts["shops that only buy"] = len(set(buying) - set(kept))
    stats.dropped["shops"]["no stock or buy row left after the rules above"] = len(seller_rows) - len(shops)
    stats.counts["shop requirements"] = len(reqs.records)
    return shops, stock, buys


def general_rate(seller, rows, items, stats):
    """[rate, delta] for a general store, which buys any tradeable item: the share of an item's value it pays, per
    mille, and how far that falls per item it holds, per mille of value. The rate is read from what the Wiki says
    it pays for items worth at least 1,000 coins (a pay rounded down is then within 1 of value x rate), as its
    multiplier field is sometimes wrong; the multiplier is the fallback. None when neither is known."""
    seen, stated, deltas = collections.Counter(), collections.Counter(), collections.Counter()
    for r in rows:
        if r["currency"] != "Coins":
            continue
        value = items.records[r["item"]].get("val") or 0
        if value >= 1000:
            seen[math.ceil(1000 * r["pay"] / value - 1e-9)] += 1
        multiplier = number(r["info"].get("Store buy multiplier"))
        if isinstance(multiplier, int) and multiplier > 0:
            stated[multiplier] += 1
        delta = number(r["row"].get("store_delta"))
        if isinstance(delta, int) and delta > 0:
            deltas[delta] += 1

    def mode(counter):  # the most common, the lower on a tie
        return max(counter.items(), key=lambda kv: (kv[1], -kv[0]))[0] if counter else None
    rate = mode(seen) or mode(stated)
    if rate is None:
        stats.review["general stores with no pay rate (no gen)"][seller] += 1
        return None
    if stated and mode(stated) != rate:
        stats.review["general stores paying a different rate than their multiplier says (paid rate kept)"][
            f"{seller}: pays {rate}, multiplier {mode(stated)}"] += 1
    return [rate, mode(deltas) or 0]


def offers(seller, rule, item, variants, currency_index, reqs, items, stats):
    """A stock row's prices and what each needs: [[price, currency, req], ...], req -1 for none. The player pays
    the cheapest one they meet, and the shop doesn't sell it to them when they meet none. Empty when the row has one
    price that needs nothing beyond the shop. A note the rules don't name is an unknown requirement, so an
    unreviewed discount is never assumed."""
    item_req = (rule.get("items") or {}).get(items.records[item]["n"]) or []
    notes = rule.get("notes") or {}
    found, currencies = [], set()
    for row in variants:
        if row["notes"] and row["notes"] not in notes:
            stats.review["shop notes without a curated rule (an unknown requirement)"][
                f"{seller}: {row['notes']}"] += 1
            note_req = [f"unknown:{row['notes']} (not reviewed)"]
        else:
            note_req = (notes.get(row["notes"]) or []) if row["notes"] else []
        currency = currency_index(row["currency"])
        currencies.add(row["currency"] if currency is None else currency)
        offer = [row["price"], -1 if currency is None else currency, reqs.all_of(item_req + note_req)]
        if offer not in found:
            found.append(offer)
    if len(currencies) > 1 and any(o[1] == -1 for o in found):
        stats.review["stock rows priced in several currencies that aren't items (first kept)"][seller] += 1
        first = found[0][1]
        found = [o for o in found if o[1] == first]
    return [] if len(found) == 1 and found[0][2] == -1 else found


def no_region(version):
    return ""


def place_record(label, region, mapid=None, x=None, y=None, plane=None):
    """A shop place in the contract's key order, leaving out empty values."""
    place = {"label": label, "region": region, "map": mapid, "x": x, "y": y, "pl": plane}
    return {k: v for k, v in place.items() if v is not None and v != ""}


def infobox_places(text, region_for=no_region):
    """Shop places from {{Infobox Shop}} wikitext: one per {{Map}} in map= or mapN=, labelled by location(N)=.
    mapN belongs to shop version "(N)" (Construction supplies: version1 = Sawmill, shop_version (1))."""
    out = []
    for _, named, _ in templates(COMMENT.sub("", text or ""), r"Infobox Shop"):
        for key in sorted((k for k in named if re.fullmatch(r"map\d*", k)), key=lambda k: int(k[3:] or 0)):
            label = plain(named.get("location" + key[3:]) or named.get("location", ""))
            region = region_for(f"({key[3:]})" if key[3:] else "")
            for mapid, plane, points in map_points(named[key]):
                out.append(place_record(label, region, mapid, points[0][0], points[0][1], plane))
    return out


def places(seller, shop_infos, rows, map_rows, npcs, owner, stats, text=None, region_for=no_region):
    """One place per map row of the seller page (per shop version), labelled by the infobox location and given
    that version's League region. Shops whose infobox has more maps than the map bucket (Construction supplies)
    use the infobox wikitext instead."""
    labels = {(r.get("page_name_sub") or seller): plain(r.get("location")) for r in shop_infos}
    versions = {(r.get("page_name_sub") or seller): str(r.get("shop_version") or "").strip() for r in shop_infos}
    page_label = (plain(shop_infos[0].get("location")) if shop_infos else "") or         most_common(plain(r["info"].get("Location")) for r in rows)
    out = []
    for row in sorted(map_rows, key=lambda r: r.get("page_name_sub") or ""):
        if flag(row, "is_historic"):
            stats.review["historic map rows skipped"][seller] += 1
            continue
        try:
            options = json.loads(row.get("options") or "{}")
        except ValueError:
            options = {}
        sub = row.get("page_name_sub") or seller
        label = labels.get(sub) or split_name(sub)[1] or page_label
        region = region_for(versions.get(sub, ""))
        x, y = number(options.get("x")), number(options.get("y"))
        if isinstance(x, int) and isinstance(y, int):
            mapid, plane = number(options.get("mapID")), number(options.get("plane"))
            out.append(place_record(label, region, mapid if isinstance(mapid, int) else 0, x, y,
                                    plane if isinstance(plane, int) else 0))
        else:
            out.append(place_record(label, region))
    if text:
        from_text = infobox_places(text, region_for)
        if len(from_text) > len(out):
            stats.review["shops placed from their infobox {{Map}} wikitext (more places than the map bucket)"][
                seller] += len(from_text)
            out = from_text
    if not out and owner is not None and npcs[owner].get("loc"):
        for location in npcs[owner]["loc"]:
            if location.get("pts"):
                out.append(place_record(location.get("name", page_label), location.get("region") or region_for(""),
                                        location["map"], location["pts"][0][0], location["pts"][0][1],
                                        location["pl"]))
        if out:
            stats.review["shops placed from their NPC's locations (no map row)"][seller] += len(out)
    if not out and page_label:
        out.append(place_record(page_label, region_for("")))
    return out


def build_recipes(raw, stats, items):
    stats.fetched["recipes"] = len(raw["recipe"])
    recipes = []
    for row in raw["recipe"]:
        if row.get("source_template") != "recipe":
            stats.dropped["recipes"]["skill info row, not an item recipe"] += 1
            continue
        try:
            production = json.loads(row.get("production_json") or "{}")
        except ValueError:
            production = {}
        output = production.get("output")
        if not isinstance(output, dict) or not plain(output.get("name")):
            stats.dropped["recipes"]["no output item"] += 1
            continue
        names = [("output", output["name"])] + [("material", m.get("name")) for m in production.get("materials", [])
                                                 if isinstance(m, dict) and m.get("name")]
        tools = [t for t in (row.get("uses_tool") or []) if t and str(t).strip()]
        names += [("tool", t) for t in tools]
        if any(items.find(n)[0] == "removed" for _, n in names):
            stats.dropped["recipes"]["makes or uses an item removed from the game"] += 1
            continue
        refs = [(role, name, items.ref(name)) for role, name in names]
        for role, name, ref in refs:
            stats.join(f"recipe {role} -> item with ids", items.has_ids(ref))
            stats.join(f"recipe {role} -> item infobox (not a stub)", not items.records[ref].get("stub"))
            if not items.has_ids(ref):
                stats.review[f"unjoined recipe {role}s (stubs or no ids)"][items.records[ref]["n"]] += 1
        recipe = {"out": [refs[0][2], quantity(output.get("quantity"), stats, "output")]}
        materials = [m for m in production.get("materials", []) if isinstance(m, dict) and m.get("name")]
        if materials:
            recipe["mat"] = [[ref, quantity(m.get("quantity"), stats, "material")]
                             for (_, _, ref), m in zip(refs[1:1 + len(materials)], materials)]
        if tools:
            recipe["tools"] = [ref for _, _, ref in refs[1 + len(materials):]]
        facility = plain(production.get("facilities"))
        if facility and facility.lower() not in ("none", "n/a"):
            recipe["fac"] = facility
        skills = []
        for skill in production.get("skills") or []:
            level, xp = number(skill.get("level")), number(skill.get("experience"))
            if not isinstance(level, int):
                stats.review["recipe skill levels that are not a number (written as -1)"][str(skill.get("level"))] += 1
            if xp is None:
                stats.review["recipe xp that is not a number (written as -1)"][str(skill.get("experience"))] += 1
            boost = 1 if str(skill.get("boostable") or "").strip().lower() in ("yes", "1", "true") else 0
            skills.append([plain(skill.get("name")), level if isinstance(level, int) else -1,
                           float(xp) if xp is not None else -1.0, boost])
        if skills:
            recipe["sk"] = skills
        ticks = number(production.get("ticks"))
        if isinstance(ticks, int):
            recipe["ticks"] = ticks
        elif plain(production.get("ticks")) and plain(production.get("ticks")) != "None":
            stats.review["recipe ticks that are not a number (omitted)"][plain(production.get("ticks"))] += 1
        recipe["m"] = flag(row, "is_members_only")
        recipes.append(recipe)
    stats.kept["recipes"] = len(recipes)
    return recipes


def quantity(value, stats, role):
    parsed = number(value)
    if parsed is None:
        stats.review[f"recipe {role} quantities that are not a number (written as 1)"][str(value)] += 1
        return 1
    return parsed


def build_drops(raw, stats, items, npc_index, npcs):
    stats.fetched["drops"] = len(raw["dropsline"])
    drops = []
    for row in raw["dropsline"]:
        source = npc_index[norm_name(row["page_name"])]
        try:
            drop = json.loads(row.get("drop_json") or "{}")
        except ValueError:
            drop = {}
        item = items.ref(row.get("item_name") or drop.get("Dropped item") or "")
        if item is None:
            stats.dropped["drops"]["item removed from the game"] += 1
            continue
        low, high = number(drop.get("Quantity Low")), number(drop.get("Quantity High"))
        if not isinstance(low, int) or not isinstance(high, int):
            stats.review["drop quantities without a low/high range (written as 0, 0)"][
                plain(drop.get("Drop Quantity"))] += 1
            low = high = 0
        text = plain(drop.get("Rarity"))
        rarity = parse_rarity(text)
        if rarity < 0:
            stats.review["rarity texts that are not one fraction (rarity -1)"][text] += 1
        rolls = number(drop.get("Rolls"))
        rolls = rolls if rolls is not None else 1
        if not isinstance(rolls, int):
            stats.review["non-integer roll counts (kept as written)"][str(rolls)] += 1
        noted = "noted" in str(drop.get("Drop Quantity")).lower()
        flags = ((1 if flag(row, "rare_drop_table") else 0) | (2 if drop.get("Approx") in (True, "true", "yes") else 0)
                 | (4 if noted else 0))
        notes = drop_notes(drop)
        stats.review["drop types"][plain(drop.get("Drop type")) or "(none)"] += 1
        # The source's drop version is the row's subpage, as in LocLine, so drops[].version matches loc[].dv.
        version = split_name(row.get("page_name_sub") or row["page_name"])[1]
        if noted:
            stats.counts["drops with a noted quantity"] += 1
        if version:
            stats.counts["drops tied to a drop version"] += 1
        if plain(drop.get("Alt Rarity")):
            stats.review["drop facts the contract has no field for"]["alternative rarity"] += 1
        drops.append([source, item, low, high, text, rarity, rolls, flags, notes, version])
        stats.join("drop item -> item with ids", items.has_ids(item))
        stats.join("drop item -> item infobox (not a stub)", not items.records[item].get("stub"))
        if not items.has_ids(item):
            stats.review["unjoined drop items (stubs or no ids)"][items.records[item]["n"]] += 1
        has_ids = any("ids" in v for v in npcs[source].get("ver", []))
        stats.join("drop source -> npc with game ids", has_ids)
        if not has_ids:
            stats.review["drop sources without game ids (kind other, or an NPC page without ids)"][
                npcs[source]["p"]] += 1
    stats.kept["drops"] = len(drops)
    return drops


def gather_skills(production):
    """The contract's [skill, level, xp, boostable] rows, and the xp text when the first xp isn't one number."""
    rows, xp_text = [], ""
    for skill in production.get("skills") or []:
        if not isinstance(skill, dict) or not plain(skill.get("name")):
            continue
        level = LEADING_INT.match(plain(skill.get("level")))  # "80 (boostable)" is 80; "Varies" is -1
        xp = number(plain(skill.get("experience")))
        if not rows and xp is None and plain(skill.get("experience")).lower() not in ("", "n/a"):
            xp_text = " ".join(plain(skill.get("experience")).split())
        boost = 1 if str(skill.get("boostable") or "").strip().lower() in ("yes", "1", "true") else 0
        rows.append([plain(skill.get("name")), int(level.group(1)) if level else -1,
                     float(xp) if xp is not None else -1.0, boost])
    return rows, xp_text


def always_products(typed, anchor):
    """The items a source page's row yields: its Always drops of the skill, from the drop version its anchor names
    (Sq'irk tree#Winter) plus the unversioned ones; else the unversioned ones; else the only version's; else none,
    when several versions hold them (Fishing spot (river): Bream and Leechfin, each with its own level)."""
    always = [r for r in typed if r[5] == 1.0]
    versions = {r[9].lower() for r in always}
    if anchor and anchor.lower() in versions:
        keep = {"", anchor.lower()}
    elif "" in versions:
        keep = {""}
    else:
        keep = versions if len(versions) == 1 else set()
    return list(dict.fromkeys(r[1] for r in always if r[9].lower() in keep))


def build_gather(raw, stats, items, npcs, npc_index, drops):
    """Gathering methods from the Wiki's {{Skill info}} rows (see "Gathering methods" in the contract).

    A row on an item page (Raw lobster) yields that item at each `uses_facility` page (one gather row per source).
    A row on a source page (Crimson swift, Iron rocks, a fishing spot, a stall) yields the source's drops of the
    skill's drop type with rarity Always (see always_products). Rows that come out the same (Iron ore's row and Iron
    rocks' row) merge.
    Rows with no product, whose source also has no drops of that type (doors, obstacles, quest steps), are dropped.
    """
    skilled = collections.defaultdict(list)  # (npc, drop type) -> drop rows
    for row in drops:
        skilled[(row[0], row[8].partition("; ")[0].lower())].append(row)
    merged, order = {}, []
    for row in raw["recipe"]:
        if row.get("source_template") != "skill info":
            continue
        try:
            production = json.loads(row.get("production_json") or "{}")
        except ValueError:
            production = {}
        skills, xp_text = gather_skills(production)
        if not skills or skills[0][0] not in GATHER_SKILLS:
            continue
        skill = skills[0][0]
        stats.fetched["gather"] += 1
        stats.counts[f"gather rows fetched: {skill}"] += 1
        full = norm_name(row.get("page_name_sub") or row["page_name"])
        page, anchor = split_name(full)
        if SUSPICIOUS.search(page) or GATHER_OTHER_MODE.search(full):
            stats.dropped["gather"]["other game mode or event page"] += 1
            continue
        tool = " ".join(plain(production.get("tools")).split())
        base = {"sk": skills}
        if xp_text:
            base["xpt"] = xp_text
        if tool.lower() not in NO_TOOL:
            base["tool"] = tool
        materials = []
        for material in production.get("materials") or []:
            if not isinstance(material, dict) or not plain(material.get("name")):
                continue
            kind, ref = items.find(material["name"])
            if kind == "item":
                count = number(material.get("quantity"))
                materials.append([ref, count if count is not None else 1])
            else:
                stats.review["gather materials that are not an item (left out)"][plain(material["name"])] += 1
        members = flag(row, "is_members_only") or (1 if production.get("members") is True else 0)
        found = []  # (source npc index or None, source name or None, products, anchor)
        source = npc_index.get(page)
        typed = skilled[(source, skill.lower())] if source is not None else []
        # An NPC or monster page is the source even without drops of the skill (Imp, the Prifddinas elves).
        creature = source is not None and npcs[source]["k"] == "npc"
        kind, product = items.find(full) if not typed and not creature else (None, None)
        if typed or creature or source is not None and kind != "item":
            if not typed and not (creature and (skills[0][2] > 0 or xp_text)):
                stats.dropped["gather"]["source page has no drops of the skill and no xp (door, quest step)"] += 1
                stats.review["gather source pages without drops of the skill or xp (dropped)"][page] += 1
                continue
            found.append((source, None, always_products(typed, anchor), anchor))
        else:
            if kind != "item":
                stats.dropped["gather"][f"page is neither an npc record nor an item ({kind})"] += 1
                stats.review["gather pages that are neither an npc record nor an item (dropped)"][page] += 1
                continue
            record = items.records[product]
            if anchor and record.get("v", "").lower() == anchor.lower():
                anchor = ""  # the anchor names the product's own version (Granite#2kg)
            facilities = [norm_name(f) for f in row.get("uses_facility") or [] if f and str(f).strip()]
            for facility in dict.fromkeys(facilities) or [None]:
                if facility in npc_index:
                    found.append((npc_index[facility], None, [product], anchor))
                else:
                    found.append((None, facility, [product], anchor))
        for source, name, products, version in found:
            entry = dict(base)
            if materials:
                entry["mat"] = [list(m) for m in materials]  # own lists: sort_stubs remaps them in place
            if source is not None:
                entry["src"] = source
                versions = {r[9] for r in skilled[(source, skill.lower())] if r[1] in products}
                if len(versions) == 1 and next(iter(versions)):
                    entry["dv"] = next(iter(versions))
            elif name:
                entry["at"] = name
            m = members or (source is not None and npcs[source].get("m") == 1) or any(
                items.records[p].get("m") == 1 for p in products)
            key = json.dumps([entry.get("src"), entry.get("at"), skills, xp_text, entry.get("tool"), materials,
                              sorted(products)])
            if key in merged:
                old = merged[key]
                old["out"] = list(dict.fromkeys(old["out"] + products))
                old["m"] = old["m"] or m
                if old.get("v") != (version or None):
                    old.pop("v", None)
                if "dv" in old and entry.get("dv") != old["dv"]:
                    old.pop("dv")
                stats.dropped["gather"]["same method as another row (merged)"] += 1
                continue
            entry["out"] = products
            if version:
                entry["v"] = version
            entry["m"] = 1 if m else 0
            merged[key] = entry
            order.append(entry)
    # A row whose method a row with a source npc has, with the same or more products, adds nothing: an item page's row
    # with no source next to its creature's row (Raw guanic bat (0) and Guanic bat), or a source page's row with
    # fewer products next to an item page's row for the same source (Fishing spot (river) and Raw bream).
    def facts(entry):
        return json.dumps([entry["sk"], entry.get("xpt"), entry.get("tool"), entry.get("mat")])
    same = collections.defaultdict(list)
    for entry in order:
        same[facts(entry)].append(entry)
    gather = []
    for entry in order:
        if "at" not in entry and any(
                other is not entry and "src" in other and entry.get("src", other["src"]) == other["src"]
                and set(entry["out"]) <= set(other.get("out", ()))  # same source and products would have merged
                for other in same[facts(entry)]):
            stats.dropped["gather"]["covered by a row with the same source and method"] += 1
            continue
        if not entry["out"]:
            del entry["out"]
        if entry["m"]:
            entry["m"] = 1
        else:
            del entry["m"]
        gather.append(entry)

    def name(entry):
        return npcs[entry["src"]]["n"] if "src" in entry else entry.get("at", "")
    gather.sort(key=lambda e: (e["sk"][0][0], e["sk"][0][1], name(e).lower(),
                               [items.records[p]["n"].lower() for p in e.get("out", [])], e.get("tool", ""),
                               e.get("v", "")))
    for entry in gather:
        stats.counts[f"gather rows kept: {entry['sk'][0][0]}"] += 1
        for product in entry.get("out", []):
            stats.join("gather product -> item with ids", items.has_ids(product))
        stats.join("gather row -> source npc record", "src" in entry)
    stats.kept["gather"] = len(gather)
    return gather


def build(raw, generated, rules=None, uses=None):
    """The snapshot dict and the build statistics, from the raw downloads, the shop rules and the curated item uses
    (none by default)."""
    stats = Stats()
    items = build_items(raw, stats)
    drop_sources = {norm_name(r["page_name"]) for r in raw["dropsline"]}
    npcs, npc_index = build_npcs(raw, stats, drop_sources)
    build_locations(raw, stats, npcs, npc_index)
    reqs = Requirements()
    shops, stock, buys = build_shops(raw, stats, items, npcs, npc_index, rules or {}, reqs)
    recipes = build_recipes(raw, stats, items)
    drops = build_drops(raw, stats, items, npc_index, npcs)
    match_drop_versions(npcs, drops)
    gather = build_gather(raw, stats, items, npcs, npc_index, drops)
    # Buy rows keep the item and currency where stock rows do, so one pass remaps both.
    records = sort_stubs(items, stock + buys, recipes, drops, gather)
    records = drop_unused_interface_items(records, stock + buys, recipes, drops, gather, stats)
    build_pickups(raw, stats, records, npcs)
    apply_uses(records, uses or {}, stats)
    stats.join_how = items.how
    stats.ambiguous = items.ambiguous
    stats.review["item names with several equally good records (the first is used)"] = items.ambiguous
    for page in drop_sources:
        if SUSPICIOUS.search(page):
            stats.review["drop sources whose name suggests another game mode (kept)"][page] += 1
    snapshot = {"schema": SCHEMA, "generated": generated, "source": SOURCE, "items": records, "npcs": npcs,
                "shops": shops, "stock": stock, "buys": buys, "reqs": reqs.records, "recipes": recipes, "drops": drops,
                "gather": gather}
    return snapshot, stats


def match_drop_versions(npcs, drops):
    """Spell each part of a location's dv as the npc's drop version spells it.

    A LocLine dropversion may name several versions ("Regular, Free-to-play, Level 86"), so dv is a
    comma-separated list without spaces around the commas; parts that differ only in case from a drop version of
    the same npc ("Free-to-Play") take the drop's spelling.
    """
    versions = collections.defaultdict(dict)
    for row in drops:
        if row[9]:
            versions[row[0]].setdefault(row[9].lower(), row[9])
    for index, npc in enumerate(npcs):
        for location in npc.get("loc", []):
            if "dv" in location:
                location["dv"] = ",".join(versions[index].get(part.lower(), part)
                                          for part in location["dv"].split(","))


def sort_stubs(items, stock, recipes, drops, gather=()):
    """Stubs go after the infobox items, sorted by name, so indices don't depend on Bucket row order."""
    records = items.records
    first = len(records) - len(items.stubs)
    order = sorted(range(first, len(records)), key=lambda i: (records[i]["n"].lower(), records[i]["n"]))
    remap = list(range(first)) + [0] * len(items.stubs)
    for new, old in enumerate(order, start=first):
        remap[old] = new
    remap_items(remap, stock, recipes, drops, gather)
    return records[:first] + [records[i] for i in order]


def remap_items(remap, stock, recipes, drops, gather):
    """Rewrites every item index in the tables through `remap` (old index -> new index)."""
    for row in stock:
        row[1] = remap[row[1]]
        if row[3] >= 0:
            row[3] = remap[row[3]]
        for offer in row[7] if len(row) > 7 else ():
            if offer[1] >= 0:
                offer[1] = remap[offer[1]]
    for recipe in recipes:
        recipe["out"][0] = remap[recipe["out"][0]]
        for material in recipe.get("mat", []):
            material[0] = remap[material[0]]
        if "tools" in recipe:
            recipe["tools"] = [remap[t] for t in recipe["tools"]]
    for row in drops:
        row[1] = remap[row[1]]
    for entry in gather:
        if "out" in entry:
            entry["out"] = [remap[p] for p in entry["out"]]
        for material in entry.get("mat", []):
            material[0] = remap[material[0]]


def drop_unused_interface_items(records, stock, recipes, drops, gather, stats):
    """Leaves out `(interface item)` pages nothing refers to: pictures the game draws in its interfaces (the Hunter
    guide's kebbits, Lumbridge's shoes), which the Wiki records with an item infobox but no player can hold.
    Those a recipe makes or uses (Construction furniture) stay."""
    used = set()
    for row in stock:
        used.update(i for i in (row[1], row[3]) if i >= 0)
        used.update(offer[1] for offer in (row[7] if len(row) > 7 else ()) if offer[1] >= 0)
    for recipe in recipes:
        used.add(recipe["out"][0])
        used.update(m[0] for m in recipe.get("mat", []))
        used.update(recipe.get("tools", []))
    used.update(row[1] for row in drops)
    for entry in gather:
        used.update(entry.get("out", []))
        used.update(m[0] for m in entry.get("mat", []))
    keep = [i for i, r in enumerate(records) if i in used or "(interface item)" not in (r.get("p") or "")]
    dropped = len(records) - len(keep)
    stats.dropped["items"]["(interface item) page that no shop, recipe, drop or gathering row uses"] += dropped
    stats.kept["items"] -= dropped
    remap = [-1] * len(records)
    for new, old in enumerate(keep):
        remap[old] = new
    remap_items(remap, stock, recipes, drops, gather)
    return [records[i] for i in keep]


# --- Integrity ----------------------------------------------------------------------------------------------

def check(snapshot):
    """Problems with the snapshot's shape and references; an empty list means it meets the contract."""
    problems = []
    items, npcs, shops = snapshot["items"], snapshot["npcs"], snapshot["shops"]

    def empty_values(value, where):
        if value is None or value == "":
            problems.append(f"{where}: null or empty string")
        elif isinstance(value, dict):
            for k, v in value.items():
                if k != "req":
                    empty_values(v, f"{where}.{k}")
        elif isinstance(value, list):
            for i, v in enumerate(value):
                empty_values(v, f"{where}[{i}]")
    for key in ("schema", "generated", "source", "items", "npcs", "shops", "stock", "reqs", "recipes", "drops",
                "gather"):
        if key not in snapshot:
            problems.append(f"missing top-level key {key}")
    for i, item in enumerate(items):
        empty_values(item, f"items[{i}]")
        if not item.get("n") or not item.get("p"):
            problems.append(f"items[{i}] has no name or page")
        if item.get("stub") and "ids" in item:
            problems.append(f"items[{i}] is a stub with ids")
        if item.get("stub") not in (None, 1):
            problems.append(f"items[{i}].stub is not 1")
        if "eq" in item and (len(item["eq"]["ab"]) != 5 or len(item["eq"]["db"]) != 5):
            problems.append(f"items[{i}].eq bonus arrays are not length 5")
        if "use" in item and not all(isinstance(line, list) and len(line) == 2
                                     and all(isinstance(s, str) and s for s in line) for line in item["use"]):
            problems.append(f"items[{i}].use is not a list of [lead, text] strings")
        for j, site in enumerate(item.get("loc", [])):
            if (not isinstance(site, dict) or not isinstance(site.get("name"), str) or site.get("region") not in REGIONS
                    or type(site.get("pl")) is not int or site["pl"] not in range(4) or type(site.get("map")) is not int
                    or type(site.get("m")) is not int or site["m"] not in (0, 1) or not site.get("pts")
                    or not isinstance(site["pts"], list) or not all(map(valid_tile, site["pts"]))):
                problems.append(f"items[{i}].loc[{j}] has invalid pickup data")
    for i, npc in enumerate(npcs):
        empty_values(npc, f"npcs[{i}]")
        if npc.get("k") not in ("npc", "other"):
            problems.append(f"npcs[{i}].k is {npc.get('k')!r}")
        if "img" in npc and not base64.b64decode(npc["img"]).startswith(PNG):
            problems.append(f"npcs[{i}].img is not a base64 PNG")
        for j, version in enumerate(npc.get("ver", [])):
            for key, value in version.get("st", {}).items():
                kind = STAT_TYPES.get(key)
                kinds = (int, float) if kind is float else (kind,) if kind else ()
                if isinstance(value, bool) or not isinstance(value, kinds) or (key in STAT_FLAGS and value != 1):
                    problems.append(f"npcs[{i}].ver[{j}].st.{key} is {value!r}, not "
                                    f"{'1' if key in STAT_FLAGS else kind.__name__ if kind else 'a known key'}")
        for j, location in enumerate(npc.get("loc", [])):
            for point in location.get("pts", []):
                if len(point) != 2 or not all(isinstance(c, int) for c in point):
                    problems.append(f"npcs[{i}].loc[{j}] has a bad point {point}")
            if "q" in location and (isinstance(location["q"], bool) or not isinstance(location["q"], int)
                                    or location["q"] < len(location.get("pts", [])) or not location.get("pts")):
                problems.append(f"npcs[{i}].loc[{j}].q is {location['q']!r}, not a spawn count >= its points")
    for i, shop in enumerate(shops):
        empty_values(shop, f"shops[{i}]")
        if "region" in shop:
            problems.append(f"shops[{i}] has a shop-level region (it belongs on each place)")
        if not isinstance(shop.get("req"), list) or any(
                not 0 <= r < len(snapshot.get("reqs", [])) for r in shop["req"]):
            problems.append(f"shops[{i}].req is not a list of requirement indexes")
        if "owner" in shop and not 0 <= shop["owner"] < len(npcs):
            problems.append(f"shops[{i}].owner out of range")
        if "gen" in shop and (len(shop["gen"]) != 2 or not all(isinstance(v, int) and v >= 0 for v in shop["gen"])
                              or shop["gen"][0] == 0):
            problems.append(f"shops[{i}].gen is {shop['gen']!r}, not [rate, delta]")

    def item_ref(value, where):
        if not isinstance(value, int) or not 0 <= value < len(items):
            problems.append(f"{where}: item index {value!r} out of range")
    reqs = snapshot.get("reqs", [])
    for i, req in enumerate(reqs):
        kind = req.get("k")
        if kind not in ("quest", "skill", "diary", "count", "any", "all", "unknown"):
            problems.append(f"reqs[{i}] has kind {kind!r}")
        if any(not 0 <= part < i for part in req.get("of", [])):
            problems.append(f"reqs[{i}] refers to a requirement that isn't before it")
    for i, row in enumerate(snapshot["stock"]):
        if len(row) != 8:
            problems.append(f"stock[{i}] has {len(row)} fields")
            continue
        for offer in row[7]:
            if len(offer) != 3 or not isinstance(offer[0], int) or not -1 <= offer[2] < len(reqs):
                problems.append(f"stock[{i}] has a bad offer {offer!r}")
            elif offer[1] != -1:
                item_ref(offer[1], f"stock[{i}] offer currency")
        if not 0 <= row[0] < len(shops):
            problems.append(f"stock[{i}] shop index out of range")
        item_ref(row[1], f"stock[{i}]")
        if row[3] != -1:
            item_ref(row[3], f"stock[{i}] currency")
        if not isinstance(row[6], str):
            problems.append(f"stock[{i}] notes is not a string")
    for i, row in enumerate(snapshot.get("buys", [])):
        if len(row) != 5:
            problems.append(f"buys[{i}] has {len(row)} fields")
            continue
        if not 0 <= row[0] < len(shops):
            problems.append(f"buys[{i}] shop index out of range")
        item_ref(row[1], f"buys[{i}]")
        item_ref(row[3], f"buys[{i}] currency")
        if isinstance(row[2], bool) or not isinstance(row[2], int) or row[2] < 0:
            problems.append(f"buys[{i}] pay is {row[2]!r}, not a whole number of at least 0")
    for i, recipe in enumerate(snapshot["recipes"]):
        empty_values(recipe, f"recipes[{i}]")
        item_ref(recipe["out"][0], f"recipes[{i}].out")
        for material in recipe.get("mat", []):
            item_ref(material[0], f"recipes[{i}].mat")
        for tool in recipe.get("tools", []):
            item_ref(tool, f"recipes[{i}].tools")
        for skill in recipe.get("sk", []):
            if len(skill) != 4:
                problems.append(f"recipes[{i}].sk entry has {len(skill)} fields")
    for i, row in enumerate(snapshot["drops"]):
        if len(row) != 10:
            problems.append(f"drops[{i}] has {len(row)} fields")
            continue
        if not 0 <= row[0] < len(npcs):
            problems.append(f"drops[{i}] npc index out of range")
        item_ref(row[1], f"drops[{i}]")
        if not (row[5] == -1 or 0 < row[5] <= 1):
            problems.append(f"drops[{i}] rarity {row[5]} out of range")
        if row[4] == "Always" and row[5] != 1.0:
            problems.append(f"drops[{i}] says Always with rarity {row[5]}")
        if row[7] & ~7:
            problems.append(f"drops[{i}] flags {row[7]} use undefined bits")
        if not isinstance(row[8], str) or not isinstance(row[9], str):
            problems.append(f"drops[{i}] notes or version is not a string")
        elif row[8] == "combat" or row[8].startswith("combat; "):
            problems.append(f"drops[{i}] notes keep the default drop type")
    for i, entry in enumerate(snapshot.get("gather", [])):
        where = f"gather[{i}]"
        empty_values(entry, where)
        unknown = set(entry) - {"sk", "xpt", "tool", "mat", "src", "at", "out", "v", "dv", "m"}
        if unknown:
            problems.append(f"{where} has unknown keys {sorted(unknown)}")
        skills = entry.get("sk")
        if not isinstance(skills, list) or not skills:
            problems.append(f"{where}.sk is not a non-empty list")
            continue
        for skill in skills:
            if (len(skill) != 4 or not isinstance(skill[0], str) or not isinstance(skill[1], int)
                    or isinstance(skill[2], bool) or not isinstance(skill[2], float) or skill[3] not in (0, 1)):
                problems.append(f"{where}.sk entry {skill} is not [skill, level int, xp float, boostable 0/1]")
        if skills[0][0] not in GATHER_SKILLS:
            problems.append(f"{where} is a {skills[0][0]} row, not a gathering skill")
        if "xpt" in entry and skills[0][2] != -1.0:
            problems.append(f"{where} has xp text and a numeric xp")
        if "src" in entry and (isinstance(entry["src"], bool) or not isinstance(entry["src"], int)
                               or not 0 <= entry["src"] < len(npcs)):
            problems.append(f"{where}.src {entry['src']!r} is not an npc index")
        if "src" in entry and "at" in entry:
            problems.append(f"{where} has both src and at")
        if "dv" in entry and "src" not in entry:
            problems.append(f"{where} has a dv without a src")
        if "out" not in entry and "src" not in entry:
            problems.append(f"{where} has neither products nor a source npc")
        for product in entry.get("out", []):
            item_ref(product, f"{where}.out")
        if len(set(entry.get("out", []))) != len(entry.get("out", [])):
            problems.append(f"{where}.out repeats an item")
        for material in entry.get("mat", []):
            if len(material) != 2:
                problems.append(f"{where}.mat entry {material} is not [item, quantity]")
            else:
                item_ref(material[0], f"{where}.mat")
        if entry.get("m", 1) != 1:
            problems.append(f"{where}.m is {entry['m']!r}, not 1")
    return problems


# --- Output and report --------------------------------------------------------------------------------------

def dumps(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"))


def gz(text):
    return gzip.compress(text.encode("utf-8"), compresslevel=9, mtime=0)


def pct(ok, total):
    return f"{ok:,} / {total:,} ({100 * ok / total:.1f}%)" if total else "0 / 0"


def table(headers, rows):
    lines = ["| " + " | ".join(headers) + " |", "| " + " | ".join("---" for _ in headers) + " |"]
    lines += ["| " + " | ".join(str(c).replace("|", "\\|").replace("\n", " ") for c in row) + " |" for row in rows]
    return "\n".join(lines)


def top(counter, n=30):
    """The n largest counts, ties in name order so the report is the same on every run."""
    ranked = sorted(counter.items(), key=lambda kv: (-kv[1], str(kv[0])))[:n]
    return [(name if name != "" else "(empty)", f"{count:,}") for name, count in ranked]


def shown_path(path):
    """The path relative to the plugin folder when it is inside it, so the report names no local directories."""
    try:
        return pathlib.Path(path).resolve().relative_to(TOOLS.parent).as_posix()
    except ValueError:
        return pathlib.Path(path).name


def report(snapshot, stats, meta, build_seconds, out_path):
    text, whole = dumps(snapshot), None
    whole = gz(text)
    lines = ["# Field Guide data coverage report", "",
             f"Generated by `tools/wiki_data.py` from the cached Wiki downloads (data retrieved "
             f"{snapshot['generated']}). Draft snapshot: `{shown_path(out_path)}`. Schema {snapshot['schema']}.", ""]

    lines += ["## 1. Rows per dataset", ""]
    rows = []
    for name in ("items", "bonuses", "npcs", "locations", "locations from infoboxes", "item pickups", "shops",
                 "stock", "recipes", "drops", "gather"):
        dropped = stats.dropped.get(name, collections.Counter())
        reasons = "; ".join(f"{reason}: {count:,}" for reason, count in dropped.most_common() if count) or "none"
        rows.append((name, f"{stats.fetched[name]:,}", f"{stats.kept[name]:,}", reasons))
    lines += [table(["dataset", "fetched", "kept", "dropped by reason"], rows), ""]
    lines += ["Notes on the units: *items* fetched are `infobox_item` rows and kept are item records (stubs are "
              "counted in section 3); *npcs* fetched are `infobox_monster` + `infobox_npc` rows and kept are version "
              "entries (`ver`); *locations* are `locline` rows (LocLine templates); *locations from infoboxes* fetched "
              "are monster/NPC pages without a LocLine and kept are the locations their infoboxes give; "
              "*item pickups* are the subset of LocLine rows on item pages without a corresponding NPC; *shops* "
              "fetched are distinct `storeline` sellers; *stock* kept rows are the snapshot's one-row-per-shop-and-"
              "item rows.", ""]

    lines += ["## 2. Join rates", ""]
    order = ["stock item -> item with ids", "stock item -> item infobox (not a stub)",
             "recipe output -> item with ids", "recipe output -> item infobox (not a stub)",
             "recipe material -> item with ids", "recipe material -> item infobox (not a stub)",
             "recipe tool -> item with ids", "recipe tool -> item infobox (not a stub)",
             "drop item -> item with ids", "drop item -> item infobox (not a stub)", "drop source -> npc with game ids",
             "gather product -> item with ids", "gather row -> source npc record",
             "shop owner -> npc (shops with an infobox owner)", "NPC seller page -> npc", "distinct currencies -> item",
             "LocLine wikitext matches the bucket row (order and coordinates)"]
    joins = [(name, pct(*stats.joins[name])) for name in order if name in stats.joins]
    npcs = [n for n in snapshot["npcs"] if n["k"] == "npc"]
    locations = [loc for n in npcs for loc in n.get("loc", [])]
    places = [p for s in snapshot["shops"] for p in s["places"]]
    joins += [("npcs (k=npc) with >= 1 location", pct(sum(1 for n in npcs if n.get("loc")), len(npcs))),
              ("npcs (k=npc) with >= 1 location with coordinates",
               pct(sum(1 for n in npcs if any("pts" in loc for loc in n.get("loc", []))), len(npcs))),
              ("npcs (k=npc) with game ids", pct(sum(1 for n in npcs if any("ids" in v for v in n["ver"])),
                                                 len(npcs))),
              ("locations with a name", pct(sum(1 for loc in locations if loc.get("name")), len(locations))),
              ("locations with coordinates", pct(sum(1 for loc in locations if loc.get("pts")), len(locations))),
              ("shops with >= 1 place with coordinates",
               pct(sum(1 for s in snapshot["shops"] if any("x" in p for p in s["places"])), len(snapshot["shops"]))),
              ("shop places with coordinates", pct(sum(1 for p in places if "x" in p), len(places))),
              ("shop places with a League region", pct(sum(1 for p in places if "region" in p), len(places)))]
    drop_versions = collections.defaultdict(set)
    for row in snapshot["drops"]:
        if row[9]:
            drop_versions[row[0]].add(row[9])
    tied = [(i, part) for i, n in enumerate(snapshot["npcs"]) for loc in n.get("loc", []) if "dv" in loc
            for part in loc["dv"].split(",")]
    joins.append(("location `dv` versions (each comma-separated part) -> a drop `version` of the same npc",
                  pct(sum(1 for i, dv in tied if dv in drop_versions[i]), len(tied))))
    lines += [table(["join", "matched / total"], joins), ""]
    how = stats.join_how
    lines += ["How item names were resolved (every lookup, including repeats): " +
              ", ".join(f"{k}: {v:,}" for k, v in how.most_common()) + ". "
              f"Lookups with several equally good candidates (first taken): {sum(stats.ambiguous.values()):,} "
              f"over {len(stats.ambiguous):,} names.", ""]
    for title, values in (("shop places", [p["map"] for p in places if "map" in p]),
                          ("NPC locations", [loc["map"] for loc in locations if "map" in loc])):
        counts = collections.Counter(values)
        groups = collections.Counter("0" if v == 0 else str(v) if v < 0 else "1-9999" if v < 10000 else ">= 10000"
                                     for v in values)
        non_zero = [kv for kv in counts.most_common() if kv[0] != 0][:12]
        lines += [f"mapID distribution for {title} ({len(values):,} with coordinates): " +
                  ", ".join(f"{k}: {v:,}" for k, v in groups.most_common()) + ". Most common non-zero ids: " +
                  ", ".join(f"{k}: {v:,}" for k, v in non_zero) + ".", ""]

    lines += ["## 3. Sizes and counts", ""]
    rows = []
    for key in ("items", "npcs", "shops", "stock", "recipes", "drops"):
        section = dumps(snapshot[key])
        rows.append((key, f"{len(section.encode('utf-8')):,}", f"{len(gz(section)):,}"))
    rows.append(("whole file", f"{len(text.encode('utf-8')):,}", f"{len(whole):,}"))
    lines += [table(["section", "raw JSON bytes", "gzipped bytes (section alone)"], rows), ""]
    items = snapshot["items"]
    kinds = collections.Counter(n["k"] for n in snapshot["npcs"])
    counts = [("items (infobox)", sum(1 for i in items if not i.get("stub"))),
              ("items with ids", sum(1 for i in items if "ids" in i)),
              ("items with pickup sites", sum(1 for i in items if i.get("loc"))),
              ("pickup sites with a nearby landmark", sum(loc["name"].startswith("Near ") for i in items
                                                         for loc in i.get("loc", []))),
              ("items with equipment stats", sum(1 for i in items if "eq" in i)),
              ("stubs", sum(1 for i in items if i.get("stub"))),
              ("npcs, kind npc", kinds["npc"]), ("npcs, kind other", kinds["other"]),
              ("npc versions", sum(len(n.get("ver", [])) for n in snapshot["npcs"])),
              ("npcs with a bundled Wiki picture (no game id)", stats.counts["NPC pictures bundled (no game id)"]),
              ("npcs with neither a game id nor a picture", stats.counts["NPCs without a game id or picture"]),
              ("npc locations", len(locations)), ("location points", sum(len(l.get("pts", [])) for l in locations)),
              ("shops", len(snapshot["shops"])), ("shop places", len(places)),
              ("stock rows", len(snapshot["stock"])), ("recipes", len(snapshot["recipes"])),
              ("drops", len(snapshot["drops"]))]
    lines += [table(["record", "count"], [(k, f"{v:,}") for k, v in counts]), ""]

    lines += ["## 4. Review lists", "", "Top 30 of each, with counts."]
    preferred = ["rarity texts that are not one fraction (rarity -1)", "unjoined stock items (stubs or no ids)",
                 "unjoined recipe outputs (stubs or no ids)", "unjoined recipe materials (stubs or no ids)",
                 "unjoined recipe tools (stubs or no ids)", "unjoined drop items (stubs or no ids)",
                 "drop sources without game ids (kind other, or an NPC page without ids)", "unjoined shop owners",
                 "NPC sellers (no shop infobox) with more than 5 stock rows", "currencies (all rows)",
                 "currencies that are not items (stock currency -1, name in notes)", "drop types"]
    for name in preferred + sorted(k for k in stats.review if k not in preferred):
        counter = stats.review.get(name)
        if not counter:
            continue
        total = sum(counter.values())
        lines += ["", f"### {name[:1].upper() + name[1:]} ({len(counter):,} distinct, {total:,} total)", "",
                  table(["value", "count"], top(counter))]
    lines += [""]

    total_requests = sum(v.get("requests", 0) for v in meta.values())
    download_seconds = sum(v.get("seconds", 0) for k, v in meta.items() if k != "probes")
    lines += ["## 5. Requests, time, go/no-go", "",
              table(["download", "requests", "seconds"],
                    [(k, v.get("requests", 0), v.get("seconds", "")) for k, v in sorted(meta.items())] +
                    [("total", total_requests, round(download_seconds, 1))]), "",
              f"This run sent {wiki_api.REQUESTS} requests and took {build_seconds:.1f} s to build the snapshot and "
              f"report.", ""]
    lines += verdict(stats, len(whole), snapshot)
    lines += ["", *notes(snapshot, stats)]
    return "\n".join(lines) + "\n"


def verdict(stats, gz_bytes, snapshot):
    """Go/no-go lines: size against the 5 MB flag, and icon coverage of the references the pages show."""
    size_mb = gz_bytes / 1_000_000
    size_ok = size_mb <= 5
    lines = [f"- **Size: {'go' if size_ok else 'flag'}.** The gzipped snapshot is {gz_bytes:,} bytes "
             f"({size_mb:.2f} MB), {'under' if size_ok else 'OVER'} the 5 MB flag."]
    icon_joins = ["stock item -> item with ids", "drop item -> item with ids", "recipe output -> item with ids",
                  "recipe material -> item with ids", "recipe tool -> item with ids"]
    rates = {name: stats.joins[name][0] / stats.joins[name][1] for name in icon_joins if stats.joins[name][1]}
    low = []
    for name, rate in rates.items():
        if rate < 0.9:
            role = name.split(" ->")[0]
            total, real = stats.joins[name][1], stats.joins[role + " -> item infobox (not a stub)"][0]
            low.append(f"{role} {100 * rate:.1f}%: {total - real:,} are stubs (no item infobox: built furniture, "
                       f"ship parts and other non-items, which have no icon to show) and "
                       f"{real - stats.joins[name][0]:,} are infobox items without game ids "
                       f"({interface_items(snapshot):,} of them Construction `(interface item)` pages)")
    lines.append("- **Links: go.** Every reference is an index into `items` or `npcs`; a name without an infobox "
                 "is a stub, so every row is clickable by construction.")
    lines.append(f"- **Icons: {'go' if not low else 'go, with one gap to review'}.** Item references with game ids (so "
                 "`ItemManager` can draw an icon): " + ", ".join(f"{n.split(' ->')[0]} {100 * r:.1f}%"
                                                                 for n, r in rates.items()) +
                 (". Below 90%: " + ", ".join(low) + "." if low else ". All at or above 90%."))
    locations = [loc for n in snapshot["npcs"] for loc in n.get("loc", []) if "map" in loc]
    places = [p for s in snapshot["shops"] for p in s["places"] if "map" in p]

    def off_zero(rows):
        minus = sum(1 for r in rows if r["map"] == -1)
        other = sum(1 for r in rows if r["map"] not in (0, -1))
        return f"{100 * (minus + other) / max(1, len(rows)):.0f}% ({minus:,} on -1, {other:,} on other ids)"
    lines.append(f"- **Routing: the main risk.** Off mapID 0: NPC locations {off_zero(locations)}, shop places "
                 f"{off_zero(places)}. If -1 turns out to be real game coordinates (likely, see section 6) most NPC "
                 "locations route; the other ids need a translation table.")
    source = stats.joins["drop source -> npc with game ids"]
    if source[1]:
        lines.append(f"- **NPC icons for drop sources:** {100 * source[0] / source[1]:.1f}% of drop rows come from a "
                     "source with game ids; the rest are `other` sources (chests, caskets, minigames) or NPC pages "
                     "without ids, which show without an icon.")
    return lines


def interface_items(snapshot):
    items = snapshot["items"]
    return sum(1 for r in snapshot["recipes"] if "ids" not in items[r["out"][0]] and not items[r["out"][0]].get("stub")
               and "(interface item)" in items[r["out"][0]]["p"])


def notes(snapshot, stats):
    """Section 6: the generator's judgment calls and the contract changes it proposes, with measured counts."""
    stock, drops = snapshot["stock"], snapshot["drops"]
    locations = [loc for n in snapshot["npcs"] for loc in n.get("loc", [])]
    places = [p for s in snapshot["shops"] for p in s["places"]]
    facts = stats.review["drop facts the contract has no field for"]
    always = sum(1 for row in drops if row[4] == "Always")
    unversioned = sum(1 for n in snapshot["npcs"] for v in n.get("ver", []) if "v" not in v)
    minus_one = (sum(1 for loc in locations if loc.get("map") == -1), sum(1 for p in places if p.get("map") == -1))
    regions = len(stats.review["shops whose rows name several League regions (region is set per place)"])
    lines = ["## 6. Judgment calls and contract changes", "", "### Judgment calls", "",
             "- **NPC LocLine coordinates come from page wikitext.** Module:LocLine truncates "
             "`coordinates[]` to 100 entries (5 locations here have more) and the bucket has no location name. "
             "Each page's LocLine/ObjectLocLine/NPCLocLine templates are matched to its bucket rows by order "
             f"(coordinates agree on {pct(*stats.joins['LocLine wikitext matches the bucket row (order and coordinates)'])}"
             "); members, plane, mapID and region come from the bucket row.",
             "- **Item pickups** use the cached LocLine bucket for selected loose-item pages with one unambiguous "
             "item and region. A nearby NPC landmark names a site only within 12 tiles of every point on the same "
             "map and plane. Other sites show coordinates. Access and current availability are unknown.",
             "- **NPC pages without a LocLine** get locations from their infobox: each `{{Map}}` in `map`/`mapN` "
             "(polygons and lines become their rounded centroid) named by `location`/`locationN`, or a name-only "
             "entry (no `map`, `pl`, `pts`) when the infobox has a location text but no map. This needed the "
             f"wikitext of {stats.counts['NPC pages read for infobox locations']:,} pages (`pages-npc` in section 5).",
             "- **mapID:** an omitted mapID is written as 0, Module:Map's default. "
             f"-1 is common ({minus_one[0]:,} NPC locations, {minus_one[1]:,} shop places) and is used for both "
             "surface and underground (y > 5000) points, so it looks like real game coordinates; -2 is the Sailing "
             "map (Module:Map). Whether the plugin routes -1 like 0 needs an in-client check.",
             f"- **`ver` entries without a version omit `v`** ({unversioned:,} entries): the contract example shows "
             "`\"v\": \"\"`, but its rule is to leave out empty strings.",
             "- **Items:** one record per `infobox_item` row; a page#version with several infoboxes (imbued "
             f"variants, {stats.counts['page#version pairs with several item infoboxes']:,} cases) gives several "
             "records. Ids that aren't numbers (`hist…`, `beta…`, `N/A`) are ignored, so "
             f"{sum(stats.review['items without a numeric game id'].values()):,} infobox items have no `ids` but are "
             "not stubs. `eq.slot` keeps the Wiki value "
             "(`2h` included); `ab`/`db` are stab, slash, crush, magic, ranged. A bonus row stored without a version "
             "applies to every version of its page.",
             "- **Name joins:** exact page#version, page, display name, the same ignoring case, then the page's Wiki "
             "redirect (`redirects` in section 5; this resolved names like `Herb tea mix (guam)` -> "
             "`Herb tea mix#Guam`). Among "
             "several records: same display name, then has ids (a beta copy shares the live item's name), then the "
             "default version, then the first. Names matching only removed items drop their row; anything else "
             "becomes a stub, sorted by name after the infobox items.",
             "- **Shops:** price is `store_sell_price`; Nigel (Deadman Mode category, 3 blood money rows) is dropped "
             "on top of the 94 League/Deadman/Speedrun/event rows; rows priced 10,000,000,000 are buy-only and "
             "dropped. Note variants (one row per shop and item): when a row has no note it sets the price and stock, "
             "and noted variants are kept in notes only if they change the price (`(Karamja gloves): 300 Trading "
             "sticks`). When every row has a note (White Knight ranks, RFD subquests), the first row sets the "
             "price and stock and every distinct note is kept, priced ones with their price. Exact duplicates "
             "(shop versions) are merged. A currency that isn't an item writes -1 and puts the currency name as "
             "the first `; `-separated part of notes.",
             "- **Shop places:** the seller's `map` rows (one per shop version, labelled by that version's infobox "
             "location); the infobox wikitext when it has more maps than the bucket (Construction supplies: 4); "
             "else the owner NPC's locations; else a label-only place.",
             f"- **Recipes:** `skill info` rows ({stats.dropped['recipes']['skill info row, not an item recipe']:,}, "
             "agility courses and similar, no output) are dropped. Tools "
             "come from `uses_tool`. Non-numeric xp or level is written as -1; fractional quantities are kept.",
             "- **Drops:** quantities without a low/high are written as 0, 0; non-integer rolls (1.33) are kept.",
             "- **Gather:** `skill info` rows of " + ", ".join(GATHER_SKILLS) + " (*gather* fetched; kept per skill: " +
             ", ".join(f"{k.split(': ')[1]} {v:,}" for k, v in sorted(stats.counts.items())
                       if k.startswith("gather rows kept")) + "). An item page's row yields that item at each "
             "`uses_facility` page; a source page's row yields the source's `Always` drops of the skill's drop type.",
             "- **`generated`** is the newest cache retrieval time, so rebuilding from the same cache gives the same "
             "file.", "", "### Contract changes adopted 2026-11-24", "",
             f"1. **stock:** `-1` = infinite (`∞`, {sum(1 for r in stock if r[4] == -1):,} rows), `-2` = unknown "
             f"(`N/A`, `Unknown`; {sum(1 for r in stock if r[4] == -2):,} rows).",
             f"2. **drops: 10th field `version`**, the source's drop version (the row's subpage, e.g. `Post-quest` for "
             f"`Vorkath#Post-quest`), \"\" for the whole page: {stats.counts['drops tied to a drop version']:,} rows "
             f"({100 * stats.counts['drops tied to a drop version'] / max(1, len(drops)):.1f}%). Locations take `dv` "
             "from the locline row's subpage, which Module:LocLine sets from `dropversion` the same way DropsLine "
             f"does: {sum(1 for loc in locations if 'dv' in loc):,} locations. A dropversion can name several "
             f"versions, so `dv` is a comma-separated list ({sum(1 for loc in locations if ',' in loc.get('dv', '')):,} "
             "locations); parts that differ only in case take the drop's spelling.",
             f"3. **drops: flag 4 = noted** ({stats.counts['drops with a noted quantity']:,} rows whose quantity text "
             "says `(noted)`).",
             f"4. **drops: `Always` -> rarity 1.0** ({always:,} rows); `rarityText` still says Always.",
             "5. **drops: notes leave out the default drop type `combat`.**",
             f"6. **shops: `region` is on each place, not the shop.** A multi-version shop's rows list one region per "
             f"version (`(1)`, `(2)`, ...), so each place gets its version's region; {regions:,} shops span several "
             "regions (Trader Stan's 21 ports). Places without a version use the shop's most common region.", "",
             "### Not kept, for later", "",
             f"- Alternative rarities ({facts['alternative rarity']:,} rows, e.g. on-task rates) and recipe "
             "subtitles such as `Blast Furnace`."]
    return lines


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--refresh", action="store_true", help="download every dataset again")
    parser.add_argument("--refresh-table", action="append", default=[], choices=sorted(DATASETS), metavar="TABLE",
                        help="download this Bucket table again (repeatable); the rest comes from the cache")
    parser.add_argument("--out", type=pathlib.Path, default=OUT, help="snapshot path (.json.gz)")
    args = parser.parse_args()
    raw = download(args.refresh, args.refresh_table)
    start = time.monotonic()
    meta = load_meta()
    # Pictures are dated in THIRD_PARTY_NOTICES.md; `generated` stays the date of the game data.
    generated = max((v["retrieved"] for k, v in meta.items() if "retrieved" in v and k != "npc-images"), default="")
    snapshot, stats = build(raw, generated, load_rules(), load_uses())
    problems = check(snapshot)
    if problems:
        raise SystemExit("Snapshot failed its integrity check:\n  " + "\n  ".join(problems[:50]))
    wiki_api.write_atomic(args.out, gz(dumps(snapshot)), "wb")
    text = report(snapshot, stats, meta, time.monotonic() - start, args.out)
    wiki_api.write_atomic(REPORT, text)
    print(f"{len(snapshot['items']):,} items, {len(snapshot['npcs']):,} npcs, {len(snapshot['shops']):,} shops, "
          f"{len(snapshot['stock']):,} stock rows, {len(snapshot['recipes']):,} recipes, "
          f"{len(snapshot['drops']):,} drops; {args.out.stat().st_size:,} bytes; {wiki_api.REQUESTS} requests")


if __name__ == "__main__":
    main()
