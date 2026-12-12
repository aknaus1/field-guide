package com.fieldguide;

import com.fieldguide.GuideData.Drop;
import com.fieldguide.GuideData.Equipment;
import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Location;
import com.fieldguide.GuideData.Npc;
import com.fieldguide.GuideData.Place;
import com.fieldguide.GuideData.Recipe;
import com.fieldguide.GuideData.Ref;
import com.fieldguide.GuideData.Shop;
import com.fieldguide.GuideData.Stock;
import com.fieldguide.GuideData.Version;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.LinkBrowser;

/** Builds item and NPC pages out of {@link Section}s. Runs on the EDT. */
final class Pages
{
	/** What pages read from the plugin: the account's membership and the display settings. */
	interface Context
	{
		/** True for a members account, false for free-to-play, null while that isn't known (logged out). */
		Boolean members();

		/** What the account has done that shops ask for: read while logged in, its last login's while logged out. */
		Access access();

		boolean dimMembers();

		int rowsPerPage();

		/** The bookmarked and recent pages, once the snapshot has loaded; null where none are kept. */
		default Bookmarks bookmarks()
		{
			return null;
		}

		/** Calls back on the EDT with the item's Grand Exchange price as RuneLite knows it, or 0 when it has none. */
		void gePrice(int itemId, LongConsumer price);

		/** Whether a Best Gear Setup that can open on a monster (1.1.5 or later) is installed and on. */
		boolean bestSetupInstalled();

		/** Asks Best Gear Setup to open on this monster; {@code level} 0 when unknown. */
		void bestSetup(int npcId, String name, int level);

		/** Whether recipe rows show what a make costs and earns at GE prices. */
		default boolean recipeProfit()
		{
			return true;
		}

		/** Whether shop rows show what flipping them to the GE makes. */
		default boolean flipProfit()
		{
			return true;
		}

		/** Whether Uses shows a high alch that beats selling on the GE. */
		default boolean alchProfit()
		{
			return true;
		}

		/** Whether Money makers leaves out shops that turn the player away. */
		default boolean hideLocked()
		{
			return false;
		}

		/**
		 * Calls back on the EDT, once, with the GE prices of these game ids (each listed once; 0 for none), by id. The
		 * plugin asks for them all in one go; this default asks one at a time.
		 */
		default void gePrices(int[] ids, Consumer<Map<Integer, Long>> prices)
		{
			Map<Integer, Long> got = new HashMap<>();
			if (ids.length == 0)
			{
				prices.accept(got);
			}
			for (int id : ids)
			{
				gePrice(id, price ->
				{
					got.put(id, price);
					if (got.size() == ids.length)
					{
						prices.accept(got);
					}
				});
			}
		}

		/** The settings profit figures follow: GE tax, nature runes, the least profit shown. */
		default Profit profit()
		{
			return Profit.DEFAULT;
		}

		/** The NPC's picture, drawn from its game model once loaded; the placeholder figure until then. EDT. */
		default JLabel npcIcon(GuideData.Npc npc)
		{
			return Ui.npcIcon();
		}
	}

	static final String WIKI = "https://oldschool.runescape.wiki/w/";
	static final String ALL_REGIONS = "All regions";
	static final String UNKNOWN_REGION = "Unknown";
	private static final String[] COMBAT_TYPES = {"Stab", "Slash", "Crush", "Magic", "Ranged"};
	private static final String DOT = " · ";
	private static final String LOADING = "Loading prices…";
	/** How long travel times must pause before a list sorted by them sorts again, in milliseconds. */
	private static final int SETTLE_MS = 150;
	/** The Money makers section's title, which the start page also uses to keep it closed. */
	static final String MONEY_MAKERS = "Money makers";
	static final String PLANNERS = "Planning tools";

	private final GuideData data;
	private final ItemManager itemManager;
	private final Routing.Router router;
	private final Consumer<Ref> open;
	private final Context context;
	private final ItemUses uses;
	private final Planning planning;
	private final SkillBrowser browser;
	private final EquipmentCompare compare;
	private final CurrencyShops currencyShops;
	private final ItemVersions versions;
	private final GatheringUses gatheringUses;
	private final Section.View shoppingView = new Section.View();
	private final Section.View stopsView = new Section.View();
	/** The sections of the page being built, and which are open. */
	private Section.Group group = new Section.Group();
	/** The last page asked for: built again for the same visit, it keeps its open sections. */
	private Ref shown;
	/** GE prices by game id that recipe and shop stock rows got on this page, so rows built again fill at once. */
	private final Map<Integer, Long> gePrices = new HashMap<>();
	/** Money makers: the mode last picked, where its list was left, and the GE prices it got, by game id. */
	private int moneyMode;
	private int moneyOrder;
	private String moneyBudget = "";
	/** Counts Money makers loads, so only the latest one's answer fills the list. */
	private int moneyLoads;
	private final Section.View moneyView = new Section.View();
	private final Map<Integer, Long> moneyPrices = new HashMap<>();
	/** The skills (as {@link Access#skillKey}) whose levels the shown page has checked, so other level-ups leave it be. */
	private final Set<String> checked = new HashSet<>();

	Pages(GuideData data, ItemManager itemManager, Routing.Router router, Consumer<Ref> open, Context context)
	{
		this.data = data;
		this.itemManager = itemManager;
		this.router = router;
		this.open = open;
		this.context = context;
		uses = new ItemUses(data);
		planning = new Planning(data, context, open);
		browser = new SkillBrowser(data, context, open, this::prices);
		compare = new EquipmentCompare(data, context, open);
		currencyShops = new CurrencyShops(data, context, open);
		versions = new ItemVersions(data, context, open);
		gatheringUses = new GatheringUses(data, context, open);
	}

	/** A page with its top section open; the same visit built again (a setting changed) keeps its open sections. */
	JPanel page(Ref ref)
	{
		return page(ref, ref == shown ? group : null);
	}

	/**
	 * A page; given the {@link #group()} of an earlier build of it (Back to it, a setting changed), with the same
	 * sections open and each list at the page and filter it was left at.
	 */
	JPanel page(Ref ref, Section.Group before)
	{
		group = before == null ? new Section.Group() : before.again();
		shown = ref;
		gePrices.clear();
		checked.clear();
		return arrange(ref.npc ? npc(ref.index) : item(ref.index));
	}

	/** The sections of the page last built, which keep how the player leaves them. */
	Section.Group group()
	{
		return group;
	}

	/** Whether the shown page checked the level of any of these skills (as {@link Access#skillKey}). */
	boolean checked(Set<String> skills)
	{
		return !Collections.disjoint(checked, skills);
	}

	/** {@link Access#levelsShort}, noting the skills checked. */
	private String[] levelsShort(Object[][] rows, Access access)
	{
		for (Object[] row : rows == null ? new Object[0][] : rows)
		{
			checked.add(Access.skillKey((String) row[0]));
		}
		return access.levelsShort(rows);
	}

	/**
	 * Takes the empty sections out (the list layout would keep a gap for a hidden one) and moves the sections with a
	 * single row, which start open, up under the header card. Otherwise page order is kept.
	 */
	private static JPanel arrange(JPanel page)
	{
		List<Component> top = new ArrayList<>();
		List<Component> pinned = new ArrayList<>();
		List<Component> rest = new ArrayList<>();
		for (Component part : page.getComponents())
		{
			if (part.isVisible())
			{
				(!(part instanceof Section) ? top : ((Section<?>) part).single() ? pinned : rest).add(part);
			}
		}
		page.removeAll();
		for (List<Component> parts : List.of(top, pinned, rest))
		{
			parts.forEach(page::add);
		}
		return page;
	}

	/** Whether a members-only row is faded: for a known free-to-play account, with the option on. */
	private boolean fade(int members)
	{
		return members == 1 && context.dimMembers() && Boolean.FALSE.equals(context.members());
	}

	/** Whether members content gets its star: not for a known member, to whom nearly every row would have one. */
	static boolean starred(Context context, int members)
	{
		return members == 1 && !Boolean.TRUE.equals(context.members());
	}

	private JLabel star(JLabel label, int members)
	{
		return Ui.star(label, starred(context, members));
	}

	private <T> Section<T> section(String kind, Supplier<List<T>> rows, Function<T, JComponent> build, String empty)
	{
		return new Section<>(kind, group, context.rowsPerPage(), rows, build, empty);
	}

	/** A section holding one block of content, such as a stats table; it starts open. */
	private JComponent fixed(String kind, Supplier<JComponent> content)
	{
		return new Section<Supplier<JComponent>>(kind, group, 1, () -> List.of(content),
			Supplier::get, "").noCount().refill();
	}

	// Item page

	private JPanel item(int index)
	{
		Item item = data.items[index];
		JPanel page = Ui.list(4);
		List<Object> facts = new ArrayList<>();
		JLabel ge = null;
		if (item.tradeable == 1 && item.iconId() > 0)
		{
			// RuneLite's price must be read on the client thread; it fills in when that answers.
			ge = Ui.label("…", Ui.DIM, true);
			pair(facts, "GE price", ge);
		}
		if (item.value != null)
		{
			pair(facts, "Value", Ui.num(item.value) + " gp");
		}
		if (item.highAlch != null)
		{
			pair(facts, "High alch", Ui.num(item.highAlch) + " gp");
		}
		if (item.weight != null)
		{
			pair(facts, "Weight", Ui.qty(item.weight) + " kg");
		}
		if (item.buyLimit != null)
		{
			pair(facts, "Buy limit", Ui.num(item.buyLimit) + " per 4 hours");
		}
		if (item.stub == 0)
		{
			pair(facts, "Tradeable", item.tradeable == 1 ? "Yes" : "No");
		}
		String kind = item.stub == 1 ? "No Wiki page" : item.members == 1 ? "Members" : "Free-to-play";
		page.add(card(Ui.itemIcon(itemManager, item.iconId()), item.name, item.members,
			item.version == null ? kind : kind + DOT + item.version, item.examine,
			item.stub == 1 || item.page == null ? null : wikiUrl(item.page, item.version), facts));
		if (ge != null)
		{
			JLabel price = ge;
			context.gePrice(item.iconId(), p ->
			{
				price.setText(p > 0 ? Ui.num(p) + " gp" : "–");
				price.setForeground(p > 0 ? Ui.TEXT : Ui.DIM);
				price.setToolTipText(p > 0 ? "Grand Exchange guide price" : "No Grand Exchange price known");
			});
		}
		page.add(planning.addItem(index));
		JComponent summary = uses(item, index);
		if (summary != null)
		{
			page.add(summary);
		}
		if (item.equipment != null)
		{
			page.add(fixed("Equipment bonuses", () -> equipment(index)));
		}
		currencyShops.stock(index).forEach(this::checks);
		page.add(currencyShops.panel(index, group));
		page.add(versions.panel(index, group));
		page.add(shops(index));
		page.add(buyers(index));
		page.add(locations(item.locations == null ? new Location[0] : item.locations, true));
		page.add(gathering(data.itemGathering[index], true));
		gatheringUses.methods(index).forEach(g -> levelsShort(g.skillRows, context.access()));
		page.add(gatheringUses.panel(index, group));
		page.add(recipes("Made by", data.itemMadeBy[index], -1, "No recipe makes this"));
		page.add(recipes("Used in", data.itemUsedIn[index], index, "Not used in any recipe"));
		page.add(droppedBy(index));
		return page;
	}

