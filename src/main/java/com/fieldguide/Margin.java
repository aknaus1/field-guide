package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Recipe;
import java.awt.Color;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntToLongFunction;

/**
 * What a batch of a recipe costs and earns at Grand Exchange prices: the materials it uses up (tools are kept)
 * against selling its output. An item without a price leaves its side unknown, never free.
 */
final class Margin
{
	static final Color PROFIT = new Color(0x8CC28C);
	static final Color LOSS = Ui.LOSS;
	private static final int COINS = 995;

	/** What the materials cost, or -1 when one has no price. */
	final long cost;
	/** What the output is worth, or -1 when it has no price. */
	final long value;
	/** Before rounding to whole coins, for per-item comparisons on fractional inputs and expected yields. */
	final double rawCost;
	final double rawValue;
	/** GE sale proceeds per output, after any tax, or -1 if unpriced. */
	final long unitValue;
	/** The xp the batch gives, over all its skills. */
	final double xp;
	/** The names of the parts without a price: materials, then the output. */
	final List<String> unpriced;
	/** Whether no part has a price. */
	private final boolean none;

	private Margin(double cost, long unitValue, double quantity, double xp, List<String> unpriced, boolean none)
	{
		this.rawCost = cost;
		this.unitValue = unitValue;
		this.rawValue = unitValue < 0 ? -1 : unitValue * quantity;
		this.cost = Math.round(cost);
		this.value = Math.round(rawValue);
		this.xp = xp;
		this.unpriced = unpriced;
		this.none = none;
	}

	/** Coin fees already have a value in gp. Only ask for quotes for other tradeable items with game ids. */
	static boolean priceable(Item item)
	{
		return item.tradeable == 1 && item.iconId() > 0 && item.iconId() != COINS;
	}

	/**
	 * {@code price} gives a priceable item record's price, 0 when it has none; the output is worth what selling it
	 * on the GE brings under {@code settings} (after tax, when it counts and the GE taxes the output), per item.
	 */
	static Margin of(GuideData data, Recipe recipe, IntToLongFunction price, Profit settings)
	{
		return of(data, recipe, price, settings, 1);
	}

	/** Tax is per output item. Scale fractional inputs and outputs before rounding the batch totals. */
	static Margin of(GuideData data, Recipe recipe, IntToLongFunction price, Profit settings, int makes)
	{
		List<String> unpriced = new ArrayList<>();
		double cost = 0;
		for (double[] material : recipe.materials)
		{
			long each = price(data, (int) material[0], price);
			if (each <= 0)
			{
				unpriced.add(data.items[(int) material[0]].name);
			}
			cost += each * material[1];
		}
		boolean costKnown = unpriced.isEmpty();
		long each = price(data, recipe.outputItem(), price);
		if (each <= 0)
		{
			unpriced.add(data.items[recipe.outputItem()].name);
		}
		double xp = 0;
		for (Object[] skill : recipe.skillRows == null ? new Object[0][] : recipe.skillRows)
		{
			xp += Math.max(0, ((Number) skill[2]).doubleValue());
		}
		long unitValue = each <= 0 ? -1 : settings.selling(data.items[recipe.outputItem()]).sale(each);
		return new Margin(costKnown ? cost * makes : -1, unitValue, recipe.output[1] * makes, xp * makes, unpriced,
			unpriced.size() == recipe.materials.length + 1);
	}

	/** A coin costs one gp, including when market prices aren't available. */
	static long price(GuideData data, int item, IntToLongFunction price)
	{
		if (data.items[item].iconId() == COINS)
		{
			return 1;
		}
		return priceable(data.items[item]) ? price.applyAsLong(item) : 0;
	}

	/**
	 * The row's price facts and their colours (null for the line's own): "Cost 1,234 gp", then "Profit +210 gp" or
	 * "Loss -50 gp" and "3.2 gp/xp" (what each xp earns, negative when it costs); "Value 900 gp" when only the output has a
	 * price; and what has none ("No GE prices" when nothing has, "No GE price for this item" when only the output,
	 * which the row is named for, has none).
	 */
	Map<String, Color> facts()
	{
		Map<String, Color> facts = new LinkedHashMap<>();
		if (cost >= 0)
		{
			facts.put("Cost " + Ui.num(cost) + " gp", null);
		}
		if (cost >= 0 && value >= 0)
		{
			long profit = value - cost;
			facts.put((profit >= 0 ? "Profit +" + Ui.num(profit) : "Loss -" + Ui.num(-profit)) + " gp",
				profit >= 0 ? PROFIT : LOSS);
			if (xp > 0)
			{
				double per = Math.round(profit / xp * 10) / 10.0;
				facts.put(String.format(Locale.ROOT, Math.abs(per) < 10 ? "%.1f gp/xp" : "%,.0f gp/xp", per),
					per < 0 ? LOSS : null);
			}
		}
		else if (value >= 0)
		{
			facts.put("Value " + Ui.num(value) + " gp", null);
		}
		if (none)
		{
			facts.put("No GE prices", Ui.MUTED);
		}
		else if (unpriced.size() == 1 && value < 0)
		{
			facts.put("No GE price for this item", Ui.MUTED);
		}
		else if (!unpriced.isEmpty())
		{
			facts.put("No GE price: " + unpriced.get(0)
				+ (unpriced.size() > 1 ? " and " + (unpriced.size() - 1) + " more" : ""), Ui.MUTED);
		}
		return facts;
	}
}
