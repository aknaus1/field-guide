package com.fieldguide;

import com.fieldguide.GuideData.Buy;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Shop;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Selling to shops for coins: what each shop pays this player for an item, from the shops' own buy rows and, for a
 * tradeable item that can be alched, the best-paying general store. Each one sold lowers what the shop pays for the
 * next by its delta per mille of the item's value, as buying raises a shop's price (see {@link Flip}).
 */
final class Selling
{
	/** Bound the work spent on an unusually long run of profitable sales. */
	private static final int LIMIT = 10_000;

	/** For equal first prices prefer a confirmed shop, then the one whose price falls more slowly. */
	private static final Comparator<Sale> BEST = Comparator.comparingInt((Sale s) -> -s.pay)
		.thenComparing(s -> s.locked()).thenComparing(s -> s.offer.status == Access.Status.UNKNOWN)
		.thenComparingDouble(s -> s.delta);

	static boolean wilderness(Shop shop)
	{
		for (GuideData.Place place : shop.places)
		{
			if (place.region != null && place.region.contains("Wilderness"))
			{
				return true;
			}
		}
		return false;
	}

	/** One shop's price for one item, and whether the player can trade there. */
	static final class Sale
	{
		final int shop;
		final int pay;
		final double delta;
		final Access.Offer offer;
		/** Computed from the general store's rate, rather than a price for this specific item. */
		final boolean estimated;

		Sale(int shop, int pay, double delta, Access.Offer offer, boolean estimated)
		{
			this.shop = shop;
			this.pay = pay;
			this.delta = delta;
			this.offer = offer;
			this.estimated = estimated;
		}

		boolean locked()
		{
			return offer.status == Access.Status.LOCKED;
		}
	}

	private final GuideData data;
	private final Access access;
	private final Boolean member;
	private final boolean hideLocked;
	private final boolean avoidWilderness;
	private final int coins;
	/** The general store that pays the most for anything, of those the player may sell to; -1 when none. */
	private final int general;

	Selling(GuideData data, Access access, Boolean member, boolean hideLocked, boolean avoidWilderness)
	{
		this.data = data;
		this.access = access;
		this.member = member;
		this.hideLocked = hideLocked;
		this.avoidWilderness = avoidWilderness;
		coins = data.itemForId(995);
		Sale best = null;
		for (int s = 0; s < data.shops.length; s++)
		{
			int[] gen = data.shops[s].gen;
			if (gen == null || avoidWilderness && wilderness(data.shops[s]))
			{
				continue;
			}
			// Compare what stores pay for 1,000 gp of value, with the same tie breaks as explicit buyers.
			Sale candidate = new Sale(s, gen[0], gen[1], offer(s, gen[0], 0), true);
			if (!(hideLocked && candidate.locked()) && (best == null || BEST.compare(candidate, best) < 0))
			{
				best = candidate;
			}
		}
		general = best == null ? -1 : best.shop;
	}

	private Access.Offer offer(int shop, int pay, int itemMembers)
	{
		return access.selling(data, shop, pay, coins).forMembership(member, data.shops[shop].members | itemMembers);
	}

	/** The shops that pay coins for an item and that the player may sell to, the best price first. */
	List<Sale> sales(int item)
	{
		List<Sale> sales = new ArrayList<>();
		Item it = data.items[item];
		if (hideLocked && it.members == 1 && Boolean.FALSE.equals(member))
		{
			return sales;
		}
		Set<Integer> shops = new HashSet<>();
		for (int row : data.itemBuys[item])
		{
			Buy buy = data.buys[row];
			if (buy.currency != coins || buy.pay <= 0 || avoidWilderness && wilderness(data.shops[buy.shop]))
			{
				continue;
			}
			Access.Offer offer = offer(buy.shop, buy.pay, it.members);
			if (!(hideLocked && offer.status == Access.Status.LOCKED))
			{
				sales.add(new Sale(buy.shop, buy.pay, buy.delta, offer, false));
				shops.add(buy.shop);
			}
		}
		// An item that can't be alched (bonds, event and league cosmetics, item sets) isn't counted: its value is often
		// far above what it trades for, and shops refuse some of them (the Wiki: bonds are never sold in shops).
		if (general >= 0 && it.tradeable == 1 && it.value != null && it.highAlch != null && it.highAlch > 0
			&& item != coins && !shops.contains(general))
		{
			int[] gen = data.shops[general].gen;
			int pay = (int) (it.value * (long) gen[0] / 1000);
			if (pay > 0)
			{
				sales.add(new Sale(general, pay, gen[1], offer(general, pay, it.members), true));
			}
		}
		sales.sort(BEST);
		return sales;
	}

	/** What the shop pays for the next one after {@code sold} more than it holds by default. */
	static long payAt(int pay, Integer value, double delta, int sold)
	{
		long drop = value == null ? 0 : (long) Math.floor(value * delta / 1000 * sold + 1e-6);
		return Math.max(0, pay - drop);
	}

	/** A run of sales from default stock. Unknown price changes only justify quoting the first unit. */
	static final class Batch
	{
		final int units;
		final long profit;
		final boolean capped;

		Batch(int units, long profit, boolean capped)
		{
			this.units = units;
			this.profit = profit;
			this.capped = capped;
		}

		String summary()
		{
			return units == 0 ? "First unit only" : (capped ? "First " : "") + Ui.num(units)
				+ (units == 1 ? " unit" : " units") + " · +" + Ui.num(profit) + " gp total";
		}

		String tip(String verb)
		{
			return units == 0 ? "price change unknown, so only the first unit is shown"
				: (capped ? "the first " : "") + Ui.num(units) + " " + verb
					+ " in a row each make at least the minimum profit";
		}
	}

	/** Sell to this buyer, buying either from a shop or at a fixed GE price when {@code from} is null. */
	static Batch batch(Sale sale, Integer value, GuideData.Stock from, long price, int min)
	{
		boolean fixed = from == null || from.stock == GuideData.INFINITE;
		if (value == null || value <= 0 || sale.delta <= 0 || !fixed && from.delta <= 0)
		{
			return new Batch(0, 0, false);
		}
		int limit = fixed ? LIMIT : Math.min(LIMIT, from.stock);
		int units = 0;
		long profit = 0;
		for (; units < limit; units++)
		{
			long cost = fixed ? price : Flip.unitPrice((int) price, value, from.delta, units);
			long gain = payAt(sale.pay, value, sale.delta, units) - cost;
			if (gain < min)
			{
				break;
			}
			profit += gain;
		}
		return new Batch(units, profit, units == LIMIT);
	}
}
