package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Checks the uses summary against the real bundled snapshot. The count and wear lines are checked on a copy with the
 * curated lines taken out, so writing a note for an item doesn't move them.
 */
public class ItemUsesTest
{
	private static GuideData data;
	private static ItemUses uses;
	private static ItemUses counts;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
		uses = new ItemUses(data);
		GuideData bare = GuideData.load(new Gson());
		for (GuideData.Item item : bare.items)
		{
			item.notes = null;
		}
		counts = new ItemUses(bare);
	}

	/** The lines for a game item id without its curated lines, as text. */
	private static List<String> lines(int gameId)
	{
		return text(counts, gameId);
	}

	private static List<String> text(ItemUses from, int gameId)
	{
		int index = data.itemForId(gameId);
		assertTrue("no item for id " + gameId, index >= 0);
		return from.of(index).stream().map(ItemUses.Use::toString).collect(Collectors.toList());
	}

	/** The wear line for a game item id. */
	private static String wear(int gameId)
	{
		return lines(gameId).stream().filter(l -> l.startsWith("Wear: ")).findFirst().orElse(null);
	}

	@Test
	public void curatedLinesLeaveOutWhatThePageShows()
	{
		// The whip's Get it line repeats Dropped by, so its Combat and Upgrades lines are left; it ranks too low in
		// the weapon slot for a wear line.
		List<String> whip = text(uses, 4151);
		assertEquals(List.of("Combat: A fast one-handed slash weapon at Attack 70, widely used for Slayer and melee"
			+ " training.", "Upgrades: Add a kraken tentacle for the abyssal tentacle, or a frozen or volcanic whip mix"
			+ " to recolour it."), whip);
		// Made by already lists the tentacle's recipe.
		assertTrue(text(uses, 12006).stream().noneMatch(l -> l.startsWith("Made from")));
		// Every version of a page shares them: the four prayer potion doses.
		for (int id : new int[]{2434, 139, 141, 143})
		{
			assertEquals("Combat", uses.of(data.itemForId(id)).get(0).lead);
		}
	}

	@Test
	public void wearOnlyNearTheTopOfTheSlot()
	{
		assertEquals("Wear: 4th best ranged defence of 482 body slot items (+133)", wear(11832));
		assertEquals("Wear: joint best magic damage of 482 body slot items (+3%)", wear(21021));
		assertEquals("Wear: joint 3rd best magic attack of 201 neck slot items (+12)", wear(12002));
		// Mid-table gear, and gear with no bonuses, have nothing the Equipment bonuses table doesn't show.
		assertNull(wear(4151));
		assertNull(wear(1333));
		assertNull(wear(1949));
		// A best shared by 26 shields, or 2nd of the 5 rings that give a bonus, isn't one.
		assertTrue(ItemUses.standout(1, 5, 0));
		assertFalse(ItemUses.standout(1, 300, ItemUses.MAX_TIE));
		assertFalse(ItemUses.standout(2, 5, 1));
		assertTrue(ItemUses.standout(5, 50, 0));
		assertFalse(ItemUses.standout(6, 1000, 0));
	}

	@Test
	public void noRecipeCounts()
	{
		// Used in lists a saw's and a needle's recipes, so there is nothing else to say about them.
		assertTrue(lines(8794).isEmpty());
		assertTrue(lines(1733).isEmpty());
		assertTrue(lines(249).isEmpty());
	}

	@Test
	public void baitAndCurrency()
	{
		// Feathers and marks of grace (fishing bait and Tokkul have curated lines): no other section says these.
		assertEquals(List.of("Used up by 5 gathering methods: Fishing 20–70"), lines(314));
		assertEquals(List.of("Currency at 1 shop, for 7 items"), lines(11849));
		// A book with no bonuses, recipes, shops or alch value has nothing to say.
		assertTrue(lines(24051).isEmpty());
	}

	@Test
	public void highAlchOnlyWhenItBeatsTheGrandExchange()
	{
		int rune = uses.natureRune();
		assertEquals(561, data.items[rune].iconId());
		assertTrue(ItemUses.priced(data.items[rune]));
		// Tradeable items wait for prices, so their line is not among the ones built at once.
		assertTrue(lines(1127).stream().noneMatch(l -> l.startsWith("High alch")));

		// Selling at 700 brings 686 after the 2% tax.
		assertEquals("High alch: 1,214 gp more than selling on the GE, after a nature rune",
			ItemUses.alchProfit(2000, 700, 100, Profit.DEFAULT).toString());
		assertNull(ItemUses.alchProfit(1000, 700, 0, Profit.DEFAULT));
		assertEquals("High alch: 314 gp more than selling on the GE (nature rune not counted)",
			ItemUses.alchProfit(1000, 700, 0, new Profit(true, false, 1)).toString());
		assertNull(ItemUses.alchProfit(1000, 4300, 100, Profit.DEFAULT));
		assertNull(ItemUses.alchProfit(780, 700, 100, Profit.DEFAULT));
		assertNull(ItemUses.alchProfit(1000, 0, 100, Profit.DEFAULT));

		// The settings: no tax, no nature rune, a higher minimum.
		ItemUses.Use untaxed = ItemUses.alchProfit(2000, 700, 100, new Profit(false, true, 1));
		assertEquals("High alch: 1,200 gp more than selling on the GE, after a nature rune", untaxed.toString());
		assertTrue(untaxed.tip, untaxed.tip.endsWith("before GE tax"));
		assertEquals("High alch: 1,314 gp more than selling on the GE (nature rune not counted)",
			ItemUses.alchProfit(2000, 700, 100, new Profit(true, false, 1)).toString());
		assertNull(ItemUses.alchProfit(1000, 700, 0, new Profit(true, true, 315)));
	}

	@Test
	public void untradeableAlchValueIsLeftToTheHeader()
	{
		for (int i = 0; i < data.items.length; i++)
		{
			GuideData.Item item = data.items[i];
			if (ItemUses.alchs(item) && !ItemUses.priced(item))
			{
				assertTrue(counts.of(i).stream().noneMatch(u -> "High alch".equals(u.lead)));
			}
		}
	}

	@Test
	public void ordinals()
	{
		assertEquals("1st", ItemUses.ordinal(1));
		assertEquals("2nd", ItemUses.ordinal(2));
		assertEquals("3rd", ItemUses.ordinal(3));
		assertEquals("11th", ItemUses.ordinal(11));
		assertEquals("12th", ItemUses.ordinal(12));
		assertEquals("22nd", ItemUses.ordinal(22));
		assertEquals("1,001st", ItemUses.ordinal(1001));
	}

	@Test
	public void everyItemBuilds()
	{
		for (int i = 0; i < data.items.length; i++)
		{
			counts.of(i);
			uses.of(i);
		}
	}
}
