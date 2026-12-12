"""Offline tests for tools/wiki_data.py: python -I -m unittest discover -s tools -p "test_*.py" """
import copy
import json
import pathlib
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import wiki_data  # noqa: E402

UNIQ_REF = "\x7f'\"`UNIQ--ref-00000064-QINU`\"'\x7f"


class RarityTest(unittest.TestCase):
    def test_fractions_parse_to_a_probability(self):
        self.assertEqual(0.0078125, wiki_data.parse_rarity("1/128"))
        self.assertAlmostEqual(3 / 513, wiki_data.parse_rarity("3/513"))
        self.assertAlmostEqual(1 / 2773.33, wiki_data.parse_rarity("1/2,773.33"))
        self.assertAlmostEqual(1 / 4160, wiki_data.parse_rarity(" 1/4,160 "))
        self.assertEqual(1.0, wiki_data.parse_rarity("1/1"))
        self.assertEqual(1.0, wiki_data.parse_rarity("Always"))

    def test_text_that_is_not_one_fraction_is_minus_one(self):
        for text in ("Varies", "Common", "Very rare", "Unknown", "Once", "2 x 1/128", "1/128; 1/50", "",
                     None, "2/1", "0/128", "1/0"):
            self.assertEqual(-1.0, wiki_data.parse_rarity(text), text)


class CoordinateTest(unittest.TestCase):
    def test_keyed_bare_and_extra_fields(self):
        self.assertEqual((3094, 3849, None), wiki_data.parse_coord("x:3094,y:3849"))
        self.assertEqual((3094, 3849, None), wiki_data.parse_coord("3094,3849"))
        self.assertEqual((1, 2, 1), wiki_data.parse_coord("x : 1,y : 2,plane : 1"))
        self.assertEqual((5, 6, None), wiki_data.parse_coord("npcid:12,x:5,y:6"))
        self.assertEqual((7, 8, None), wiki_data.parse_coord("7,8,notes:1-2"))
        self.assertEqual((7, 8, None), wiki_data.parse_coord("x:7,y:8,icon:redPin"))
        self.assertEqual((7, 8, 2), wiki_data.parse_coord("7,8,2"))

    def test_no_pair_is_none(self):
        for text in ("", "x:5", "abc", "x:1.5,y:2", "mtype = pin"):
            self.assertIsNone(wiki_data.parse_coord(text), text)


class TemplateTest(unittest.TestCase):
    def test_links_and_nested_templates_do_not_split_parameters(self):
        text = ("intro {{LocLine|name = Fire giant|location = [[Brimhaven Dungeon|Dungeon]] ({{FloorNumber|uk=1}})"
                "|mapID = -1|plane = 1|x:2628,y:9543|x:2630,y:9551\n<!--|x:1,y:1-->|leagueRegion = karamja}} outro")
        [(name, named, positional)] = wiki_data.templates(wiki_data.COMMENT.sub("", text), r"LocLine")
        self.assertEqual("LocLine", name)
        self.assertEqual("[[Brimhaven Dungeon|Dungeon]] ({{FloorNumber|uk=1}})", named["location"])
        self.assertEqual(["x:2628,y:9543", "x:2630,y:9551"], positional)
        self.assertEqual("karamja", named["leagueregion"])

    def test_loclines_reads_every_kind_in_order(self):
        text = ("{{LocLine|location=[[Lava Maze]]|mapID=0|plane=0|x:3094,y:3849|x:3110,y:3854|dropversion=A}}\n"
                "{{ObjectLocLine|location = North [[Al Kharid]]|3310,3269}}\n"
                "{{NPCLocLine|location=Somewhere|plane=2|1,2}}")
        entries = wiki_data.loclines(text)
        self.assertEqual(["[[Lava Maze]]", "North [[Al Kharid]]", "Somewhere"], [e["location"] for e in entries])
        self.assertEqual([(3094, 3849, None), (3110, 3854, None)], entries[0]["points"])
        self.assertEqual("A", entries[0]["dropversion"])
        self.assertIsNone(entries[1]["mapid"])
        self.assertEqual(2, entries[2]["plane"])

    def test_infobox_locations_use_map_versions_and_polygon_centroids(self):
        text = ("{{Infobox NPC|name = Zaff|location = [[Varrock]]|leagueRegion = Misthalin|members = No"
                "|map1 = {{Map|name=Zaff|3203,3434|mtype=square|r=3}}"
                "|map2 = {{Map|name=Zaff|mtype=polygon|0,0|0,10|10,10|10,0|plane=1}}}}")
        locations = wiki_data.infobox_locations(text)
        self.assertEqual([{"name": "Varrock", "region": "Misthalin", "map": 0, "pl": 0, "pts": [[3203, 3434]],
                           "m": 0},
                          {"name": "Varrock", "region": "Misthalin", "map": 0, "pl": 1, "pts": [[5, 5]], "m": 0}],
                         locations)

    def test_infobox_location_text_without_map_is_name_only(self):
        text = "{{Infobox Monster|name = X|location = [[Lumbridge]] cellar|map = No|members = Yes}}"
        self.assertEqual([{"name": "Lumbridge cellar", "m": 1}], wiki_data.infobox_locations(text))
        self.assertEqual([], wiki_data.infobox_locations("{{Infobox NPC|location = N/A}}"))


class TextTest(unittest.TestCase):
    def test_plain_strips_markup(self):
        self.assertEqual("Brimhaven Dungeon (1st floor)",
                         wiki_data.plain("[[Brimhaven Dungeon]] ({{FloorNumber|uk=1}})"))
        self.assertEqual("South-west of Falador", wiki_data.plain("South-west of [[Falador]]"))
        self.assertEqual("Karamja Shipyard", wiki_data.plain("[[Shipyard (Karamja)|Karamja Shipyard]]"))
        sic = ('These gloves seem light!<sup class="noprint">&#91;<span class="fact-text" title="x">sic</span>'
               '&#93;</sup>')
        self.assertEqual("These gloves seem light!", wiki_data.plain(sic))
        floor = ('[[Falador]] <span class="floornumber"><span class="floornumber-gb">1<sup class="floornumber-'
                 'ordinal-suffix">st</sup>&nbsp;floor<sup class="floornumber-help noexcerpt">&#91;<span class="fact-'
                 'text">UK</span>&#93;</sup></span><span class="floornumber-us noexcerpt">2<sup class="floornumber-'
                 'ordinal-suffix">nd</sup>&nbsp;floor<sup class="floornumber-help noexcerpt">&#91;<span>US</span>'
                 '&#93;</sup></span></span>')
        self.assertEqual("Falador 1st floor", wiki_data.plain(floor))
        self.assertEqual("A one.\nB two.", wiki_data.plain("'''A''' one.<br/>B two."))
        self.assertEqual("(m)", wiki_data.plain('<sub title="Members-only" style="x">(m)</sub>'))
        self.assertEqual("", wiki_data.plain(None))

    def test_names_and_links(self):
        self.assertEqual("Shop keeper (Lumbridge)", wiki_data.link_target("[[Shop keeper (Lumbridge)|Shop keeper]]"))
        self.assertEqual("Sam (barmaid)", wiki_data.link_target("[[sam (barmaid)|Sam]], [[Rachael]]"))
        self.assertEqual(("Vorkath", "Post-quest"), wiki_data.split_name("vorkath#Post-quest"))
        self.assertEqual("Mark of grace", wiki_data.norm_name("Mark_of&#32;grace"))

    def test_region_text(self):
        self.assertEqual("Misthalin", wiki_data.region_text(["misthalin"]))
        self.assertEqual("Kandarin, Asgarnia", wiki_data.region_text(["kandarin", "Asgarnia", "kandarin"]))
        self.assertEqual("", wiki_data.region_text(["no", "N/A", ""]))
        self.assertEqual("Asgarnia, Desert", wiki_data.region_text("Asgarnia&Desert"))
        self.assertEqual("Desert, Misthalin", wiki_data.region_text("Desert, (Rune shop, Desert&Misthalin,)"))
        self.assertEqual("Asgarnia, Kandarin", wiki_data.region_text("asgarnia,Kandarin"))


