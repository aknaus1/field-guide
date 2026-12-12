package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Recipe;
import com.fieldguide.GuideData.Stock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The start page's Money makers: ways to turn coins into more coins at Grand Exchange guide prices, the most profit
 * per item first. Each mode buys somewhere and sells somewhere else; the {@link Profit} settings say what counts.
 */
final class MoneyMakers
{
	/** The nature rune's game id, which every high alch uses up. */
	static final int NATURE_RUNE = 561;

	enum Mode
	{
		SHOP_GE("Shop to GE", "Buy from a shop, sell on the GE", true),
		GE_ALCH("GE to high alch", "Buy on the GE, cast High Level Alchemy", false),
		SHOP_ALCH("Shop to high alch", "Buy from a shop, cast High Level Alchemy", true),
		RECIPES("Make and sell", "Buy materials, make it, sell on the GE", false),
		GE_SHOP("GE to shop", "Buy on the GE, sell to a shop", true),
		SHOP_SHOP("Shop to shop", "Buy from one shop, sell to another", true);

		final String label;
		final String tip;
		/** Whether its rows name a shop, so the filter can match one. */
		final boolean shops;

		Mode(String label, String tip, boolean shops)
		{
			this.label = label;
			this.tip = tip;
			this.shops = shops;
		}

		boolean needsRune(Profit settings)
		{
			return settings.nature && (this == GE_ALCH || this == SHOP_ALCH);
		}
	}

	/** One way to make money: the item, the profit on one, the line under its name and where its numbers come from. */
	static final class Deal
	{
		final int item;
		final double each;
		/** Coins needed for the first purchase or make, excluding reusable tools. */
		final long start;
		final String where;
		final String prices;
		/** Profit for consecutive trades from default stock, where the shop's price changes are known. */
		final String batch;
		final String tip;
		/** Whether a shop or recipe is known to be locked. */
		final boolean locked;
		/** What the player needs first, such as "Lunar Diplomacy"; null when nothing is locked. */
		final String needs;
		/** Requirements the plugin can't verify, distinct from a known lock. */
		final String check;
		/** The shops {@link #where} names, in the order it names them, by index in the snapshot's shops. */
		final int[] shops;

		Deal(GuideData data, int item, double each, long start, String prices, String tip, String batch,
			String needs, String check, int... shops)
		{
			this.item = item;
			this.each = each;
			this.start = start;
			this.prices = prices;
			this.where = shops.length == 0 ? prices : Arrays.stream(shops).mapToObj(s -> data.shops[s].name)
				.collect(Collectors.joining(ARROW)) + " · " + prices;
			this.tip = tip;
			this.batch = batch;
			this.needs = needs;
			this.check = check;
			this.locked = needs != null;
			this.shops = shops;
		}
	}

	private static final String ARROW = " → ";

	private MoneyMakers()
	{
	}

	/** The game ids whose GE prices {@code mode} needs, each once. */
	static int[] priced(GuideData data, Mode mode, Profit settings)
	{
		IntStream items;
		switch (mode)
		{
			case GE_ALCH:
				items = IntStream.range(0, data.items.length).filter(i -> alchable(data.items[i]));
				break;
			case GE_SHOP:
				items = IntStream.range(0, data.items.length).filter(i -> Margin.priceable(data.items[i]));
				break;
			case SHOP_ALCH:
			case SHOP_SHOP:
				items = IntStream.empty();
				break;
			case RECIPES:
				items = Arrays.stream(data.recipes).flatMapToInt(r -> IntStream.concat(IntStream.of(r.outputItem()),
					Arrays.stream(r.materials).mapToInt(m -> (int) m[0])));
				break;
			default:
				items = IntStream.range(0, data.stock.length).map(r -> data.stock[r].item);
		}
		IntStream ids = items.filter(i -> Margin.priceable(data.items[i])).map(i -> data.items[i].iconId());
		return IntStream.concat(ids, mode.needsRune(settings) ? IntStream.of(NATURE_RUNE) : IntStream.empty())
			.filter(id -> id > 0).distinct().toArray();
	}

