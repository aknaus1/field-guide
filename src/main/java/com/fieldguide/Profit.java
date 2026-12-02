package com.fieldguide;

import java.util.Set;

/**
 * The Profit settings that every profit figure follows: whether a sale on the Grand Exchange pays its tax, whether
 * an alch pays for its nature rune, and the least profit per item worth showing.
 */
final class Profit
{
	/** The GE tax on a sale: 2% of each item's price, rounded down, at most 5m per item. */
	static final int TAX_PERCENT = 2;
	static final long TAX_CAP = 5_000_000;

	/**
	 * The game ids of the items the GE sells without its tax: the Wiki's Grand Exchange page, "Exempt from tax"
	 * (29 May 2025). Old school bond; Energy potion (1-4); Bronze, Iron and Steel arrows and darts; Mind rune; Bass,
	 * Bread, Cake, Cooked chicken, Cooked meat, Herring, Lobster, Mackerel, Meat pie, Pike, Salmon, Shrimps, Tuna;
	 * the Ardougne, Camelot, Civitas illa fortis, Falador, Kourend castle, Lumbridge, house and Varrock teleport
	 * tablets, Games necklace(8), Ring of dueling(8); Chisel, Gardening trowel, Glassblowing pipe, Hammer, Needle,
	 * Pestle and mortar, Rake, Saw, Secateurs, Seed dibber, Shears, Spade, Watering can.
	 */
	private static final Set<Integer> TAX_FREE = Set.of(13190,
		3008, 3010, 3012, 3014,
		882, 884, 886, 806, 807, 808, 558,
		365, 2309, 1891, 2140, 2142, 347, 379, 355, 2327, 351, 329, 315, 361,
		8011, 8010, 28824, 8009, 28790, 8008, 8013, 8007, 3853, 2552,
		1755, 5325, 1785, 2347, 1733, 233, 5341, 8794, 5329, 5343, 1735, 952, 5331);

	/** Tax and nature rune counted, any profit shown: the settings' defaults. */
	static final Profit DEFAULT = new Profit(true, true, 1);

	final boolean tax;
	final boolean nature;
	/** The least profit per item worth a line, at least 1 gp. */
	final int min;
	/** Whether these are the settings for selling an item the GE doesn't tax (see {@link #selling}). */
	private final boolean taxFree;

	Profit(boolean tax, boolean nature, int min)
	{
		this(tax, nature, min, false);
	}

	private Profit(boolean tax, boolean nature, int min, boolean taxFree)
	{
		this.tax = tax;
		this.nature = nature;
		this.min = Math.max(1, min);
		this.taxFree = taxFree;
	}

	/** Whether the GE sells this item without its tax. */
	static boolean taxFree(GuideData.Item item)
	{
		if (item.ids != null)
		{
			for (int id : item.ids)
			{
				if (TAX_FREE.contains(id))
				{
					return true;
				}
			}
		}
		return false;
	}

	/** The settings for selling {@code item} on the GE: no tax counted when the GE doesn't tax it. */
	Profit selling(GuideData.Item item)
	{
		return tax && taxFree(item) ? new Profit(false, nature, min, true) : this;
	}

	/** What one sale at {@code ge} brings after the GE tax. */
	static long afterTax(long ge)
	{
		return ge - Math.min(TAX_CAP, ge * TAX_PERCENT / 100);
	}

	/** What one sale on the GE at {@code ge} brings: after the tax when it is counted. */
	long sale(long ge)
	{
		return tax ? afterTax(ge) : ge;
	}

	/**
	 * How a tooltip says what the sale price is: "after the 2% GE tax", "before GE tax", or "with no GE tax on this
	 * item" for one the GE doesn't tax.
	 */
	String taxNote()
	{
		if (taxFree)
		{
			return "with no GE tax on this item";
		}
		return tax ? "after the " + TAX_PERCENT + "% GE tax" : "before GE tax";
	}
}
