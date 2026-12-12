package com.fieldguide;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * The bundled OSRS Wiki snapshot (see docs/snapshot-format.md), read once into arrays, with the
 * reverse indexes and id maps the pages need. Records refer to each other by array index.
 */
final class GuideData
{
	static final String RESOURCE = "/com/fieldguide/field-guide-data.json.gz";
	static final int SCHEMA = 2;

	/** Drop flag bits. */
	static final int RARE_DROP_TABLE = 1;
	static final int APPROXIMATE = 2;
	static final int NOTED = 4;

	/** Stock values that aren't a count. */
	static final int INFINITE = -1;
	static final int UNKNOWN = -2;

	static final class Item
	{
		@SerializedName("n")
		String name;
		@SerializedName("p")
		String page;
		@SerializedName("v")
		String version;
		int[] ids;
		@SerializedName("m")
		int members;
		@SerializedName("ex")
		String examine;
		@SerializedName("val")
		Integer value;
		@SerializedName("ha")
		Integer highAlch;
		@SerializedName("w")
		Double weight;
		@SerializedName("t")
		int tradeable;
		@SerializedName("bl")
		Integer buyLimit;
		@SerializedName("eq")
		Equipment equipment;
		/** Curated lines saying what the item is for, each {lead, text}; null for most items. */
		@SerializedName("use")
		String[][] notes;
		/** Static ground pickup sites, absent on most pages and in older snapshots. */
		@SerializedName("loc")
		Location[] locations;
		int stub;

		/** The game item id for icons, or -1 for records without ids (stubs and some infobox items). */
		int iconId()
		{
			return ids == null || ids.length == 0 ? -1 : ids[0];
		}

		/**
		 * The name, told apart from the other records that share it, without saying anything twice: a Wiki page
		 * that extends the name adds its tail ("Elven top (white vest)", not "Elven top (Elven top (white vest))"),
		 * a version goes in brackets before that tail unless the name or tail already says it ("Tumeken's shadow
		 * (uncharged)", "Black mask (10) (i)"), and any other page goes in brackets ("Feather (Wimpy feather)").
		 */
		String label()
		{
			String tail = extendsName(name, page) ? page.substring(name.length()) : "";
			if (version == null)
			{
				return tail.isEmpty() && page != null && !page.equals(name) ? name + " (" + page + ")" : name + tail;
			}
			String v = unwrap(version);
			return v.isEmpty() || hasWord(name + tail, v) ? name + tail : name + " (" + v + ")" + tail;
		}

		/** The text without the brackets some versions carry ("(10)" is 10, but "(a) (b)" stays whole). */
		private static String unwrap(String text)
		{
			String s = text.trim();
			String inner = s.length() >= 2 && s.charAt(0) == '(' && s.charAt(s.length() - 1) == ')'
				? s.substring(1, s.length() - 1) : null;
			return inner == null || inner.indexOf('(') >= 0 || inner.indexOf(')') >= 0 ? s : inner.trim();
		}

