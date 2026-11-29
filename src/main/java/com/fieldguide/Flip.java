package com.fieldguide;

/**
 * Buying from a shop to sell on the Grand Exchange. A shop's price rises as its stock falls: the unit bought with
 * {@code k} fewer than the default stock costs {@code floor(price + value * delta * k)}, capped at the price plus five
 * times the item's value (the Wiki's shop calculator, with delta per mille of value; within 1 gp where the shop's
 * markup isn't a whole multiple of the value, as the snapshot keeps only the rounded price). Buying stays worth it while a
 * unit costs less than its GE price after tax, so the result is the stock to buy down to, a level that holds whatever
 * the shop has when the player arrives.
 */
final class Flip
{
	/** The GE tax on a sale: 2% of each item's price, rounded down, at most 5m per item. */
	static final int TAX_PERCENT = 2;
	static final long TAX_CAP = 5_000_000;

	/** Units worth buying from the default stock; the stock left after them; their total profit. */
	final int bought;
	final int left;
	final long profit;
	/** The profit on the first unit. */
	final long each;
	/** Whether the price never rises: the stock never runs out. */
	final boolean endless;
	/** Whether how fast the price rises isn't known, so only the first unit's profit is. */
	final boolean unknownRise;

	private Flip(int bought, int left, long profit, long each, boolean endless, boolean unknownRise)
	{
		this.bought = bought;
		this.left = left;
		this.profit = profit;
		this.each = each;
		this.endless = endless;
		this.unknownRise = unknownRise;
	}

	/** What one sale at {@code ge} brings after the GE tax. */
	static long afterTax(long ge)
	{
		return ge - Math.min(TAX_CAP, ge * TAX_PERCENT / 100);
	}

	/** What the unit bought {@code k} below the default stock costs. */
	static long unitPrice(int price, int value, double delta, int k)
	{
		long rise = (long) Math.floor(value * delta / 1000 * k + 1e-6);
		return price + Math.min(rise, 5L * value);
	}

	/**
	 * Buying at {@code price} (default stock {@code stock}, which may be {@link GuideData#INFINITE}; a rise of
	 * {@code delta} per mille of {@code value} per unit, 0 when the Wiki gives none) to sell at GE price {@code ge}.
	 * Null when not even the first unit makes a profit, or the stock or the GE price isn't known.
	 */
	static Flip of(int price, Integer value, int stock, double delta, long ge)
	{
		long net = afterTax(ge);
		long each = net - price;
		if (ge <= 0 || price <= 0 || each <= 0 || stock == GuideData.UNKNOWN || stock == 0)
		{
			return null;
		}
		if (stock == GuideData.INFINITE)
		{
			return new Flip(0, 0, 0, each, true, false);
		}
		if (delta <= 0 || value == null || value <= 0)
		{
			return new Flip(0, 0, 0, each, false, true);
		}
		int bought = 0;
		long profit = 0;
		for (; bought < stock; bought++)
		{
			long gain = net - unitPrice(price, value, delta, bought);
			if (gain <= 0)
			{
				break;
			}
			profit += gain;
		}
		return new Flip(bought, stock - bought, profit, each, false, false);
	}

	/** The row's line, such as "Flip: buy down to 7 left, +2,340 gp". */
	String text()
	{
		if (endless)
		{
			return "Flip: +" + Ui.num(each) + " gp each, never runs out";
		}
		if (unknownRise)
		{
			return "Flip: +" + Ui.num(each) + " gp on the first";
		}
		return "Flip: " + (left == 0 ? "buy all " + Ui.num(bought) : "buy down to " + Ui.num(left) + " left")
			+ ", +" + Ui.num(profit) + " gp";
	}

	/** The line's tooltip: where the numbers come from. */
	String tip(long ge, double delta)
	{
		String sale = "Sells for " + Ui.num(ge) + " gp on the GE, " + Ui.num(afterTax(ge)) + " after the "
			+ TAX_PERCENT + "% tax";
		if (endless)
		{
			return sale + ". This shop's stock never runs out, so the price stays the same";
		}
		if (unknownRise)
		{
			return sale + ". The Wiki doesn't say how fast this shop's price rises, so only the first one is "
				+ "sure to profit";
		}
		return sale + ". Each one bought raises the price by " + Ui.qty(delta / 10) + "% of the item's value; from "
			+ "full stock, " + Ui.num(bought) + " bought make " + Ui.num(profit) + " gp. Guide prices, not what the "
			+ "GE will actually pay";
	}
}
