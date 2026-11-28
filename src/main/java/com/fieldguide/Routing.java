package com.fieldguide;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.runelite.client.events.PluginMessage;

/**
 * The Shortest Path plugin-message contract (release 1.22.3): {@code path}, {@code clear} and {@code query} out,
 * {@code result} back, matched by {@code id}. GPS takes {@code path} and {@code clear} in its own namespace. A
 * target is a {@code WorldPoint} or a collection of them. Free of Swing and the client so it can be unit-tested.
 */
final class Routing
{
	static final String SHORTEST_PATH = "shortestpath";
	static final String GPS = "gps";
	private static final String ID_PREFIX = "fieldguide-";
	/** Result reasons for a query that didn't finish; worth asking again. */
	private static final Set<String> FAILED = Set.of("CANCELLED", "SHUTDOWN", "ERROR", "BACKEND_FAILURE", "INVALID");

	/** What pages need from the route plugins. Called on the EDT; results arrive on the EDT. */
	interface Router
	{
		/** Whether travel times can be asked for: Shortest Path is on and the player is logged in. */
		boolean canMeasure();

		/** Whether a destination can be set: GPS or Shortest Path is on and the player is logged in. */
		boolean canRoute();

		/** Whether GPS or Shortest Path is on, logged in or not: route buttons show, and work once logged in. */
		boolean installed();

		/** Shows a path to the target, or to whichever of several targets is cheapest to reach. */
		void route(Object target);

		void clear();

		/** Asks for the travel time to the target, without showing a path. */
		void measure(Object target, Consumer<Result> result);

		/** Drops the callbacks of queries still waiting, when the page they were for is gone. */
		void forget();
	}

	/** The answer to one query. */
	static final class Result
	{
		final boolean reached;
		/** Travel cost in game ticks; -1 without a path. */
		final int cost;
		final String reason;

		Result(boolean reached, int cost, String reason)
		{
			this.reached = reached;
			this.cost = cost;
			this.reason = reason;
		}

		/** The query didn't run to an answer (a new shown path cancels waiting queries, for one). */
		boolean failed()
		{
			return !reached && (reason == null || FAILED.contains(reason)) || reached && cost < 0;
		}

		/** The travel cost when the path reaches the target, else -1. */
		int ticks()
		{
			return reached && cost >= 0 ? cost : -1;
		}

		String text()
		{
			return failed() ? "\u2013" : reached ? Ui.travel(cost) : "no route";
		}
	}

	private final Map<String, Consumer<Result>> pending = new ConcurrentHashMap<>();
	private final AtomicInteger nextId = new AtomicInteger();

	/**
	 * A query for the travel time from the player to the target. Without a {@code start}, Shortest Path starts
	 * from the player's location, read when it handles the message: post it on the client thread.
	 */
	PluginMessage query(Object target, Consumer<Result> result)
	{
		String id = ID_PREFIX + nextId.incrementAndGet();
		pending.put(id, result);
		Map<String, Object> data = new HashMap<>();
		data.put("id", id);
		data.put("target", target);
		return new PluginMessage(SHORTEST_PATH, "query", data);
	}

	/** Passes a Shortest Path {@code result} to its query's callback, once. False for any other message. */
	boolean onMessage(PluginMessage message)
	{
		Map<String, Object> data = message.getData();
		if (!SHORTEST_PATH.equals(message.getNamespace()) || !"result".equals(message.getName()) || data == null
			|| !(data.get("id") instanceof String))
		{
			return false;
		}
		Consumer<Result> callback = pending.remove((String) data.get("id"));
		if (callback == null)
		{
			return false;
		}
		Object cost = data.get("cost");
		Object reason = data.get("reason");
		callback.accept(new Result(Boolean.TRUE.equals(data.get("reached")),
			cost instanceof Integer ? (Integer) cost : -1, reason instanceof String ? (String) reason : null));
		return true;
	}

	void forget()
	{
		pending.clear();
	}

	int waiting()
	{
		return pending.size();
	}

	/** Shows a path in the given plugin's namespace; GPS shows {@code source} in its route header. */
	static PluginMessage path(String namespace, Object target)
	{
		Map<String, Object> data = new HashMap<>();
		data.put("target", target);
		if (GPS.equals(namespace))
		{
			data.put("source", "Field Guide");
		}
		return new PluginMessage(namespace, "path", data);
	}

	static PluginMessage clear(String namespace)
	{
		return new PluginMessage(namespace, "clear", new HashMap<>());
	}
}