class ValueTest(unittest.TestCase):
    def test_id_lists_keep_only_numbers(self):
        self.assertEqual([10828, 12], wiki_data.parse_ids(["10828", "hist11916", "beta25490", "N/A", "removed",
                                                           " 12 ", "10828", "undefined"]))
        self.assertEqual([], wiki_data.parse_ids(None))
        self.assertEqual([5], wiki_data.parse_ids("5"))

    def test_bucket_booleans_are_present_when_true(self):
        self.assertEqual(1, wiki_data.flag({"is_members_only": ""}, "is_members_only"))
        self.assertEqual(0, wiki_data.flag({}, "is_members_only"))
        self.assertEqual(0, wiki_data.flag({"is_members_only": None}, "is_members_only"))

    def test_numbers(self):
        self.assertEqual(1000, wiki_data.number("1,000"))
        self.assertEqual(0.46, wiki_data.number(".46"))
        self.assertEqual(33.3, wiki_data.number("33.3"))
        self.assertEqual(5, wiki_data.number(5.0))
        for value in (None, True, "", "Varies", "1-5", "∞"):
            self.assertIsNone(wiki_data.number(value), value)

    def test_stock(self):
        self.assertEqual(wiki_data.INFINITE_STOCK, wiki_data.parse_stock("∞"))
        self.assertEqual(wiki_data.INFINITE_STOCK, wiki_data.parse_stock("∞" + UNIQ_REF))
        self.assertEqual(5, wiki_data.parse_stock("5"))
        self.assertEqual(0, wiki_data.parse_stock("0"))
        for text in ("N/A", "", "Unknown"):
            self.assertIsNone(wiki_data.parse_stock(text), text)


class MonsterStatsTest(unittest.TestCase):
    def test_text_values_become_one_plain_line(self):
        self.assertEqual("10 (Slash), 50 (Dragonfire)", wiki_data.stat_text(["10 (Slash)", "50 (Dragonfire)"]))
        self.assertEqual("31 (auto), 45 (special)",
                         wiki_data.stat_text(['<div class="plainlist " >\n*31 (auto)\n*45 (special)\n</div>']))
        self.assertEqual("40 (standard), 89 (stat-draining)",
                         wiki_data.stat_text(["40 (standard)<br>89 (stat-draining)"]))
        self.assertEqual("Disease (10)", wiki_data.stat_text("[[Disease]] (10)"))
        self.assertEqual("3", wiki_data.stat_text(["3"]))
        for value in (None, "", [], ["N/A"], [""], " n/a "):
            self.assertEqual("", wiki_data.stat_text(value), value)

    def test_yes_no_text_gives_a_flag_and_a_note(self):
        self.assertEqual((1, ""), wiki_data.yes_note("Yes"))
        self.assertEqual((1, ""), wiki_data.yes_note("yes"))
        self.assertEqual((0, ""), wiki_data.yes_note("No"))
        self.assertEqual((1, "Yes, unless wearing an Armadyl-affiliated item"),
                         wiki_data.yes_note("Yes, unless wearing an Armadyl-affiliated item"))
        self.assertEqual((1, "Yes (venom)"), wiki_data.yes_note("Yes ([[venom]])"))
        self.assertEqual((0, "Varies"), wiki_data.yes_note("Varies"))
        for value in (None, "", "N/A"):
            self.assertEqual((0, ""), wiki_data.yes_note(value), value)

    def test_immunities(self):
        for value in (100, 200, "100", "Immune"):
            self.assertEqual(1, wiki_data.immune(value), value)
        for value in (0, "0", "Poisons", "Not immune", "", None):
            self.assertEqual(0, wiki_data.immune(value), value)

    def test_a_full_row(self):
        row = {"attack_level": 1, "strength_level": 560, "defence_level": 214, "magic_level": 150,
               "ranged_level": 308, "max_hit": ["32 (Melee)", "<div>\n*121 (Dragonfire)\n*~70 (Ranged)</div>"],
               "attack_speed": 5, "attack_style": ["Stab", "Dragonfire"], "is_aggressive": "Yes",
               "poisonous": "Yes ([[venom]])", "poison_resistance": 100, "venom_resistance": "100",
               "cannon_immune": "Immune", "thrall_immune": "Not immune", "attack_bonus": 16, "strength_bonus": 78,
               "magic_attack_bonus": 150, "magic_damage_bonus": 0, "range_attack_bonus": 0,
               "range_strength_bonus": 0, "stab_defence_bonus": 26, "slash_defence_bonus": 108,
               "crush_defence_bonus": -4, "magic_defence_bonus": 240, "light_range_defence_bonus": 26,
               "standard_range_defence_bonus": 26, "heavy_range_defence_bonus": 26,
               "elemental_weakness": "fire", "elemental_weakness_percent": 50, "slayer_level": 85,
               "slayer_experience": 750.5, "size": 7, "experience_bonus": 2.5, "burn_immune": "Immune (weak)"}
        self.assertEqual({"atk": 1, "str": 560, "def": 214, "mag": 150, "rng": 308,
                          "mh": "32 (Melee), 121 (Dragonfire), ~70 (Ranged)", "spd": 5, "sty": "Stab, Dragonfire",
                          "ag": 1, "po": 1, "pon": "Yes (venom)", "ipo": 1, "ive": 1, "ica": 1,
                          "aatk": 16, "astr": 78, "amag": 150, "amdmg": 0, "arng": 0, "arstr": 0,
                          "dstab": 26, "dslash": 108, "dcrush": -4, "dmag": 240, "dlight": 26, "dstd": 26,
                          "dheavy": 26, "ew": "Fire", "ewp": 50, "slvl": 85, "sxp": 750.5, "sz": 7, "xpb": 2.5},
                         wiki_data.monster_stats(row))

    def test_blank_and_sentinel_values_are_left_out(self):
        row = {"attack_level": "", "strength_level": None, "max_hit": ["N/A"], "attack_speed": -1,
               "attack_style": ["None"], "is_aggressive": "N/A", "poisonous": "No", "poison_resistance": 0,
               "venom_resistance": "0", "cannon_immune": "Not immune", "elemental_weakness": "None",
               "elemental_weakness_percent": 20, "slayer_experience": "", "page_name": "Portal"}
        self.assertEqual({}, wiki_data.monster_stats(row))
        self.assertEqual({}, wiki_data.monster_stats({"page_name": "Portal", "attack_speed": 0}))
        self.assertEqual({"vpo": 1, "spd": 4, "sxp": 13}, wiki_data.monster_stats(
            {"venom_resistance": "Poisons", "attack_speed": 4, "slayer_experience": 13}))


def record(page, name=None, version=None, ids=None, default=False):
    out = {"n": name or page, "p": page}
    if version:
        out["v"] = version
    if ids:
        out["ids"] = ids
    return out, default


class JoinTest(unittest.TestCase):
    def setUp(self):
        rows = [record("Rune scimitar", ids=[1333], default=True),
                record("Herb tea mix", "Herb tea mix", "Guam", [4464]),
                record("Herb tea mix", "Herb tea mix", "Marrentill", [4466]),
                record("Accursed sceptre (beta)", "Accursed sceptre (u)", "Uncharged", None, True),
                record("Accursed sceptre", "Accursed sceptre (u)", "Uncharged", [27662]),
                record("Mark of grace", ids=[11849])]
        self.items = wiki_data.Items([r for r, _ in rows], [d for _, d in rows], {"Old thing", "Old thing#A"},
                                     {"Herb tea mix (guam)": "Herb tea mix#Guam", "Gone thing": "Old thing"})

    def test_join_order(self):
        find = self.items.find
        self.assertEqual(("item", 0), find("Rune scimitar"))
        self.assertEqual(("item", 2), find("Herb tea mix#Marrentill"))
        self.assertEqual(("item", 1), find("Herb tea mix (guam)"))  # through the redirect
        self.assertEqual(("item", 5), find("Mark of Grace"))  # any case
        self.assertEqual(("item", 0), find("rune_scimitar"))  # stored-name normalisation
        self.assertEqual(("item", 4), find("Accursed sceptre (u)"))  # the copy with ids wins over the beta one
        self.assertEqual(("removed", None), find("Old thing"))
        self.assertEqual(("removed", None), find("Gone thing"))
        self.assertEqual(("missing", None), find("Nothing like it"))

    def test_stubs_are_name_only_and_reused(self):
        self.assertIsNone(self.items.ref("Old thing"))
        first = self.items.ref("Mystery box#Large")
        self.assertEqual({"n": "Mystery box", "p": "Mystery box", "stub": 1, "v": "Large"}, self.items.records[first])
        self.assertEqual(first, self.items.ref("Mystery box#Large"))
        other = self.items.ref("hammer")
        self.assertEqual({"n": "Hammer", "p": "Hammer", "stub": 1}, self.items.records[other])
        self.assertFalse(self.items.has_ids(other))
        self.assertEqual(0, self.items.ref("Rune scimitar"))


