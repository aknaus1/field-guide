package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
	public void curatedLinesComeFirstAndReplaceTheCounts()
	{
		// The whip has curated lines: they lead, its wear line follows, and no count line is left.
		List<String> whip = text(uses, 4151);
		assertEquals("Combat: A fast one-handed slash weapon at Attack 70, widely used for Slayer and melee training.",
			whip.get(0));
		assertEquals(4, whip.size());
		assertTrue(whip.get(3), whip.get(3).startsWith("Wear: "));
		assertTrue(whip.stream().noneMatch(l -> l.startsWith("Ingredient")));
		// Every version of a page shares them: the four prayer potion doses.
		for (int id : new int[]{2434, 139, 141, 143})
		{
			assertEquals("Combat", uses.of(data.itemForId(id)).get(0).lead);
		}
		assertFalse(uses.of(data.itemForId(2347)).get(0).usedIn);
	}

	@Test
	public void equipmentRanksOnOneBonusInItsSlot()
	{
		assertEquals("Wear: weapon, for melee (slash). +82 strength ranks joint 68th of 1,074 weapon slot items",
			wear(4151));
		assertEquals("Wear: weapon, for melee. +45 slash attack ranks joint 142nd of 1,074 weapon slot items",
			lines(1333).get(0));
		assertEquals("Wear: body, for defence. +133 ranged defence ranks 4th of 482 body slot items", wear(11832));
		assertEquals("Wear: body, for ranged. +30 ranged attack ranks joint 11th of 482 body slot items",
			lines(2503).get(0));
		assertEquals("Wear: body, for magic. +3% magic damage ranks joint 1st of 482 body slot items", lines(21021).get(0));
		assertEquals("Wear: ammo, for ranged. +49 ranged strength ranks joint 112th of 216 ammo slot items",
			lines(892).get(0));
		// The same attack bonus in every style names no one style; all-zero gear gets its slot alone.
		assertEquals("Wear: neck, for every style. +10 magic attack ranks joint 5th of 201 neck slot items",
			lines(1712).get(0));
		assertEquals("Wear: head, no combat bonuses", lines(1949).get(0));
		// A weapon ranks on what it attacks with, not on its few points of defence.
		assertEquals("Wear: weapon, for melee and magic. +12 magic attack ranks joint 111th of 1,074 weapon slot items",
			wear(1391));
	}

	@Test
	public void recipesCountBySkill()
	{
		// A saw and a needle (the hammer and chisel have curated lines).
		assertEquals(List.of("Tool for 578 recipes: Construction 1–99, Sailing 1–92, Cooking 5–44, 3 more skills"),
			lines(8794));
		assertEquals(List.of("Ingredient in 2 recipes",
			"Tool for 77 recipes: Crafting 1–84, Woodcutting 50, 15 with no skill"), lines(1733));
		assertEquals(List.of("Ingredient in 15 recipes: Herblore 1–19, 1 with no skill"), lines(249));
		assertEquals(List.of("Ingredient in 7 recipes: Smithing 15–30, Magic 43"), lines(440));
		ItemUses.Use tool = counts.of(data.itemForId(8794)).get(0);
		assertTrue(tool.usedIn);
		assertTrue(tool.tip, tool.tip.startsWith("Per skill: Construction "));
	}

	@Test
	public void skillsCountOnceWhateverTheirCaseAndUnknownLevelsGiveNoRange()
	{
		// Three knife recipes (Haddock eye and the like) spell it "cooking"; they count with the rest.
		assertTrue(lines(946).contains("Tool for 168 recipes: Cooking 1–77, Fletching 1–92, Crafting 10–40,"
			+ " 45 with no skill"));
		assertTrue(lines(32317).contains("Ingredient in 5 recipes: Cooking 1–73, 1 with no skill"));
		// The Sanguine torva recipes give Magic a level of 0: no level is known.
		assertTrue(lines(28336).contains("Ingredient in 3 recipes: Magic"));
	}

	@Test
	public void baitAndCurrency()
	{
		// Feathers and marks of grace (fishing bait and Tokkul have curated lines).
		assertEquals(List.of("Ingredient in 27 recipes: Fletching 1–95, 2 with no skill", "Tool for 1 recipe",
			"Used up by 5 gathering methods: Fishing 20–70"), lines(314));
		assertFalse(counts.of(data.itemForId(314)).get(2).usedIn);
		assertEquals(List.of("Currency at 1 shop, for 7 items"), lines(11849));
		// A book with no bonuses, recipes, shops or alch value has nothing to say.
		assertTrue(lines(24051).isEmpty());
	}

	@Test
	public void highAlchAgainstTheGrandExchange()
	{
		int rune = uses.natureRune();
		assertEquals(561, data.items[rune].iconId());
		assertTrue(ItemUses.priced(data.items[rune]));
		// Tradeable items wait for prices, so their line is not among the ones built at once.
		assertTrue(lines(1127).stream().noneMatch(l -> l.startsWith("High alch")));

		assertEquals("High alch: 1,200 gp more than selling on the GE, after a nature rune",
			ItemUses.value(2000, 700, 100, true).toString());
		assertEquals("High alch: 3,400 gp less than selling on the GE, after a nature rune",
			ItemUses.value(1000, 4300, 100, true).toString());
		assertEquals("High alch: 300 gp more than selling on the GE (nature rune not counted)",
			ItemUses.value(1000, 700, 0, true).toString());
		assertEquals("High alch: the same as selling on the GE", ItemUses.value(800, 700, 100, true).toString());
		assertEquals("High alch: 1,000 gp; no GE price known", ItemUses.value(1000, 0, 100, true).toString());
		assertEquals("High alch: 1,000 gp", ItemUses.value(1000, 0, 0, false).toString());
	}

	@Test
	public void untradeableItemsStateTheirAlchValue()
	{
		for (int i = 0; i < data.items.length; i++)
		{
			GuideData.Item item = data.items[i];
			if (ItemUses.alchs(item) && !ItemUses.priced(item))
			{
				List<ItemUses.Use> found = counts.of(i);
				assertEquals("High alch: " + Ui.num(item.highAlch) + " gp", found.get(found.size() - 1).toString());
				return;
			}
		}
		throw new AssertionError("no untradeable item with an alch value");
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