	/**
	 * What stands out about the item (see {@link ItemUses}), one line each, starting open; null when nothing does. A
	 * high alch line joins other lines only, and for a tradeable item shows once RuneLite's prices say alching beats
	 * selling, so the section never appears late.
	 */
	private JComponent uses(Item item, int index)
	{
		JPanel lines = Ui.list(1);
		for (ItemUses.Use use : uses.of(index))
		{
			lines.add(Ui.row(null, useLabel(use), null));
		}
		Profit settings = context.profit();
		if (lines.getComponentCount() > 0 && context.alchProfit() && ItemUses.alchs(item) && ItemUses.priced(item))
		{
			int rune = settings.nature ? uses.natureRune() : -1;
			// The item's GE price and the nature rune's: 0 when RuneLite has none, -1 until it answers.
			long[] prices = {-1, rune < 0 ? 0 : -1};
			Runnable fill = () ->
			{
				ItemUses.Use use = prices[0] >= 0 && prices[1] >= 0
					? ItemUses.alchProfit(item.highAlch, prices[0], prices[1], settings.selling(item)) : null;
				// The grid keeps a cell for a hidden row, so the row is only added once there is a profit to show.
				if (use != null)
				{
					lines.add(Ui.row(null, useLabel(use), null));
					lines.revalidate();
					lines.repaint();
				}
			};
			context.gePrice(item.iconId(), p ->
			{
				prices[0] = Math.max(0, p);
				fill.run();
			});
			if (rune >= 0)
			{
				context.gePrice(data.items[rune].iconId(), p ->
				{
					prices[1] = Math.max(0, p);
					fill.run();
				});
			}
		}
		return lines.getComponentCount() == 0 ? null : fixed("Uses", () -> lines);
	}

	/** A use line, its lead word in white, wrapping to the row's width. */
	private static JLabel useLabel(ItemUses.Use use)
	{
		// A level range stays on one line.
		JLabel label = Ui.wrapped("<font color='#ffffff'>" + Ui.esc(use.lead) + "</font>"
			+ Ui.esc(use.text).replaceAll("(\\d+–\\d+)", "<nobr>$1</nobr>"), Ui.DIM, Ui.INNER - 10);
		label.setToolTipText(Ui.tip(use.tip));
		return label;
	}

	private JComponent equipment(int index)
	{
		Equipment eq = data.items[index].equipment;
		JPanel table = Ui.list(1);
		table.add(Ui.tableRow(Ui.DIM, "", "Attack", "Defence"));
		for (int i = 0; i < COMBAT_TYPES.length; i++)
		{
			table.add(Ui.tableRow(Ui.TEXT, COMBAT_TYPES[i], signed(eq.attack[i]), signed(eq.defence[i])));
		}
		List<String> bonuses = new ArrayList<>();
		pair(bonuses, "Strength", signed(eq.strength));
		pair(bonuses, "Ranged str", signed(eq.rangedStrength));
		pair(bonuses, "Magic dmg", (eq.magicDamage < 0 ? "" : "+") + Ui.qty(eq.magicDamage) + "%");
		pair(bonuses, "Prayer", signed(eq.prayer));
		List<String> other = new ArrayList<>();
		if (eq.slot != null)
		{
			pair(other, "Slot", eq.slot.isEmpty() ? "" : Character.toUpperCase(eq.slot.charAt(0)) + eq.slot.substring(1));
		}
		if (eq.speed != null)
		{
			pair(other, "Attack speed", eq.speed + " (" + Ui.qty(Math.round(eq.speed * 6) / 10.0) + "s)");
		}
		if (eq.range != null)
		{
			pair(other, "Attack range", eq.range);
		}
		if (eq.style != null)
		{
			pair(other, "Style", eq.style);
		}
		JPanel box = Ui.list(6);
		box.add(table);
		box.add(Ui.pairs(1, bonuses));
		if (!other.isEmpty())
		{
			box.add(Ui.pairs(1, other));
		}
		box.add(compare.panel(index, group.input("compare", index)));
		return box;
	}

	/** One place a shop sells the item: a row in Shops, with its travel time once the section has been open. */
	private static final class ShopRow
	{
		final Stock stock;
		final Shop shop;
		final Place place;
		final WorldPoint point;
		final List<String> regions = new ArrayList<>();
		Trip trip;

		ShopRow(Stock stock, Shop shop, Place place)
		{
			this.stock = stock;
			this.shop = shop;
			this.place = place;
			point = place.hasPoint() ? new WorldPoint(place.x, place.y, place.plane) : null;
			for (String region : Ui.text(place.region).split(","))
			{
				if (!region.trim().isEmpty())
				{
					regions.add(region.trim());
				}
			}
		}

		int ticks()
		{
			return trip == null ? Integer.MAX_VALUE : trip.ticks();
		}
	}

	private JComponent shops(int item)
	{
		List<ShopRow> all = new ArrayList<>();
		Set<String> regions = new TreeSet<>();
		Set<WorldPoint> points = new HashSet<>();
		boolean unknown = false;
		for (int s : data.itemStock[item])
		{
			Stock stock = data.stock[s];
			checks(stock);
			Set<String> seen = new HashSet<>();
			for (Place place : data.shops[stock.shop].places)
			{
				// A few shops list the same place twice (one per shop version).
				if (seen.add(place.label + place.x + "," + place.y + "," + place.plane))
				{
					ShopRow row = new ShopRow(stock, data.shops[stock.shop], place);
					all.add(row);
					regions.addAll(row.regions);
					unknown |= row.regions.isEmpty();
					if (row.point != null)
					{
						points.add(row.point);
					}
				}
			}
		}
		boolean measure = router.canMeasure();
		JComboBox<String> sort = measure && all.size() > 1 ? Ui.combo("Sort by price, or by Shortest Path travel time",
			"By price", "By travel time") : null;
		List<String> options = new ArrayList<>();
		options.add(ALL_REGIONS);
		options.addAll(regions);
		if (unknown)
		{
			options.add(UNKNOWN_REGION);
		}
		JComboBox<String> region = options.size() > 2
			? Ui.combo("Show the shops in one region", options.toArray(new String[0])) : null;
		Access access = context.access();
		// Each row's offer, worked out once: the rows sort again at every filter keystroke and travel time.
		Map<ShopRow, Access.Offer> offers = new HashMap<>();
		all.forEach(r -> offers.put(r, access.offer(data, r.stock)));
		// Rows the player can buy first, at their own price; then the ones they can't, by price.
		Comparator<ShopRow> byPrice = Comparator.comparingInt((ShopRow r) -> offers.get(r).status.ordinal())
			.thenComparingInt(r -> offers.get(r).price)
			.thenComparing(r -> r.shop.name);
		// The item's GE price for the rows' flip lines: 0 when there is none, -1 until RuneLite answers.
		long[] ge = {-1};
		Section<ShopRow> section = section("Shops", () ->
		{
			int chosen = region == null ? 0 : region.getSelectedIndex();
			String name = region == null ? null : (String) region.getSelectedItem();
			List<ShopRow> rows = all.stream().filter(r -> chosen <= 0
				|| (UNKNOWN_REGION.equals(name) ? r.regions.isEmpty() : r.regions.contains(name)))
				.collect(Collectors.toList());
			rows.sort(sort != null && sort.getSelectedIndex() == 1
				? Comparator.comparingInt(ShopRow::ticks).thenComparing(byPrice) : byPrice);
			return rows;
		}, r -> shopRow(r, ge[0]), "No shops sell this")
			.filter(r -> r.shop.name + " " + r.place.label + " " + Ui.text(r.place.region), false, "Filter shops")
			.controls(sort, region);
		if (!points.isEmpty())
		{
			routeAll(section, all.size() > 1, rows ->
			{
				Set<WorldPoint> available = new HashSet<>();
				Set<WorldPoint> uncertain = new HashSet<>();
				for (ShopRow row : rows)
				{
					Access.Status status = offers.get(row).status;
					if (row.point != null && status != Access.Status.LOCKED
						&& !(row.shop.members == 1 && Boolean.FALSE.equals(context.members())))
					{
						(status == Access.Status.OPEN ? available : uncertain).add(row.point);
					}
				}
				return available.isEmpty() ? uncertain : available;
			});
		}
		if (sort != null)
		{
			// Travel times answer one by one: the rows sort again once they pause, not once per answer.
			Timer settle = new Timer(SETTLE_MS, e -> section.refill());
			settle.setRepeats(false);
			// Sorting by travel time needs every place's time, not only the shown page's.
			section.onOpen(() -> all.forEach(r ->
			{
				if (r.point != null)
				{
					r.trip = new Trip(r.point, () ->
					{
						if (sort.getSelectedIndex() == 1 && !settle.isRunning())
						{
							settle.start();
						}
					});
				}
			}));
			sort.addActionListener(e -> section.refill());
		}
		if (region != null)
		{
			region.addActionListener(e -> section.firstPage());
		}
		if (!all.isEmpty() && context.flipProfit() && Margin.priceable(data.items[item]))
		{
			context.gePrice(data.items[item].iconId(), p ->
			{
				ge[0] = Math.max(0, p);
				if (p > 0)
				{
					section.refill();
				}
			});
		}
		return section.refill();
	}

	/**
	 * A shop row: the name and travel time, then the place and the price, and what flipping it to the GE makes at
	 * GE price {@code ge} (see {@link Flip}). A click opens the shopkeeper.
	 */
	private JComponent shopRow(ShopRow row, long ge)
	{
		JPanel center = Ui.list(2);
		JComponent east = row.point != null ? route(row.point, row.trip)
			: router.canMeasure() ? Ui.label("not on map", Ui.MUTED, true) : null;
		center.add(Ui.line(Ui.wrapName(star(Ui.label(row.shop.name, Color.WHITE, false), row.shop.members),
			Ui.INNER - 16 - (east == null ? 0 : 62)), east));
		JLabel price = price(row.stock);
		String full = row.place.label + (row.place.region != null && !row.place.region.equals(row.place.label)
			? ", " + row.place.region : "");
		JLabel where = Ui.label(full, Ui.DIM, true);
		if (where.getPreferredSize().width > Ui.INNER - 16 - price.getPreferredSize().width)
		{
			// No room for the region beside the price: it stays in the tooltip and the region drop-down.
			where = Ui.label(row.place.label, Ui.DIM, true);
			where.setToolTipText(full);
		}
		if (where.getPreferredSize().width + price.getPreferredSize().width > Ui.INNER - 16)
		{
			center.add(Ui.wrapName(Ui.label(full, Ui.DIM, true), Ui.INNER - 16));
			center.add(Ui.wrapName(price, Ui.INNER - 16));
		}
		else
		{
			center.add(Ui.line(where, price));
		}
		JLabel flip = flip(row.stock, ge);
		if (flip != null)
		{
			center.add(flip);
		}
		JLabel access = access(row.stock);
		if (access != null)
		{
			center.add(access);
		}
		String notes = currency(row.stock)[1];
		if (!notes.isEmpty())
		{
			center.add(Ui.wrapName(Ui.label(notes, Ui.DIM, true), Ui.INNER - 16));
		}
		Ui.Row line = Ui.row(null, center, null).fade(fade(row.shop.members));
		return row.shop.owner == null ? line : line.click(() -> open.accept(new Ref(true, row.shop.owner)));
	}