def fixture():
    """A tiny raw download covering every dataset and rule."""
    shop_json = json.dumps({"LeagueRegion": "Misthalin", "Members": "No", "Location": "[[Lumbridge]]"})

    def stock(item, price="25600", currency="Coins", stock_="5", notes="", seller="Lumbridge General Store"):
        return {"page_name": seller, "page_name_sub": seller, "sold_by": seller, "sold_item": item,
                "store_sell_price": price, "store_currency": currency, "store_stock": stock_, "store_delta": "10",
                "store_notes": notes, "sold_item_json": shop_json}

    def drop(page, item, rarity, sub=None, kind="combat", quantity="1–2", **extra):
        data = {"Rarity": rarity, "Quantity Low": 1, "Quantity High": 2, "Rolls": 1, "Approx": True,
                "Drop type": kind, "Name Notes": "", "Rarity Notes": "", "Drop Quantity": quantity,
                "Dropped item": item, "Dropped from": sub or page}
        return {"page_name": page, "page_name_sub": sub or page, "item_name": item, "drop_json": json.dumps(data),
                **extra}

    post = json.dumps({"LeagueRegion": ["Asgarnia", "Karamja"], "Shop version": ["(1)", "(2)"], "Members": "Yes"})

    return {
        "infobox_item": [
            {"page_name": "Coins", "page_name_sub": "Coins", "item_name": "Coins", "item_id": ["995"],
             "default_version": "", "value": 1, "tradeable": ""},
            {"page_name": "Rune scimitar", "page_name_sub": "Rune scimitar", "item_name": "Rune scimitar",
             "item_id": ["1333"], "default_version": "", "examine": "A vicious, curved sword.", "value": 25600,
             "high_alchemy_value": 15360, "weight": 1.814, "buy_limit": 70, "tradeable": ""},
            {"page_name": "Runite bar", "page_name_sub": "Runite bar", "item_name": "Runite bar",
             "item_id": ["2363"], "is_members_only": ""},
            {"page_name": "Old thing", "page_name_sub": "Old thing", "item_name": "Old thing", "item_id": ["1"],
             "removal_date": "1 January 2010"},
            {"page_name": "Herb tea mix", "page_name_sub": "Herb tea mix#Guam", "version_anchor": "Guam",
             "item_name": "Herb tea mix", "item_id": ["4464"]},
        ],
        "infobox_bonuses": [
            {"page_name": "Rune scimitar", "page_name_sub": "Rune scimitar", "stab_attack_bonus": 7,
             "slash_attack_bonus": 45, "crush_attack_bonus": -2, "magic_attack_bonus": 0, "range_attack_bonus": 0,
             "slash_defence_bonus": 1, "strength_bonus": 44, "magic_damage_bonus": 0, "equipment_slot": "weapon",
             "weapon_attack_speed": 4, "weapon_attack_range": "1", "combat_style": "Slash Sword"},
        ],
        "infobox_monster": [
            {"page_name": "Hill Giant", "page_name_sub": "Hill Giant#1", "version_anchor": "1", "name": "Hill Giant",
             "id": ["2098", "hist1"], "combat_level": 28, "hitpoints": 35, "default_version": "",
             "examine": "A very large foe.", "attack_level": 18, "strength_level": 22, "max_hit": ["4"],
             "attack_style": ["Crush"], "is_aggressive": "Yes", "poisonous": "No", "poison_resistance": 0,
             "crush_defence_bonus": -2, "size": 2},
        ],
        "infobox_npc": [
            {"page_name": "Shop keeper (Lumbridge)", "page_name_sub": "Shop keeper (Lumbridge)",
             "npc_name": "Shop keeper", "npc_id": ["506"], "default_version": "", "location": "[[Lumbridge]]"},
            {"page_name": "Diango", "page_name_sub": "Diango", "npc_name": "Diango", "npc_id": ["1"]},
        ],
        "locline": [
            {"page_name": "Hill Giant", "page_name_sub": "Hill Giant#wilderness, Extra", "mapid": 0, "plane": 0,
             "coordinates": ["x:3094,y:3849", "x:3110,y:3854"], "leagueregion": ["wilderness"]},
            {"page_name": "Coins", "page_name_sub": "Coins", "coordinates": ["1,2"], "leagueregion": ["no"]},
        ],
        "pages-locline": {"Hill Giant": "{{LocLine|name=Hill Giant|location=[[Lava Maze]]|members=No|mapID=0"
                                        "|plane=0|x:3094,y:3849|x:3110,y:3854|leagueRegion=wilderness}}"},
        "pages-npc": {"Shop keeper (Lumbridge)": "{{Infobox NPC|name=Shop keeper|location=[[Lumbridge]] general "
                                                 "store|map={{Map|x:3212,y:3246|mtype=pin}}|members=No"
                                                 "|leagueRegion=Misthalin}}",
                      "Diango": None},
        "storeline": [
            stock("Rune scimitar"),
            stock("Rune scimitar", price="24000", notes="(Karamja gloves)"),
            stock("Rune scimitar", notes="(post-quest)"),
            stock("Herb tea mix (guam)", price="10", stock_="∞"),
            stock("Herb tea mix (guam)", price="10", stock_="∞"),
            stock("Runite bar", price="5000", stock_="20", notes="(Master)"),
            stock("Runite bar", price="5000", stock_="10", notes="(Novice)"),
            stock("Mystery thing", price="60", currency="Tokkul", stock_="N/A", notes="(post-quest)"),
            stock("Runite bar", stock_="0"),
            stock("Runite bar", currency="League Points"),
            stock("Runite bar", price="10000000000", stock_="N/A"),
            stock("Old thing"),
            stock("Black partyhat", price="0", stock_="∞", seller="Diango"),
            {**stock("Rune scimitar", seller="Trading Post"), "sold_item_json": post},
        ],
        "infobox_shop": [
            {"page_name": "Lumbridge General Store", "page_name_sub": "Lumbridge General Store",
             "shop_name": "Lumbridge General Store", "location": "[[Lumbridge]]",
             "owner": "[[Shop keeper (Lumbridge)|Shop keeper]]"},
            {"page_name": "Trading Post", "page_name_sub": "Trading Post#Port Sarim", "shop_name": "Trading Post",
             "shop_version": "(1)", "location": "[[Port Sarim]]", "is_members_only": ""},
            {"page_name": "Trading Post", "page_name_sub": "Trading Post#Brimhaven", "shop_name": "Trading Post",
             "shop_version": "(2)", "location": "[[Brimhaven]]", "is_members_only": ""},
        ],
        "map": [
            {"page_name": "Lumbridge General Store", "page_name_sub": "Lumbridge General Store",
             "options": json.dumps({"x": 3212, "y": 3246, "plane": 0, "mapID": 0, "zoom": 2})},
            {"page_name": "Lumbridge General Store", "page_name_sub": "Lumbridge General Store",
             "options": json.dumps({"x": 1, "y": 1, "plane": 0, "mapID": 0}), "is_historic": ""},
            {"page_name": "Trading Post", "page_name_sub": "Trading Post#Port Sarim",
             "options": json.dumps({"x": 3041, "y": 3193, "plane": 0, "mapID": 0})},
            {"page_name": "Trading Post", "page_name_sub": "Trading Post#Brimhaven",
             "options": json.dumps({"x": 2760, "y": 3237, "plane": 0, "mapID": 0})},
        ],
        "recipe": [
            {"page_name": "Rune scimitar", "page_name_sub": "Rune scimitar", "source_template": "recipe",
             "uses_tool": ["Hammer"], "production_json": json.dumps({
                 "ticks": "5", "materials": [{"quantity": "2", "name": "Runite bar"}], "facilities": "Anvil",
                 "tools": "Hammer", "members": False,
                 "skills": [{"experience": "150", "level": "90", "name": "Smithing", "boostable": "Yes"}],
                 "output": {"cost": 15024, "quantity": "1", "name": "Rune scimitar"}})},
            {"page_name": "Course", "page_name_sub": "Course", "source_template": "skill info",
             "production_json": json.dumps({"name": "Bridge", "materials": [], "output": ""})},
            {"page_name": "Old thing", "page_name_sub": "Old thing", "source_template": "recipe",
             "production_json": json.dumps({"materials": [{"quantity": "1", "name": "Old thing"}],
                                            "output": {"quantity": "1", "name": "Runite bar"}})},
        ],
        "dropsline": [
            drop("Hill Giant", "Rune scimitar", "1/128", sub="Hill Giant#Wilderness", quantity="1 (noted)",
                 rare_drop_table=""),
            drop("Reward casket (easy)", "Clue scroll (hard)", "Always", kind="reward"),
            drop("Hill Giant", "Old thing", "1/2"),
        ],
        "categories-sellers": {"Lumbridge General Store": [], "Diango": [], "Trading Post": []},
        "redirects": {"Herb tea mix (guam)": "Herb tea mix#Guam"},
        "pages-shops": {},
    }