	/**
	 * Every way {@code mode} makes at least the settings' minimum per item, best first. {@code price} gives an item
	 * record's GE price, 0 when it has none; shops that turn the player away are left out when {@code hideLocked}.
	 */
	static List<Deal> deals(GuideData data, Mode mode, IntToLongFunction price, Profit settings, Access access,
		Boolean member, boolean hideLocked, boolean avoidWilderness)
	{
		long rune = 0;
		if (mode.needsRune(settings))
		{
			int nature = data.itemForId(NATURE_RUNE);
			rune = nature >= 0 ? price.applyAsLong(nature) : 0;
			if (rune <= 0)
			{
				return List.of();
			}
		}
		List<Deal> deals = new ArrayList<>();
		switch (mode)
		{
			case GE_ALCH:
				geAlch(data, price, settings, rune, deals);
				break;
			case RECIPES:
				recipes(data, price, settings, access, deals);
				break;
			case GE_SHOP:
				geShop(data, price, settings, new Selling(data, access, member, hideLocked, avoidWilderness), deals);
				break;
			case SHOP_SHOP:
				shopShop(data, settings, access, member, hideLocked, avoidWilderness, deals);
				break;
			default:
				shops(data, mode, price, settings, rune, access, member, hideLocked, avoidWilderness, deals);
		}
		deals.sort(Comparator.comparingDouble((Deal d) -> -d.each).thenComparing(d -> d.locked)
			.thenComparing(d -> d.check != null).thenComparing(d -> data.items[d.item].name));
		return deals;
	}

	private static boolean alchable(Item item)
	{
		return Margin.priceable(item) && item.highAlch != null && item.highAlch > 0;
	}

	private static String rune(long rune)
	{
		return rune > 0 ? ", less a " + Ui.num(rune) + " gp nature rune" : " (nature rune not counted)";
	}

	private static void shops(GuideData data, Mode mode, IntToLongFunction price, Profit settings, long rune,
		Access access, Boolean member, boolean hideLocked, boolean avoidWilderness, List<Deal> deals)
	{
		boolean alch = mode == Mode.SHOP_ALCH;
		for (Stock stock : data.stock)
		{
			Item item = data.items[stock.item];
			if (avoidWilderness && Selling.wilderness(data.shops[stock.shop])
				|| (alch ? item.highAlch == null || item.highAlch <= 0 : !Margin.priceable(item)))
			{
				continue;
			}
			Access.Offer offer = access.offer(data, stock, member);
			boolean locked = offer.status == Access.Status.LOCKED;
			if (offer.currency < 0 || !"Coins".equals(data.items[offer.currency].name) || locked && hideLocked)
			{
				continue;
			}
			long ge = alch ? 0 : price.applyAsLong(stock.item);
			Profit selling = settings.selling(item);
			Flip flip = alch ? Flip.at(offer.price, item.value, stock.stock, stock.delta, item.highAlch - rune, settings)
				: Flip.of(offer.price, item.value, stock.stock, stock.delta, ge, selling);
			if (flip == null)
			{
				continue;
			}
			String shop = data.shops[stock.shop].name;
			String sale = alch ? "alchs for " + Ui.num(item.highAlch) + rune(rune)
				: "sells for " + Ui.num(ge) + " on the GE, " + selling.taxNote();
			// The flip's own line without its "Flip: ": how far to buy down, or the profit on each.
			String tip = "Costs " + Ui.num(offer.price) + " at " + shop + "; " + sale + "; "
				+ flip.text().substring("Flip: ".length()) + (locked ? ". Needs " + offer.reason : "");
			String batch = flip.endless ? "Unlimited stock" : new Selling.Batch(flip.bought, flip.profit, false).summary();
			deals.add(new Deal(data, stock.item, flip.each, offer.price + rune, Ui.num(offer.price) + ARROW
				+ Ui.num(alch ? item.highAlch : ge), tip, batch, reason(Access.Status.LOCKED, offer),
				reason(Access.Status.UNKNOWN, offer), stock.shop));
		}
	}