	/**
	 * A stock row's price for this player (the cheapest one they qualify for, else the row's own), with the
	 * currency's icon when the currency is an item, and the stock. Dim while they can't buy it.
	 */
	private JLabel price(Stock stock)
	{
		checks(stock);
		Access.Offer offer = context.access().offer(data, stock);
		String name = Access.currencyName(data, stock, offer);
		boolean icon = offer.currency >= 0 && data.items[offer.currency].iconId() >= 0;
		JLabel label = Ui.label(Ui.num(offer.price) + (icon ? "" : " " + name) + DOT + "stock "
			+ Ui.stock(stock.stock), offer.status == Access.Status.OPEN ? Ui.TEXT : Ui.MUTED, true);
		if (icon)
		{
			Ui.smallIcon(label, itemManager, data.items[offer.currency].iconId());
			label.setToolTipText(Ui.num(offer.price) + " " + name);
		}
		return label;
	}

	/**
	 * What buying a stock row in coins to sell on the GE at {@code ge} makes, for a player the shop doesn't turn away;
	 * null when it makes nothing or a price isn't known.
	 */
	private JLabel flip(Stock stock, long ge)
	{
		Access.Offer offer = flipOffer(stock);
		if (ge <= 0 || offer == null)
		{
			return null;
		}
		Item item = data.items[stock.item];
		Flip flip = Flip.of(offer.price, item.value, stock.stock, stock.delta, ge, context.profit().selling(item));
		if (flip == null)
		{
			return null;
		}
		JLabel label = Ui.label(flip.text(), Margin.PROFIT, true);
		label.setToolTipText(Ui.tip(flip.tip(ge, stock.delta)));
		return Ui.cap(label, Ui.INNER - 16);
	}

	/** A stock row's offer when it can be flipped: in coins, at a shop that doesn't turn the player away; else null. */
	private Access.Offer flipOffer(Stock stock)
	{
		Access.Offer offer = context.access().offer(data, stock);
		return offer.status == Access.Status.LOCKED || offer.currency < 0
			|| !"Coins".equals(data.items[offer.currency].name) ? null : offer;
	}

	/** Notes the skills a stock row's requirements check. */
	private void checks(Stock stock)
	{
		for (int req : data.shops[stock.shop].req)
		{
			Access.skills(data, req, checked);
		}
		for (int[] offer : stock.offers)
		{
			Access.skills(data, offer[2], checked);
		}
	}

	/**
	 * What a row needs that the player hasn't done ("Needs Lunar Diplomacy"), what can't be checked yet, or the
	 * discount they get; null when there's nothing to say.
	 */
	private JLabel access(Stock stock)
	{
		return access(context.access().offer(data, stock));
	}

	private JLabel access(Access.Offer offer)
	{
		Access access = context.access();
		String text;
		Color color;
		if (offer.status == Access.Status.LOCKED)
		{
			text = "Needs " + offer.reason;
			color = Ui.ACCENT;
		}
		else if (offer.status == Access.Status.UNKNOWN)
		{
			text = (access.known ? "Can't check: " : "Log in to check: ") + offer.reason;
			color = Ui.DIM;
		}
		else if (offer.discounted && offer.reason != null)
		{
			text = "Discount: " + offer.reason;
			color = Ui.DIM;
		}
		else
		{
			return null;
		}
		// Wrapped, not cut: it is what the player has to do.
		return Ui.wrapped(Ui.esc(text), color, Ui.INNER - 16);
	}

	/** A stock row's currency name and the rest of its notes. */
	private String[] currency(Stock stock)
	{
		if (stock.currency >= 0)
		{
			return new String[]{data.items[stock.currency].name, stock.notes};
		}
		int split = stock.notes.indexOf("; ");
		return split < 0 ? new String[]{stock.notes, ""}
			: new String[]{stock.notes.substring(0, split), stock.notes.substring(split + 2)};
	}

	/** Shops that buy this item even when buying it elsewhere to resell wouldn't pay. */
	private JComponent buyers(int index)
	{
		Item item = data.items[index];
		List<Selling.Sale> sales = new Selling(data, context.access(), context.members(), false, false).sales(index);
		for (Selling.Sale sale : sales)
		{
			for (int req : data.shops[sale.shop].req)
			{
				Access.skills(data, req, checked);
			}
		}
		JPanel summary = Ui.list(2);
		Section<Selling.Sale> list = section("Sell to", () -> sales, sale -> buyer(item, sale), "No coin offers")
			.folded().filter(s -> data.shops[s.shop].name, false, "Filter buyers").extra(summary);
		list.onOpen(() ->
		{
			summary.add(Ui.label("First sale at default stock", Ui.DIM, true));
			Profit settings = context.profit().selling(item);
			if (Margin.priceable(item))
			{
				JLabel ge = Ui.label("GE proceeds…", Ui.DIM, true);
				summary.add(ge);
				context.gePrice(item.iconId(), price ->
				{
					ge.setText(price > 0 ? "GE " + Ui.num(settings.sale(price)) + " gp" : "GE price unknown");
					ge.setToolTipText(settings.taxNote());
				});
			}
			if (context.alchProfit() && item.highAlch != null && item.highAlch > 0)
			{
				JLabel alch = Ui.label("High alch " + Ui.num(item.highAlch) + " gp", Ui.DIM, true);
				summary.add(alch);
				if (settings.nature)
				{
					alch.setText("Checking nature rune price…");
					context.gePrice(MoneyMakers.NATURE_RUNE, rune -> alch.setText(rune > 0
						? "High alch " + Ui.num(item.highAlch - rune) + " gp after rune" : "Nature rune price unknown"));
				}
			}
		});
		return list.refill();
	}

	private JComponent buyer(Item item, Selling.Sale sale)
	{
		Shop shop = data.shops[sale.shop];
		JPanel lines = Ui.list(2);
		lines.add(shopName(shop));
		lines.add(Ui.label((sale.estimated ? "Estimated " : "Pays ") + Ui.num(sale.pay) + " gp",
			sale.locked() ? Ui.DIM : Margin.PROFIT, true));
		long next = Selling.payAt(sale.pay, item.value, sale.delta, 1);
		lines.add(Ui.label(sale.delta > 0 && item.value != null ? "Next sale " + Ui.num(next) + " gp"
			: "Price change unknown", Ui.DIM, true));
		JLabel need = access(sale.offer);
		if (need != null)
		{
			lines.add(need);
		}
		for (Place place : shop.places)
		{
			WorldPoint point = place.hasPoint() ? new WorldPoint(place.x, place.y, place.plane) : null;
			lines.add(Ui.line(Ui.wrapName(Ui.label(place.label, Ui.DIM, true), Ui.INNER - 78),
				point == null ? null : route(point, router.canMeasure() ? new Trip(point, null) : null)));
		}
		return Ui.row(null, lines, null).fade(fade(shop.members));
	}

	private JLabel shopName(Shop shop)
	{
		String title = shop.name + (Selling.wilderness(shop) ? " (Wilderness)" : "");
		JLabel name = shop.owner == null ? Ui.label(title, Color.WHITE, false)
			: Ui.link(title, Ui.ACCENT, false, () -> open.accept(new Ref(true, shop.owner)));
		return Ui.wrapName(star(name, shop.members), Ui.INNER - 28);
	}

	/** Recipes that make the page's item ({@code usedIn} below 0) or use the item {@code usedIn}. */
	private Section<Integer> recipes(String kind, int[] rows, int usedIn, String empty)
	{
		List<Integer> list = Arrays.stream(rows).boxed().collect(Collectors.toList());
		// Only offered when it hides some rows and keeps some; a level not known keeps its row.
		Access access = context.access();
		List<Integer> can = list.stream().filter(r -> levelsShort(data.recipes[r].skillRows, access) == null)
			.collect(Collectors.toList());
		JComboBox<String> only = can.isEmpty() || can.size() == list.size() ? null
			: Ui.combo("Hide the recipes that need a higher real level than this account has (boosts and quests"
			+ " aren't counted)", "All recipes", "Only levels I have");
		Section<Integer> section = this.<Integer>section(kind, () -> only != null && only.getSelectedIndex() == 1
			? can : list, r -> recipeRow(data.recipes[r], usedIn), empty)
			.filter(r -> recipeText(data.recipes[r]), usedIn >= 0, "Filter recipes")
			.controls(only);
		if (only != null)
		{
			only.addActionListener(e -> section.firstPage());
		}
		return section.refill();
	}

	private String recipeText(Recipe recipe)
	{
		StringBuilder text = new StringBuilder(data.items[recipe.outputItem()].label());
		for (double[] material : recipe.materials)
		{
			text.append(' ').append(data.items[(int) material[0]].label());
		}
		if (recipe.tools != null)
		{
			for (int tool : recipe.tools)
			{
				text.append(' ').append(data.items[tool].label());
			}
		}
		if (recipe.skillRows != null)
		{
			for (Object[] skill : recipe.skillRows)
			{
				text.append(' ').append(skill[0]);
			}
		}
		return text.append(' ').append(Ui.text(recipe.facility)).toString();
	}

	/**
	 * A recipe row: what it makes (in Used in, where a click opens that item), the skills, place and time on as few
	 * lines as they fit, then the materials and tools as small icons with names. Used in leaves out the page's own
	 * item unless the recipe takes more than one.
	 */
	private JComponent recipeRow(Recipe recipe, int usedIn)
	{
		int out = recipe.outputItem();
		JLabel known = usedIn < 0 ? null : Ui.itemIcon(itemManager, data.items[out].iconId());
		// An item with no icon keeps the column, so its row lines up with the others.
		JComponent icon = usedIn < 0 || known != null ? known : Ui.noIcon();
		int width = Ui.INNER - 10 - (icon == null ? 0 : 42);
		JPanel center = Ui.list(2);
		if (usedIn >= 0)
		{
			String name = data.items[out].label();
			center.add(Ui.wrapName(star(Ui.label(recipe.output[1] == 1 ? name : Ui.qty(recipe.output[1]) + " × " + name,
				Color.WHITE, false), recipe.members), width - 4));
		}
		List<String> facts = new ArrayList<>();
		if (usedIn < 0 && recipe.output[1] != 1)
		{
			facts.add("Makes " + Ui.qty(recipe.output[1]));
		}
		if (recipe.skillRows != null)
		{
			for (Object[] skill : recipe.skillRows)
			{
				facts.add(skillText(skill));
			}
		}
		if (recipe.facility != null)
		{
			facts.add(recipe.facility);
		}
		if (recipe.ticks != null && recipe.ticks > 0)
		{
			facts.add(recipe.ticks + " ticks");
		}
		joinFacts(center, facts, null, usedIn < 0 ? Ui.TEXT : Ui.DIM, width - (usedIn < 0 ? 13 : 0));
		JLabel needs = levelNeeds(recipe.skillRows, width);
		if (needs != null)
		{
			center.add(needs);
		}
		List<JLabel> parts = new ArrayList<>();
		for (double[] material : recipe.materials)
		{
			if ((int) material[0] != usedIn || material[1] != 1)
			{
				parts.add(part((int) material[0], material[1], false));
			}
		}
		if (recipe.tools != null)
		{
			for (int tool : recipe.tools)
			{
				if (tool != usedIn)
				{
					parts.add(part(tool, 1, true));
				}
			}
		}
		// With no line above the parts, the first part carries the star: starred before the flow sizes it, so the
		// star doesn't cut the name short.
		boolean starPart = usedIn < 0 && center.getComponentCount() == 0 && !parts.isEmpty();
		if (starPart)
		{
			star(parts.get(0), recipe.members);
		}
		if (!parts.isEmpty())
		{
			parts.forEach(part -> Ui.wrapName(part, width - 6));
			center.add(Ui.flow(parts, width));
		}
		if (context.recipeProfit())
		{
			center.add(prices(recipe, width));
		}
		if (usedIn < 0 && !starPart && center.getComponentCount() > 0 && center.getComponent(0) instanceof JLabel)
		{
			star((JLabel) center.getComponent(0), recipe.members);
		}
		center.add(planning.batch(recipe, width - 6, group.input("batch", recipe)));
		Ui.Row row = Ui.row(icon, center, null).fade(fade(recipe.members));
		return usedIn < 0 ? row : row.click(() -> open.accept(new Ref(false, out)));
	}

