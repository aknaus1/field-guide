package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.Map;
import org.junit.BeforeClass;
import org.junit.Test;

public class ShoppingTest
{
	private static GuideData data;
	private static int air;
	private static int cape;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
		air = data.itemForId(556);
		cape = data.itemForId(9765);
	}

	private static Shopping aubury(Access access)
	{
		return Shopping.stops(data, Map.of(air, 1L, cape, 1L), access, true).stream()
			.filter(stop -> stop.shop.name.startsWith("Aubury")).findFirst().orElseThrow();
	}

	@Test
	public void unknownCapeAccessCannotInflateTheConfirmedSubtotal()
	{
		Shopping stop = aubury(Access.NONE);
		assertTrue(stop.uncertain);
		assertEquals(Map.of(air, 1L), stop.available);
		assertEquals("Confirmed items · 4 gp", stop.total());
		assertTrue(stop.lines.stream().anyMatch(s -> s.contains("~99,000 gp") && s.contains("Check 99 Runecraft")));
		assertTrue(stop.lines.stream().anyMatch(s -> s.contains("Air rune × 1 · 4 gp")));
	}

	@Test
	public void shopTotalsFollowTheCheckOffQuantitiesAfterALevelChange()
	{
		Shopping locked = aubury(Access.load("q=;s=RUNECRAFT:98;v="));
		assertTrue(locked.unavailable);
		assertEquals(Map.of(air, 1L), locked.available);
		assertEquals("Confirmed items · 4 gp", locked.total());
		Shopping open = aubury(Access.load("q=;s=RUNECRAFT:99;v="));
		assertFalse(open.uncertain);
		assertEquals(Map.of(air, 1L, cape, 1L), open.available);
		assertEquals("99,004 gp", open.total());
	}
}
