package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Bookmarked and recently opened pages, newest first. They are saved by keys that outlive a new snapshot (an item's
 * game id, Wiki page and version; an NPC's Wiki page), never by record index, and a key no record has any more is
 * dropped when read. Keys are only ever compared, never taken apart. Saved for the RuneLite profile, not per account
 * (the reference list is the player's), and not as config items, so the config panel's Reset leaves them. EDT only.
 */
final class Bookmarks
{
	/** Config keys in {@link FieldGuideConfig#GROUP}: the keys of each list, one a line. */
	static final String BOOKMARKS = "bookmarks";
	static final String RECENT = "recentLookups";
	static final int MAX_BOOKMARKS = 50;
	static final int MAX_RECENT = 10;
	/** A separate line after the original key, so older versions still see the same NPC page. */
	private static final String VARIANT = "variant\t";

	private final GuideData data;
	private final UnaryOperator<String> read;
	private final BooleanSupplier remember;
	private final BiConsumer<String, String> save;
	private final List<Ref> bookmarks = new ArrayList<>();
	private final List<Ref> recent = new ArrayList<>();
	/** What each config key held when last read or saved here ("" for nothing), so another writer's change shows. */
	private final Map<String, String> saved = new HashMap<>();

	/**
	 * Reads the saved lists; {@code read} gets a config key's value, {@code remember} is "Remember recent lookups",
	 * {@code save} gets a config key and value.
	 */
	Bookmarks(GuideData data, UnaryOperator<String> read, BooleanSupplier remember, BiConsumer<String, String> save)
	{
		this.data = data;
		this.read = read;
		this.remember = remember;
		this.save = save;
		reload();
	}

	/**
	 * Reads the lists again if the config no longer holds what was last read or saved here (a profile switch, another
	 * writer); true if it did. With recent lookups not remembered, saved ones are cleared rather than read.
	 */
	boolean reload()
	{
		String marked = text(read.apply(BOOKMARKS));
		String opened = text(read.apply(RECENT));
		if (marked.equals(saved.get(BOOKMARKS)) && opened.equals(saved.get(RECENT)))
		{
			return false;
		}
		saved.put(BOOKMARKS, marked);
		saved.put(RECENT, opened);
		if (!remember.getAsBoolean() && !opened.isEmpty())
		{
			save(RECENT, "");
			opened = "";
		}
		Map<String, String> pins = split(marked);
		Map<String, String> visits = split(opened);
		Map<String, Ref> refs = new HashMap<>();
		Set<String> wanted = new HashSet<>(pins.keySet());
		wanted.addAll(visits.keySet());
		// One pass over the snapshot finds every saved key that still has a record.
		for (int i = 0; !wanted.isEmpty() && i < data.items.length + data.npcs.length; i++)
		{
			Ref ref = i < data.items.length ? new Ref(false, i) : new Ref(true, i - data.items.length);
			String key = key(ref);
			if (wanted.remove(key))
			{
				refs.put(key, ref);
			}
		}
		restore(bookmarks, pins, refs, MAX_BOOKMARKS);
		restore(recent, visits, refs, MAX_RECENT);
		return true;
	}

	/** A record's saved key: tab-separated fields, as no name, page or version holds a tab or line break. */
	String key(Ref ref)
	{
		if (ref.npc)
		{
			return "npc\t" + data.npcs[ref.index].page;
		}
		Item item = data.items[ref.index];
		return "item\t" + item.iconId() + "\t" + item.page + (item.version == null ? "" : "\t" + item.version);
	}

	List<Ref> bookmarks()
	{
		return refs(bookmarks);
	}

	List<Ref> recent()
	{
		return refs(recent);
	}

	/** New refs, so opening one counts as a new visit to the page (see {@link Pages#page}). */
	private List<Ref> refs(List<Ref> list)
	{
		return list.stream().map(r -> new Ref(r.npc, r.index, r.version)).collect(Collectors.toList());
	}

	boolean bookmarked(Ref ref)
	{
		return bookmarks.stream().anyMatch(r -> samePage(r, ref));
	}

	private static boolean samePage(Ref a, Ref b)
	{
		return a.npc == b.npc && a.index == b.index;
	}

	/** Bookmarks a page (first in the list; past the cap the oldest goes) or takes its bookmark off. True if now bookmarked. */
	boolean toggle(Ref ref)
	{
		boolean add = !bookmarks.removeIf(r -> samePage(r, ref));
		if (add)
		{
			push(bookmarks, ref, MAX_BOOKMARKS);
		}
		saveList(BOOKMARKS, bookmarks);
		return add;
	}

	/** Puts an opened page first among the recent ones, once, while recent lookups are remembered. */
	void visit(Ref ref)
	{
		if (remember.getAsBoolean())
		{
			recent.removeIf(r -> samePage(r, ref));
			push(recent, ref, MAX_RECENT);
			saveList(RECENT, recent);
		}
	}

	void forget(Ref ref)
	{
		if (recent.removeIf(r -> samePage(r, ref)))
		{
			saveList(RECENT, recent);
		}
	}

	void clearRecent()
	{
		recent.clear();
		save(RECENT, "");
	}

	private void save(String key, String value)
	{
		// Noted first: the config posts its change event before it returns.
		saved.put(key, value);
		save.accept(key, value);
	}

	private static void push(List<Ref> list, Ref ref, int cap)
	{
		list.add(0, ref);
		if (list.size() > cap)
		{
			list.remove(cap);
		}
	}

	private void saveList(String group, List<Ref> list)
	{
		List<String> lines = new ArrayList<>();
		for (Ref ref : list)
		{
			lines.add(key(ref));
			if (ref.version != null && ref.version.name != null)
			{
				lines.add(VARIANT + ref.version.name);
			}
		}
		save(group, String.join("\n", lines));
	}

	/** A removed or renamed variant still leaves the bookmarked page. */
	private void restore(List<Ref> into, Map<String, String> keys, Map<String, Ref> refs, int cap)
	{
		into.clear();
		for (Map.Entry<String, String> entry : keys.entrySet())
		{
			Ref ref = refs.get(entry.getKey());
			if (ref == null)
			{
				continue;
			}
			if (ref.npc && !entry.getValue().isEmpty() && data.npcs[ref.index].versions != null)
			{
				for (GuideData.Version version : data.npcs[ref.index].versions)
				{
					if (entry.getValue().equals(version.name))
					{
						ref = new Ref(true, ref.index, version);
						break;
					}
				}
			}
			into.add(ref);
			if (into.size() == cap)
			{
				break;
			}
		}
	}

	private static String text(String value)
	{
		return value == null ? "" : value;
	}

	/** The saved keys in order, each once. */
	private static Map<String, String> split(String saved)
	{
		Map<String, String> keys = new LinkedHashMap<>();
		String[] lines = saved.split("\n");
		for (int i = 0; i < lines.length; i++)
		{
			String key = lines[i];
			if (!key.isEmpty() && !key.startsWith(VARIANT))
			{
				String version = i + 1 < lines.length && lines[i + 1].startsWith(VARIANT)
					? lines[++i].substring(VARIANT.length()) : "";
				keys.putIfAbsent(key, version);
			}
		}
		return keys;
	}
}
