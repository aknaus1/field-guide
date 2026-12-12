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
			true, hideLocked, false);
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
			int[] ids = MoneyMakers.priced(data, mode, Profit.DEFAULT);
			assertEquals(mode.label, ids.length, Arrays.stream(ids).distinct().count());
			if (mode == Mode.GE_ALCH || mode == Mode.SHOP_ALCH)
			{
				assertTrue(mode.label, Arrays.stream(ids).anyMatch(id -> id == MoneyMakers.NATURE_RUNE));
			}
		}
		assertEquals(1, MoneyMakers.priced(data, Mode.SHOP_ALCH, Profit.DEFAULT).length);
		assertEquals(0, MoneyMakers.priced(data, Mode.SHOP_ALCH, new Profit(true, false, 1)).length);
		// The steel axe is sold in shops; nothing sells the whip, but it alchs.
		assertTrue(Arrays.stream(MoneyMakers.priced(data, Mode.SHOP_GE, Profit.DEFAULT)).anyMatch(id -> id == 1353));
		assertFalse(Arrays.stream(MoneyMakers.priced(data, Mode.SHOP_GE, Profit.DEFAULT)).anyMatch(id -> id == 4151));
		assertTrue(Arrays.stream(MoneyMakers.priced(data, Mode.GE_ALCH, Profit.DEFAULT)).anyMatch(id -> id == 4151));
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
		assertTrue(axes.stream().allMatch(d -> d.start == 200));
		assertTrue(axes.get(0).where, axes.get(0).where.endsWith(" · 200 → 210"));
		assertTrue(axes.get(0).tip, axes.get(0).tip.contains("after the 2% GE tax; buy"));
		assertTrue(axes.stream().anyMatch(d -> d.where.startsWith("Bob's") && "2 units · +8 gp total".equals(d.batch)));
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
		assertEquals(900, of(all, 1127).get(0).each, 0);
		assertEquals(alch - 900L, of(all, 1127).get(0).start);
		assertEquals(900, of(deals(Mode.GE_ALCH, prices, new Profit(false, true, 1), Access.NONE, false), 1127)
			.get(0).each, 0);
		assertEquals(1000, of(deals(Mode.GE_ALCH, prices, new Profit(true, false, 1), Access.NONE, false), 1127)
			.get(0).each, 0);
		assertTrue(of(all, 1127).get(0).where.startsWith("GE " + Ui.num(alch - 1000L) + " → alch "));
		assertBestFirst(all);
	}

	@Test
	public void shopToAlchBuysWhileTheAlchPays()
	{
		Map<Integer, Long> prices = Map.of(MoneyMakers.NATURE_RUNE, 100L);
		List<Deal> all = deals(Mode.SHOP_ALCH, prices, Profit.DEFAULT, Access.NONE, false);
		assertFalse(all.isEmpty());
		assertBestFirst(all);
		for (Deal deal : all)
		{
			assertTrue(deal.where, deal.where.contains(" → " + Ui.num(data.items[deal.item].highAlch)));
			assertEquals(data.items[deal.item].highAlch - deal.each, deal.start, 0);
		}
	}

	@Test
	public void anUnknownRunePriceIsNotFree()
	{
		Map<Integer, Long> prices = Map.of(1127, 1000L);
		Profit noRune = new Profit(true, false, 1);
		for (Mode mode : List.of(Mode.GE_ALCH, Mode.SHOP_ALCH))
		{
			assertTrue(deals(mode, prices, Profit.DEFAULT, Access.NONE, false).isEmpty());
			assertFalse(deals(mode, prices, noRune, Access.NONE, false).isEmpty());
		}
	}

	@Test
	public void avoidingWildernessFindsTheBestRemainingBuyer()
	{
		// With Martin's shop locked, a 55% general store replaces Bandit Duty Free (60%).
		Access access = Access.load("q=;s=THIEVING:1,AGILITY:1;v=");
		int item = data.itemForId(1333);
		List<Deal> deals = MoneyMakers.deals(data, Mode.GE_SHOP, i -> i == item ? 9000 : 0,
			Profit.DEFAULT, access, true, true, true);
		Deal alternative = of(deals, 1333).get(0);
		assertFalse(Selling.wilderness(data.shops[alternative.shops[0]]));
		assertEquals(14080 - 9000, alternative.each, 0);
		// A shop-to-shop deal should need no GE lookups, on either leg.
		List<Deal> trades = MoneyMakers.deals(data, Mode.SHOP_SHOP, i -> { throw new AssertionError(); },
			Profit.DEFAULT, access, true, true, true);
		assertFalse(trades.isEmpty());
		assertTrue(trades.stream().flatMapToInt(d -> Arrays.stream(d.shops)).noneMatch(s -> Selling.wilderness(data.shops[s])));
	}

	@Test
	public void freeAccountsRankOnlyEligibleShopsWhenHidingLocks()
	{
		Access access = Access.load("q=;s=THIEVING:1,AGILITY:1;v=");
		int scimitar = data.itemForId(1333);
		List<Deal> loss = MoneyMakers.deals(data, Mode.GE_SHOP, i -> i == scimitar ? 12000 : 0,
			Profit.DEFAULT, access, false, true, true);
		assertTrue(loss.isEmpty());
		List<Deal> profit = MoneyMakers.deals(data, Mode.GE_SHOP, i -> i == scimitar ? 9000 : 0,
			Profit.DEFAULT, access, false, true, true);
		assertEquals(10240 - 9000, of(profit, 1333).get(0).each, 0);
		List<Deal> trades = MoneyMakers.deals(data, Mode.SHOP_SHOP, i -> 0, Profit.DEFAULT, access, false, true, false);
		assertFalse(trades.isEmpty());
		for (Deal trade : trades)
		{
			assertEquals(0, data.items[trade.item].members);
			assertEquals(0, data.shops[trade.shops[0]].members);
			assertEquals(0, data.shops[trade.shops[1]].members);
		}
	}

	@Test
	public void visibleMembersOnlyBuyersExplainMissingOrUnknownMembership()
	{
		Access access = Access.load("q=;s=THIEVING:1,AGILITY:1;v=");
		int item = data.itemForId(1333);
		Selling.Sale locked = new Selling(data, access, false, false, true).sales(item).get(0);
		assertTrue(locked.locked());
		assertTrue(locked.offer.reason.contains("50 Thieving"));
		assertTrue(locked.offer.reason.contains("membership"));
		Selling.Sale unknown = new Selling(data, access, null, true, true).sales(item).get(0);
		assertEquals(Access.Status.UNKNOWN, unknown.offer.status);
		assertEquals("membership", unknown.offer.reason);
	}

	@Test
	public void geToShopSellsToTheBestPayer()
	{
		// Conara's Jewels pays 1,417 for a ruby ring; a general store pays 60% of a rune scimitar's 25,600.
		Map<Integer, Long> prices = Map.of(1641, 1000L, 1333, 9000L);
		List<Deal> all = deals(Mode.GE_SHOP, prices, Profit.DEFAULT, Access.NONE, false);
		Deal ring = of(all, 1641).get(0);
		assertEquals(417, ring.each, 0);
		assertEquals(1000, ring.start);
		assertEquals("Conara's Jewels · 1,000 → 1,417", ring.where);
		Deal scimitar = of(all, 1333).get(0);
		assertEquals(15360 - 9000, scimitar.each, 0);
		assertEquals("9 units · +29,592 gp total", scimitar.batch);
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
		assertEquals(0, MoneyMakers.priced(data, Mode.SHOP_SHOP, Profit.DEFAULT).length);
		List<Deal> all = deals(Mode.SHOP_SHOP, Map.of(), Profit.DEFAULT, Access.NONE, false);
		Deal ring = of(all, 1641).get(0);
		assertEquals(405, ring.each, 0);
		assertEquals(1012, ring.start);
		assertEquals("5 units · +1,420 gp total", ring.batch);
		assertEquals("Irksol → Conara's Jewels · 1,012 → 1,417", ring.where);
		assertTrue(ring.tip, ring.tip.startsWith("Costs 1,012 at Irksol; Conara's Jewels pays 1,417; "));
		// Lunderwin only buys, and pays 100 for a cabbage a grocer sells for 1.
		assertTrue(of(all, 1965).get(0).where.contains(" → Lunderwin · 1 → 100"));
		assertEquals("First unit only", of(all, 1965).get(0).batch);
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
		assertEquals(2460, potions.get(0).each, 0);
		assertEquals("Herblore 38 · 9,300 → 11,760", potions.get(0).where);
	}

	@Test
	public void recipeBudgetBuysAWholeThreadButProfitOnlyChargesWhatIsConsumed()
	{
		Map<Integer, Long> prices = Map.of(29283, 1000L, 29292, 200L, 29163, 50L, 1734, 10L);
		List<Deal> methods = of(deals(Mode.RECIPES, prices, Profit.DEFAULT, Access.NONE, false), 29283);
		assertEquals(2, methods.size());
		assertTrue(methods.get(0).where.contains("Costume needle"));
		assertEquals(350, methods.get(0).start);
		Deal legs = methods.get(1);
		assertTrue(legs.where.contains("Needle"));
		// 200 + 3 × 50 + 1 thread to start. The make consumes only 0.2 thread.
		assertEquals(360, legs.start);
		assertEquals(980 - 352, legs.each, 0);
	}

	@Test
	public void recipesCompareProfitPerOutputBeforeRounding()
	{
		// A log makes 15 shafts at 2.4 gp profit each, oak 30 at 2.1. The larger batch earns more in total.
		Map<Integer, Long> prices = Map.of(52, 5L, 1511, 39L, 1521, 87L);
		Access beginner = Access.load("q=;s=FLETCHING:1;v=");
		List<Deal> shafts = of(deals(Mode.RECIPES, prices, Profit.DEFAULT, beginner, false), 52);
		assertEquals(2, shafts.size());
		assertEquals(2.4, shafts.get(0).each, 1e-9);
		assertEquals(2.1, shafts.get(1).each, 1e-9);
		assertTrue(shafts.get(0).where.contains("15 made · +36 gp total"));
		assertFalse(shafts.get(0).locked);
		assertTrue(shafts.get(1).needs.contains("15 Fletching"));
		assertTrue(of(deals(Mode.RECIPES, prices, new Profit(true, true, 3), beginner, false), 52).isEmpty());
		// 0.66 roe at 10 gp less 6 gp for the trout makes only 0.6 / 0.66 gp per roe.
		assertTrue(of(deals(Mode.RECIPES, Map.of(11324, 10L, 11328, 6L), Profit.DEFAULT, beginner, false),
			11324).isEmpty());
		// 101 gp net per roe less 66 gp / 0.66 makes exactly 1 gp, so this passes the default minimum.
		assertEquals(1, of(deals(Mode.RECIPES, Map.of(11324, 103L, 11328, 66L), Profit.DEFAULT, beginner, false),
			11324).get(0).each, 0);
	}

	@Test
	public void confirmedGeneralStoresWithSlowerPriceDropsWinTies()
	{
		Map<Integer, Long> prices = Map.of(1333, 9000L);
		Deal unknown = of(deals(Mode.GE_SHOP, prices, Profit.DEFAULT, Access.NONE, false), 1333).get(0);
		assertTrue(Selling.wilderness(data.shops[unknown.shops[0]]));
		assertTrue(unknown.tip.contains("9 sold in a row"));
		Access access = Access.load("q=;s=THIEVING:50,AGILITY:50;v=");
		Deal known = of(deals(Mode.GE_SHOP, prices, Profit.DEFAULT, access, false), 1333).get(0);
		assertTrue(known.where.startsWith("Martin Thwait"));
		assertTrue(known.tip.contains("13 sold in a row"));
		assertFalse(Selling.wilderness(data.shops[known.shops[0]]));
		assertTrue(new Selling(data, access, true, false, false).sales(known.item).get(0).estimated);
	}

	@Test
	public void unresolvedRankDoesNotOverrideAKnownQuestLock()
	{
		// White Knight Armoury requires both Wanted! and a rank the plugin cannot read.
		Map<Integer, Long> prices = Map.of(6629, 500L);
		Access noQuest = Access.load("q=;s=;v=");
		Deal gloves = of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, noQuest, false), 6629).get(0);
		assertTrue(gloves.locked);
		assertEquals(Access.Status.LOCKED, noQuest.selling(data, gloves.shops[0], 1, 0).status);
		assertTrue(of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, noQuest, true), 6629).isEmpty());
		Access quest = Access.load("q=WANTED;s=;v=");
		Deal uncertain = of(deals(Mode.SHOP_GE, prices, Profit.DEFAULT, quest, true), 6629).get(0);
		assertFalse(uncertain.locked);
		assertTrue(uncertain.check.contains("White Knight rank"));
		assertEquals(Access.Status.UNKNOWN, quest.selling(data, gloves.shops[0], 1, 0).status);
	}
}
