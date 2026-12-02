package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.fieldguide.MoneyMakers.Deal;
import com.fieldguide.MoneyMakers.Mode;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

/** Money makers against the real bundled snapshot, with made-up GE prices. */
public class MoneyMakersTest
{
	private static GuideData data;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	private static List<Deal> deals(Mode mode, Map<Integer, Long> prices, Profit settings, Access access,
		boolean hideLocked)
	{
		return MoneyMakers.deals(data, mode, i -> prices.getOrDefault(data.items[i].iconId(), 0L), settings, access,
			hideLocked);
	}

	private static List<Deal> of(List<Deal> deals, int gameId)
	{
		return deals.stream().filter(d -> data.items[d.item].iconId() == gameId).collect(Collectors.toList());
	}

	private static void assertBestFirst(List<Deal> deals)
	{
		for (int i = 1; i < deals.size(); i++)
		{
			assertTrue(deals.get(i - 1).each >= deals.get(i).each);
		}
	}

	@Test
	public void eachModePricesWhatItNeedsOnce()
	{
		for (Mode mode : Mode.values())
		{
			int[] ids = MoneyMakers.priced(data, mode);
			assertEquals(mode.label, ids.length, Arrays.stream(ids).distinct().count());
			assertTrue(mode.label, Arrays.stream(ids).anyMatch(id -> id == MoneyMakers.NATURE_RUNE));
		}
		// The steel axe is sold in shops; nothing sells the whip, but it alchs.
		assertTrue(Arrays.stream(MoneyMakers.priced(data, Mode.SHOP_GE)).anyMatch(id -> id == 1353));
		assertFalse(Arrays.stream(MoneyMakers.priced(data, Mode.SHOP_GE)).anyMatch(id -> id == 4151));
		assertTrue(Arrays.stream(MoneyMakers.priced(data, Mode.GE_ALCH)).anyMatch(id -> id == 4151));
	}

