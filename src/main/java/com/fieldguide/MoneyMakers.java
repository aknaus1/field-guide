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
	}

	/** One way to make money: the item, the profit on one, the line under its name and where its numbers come from. */
	static final class Deal
	{
		final int item;
		final long each;
		final String where;
		final String tip;
		/** Whether a shop on the way doesn't trade with this player yet. */
		final boolean locked;
		/** What the player needs first, such as "Lunar Diplomacy"; null when nothing is locked. */
		final String needs;
		/** The shops {@link #where} names, in the order it names them, by index in the snapshot's shops. */
		final int[] shops;

		Deal(int item, long each, String where, String tip, String needs, int... shops)
		{
			this.item = item;
			this.each = each;
			this.where = where;
			this.tip = tip;
			this.needs = needs;
			this.locked = needs != null;
			this.shops = shops;
		}
	}

	private static final String ARROW = " → ";

	private MoneyMakers()
	{
	}

	/** The game ids whose GE prices {@code mode} needs, each once. */
	static int[] priced(GuideData data, Mode mode)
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
			case SHOP_SHOP:
				// Shop prices only, but the list still waits on one price like the rest.
				items = IntStream.empty();
				break;
			case RECIPES:
				items = Arrays.stream(data.recipes).flatMapToInt(r -> IntStream.concat(IntStream.of(r.outputItem()),
					Arrays.stream(r.materials).mapToInt(m -> (int) m[0])));
				break;
			default:
				items = IntStream.range(0, data.stock.length).map(r -> data.stock[r].item);
		}
		return IntStream.concat(items.map(i -> data.items[i].iconId()), IntStream.of(NATURE_RUNE))
			.filter(id -> id > 0).distinct().toArray();
	}

	/**
	 * Every way {@code mode} makes at least the settings' minimum per item, best first. {@code price} gives an item
	 * record's GE price, 0 when it has none; shops that turn the player away are left out when {@code hideLocked}.
	 */
	static List<Deal> deals(GuideData data, Mode mode, IntToLongFunction price, Profit settings, Access access,
		boolean hideLocked)
	{
		int nature = data.itemForId(NATURE_RUNE);
		long rune = settings.nature && nature >= 0 ? Math.max(0, price.applyAsLong(nature)) : 0;
		List<Deal> deals = new ArrayList<>();
		switch (mode)
		{
			case GE_ALCH:
				geAlch(data, price, settings, rune, deals);
				break;
			case RECIPES:
				recipes(data, price, settings, deals);
				break;
			case GE_SHOP:
				geShop(data, price, settings, new Selling(data, access, hideLocked), deals);
				break;
			case SHOP_SHOP:
				shopShop(data, settings, access, new Selling(data, access, hideLocked), hideLocked, deals);
				break;
			default:
				shops(data, mode, price, settings, rune, access, hideLocked, deals);
		}
		deals.sort(Comparator.comparingLong((Deal d) -> -d.each).thenComparing(d -> data.items[d.item].name));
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
		Access access, boolean hideLocked, List<Deal> deals)
	{
		boolean alch = mode == Mode.SHOP_ALCH;
		for (Stock stock : data.stock)
		{
			Item item = data.items[stock.item];
			if (alch ? item.highAlch == null || item.highAlch <= 0 : !Margin.priceable(item))
			{
				continue;
			}
			Access.Offer offer = access.offer(data, stock);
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
			deals.add(new Deal(stock.item, flip.each, shop + " · " + Ui.num(offer.price) + ARROW
				+ Ui.num(alch ? item.highAlch : ge), tip, reason(offer), stock.shop));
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
				deals.add(new Deal(i, each, "GE " + Ui.num(ge) + ARROW + "alch " + Ui.num(item.highAlch),
					"Buys for " + Ui.num(ge) + " on the GE and alchs for " + Ui.num(item.highAlch) + rune(rune)
						+ (item.buyLimit != null ? "; the GE sells " + Ui.num(item.buyLimit) + " per 4 hours" : ""),
					null));
			}
		}
	}

	/** "Grum's Gold Exchange. pays 1,417", saying when it is a general store's share of the value. */
	private static String sold(GuideData data, Selling.Sale sale)
	{
		int[] gen = data.shops[sale.shop].gen;
		return data.shops[sale.shop].name + " pays " + Ui.num(sale.pay)
			+ (gen != null ? " (a general store: " + Ui.qty(gen[0] / 10.0) + "% of the value)" : "");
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
			int units = Selling.units(k -> Selling.payAt(sale.pay, item.value, sale.delta, k) - ge, Selling.ENDLESS,
				settings.min);
			// The shop first, as in Shop to GE, so a cut line loses the tail of a price, not where to go.
			deals.add(new Deal(i, sale.pay - ge, data.shops[sale.shop].name + " · " + Ui.num(ge) + ARROW
				+ Ui.num(sale.pay), "Buys for " + Ui.num(ge) + " on the GE; " + sold(data, sale) + "; "
				+ Selling.unitsText(units, "sold") + needs(sale.offer), reason(sale.offer), sale.shop));
		}
	}

	private static void shopShop(GuideData data, Profit settings, Access access, Selling selling, boolean hideLocked,
		List<Deal> deals)
	{
		for (int i = 0; i < data.items.length; i++)
		{
			// The cheapest coin price any shop sells it to this player for.
			Stock cheapest = null;
			Access.Offer buy = null;
			for (int row : data.itemStock[i])
			{
				Stock stock = data.stock[row];
				Access.Offer offer = access.offer(data, stock);
				boolean coins = offer.currency >= 0 && "Coins".equals(data.items[offer.currency].name);
				// As for a flip, a row whose stock isn't known (or is none) can't say how many to buy.
				boolean stocked = stock.stock != GuideData.UNKNOWN && stock.stock != 0;
				if (coins && stocked && offer.price > 0 && !(hideLocked && offer.status == Access.Status.LOCKED)
					&& (buy == null || offer.price < buy.price))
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
			int units = Selling.units(k -> Selling.payAt(sale.pay, item.value, sale.delta, k)
				- Flip.unitPrice(price, item.value == null ? 0 : item.value, from.delta, k),
				from.stock == GuideData.INFINITE ? Selling.ENDLESS : from.stock, settings.min);
			String shop = data.shops[from.shop].name;
			// Both shops, the line's point, fill it; the prices are in the tooltip.
			deals.add(new Deal(i, sale.pay - price, shop + ARROW + data.shops[sale.shop].name, "Costs " + Ui.num(price) + " at " + shop + "; " + sold(data, sale)
				+ "; " + Selling.unitsText(units, "bought and sold") + needs(buy) + needs(sale.offer),
				reason(buy, sale.offer), from.shop, sale.shop));
		}
	}

	/** What the locked ones of {@code offers} need, joined; null when none is locked. */
	private static String reason(Access.Offer... offers)
	{
		String joined = Arrays.stream(offers).filter(o -> o.status == Access.Status.LOCKED).map(o -> o.reason)
			.distinct().collect(Collectors.joining("; "));
		return joined.isEmpty() ? null : joined;
	}

	private static String needs(Access.Offer offer)
	{
		return offer.status == Access.Status.LOCKED ? ". Needs " + offer.reason : "";
	}

	private static void recipes(GuideData data, IntToLongFunction price, Profit settings, List<Deal> deals)
	{
		for (Recipe recipe : data.recipes)
		{
			if (recipe.materials.length == 0)
			{
				continue;
			}
			Margin margin = Margin.of(data, recipe, price, settings);
			long each = margin.value - margin.cost;
			if (margin.cost < 0 || margin.value < 0 || each < settings.min)
			{
				continue;
			}
			Object[] skill = recipe.skillRows == null || recipe.skillRows.length == 0 ? null : recipe.skillRows[0];
			String level = skill == null ? "" : skill[0] + " " + ((Number) skill[1]).intValue() + " · ";
			deals.add(new Deal(recipe.outputItem(), each, level + Ui.num(margin.cost) + ARROW + Ui.num(margin.value),
				"One make: the materials cost " + Ui.num(margin.cost) + " on the GE and the output sells for "
					+ Ui.num(margin.value) + ", " + settings.selling(data.items[recipe.outputItem()]).taxNote()
					+ "; tools aren't used up", null));
		}
	}
}
