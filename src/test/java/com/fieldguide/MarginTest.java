package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import java.awt.Color;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.BeforeClass;
import org.junit.Test;

/** A recipe's cost, value and profit per make from made-up Grand Exchange prices. */
public class MarginTest
{
	private static GuideData data;
	/** Prices by item record; anything else has none. */
	private static final Map<Integer, Long> PRICES = new HashMap<>();
	private static final List<Integer> ASKED = new ArrayList<>();
	/** The cases below are worked before GE tax; {@link #theOutputSellsAfterTaxByDefault} has the tax. */
	private static final Profit UNTAXED = new Profit(false, true, 1);

	@BeforeClass
	public static void load() throws IOException
	{
		// Items: 0 Herb, 1 Vial, 2 Potion, 3 Pestle (a tool), 4 Seed (untradeable), 5 Stub, 6 Feather (no price).
		String json = "{\"schema\":2,\"items\":["
			+ "{\"n\":\"Herb\",\"ids\":[1],\"t\":1},{\"n\":\"Vial\",\"ids\":[2],\"t\":1},"
			+ "{\"n\":\"Potion\",\"ids\":[3],\"t\":1},{\"n\":\"Pestle\",\"ids\":[4],\"t\":1},"
			+ "{\"n\":\"Seed\",\"ids\":[5],\"t\":0},{\"n\":\"Stub\",\"stub\":1},{\"n\":\"Feather\",\"ids\":[7],\"t\":1}],"
			+ "\"npcs\":[],\"shops\":[],\"reqs\":[],\"stock\":[],\"drops\":[],\"recipes\":["
			// 0: 2 herbs and a vial make 3 potions, with a pestle; 50 + 10 xp.
			+ "{\"out\":[2,3],\"mat\":[[0,2],[1,1]],\"tools\":[3],\"sk\":[[\"Herblore\",3,50,0],[\"Cooking\",1,10,0]]},"
			// 1: one potion from a herb, no xp.
			+ "{\"out\":[2,1],\"mat\":[[0,1]]},"
			// 2: a seed in it; 3: a stub out of it; 4: nothing priced; 5: half a herb and an unpriced feather.
			+ "{\"out\":[2,1],\"mat\":[[0,1],[4,1]],\"sk\":[[\"Farming\",1,5,0]]},"
			+ "{\"out\":[5,1],\"mat\":[[0,1],[1,1]],\"sk\":[[\"Crafting\",1,20,0]]},"
			+ "{\"out\":[5,1],\"mat\":[[4,1]]},"
			+ "{\"out\":[2,1],\"mat\":[[0,0.5],[6,1]]}]}";
		data = GuideData.read(new Gson(), new StringReader(json));
		PRICES.put(0, 100L);
		PRICES.put(1, 50L);
		PRICES.put(2, 120L);
		PRICES.put(3, 1_000_000L);
		PRICES.put(6, 0L);
	}

	private static Margin margin(int recipe)
	{
		ASKED.clear();
		return Margin.of(data, data.recipes[recipe], i ->
		{
			ASKED.add(i);
			return PRICES.getOrDefault(i, 0L);
		}, UNTAXED);
	}

	private static List<String> facts(int recipe)
	{
		return new ArrayList<>(margin(recipe).facts().keySet());
	}

	@Test
	public void profitIsTheOutputLessTheMaterialsUsedUp()
	{
		Margin m = margin(0);
		assertEquals("Two herbs and a vial; the pestle is kept", 250, m.cost);
		assertEquals(360, m.value);
		assertFalse("Only materials and the output are priced", ASKED.contains(3));
		assertEquals(List.of("Cost 250 gp", "Profit +110 gp", "1.8 gp/xp"), facts(0));
		assertEquals(Margin.PROFIT, margin(0).facts().get("Profit +110 gp"));
		assertEquals("No xp, no gp/xp", List.of("Cost 100 gp", "Profit +20 gp"), facts(1));
	}

	@Test
	public void theOutputSellsAfterTaxByDefault()
	{
		// Three potions at 120 gp each bring 118 each after the 2% tax, rounded down per item.
		Margin m = Margin.of(data, data.recipes[0], i -> PRICES.getOrDefault(i, 0L), Profit.DEFAULT);
		assertEquals(354, m.value);
		assertEquals(List.of("Cost 250 gp", "Profit +104 gp", "1.7 gp/xp"), new ArrayList<>(m.facts().keySet()));
	}