class PickupTest(unittest.TestCase):
    def test_loose_items_only_and_landmarks_stay_local(self):
        raw = fixture()
        site = {"page_name": "Coins", "page_name_sub": "Coins", "coordinates": ["3094,3849,qty:5,respawn:50",
                "3094,3849", "3106, 3849"], "plane": 0, "leagueregion": ["wilderness"], "members": ""}
        raw["locline"].extend([site, site, dict(site, plane=1), dict(site, mapid=1),
                               dict(site, page_name_sub="Coins#Other"), dict(site, plane=4),
                               dict(site, leagueregion=["wilderness&asgarnia"]),
                               dict(site, page_name="Rune scimitar", page_name_sub="Rune scimitar")])
        snapshot, stats = wiki_data.build(raw, "2026-11-24T12:00:00Z")
        items = {i["p"]: i for i in snapshot["items"]}
        self.assertNotIn("loc", items["Rune scimitar"])
        self.assertEqual(3, stats.kept["item pickups"])
        sites = items["Coins"]["loc"]
        self.assertEqual({"name": "Near Lava Maze", "region": "Wilderness", "map": 0, "pl": 0,
                          "pts": [[3094, 3849], [3106, 3849]], "m": 1}, sites[0])
        self.assertEqual("3094, 3849 · Plane 1", sites[1]["name"])
        self.assertEqual("3094, 3849 · Plane 0", sites[2]["name"])
        self.assertEqual([], wiki_data.check(snapshot))
        sites[0]["pts"] = []
        self.assertTrue(any("pickup" in p for p in wiki_data.check(snapshot)))

    def test_ambiguous_item_page_is_skipped(self):
        raw = fixture()
        raw["infobox_item"].append(dict(raw["infobox_item"][0], version_anchor="Other", item_id=["999"]))
        raw["locline"].append({"page_name": "Coins", "plane": 0, "coordinates": ["3200,3200"],
                               "leagueregion": ["misthalin"]})
        snapshot, stats = wiki_data.build(raw, "2026-11-24T12:00:00Z")
        self.assertEqual(0, stats.kept["item pickups"])
        self.assertFalse(any("loc" in item for item in snapshot["items"]))

    def test_rejects_partial_or_ambiguous_coordinates_and_distant_landmarks(self):
        for coords in (None, [], ["123,456"] * 100, ["1,2", "unknown"], ["0,1"], ["1,16384"], ["1,2,plane:2"]):
            self.assertEqual([], wiki_data.pickup_points(coords))
        self.assertEqual("100, 200 · Plane 0", wiki_data.pickup_name(
            {(100, 200): "Castle"}, [[100, 200], [113, 200]], 0))