	/** "Fishing 40 · 90 xp (boostable)" from a [skill, level, xp, boostable] row; "?" for an unknown number. */
	static String skillText(Object[] skill)
	{
		double level = ((Number) skill[1]).doubleValue();
		double xp = ((Number) skill[2]).doubleValue();
		return Access.title((String) skill[0]) + " " + (level < 0 ? "?" : Ui.qty(level)) + DOT
			+ (xp < 0 ? "?" : Ui.qty(xp)) + " xp" + (((Number) skill[3]).intValue() == 1 ? " (boostable)" : "");
	}

	/**
	 * Facts joined by dots onto as few lines as fit {@code width}, added to {@code into}: the first line in
	 * {@code first}, the rest dim. A fact with a colour in {@code colors} shows in it; one too long for a line wraps.
	 */
	private static void joinFacts(JPanel into, Iterable<String> facts, Map<String, Color> colors, Color first,
		int width)
	{
		List<String> line = new ArrayList<>();
		JLabel label = null;
		for (String fact : facts)
		{
			line.add(fact);
			JLabel joined = factLine(line, colors, label == null ? first : label.getForeground(), width);
			if (label != null && joined.getPreferredSize().width > width)
			{
				line = new ArrayList<>(List.of(fact));
				joined = factLine(line, colors, Ui.DIM, width);
			}
			else if (label != null)
			{
				into.remove(label);
			}
			label = joined;
			into.add(label);
		}
	}

	private static JLabel factLine(List<String> facts, Map<String, Color> colors, Color color, int width)
	{
		StringBuilder html = new StringBuilder();
		boolean coloured = false;
		for (String fact : facts)
		{
			Color own = colors == null ? null : colors.get(fact);
			coloured |= own != null;
			html.append(html.length() > 0 ? DOT : "").append(own == null ? Ui.esc(fact)
				: "<font color='" + String.format("#%06x", own.getRGB() & 0xFFFFFF) + "'>" + Ui.esc(fact) + "</font>");
		}
		JLabel label = Ui.label(coloured ? "<html>" + html + "</html>" : String.join(DOT, facts), color, true);
		return facts.size() == 1 && label.getPreferredSize().width > width ? Ui.wrapped(html.toString(), color, width)
			: label;
	}

	/**
	 * The levels a recipe or gathering row asks that the account is known not to have ("Needs 72 Herblore"), in the
	 * shop rows' style; null when it has them all or they aren't known.
	 */
	private JLabel levelNeeds(Object[][] skillRows, int width)
	{
		String[] needs = levelsShort(skillRows, context.access());
		if (needs == null)
		{
			return null;
		}
		JLabel label = Ui.label("Needs " + needs[0], Ui.ACCENT, true);
		label.setToolTipText("Needs " + needs[0] + "; this account has " + needs[1]);
		return Ui.cap(label, width);
	}

	/**
	 * A recipe's cost and profit per make at GE prices, filled in once every material's and the output's price has
	 * answered.
	 */
	private JComponent prices(Recipe recipe, int width)
	{
		JPanel lines = Ui.list(2);
		lines.add(Ui.label("GE prices…", Ui.MUTED, true));
		Map<Integer, Long> known = new HashMap<>();
		Set<Integer> asked = new LinkedHashSet<>();
		for (double[] material : recipe.materials)
		{
			asked.add((int) material[0]);
		}
		asked.add(recipe.outputItem());
		asked.removeIf(i -> !Margin.priceable(data.items[i]));
		Runnable fill = () ->
		{
			Profit settings = context.profit();
			Margin margin = Margin.of(data, recipe, i -> known.getOrDefault(i, 0L), settings);
			Map<String, Color> facts = margin.facts();
			lines.removeAll();
			joinFacts(lines, facts.keySet(), facts, Ui.DIM, width);
			String tip = "One make at Grand Exchange guide prices, selling the output "
				+ settings.selling(data.items[recipe.outputItem()]).taxNote()
				+ "; tools aren't used up"
				+ (margin.unpriced.isEmpty() ? "" : ". No price: " + String.join(", ", margin.unpriced));
			for (Component line : lines.getComponents())
			{
				((JLabel) line).setToolTipText(Ui.tip(tip));
			}
			lines.revalidate();
			lines.repaint();
		};
		if (asked.isEmpty())
		{
			fill.run();
		}
		for (int item : asked)
		{
			int id = data.items[item].iconId();
			LongConsumer answer = p ->
			{
				if (p > 0)
				{
					// Not a missing price: RuneLite's may not have loaded yet, so rows built again ask again.
					gePrices.put(id, p);
				}
				known.put(item, p);
				if (known.size() == asked.size())
				{
					fill.run();
				}
			};
			if (gePrices.containsKey(id))
			{
				answer.accept(gePrices.get(id));
			}
			else
			{
				context.gePrice(id, answer);
			}
		}
		return lines;
	}

	// Gathering

	/**
	 * Ways skills gather: on an item page, each place it is fished, caught, mined, cut or stolen from (a click opens
	 * the source, the arrowhead routes to its nearest spot); on an NPC page, what can be gathered from it.
	 */
	private JComponent gathering(int[] rows, boolean onItem)
	{
		List<Gather> all = Arrays.stream(rows).mapToObj(r -> data.gather[r])
			.sorted(Comparator.comparingInt(Gather::level)).collect(Collectors.toList());
		Map<Gather, Trip> trips = new HashMap<>();
		return section("Gathering", () -> all, g -> gatherRow(g, onItem, trips), "Nothing is gathered here")
			.filter(g -> source(g) + " " + Ui.text(g.skill()) + " " + Ui.text(method(g)) + " "
				+ Arrays.stream(g.products == null ? new int[0] : g.products).mapToObj(i -> data.items[i].label())
				.collect(Collectors.joining(" ")), false, "Filter methods")
			.refill();
	}

	private JComponent gatherRow(Gather g, boolean onItem, Map<Gather, Trip> trips)
	{
		Npc source = g.source == null ? null : data.npcs[g.source];
		int width = Ui.INNER - 10;
		JPanel center = Ui.list(2);
		List<String> facts = new ArrayList<>();
		String method = method(g);
		if (onItem)
		{
			center.add(star(Ui.label(source(g), Color.WHITE, false), g.members));
		}
		else if (g.products != null && g.products.length > 0)
		{
			List<JLabel> products = new ArrayList<>();
			for (int product : g.products)
			{
				products.add(part(product, 1, false));
			}
			star(products.get(0), g.members);
			center.add(Ui.flow(products, width));
		}
		if (method != null)
		{
			facts.add(method);
		}
		if (g.skillRows != null)
		{
			for (Object[] skill : g.skillRows)
			{
				facts.add(skillText(skill));
			}
		}
		if (g.xp() < 0 && g.xpText != null)
		{
			facts.add(g.xpText + " xp");
		}
		// Routes go to the source's nearest spot, so only an item page (away from the source) offers one.
		Set<WorldPoint> points = new HashSet<>();
		if (onItem && source != null && source.locations != null)
		{
			Arrays.stream(source.locations).forEach(l -> points.addAll(points(l)));
		}
		Trip trip = points.isEmpty() || !router.canMeasure() ? null
			: trips.computeIfAbsent(g, k -> new Trip(points, null));
		center.add(Ui.line(Ui.wrapped(Ui.esc(String.join(DOT, facts)), center.getComponentCount() == 0 ? Ui.TEXT
			: Ui.DIM, width - (points.isEmpty() ? 0 : 62)), points.isEmpty() ? null : route(points, trip)));
		JLabel needs = levelNeeds(g.skillRows, width);
		if (needs != null)
		{
			center.add(needs);
		}
		if (g.materials != null && g.materials.length > 0)
		{
			List<JLabel> parts = new ArrayList<>();
			for (double[] material : g.materials)
			{
				parts.add(part((int) material[0], material[1], false));
			}
			center.add(Ui.flow(parts, width));
		}
		Ui.Row row = Ui.row(null, center, null).fade(fade(g.members));
		return onItem && g.source != null ? row.click(() -> open.accept(new Ref(true, g.source))) : row;
	}

	/** Where a gathering method is used: the source's page name ("Fishing spot (cage, harpoon)"), or its own name. */
	private String source(Gather g)
	{
		if (g.source == null)
		{
			return g.sourceName == null ? "Unknown source" : g.sourceName;
		}
		Npc npc = data.npcs[g.source];
		return npc.page != null ? npc.page : Ui.text(npc.name);
	}

	/** The tool, with the Wiki's method name when it says more ("Lobster pot (Cage)"); thieving says how. */
	private String method(Gather g)
	{
		String tag = g.version != null ? g.version : g.dropVersion;
		if (g.tool != null)
		{
			return tag == null || g.tool.equalsIgnoreCase(tag) ? g.tool : g.tool + " (" + tag + ")";
		}
		if (tag == null && "Thieving".equals(g.skill()) && g.source != null)
		{
			return data.npcs[g.source].isOther() ? "Steal from" : "Pickpocket";
		}
		return tag;
	}

	/** A recipe's material or tool: a small icon, the quantity and the name; a click opens the item. */
	private JLabel part(int item, double quantity, boolean tool)
	{
		String name = data.items[item].label();
		JLabel part = Ui.link((quantity == 1 ? name : Ui.qty(quantity) + " × " + name) + (tool ? " (tool)" : ""),
			tool ? Ui.DIM : Ui.TEXT, true, () -> open.accept(new Ref(false, item)));
		if (data.items[item].iconId() >= 0)
		{
			Ui.smallIcon(part, itemManager, data.items[item].iconId());
		}
		return part;
	}