	@Test
	public void coinFeesAreKnownEvenWithoutAMarketQuote() throws IOException
	{
		GuideData guide = GuideData.load(new Gson());
		int gloves = guide.itemForId(10075);
		int fur = guide.itemForId(10115);
		int coins = guide.itemForId(995);
		assertFalse(Margin.priceable(guide.items[coins]));
		GuideData.Recipe recipe = guide.recipes[guide.itemMadeBy[gloves][0]];
		Margin batch = Margin.of(guide, recipe, i ->
		{
			assertTrue("Only the fur and gloves need GE quotes", i == gloves || i == fur);
			return i == gloves ? 2000 : 300;
		}, Profit.DEFAULT, 3);
		// Each pair takes two furs and a fixed fee of 600 gp.
		assertEquals(3600, batch.cost);
		assertEquals(5880, batch.value);
		assertTrue(batch.unpriced.isEmpty());
	}

	@Test
	public void batchesScaleBeforeRoundingAndKeepTaxPerItem()
	{
		Margin batch = Margin.of(data, data.recipes[0], i -> PRICES.getOrDefault(i, 0L), Profit.DEFAULT, 4);
		assertEquals(1000, batch.cost);
		assertEquals(4 * 354, batch.value);
		assertEquals(240, batch.xp, 0);
		// Two half-herbs worth 101 gp each and two feathers worth 3 gp each.
		Margin fraction = Margin.of(data, data.recipes[5], i -> i == 0 ? 101 : i == 6 ? 3 : 120, UNTAXED, 2);
		assertEquals(107, fraction.cost);
		assertEquals(240, fraction.value);
	}

	@Test
	public void aLossShowsWithWhatEachXpCosts()
	{
		PRICES.put(2, 10L);
		try
		{
			Map<String, Color> facts = margin(0).facts();
			assertEquals(List.of("Cost 250 gp", "Loss -220 gp", "-3.7 gp/xp"), new ArrayList<>(facts.keySet()));
			assertEquals(Margin.LOSS, facts.get("Loss -220 gp"));
			PRICES.put(0, 100_000L);
			assertEquals(List.of("Cost 200,050 gp", "Loss -200,020 gp", "-3,334 gp/xp"), facts(0));
		}
		finally
		{
			PRICES.put(0, 100L);
			PRICES.put(2, 120L);
		}
	}

	@Test
	public void partsWithoutAPriceAreNamedInsteadOfCountedFree()
	{
		assertEquals("Untradeable material", List.of("Value 120 gp", "No GE price: Seed"), facts(2));
		assertFalse("An untradeable item isn't asked about", ASKED.contains(4));
		assertEquals("A stub output", List.of("Cost 150 gp", "No GE price for this item"), facts(3));
		assertEquals(-1, margin(3).value);
		assertEquals(List.of("No GE prices"), facts(4));
		PRICES.put(1, 0L);
		try
		{
			assertEquals("The herb still has a price", List.of("No GE price: Vial and 1 more"), facts(3));
		}
		finally
		{
			PRICES.put(1, 50L);
		}
		Margin feather = margin(5);
		assertEquals("A tradeable item the GE has no price for", -1, feather.cost);
		assertEquals(List.of("Feather"), feather.unpriced);
		assertEquals(List.of("Value 120 gp", "No GE price: Feather"), facts(5));
	}

	@Test
	public void fractionsOfAMaterialAreRounded()
	{
		PRICES.put(6, 3L);
		try
		{
			// Half a herb (50) and a feather (3).
			assertEquals(List.of("Cost 53 gp", "Profit +67 gp"), facts(5));
		}
		finally
		{
			PRICES.put(6, 0L);
		}
	}

	@Test
	public void severalUnpricedPartsAreSummed()
	{
		PRICES.put(0, 0L);
		try
		{
			assertEquals(List.of("Value 120 gp", "No GE price: Herb and 1 more"), facts(2));
		}
		finally
		{
			PRICES.put(0, 100L);
		}
	}
}