class SnapshotShapeTest(unittest.TestCase):
    def setUp(self):
        self.snapshot, self.stats = wiki_data.build(fixture(), "2026-11-24T12:00:00Z")
        self.items = self.snapshot["items"]

    def index(self, name):
        return next(i for i, item in enumerate(self.items) if item["n"] == name)

    def test_meets_the_contract(self):
        self.assertEqual([], wiki_data.check(self.snapshot))
        self.assertEqual(["schema", "generated", "source", "items", "npcs", "shops", "stock", "buys", "reqs",
                          "recipes", "drops", "gather"], list(self.snapshot))
        self.assertEqual([], self.snapshot["gather"])  # the base fixture's one skill info row is Agility
        self.assertEqual(2, self.snapshot["schema"])

    def test_items_and_stubs(self):
        scimitar = self.items[self.index("Rune scimitar")]
        self.assertEqual({"n": "Rune scimitar", "p": "Rune scimitar", "ids": [1333], "m": 0,
                          "ex": "A vicious, curved sword.", "val": 25600, "ha": 15360, "w": 1.814, "t": 1, "bl": 70,
                          "eq": {"slot": "weapon", "ab": [7, 45, -2, 0, 0], "db": [0, 1, 0, 0, 0], "str": 44,
                                 "rstr": 0, "mdmg": 0.0, "pray": 0, "spd": 4, "rng": "1", "style": "Slash Sword"}},
                         scimitar)
        self.assertNotIn("Old thing", [i["n"] for i in self.items])
        stubs = [i for i in self.items if i.get("stub")]
        self.assertEqual(["Clue scroll (hard)", "Hammer", "Mystery thing"], [s["n"] for s in stubs])
        self.assertEqual(stubs, self.items[-3:])
        self.assertTrue(all("ids" not in s for s in stubs))

    def test_npcs_locations_and_other_sources(self):
        npcs = {n["p"]: n for n in self.snapshot["npcs"]}
        giant = npcs["Hill Giant"]
        self.assertEqual([{"v": "1", "ids": [2098], "cb": 28, "hp": 35,
                           "st": {"atk": 18, "str": 22, "mh": "4", "sty": "Crush", "ag": 1, "dcrush": -2, "sz": 2}}],
                         giant["ver"])
        # infobox_npc versions have no combat stats.
        self.assertEqual([{"ids": [506]}], npcs["Shop keeper (Lumbridge)"]["ver"])
        self.assertEqual([{"name": "Lava Maze", "region": "Wilderness", "map": 0, "pl": 0,
                           "pts": [[3094, 3849], [3110, 3854]], "q": 2, "m": 0, "dv": "Wilderness,Extra"}],
                         giant["loc"])
        # An infobox map gives places, not a spawn count.
        self.assertNotIn("q", npcs["Shop keeper (Lumbridge)"]["loc"][0])
        keeper = npcs["Shop keeper (Lumbridge)"]
        self.assertEqual("Shop keeper", keeper["n"])
        self.assertEqual([[3212, 3246]], keeper["loc"][0]["pts"])
        self.assertEqual("Lumbridge general store", keeper["loc"][0]["name"])
        self.assertEqual({"n": "Reward casket (easy)", "p": "Reward casket (easy)", "k": "other"},
                         npcs["Reward casket (easy)"])
        self.assertNotIn("Coins", npcs)

    def test_shop_and_stock_rules(self):
        shop, post = self.snapshot["shops"]
        npcs = self.snapshot["npcs"]
        self.assertEqual("Shop keeper (Lumbridge)", npcs[shop["owner"]]["p"])
        self.assertEqual([{"label": "Lumbridge", "region": "Misthalin", "map": 0, "x": 3212, "y": 3246, "pl": 0}],
                         shop["places"])
        self.assertEqual((0, []), (shop["m"], shop["req"]))
        self.assertNotIn("region", shop)
        # Each version's place gets that version's region (rows list one region per shop version).
        self.assertEqual([("Brimhaven", "Karamja"), ("Port Sarim", "Asgarnia")],
                         [(p["label"], p["region"]) for p in post["places"]])
        self.assertNotIn("owner", post)
        rows = {self.items[r[1]]["n"]: r for r in self.snapshot["stock"] if r[0] == 0}
        self.assertEqual({"Rune scimitar", "Herb tea mix", "Mystery thing", "Runite bar"}, set(rows))
        coins = self.index("Coins")
        # Without a rule, each noted row's price needs an unknown requirement, so it's never assumed.
        reqs = self.snapshot["reqs"]
        self.assertEqual([0, self.index("Rune scimitar"), 25600, coins, 5, 10, "(Karamja gloves): 24000 Coins"],
                         rows["Rune scimitar"][:7])
        offers = rows["Rune scimitar"][7]
        self.assertEqual([[25600, coins, -1], [24000, coins], [25600, coins]], [offers[0]] + [o[:2] for o in offers[1:]])
        self.assertEqual([{"k": "unknown", "why": "(Karamja gloves) (not reviewed)"},
                          {"k": "unknown", "why": "(post-quest) (not reviewed)"}], [reqs[o[2]] for o in offers[1:]])
        self.assertEqual([], rows["Herb tea mix"][7])
        self.assertEqual(wiki_data.INFINITE_STOCK, rows["Herb tea mix"][4])
        self.assertEqual("Guam", self.items[rows["Herb tea mix"][1]]["v"])
        self.assertEqual([-1, wiki_data.UNKNOWN_STOCK, "Tokkul; (post-quest)"],
                         [rows["Mystery thing"][3], rows["Mystery thing"][4], rows["Mystery thing"][6]])
        # Every row has a note: each is a condition, so all are kept; the first sets price and stock.
        self.assertEqual([5000, 20, "(Master); (Novice)"],
                         [rows["Runite bar"][2], rows["Runite bar"][4], rows["Runite bar"][6]])
        dropped = self.stats.dropped["stock"]
        for reason, count in (("zero default stock", 1), ("reclaim-only seller (Diango)", 1),
                              ("item removed from the game", 1),
                              ("note variant folded into its shop's row (kept in notes)", 3),
                              ("duplicate of another row (same note, price and currency; shop versions)", 1)):
            self.assertEqual(count, dropped[reason], reason)
        self.assertEqual(1, sum(c for r, c in dropped.items() if r.startswith("other game mode")))
        self.assertEqual(1, sum(c for r, c in dropped.items() if r.startswith("not sold")))

    def test_buys_keep_what_shops_pay(self):
        raw = fixture()
        pays = {("Rune scimitar", ""): "10240", ("Herb tea mix (guam)", ""): "0",
                ("Mystery thing", "(post-quest)"): "30"}
        for row in raw["storeline"]:
            row["store_buy_price"] = pays.get((row["sold_item"], row["store_notes"]), "N/A")
            if row["sold_item"] == "Runite bar" and row["store_stock"] == "0":
                row["store_buy_price"] = "2000"  # stocks none by default, but still buys
        silk = {**raw["storeline"][0], "page_name": "Silk merchant", "page_name_sub": "Silk merchant",
                "sold_by": "Silk merchant", "store_sell_price": "10000000000", "store_stock": "N/A",
                "store_buy_price": "60"}
        raw["storeline"].append(silk)
        raw["categories-sellers"]["Lumbridge General Store"] = ["General stores"]
        snapshot, stats = wiki_data.build(raw, "2026-11-24T12:00:00Z")
        self.assertEqual([], wiki_data.check(snapshot))
        items, shops = snapshot["items"], snapshot["shops"]
        coins = next(i for i, item in enumerate(items) if item["n"] == "Coins")
        buys = {(shops[r[0]]["n"], items[r[1]]["n"]): r[2:] for r in snapshot["buys"]}
        # 0 is a price the shop pays; "N/A" is no row; a currency that isn't an item is left out.
        self.assertEqual({("Lumbridge General Store", "Rune scimitar"): [10240, coins, 10],
                          ("Lumbridge General Store", "Herb tea mix"): [0, coins, 10],
                          ("Lumbridge General Store", "Runite bar"): [2000, coins, 10],
                          ("Silk merchant", "Rune scimitar"): [60, coins, 10],
                          ("Trading Post", "Rune scimitar"): [10240, coins, 10]}, buys)
        self.assertEqual(1, stats.dropped["buys"]["paid in a currency that isn't an item"])
        # A shop that only buys is still a shop, with no stock rows.
        silk_index = [s["n"] for s in shops].index("Silk merchant")
        self.assertNotIn(silk_index, [r[0] for r in snapshot["stock"]])
        # Lumbridge pays 40% of value (10,240 for a 25,600 scimitar), 1% less per one it holds.
        self.assertEqual([400, 10], shops[0]["gen"])
        self.assertNotIn("gen", shops[[s["n"] for s in shops].index("Silk merchant")])

    def test_general_rate_prefers_what_the_store_pays(self):
        class Items:
            records = [{"val": 30000}, {"val": 500}]
        stats = wiki_data.Stats()

        def row(item, pay, multiplier="50", delta="30"):
            return {"item": item, "pay": pay, "currency": "Coins", "row": {"store_delta": delta},
                    "info": {"Store buy multiplier": multiplier}}
        # The multiplier says 5%, but a 30,000 dagger fetches 3,000: 10% is kept. The cheap item is too coarse.
        self.assertEqual([100, 30], wiki_data.general_rate("Rasolo", [row(0, 3000), row(1, 25)], Items, stats))
        self.assertEqual([50, 30], wiki_data.general_rate("Rasolo", [row(1, 25)], Items, stats))
        self.assertIsNone(wiki_data.general_rate("Nobody", [], Items, stats))

    def test_shop_rules_set_shop_and_row_requirements(self):
        rules = {"Lumbridge General Store": {
            "req": ["quest:COOKS_ASSISTANT"],
            "items": {"Runite bar": ["skill:SMITHING:85"]},
            "notes": {"(Karamja gloves)": ["diary:KARAMJA:EASY"], "(post-quest)": ["quest:DRAGON_SLAYER_I"],
                      "(Master)": ["unknown:White Knight rank Master"], "(Novice)": None}}}
        snapshot, stats = wiki_data.build(fixture(), "2026-11-24T12:00:00Z", rules)
        self.assertEqual([], wiki_data.check(snapshot))
        reqs, items = snapshot["reqs"], snapshot["items"]
        shop = snapshot["shops"][0]
        self.assertEqual([{"k": "quest", "q": "COOKS_ASSISTANT"}], [reqs[r] for r in shop["req"]])
        rows = {items[r[1]]["n"]: r for r in snapshot["stock"] if r[0] == 0}
        offers = rows["Rune scimitar"][7]
        self.assertEqual([-1, {"k": "diary", "r": "KARAMJA", "t": "EASY", "vb": 3577},
                          {"k": "quest", "q": "DRAGON_SLAYER_I"}],
                         [-1 if o[2] < 0 else reqs[o[2]] for o in offers])
        self.assertEqual([25600, 24000, 25600], [o[0] for o in offers])
        # An item's own requirement joins each of its rows'; a label note adds nothing.
        bar = rows["Runite bar"][7]
        self.assertEqual("all", reqs[bar[0][2]]["k"])
        self.assertEqual({"k": "skill", "s": "SMITHING", "l": 85}, reqs[bar[1][2]])
        self.assertFalse(stats.review["shop notes without a curated rule (an unknown requirement)"])

    def test_shop_rule_currency_replaces_the_wikis(self):
        raw = fixture()
        for row in raw["storeline"]:
            if row["sold_item"] == "Rune scimitar" and not row["store_notes"]:
                row["store_buy_price"] = "10240"
        rules = {"Lumbridge General Store": {"currency": "Mox, aga and lye resin"}}
        snapshot, stats = wiki_data.build(raw, "2026-11-24T12:00:00Z", rules)
        self.assertEqual([], wiki_data.check(snapshot))
        items = snapshot["items"]
        rows = {items[r[1]]["n"]: r for r in snapshot["stock"] if r[0] == 0}
        # Not an item, so -1 with the name in notes: the Wiki's "Coins" no longer reads as coins.
        self.assertEqual(-1, rows["Rune scimitar"][3])
        self.assertTrue(rows["Rune scimitar"][6].startswith("Mox, aga and lye resin"))
        self.assertTrue(all(o[1] == -1 for o in rows["Rune scimitar"][7]))
        # Nor does the shop pay coins for what it buys.
        self.assertNotIn(0, [r[0] for r in snapshot["buys"]])
        self.assertTrue(stats.review["rows whose currency tools/shop-rules.json replaces"])

    def test_requirement_strings(self):
        reqs = wiki_data.Requirements()
        count = reqs.ref("count:2:quest:A,quest:B,quest:C")
        self.assertEqual({"k": "count", "n": 2, "of": [0, 1, 2]}, reqs.records[count])
        self.assertEqual(count, reqs.ref(" count:2:quest:A,quest:B,quest:C "))
        self.assertEqual({"k": "any", "of": [1, 4]}, reqs.records[reqs.ref("any:quest:B|skill:ATTACK:99")])
        self.assertEqual(-1, reqs.all_of([]))
        self.assertEqual(reqs.all_of(["quest:B", "quest:A"]), reqs.all_of(["quest:A", "quest:B", "quest:A"]))
        for bad in ("quest:lower", "skill:ATTACK:100", "skill:FLYING:5", "diary:MARS:EASY", "count:4:quest:A",
                    "unknown:", "pet:Olmlet"):
            with self.assertRaises(ValueError, msg=bad):
                reqs.ref(bad)

    def test_recipes(self):
        [recipe] = self.snapshot["recipes"]
        self.assertEqual({"out": [self.index("Rune scimitar"), 1], "mat": [[self.index("Runite bar"), 2]],
                          "tools": [self.index("Hammer")], "fac": "Anvil", "sk": [["Smithing", 90, 150.0, 1]],
                          "ticks": 5, "m": 0}, recipe)
        self.assertEqual(1, self.stats.dropped["recipes"]["skill info row, not an item recipe"])
        self.assertEqual(1, self.stats.dropped["recipes"]["makes or uses an item removed from the game"])

    def test_drops(self):
        npcs = {n["p"]: i for i, n in enumerate(self.snapshot["npcs"])}
        # flags: 1 rare drop table | 2 approximate | 4 noted; "combat" is left out of notes; version matches dv.
        self.assertEqual([[npcs["Hill Giant"], self.index("Rune scimitar"), 1, 2, "1/128", 0.0078125, 1, 7, "",
                           "Wilderness"],
                          [npcs["Reward casket (easy)"], self.index("Clue scroll (hard)"), 1, 2, "Always", 1.0, 1, 2,
                           "reward", ""]], self.snapshot["drops"])
        self.assertEqual(1, self.stats.dropped["drops"]["item removed from the game"])

    def test_check_reports_broken_snapshots(self):
        broken = copy.deepcopy(self.snapshot)
        broken["stock"][0][1] = len(broken["items"])
        broken["drops"][0].append("extra")
        broken["drops"][1][5] = -1.0
        broken["drops"][1][7] = 8
        broken["drops"][1][8] = "combat"
        broken["shops"][1]["region"] = "Karamja"
        broken["items"][0]["ex"] = ""
        broken["items"][-1]["ids"] = [1]
        broken["shops"][0]["req"] = None
        giant = next(i for i, n in enumerate(broken["npcs"]) if n["p"] == "Hill Giant")
        broken["npcs"][giant]["ver"][0]["st"].update({"mh": 4, "ag": 0, "xx": 1})
        problems = "\n".join(wiki_data.check(broken))
        for expected in (f"npcs[{giant}].ver[0].st.mh is 4, not str", f"npcs[{giant}].ver[0].st.ag is 0, not 1",
                         f"npcs[{giant}].ver[0].st.xx is 1, not a known key"):
            self.assertIn(expected, problems)
        for expected in ("stock[0]: item index", "drops[0] has 11 fields", "items[0].ex: null or empty string",
                         "is a stub with ids", "shops[0].req is not a list of requirement indexes", "drops[1] says Always with rarity -1.0",
                         "drops[1] flags 8 use undefined bits", "drops[1] notes keep the default drop type",
                         "shops[1] has a shop-level region"):
            self.assertIn(expected, problems)