	private static void geAlch(GuideData data, IntToLongFunction price, Profit settings, long rune, List<Deal> deals)
	{
		Set<Integer> seen = new HashSet<>();
		for (int i = 0; i < data.items.length; i++)
		{
			Item item = data.items[i];
			long ge = alchable(item) && seen.add(item.iconId()) ? price.applyAsLong(i) : 0;
			// Bought on the GE, so no tax: the alch brings its value, less the rune.
			long each = item.highAlch == null ? 0 : item.highAlch - ge - rune;
			if (ge > 0 && each >= settings.min)
			{
				deals.add(new Deal(data, i, each, ge + rune, "GE " + Ui.num(ge) + ARROW + "alch " + Ui.num(item.highAlch),
					"Buys for " + Ui.num(ge) + " on the GE and alchs for " + Ui.num(item.highAlch) + rune(rune)
						+ (item.buyLimit != null ? "; the GE sells " + Ui.num(item.buyLimit) + " per 4 hours" : ""),
					null, null, null));
			}
		}
	}

	/** "Grum's Gold Exchange. pays 1,417", saying when it is a general store's share of the value. */
	private static String sold(GuideData data, Selling.Sale sale)
	{
		int[] gen = data.shops[sale.shop].gen;
		return data.shops[sale.shop].name + " pays " + Ui.num(sale.pay)
			+ (sale.estimated ? " (a general store: " + Ui.qty(gen[0] / 10.0) + "% of the value)" : "");
	}

	private static void geShop(GuideData data, IntToLongFunction price, Profit settings, Selling selling,
		List<Deal> deals)
	{
		Set<Integer> seen = new HashSet<>();
		for (int i = 0; i < data.items.length; i++)
		{
			Item item = data.items[i];
			long ge = Margin.priceable(item) && seen.add(item.iconId()) ? price.applyAsLong(i) : 0;
			List<Selling.Sale> sales = ge > 0 ? selling.sales(i) : List.of();
			if (sales.isEmpty() || sales.get(0).pay - ge < settings.min)
			{
				continue;
			}
			// Bought on the GE, so no tax; each one sold lowers what the shop pays.
			Selling.Sale sale = sales.get(0);
			Selling.Batch batch = Selling.batch(sale, item.value, null, ge, settings.min);
			deals.add(new Deal(data, i, sale.pay - ge, ge, Ui.num(ge) + ARROW
				+ Ui.num(sale.pay), "Buys for " + Ui.num(ge) + " on the GE; " + sold(data, sale) + "; "
				+ batch.tip("sold") + needs(sale.offer), batch.summary(), reason(Access.Status.LOCKED, sale.offer),
				reason(Access.Status.UNKNOWN, sale.offer), sale.shop));
		}
	}

