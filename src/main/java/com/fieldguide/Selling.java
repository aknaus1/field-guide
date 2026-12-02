package com.fieldguide;

import com.fieldguide.GuideData.Buy;
import com.fieldguide.GuideData.Item;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntToLongFunction;

/**
 * Selling to shops for coins: what each shop pays this player for an item, from the shops' own buy rows and, for a
 * tradeable item that can be alched, the best-paying general store. Each one sold lowers what the shop pays for the
 * next by its delta per mille of the item's value, as buying raises a shop's price (see {@link Flip}).
 */
final class Selling
{
	/** More sales in a row than this count as never running out. */
	static final int ENDLESS = 10_000;

	/** One shop's price for one item, and whether the player can trade there. */
	static final class Sale
	{
		final int shop;
		final int pay;
		final double delta;
		final Access.Offer offer;

		Sale(int shop, int pay, double delta, Access.Offer offer)
		{
			this.shop = shop;
			this.pay = pay;
			this.delta = delta;
			this.offer = offer;
		}

		boolean locked()
		{
			return offer.status == Access.Status.LOCKED;
		}
	}

	private final GuideData data;
	private final Access access;
	private final boolean hideLocked;
	private final int coins;
	/** The general store that pays the most for anything, of those the player may sell to; -1 when none. */
	private final int general;

	Selling(GuideData data, Access access, boolean hideLocked)
	{
		this.data = data;
		this.access = access;
		this.hideLocked = hideLocked;
		coins = data.itemForId(995);
		int best = -1;
		for (int s = 0; s < data.shops.length; s++)
		{
			int[] gen = data.shops[s].gen;
			if (gen != null && allowed(s) && (best < 0 || gen[0] > data.shops[best].gen[0]))
			{
				best = s;
			}
		}
		general = best;
	}

	private boolean allowed(int shop)
	{
		return !hideLocked || access.selling(data, shop, 0, coins).status != Access.Status.LOCKED;
	}

	/** The shops that pay coins for an item and that the player may sell to, the best price first. */
	List<Sale> sales(int item)
	{
		List<Sale> sales = new ArrayList<>();
		Set<Integer> shops = new HashSet<>();
		for (int row : data.itemBuys[item])
		{
			Buy buy = data.buys[row];
			Access.Offer offer = access.selling(data, buy.shop, buy.pay, buy.currency);
			if (buy.currency == coins && buy.pay > 0 && !(hideLocked && offer.status == Access.Status.LOCKED))
			{
				sales.add(new Sale(buy.shop, buy.pay, buy.delta, offer));
				shops.add(buy.shop);
			}
		}
		Item it = data.items[item];
		// An item that can't be alched (bonds, event and league cosmetics, item sets) isn't counted: its value is often
		// far above what it trades for, and shops refuse some of them (the Wiki: bonds are never sold in shops).
		if (general >= 0 && it.tradeable == 1 && it.value != null && it.highAlch != null && it.highAlch > 0
			&& item != coins && !shops.contains(general))
		{
			int[] gen = data.shops[general].gen;
			int pay = (int) (it.value * (long) gen[0] / 1000);
			if (pay > 0)
			{
				sales.add(new Sale(general, pay, gen[1], access.selling(data, general, pay, coins)));
			}
		}
		sales.sort(Comparator.comparingInt((Sale s) -> -s.pay).thenComparing(Sale::locked));
		return sales;
	}

	/** What the shop pays for the next one after {@code sold} more than it holds by default. */
	static long payAt(int pay, Integer value, double delta, int sold)
	{
		long drop = value == null ? 0 : (long) Math.floor(value * delta / 1000 * sold + 1e-6);
		return Math.max(0, pay - drop);
	}

	/** How many in a row each make at least {@code min}, by {@code gain} for the k-th; up to {@link #ENDLESS}. */
	static int units(IntToLongFunction gain, int limit, int min)
	{
		int k = 0;
		while (k < Math.min(limit, ENDLESS) && gain.applyAsLong(k) >= min)
		{
			k++;
		}
		return k;
	}

	/**
	 * For a tooltip: "12 sold in a row each make at least the minimum profit", or, when the price never moves, that
	 * the Wiki gives no
	 * change (a delta of 0 often means it doesn't say).
	 */
	static String unitsText(int units, String verb)
	{
		return units >= ENDLESS ? "the Wiki gives no change in price as you trade, so only the first is sure"
			: Ui.num(units) + " " + verb + " in a row each make at least the minimum profit";
	}
}