	private JComponent droppedBy(int item)
	{
		List<Drop> all = Arrays.stream(data.itemDrops[item]).mapToObj(r -> data.drops[r]).collect(Collectors.toList());
		JComboBox<String> sort = Ui.combo("Chance of at least one drop in a kill or try, counting every roll on this row",
			"By chance per try", "By rarity per roll", "By name");
		Comparator<Drop> byName = Comparator.comparing(d -> data.npcs[d.npc].name);
		// Rarer last, and rarities that aren't one number after every number.
		Comparator<Drop> byRarity = Comparator.comparingDouble((Drop d) -> d.rarity < 0 ? 2 : -d.rarity);
		Comparator<Drop> byChance = Comparator.comparingDouble((Drop d) -> d.rarity == 1 ? -1
			: DropOdds.applies(d.rarity, d.rolls) ? -DropOdds.chance(d.rarity, d.rolls, 1) : 2);
		// Sorted once per choice, not at every filter keystroke and page turn (Coins has 2,000 sources).
		Map<Integer, List<Drop>> sorted = new HashMap<>();
		Section<Drop> section = section("Dropped by", () -> sorted.computeIfAbsent(sort.getSelectedIndex(), choice ->
		{
			List<Drop> rows = new ArrayList<>(all);
			rows.sort(choice == 0 ? byChance.thenComparing(byName) : choice == 1 ? byRarity.thenComparing(byName)
				: byName.thenComparing(byRarity));
			return rows;
		}), d -> dropRow(d, true), "Nothing drops this")
			.filter(d -> data.npcs[d.npc].label() + " " + d.version + " " + d.notes, false, "Filter sources")
			.controls(all.size() > 1 ? sort : null);
		sort.addActionListener(e -> section.firstPage());
		return section.refill();
	}

	/** A drop row: on an item page it names the source, on an NPC page the item. Rarity and quantity at the right. */
	private JComponent dropRow(Drop drop, boolean showSource)
	{
		JPanel center = Ui.list(2);
		List<String> facts = new ArrayList<>();
		int members;
		if (showSource)
		{
			Npc npc = data.npcs[drop.npc];
			members = npc.members;
			center.add(star(Ui.label(npc.label(), Color.WHITE, false), members));
			if (!drop.version.isEmpty())
			{
				facts.add(drop.version);
			}
		}
		else
		{
			members = data.items[drop.item].members;
			center.add(star(Ui.label(data.items[drop.item].label(), Color.WHITE, false), members));
		}
		if ((drop.flags & GuideData.NOTED) != 0)
		{
			facts.add("noted");
		}
		if (drop.rolls != 1)
		{
			facts.add(Ui.qty(drop.rolls) + " rolls");
		}
		if ((drop.flags & GuideData.RARE_DROP_TABLE) != 0)
		{
			facts.add("Rare drop table");
		}
		if (!drop.notes.isEmpty())
		{
			facts.add(drop.notes);
		}
		if (!facts.isEmpty())
		{
			center.add(Ui.label(String.join(DOT, facts), Ui.DIM, true));
		}
		// The rate in kills (or tries); the tooltip, on both the line and the rate, has the fuller wording.
		boolean rough = DropOdds.rough(drop);
		String odds = DropOdds.applies(drop.rarity, drop.rolls)
			? DropOdds.full(drop.rarity, drop.rolls, rough, DropOdds.killed(data.npcs[drop.npc], drop.notes)) : null;
		JPanel east = Ui.list(2);
		JLabel rarity = Ui.label(((drop.flags & GuideData.APPROXIMATE) != 0 ? "~" : "") + drop.rarityText, Ui.TEXT, true);
		rarity.setToolTipText(odds);
		east.add(Ui.cap(Ui.right(rarity), 76));
		east.add(Ui.cap(Ui.right(Ui.label("× " + Ui.dropQty(drop.quantityLow, drop.quantityHigh), Ui.DIM, true)),
			76));
		int width = Ui.INNER - 20 - (showSource ? 0 : 40) - east.getPreferredSize().width;
		for (Component part : center.getComponents())
		{
			Ui.wrapName((JLabel) part, width);
		}
		if (odds != null)
		{
			String brief = DropOdds.brief(drop.rarity, drop.rolls, rough);
			JLabel kills = Ui.label(brief, Ui.DIM, true);
			// Beside the rarity column the two counts may not fit one line: then each gets its own.
			if (kills.getPreferredSize().width > Ui.INNER - 14 - (showSource ? 0 : 40) - east.getPreferredSize().width)
			{
				kills = Ui.label("<html>" + brief.replace(DOT, "<br>") + "</html>", Ui.DIM, true);
			}
			kills.setToolTipText(odds);
			center.add(kills);
			center.add(Planning.odds(drop, DropOdds.killed(data.npcs[drop.npc], drop.notes), width,
				group.input("odds", drop)));
		}
		if (showSource && !drop.version.isEmpty())
		{
			List<Location> places = dropLocations(data.npcs[drop.npc], drop.version);
			if (!places.isEmpty())
			{
				Section.Input state = group.input("locations", drop);
				center.add(Planning.expand("Locations (" + places.size() + ")", state, () -> dropSites(places, width, state)));
			}
		}
		return Ui.row(showSource ? null : Ui.itemIcon(itemManager, data.items[drop.item].iconId()), center, east)
			.fade(fade(members)).click(() -> open.accept(showSource ? new Ref(true, drop.npc) : new Ref(false, drop.item)));
	}

	/** Only an explicit version tag ties a location to this particular drop table. */
	static List<Location> dropLocations(Npc npc, String version)
	{
		if (npc.locations == null || version.isEmpty())
		{
			return List.of();
		}
		return Arrays.stream(npc.locations).filter(l -> l.dropVersions != null
			&& Arrays.stream(l.dropVersions.split(",")).anyMatch(tag -> tag.trim().equals(version)))
			.collect(Collectors.toList());
	}

	/** Keep routes scoped to the selected location, especially where other sites are in the Wilderness. */
	private JComponent dropSites(List<Location> places, int width, Section.Input state)
	{
		JPanel box = Ui.list(2);
		// Swing selects equal strings by their first index. Number each site even when coordinates are missing.
		String[] names = new String[places.size()];
		for (int i = 0; i < places.size(); i++)
		{
			Location site = places.get(i);
			String name = site.name == null ? "Unnamed location" : site.name;
			names[i] = places.size() == 1 ? name : (i + 1) + ". " + name;
		}
		JComboBox<String> pick = Ui.ownClick(Ui.combo("Choose a location for this drop table", names));
		pick.setSelectedIndex(state.choice);
		JPanel detail = Ui.list(2);
		Map<Location, Trip> trips = new HashMap<>();
		Runnable show = () ->
		{
			int selected = pick.getSelectedIndex();
			state.choice = selected;
			Location site = places.get(selected);
			detail.removeAll();
			String region = site.region == null ? "" : DOT + site.region;
			String point = places.size() > 1 && site.hasPoints() ? DOT + site.points[0][0] + ", " + site.points[0][1] : "";
			String text = names[selected] + region + point + (site.members == 1 ? DOT + "Members" : "");
			detail.add(Ui.wrapped(Ui.esc(text), region.contains("Wilderness") ? Ui.LOSS : Ui.TEXT, width));
			Set<WorldPoint> target = points(site);
			if (!target.isEmpty() && router.canRoute())
			{
				Trip trip = router.canMeasure() ? trips.computeIfAbsent(site, key -> new Trip(target, null)) : null;
				detail.add(Ui.line(new Ui.Flat("Route", null, "Route to this location", () -> router.route(target)),
					trip == null ? null : route(target, trip)));
			}
			detail.revalidate();
			detail.repaint();
			Section.resizeRows(box);
		};
		if (places.size() > 1)
		{
			pick.addActionListener(e -> show.run());
			box.add(pick);
		}
		box.add(detail);
		show.run();
		return box;
	}

	// NPC page

	private JPanel npc(int index)
	{
		Npc npc = data.npcs[index];
		JPanel page = Ui.list(4);
		Version[] stats = npc.versions == null ? new Version[0] : Arrays.stream(npc.versions)
			.filter(v -> v.combat != null || v.hitpoints != null).toArray(Version[]::new);
		List<Object> facts = new ArrayList<>();
		if (stats.length == 1)
		{
			pair(facts, "Combat", dash(stats[0].combat));
			pair(facts, "Hitpoints", dash(stats[0].hitpoints));
		}
		String kind = npc.isOther() ? "Drop source" : npc.members == 1 ? "Members" : "Free-to-play";
		page.add(card(npc.isOther() ? null : context.npcIcon(npc), npc.name, npc.members,
			npc.page != null && !npc.page.equals(npc.name) ? kind + DOT + npc.page : kind, npc.examine,
			npc.page == null ? null : wikiUrl(npc.page, null), facts));
		Version[] fought = npc.versions == null ? new Version[0] : Arrays.stream(npc.versions)
			.filter(v -> v.stats != null).toArray(Version[]::new);
		if (fought.length > 0)
		{
			page.add(combatStats(npc, fought));
		}
		else if (stats.length > 1)
		{
			page.add(fixed("Versions", () -> versions(stats)));
		}
		page.add(gathering(data.npcGathering[index], false));
		if (!npc.isOther())
		{
			page.add(locations(npc.locations == null ? new Location[0] : npc.locations, false));
		}
		page.add(drops(index));
		if (!npc.isOther())
		{
			for (int s : data.npcShops[index])
			{
				// A shop that only buys has no stock to list.
				if (data.shopStock[s].length > 0)
				{
					page.add(shopStock(s));
				}
			}
		}
		return page;
	}

	/**
	 * A monster's combat stats, with a drop-down when its versions differ. It is one block, so it starts open, and its
	 * level tiles stay in view under the header when it is closed.
	 */
	private JComponent combatStats(Npc npc, Version[] fought)
	{
		JComboBox<String> pick = fought.length < 2 ? null : Ui.combo("Show another version's stats",
			Arrays.stream(fought).map(v -> v.name == null || v.name.isEmpty() ? "Default" : v.name).toArray(String[]::new));
		if (pick != null && shown.version != null)
		{
			pick.setSelectedItem(shown.version.name);
		}
		Supplier<Version> chosen = () -> fought[pick == null ? 0 : Math.max(0, pick.getSelectedIndex())];
		Section<Version> section = new Section<>("Combat stats", group, 1,
			() -> List.of(chosen.get()), CombatStats::details, "");
		// Best Gear Setup, when it is on, can open on the version shown.
		JComponent best = !context.bestSetupInstalled() ? null : new Ui.Flat("Best setup", null,
			"Find the best gear for this monster in Best Gear Setup", () ->
			{
				Version v = chosen.get();
				if (v.ids != null && v.ids.length > 0)
				{
					context.bestSetup(v.ids[0], npc.name, v.combat == null ? 0 : v.combat);
				}
			});
		section.noCount().brief(CombatStats::levels).controls(pick, best);
		if (pick != null)
		{
			pick.addActionListener(e -> section.refill());
		}
		return section.refill();
	}