	private static void shopShop(GuideData data, Profit settings, Access access, Boolean member, boolean hideLocked,
		boolean avoidWilderness, List<Deal> deals)
	{
		Selling selling = new Selling(data, access, member, hideLocked, avoidWilderness);
		for (int i = 0; i < data.items.length; i++)
		{
			// The cheapest coin price any shop sells it to this player for.
			Stock cheapest = null;
			Access.Offer buy = null;
			for (int row : data.itemStock[i])
			{
				Stock stock = data.stock[row];
				if (avoidWilderness && Selling.wilderness(data.shops[stock.shop]))
				{
					continue;
				}
				Access.Offer offer = access.offer(data, stock, member);
				boolean coins = offer.currency >= 0 && "Coins".equals(data.items[offer.currency].name);
				// As for a flip, a row whose stock isn't known (or is none) can't say how many to buy.
				boolean stocked = stock.stock != GuideData.UNKNOWN && stock.stock != 0;
				if (coins && stocked && offer.price > 0 && !(hideLocked && offer.status == Access.Status.LOCKED)
					&& (buy == null || offer.price < buy.price || offer.price == buy.price
						&& offer.status == Access.Status.OPEN && buy.status != Access.Status.OPEN))
				{
					cheapest = stock;
					buy = offer;
				}
			}
			Stock from = cheapest;
			Selling.Sale sale = from == null ? null : selling.sales(i).stream().filter(s -> s.shop != from.shop)
				.findFirst().orElse(null);
			if (sale == null || sale.pay - buy.price < settings.min)
			{
				continue;
			}
			Item item = data.items[i];
			int price = buy.price;
			Selling.Batch batch = Selling.batch(sale, item.value, from, price, settings.min);
			String shop = data.shops[from.shop].name;
			deals.add(new Deal(data, i, sale.pay - price, price, Ui.num(price) + ARROW + Ui.num(sale.pay),
				"Costs " + Ui.num(price) + " at " + shop + "; " + sold(data, sale)
				+ "; " + batch.tip("bought and sold") + needs(buy) + needs(sale.offer), batch.summary(),
				reason(Access.Status.LOCKED, buy, sale.offer), reason(Access.Status.UNKNOWN, buy, sale.offer),
				from.shop, sale.shop));
		}
	}

	/** Join the requirements of the buying and selling shops with a given status. */
	private static String reason(Access.Status status, Access.Offer... offers)
	{
		String joined = Arrays.stream(offers).filter(o -> o.status == status).map(o -> o.reason)
			.distinct().collect(Collectors.joining("; "));
		return joined.isEmpty() ? null : joined;
	}

	private static String needs(Access.Offer offer)
	{
		return offer.status == Access.Status.LOCKED ? ". Needs " + offer.reason : "";
	}

	private static void recipes(GuideData data, IntToLongFunction price, Profit settings, Access access, List<Deal> deals)
	{
		for (Recipe recipe : data.recipes)
		{
			double qty = recipe.output[1];
			if (recipe.materials.length == 0 || qty <= 0)
			{
				continue;
			}
			Margin margin = Margin.of(data, recipe, price, settings);
			double total = margin.rawValue - margin.rawCost;
			// Keep the integral sale price intact. Multiplying by a yield such as 0.66 and dividing back can
			// put an exact 1 gp profit just below the minimum.
			double each = margin.unitValue - margin.rawCost / qty;
			if (margin.cost < 0 || margin.value < 0 || each < settings.min)
			{
				continue;
			}
			Object[] skill = recipe.skillRows == null || recipe.skillRows.length == 0 ? null : recipe.skillRows[0];
			String level = skill == null ? "" : skill[0] + " " + ((Number) skill[1]).intValue() + " · ";
			String batch = qty == 1 ? "" : " · " + Ui.qty(qty) + " made · +" + Ui.qty(total) + " gp total";
			String tools = recipe.tools == null || recipe.tools.length == 0 ? ""
				: " · " + Arrays.stream(recipe.tools).mapToObj(i -> data.items[i].label()).collect(Collectors.joining(", "));
			String[] needs = access.levelsShort(recipe.skillRows);
			// A fractional ingredient can be consumed over several makes, but is bought whole up front.
			long start = margin.cost;
			if (Arrays.stream(recipe.materials).anyMatch(m -> m[1] != Math.rint(m[1])))
			{
				start = Planning.materials(recipe, 1).entrySet().stream()
					.mapToLong(e -> Margin.price(data, e.getKey(), price) * e.getValue()).sum();
			}
			deals.add(new Deal(data, recipe.outputItem(), each, start, level + Ui.qty(margin.rawCost) + ARROW + Ui.qty(margin.rawValue)
				+ batch + tools, "One make: the materials cost " + Ui.qty(margin.rawCost) + " on the GE and the output sells for "
					+ Ui.qty(margin.rawValue) + ", " + settings.selling(data.items[recipe.outputItem()]).taxNote()
					+ "; tools aren't used up", null, needs == null ? null : needs[0], null));
		}
	}
}