		/** Whether {@code word} is in {@code text}, any case, not inside a longer word ("Grey" isn't in "Greyhound"). */
		private static boolean hasWord(String text, String word)
		{
			int n = word.length();
			for (int i = 0; i + n <= text.length(); i++)
			{
				if (text.regionMatches(true, i, word, 0, n)
					&& (i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1)))
					&& (i + n == text.length() || !Character.isLetterOrDigit(text.charAt(i + n))))
				{
					return true;
				}
			}
			return false;
		}
	}

	static final class Equipment
	{
		String slot;
		/** Stab, slash, crush, magic, ranged. */
		@SerializedName("ab")
		int[] attack;
		@SerializedName("db")
		int[] defence;
		@SerializedName("str")
		int strength;
		@SerializedName("rstr")
		int rangedStrength;
		@SerializedName("mdmg")
		double magicDamage;
		@SerializedName("pray")
		int prayer;
		@SerializedName("spd")
		Integer speed;
		@SerializedName("rng")
		String range;
		String style;
	}

	static final class Npc
	{
		@SerializedName("n")
		String name;
		@SerializedName("p")
		String page;
		/** "npc", or "other" for drop sources that aren't NPCs (chests, caskets, minigames). */
		@SerializedName("k")
		String kind;
		@SerializedName("m")
		int members;
		@SerializedName("ex")
		String examine;
		@SerializedName("ver")
		Version[] versions;
		@SerializedName("loc")
		Location[] locations;
		/** The Wiki's picture as a base64 PNG, for an NPC with no game id (so no model the client can draw). */
		@SerializedName("img")
		String image;

		boolean isOther()
		{
			return "other".equals(kind);
		}

		/** As an item's: a page that extends the name adds its tail ("Abyssal leech (The Scar)"). */
		String label()
		{
			return extendsName(name, page) ? name + page.substring(name.length())
				: page != null && !page.equals(name) ? name + " (" + page + ")" : name;
		}

		/** The version that explains a search hit when the NPC's own label doesn't match. */
		Version matchingVersion(String query)
		{
			String q = key(query);
			Version partial = null;
			if (versions != null && !q.isEmpty() && !key(label()).contains(q))
			{
				for (Version version : versions)
				{
					if (version.name == null)
					{
						continue;
					}
					String alias = key(name + " " + version.name);
					if (alias.equals(q) || key(version.name).equals(q))
					{
						return version;
					}
					if (partial == null && alias.contains(q))
					{
						partial = version;
					}
				}
			}
			return partial;
		}
	}

	/** Whether {@code page} is {@code name}, any case, followed by more after a break ("Rocking chair (flatpack)"). */
	private static boolean extendsName(String name, String page)
	{
		int n = name.length();
		return page != null && page.length() > n && page.regionMatches(true, 0, name, 0, n)
			&& !Character.isLetterOrDigit(page.charAt(n));
	}

	static final class Version
	{
		@SerializedName("v")
		String name;
		int[] ids;
		@SerializedName("cb")
		Integer combat;
		@SerializedName("hp")
		Integer hitpoints;
		/** Monster infobox combat stats; null for NPC infoboxes and monsters without stats. */
		@SerializedName("st")
		Stats stats;
	}

	/**
	 * A monster version's combat stats. A null value is blank on the Wiki; flags are 1, or 0 when false or
	 * not stated.
	 */
	static final class Stats
	{
		@SerializedName("atk")
		Integer attack;
		@SerializedName("str")
		Integer strength;
		@SerializedName("def")
		Integer defence;
		@SerializedName("mag")
		Integer magic;
		@SerializedName("rng")
		Integer ranged;
		/** Max hit as the Wiki writes it, e.g. "8" or "30 (Magic), 32 (Melee)". */
		@SerializedName("mh")
		String maxHit;
		/** Attack speed in game ticks. */
		@SerializedName("spd")
		Integer speed;
		/** Attack styles, comma-separated, e.g. "Slash, Magic, Dragonfire". */
		@SerializedName("sty")
		String style;
		@SerializedName("ag")
		int aggressive;
		/** The Wiki's aggressive text when it says more than Yes or No. */
		@SerializedName("agn")
		String aggressiveNote;
		@SerializedName("po")
		int poisonous;
		/** The Wiki's poisonous text when it says more than Yes or No, e.g. "Yes (8)". */
		@SerializedName("pon")
		String poisonousNote;
		@SerializedName("ipo")
		int poisonImmune;
		@SerializedName("ive")
		int venomImmune;
		/** Venom poisons it instead of envenoming it. */
		@SerializedName("vpo")
		int venomPoisons;
		@SerializedName("ica")
		int cannonImmune;
		@SerializedName("ith")
		int thrallImmune;
		/** Aggressive stats: melee accuracy. */
		@SerializedName("aatk")
		Integer attackBonus;
		@SerializedName("astr")
		Integer strengthBonus;
		@SerializedName("amag")
		Integer magicBonus;
		/** Magic damage bonus, percent. */
		@SerializedName("amdmg")
		Integer magicDamageBonus;
		@SerializedName("arng")
		Integer rangedBonus;
		@SerializedName("arstr")
		Integer rangedStrengthBonus;
		@SerializedName("dstab")
		Integer stabDefence;
		@SerializedName("dslash")
		Integer slashDefence;
		@SerializedName("dcrush")
		Integer crushDefence;
		@SerializedName("dmag")
		Integer magicDefence;
		@SerializedName("dlight")
		Integer lightRangedDefence;
		@SerializedName("dstd")
		Integer standardRangedDefence;
		@SerializedName("dheavy")
		Integer heavyRangedDefence;
		/** "Fire", "Earth", "Water" or "Air". */
		@SerializedName("ew")
		String elementalWeakness;
		/** The weakness bonus for spells of that element, percent. */
		@SerializedName("ewp")
		Integer elementalWeaknessPercent;
		@SerializedName("slvl")
		Integer slayerLevel;
		@SerializedName("sxp")
		Double slayerXp;
		@SerializedName("sz")
		Integer size;
		/** Combat XP bonus, percent. */
		@SerializedName("xpb")
		Double xpBonus;
	}

	static final class Location
	{
		String name;
		String region;
		Integer map;
		@SerializedName("pl")
		Integer plane;
		/** [x, y] pairs; null for a location known only by name. */
		@SerializedName("pts")
		int[][] points;
		@SerializedName("m")
		int members;
		/** The drop version(s) this location belongs to, comma-separated; null if none. */
		@SerializedName("dv")
		String dropVersions;
		/** How many spawn there, from the Wiki's location table; null when it isn't known (infobox-only places). */
		@SerializedName("q")
		Integer spawns;

		boolean hasPoints()
		{
			return points != null && points.length > 0 && plane != null;
		}
	}

	static final class Shop
	{
		@SerializedName("n")
		String name;
		@SerializedName("p")
		String page;
		/** The owner NPC's index, or null. */
		Integer owner;
		@SerializedName("m")
		int members;
		Place[] places;
		/** Requirements (indexes into {@link #reqs}) that opening the shop needs, all of them; empty when none. */
		int[] req;
		/**
		 * For a general store, which buys any tradeable item: [rate, delta], what it pays per mille of an item's
		 * value and how far that falls, per mille of value, per item it holds. Null for other shops.
		 */
		int[] gen;
	}

	static final class Place
	{
		String label;
		String region;
		Integer map;
		Integer x;
		Integer y;
		@SerializedName("pl")
		Integer plane;

		boolean hasPoint()
		{
			return x != null && y != null && plane != null;
		}
	}

	static final class Recipe
	{
		/** [item, quantity]. */
		@SerializedName("out")
		double[] output;
		/** [item, quantity] per material. */
		@SerializedName("mat")
		double[][] materials;
		int[] tools;
		@SerializedName("fac")
		String facility;
		/** [skill, level, xp, boostable 0/1] rows, as Gson reads them (String, then Numbers); null when none. */
		@SerializedName("sk")
		Object[][] skillRows;
		Integer ticks;
		@SerializedName("m")
		int members;

		int outputItem()
		{
			return (int) output[0];
		}
	}

	/**
	 * One gathering method (docs/snapshot-format.md, "Gathering methods"): a skill takes products from one
	 * source, such as a hunter creature, fishing spot, rock, tree, pickpocket target or stall.
	 */
	static final class Gather
	{
		/**
		 * [skill, level, xp, boostable 0/1] rows, read like Recipe.skillRows (String, then Numbers); the first is the
		 * gathering skill. Level or xp is -1 when the Wiki gives no single number.
		 */
		@SerializedName("sk")
		Object[][] skillRows;
		/** The xp as the Wiki writes it ("1,950-2,461") when the first row's xp is -1; null otherwise. */
		@SerializedName("xpt")
		String xpText;
		/** Tool or trap text ("Lobster pot", "Bird snare", "Spiked pit"); null when none is needed. */
		String tool;
		/** [item, quantity] per bait or other material used up; null when none. */
		@SerializedName("mat")
		double[][] materials;
		/** The source's npc index; null when the source has no npc record. */
		@SerializedName("src")
		Integer source;
		/** The source's name when it has no npc record ("Sweetgrub Mound"); null otherwise. */
		@SerializedName("at")
		String sourceName;
		/** Item indexes it yields; null when none is known (an impling's loot is in its drops). */
		@SerializedName("out")
		int[] products;
		/** The Wiki's name for this row's method or version ("Barehanded", "Net"); null when none. */
		@SerializedName("v")
		String version;
		/** The source's drop version that yields the products ("Cage", "Harpoon"); null when none. */
		@SerializedName("dv")
		String dropVersion;
		@SerializedName("m")
		int members;

		String skill()
		{
			return (String) skillRows[0][0];
		}

		int level()
		{
			return ((Number) skillRows[0][1]).intValue();
		}

		double xp()
		{
			return ((Number) skillRows[0][2]).doubleValue();
		}
	}

	/**
	 * A shop requirement: a quest, skill level or diary tier the game answers, a combination of others (by index,
	 * always earlier in the table), or one the plugin can't check.
	 */
	static final class Req
	{
		/** quest, skill, diary, count, any, all or unknown. */
		@SerializedName("k")
		String kind;
		/** A RuneLite Quest constant. */
		@SerializedName("q")
		String quest;
		/** A RuneLite Skill constant and the real level it needs. */
		@SerializedName("s")
		String skill;
		@SerializedName("l")
		int level;
		/** A diary region and tier, and the varbit that is 1 once its reward is claimed. */
		@SerializedName("r")
		String region;
		@SerializedName("t")
		String tier;
		@SerializedName("vb")
		int varbit;
		/** How many of {@link #of} a count needs. */
		@SerializedName("n")
		int count;
		int[] of;
		/** What an unknown requirement is. */
		String why;
	}

	/** One stock row: [shop, item, price, currency, stock, delta, notes, offers]. */
	static final class Stock
	{
		int shop;
		int item;
		int price;
		/** An item index, or -1 when the currency isn't an item (its name is then the first part of notes). */
		int currency;
		/** Default stock, or {@link #INFINITE} / {@link #UNKNOWN}. */
		int stock;
		double delta;
		String notes;
		/**
		 * The row's prices and what each needs, as [price, currency, req] with req an index into {@link #reqs} or -1.
		 * The player pays the cheapest one they meet. Empty when the row's own price needs nothing beyond the shop.
		 */
		int[][] offers;
	}

	/**
	 * One row a shop buys: [shop, item, pay, currency, delta]. What it pays at its default stock, which may be 0;
	 * an item the shop won't buy has no row.
	 */
	static final class Buy
	{
		int shop;
		int item;
		int pay;
		/** An item index (Coins, Tokkul, ...). */
		int currency;
		/** How far the pay falls per item the shop holds, per mille of the item's value; 0 when the Wiki gives none. */
		double delta;
	}

	/** One drop row: [npc, item, qtyLow, qtyHigh, rarityText, rarity, rolls, flags, notes, version]. */
	static final class Drop
	{
		int npc;
		int item;
		int quantityLow;
		int quantityHigh;
		String rarityText;
		/** Probability, or -1 when the text isn't a single number. */
		double rarity;
		double rolls;
		int flags;
		String notes;
		/** The source's drop version, "" for the whole page. */
		String version;
	}

	final String generated;
	final Item[] items;
	final Npc[] npcs;
	final Shop[] shops;
	final Stock[] stock;
	final Buy[] buys;
	final Req[] reqs;
	final Recipe[] recipes;
	final Drop[] drops;
	final Gather[] gather;

	/** Reverse indexes, each an array of row indexes per record. */
	final int[][] itemStock;
	final int[][] itemMadeBy;
	final int[][] itemUsedIn;
	final int[][] itemDrops;
	final int[][] npcDrops;
	final int[][] npcShops;
	final int[][] shopStock;
	/** Per item, the buy rows of the shops that pay for it. */
	final int[][] itemBuys;
	/** Per item, the gather rows that yield it. */
	final int[][] itemGathering;
	/** Per npc, the gather rows where it is the source. */
	final int[][] npcGathering;

	private final Map<Integer, Integer> itemById = new HashMap<>();
	private final Map<String, Integer> itemByName = new HashMap<>();
	private final Map<Integer, int[]> npcById = new HashMap<>();
	private final Map<String, Integer> npcByName = new HashMap<>();
	private final String[][] itemKeys;
	private final String[][] npcKeys;

	private GuideData(String generated, Item[] items, Npc[] npcs, Shop[] shops, Stock[] stock, Buy[] buys,
		Req[] reqs, Recipe[] recipes, Drop[] drops, Gather[] gather)
	{
		this.generated = generated;
		this.items = items;
		this.npcs = npcs;
		this.shops = shops;
		this.stock = stock;
		this.buys = buys;
		this.reqs = reqs;
		this.recipes = recipes;
		this.drops = drops;
		this.gather = gather;

		itemStock = index(items.length, stock.length, (row, keys) -> keys.accept(stock[row].item));
		shopStock = index(shops.length, stock.length, (row, keys) -> keys.accept(stock[row].shop));
		itemBuys = index(items.length, buys.length, (row, keys) -> keys.accept(buys[row].item));
		itemMadeBy = index(items.length, recipes.length, (row, keys) -> keys.accept(recipes[row].outputItem()));
		itemUsedIn = index(items.length, recipes.length, (row, keys) ->
		{
			Recipe recipe = recipes[row];
			for (double[] material : recipe.materials)
			{
				keys.accept((int) material[0]);
			}
			if (recipe.tools != null)
			{
				for (int tool : recipe.tools)
				{
					keys.accept(tool);
				}
			}
		});
		itemDrops = index(items.length, drops.length, (row, keys) -> keys.accept(drops[row].item));
		npcDrops = index(npcs.length, drops.length, (row, keys) -> keys.accept(drops[row].npc));
		npcShops = index(npcs.length, shops.length, (row, keys) ->
		{
			if (shops[row].owner != null)
			{
				keys.accept(shops[row].owner);
			}
		});
		itemGathering = index(items.length, gather.length, (row, keys) ->
		{
			if (gather[row].products != null)
			{
				for (int product : gather[row].products)
				{
					keys.accept(product);
				}
			}
		});
		npcGathering = index(npcs.length, gather.length, (row, keys) ->
		{
			if (gather[row].source != null)
			{
				keys.accept(gather[row].source);
			}
		});

		itemKeys = new String[items.length][];
		for (int i = 0; i < items.length; i++)
		{
			Item item = items[i];
			List<String> keys = keys(item.name, item.page, item.label());
			if (item.version != null)
			{
				addKey(keys, item.name + " " + item.version);
				if (item.page != null)
				{
					addKey(keys, item.page + " " + item.version);
				}
			}
			itemKeys[i] = keys.toArray(new String[0]);
			itemByName.putIfAbsent(item.name.toLowerCase(Locale.ROOT), i);
			if (items[i].ids != null)
			{
				for (int id : items[i].ids)
				{
					itemById.putIfAbsent(id, i);
				}
			}
		}
		npcKeys = new String[npcs.length][];
		for (int i = 0; i < npcs.length; i++)
		{
			Npc npc = npcs[i];
			List<String> keys = keys(npc.name, npc.page, npc.label());
			if (!npc.isOther())
			{
				npcByName.putIfAbsent(npc.name.toLowerCase(Locale.ROOT), i);
			}
			if (npc.versions != null)
			{
				for (Version version : npc.versions)
				{
					if (version.name != null)
					{
						addKey(keys, npc.name + " " + version.name);
					}
					for (int id : version.ids == null ? new int[0] : version.ids)
					{
						int[] known = npcById.get(id);
						if (known == null)
						{
							npcById.put(id, new int[]{i});
						}
						else if (known[known.length - 1] != i)
						{
							int[] more = Arrays.copyOf(known, known.length + 1);
							more[known.length] = i;
							npcById.put(id, more);
						}
					}
				}
			}
			npcKeys[i] = keys.toArray(new String[0]);
		}
	}

	/** The item record for a (canonical) game item id, or -1. */
	int itemForId(int itemId)
	{
		return itemById.getOrDefault(itemId, -1);
	}

	/** The item record for a game item id, falling back to the first record with that name; -1 if neither. */
	int itemFor(int itemId, String name)
	{
		int index = itemForId(itemId);
		return index >= 0 || name == null ? index : itemByName.getOrDefault(name.toLowerCase(Locale.ROOT), -1);
	}

	/**
	 * The NPC record for a game NPC id. Several records can share an id; the one whose name matches {@code name}
	 * wins, then the first. An unknown id falls back to the name. -1 when neither matches.
	 */
	int npcFor(int npcId, String name)
	{
		String key = name == null ? "" : name.toLowerCase(Locale.ROOT);
		int[] candidates = npcById.get(npcId);
		if (candidates != null)
		{
			for (int candidate : candidates)
			{
				if (npcs[candidate].name.equalsIgnoreCase(key))
				{
					return candidate;
				}
			}
			return candidates[0];
		}
		return npcByName.getOrDefault(key, -1);
	}

	/** An item or NPC record: a search hit or a page. */
	static final class Ref
	{
		final boolean npc;
		final int index;
		/** The variant matched by this search, before any manual drop-down choice. */
		final Version version;

		Ref(boolean npc, int index)
		{
			this(npc, index, null);
		}

		Ref(boolean npc, int index, Version version)
		{
			this.npc = npc;
			this.index = index;
			this.version = version;
		}
	}

	/** A Wiki title, a displayed label and a typed query can spell the same variant with different separators. */
	private static final Pattern SEPARATORS = Pattern.compile("[()_\\s]+");

	private static String key(String text)
	{
		return SEPARATORS.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
	}

	private static List<String> keys(String name, String page, String label)
	{
		List<String> keys = new ArrayList<>();
		addKey(keys, name);
		if (page != null && !page.equals(name))
		{
			addKey(keys, page);
		}
		if (!label.equals(name) && !label.equals(page))
		{
			addKey(keys, label);
		}
		return keys;
	}

	private static void addKey(List<String> keys, String text)
	{
		String alias = key(text);
		if (!keys.contains(alias))
		{
			keys.add(alias);
		}
	}

	/** Exact names, exact aliases, prefixes, then substrings. Each record appears only in its best tier. */
	List<Ref> search(String query, int limit)
	{
		return search(query, limit, Scope.ALL);
	}

	enum Scope
	{
		ALL, ITEMS, NPCS, DROP_SOURCES
	}

	/** Filter before limiting the hits, so a common item prefix can't hide all matching NPCs. */
	List<Ref> search(String query, int limit, Scope scope)
	{
		String q = key(query);
		List<Ref> hits = new ArrayList<>();
		if (q.isEmpty())
		{
			return hits;
		}
		for (int tier = 0; tier < 4 && hits.size() < limit; tier++)
		{
			if (scope == Scope.ALL || scope == Scope.ITEMS)
			{
				collect(hits, itemKeys, false, q, tier, limit, scope);
			}
			if (scope != Scope.ITEMS)
			{
				collect(hits, npcKeys, true, q, tier, limit, scope);
			}
		}
		return hits;
	}

	private void collect(List<Ref> hits, String[][] keys, boolean npc, String q, int tier, int limit, Scope scope)
	{
		for (int i = 0; i < keys.length && hits.size() < limit; i++)
		{
			if (npc && scope != Scope.ALL && npcs[i].isOther() != (scope == Scope.DROP_SOURCES))
			{
				continue;
			}
			int best = 4;
			for (int j = 0; j < keys[i].length; j++)
			{
				String alias = keys[i][j];
				if (alias.equals(q))
				{
					best = j == 0 ? 0 : 1;
					break;
				}
				if (tier >= 2 && alias.startsWith(q))
				{
					best = 2;
				}
				else if (tier == 3 && best > 3 && alias.contains(q))
				{
					best = 3;
				}
			}
			if (best == tier)
			{
				hits.add(new Ref(npc, i, npc ? npcs[i].matchingVersion(q) : null));
			}
		}
	}

	/** Feeds the record keys of one row to the consumer; used to build reverse indexes. */
	private interface RowKeys
	{
		void keys(int row, IntConsumer keys);
	}

	/** For each of {@code size} records, the rows that name it, in row order, each row once. */
	static int[][] index(int size, int rows, RowKeys rowKeys)
	{
		int[] counts = new int[size];
		int[] last = new int[size];
		Arrays.fill(last, -1);
		for (int row = 0; row < rows; row++)
		{
			int r = row;
			rowKeys.keys(row, key ->
			{
				if (key >= 0 && key < size && last[key] != r)
				{
					last[key] = r;
					counts[key]++;
				}
			});
		}
		int[][] index = new int[size][];
		for (int i = 0; i < size; i++)
		{
			index[i] = new int[counts[i]];
		}
		Arrays.fill(counts, 0);
		Arrays.fill(last, -1);
		for (int row = 0; row < rows; row++)
		{
			int r = row;
			rowKeys.keys(row, key ->
			{
				if (key >= 0 && key < size && last[key] != r)
				{
					last[key] = r;
					index[key][counts[key]++] = r;
				}
			});
		}
		return index;
	}

	/** Reads the bundled snapshot. Call off the client thread: it takes a moment. */
	static GuideData load(Gson gson) throws IOException
	{
		try (InputStream in = GuideData.class.getResourceAsStream(RESOURCE))
		{
			if (in == null)
			{
				throw new IOException("Bundled Wiki data is missing");
			}
			// The resource closes even when its gzip header is bad and the reader is never made.
			try (Reader reader = new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))
			{
				return read(gson, reader);
			}
		}
	}

	/** Reads a snapshot. A wrong schema, a missing table or a malformed row is an IOException. */
	static GuideData read(Gson gson, Reader source) throws IOException
	{
		try
		{
			JsonReader r = gson.newJsonReader(source);
			int schema = 0;
			String generated = null;
			Item[] items = null;
			Npc[] npcs = null;
			Shop[] shops = null;
			Recipe[] recipes = null;
			Gather[] gather = null;
			List<Stock> stock = null;
			List<Buy> buys = null;
			Req[] reqs = null;
			List<Drop> drops = null;
			r.beginObject();
			while (r.hasNext())
			{
				switch (r.nextName())
				{
					case "schema":
						schema = r.nextInt();
						break;
					case "generated":
						generated = r.nextString();
						break;
					case "items":
						items = gson.fromJson(r, Item[].class);
						break;
					case "npcs":
						npcs = gson.fromJson(r, Npc[].class);
						break;
					case "shops":
						shops = gson.fromJson(r, Shop[].class);
						break;
					case "recipes":
						recipes = gson.fromJson(r, Recipe[].class);
						break;
					case "stock":
						stock = rows(r, 8, GuideData::stockRow);
						break;
					case "buys":
						buys = rows(r, 5, GuideData::buyRow);
						break;
					case "reqs":
						reqs = gson.fromJson(r, Req[].class);
						break;
					case "drops":
						drops = rows(r, 10, GuideData::dropRow);
						break;
					case "gather":
						gather = gson.fromJson(r, Gather[].class);
						break;
					default:
						r.skipValue();
				}
			}
			r.endObject();
			if (schema != SCHEMA)
			{
				throw new IOException("Bundled Wiki data has schema " + schema + ", expected " + SCHEMA);
			}
			if (items == null || npcs == null || shops == null || recipes == null || stock == null || drops == null
				|| reqs == null)
			{
				throw new IOException("Bundled Wiki data is incomplete");
			}
			// An older snapshot without gathering methods or buy rows reads as having none.
			for (Shop shop : shops)
			{
				shop.req = shop.req == null ? new int[0] : shop.req;
			}
			return new GuideData(generated, items, npcs, shops, stock.toArray(new Stock[0]),
				buys == null ? new Buy[0] : buys.toArray(new Buy[0]), reqs, recipes, drops.toArray(new Drop[0]),
				gather == null ? new Gather[0] : gather);
		}
		catch (RuntimeException e)
		{
			throw new IOException("Bundled Wiki data is unreadable", e);
		}
	}

	private interface RowReader<T>
	{
		T read(JsonReader r) throws IOException;
	}

	/** A table of positional rows, each exactly {@code fields} long. */
	private static <T> List<T> rows(JsonReader r, int fields, RowReader<T> reader) throws IOException
	{
		List<T> rows = new ArrayList<>();
		r.beginArray();
		while (r.hasNext())
		{
			r.beginArray();
			rows.add(reader.read(r));
			if (r.hasNext())
			{
				throw new IOException("Row " + rows.size() + " has more than " + fields + " fields");
			}
			r.endArray();
		}
		r.endArray();
		return rows;
	}

	private static Stock stockRow(JsonReader r) throws IOException
	{
		Stock s = new Stock();
		s.shop = r.nextInt();
		s.item = r.nextInt();
		s.price = r.nextInt();
		s.currency = r.nextInt();
		s.stock = r.nextInt();
		s.delta = r.nextDouble();
		s.notes = r.nextString().intern();
		List<int[]> offers = new ArrayList<>();
		r.beginArray();
		while (r.hasNext())
		{
			r.beginArray();
			offers.add(new int[]{r.nextInt(), r.nextInt(), r.nextInt()});
			r.endArray();
		}
		r.endArray();
		s.offers = offers.toArray(new int[0][]);
		return s;
	}

	private static Buy buyRow(JsonReader r) throws IOException
	{
		Buy b = new Buy();
		b.shop = r.nextInt();
		b.item = r.nextInt();
		b.pay = r.nextInt();
		b.currency = r.nextInt();
		b.delta = r.nextDouble();
		return b;
	}

	private static Drop dropRow(JsonReader r) throws IOException
	{
		Drop d = new Drop();
		d.npc = r.nextInt();
		d.item = r.nextInt();
		d.quantityLow = r.nextInt();
		d.quantityHigh = r.nextInt();
		d.rarityText = r.nextString().intern();
		d.rarity = r.nextDouble();
		d.rolls = r.nextDouble();
		d.flags = r.nextInt();
		d.notes = r.nextString().intern();
		d.version = r.nextString().intern();
		return d;
	}
}