def skill_info(sub, skills, tools="", materials=(), facilities=()):
    """A recipe-table row from {{Skill info}}; skills are (name, level, xp) as the Wiki writes them."""
    production = {"name": sub.split("#")[0], "materials": [{"name": n, "quantity": q} for n, q in materials],
                  "tools": tools, "facilities": "", "output": "",
                  "skills": [{"name": n, "level": lvl, "experience": xp, "boostable": ""} for n, lvl, xp in skills]}
    row = {"page_name": sub.split("#")[0], "page_name_sub": sub, "source_template": "skill info",
           "production_json": json.dumps(production)}
    if facilities:
        row["uses_facility"] = list(facilities)
    return row


def skill_drop(sub, item, rarity, kind):
    data = {"Rarity": rarity, "Quantity Low": 1, "Quantity High": 1, "Rolls": 1, "Drop type": kind,
            "Drop Quantity": "1", "Dropped item": item}
    return {"page_name": sub.split("#")[0], "page_name_sub": sub, "item_name": item, "drop_json": json.dumps(data)}


def gather_fixture():
    raw = fixture()
    for name, item_id, members in (("Raw lobster", "377", False), ("Raw tuna", "359", False),
                                   ("Red feather", "10088", True), ("Iron ore", "440", False),
                                   ("Impling jar", "11260", True), ("Raw bream", "31244", True)):
        row = {"page_name": name, "page_name_sub": name, "item_name": name, "item_id": [item_id],
               "default_version": ""}
        if members:
            row["is_members_only"] = ""
        raw["infobox_item"].append(row)
    for name, npc_id, members in (("Crimson swift", "5549", True), ("Fishing spot (cage, harpoon)", "1510", False),
                                  ("Young impling", "1645", True), ("Herbiboar", "7785", True),
                                  ("Fishing spot (river)", "14478", True)):
        row = {"page_name": name, "page_name_sub": name, "npc_name": name, "npc_id": [npc_id], "default_version": ""}
        if members:
            row["is_members_only"] = ""
        raw["infobox_npc"].append(row)
    snare = '<span class="plink-template">[[File:Bird snare.png|link=Bird snare]]</span>[[Bird snare|Bird snare]]'
    spot = "Fishing spot (cage, harpoon)"
    raw["recipe"] += [
        skill_info("Crimson swift", [("Hunter", "1", "34")], tools=snare),
        # One creature, two methods, no product item (the jar's loot is a drop table).
        skill_info("Young impling#Net", [("Hunter", "22", "20")], tools="[[Insect net]]",
                   materials=[("Impling jar", 1), ("Mystery bait", 1)]),
        skill_info("Young impling#Bare-handed", [("Hunter", "32", "20")], tools="None",
                   materials=[("Impling jar", 1)]),
        skill_info("Herbiboar#Hunting", [("Hunter", "80 (boostable)", "1,950–2,461")], tools="None"),
        skill_info("Raw lobster", [("Fishing", "40", "90")], tools="[[Lobster pot|Lobster pot]]", facilities=[spot]),
        skill_info("Raw tuna#Harpoon", [("Fishing", "35", "80")], tools="Harpoon",
                   facilities=[spot, "Fishing spot (Piscatoris Fishing Colony)"]),
        skill_info("Raw tuna#Barehanded", [("Fishing", "55", "80"), ("Strength", "35", "8")], tools="None",
                   facilities=[spot]),
        # The same method from the ore's page and the rock's page: one row.
        skill_info("Iron ore", [("Mining", "15", "35")], tools="[[Pickaxe]]", facilities=["Iron rocks"]),
        skill_info("Iron rocks#Standard", [("Mining", "15", "35")], tools="[[Pickaxe]]"),
        skill_info("Door (East Ardougne)#North", [("Thieving", "1", "3.8")]),
        skill_info("Shop keeper (Lumbridge)", [("Thieving", "25", "0")]),
        skill_info("Tree (2021 Christmas event)", [("Woodcutting", "1", "25")], tools="[[Axe]]"),
        # Each anchor takes its own drop version's products.
        skill_info("Sq'irk tree#Winter", [("Thieving", "1", "30")]),
        skill_info("Sq'irk tree#Spring", [("Thieving", "25", "40")]),
        # The spot's row matches no single drop version, so the fish's own row covers it.
        skill_info("Fishing spot (river)", [("Fishing", "20", "3-35")], tools="[[Big fishing net]]"),
        skill_info("Raw bream", [("Fishing", "20", "3-35")], tools="[[Big fishing net]]",
                   facilities=["Fishing spot (river)"]),
    ]
    raw["dropsline"] += [
        skill_drop("Crimson swift", "Red feather", "Always", "hunter"),
        skill_drop("Crimson swift", "Raw bird meat", "Always", "hunter"),
        skill_drop("Crimson swift", "Clue nest", "1/100", "hunter"),
        skill_drop("Crimson swift", "Bones", "Always", "combat"),
        skill_drop(spot + "#Cage", "Raw lobster", "Always", "fishing"),
        skill_drop(spot + "#Harpoon", "Raw tuna", "Common", "fishing"),
        skill_drop("Iron rocks", "Iron ore", "Always", "mining"),
        skill_drop("Iron rocks", "Uncut sapphire", "1/128", "mining"),
        skill_drop("Young impling", "Coins", "1/10", "hunter"),
        skill_drop("Herbiboar", "Numulite", "Varies", "hunter"),
        skill_drop("Sq'irk tree#Winter", "Winter sq'irk", "Always", "thieving"),
        skill_drop("Sq'irk tree#Spring", "Spring sq'irk", "Always", "thieving"),
        skill_drop("Fishing spot (river)#Bream", "Raw bream", "Always", "fishing"),
        skill_drop("Fishing spot (river)#Leechfin", "Leechfin", "Always", "fishing"),
    ]
    return raw


