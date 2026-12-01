package com.fieldguide;

/**
 * Buying from a shop to sell on the Grand Exchange. A shop's price rises as its stock falls: the unit bought with
 * {@code k} fewer than the default stock costs {@code floor(price + value * delta * k)}, capped at the price plus five
 * times the item's value (the Wiki's shop calculator, with delta per mille of value; within 1 gp where the shop's
 * markup isn't a whole multiple of the value, as the snapshot keeps only the rounded price). Buying stays worth it
 * while a unit makes the {@link Profit} minimum selling on the GE, so the result is the stock to buy down to, a level
 * that holds whatever the shop has when the player arrives.
 */
final class Flip
{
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
	private final Profit settings;

	private Flip(int bought, int left, long profit, long each, boolean endless, boolean unknownRise, Profit settings)
	{
		this.bought = bought;
		this.left = left;
		this.profit = profit;
		this.each = each;
		this.endless = endless;
		this.unknownRise = unknownRise;
		this.settings = settings;
	}

	/** What the unit bought {@code k} below the default stock costs. */
	static long unitPrice(int price, int value, double delta, int k)
	{
		long rise = (long) Math.floor(value * delta / 1000 * k + 1e-6);
		return price + Math.min(rise, 5L * value);
	}

	/**
	 * Buying at {@code price} (default stock {@code stock}, which may be {@link GuideData#INFINITE}; a rise of
	 * {@code delta} per mille of {@code value} per unit, 0 when the Wiki gives none) to sell at GE price {@code ge},
	 * buying while a unit makes at least the settings' minimum. Null when not even the first unit does, or the stock
	 * or the GE price isn't known.
	 */
	static Flip of(int price, Integer value, int stock, double delta, long ge, Profit settings)
	{
		return ge <= 0 ? null : at(price, value, stock, delta, settings.sale(ge), settings);
	}

	/**
	 * As {@link #of}, for a sale that brings {@code net} per item whatever the settings say (a high alch, less its
	 * rune). Its {@link #tip} doesn't apply.
	 */
	static Flip at(int price, Integer value, int stock, double delta, long net, Profit settings)
	{
		long each = net - price;
		if (net <= 0 || price <= 0 || each < settings.min || stock == GuideData.UNKNOWN || stock == 0)
		{
			return null;
		}
		if (stock == GuideData.INFINITE)
		{
			return new Flip(0, 0, 0, each, true, false, settings);
		}
		if (delta <= 0 || value == null || value <= 0)
		{
			return new Flip(0, 0, 0, each, false, true, settings);
		}
		int bought = 0;
		long profit = 0;
		for (; bought < stock; bought++)
		{
			long gain = net - unitPrice(price, value, delta, bought);
			if (gain < settings.min)
			{
				break;
			}
			profit += gain;
		}
		return new Flip(bought, stock - bought, profit, each, false, false, settings);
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
		String sale = "Sells for " + Ui.num(ge) + " gp on the GE" + (settings.tax ? ", " + Ui.num(settings.sale(ge))
			+ " " + settings.taxNote() : " (" + settings.taxNote() + ")")
			+ (settings.min > 1 ? "; counts units making at least " + Ui.num(settings.min) + " gp" : "");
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
