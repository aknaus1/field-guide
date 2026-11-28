package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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

	private final GuideData data;
	private final UnaryOperator<String> read;
	private final BooleanSupplier remember;
	private final BiConsumer<String, String> save;
	private final List<String> bookmarks = new ArrayList<>();
	private final List<String> recent = new ArrayList<>();
	/** The record of each key in the lists. */
	private final Map<String, Ref> refs = new HashMap<>();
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
		bookmarks.clear();
		bookmarks.addAll(split(marked));
		recent.clear();
		if (remember.getAsBoolean())
		{
			recent.addAll(split(opened));
		}
		else if (!opened.isEmpty())
		{
			save(RECENT, "");
		}
		refs.clear();
		Set<String> wanted = new HashSet<>(bookmarks);
		wanted.addAll(recent);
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
		keep(bookmarks, MAX_BOOKMARKS);
		keep(recent, MAX_RECENT);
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
	private List<Ref> refs(List<String> keys)
	{
		return keys.stream().map(refs::get).map(r -> new Ref(r.npc, r.index)).collect(Collectors.toList());
	}

	boolean bookmarked(Ref ref)
	{
		return bookmarks.contains(key(ref));
	}

	/** Bookmarks a page (first in the list; past the cap the oldest goes) or takes its bookmark off. True if now bookmarked. */
	boolean toggle(Ref ref)
	{
		String key = key(ref);
		boolean add = !bookmarks.remove(key);
		if (add)
		{
			push(bookmarks, key, ref, MAX_BOOKMARKS);
		}
		save(BOOKMARKS, String.join("\n", bookmarks));
		return add;
	}

	/** Puts an opened page first among the recent ones, once, while recent lookups are remembered. */
	void visit(Ref ref)
	{
		if (remember.getAsBoolean())
		{
			String key = key(ref);
			recent.remove(key);
			push(recent, key, ref, MAX_RECENT);
			save(RECENT, String.join("\n", recent));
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

	private void push(List<String> keys, String key, Ref ref, int cap)
	{
		keys.add(0, key);
		refs.put(key, ref);
		keep(keys, cap);
	}

	/** Drops keys without a record, then any past the cap. */
	private void keep(List<String> keys, int cap)
	{
		keys.removeIf(key -> !refs.containsKey(key));
		while (keys.size() > cap)
		{
			keys.remove(keys.size() - 1);
		}
	}

	private static String text(String value)
	{
		return value == null ? "" : value;
	}

	/** The saved keys in order, each once. */
	private static List<String> split(String saved)
	{
		Set<String> keys = new LinkedHashSet<>();
		for (String key : saved.split("\n"))
		{
			if (!key.isEmpty())
			{
				keys.add(key);
			}
		}
		return new ArrayList<>(keys);
	}
}
