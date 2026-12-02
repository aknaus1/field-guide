package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** Buying from a shop to sell on the GE, worked by hand against the Wiki's shop calculator. */
public class FlipTest
{
	@Test
	public void theTaxIsTwoPercentRoundedDownAndCapped()
	{
		assertEquals(49, Profit.afterTax(49));
		assertEquals(49, Profit.afterTax(50));
		assertEquals(98, Profit.afterTax(100));
		assertEquals(10_000_000_000L - 5_000_000, Profit.afterTax(10_000_000_000L));
	}

	@Test
	public void theItemsTheGeDoesNotTaxSellWithoutIt()
	{
		GuideData.Item lobster = item(379);
		GuideData.Item whip = item(4151);
		assertTrue(Profit.taxFree(lobster));
		assertFalse(Profit.taxFree(whip));
		assertFalse("A record without ids", Profit.taxFree(new GuideData.Item()));
		assertEquals(1000, Profit.DEFAULT.selling(lobster).sale(1000));
		assertEquals(980, Profit.DEFAULT.selling(whip).sale(1000));
		assertEquals("with no GE tax on this item", Profit.DEFAULT.selling(lobster).taxNote());
		assertEquals("after the 2% GE tax", Profit.DEFAULT.selling(whip).taxNote());
		assertEquals("before GE tax", new Profit(false, true, 1).selling(lobster).taxNote());
		assertEquals(50, new Profit(true, true, 50).selling(lobster).min);
		// Sells for 210 with no tax: units cost 200, 204 and 208, so all three profit (two after tax).
		assertEquals(3, Flip.of(200, 200, 3, 20, 210, Profit.DEFAULT.selling(lobster)).bought);
	}

	private static GuideData.Item item(int id)
	{
		GuideData.Item item = new GuideData.Item();
		item.ids = new int[]{id};
		return item;
	}

	@Test
	public void thePriceRisesByDeltaPerMilleOfValueAndStopsAtFiveTimesIt()
	{
		// The Wiki calculator's own case: 50 gp at 100%, 3% per unit, 5 below default stock costs 57.
		assertEquals(57, Flip.unitPrice(50, 50, 30, 5));
		// Bob's Brilliant Axes: a 200 gp steel axe, 2% per unit.
		assertEquals(200, Flip.unitPrice(200, 200, 20, 0));
		assertEquals(204, Flip.unitPrice(200, 200, 20, 1));
		// A shop at 130% of a 100 gp item, 1% per unit.
		assertEquals(131, Flip.unitPrice(130, 100, 10, 1));
		assertEquals(630, Flip.unitPrice(130, 100, 10, 900));
	}

	@Test
	public void itBuysWhileAUnitStillSellsForMoreAfterTax()
	{
		// Sells for 210, 206 after tax: units cost 200, 204, 208.
		Flip flip = Flip.of(200, 200, 3, 20, 210, Profit.DEFAULT);
		assertEquals(2, flip.bought);
		assertEquals(1, flip.left);
		assertEquals(6 + 2, flip.profit);
		assertEquals("Flip: buy down to 1 left, +8 gp", flip.text());
		assertTrue(flip.tip(210, 20), flip.tip(210, 20).contains("raises the price by 2% of the item's value"));

		Flip all = Flip.of(200, 200, 3, 10, 210, Profit.DEFAULT);
		assertEquals(0, all.left);
		assertEquals("Flip: buy all 3, +12 gp", all.text());
	}

	@Test
	public void noProfitOrUnknownPricesGiveNothing()
	{
		assertNull(Flip.of(200, 200, 3, 20, 204, Profit.DEFAULT));
		assertNull(Flip.of(200, 200, 3, 20, 0, Profit.DEFAULT));
		assertNull(Flip.of(200, 200, GuideData.UNKNOWN, 20, 1000, Profit.DEFAULT));
		assertNull(Flip.of(200, 200, 0, 20, 1000, Profit.DEFAULT));
	}

	@Test
	public void endlessStockOrAnUnknownRiseOnlyGivesTheFirstUnit()
	{
		Flip endless = Flip.of(200, 200, GuideData.INFINITE, 20, 1000, Profit.DEFAULT);
		assertTrue(endless.endless);
		assertEquals("Flip: +780 gp each, never runs out", endless.text());

		Flip unknown = Flip.of(200, 200, 50, 0, 1000, Profit.DEFAULT);
		assertTrue(unknown.unknownRise);
		assertFalse(unknown.endless);
		assertEquals("Flip: +780 gp on the first", unknown.text());
		assertTrue(Flip.of(200, null, 50, 20, 1000, Profit.DEFAULT).unknownRise);
	}
}
