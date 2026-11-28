package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import com.google.gson.Gson;
import java.io.IOException;
import org.junit.Test;

/** Kills needed for a chance of a drop, from its rate and rolls. */
public class DropOddsTest
{
	@Test
	public void oneRollOfOneIn128()
	{
		assertEquals(89, DropOdds.kills(1 / 128d, 1, 0.5), 0);
		assertEquals(294, DropOdds.kills(1 / 128d, 1, 0.9), 0);
		assertEquals(128, DropOdds.average(1 / 128d, 1), 1e-9);
	}

	@Test
	public void oneIn512()
	{
		assertEquals("50% by 355 · 90% by 1,178", DropOdds.brief(1 / 512d, 1, false));
		assertEquals("50% by ~355 · 90% by ~1,178", DropOdds.brief(1 / 512d, 1, true));
	}

	@Test
	public void moreRollsNeedFewerKills()
	{
		// Two rolls of 1/128 is the chance of a single roll of 1 - (127/128)^2.
		assertEquals(1 - Math.pow(127 / 128d, 2), DropOdds.chance(1 / 128d, 2, 1), 1e-12);
		assertEquals(45, DropOdds.kills(1 / 128d, 2, 0.5), 0);
		// Each roll can drop it, so the average counts drops per kill (2/128), not kills with at least one.
		assertEquals(64, DropOdds.average(1 / 128d, 2), 1e-9);
		assertTrue(DropOdds.full(1 / 8d, 4, false, true).contains("On average 1 per 2 kills"));
	}

	@Test
	public void exactAndTinyChances()
	{
		assertEquals("Even odds drop on the first kill for 50%", 1, DropOdds.kills(0.5, 1, 0.5), 0);
		assertEquals(1, DropOdds.kills(0.999, 1, 0.5), 0);
		assertEquals(1, DropOdds.kills(0.5, 1e9, 0.99), 0);
		assertTrue(DropOdds.kills(1e-9, 1, 0.5) > 6.9e8);
	}

	@Test
	public void chanceInKills()
	{
		assertEquals(0.5, DropOdds.chance(0.5, 1, 1), 1e-12);
		assertEquals(0.75, DropOdds.chance(0.5, 1, 2), 1e-12);
		assertEquals(0, DropOdds.chance(0.5, 1, 0), 0);
	}

	@Test
	public void onlyRealChancesApply()
	{
		assertTrue(DropOdds.applies(1 / 128d, 1));
		assertFalse("Always", DropOdds.applies(1, 1));
		assertFalse("Unknown", DropOdds.applies(-1, 1));
		assertFalse(DropOdds.applies(0, 1));
		assertFalse(DropOdds.applies(0.5, 0));
	}

	@Test
	public void tooltipListsTheTargets()
	{
		String tip = DropOdds.full(1 / 128d, 1, false, true);
		assertTrue(tip, tip.contains("Kills for at least one drop at this row's rate") && tip.contains("50% by 89")
			&& tip.contains("90% by 294") && tip.contains("99% by 588") && tip.contains("On average 1 per 128 kills"));
		String rough = DropOdds.full(1 / 128d, 1.33, true, false);
		assertTrue(rough, rough.startsWith("<html>Tries for") && rough.contains("50% by ~") && rough.contains("99% by ~")
			&& rough.contains("On average 1 per ~96 tries"));
		// More than one drop a kill on average.
		assertTrue(DropOdds.full(0.75, 2, false, true).endsWith("On average 1.5 per kill"));
		assertTrue(DropOdds.full(0.5, 2, false, false).endsWith("On average 1 per try"));
	}

	@Test
	public void snapshotRowsSayKillsOnlyForKills() throws IOException
	{
		GuideData data = GuideData.load(new Gson());
		int killed = 0;
		int tried = 0;
		int rough = 0;
		for (GuideData.Drop drop : data.drops)
		{
			// Every drop type the snapshot names is known: a word in lower case leads the notes.
			String type = drop.notes.split(";")[0].trim();
			assertTrue(drop.notes, !type.matches("[a-z]+") || DropOdds.NOT_KILLED.contains(type));
			boolean kill = DropOdds.killed(data.npcs[drop.npc], drop.notes);
			killed += kill ? 1 : 0;
			tried += kill ? 0 : 1;
			rough += DropOdds.rough(drop) ? 1 : 0;
			assertFalse(drop.notes, kill && data.npcs[drop.npc].isOther());
		}
		assertTrue(killed + " killed", killed > 25_000);
		assertTrue(tried + " tried", tried > 10_000);
		assertTrue(rough + " rough", rough > 1_000);
	}

	@Test
	public void dropTypesInNotes()
	{
		GuideData.Npc npc = new GuideData.Npc();
		npc.kind = "npc";
		assertTrue(DropOdds.killed(npc, ""));
		assertTrue("Members marker, not a drop type", DropOdds.killed(npc, "(m)"));
		assertFalse(DropOdds.killed(npc, "thieving"));
		assertFalse(DropOdds.killed(npc, "reward; (m)"));
		npc.kind = "other";
		assertFalse("Not an NPC", DropOdds.killed(npc, ""));
		GuideData.Drop drop = new GuideData.Drop();
		drop.rolls = 1;
		assertFalse(DropOdds.rough(drop));
		drop.flags = GuideData.APPROXIMATE;
		assertTrue(DropOdds.rough(drop));
		drop.flags = 0;
		drop.rolls = 1.7;
		assertTrue(DropOdds.rough(drop));
	}
}