	@Test
	public void shopToGeFlipsAsTheItemPageDoes()
	{
		// A steel axe at 210 on the GE, 206 after tax; three shops sell it for 200, as its item page shows, so each
		// makes 6 on the first.
		Map<Integer, Long> prices = new HashMap<>(Map.of(1353, 210L));
		List<Deal> axes = of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, Access.NONE, false), 1353);
		assertEquals(3, axes.size());
		assertTrue(axes.stream().allMatch(d -> d.each == 6));
		assertTrue(axes.get(0).where, axes.get(0).where.endsWith(" · 200 → 210"));
		assertTrue(axes.get(0).tip, axes.get(0).tip.contains("after the 2% GE tax; buy"));
		// The minimum leaves them out.
		assertTrue(of(deals(Mode.SHOP_GE, prices, new Profit(true, true, 7), Access.NONE, false), 1353).isEmpty());
	}

	@Test
	public void lockedShopsShowUnlessHidden()
	{
		Access none = Access.load("q=;s=;v=");
		GuideData.Stock locked = Arrays.stream(data.stock).filter(s ->
		{
			Access.Offer offer = none.offer(data, s);
			return offer.status == Access.Status.LOCKED && offer.currency >= 0
				&& "Coins".equals(data.items[offer.currency].name) && Margin.priceable(data.items[s.item])
				&& s.stock == GuideData.INFINITE;
		}).findFirst().orElseThrow(AssertionError::new);
		int id = data.items[locked.item].iconId();
		Map<Integer, Long> prices = Map.of(id, none.offer(data, locked).price * 10L);
		List<Deal> shown = of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, none, false), id);
		assertTrue(shown.stream().anyMatch(d -> d.locked && d.tip.contains("Needs ") && d.needs != null
			&& !d.needs.isEmpty()));
		assertTrue(of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, none, true), id).stream().noneMatch(d -> d.locked));
	}

	@Test
	public void geToAlchPaysNoTaxButTheRune()
	{
		int plate = data.itemForId(1127);
		int alch = data.items[plate].highAlch;
		Map<Integer, Long> prices = Map.of(1127, alch - 1000L, MoneyMakers.NATURE_RUNE, 100L);
		List<Deal> all = deals(Mode.GE_ALCH, prices, Profit.DEFAULT, Access.NONE, false);
		assertEquals(1, of(all, 1127).size());
		assertEquals(900, of(all, 1127).get(0).each);
		assertEquals(900, of(deals(Mode.GE_ALCH, prices, new Profit(false, true, 1), Access.NONE, false), 1127)
			.get(0).each);
		assertEquals(1000, of(deals(Mode.GE_ALCH, prices, new Profit(true, false, 1), Access.NONE, false), 1127)
			.get(0).each);
		assertTrue(of(all, 1127).get(0).where.startsWith("GE " + Ui.num(alch - 1000L) + " → alch "));
		assertBestFirst(all);
	}

	@Test
	public void shopToAlchBuysWhileTheAlchPays()
	{
		Map<Integer, Long> prices = Map.of(MoneyMakers.NATURE_RUNE, 0L);
		List<Deal> all = deals(Mode.SHOP_ALCH, prices, Profit.DEFAULT, Access.NONE, false);
		assertFalse(all.isEmpty());
		assertBestFirst(all);
		for (Deal deal : all)
		{
			assertTrue(deal.where, deal.where.contains(" → " + Ui.num(data.items[deal.item].highAlch)));
		}
	}

	@Test
	public void geToShopSellsToTheBestPayer()
	{
		// Conara's Jewels pays 1,417 for a ruby ring; a general store pays 60% of a rune scimitar's 25,600.
		Map<Integer, Long> prices = Map.of(1641, 1000L, 1333, 9000L);
		List<Deal> all = deals(Mode.GE_SHOP, prices, Profit.DEFAULT, Access.NONE, false);
		Deal ring = of(all, 1641).get(0);
		assertEquals(417, ring.each);
		assertEquals("Conara's Jewels · 1,000 → 1,417", ring.where);
		Deal scimitar = of(all, 1333).get(0);
		assertEquals(15360 - 9000, scimitar.each);
		assertTrue(scimitar.tip, scimitar.tip.contains("(a general store: 60% of the value)"));
		// Each one sold lowers the pay, so only so many make the minimum.
		assertTrue(ring.tip, ring.tip.contains(" sold in a row each make at least the minimum profit"));
		assertBestFirst(all);
	}

	@Test
	public void generalStoresDontBuyWhatCantBeAlched()
	{
		// The Grid master altar icon scroll is "worth" 2,500,000 but can't be alched; it trades for far less.
		int scroll = data.itemForId(31205);
		assertNull(data.items[scroll].highAlch);
		Map<Integer, Long> prices = Map.of(31205, 83_628L, 1333, 9000L);
		List<Deal> all = deals(Mode.GE_SHOP, prices, Profit.DEFAULT, Access.NONE, false);
		assertTrue(of(all, 31205).isEmpty());
		assertFalse(of(all, 1333).isEmpty());
	}

	@Test
	public void shopToShopNeedsNoGePrices()
	{
		assertEquals(1, MoneyMakers.priced(data, Mode.SHOP_SHOP).length);
		List<Deal> all = deals(Mode.SHOP_SHOP, Map.of(), Profit.DEFAULT, Access.NONE, false);
		Deal ring = of(all, 1641).get(0);
		assertEquals(405, ring.each);
		assertEquals("Irksol → Conara's Jewels", ring.where);
		assertTrue(ring.tip, ring.tip.startsWith("Costs 1,012 at Irksol; Conara's Jewels pays 1,417; "));
		// Lunderwin only buys, and pays 100 for a cabbage a grocer sells for 1.
		assertTrue(of(all, 1965).get(0).where.endsWith(" → Lunderwin"));
		assertBestFirst(all);
		assertTrue(deals(Mode.SHOP_SHOP, Map.of(), new Profit(true, true, 406), Access.NONE, false).isEmpty());
		// A shop whose stock the Wiki doesn't give can't say how many to buy, so it is no source.
		for (Deal deal : all)
		{
			assertFalse(deal.tip, deal.tip.contains("; 0 bought and sold"));
		}
	}

	@Test
	public void hidingLockedShopsLeavesOutSalesToThem()
	{
		// Known progress with nothing done: every shop with a requirement is locked.
		Access none = Access.load("q=;s=;v=");
		Map<Integer, Long> prices = Map.of(1641, 1000L, 1333, 9000L);
		List<Deal> shown = deals(Mode.GE_SHOP, prices, Profit.DEFAULT, none, false);
		List<Deal> hidden = deals(Mode.GE_SHOP, prices, Profit.DEFAULT, none, true);
		assertTrue(hidden.stream().noneMatch(d -> d.locked));
		assertTrue(shown.size() >= hidden.size());
	}

	@Test
	public void recipesSellTheOutputAfterTax()
	{
		// Ranarr potion (unf) 9,000 and snape grass 300 make a prayer potion(3) worth 12,000, 11,760 after tax.
		Map<Integer, Long> prices = Map.of(99, 9000L, 231, 300L, 139, 12000L);
		List<Deal> potions = of(deals(Mode.RECIPES, prices, Profit.DEFAULT, Access.NONE, false), 139);
		assertEquals(1, potions.size());
		assertEquals(2460, potions.get(0).each);
		assertEquals("Herblore 38 · 9,300 → 11,760", potions.get(0).where);
	}
}