	private static JComponent versions(Version[] stats)
	{
		JPanel table = Ui.list(1);
		table.add(Ui.tableRow(Ui.DIM, "", "Combat", "Hitpoints"));
		for (Version version : stats)
		{
			table.add(Ui.tableRow(Ui.TEXT, Ui.text(version.name), dash(version.combat), dash(version.hitpoints)));
		}
		return table;
	}

	private JComponent locations(Location[] locations, boolean pickup)
	{
		List<Location> all = Arrays.asList(locations);
		// Travel times only for rows that have been on screen, asked once each.
		Map<Location, Trip> trips = new HashMap<>();
		Section<Location> list = section(pickup ? "Spawns" : "Locations", () -> all,
			l -> locationRow(l, trips, pickup), "No known locations")
			.filter(l -> Ui.text(l.name) + " " + Ui.text(l.region) + " " + Ui.text(l.dropVersions), false, "Filter locations");
		if (pickup)
		{
			list.folded().extra(Ui.wrapped("“Near” marks a nearby landmark. Hover for coordinates. "
				+ "Access and availability aren't checked.", Ui.DIM, Ui.INNER - 8));
		}
		if (all.stream().anyMatch(Location::hasPoints))
		{
			routeAll(list, all.size() > 1, rows -> rows.stream().flatMap(l -> points(l).stream()).collect(Collectors.toSet()));
		}
		return list.refill();
	}

	private JComponent locationRow(Location location, Map<Location, Trip> trips, boolean pickup)
	{
		Set<WorldPoint> points = points(location);
		Trip trip = points.isEmpty() || !router.canMeasure() ? null
			: trips.computeIfAbsent(location, l -> new Trip(points, null));
		JPanel center = Ui.list(2);
		JLabel name = Ui.wrapName(star(Ui.label(location.name == null ? "Unnamed location" : location.name, Color.WHITE, false),
			location.members), Ui.INNER - 16);
		if (pickup && location.hasPoints())
		{
			name.setToolTipText(Ui.tip(Arrays.stream(location.points).limit(3).map(p -> p[0] + ", " + p[1])
				.collect(Collectors.joining(" / ")) + (points.size() > 3 ? " and " + (points.size() - 3) + " more" : "")
				+ DOT + "Plane " + location.plane));
		}
		center.add(name);
		List<String> facts = new ArrayList<>();
		if (location.spawns != null)
		{
			facts.add(location.spawns == 1 ? "1 spawn" : Ui.num(location.spawns) + " spawns");
		}
		if (location.region != null)
		{
			facts.add(location.region);
		}
		if (!location.hasPoints())
		{
			facts.add("Not on the map");
		}
		center.add(Ui.line(Ui.label(String.join(DOT, facts), Ui.DIM, true), points.isEmpty() ? null : route(points, trip)));
		if (location.dropVersions != null)
		{
			// Its own line: it is what tells one location's drops from another's.
			center.add(Ui.label("Drops: " + location.dropVersions.replace(",", ", "), Ui.DIM, true));
		}
		return Ui.row(null, center, null).fade(fade(location.members));
	}

	/** A location's spawn points; Shortest Path routes to whichever is cheapest to reach. */
	private static Set<WorldPoint> points(Location location)
	{
		Set<WorldPoint> points = new HashSet<>();
		if (location.hasPoints())
		{
			for (int[] point : location.points)
			{
				points.add(new WorldPoint(point[0], point[1], location.plane));
			}
		}
		return points;
	}

	private JComponent drops(int npc)
	{
		int[] rows = data.npcDrops[npc];
		Set<String> versions = new LinkedHashSet<>();
		for (int row : rows)
		{
			if (!data.drops[row].version.isEmpty())
			{
				versions.add(data.drops[row].version);
			}
		}
		// Rows without a version apply to every version, so they show under each.
		JComboBox<String> filter = versions.size() > 1
			? Ui.combo("Drop table version", versions.toArray(new String[0])) : null;
		if (filter != null && shown.version != null)
		{
			filter.setSelectedItem(shown.version.name);
		}
		Section<Drop> section = section("Drops", () ->
		{
			Object version = filter == null ? null : filter.getSelectedItem();
			return IntStream.of(rows).mapToObj(r -> data.drops[r])
				.filter(d -> version == null || d.version.isEmpty() || d.version.equals(version))
				.collect(Collectors.toList());
		}, d -> dropRow(d, false), "No drops listed")
			.filter(d -> data.items[d.item].label() + " " + d.notes, false, "Filter drops")
			.controls(filter);
		if (filter != null)
		{
			filter.addActionListener(e -> section.firstPage());
		}
		return section.refill();
	}

	private JComponent shopStock(int s)
	{
		Shop shop = data.shops[s];
		List<Integer> rows = Arrays.stream(data.shopStock[s]).boxed().collect(Collectors.toList());
		String places = Arrays.stream(shop.places).map(p -> p.label).distinct().collect(Collectors.joining(", "));
		return new Section<>(shop.name, group, context.rowsPerPage(), () -> rows,
			(Integer r) -> stockRow(data.stock[r], shop), "Sells nothing")
			.filter(r -> data.items[data.stock[r].item].label(), false, "Filter items")
			.extra(places.isEmpty() ? null : Ui.label(places, Ui.DIM, true))
			.star(starred(context, shop.members))
			.refill();
	}

	/**
	 * A row of a shop's stock: the item, the price, what the shop pays for one, and what flipping it to the GE makes
	 * (see {@link Flip}), added under those once RuneLite's price answers. A click opens the item.
	 */
	private JComponent stockRow(Stock stock, Shop shop)
	{
		int members = data.items[stock.item].members;
		JPanel center = Ui.list(2);
		center.add(star(Ui.label(data.items[stock.item].label(), Color.WHITE, false), members));
		center.add(price(stock));
		JLabel pays = pays(stock);
		if (pays != null)
		{
			center.add(pays);
		}
		int flipAt = center.getComponentCount();
		JLabel access = access(stock);
		if (access != null)
		{
			center.add(access);
		}
		Item item = data.items[stock.item];
		if (context.flipProfit() && Margin.priceable(item) && flipOffer(stock) != null)
		{
			int id = item.iconId();
			LongConsumer answer = p ->
			{
				if (p > 0)
				{
					gePrices.put(id, p);
				}
				JLabel flip = flip(stock, p);
				if (flip != null)
				{
					center.add(flip, flipAt);
					center.revalidate();
					center.repaint();
				}
			};
			if (gePrices.containsKey(id))
			{
				answer.accept(gePrices.get(id));
			}
			else
			{
				context.gePrice(id, answer);
			}
		}
		return Ui.row(Ui.itemIcon(itemManager, data.items[stock.item].iconId()), center, null)
			.fade(fade(shop.members | members)).click(() -> open.accept(new Ref(false, stock.item)));
	}

	/**
	 * What the shop pays for one of a stock row's item while it holds its usual stock ("Buys for 400 gp"); null when
	 * it doesn't buy it. Dim while the shop turns the player away.
	 */
	private JLabel pays(Stock stock)
	{
		GuideData.Buy buy = Arrays.stream(data.itemBuys[stock.item]).mapToObj(b -> data.buys[b])
			.filter(b -> b.shop == stock.shop).findFirst().orElse(null);
		if (buy == null)
		{
			return null;
		}
		Access.Offer offer = context.access().selling(data, buy.shop, buy.pay, buy.currency);
		String currency = "Coins".equals(data.items[buy.currency].name) ? "gp" : data.items[buy.currency].name;
		JLabel label = Ui.label("Buys for " + Ui.num(buy.pay) + " " + currency,
			offer.status == Access.Status.OPEN ? Ui.DIM : Ui.MUTED, true);
		Integer value = data.items[stock.item].value;
		long drop = value == null ? 0 : (long) Math.floor(value * buy.delta / 1000 + 1e-6);
		label.setToolTipText(Ui.tip("What the shop pays for one while it holds its usual stock"
			+ (drop > 0 ? "; " + Ui.num(drop) + " " + currency + " less for each one you sell" : "")));
		return Ui.cap(label, Ui.INNER - 16);
	}

	void onViewList(Runnable action)
	{
		planning.viewList = action;
	}

	void showShoppingList()
	{
		planning.browsingSkills = false;
		shoppingView.page = 0;
		stopsView.page = 0;
		stopsView.filter = "";
	}

	JComponent planners(Set<String> closed)
	{
		JComboBox<String> mode = Ui.combo("Choose a planning tool", "Shopping list", "Skill browser");
		mode.setSelectedIndex(planning.browsingSkills ? 1 : 0);
		Section<Boolean> tools = new Section<>(PLANNERS, null, 1, () -> List.of(planning.browsingSkills),
			skills -> skills ? browser.panel() : shopping(), "");
		mode.addActionListener(e ->
		{
			planning.browsingSkills = mode.getSelectedIndex() == 1;
			tools.refill();
		});
		return tools.noCount().controls(mode).remember(closed).refill();
	}

	private JComponent shopping()
	{
		JPanel body = Ui.list(4);
		showShopping(body);
		return body;
	}

	private void showShopping(JPanel body)
	{
		body.removeAll();
		Map<Integer, Long> wanted = planning.shopping;
		if (planning.canUndo())
		{
			body.add(Ui.line(Ui.label("List updated", Ui.DIM, true),
				Ui.link("Undo", Ui.ACCENT, true, () ->
				{
					planning.undo();
					showShoppingList();
					showShopping(body);
				})));
		}
		if (wanted.isEmpty())
		{
			body.add(Ui.wrapped("Add items from a lookup or use Plan batch on a recipe. "
				+ "The list lasts until Field Guide stops.", Ui.DIM, Ui.INNER - 16));
		}
		else
		{
			body.add(planning.basketCost());
			body.add(new Section<Integer>("Items", null, context.rowsPerPage(),
				() -> new ArrayList<>(wanted.keySet()), i -> shoppingItem(i, body), "").keep(shoppingView).refill());
			body.add(stops(new HashMap<>(wanted), body));
		}
		body.revalidate();
		body.repaint();
	}

	private JComponent shoppingItem(int item, JPanel body)
	{
		JPanel lines = Ui.list(3);
		lines.add(Ui.line(planning.itemLink(item, "", Ui.INNER - 83),
			Ui.link("Remove", Ui.DIM, true, () ->
			{
				planning.edit(list -> list.remove(item));
				stopsView.page = 0;
				showShopping(body);
			})));
		JTextField field = Planning.input(Long.toString(planning.shopping.get(item)), "Quantity to buy");
		JLabel invalid = Ui.label("", Ui.ACCENT, true);
		Runnable save = () ->
		{
			int quantity = Planning.positive(field.getText());
			if (quantity > 0)
			{
				planning.edit(list -> list.put(item, (long) quantity));
				stopsView.page = 0;
				showShopping(body);
			}
			else
			{
				invalid.setText("Enter a positive whole number");
			}
		};
		field.addActionListener(e -> save.run());
		JPanel buttons = new JPanel(new GridLayout(1, 2, 4, 0));
		buttons.setOpaque(false);
		buttons.add(new Ui.Flat("Set", null, "Apply quantity", save));
		buttons.add(new Ui.Flat("Got it", null, "Subtract the quantity you entered from your list", () ->
		{
			int quantity = Planning.positive(field.getText());
			if (quantity == 0)
			{
				invalid.setText("Enter a positive whole number");
				return;
			}
			planning.checkOff(Map.of(item, (long) quantity));
			stopsView.page = 0;
			showShopping(body);
		}));
		lines.add(Ui.line(field, buttons));
		lines.add(invalid);
		return Ui.row(null, lines, null);
	}

