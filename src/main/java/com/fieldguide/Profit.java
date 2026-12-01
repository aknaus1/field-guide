package com.fieldguide;

/**
 * The Profit settings that every profit figure follows: whether a sale on the Grand Exchange pays its tax, whether
 * an alch pays for its nature rune, and the least profit per item worth showing.
 */
final class Profit
{
	/** The GE tax on a sale: 2% of each item's price, rounded down, at most 5m per item. */
	static final int TAX_PERCENT = 2;
	static final long TAX_CAP = 5_000_000;

	/** Tax and nature rune counted, any profit shown: the settings' defaults. */
	static final Profit DEFAULT = new Profit(true, true, 1);

	final boolean tax;
	final boolean nature;
	/** The least profit per item worth a line, at least 1 gp. */
	final int min;

	Profit(boolean tax, boolean nature, int min)
	{
		this.tax = tax;
		this.nature = nature;
		this.min = Math.max(1, min);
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

	/** How a tooltip says what the sale price is: "after the 2% GE tax" or "before GE tax". */
	String taxNote()
	{
		return tax ? "after the " + TAX_PERCENT + "% GE tax" : "before GE tax";
	}
}
