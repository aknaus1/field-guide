package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import com.fieldguide.Access.Offer;
import com.fieldguide.Access.Status;
import com.google.gson.Gson;
import java.io.IOException;
import java.io.StringReader;
import java.util.Collections;
import java.util.Map;
import net.runelite.api.Skill;
import org.junit.BeforeClass;
import org.junit.Test;

/** Shop requirements against an account's progress: met, unmet and unknown, and the price each player pays. */
public class AccessTest
{
	private static final Gson GSON = new Gson();
	private static GuideData data;

	@BeforeClass
	public static void load() throws IOException
	{
		// reqs: 0 a quest, 1 60 Attack, 2 a diary, 3 the quest and the diary, 4 unknown, 5 two of 0-2.
		String json = "{\"schema\":2,"
			+ "\"items\":[{\"n\":\"Coins\",\"p\":\"Coins\",\"ids\":[995]},{\"n\":\"Barrows gloves\",\"p\":\"Barrows gloves\",\"ids\":[7462]},"
			+ "{\"n\":\"Obsidian cape\",\"p\":\"Obsidian cape\",\"ids\":[6568]},{\"n\":\"Tokkul\",\"p\":\"Tokkul\",\"ids\":[6529]}],"
			+ "\"npcs\":[],"
			+ "\"shops\":[{\"n\":\"Chest\",\"p\":\"Chest\",\"m\":1,\"places\":[],\"req\":[]},"
			+ "{\"n\":\"Guild\",\"p\":\"Guild\",\"m\":1,\"places\":[],\"req\":[1]}],"
			+ "\"reqs\":[{\"k\":\"quest\",\"q\":\"COOKS_ASSISTANT\"},{\"k\":\"skill\",\"s\":\"ATTACK\",\"l\":60},"
			+ "{\"k\":\"diary\",\"r\":\"LUMBRIDGE\",\"t\":\"HARD\",\"vb\":4537},{\"k\":\"all\",\"of\":[0,2]},"
			+ "{\"k\":\"unknown\",\"why\":\"White Knight rank Master\"},{\"k\":\"count\",\"n\":2,\"of\":[0,1,2]}],"
			+ "\"stock\":[[0,1,130000,0,1,0,\"\",[[130000,0,0],[104000,0,3]]],"
			+ "[1,2,5000,0,1,0,\"\",[]],"
			+ "[0,2,90000,3,1,0,\"\",[[90000,3,-1],[78000,3,4]]]],"
			+ "\"recipes\":[],\"drops\":[]}";
		data = GuideData.read(GSON, new StringReader(json));
	}

	@Test
	public void withoutProgressOnlyRowsNeedingNothingAreOpen()
	{
		Access none = Access.NONE;
		assertFalse(none.known);
		assertEquals(Status.UNKNOWN, none.offer(data, data.stock[0]).status);
		assertEquals(Status.UNKNOWN, none.offer(data, data.stock[1]).status);
		Offer cape = none.offer(data, data.stock[2]);
		assertEquals(Status.OPEN, cape.status);
		assertEquals(90000, cape.price);
		assertFalse("An unknown requirement never gives its discount", cape.discounted);
	}

	@Test
	public void requirementsLockRowsAndDiscountsNeedTheirOwn()
	{
		Access cook = Access.load("q=COOKS_ASSISTANT;s=ATTACK:50;v=");
		Offer gloves = cook.offer(data, data.stock[0]);
		assertEquals(Status.OPEN, gloves.status);
		assertEquals(130000, gloves.price);
		assertFalse(gloves.discounted);
		Offer guild = cook.offer(data, data.stock[1]);
		assertEquals(Status.LOCKED, guild.status);
		assertEquals("60 Attack", guild.reason);
		assertEquals("Only the quest of two needed", Boolean.FALSE, cook.meets(data, 5));

		Access diary = Access.load("q=COOKS_ASSISTANT;s=ATTACK:60;v=4537");
		Offer cheaper = diary.offer(data, data.stock[0]);
		assertEquals(104000, cheaper.price);
		assertTrue(cheaper.discounted);
		assertEquals("Cook's Assistant, Lumbridge & Draynor hard diary", cheaper.reason);
		assertEquals(Status.OPEN, diary.offer(data, data.stock[1]).status);
		assertEquals(Boolean.TRUE, diary.meets(data, 5));

		Access nothing = Access.load("q=;s=ATTACK:1;v=");
		Offer locked = nothing.offer(data, data.stock[0]);
		assertEquals(Status.LOCKED, locked.status);
		assertEquals("Cook's Assistant", locked.reason);
		assertEquals(Boolean.FALSE, nothing.meets(data, 5));
	}

	@Test
	public void aCountOrAllWithAnUnknownPartIsUnknownUntilItCanBeDecided()
	{
		// Logged in once without Attack read: the skill part is unknown.
		Access noSkills = Access.load("q=COOKS_ASSISTANT;s=;v=");
		assertNull(noSkills.meets(data, 1));
		assertNull(noSkills.meets(data, 5));
		assertEquals(Boolean.TRUE, Access.load("q=COOKS_ASSISTANT;s=;v=4537").meets(data, 5));
		assertNull(noSkills.meets(data, 4));
	}

	@Test
	public void progressIsSavedAndLoadedPerAccount()
	{
		Access saved = Access.load("q=COOKS_ASSISTANT;s=ATTACK:60;v=4537");
		assertEquals(saved, Access.load(saved.save()));
		assertSame(Access.NONE, Access.load(null));
		assertSame(Access.NONE, Access.load("garbage"));
		assertSame(Access.NONE, Access.load("q=A;s=ATTACK:x;v="));
	}

	@Test
	@SuppressWarnings("unchecked")
	public void thePayloadListsWhatTheAccountCanBuyInPlainTypes()
	{
		Map<String, Object> payload = Access.load("q=COOKS_ASSISTANT;s=ATTACK:50;v=").payload(data);
		assertEquals(1, payload.get("version"));
		assertEquals(Boolean.TRUE, payload.get("known"));
		assertEquals(Collections.singletonMap(7462, 130000), payload.get("coins"));
		assertEquals(Collections.singletonMap(6568, "90,000 Tokkul"), payload.get("other"));
		Map<Integer, Integer> none = (Map<Integer, Integer>) Access.NONE.payload(data).get("coins");
		assertTrue("Unknown rows aren't offered", none.isEmpty());
	}

	@Test
	public void everyRequirementInTheBundledSnapshotNamesARealQuestOrSkill() throws IOException
	{
		GuideData bundled = GuideData.load(GSON);
		for (GuideData.Req req : bundled.reqs)
		{
			if ("quest".equals(req.kind))
			{
				assertNotNull(req.quest, Access.quest(req.quest));
			}
			else if ("skill".equals(req.kind))
			{
				assertNotNull(req.skill, Skill.valueOf(req.skill));
			}
		}
	}
}