	private JComponent stops(Map<Integer, Long> wanted, JPanel body)
	{
		List<Shopping> matches = Shopping.stops(data, wanted, context.access(), context.members());
		Map<Shopping, Trip> travel = new HashMap<>();
		Map<Shopping, Set<WorldPoint>> places = new HashMap<>();
		for (Shopping stop : matches)
		{
			Set<WorldPoint> points = Arrays.stream(stop.shop.places).filter(Place::hasPoint)
				.map(p -> new WorldPoint(p.x, p.y, p.plane)).collect(Collectors.toSet());
			if (!points.isEmpty())
			{
				places.put(stop, points);
			}
		}
		Comparator<Shopping> order = Comparator.comparingInt((Shopping stop) -> -stop.covered)
			.thenComparingDouble(stop -> -stop.coverage)
			.thenComparing(stop -> stop.unavailable).thenComparing(stop -> stop.uncertain)
			.thenComparingInt(stop -> travel.containsKey(stop) ? travel.get(stop).ticks() : Integer.MAX_VALUE)
			.thenComparing(stop -> stop.shop.name);
		Section<Shopping> list = new Section<>("Shop matches", null, context.rowsPerPage(),
			() -> matches.stream().sorted(order).collect(Collectors.toList()),
			stop -> stopRow(stop, wanted.size(), places.get(stop), travel.get(stop), body), "No shops stock these items");
		list.keep(stopsView).filter(stop -> stop.shop.name, false, "Filter shops")
			.extra(Ui.wrapped("Full items first, then partial stock, access and time. ~ marks estimates. "
				+ "Actual prices and stock may vary.", Ui.DIM, Ui.INNER - 20));
		if (router.canMeasure())
		{
			Timer settle = new Timer(SETTLE_MS, e ->
			{
				if (list.getParent() == body && SwingUtilities.getAncestorOfClass(FieldGuidePanel.class, list) != null)
				{
					list.refill();
				}
			});
			settle.setRepeats(false);
			places.forEach((stop, points) -> travel.put(stop, new Trip(points, settle::restart)));
		}
		if (router.installed() && !places.isEmpty())
		{
			Ui.Flat clear = new Ui.Flat("Clear path", null, "Remove the current route", router::clear);
			clear.setEnabled(router.canRoute());
			list.extra(clear);
		}
		return list.refill();
	}

	private JComponent stopRow(Shopping stop, int size, Set<WorldPoint> points, Trip trip, JPanel body)
	{
		JPanel lines = Ui.list(2);
		lines.add(shopName(stop.shop));
		lines.add(Ui.line(Ui.label(stop.covered + " of " + size + " covered", Ui.TEXT, true),
			points == null ? null : route(points, trip)));
		if (!stop.costs.isEmpty())
		{
			lines.add(Ui.wrapped(Ui.esc(stop.total()), Ui.ACCENT, Ui.INNER - 32));
		}
		for (String line : stop.lines)
		{
			lines.add(Ui.wrapped(Ui.esc(line), Ui.DIM, Ui.INNER - 32));
		}
		if (!stop.available.isEmpty())
		{
			String title = stop.uncertain || stop.unavailable ? "Check off confirmed items" : "Check off these quantities";
			lines.add(new Ui.Flat(title, null, "Subtract these quantities from the list only. No in-game actions.", () ->
			{
				planning.checkOff(stop.available);
				showShoppingList();
				showShopping(body);
			}));
		}
		return Ui.row(null, lines, null).fade(fade(stop.shop.members));
	}

	// Money makers

	/**
	 * The start page's Money makers list: a drop-down of ways to make money, then each way the picked one makes a
	 * profit, best per item first, once the GE prices it needs come in. {@code closed} keeps whether it is open.
	 */
	JComponent moneyMakers(Set<String> closed)
	{
		MoneyMakers.Mode[] modes = MoneyMakers.Mode.values();
		JComboBox<String> pick = Ui.combo("What to buy, and where to sell it",
			Arrays.stream(modes).map(m -> m.label).toArray(String[]::new));
		pick.setSelectedIndex(moneyMode);
		JComboBox<String> only = Ui.combo("Hide recipes above your known real levels. Boosts and quests are ignored",
			"All recipes", "Only levels I have");
		only.setVisible(modes[moneyMode] == MoneyMakers.Mode.RECIPES && context.access().known);
		JComboBox<String> area = Ui.combo("Exclude shops marked Wilderness before choosing where to buy and sell",
			"All shops", "Avoid Wilderness");
		area.setVisible(modes[moneyMode].shops);
		JComboBox<String> sort = Ui.combo("Sort deals by profit per item, lowest starting cost or item name",
			"Profit first", "Lowest cost", "Item name");
		sort.setSelectedIndex(moneyOrder);
		JTextField budget = Planning.input(moneyBudget,
			"Maximum cost for one purchase or make, excluding tools. Clear for all deals.");
		JLabel max = Ui.label("Max gp", Ui.TEXT, true);
		max.setToolTipText(budget.getToolTipText());
		JLabel about = Ui.label(about(modes[moneyMode]), Ui.DIM, true);
		List<MoneyMakers.Deal> all = new ArrayList<>();
		List<MoneyMakers.Deal> deals = new ArrayList<>();
		Section<MoneyMakers.Deal> section = new Section<>(MONEY_MAKERS, null, context.rowsPerPage(), () -> deals,
			this::deal, LOADING)
			.filter(d -> data.items[d.item].label() + " " + d.where, true, filterHint(modes[moneyMode]))
			.keep(moneyView).controls(pick).controls(only).controls(area)
			.extra(Ui.line(sort, Ui.line(max, budget))).extra(about).remember(closed).pending();
		Runnable filter = () ->
		{
			deals.clear();
			String amount = budget.getText().trim();
			long limit = amount.isEmpty() ? Long.MAX_VALUE : Planning.positive(amount);
			if (limit == 0 && !"0".equals(amount))
			{
				section.empty("Enter 0 to 2,147,483,647 gp or clear Max gp");
				return;
			}
			boolean levels = only.isVisible() && only.getSelectedIndex() == 1;
			boolean tooCostly = false;
			for (MoneyMakers.Deal deal : all)
			{
				if (!levels || !deal.locked)
				{
					if (deal.start <= limit)
					{
						deals.add(deal);
					}
					else
					{
						tooCostly = true;
					}
				}
			}
			// The source is already ranked by profit, which breaks ties in both alternative orders.
			if (sort.getSelectedIndex() == 1)
			{
				deals.sort(Comparator.comparingLong(d -> d.start));
			}
			else if (sort.getSelectedIndex() == 2)
			{
				deals.sort(Comparator.comparing(d -> data.items[d.item].label(), String.CASE_INSENSITIVE_ORDER));
			}
			int min = context.profit().min;
			boolean missing = modes[pick.getSelectedIndex()].needsRune(context.profit())
				&& moneyPrices.getOrDefault(MoneyMakers.NATURE_RUNE, 0L) <= 0;
			section.empty(missing ? "Nature rune price unknown" : tooCostly ? "No deals within this starting budget"
				: levels && !all.isEmpty() ? "These recipes need higher levels"
				: "Nothing makes " + (min > 1 ? Ui.num(min) + " gp" : "a profit") + " this way at today's prices");
		};
		Runnable refilter = () ->
		{
			filter.run();
			section.firstPage();
		};
		only.addActionListener(e -> refilter.run());
		sort.addActionListener(e ->
		{
			moneyOrder = sort.getSelectedIndex();
			refilter.run();
		});
		budget.getDocument().addDocumentListener(Ui.onChange(() ->
		{
			moneyBudget = budget.getText();
			refilter.run();
		}));
		Runnable calculate = () ->
		{
			MoneyMakers.Mode mode = modes[pick.getSelectedIndex()];
			all.clear();
			all.addAll(MoneyMakers.deals(data, mode, i -> moneyPrices.getOrDefault(data.items[i].iconId(), 0L),
				context.profit(), context.access(), context.members(), context.hideLocked(), area.getSelectedIndex() == 1));
			filter.run();
		};
		area.addActionListener(e ->
		{
			calculate.run();
			section.firstPage();
		});
		Runnable load = () ->
		{
			MoneyMakers.Mode mode = modes[pick.getSelectedIndex()];
			int[] ids = MoneyMakers.priced(data, mode, context.profit());
			area.setEnabled(false);
			only.setEnabled(false);
			budget.setEnabled(false);
			sort.setEnabled(false);
			int ticket = ++moneyLoads;
			Consumer<Map<Integer, Long>> fill = prices ->
			{
				// An answer to an older load (another mode, or a start page since rebuilt) is dropped.
				if (ticket != moneyLoads)
				{
					return;
				}
				moneyPrices.putAll(prices);
				area.setEnabled(true);
				only.setEnabled(true);
				budget.setEnabled(true);
				sort.setEnabled(true);
				calculate.run();
				section.loaded().refill();
			};
			// Prices already in from an earlier look show at once, rather than "Loading prices…" again; fresh
			// ones still come and refill the list.
			if (Arrays.stream(ids).allMatch(moneyPrices::containsKey))
			{
				fill.accept(Map.of());
			}
			if (ids.length > 0)
			{
				context.gePrices(ids, fill);
			}
		};
		pick.addActionListener(e ->
		{
			moneyMode = pick.getSelectedIndex();
			only.setVisible(modes[moneyMode] == MoneyMakers.Mode.RECIPES && context.access().known);
			area.setVisible(modes[moneyMode].shops);
			about.setText(about(modes[moneyMode]));
			all.clear();
			deals.clear();
			section.hint(filterHint(modes[moneyMode])).empty(LOADING).pending().firstPage();
			load.run();
		});
		return section.onOpen(load).refill();
	}

	/** The line under the Money makers drop-down: what the picked way does, and that its profits are per item. */
	private static String about(MoneyMakers.Mode mode)
	{
		return Ui.wrappedText(mode.tip + (mode.shops ? "; profit per item at default stock" : "; profit per item"),
			Ui.INNER - 2 * Ui.PAD);
	}

	/** What the Money makers filter box offers to match: the alch and recipe ways have no shops to name. */
	private static String filterHint(MoneyMakers.Mode mode)
	{
		return mode.shops ? "Filter items or shops" : mode == MoneyMakers.Mode.RECIPES ? "Filter items or tools" : "Filter items";
	}