class CacheMetaTest(unittest.TestCase):
    def test_a_rejected_refresh_keeps_the_previous_retrieval_time(self):
        with tempfile.TemporaryDirectory() as directory:
            cache = pathlib.Path(directory) / "pages-shops.json"
            meta = pathlib.Path(directory) / "meta.json"
            cache.write_text(json.dumps({"a": 1, "b": 2}), encoding="utf-8")
            old = {"pages-shops": {"requests": 3, "seconds": 1.0, "retrieved": "2026-01-01T00:00:00Z"}}
            meta.write_text(json.dumps(old), encoding="utf-8")
            with mock.patch.object(wiki_data, "META", meta):
                with self.assertRaises(wiki_data.wiki_api.WikiError):
                    wiki_data.timed_cache("pages-shops", cache, True, lambda: {})
                self.assertEqual(old, json.loads(meta.read_text(encoding="utf-8")))

                self.assertEqual({"a": 1, "b": 2, "c": 3},
                                 wiki_data.timed_cache("pages-shops", cache, True, lambda: {"a": 1, "b": 2, "c": 3}))
                self.assertNotEqual(old["pages-shops"]["retrieved"],
                                    json.loads(meta.read_text(encoding="utf-8"))["pages-shops"]["retrieved"])


class NpcImageTest(unittest.TestCase):
    RAW = {
        "infobox_monster": [{"page_name": "Goblin", "id": "3029"}],
        "infobox_npc": [{"page_name": "Razor-backed kebbit", "npc_id": ""},
                        {"page_name": "Polar kebbit", "npc_id": None},
                        {"page_name": "Nameless", "npc_id": ""}],
        "pages-locline": {"Razor-backed kebbit": "{{Infobox NPC|name = Razor-backed kebbit\n"
                                                 "|image = [[File:Razor-backed kebbit.png|250px]]\n|id = No}}"},
        "pages-npc": {"Goblin": "|image = [[File:Goblin.png]]",
                      "Polar kebbit": "|image1 = [[File: Polar_kebbit.png|120px]]",
                      "Nameless": "{{Infobox NPC|name = Nameless}}"},
    }

    def test_only_pages_without_game_ids_take_their_infobox_picture(self):
        self.assertEqual({"Razor-backed kebbit": "Razor-backed kebbit.png", "Polar kebbit": "Polar kebbit.png"},
                         wiki_data.npc_image_files(self.RAW))

    def test_thumbnails_are_fetched_as_base64_png_and_missing_files_are_none(self):
        answer = {"query": {"normalized": [{"from": "File:Polar kebbit.png", "to": "File:Polar Kebbit.png"}],
                            "pages": [{"title": "File:Razor-backed kebbit.png",
                                       "imageinfo": [{"thumburl": "https://oldschool.runescape.wiki/images/t.png"}]},
                                      {"title": "File:Polar Kebbit.png", "missing": True},
                                      {"title": "File:Gif.png",
                                       "imageinfo": [{"thumburl": "https://oldschool.runescape.wiki/images/g.gif"}]}]}}
        files = {"https://oldschool.runescape.wiki/images/t.png": wiki_data.PNG + b"rest",
                 "https://oldschool.runescape.wiki/images/g.gif": b"GIF89a"}
        with mock.patch.object(wiki_data.wiki_api, "get_json", return_value=answer), \
                mock.patch.object(wiki_data.wiki_api, "get_bytes", side_effect=lambda url, tool: files[url]), \
                mock.patch.object(wiki_data.time, "sleep"):
            images = wiki_data.fetch_npc_images(["Gif.png", "Polar kebbit.png", "Razor-backed kebbit.png"])
        self.assertEqual(wiki_data.PNG + b"rest", wiki_data.base64.b64decode(images["Razor-backed kebbit.png"]))
        self.assertIsNone(images["Polar kebbit.png"])
        self.assertIsNone(images["Gif.png"])


class InterfaceItemTest(unittest.TestCase):
    def test_interface_items_nothing_uses_are_left_out_and_indexes_follow(self):
        records = [{"n": "Kebbit", "p": "Kebbit (interface item)"}, {"n": "Plank", "p": "Plank"},
                   {"n": "Chair", "p": "Chair (interface item)"}, {"n": "Shoe", "p": "Shoe (interface item)"},
                   {"n": "Bones", "p": "Bones"}]
        stock = [[0, 1, 5, -1, 10, 10, "", []]]
        recipes = [{"out": [2, 1], "mat": [[1, 2]]}]
        drops = [[0, 4, 1, 1, "Always", 1.0, 1, 0, "combat", ""]]
        gather = [{"out": [4]}]
        stats = wiki_data.Stats()
        kept = wiki_data.drop_unused_interface_items(records, stock, recipes, drops, gather, stats)
        self.assertEqual(["Plank", "Chair", "Bones"], [r["n"] for r in kept])
        self.assertEqual(0, stock[0][1])
        self.assertEqual([1, 1], recipes[0]["out"])
        self.assertEqual([[0, 2]], recipes[0]["mat"])
        self.assertEqual(2, drops[0][1])
        self.assertEqual([2], gather[0]["out"])


