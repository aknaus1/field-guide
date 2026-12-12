package com.fieldguide;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import org.junit.BeforeClass;
import org.junit.Test;

/** Checks the loader against the real bundled snapshot. */
public class GuideDataTest
{
	private static final Gson GSON = new Gson();
	private static GuideData data;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(GSON);
	}

	private static int item(int gameId)
	{
		int index = data.itemForId(gameId);
		assertTrue("no item for id " + gameId, index >= 0);
		return index;
	}

	private static int npcNamed(String name)
	{
		for (int i = 0; i < data.npcs.length; i++)
		{
			if (data.npcs[i].name.equals(name) && name.equals(data.npcs[i].page))
			{
				return i;
			}
		}
		throw new AssertionError("no npc page " + name);
	}

	@Test
	public void recordCounts()
	{
		assertEquals(16004, data.items.length);
		assertEquals(7108, data.npcs.length);
		assertEquals(593, data.shops.length);
		assertEquals(4835, data.stock.length);
		assertEquals(4143, data.buys.length);
		assertEquals(5917, data.recipes.length);
		assertEquals(40059, data.drops.length);
		assertEquals(635, data.gather.length);
		assertEquals(558, Arrays.stream(data.npcs).filter(n -> n.image != null).count());
		assertNotNull(data.generated);
	}

	@Test
	public void groundPickupsHaveCoordinatesAndKeepVariantsSeparate()
	{
		int pages = 0;
		int sites = 0;
		for (GuideData.Item item : data.items)
		{
			if (item.locations == null)
			{
				continue;
			}
			pages++;
			assertNull(item.version);
			assertEquals(1, item.ids.length);
			for (GuideData.Location site : item.locations)
			{
				sites++;
				assertTrue(site.hasPoints());
				assertNotNull(site.name);
				assertNotNull(site.region);
				assertNull(site.spawns);
				assertNull(site.dropVersions);
			}
		}
		assertEquals(99, pages);
		assertEquals(733, sites);
		GuideData.Location manor = Arrays.stream(data.items[item(952)].locations)
			.filter(l -> "Near Draynor Manor".equals(l.name)).findFirst().orElseThrow();
		assertEquals("Misthalin", manor.region);
		assertEquals(Integer.valueOf(0), manor.plane);
		assertArrayEquals(new int[]{3120, 3359}, manor.points[0]);
		assertNull(data.items[item(1965)].locations); // Cabbage fields are not loose-item pickups.
	}

	@Test
	public void npcsWithoutGameIdsCarryTheWikiPicture()
	{
		GuideData.Npc kebbit = data.npcs[npcNamed("Razor-backed kebbit")];
		assertNotNull(kebbit.image);
		assertEquals(NpcIcons.WIDTH, NpcIcons.bundled(kebbit.image).getWidth());
		assertNull("an NPC with a game model gets none", data.npcs[npcNamed("Wild kebbit")].image);
	}

	@Test
	public void rawLobsterIsCaughtWithALobsterPot()
	{
		int lobster = item(377);
		assertEquals(1, data.itemGathering[lobster].length);
		GuideData.Gather g = data.gather[data.itemGathering[lobster][0]];
		assertEquals("Fishing", g.skill());
		assertEquals(40, g.level());
		assertEquals(90.0, g.xp(), 0.0);
		assertEquals("Lobster pot", g.tool);
		// The spot's drop version names the fishing option.
		assertEquals("Cage", g.dropVersion);
		assertEquals("Fishing spot (cage, harpoon)", data.npcs[g.source].page);
		assertArrayEquals(new int[]{lobster}, g.products);
		assertEquals(0, g.members);
		assertTrue(Arrays.stream(data.npcGathering[g.source]).anyMatch(row -> data.gather[row] == g));
	}

	@Test
	public void crimsonSwiftIsCaughtWithABirdSnare()
	{
		int swift = npcNamed("Crimson swift");
		assertEquals(1, data.npcGathering[swift].length);
		GuideData.Gather g = data.gather[data.npcGathering[swift][0]];
		assertEquals("Hunter", g.skill());
		assertEquals(1, g.level());
		assertEquals(34.0, g.xp(), 0.0);
		assertEquals("Bird snare", g.tool);
		assertEquals(1, g.members);
		assertNull(g.materials);
		// Its products are its Always hunter drops, so Red feather's page links back to it.
		assertArrayEquals(new int[]{item(526), item(9978), item(10088)}, g.products);
		assertTrue(Arrays.stream(data.itemGathering[item(10088)]).anyMatch(row -> data.gather[row] == g));
	}

	@Test
	public void snapshotWithoutGatherReadsAsNone() throws IOException
	{
		String json = "{\"schema\":2,\"items\":[],\"npcs\":[],\"shops\":[],\"recipes\":[],\"stock\":[],"
			+ "\"reqs\":[],\"drops\":[]}";
		GuideData data = GuideData.read(GSON, new StringReader(json));
		assertEquals(0, data.gather.length);
		assertEquals(0, data.buys.length);
	}

	private int shop(String name)
	{
		for (int i = 0; i < data.shops.length; i++)
		{
			if (data.shops[i].name.equals(name))
			{
				return i;
			}
		}
		throw new AssertionError("no shop " + name);
	}

	private GuideData.Buy buy(String shop, int id)
	{
		int s = shop(shop);
		return Arrays.stream(data.buys).filter(b -> b.shop == s && b.item == item(id)).findFirst()
			.orElseThrow(() -> new AssertionError(shop + " doesn't buy " + id));
	}

	@Test
	public void shopsSayWhatTheyPay()
	{
		// Grum buys ruby rings (1641) it doesn't stock, and Lunderwin buys cabbages (1965) and sells nothing.
		GuideData.Buy ring = buy("Grum's Gold Exchange.", 1641);
		assertEquals(1417, ring.pay);
		assertEquals("Coins", data.items[ring.currency].name);
		assertEquals(20, ring.delta, 0.0);
		assertEquals(100, buy("Lunderwin", 1965).pay);
		assertEquals(0, data.shopStock[shop("Lunderwin")].length);
		// A general store buys anything at 40% of its value, 3% less per one it holds; a specialty shop doesn't.
		assertArrayEquals(new int[]{400, 30}, data.shops[shop("Lumbridge General Store")].gen);
		assertNull(data.shops[shop("Bob's Brilliant Axes.")].gen);
	}

	@Test
	public void rewardShopsTheWikiCallsCoinsAreNot()
	{
		// The Wiki lists Mixology Rewards in Coins; tools/shop-rules.json sets its resin, which isn't an item.
		int mixology = shop("Mixology Rewards");
		assertTrue(data.shopStock[mixology].length > 0);
		for (int row : data.shopStock[mixology])
		{
			assertEquals(-1, data.stock[row].currency);
			assertTrue(data.stock[row].notes.startsWith("Mox, aga and lye resin"));
		}
		assertTrue(Arrays.stream(data.buys).noneMatch(b -> b.shop == mixology));
	}

	@Test
	public void everyDropRowHasTenFields() throws IOException
	{
		// Read independently of the loader, which rejects rows of any other length.
		try (Reader reader = new InputStreamReader(new GZIPInputStream(
			GuideDataTest.class.getResourceAsStream(GuideData.RESOURCE)), StandardCharsets.UTF_8))
		{
			JsonObject root = GSON.fromJson(reader, JsonObject.class);
			JsonArray drops = root.getAsJsonArray("drops");
			assertEquals(40059, drops.size());
			for (JsonElement row : drops)
			{
				assertEquals(row.toString(), 10, row.getAsJsonArray().size());
			}
			for (JsonElement row : root.getAsJsonArray("stock"))
			{
				assertEquals(row.toString(), 8, row.getAsJsonArray().size());
			}
			for (JsonElement row : root.getAsJsonArray("buys"))
			{
				assertEquals(row.toString(), 5, row.getAsJsonArray().size());
			}
		}
	}

	@Test
	public void rejectsOtherSchemasAndShortRows()
	{
		String tables = "\"items\":[],\"npcs\":[],\"shops\":[],\"recipes\":[],\"stock\":[],\"reqs\":[]";
		assertUnreadable("{\"schema\":1," + tables + ",\"drops\":[]}");
		assertUnreadable("{\"schema\":2," + tables + ",\"drops\":[[0,0,1,1,\"Always\",1.0,1,0,\"\"]]}");
		assertUnreadable("{\"schema\":2," + tables + ",\"drops\":[[0,0,1,1,\"Always\",1.0,1,0,\"\",\"\",\"x\"]]}");
		assertUnreadable("{\"schema\":2," + tables + "}");
		// A schema 2 snapshot has requirements, and stock rows carry their offers.
		assertUnreadable("{\"schema\":2,\"items\":[],\"npcs\":[],\"shops\":[],\"recipes\":[],\"stock\":[],\"drops\":[]}");
		assertUnreadable("{\"schema\":2," + tables.replace("\"stock\":[]", "\"stock\":[[0,0,1,0,1,0,\"\"]]")
			+ ",\"drops\":[]}");
	}

	private static void assertUnreadable(String json)
	{
		try
		{
			GuideData.read(GSON, new StringReader(json));
			fail("read " + json);
		}
		catch (IOException expected)
		{
			// rejected, as it should be
		}
	}

	@Test
	public void vorkathDropsCarryAVersion()
	{
		int vorkath = npcNamed("Vorkath");
		int[] rows = data.npcDrops[vorkath];
		assertTrue(rows.length > 50);
		Set<String> versions = new HashSet<>();
		for (int row : rows)
		{
			assertEquals(vorkath, data.drops[row].npc);
			assertFalse(data.drops[row].version.isEmpty());
			versions.add(data.drops[row].version);
		}
		assertEquals(Set.of("Post-quest"), versions);
		// Vorkath's one location has no dv: its drop version matches a ver[] name instead.
		assertTrue(Arrays.stream(data.npcs[vorkath].versions).anyMatch(v -> "Post-quest".equals(v.name)));
		assertTrue(Arrays.stream(data.npcs[vorkath].locations).allMatch(l -> l.dropVersions == null));
	}

	@Test
	public void vorkathHasCombatStats()
	{
		GuideData.Version[] versions = data.npcs[npcNamed("Vorkath")].versions;
		GuideData.Version postQuest = Arrays.stream(versions)
			.filter(v -> "Post-quest".equals(v.name)).findFirst().orElseThrow(AssertionError::new);
		assertEquals(Integer.valueOf(732), postQuest.combat);
		GuideData.Stats st = postQuest.stats;
		assertNotNull(st);
		assertEquals(Integer.valueOf(560), st.attack);
		assertEquals(Integer.valueOf(308), st.strength);
		assertEquals(Integer.valueOf(214), st.defence);
		assertEquals(Integer.valueOf(150), st.magic);
		assertEquals(Integer.valueOf(308), st.ranged);
		assertTrue(st.maxHit, st.maxHit.startsWith("30 (Magic), 32 (Ranged), 32 (Melee)"));
		assertEquals(Integer.valueOf(5), st.speed);
		assertEquals(0, st.aggressive);
		assertEquals(1, st.poisonous);
		assertEquals("Yes (venom)", st.poisonousNote);
		assertEquals(1, st.venomImmune);
		assertEquals(1, st.cannonImmune);
		assertEquals(Integer.valueOf(56), st.magicDamageBonus);
		assertEquals(Integer.valueOf(240), st.magicDefence);
		assertEquals(Integer.valueOf(26), st.heavyRangedDefence);
		assertEquals("Fire", st.elementalWeakness);
		assertEquals(Integer.valueOf(40), st.elementalWeaknessPercent);
		assertEquals(Double.valueOf(750), st.slayerXp);
		assertEquals(Integer.valueOf(7), st.size);
		// Vorkath's infobox_npc version has no stats.
		assertTrue(Arrays.stream(versions).anyMatch(v -> v.name == null && v.stats == null));
	}

	@Test
	public void locationDropVersionsNameDropVersions()
	{
		// Goblin's dv lists are comma-separated without spaces ("Drop table 1,Drop table 2").
		int goblin = npcNamed("Goblin");
		Set<String> dropVersions = new HashSet<>();
		for (int row : data.npcDrops[goblin])
		{
			dropVersions.add(data.drops[row].version);
		}
		int parts = 0;
		for (GuideData.Location location : data.npcs[goblin].locations)
		{
			if (location.dropVersions != null)
			{
				for (String part : location.dropVersions.split(","))
				{
					assertTrue(part, dropVersions.contains(part.trim()));
					parts++;
				}
			}
		}
		assertTrue(parts > 10);
	}

	@Test
	public void abyssalWhipHasEquipmentStats()
	{
		GuideData.Item whip = data.items[item(4151)];
		assertEquals("Abyssal whip", whip.name);
		assertEquals(Integer.valueOf(120001), whip.value);
		assertEquals(Integer.valueOf(72000), whip.highAlch);
		assertEquals(Integer.valueOf(70), whip.buyLimit);
		assertEquals(1, whip.members);
		GuideData.Equipment eq = whip.equipment;
		assertNotNull(eq);
		assertEquals("weapon", eq.slot);
		assertArrayEquals(new int[]{0, 82, 0, 0, 0}, eq.attack);
		assertArrayEquals(new int[]{0, 0, 0, 0, 0}, eq.defence);
		assertEquals(82, eq.strength);
		assertEquals(Integer.valueOf(4), eq.speed);
		assertEquals("1", eq.range);
		assertEquals("Whip", eq.style);
	}

	@Test
	public void interfacePicturesNothingUsesAreLeftOut()
	{
		long kebbits = Arrays.stream(data.items).filter(i -> "Kebbit (interface item)".equals(i.page)).count();
		assertEquals("the Hunter guide's kebbit pictures", 0, kebbits);
		long furniture = Arrays.stream(data.items).filter(i -> i.page != null && i.page.endsWith("(interface item)")).count();
		assertEquals("Construction furniture recipes still make theirs", 287, furniture);
	}

	@Test
	public void missingValuesStayMissing()
	{
		GuideData.Item stub = data.items[15691];
		assertEquals(1, stub.stub);
		assertNull(stub.ids);
		assertEquals(-1, stub.iconId());
		assertNull(stub.value);
		GuideData.Item gland = data.items[107];
		assertEquals("Abyssal gland", gland.name);
		assertNull(gland.value);
		// Equipment without an attack speed (armour) has none, not 0.
		assertNull(data.items[item(1163)].equipment.speed);
	}

	@Test
	public void reverseIndexes()
	{
		int bronzeBar = item(2349);
		assertEquals(3, data.itemStock[bronzeBar].length);
		assertEquals(3, data.itemMadeBy[bronzeBar].length);
		assertEquals(38, data.itemUsedIn[bronzeBar].length);
		assertEquals(15, data.itemDrops[bronzeBar].length);
		for (int row : data.itemMadeBy[bronzeBar])
		{
			assertEquals(bronzeBar, data.recipes[row].outputItem());
		}
		int hammer = item(2347);
		assertEquals(61, data.itemStock[hammer].length);
		assertEquals(960, data.itemUsedIn[hammer].length);
		assertEquals(2039, data.itemDrops[item(995)].length);

		int shop = data.stock[data.itemStock[hammer][0]].shop;
		assertTrue(Arrays.stream(data.shopStock[shop]).anyMatch(row -> data.stock[row].item == hammer));
		Integer owner = data.shops[0].owner;
		assertNotNull(owner);
		assertTrue(Arrays.stream(data.npcShops[owner]).anyMatch(s -> s == 0));
	}

	@Test
	public void usedInListsARecipeOnce()
	{
		// An item that is both a material and a tool of one recipe.
		for (int r = 0; r < data.recipes.length; r++)
		{
			GuideData.Recipe recipe = data.recipes[r];
			if (recipe.tools == null)
			{
				continue;
			}
			for (int tool : recipe.tools)
			{
				int row = r;
				if (Arrays.stream(recipe.materials).anyMatch(m -> (int) m[0] == tool))
				{
					assertEquals(1, Arrays.stream(data.itemUsedIn[tool]).filter(x -> x == row).count());
					return;
				}
			}
		}
		fail("no recipe uses an item as both material and tool");
	}

	@Test
	public void npcIds()
	{
		int vorkath = npcNamed("Vorkath");
		assertEquals(vorkath, data.npcFor(8061, "Vorkath"));
		assertEquals(vorkath, data.npcFor(-5, "vorkath"));
		assertEquals(-1, data.npcFor(-5, "No such npc"));
		// 5644 belongs to both "Head" and "Swamp creature": the in-game name breaks the tie.
		assertEquals("Swamp creature", data.npcs[data.npcFor(5644, "Swamp creature")].name);
		assertEquals("Head", data.npcs[data.npcFor(5644, "Head")].name);
	}

	@Test
	public void itemIdsFallBackToNames()
	{
		int whip = item(4151);
		// A known id wins over the name; an unknown id (a new item, say) falls back to the name.
		assertEquals(whip, data.itemFor(4151, "Something else"));
		assertEquals(whip, data.itemFor(999999, "ABYSSAL WHIP"));
		assertEquals(-1, data.itemFor(999999, "No such item"));
		assertEquals(-1, data.itemFor(999999, null));
		// Noted ids are made canonical in the client (ItemManager.canonicalize), not here.
		assertEquals(-1, data.itemForId(4152));
	}

	@Test
	public void searchRanksExactThenPrefixThenSubstring()
	{
		List<GuideData.Ref> hits = data.search("  Abyssal WHIP ", 50);
		assertFalse(hits.get(0).npc);
		assertEquals("Abyssal whip", data.items[hits.get(0).index].name);
		assertTrue(hits.stream().anyMatch(h -> data.items[h.index].name.startsWith("Abyssal whip (")));

		List<GuideData.Ref> vorkath = data.search("vorkath", 100);
		assertTrue(vorkath.stream().anyMatch(h -> h.npc && "Vorkath".equals(data.npcs[h.index].name)));
		assertTrue(vorkath.stream().anyMatch(h -> !h.npc));

		assertEquals(5, data.search("e", 5).size());
		assertTrue(data.search("   ", 5).isEmpty());
	}

	private static String label(int gameId)
	{
		return data.items[item(gameId)].label();
	}

	@Test
	public void labelsSayEachThingOnce()
	{
		// NPCs too: "Abyssal leech (The Scar)", not "Abyssal leech (Abyssal leech (The Scar))".
		assertTrue(Arrays.stream(data.npcs).anyMatch(n -> "Abyssal leech (The Scar)".equals(n.label())));
		assertTrue(Arrays.stream(data.npcs).noneMatch(n -> n.label().contains("(" + n.name + " (")));
		// A page that extends the name adds only its tail, not "Elven top (Elven top (white vest))".
		assertEquals("Elven top (white vest)", label(24027));
		assertEquals("Elven top (white)", label(24015));
		assertEquals("Rocking chair (flatpack)", label(8500));
		assertEquals("Abyssal whip (Last Man Standing)", label(20405));
		// A version the name already says is left off, in brackets or not.
		assertEquals("Tumeken's shadow (uncharged)", label(27277));
		assertEquals("Black mask (10) (i)", label(11774));
		assertEquals("Amulet of glory(4)", label(1712));
		assertEquals("Abyssal lantern (normal logs)", label(26824));
		assertEquals("Accordion", label(31365));
		// A version that only starts a word of the name still shows.
		assertEquals("Greyhound (Grey)", label(34457));
		// A version and a page tail both show, version first: these two lamps differ by the tail alone.
		assertEquals("Antique lamp (Shield of Arrav) (Varrock Museum)", label(11186));
		assertEquals("Antique lamp (Shield of Arrav)", label(34755));
		// A page that doesn't extend the name shows whole; one that only shares its first letters isn't a tail
		// (Tile's page is "Tiles (Rogues' Den)").
		assertEquals("Feather (Wimpy feather)", label(11525));
		assertEquals("Tile (Correct)", label(5568));
		assertEquals("Abyssal whip", label(4151));
		// Shorter labels tell more records apart, not fewer (the old rule gave 15486 different labels).
		assertEquals(15773, Arrays.stream(data.items).map(GuideData.Item::label).distinct().count());
	}

	@Test
	public void labelKeepsAVersionsInnerBrackets()
	{
		GuideData.Item item = new GuideData.Item();
		item.name = "Thing";
		item.page = "Thing";
		item.version = "(a) (b)";
		assertEquals("Thing ((a) (b))", item.label());
		item.version = "(2)";
		assertEquals("Thing (2)", item.label());
	}
}
