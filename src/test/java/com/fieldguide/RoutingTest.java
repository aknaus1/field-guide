package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.events.PluginMessage;
import org.junit.Test;

public class RoutingTest
{
	private static final WorldPoint LUMBRIDGE = new WorldPoint(3212, 3246, 0);

	private static PluginMessage result(Object id, boolean reached, Integer cost, String reason)
	{
		Map<String, Object> data = new HashMap<>();
		data.put("id", id);
		data.put("reached", reached);
		data.put("cost", cost);
		data.put("reason", reason);
		return new PluginMessage(Routing.SHORTEST_PATH, "result", data);
	}

	@Test
	public void queriesGoToShortestPathWithUniqueIds()
	{
		Routing routing = new Routing();
		PluginMessage first = routing.query(LUMBRIDGE, r -> { });
		PluginMessage second = routing.query(Set.of(LUMBRIDGE), r -> { });
		assertEquals("shortestpath", first.getNamespace());
		assertEquals("query", first.getName());
		assertSame(LUMBRIDGE, first.getData().get("target"));
		// No start: Shortest Path then starts from the player.
		assertFalse(first.getData().containsKey("start"));
		assertTrue(((String) first.getData().get("id")).startsWith("fieldguide-"));
		assertNotEquals(first.getData().get("id"), second.getData().get("id"));
		assertEquals(2, routing.waiting());
	}

	@Test
	public void resultsReachTheirQueryOnce()
	{
		Routing routing = new Routing();
		List<Routing.Result> results = new ArrayList<>();
		Object id = routing.query(LUMBRIDGE, results::add).getData().get("id");

		assertFalse(routing.onMessage(new PluginMessage("gps", "result", Map.of("id", id))));
		assertFalse(routing.onMessage(new PluginMessage(Routing.SHORTEST_PATH, "currentTarget", Map.of("id", id))));
		assertFalse(routing.onMessage(result("otherplugin-1", true, 10, "TARGET_REACHED")));
		assertFalse(routing.onMessage(result(7, true, 10, "TARGET_REACHED")));
		assertTrue(results.isEmpty());

		assertTrue(routing.onMessage(result(id, true, 75, "TARGET_REACHED")));
		assertFalse(routing.onMessage(result(id, true, 75, "TARGET_REACHED")));
		assertEquals(1, results.size());
		assertTrue(results.get(0).reached);
		assertEquals(75, results.get(0).ticks());
		assertEquals("45s", results.get(0).text());
		assertEquals(0, routing.waiting());
	}

	@Test
	public void forgottenQueriesAreIgnored()
	{
		Routing routing = new Routing();
		List<Routing.Result> results = new ArrayList<>();
		Object id = routing.query(LUMBRIDGE, results::add).getData().get("id");
		routing.forget();
		assertFalse(routing.onMessage(result(id, true, 75, "TARGET_REACHED")));
		assertTrue(results.isEmpty());
	}

	@Test
	public void failuresCanBeRetriedAndUnreachablePlacesCannot()
	{
		Routing routing = new Routing();
		List<Routing.Result> results = new ArrayList<>();
		// A failure message has no cost.
		routing.onMessage(result(routing.query(LUMBRIDGE, results::add).getData().get("id"), false, null, "CANCELLED"));
		Routing.Result cancelled = results.get(0);
		assertTrue(cancelled.failed());
		assertEquals(-1, cancelled.ticks());
		assertEquals("\u2013", cancelled.text());

		Routing.Result exhausted = new Routing.Result(false, 120, "SEARCH_EXHAUSTED");
		assertFalse(exhausted.failed());
		assertEquals(-1, exhausted.ticks());
		assertEquals("no route", exhausted.text());

		assertTrue(new Routing.Result(false, -1, null).failed());
		assertTrue(new Routing.Result(true, -1, "TARGET_REACHED").failed());
		assertNull(new Routing.Result(false, -1, null).reason);
	}

	@Test
	public void pathAndClearGoToTheChosenPlugin()
	{
		Set<WorldPoint> targets = Set.of(LUMBRIDGE, new WorldPoint(3164, 3483, 0));
		PluginMessage shortestPath = Routing.path(Routing.SHORTEST_PATH, targets);
		assertEquals("shortestpath", shortestPath.getNamespace());
		assertEquals("path", shortestPath.getName());
		assertSame(targets, shortestPath.getData().get("target"));
		assertFalse(shortestPath.getData().containsKey("start"));

		PluginMessage gps = Routing.path(Routing.GPS, LUMBRIDGE);
		assertEquals("gps", gps.getNamespace());
		assertEquals("path", gps.getName());
		assertEquals("Field Guide", gps.getData().get("source"));

		assertEquals("gps", Routing.clear(Routing.GPS).getNamespace());
		assertEquals("clear", Routing.clear(Routing.SHORTEST_PATH).getName());
	}
}