class GatherTest(unittest.TestCase):
    def setUp(self):
        self.snapshot, self.stats = wiki_data.build(gather_fixture(), "2026-11-24T12:00:00Z")
        self.items, self.npcs = self.snapshot["items"], self.snapshot["npcs"]

    def item(self, name):
        return next(i for i, item in enumerate(self.items) if item["n"] == name)

    def npc(self, page):
        return next(i for i, npc in enumerate(self.npcs) if npc["p"] == page)

    def rows(self, **match):
        return [g for g in self.snapshot["gather"] if all(g.get(k) == v for k, v in match.items())]

    def test_meets_the_contract(self):
        self.assertEqual([], wiki_data.check(self.snapshot))

    def test_hunter_creature(self):
        # Products are the creature's Always drops of the skill's type; the stub product survives the stub sort.
        self.assertEqual([{"sk": [["Hunter", 1, 34.0, 0]], "tool": "Bird snare", "src": self.npc("Crimson swift"),
                           "out": [self.item("Red feather"), self.item("Raw bird meat")], "m": 1}],
                         self.rows(src=self.npc("Crimson swift")))
        self.assertTrue(self.items[self.item("Raw bird meat")].get("stub"))

    def test_hunter_creature_with_two_methods_and_no_product(self):
        jar = [[self.item("Impling jar"), 1]]
        self.assertEqual([{"sk": [["Hunter", 22, 20.0, 0]], "tool": "Insect net", "mat": jar,
                           "src": self.npc("Young impling"), "v": "Net", "m": 1},
                          {"sk": [["Hunter", 32, 20.0, 0]], "mat": jar, "src": self.npc("Young impling"),
                           "v": "Bare-handed", "m": 1}], self.rows(src=self.npc("Young impling")))
        self.assertEqual(1, self.stats.review["gather materials that are not an item (left out)"]["Mystery bait"])

    def test_fishing_spot_with_several_methods_and_fish(self):
        spot = self.npc("Fishing spot (cage, harpoon)")
        lobster, tuna = self.item("Raw lobster"), self.item("Raw tuna")
        self.assertEqual([{"sk": [["Fishing", 35, 80.0, 0]], "tool": "Harpoon", "src": spot, "dv": "Harpoon",
                           "out": [tuna], "v": "Harpoon"},
                          {"sk": [["Fishing", 40, 90.0, 0]], "tool": "Lobster pot", "src": spot, "dv": "Cage",
                           "out": [lobster]},
                          {"sk": [["Fishing", 55, 80.0, 0], ["Strength", 35, 8.0, 0]], "src": spot, "dv": "Harpoon",
                           "out": [tuna], "v": "Barehanded"}], self.rows(src=spot))
        # A facility without an npc record is kept by name.
        self.assertEqual([{"sk": [["Fishing", 35, 80.0, 0]], "tool": "Harpoon",
                           "at": "Fishing spot (Piscatoris Fishing Colony)", "out": [tuna], "v": "Harpoon"}],
                         self.rows(at="Fishing spot (Piscatoris Fishing Colony)"))

    def test_blank_and_text_values(self):
        [row] = self.rows(src=self.npc("Herbiboar"))
        self.assertEqual({"sk": [["Hunter", 80, -1.0, 0]], "xpt": "1,950–2,461", "src": self.npc("Herbiboar"),
                          "v": "Hunting", "m": 1}, row)

    def test_same_method_from_two_pages_merges(self):
        self.assertEqual([{"sk": [["Mining", 15, 35.0, 0]], "tool": "Pickaxe", "src": self.npc("Iron rocks"),
                           "out": [self.item("Iron ore")]}], self.rows(src=self.npc("Iron rocks")))
        dropped = self.stats.dropped["gather"]
        for reason in ("same method as another row (merged)", "other game mode or event page",
                       "page is neither an npc record nor an item (missing)",
                       "source page has no drops of the skill and no xp (door, quest step)"):
            self.assertEqual(1, dropped[reason], reason)
        self.assertEqual(12, len(self.snapshot["gather"]))

    def test_source_rows_take_their_own_drop_version(self):
        tree = self.npc("Sq'irk tree")
        self.assertEqual([{"sk": [["Thieving", 1, 30.0, 0]], "src": tree, "dv": "Winter",
                           "out": [self.item("Winter sq'irk")], "v": "Winter"},
                          {"sk": [["Thieving", 25, 40.0, 0]], "src": tree, "dv": "Spring",
                           "out": [self.item("Spring sq'irk")], "v": "Spring"}], self.rows(src=tree))
        river = self.npc("Fishing spot (river)")
        self.assertEqual([{"sk": [["Fishing", 20, -1.0, 0]], "xpt": "3-35", "tool": "Big fishing net", "src": river,
                           "dv": "Bream", "out": [self.item("Raw bream")], "m": 1}], self.rows(src=river))
        self.assertEqual(1, self.stats.dropped["gather"]["covered by a row with the same source and method"])

    def test_check_reports_broken_gather_rows(self):
        broken = copy.deepcopy(self.snapshot)
        gather = broken["gather"]
        gather[0]["src"] = len(broken["npcs"])
        gather[1]["sk"][0] = ["Hunter", "22", 20.0, 0]
        gather[2]["m"] = 0
        gather[3]["zz"] = 1
        gather[4].pop("src", None)
        gather[4].pop("at", None)
        gather[4].pop("out", None)
        gather[5]["sk"][0][0] = "Agility"
        problems = "\n".join(wiki_data.check(broken))
        for expected in ("gather[0].src", "gather[1].sk entry", "gather[2].m is 0", "gather[3] has unknown keys",
                         "gather[4] has neither products nor a source npc", "gather[5] is a Agility row"):
            self.assertIn(expected, problems)


class ShopRulesCoverageTest(unittest.TestCase):
    """The bundled snapshot against tools/shop-rules.json: no unreviewed discount, no unreviewed untradeable seller."""

    @classmethod
    def setUpClass(cls):
        import gzip
        root = pathlib.Path(__file__).resolve().parents[1]
        resource = root / "src" / "main" / "resources" / "com" / "fieldguide" / "field-guide-data.json.gz"
        cls.snapshot = json.loads(gzip.decompress(resource.read_bytes()).decode("utf-8"))
        cls.rules = wiki_data.load_rules()

    def test_every_stock_note_has_a_rule(self):
        unreviewed = [r["why"] for r in self.snapshot["reqs"] if r["k"] == "unknown" and r["why"].endswith(
            "(not reviewed)")]
        self.assertEqual([], unreviewed)

    def test_every_seller_of_an_untradeable_has_a_rule(self):
        items, shops = self.snapshot["items"], self.snapshot["shops"]
        sellers = {shops[row[0]]["p"] for row in self.snapshot["stock"]
                   if items[row[1]].get("t") == 0 and items[row[1]].get("ids")}
        self.assertEqual([], sorted(sellers - set(self.rules)))

    def test_every_rule_names_its_wiki_source(self):
        for seller, rule in self.rules.items():
            self.assertTrue(rule.get("wiki", "").startswith("https://oldschool.runescape.wiki/"), seller)
            self.assertTrue(rule.get("quote"), seller)


class CuratedUsesTest(unittest.TestCase):
    """tools/item-uses.json: written to every record of its page, and loud about pages and lines it can't use."""

    WIKI = "https://oldschool.runescape.wiki/w/Rune_scimitar"

    def build(self, uses):
        return wiki_data.build(fixture(), "2026-11-24T12:00:00Z", uses=uses)[0]

    def test_lines_go_on_the_page_records_only(self):
        snapshot = self.build({"Rune scimitar": {"uses": [["Combat", "A sword."]], "wiki": self.WIKI}})
        noted = [item for item in snapshot["items"] if "use" in item]
        self.assertEqual(["Rune scimitar"], [item["p"] for item in noted])
        self.assertEqual([["Combat", "A sword."]], noted[0]["use"])
        self.assertEqual([], wiki_data.check(snapshot))

    def test_no_uses_means_no_key(self):
        self.assertFalse(any("use" in item for item in self.build(None)["items"]))

    def test_unknown_pages_and_bad_lines_fail(self):
        for uses in ({"No such page": {"uses": [["Combat", "A sword."]], "wiki": self.WIKI}},
                     {"Rune scimitar": {"uses": [["Combat"]], "wiki": self.WIKI}},
                     {"Rune scimitar": {"uses": [["A lead far too long to show", "A sword."]], "wiki": self.WIKI}},
                     {"Rune scimitar": {"uses": [["Combat", "A sword."]]}}):
            with self.assertRaises(ValueError):
                self.build(uses)

    def test_check_reports_a_malformed_use(self):
        snapshot = self.build(None)
        snapshot["items"][0]["use"] = [["Combat"]]
        self.assertTrue(any(".use " in p for p in wiki_data.check(snapshot)))


class BundledUsesTest(unittest.TestCase):
    """The bundled snapshot carries every curated note in tools/item-uses.json."""

    def test_every_note_is_in_the_snapshot(self):
        import gzip
        root = pathlib.Path(__file__).resolve().parents[1]
        resource = root / "src" / "main" / "resources" / "com" / "fieldguide" / "field-guide-data.json.gz"
        items = json.loads(gzip.decompress(resource.read_bytes()).decode("utf-8"))["items"]
        bundled = {item["p"]: item["use"] for item in items if "use" in item}
        curated = {page: entry["uses"] for page, entry in wiki_data.load_uses().items()}
        self.assertEqual(curated, bundled)


if __name__ == "__main__":
    unittest.main()