	/** A Money makers row: the item, where to buy and sell it, and the profit on one. A click opens the item. */
	private JComponent deal(MoneyMakers.Deal deal)
	{
		Item item = data.items[deal.item];
		String tip = Ui.tip(deal.tip);
		JLabel name = star(Ui.label(item.label(), Color.WHITE, false), item.members);
		JComponent where = where(deal, tip);
		// Muted while locked, so a deal the player can't do yet doesn't look like one they can.
		JLabel gain = Ui.label("+" + Ui.qty(deal.each) + " gp",
			deal.locked || deal.check != null ? Ui.MUTED : Margin.PROFIT, true);
		JLabel icon = Ui.itemIcon(itemManager, item.iconId());
		// The whole row explains itself on hover, not only its second line.
		for (JComponent part : new JComponent[]{name, where, gain, icon})
		{
			if (part != null)
			{
				part.setToolTipText(tip);
			}
		}
		// Only share the first line when both fit. Large profits can leave too little room for a single word.
		int width = Ui.INNER - 52 - gain.getPreferredSize().width - 6;
		JPanel center = Ui.list(2);
		if (name.getPreferredSize().width > width)
		{
			center.add(Ui.wrapName(name, Ui.INNER - 52));
			center.add(gain);
		}
		else
		{
			center.add(Ui.line(name, gain));
		}
		center.add(where);
		if (deal.needs != null)
		{
			center.add(Ui.wrapped(Ui.esc("Needs " + deal.needs), Ui.ACCENT, Ui.INNER - 52));
		}
		if (deal.check != null)
		{
			String check = context.access().known ? "Can't check: " : "Log in to check: ";
			center.add(Ui.wrapped(Ui.esc(check + deal.check), Ui.DIM, Ui.INNER - 52));
		}
		return Ui.row(icon, center, null).fade(fade(item.members))
			.click(() -> open.accept(new Ref(false, deal.item)));
	}

	/** Give each linked shop and the price comparison its own line so neither can squeeze the other out. */
	private JComponent where(MoneyMakers.Deal deal, String tip)
	{
		Color color = deal.locked ? Ui.MUTED : Ui.DIM;
		JPanel lines = Ui.list(1);
		int width = Ui.INNER - 52;
		for (int i = 0; i < deal.shops.length; i++)
		{
			Shop shop = data.shops[deal.shops[i]];
			String label = (i == 0 ? "" : "→ ") + shop.name;
			JLabel name = shop.owner == null ? Ui.label(label, color, true)
				: Ui.link(label, deal.locked ? Ui.DIM : Ui.ACCENT, true, () -> open.accept(new Ref(true, shop.owner)));
			name.setToolTipText(tip);
			lines.add(Ui.wrapName(name, width));
			if (Selling.wilderness(shop))
			{
				lines.add(Ui.label("Wilderness", Ui.LOSS, true));
			}
		}
		JLabel prices = Ui.wrapName(Ui.label(deal.prices, color, true), width);
		prices.setToolTipText(tip);
		lines.add(prices);
		if (moneyOrder == 1 || !moneyBudget.trim().isEmpty())
		{
			lines.add(Ui.wrapName(Ui.label("Start " + Ui.num(deal.start) + " gp", Ui.TEXT, true), width));
		}
		if (deal.batch != null)
		{
			JLabel batch = Ui.wrapName(Ui.label(deal.batch, color, true), width);
			batch.setToolTipText(tip);
			lines.add(batch);
		}
		return lines;
	}

	// Routing

	/** A row's travel time, which sets the route when clicked, as far as the route plugins allow; else null. */
	private JComponent route(Object target, Trip trip)
	{
		return trip == null && !router.canRoute() ? null : new Distance(trip, target);
	}

	/**
	 * Keep Path to closest in sync with filters across pages. Send a copy so a subsequent keystroke can't
	 * change a route that is still being processed. A single place has its own route and needs only Clear path.
	 */
	private <T> void routeAll(Section<T> section, boolean many, Function<List<T>, Set<WorldPoint>> targets)
	{
		if (!router.installed())
		{
			return;
		}
		Set<WorldPoint> points = new HashSet<>();
		boolean ready = router.canRoute();
		JPanel line = new JPanel(new GridLayout(1, 2, 4, 0));
		line.setOpaque(false);
		Ui.Flat closest = new Ui.Flat("Path to closest", null,
			ready ? "Route to the closest match across all pages, preferring open shops" : "Log in to show the way",
			() -> router.route(new HashSet<>(points)));
		section.onMatches(matches ->
		{
			points.clear();
			points.addAll(targets.apply(matches));
			closest.setEnabled(ready && !points.isEmpty());
		});
		Ui.Flat clear = new Ui.Flat("Clear path", null, ready ? "Remove the path from the map" : "Log in to show the way",
			router::clear);
		for (Ui.Flat button : many ? new Ui.Flat[]{closest, clear} : new Ui.Flat[]{clear})
		{
			button.setEnabled(ready);
			line.add(button);
		}
		section.extra(line);
	}

	/** One target's travel time from Shortest Path, asked when the trip is made; a failed one can be asked again. */
	private final class Trip
	{
		private final Object target;
		private final Runnable changed;
		private Routing.Result result;
		/** The label showing this trip while its row is on screen. */
		private Distance label;

		Trip(Object target, Runnable changed)
		{
			this.target = target;
			this.changed = changed;
			ask();
		}

		void ask()
		{
			result = null;
			router.measure(target, r ->
			{
				result = r;
				if (label != null)
				{
					label.update();
				}
				if (changed != null)
				{
					changed.run();
				}
			});
			if (label != null)
			{
				label.update();
			}
		}

		/** Travel ticks; unknown, unreachable and failed sort last. */
		int ticks()
		{
			return result == null || result.ticks() < 0 ? Integer.MAX_VALUE : result.ticks();
		}
	}

	/**
	 * A row's route control: the travel time when Shortest Path gives one, and an arrowhead when a click sets the
	 * route there. A click on a time that failed asks for it again instead.
	 */
	private final class Distance extends JLabel
	{
		private final Trip trip;
		private final boolean routes = router.canRoute();

		Distance(Trip trip, Object target)
		{
			this.trip = trip;
			if (trip != null)
			{
				trip.label = this;
			}
			setFont(FontManager.getRunescapeSmallFont());
			setHorizontalAlignment(RIGHT);
			setHorizontalTextPosition(LEADING);
			setIcon(routes ? Ui.ROUTE : null);
			Ui.ownClick(this);
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					if (!SwingUtilities.isLeftMouseButton(e))
					{
						return;
					}
					if (failed() && router.canMeasure())
					{
						trip.ask();
					}
					else if (routes)
					{
						router.route(target);
					}
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					if (routes || failed())
					{
						setForeground(Ui.ACCENT);
						setIcon(routes ? Ui.ROUTE_LIT : null);
					}
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					update();
				}
			});
			update();
		}

		private boolean failed()
		{
			return trip != null && trip.result != null && trip.result.failed();
		}

		void update()
		{
			Routing.Result r = trip == null ? null : trip.result;
			setText(trip == null ? "" : r == null ? "…" : r.text());
			setForeground(r != null && !r.failed() && !r.reached ? Ui.MUTED : Ui.DIM);
			setIcon(routes ? Ui.ROUTE : null);
			setCursor(Cursor.getPredefinedCursor(routes || failed() ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
			String time = trip == null ? "" : r == null ? "Waiting for Shortest Path"
				: r.failed() ? "Shortest Path gave no answer (" + r.reason + "); click to ask again"
				: r.reached ? "Travel time from Shortest Path: " + r.cost + " ticks" : "Shortest Path found no route";
			setToolTipText(!routes || failed() ? time : "<html>Click to set as the route destination"
				+ (time.isEmpty() ? "" : "<br>" + Ui.esc(time)) + "</html>");
		}
	}

	// Shared pieces

	/** A page's header card: icon, name and members star, a subtitle, the Wiki button, examine text and facts. */
	private JComponent card(JComponent icon, String name, int members, String subtitle, String examine,
		String wiki, List<?> facts)
	{
		JPanel top = new JPanel(new BorderLayout(6, 0));
		top.setOpaque(false);
		if (icon != null)
		{
			top.add(icon, BorderLayout.WEST);
		}
		// Stacked, so the bookmark button doesn't take the title's width.
		JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 2));
		buttons.setOpaque(false);
		if (wiki != null)
		{
			buttons.add(new Ui.Flat("Wiki", null, "Open this page on the OSRS Wiki in your browser",
				() -> LinkBrowser.browse(wiki)));
		}
		Bookmarks marks = context.bookmarks();
		if (marks != null)
		{
			// The page being built is the one page() was asked for.
			Ref ref = shown;
			JLabel[] chip = new JLabel[1];
			chip[0] = new Ui.Flat(null, null, null, () -> bookmark(chip[0], marks.toggle(ref)));
			buttons.add(bookmark(chip[0], marks.bookmarked(ref)));
		}
		if (buttons.getComponentCount() > 0)
		{
			JPanel east = new JPanel(new GridBagLayout());
			east.setOpaque(false);
			east.add(buttons);
			top.add(east, BorderLayout.EAST);
		}
		JPanel titles = Ui.list(2);
		titles.add(title(name, members, Ui.INNER - 12 - (icon == null ? 0 : icon.getPreferredSize().width + 6)
			- (buttons.getComponentCount() == 0 ? 0 : buttons.getPreferredSize().width + 6)));
		titles.add(Ui.wrapName(Ui.label(subtitle, Ui.DIM, true), Ui.INNER - 16 - (icon == null ? 0 : icon.getPreferredSize().width + 6)
			- (buttons.getComponentCount() == 0 ? 0 : buttons.getPreferredSize().width + 6)));
		top.add(titles, BorderLayout.CENTER);
		JPanel card = Ui.list(6);
		card.add(top);
		if (examine != null)
		{
			card.add(Ui.wrapped(Ui.esc(examine), Ui.TEXT, Ui.INNER - 12));
		}
		if (!facts.isEmpty())
		{
			card.add(Ui.rule());
			// Two short facts (an NPC's combat and hitpoints) share a line; an item's prices need the width.
			card.add(Ui.pairs(facts.size() <= 4 ? 2 : 1, facts));
		}
		return Ui.card(card);
	}

	/** A page's name in bold, wrapping onto a second line when it is wider than {@code width}, as it names the page. */
	private JLabel title(String name, int members, int width)
	{
		JLabel title = star(Ui.label(name, Color.WHITE, false), members);
		title.setFont(FontManager.getRunescapeBoldFont());
		return Ui.wrapName(title, width);
	}

	/** Shows on the header's bookmark button whether the page is bookmarked. */
	private static JLabel bookmark(JLabel chip, boolean on)
	{
		chip.setIcon(on ? Ui.BOOKMARKED : Ui.BOOKMARK);
		chip.setToolTipText(on ? "Bookmarked; click to remove" : "Bookmark this page on the start page");
		return chip;
	}

	/** The OSRS Wiki address of a page, with the version as the anchor when there is one. */
	static String wikiUrl(String page, String version)
	{
		String url = WIKI + wikiPart(page);
		return version == null ? url : url + "#" + wikiPart(version);
	}

	private static String wikiPart(String text)
	{
		return URLEncoder.encode(text.replace(' ', '_'), StandardCharsets.UTF_8).replace("%2F", "/");
	}

	static <T> void pair(List<T> cells, T name, T value)
	{
		cells.add(name);
		cells.add(value);
	}

	static String signed(int n)
	{
		return n < 0 ? String.valueOf(n) : "+" + n;
	}

	static String dash(Integer n)
	{
		return n == null ? "–" : String.valueOf(n);
	}
}
