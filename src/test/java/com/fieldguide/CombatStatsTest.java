package com.fieldguide;

import java.util.List;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import org.junit.Test;

public class CombatStatsTest
{
	@Test
	public void maxHitListsSplitIntoAttacks()
	{
		List<String[]> hits = CombatStats.maxHits("30 (Magic), 28 (Ranged), 32 (Melee), 72 (Dragonfire), "
			+ "121 (Dragonfire Bomb/Special), 41 (Rapid Fire/Special), 17x2 (default), ? (Ice Prison)");
		assertEquals(8, hits.size());
		assertArrayEquals(new String[]{"30", "Magic"}, hits.get(0));
		assertArrayEquals(new String[]{"121", "Dragonfire Bomb/Special"}, hits.get(4));
		assertArrayEquals(new String[]{"17x2", "default"}, hits.get(6));
		assertArrayEquals(new String[]{"?", "Ice Prison"}, hits.get(7));
	}

	@Test
	public void plainMaxHitHasNoAttackName()
	{
		List<String[]> hits = CombatStats.maxHits("8");
		assertEquals(1, hits.size());
		assertArrayEquals(new String[]{"8", null}, hits.get(0));
	}

	@Test
	public void maxHitTextThatIsNotAListIsLeftAsWritten()
	{
		assertNull(CombatStats.maxHits("Varies"));
		assertNull(CombatStats.maxHits("15 (melee) 33 (special attack)"));
		assertNull(CombatStats.maxHits("115% of targeted player's max hit"));
		assertNull(CombatStats.maxHits("32 total 4+8+20"));
		assertNull(CombatStats.maxHits("8, 14 (without Nose peg)"));
	}

	@Test
	public void stylesAreColouredByCombatStyle()
	{
		assertEquals(CombatStats.MELEE, CombatStats.styleColor("Slash"));
		assertEquals(CombatStats.MAGIC, CombatStats.styleColor("Magical melee"));
		assertEquals(CombatStats.RANGED, CombatStats.styleColor("Ranged"));
		assertEquals(Ui.TEXT, CombatStats.styleColor("Dragonfire"));
	}
}
