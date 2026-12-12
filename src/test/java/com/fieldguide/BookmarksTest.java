package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

/** Bookmark keys against the real snapshot, and the order, dedupe and caps of the two lists. */
public class BookmarksTest
{
	private static GuideData data;
	private final Map<String, String> config = new HashMap<>();
	private boolean remember = true;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	private Bookmarks bookmarks()
	{
		return new Bookmarks(data, config::get, () -> remember, config::put);
	}

	private static Ref item(int i)
	{
		return new Ref(false, i);
	}

	private static List<String> ids(List<Ref> refs)
	{
		return refs.stream().map(r -> (r.npc ? "n" : "i") + r.index).collect(Collectors.toList());
	}

	@Test
	public void everyRecordHasItsOwnKey()
	{
		Bookmarks marks = bookmarks();
		Set<String> keys = new HashSet<>();
		for (int i = 0; i < data.items.length; i++)
		{
			String key = marks.key(item(i));
			assertFalse(key, key.contains("\n"));
			assertTrue("Shared key " + key, keys.add(key));
		}
		for (int i = 0; i < data.npcs.length; i++)
		{
			String key = marks.key(new Ref(true, i));
			assertFalse(key, key.contains("\n"));
			assertTrue("Shared key " + key, keys.add(key));
		}
	}

	@Test
	public void savedListsReadBackToTheSameRecords()
	{
		Bookmarks marks = bookmarks();
		List<Ref> want = new ArrayList<>();
		// Spread over the snapshot, items and NPCs, the last of each included.
		for (int i = 0; i < 6; i++)
		{
			want.add(item(i * (data.items.length - 1) / 5));
			want.add(new Ref(true, i * (data.npcs.length - 1) / 5));
		}
		for (Ref ref : want)
		{
			marks.toggle(ref);
			marks.visit(ref);
		}
		List<String> newestFirst = ids(want);
		Collections.reverse(newestFirst);
		Bookmarks read = bookmarks();
		assertEquals(newestFirst, ids(read.bookmarks()));
		assertEquals(newestFirst.subList(0, Bookmarks.MAX_RECENT), ids(read.recent()));
		assertTrue(read.bookmarked(want.get(3)));
		assertFalse(read.bookmarked(item(1)));
	}

	@Test
	public void independentNpcVariantsSurviveReloadAndKeepTheirOriginalPageKeys()
	{
		Bookmarks marks = bookmarks();
		Ref after = data.search("vorkath post-quest", 1).get(0);
		Ref quest = data.search("vorkath dragon slayer ii", 1).get(0);
		marks.toggle(after);
		marks.visit(after);
		marks.visit(quest);
		assertEquals(marks.key(after), config.get(Bookmarks.BOOKMARKS).split("\n")[0]);
		Bookmarks read = bookmarks();
		assertEquals(1, read.recent().size());
		assertEquals("Dragon Slayer II", read.recent().get(0).version.name);
		assertEquals("Post-quest", read.bookmarks().get(0).version.name);
		assertTrue(read.bookmarked(quest));
		assertFalse(read.toggle(quest));
		assertTrue(read.bookmarks().isEmpty());

		// A saved page still opens with the default version when the old variant disappears.
		config.put(Bookmarks.BOOKMARKS, marks.key(after) + "\nvariant\tRenamed");
		Ref fallback = bookmarks().bookmarks().get(0);
		assertEquals(after.index, fallback.index);
		assertNull(fallback.version);
	}

	@Test
	public void forgetOnlyRemovesTheChosenRecentLookup()
	{
		Bookmarks marks = bookmarks();
		marks.toggle(item(2));
		marks.visit(item(1));
		marks.visit(item(2));
		marks.visit(item(3));
		marks.forget(item(2));
		assertEquals(List.of("i3", "i1"), ids(bookmarks().recent()));
		assertTrue(bookmarks().bookmarked(item(2)));
	}

	@Test
	public void unknownAndRepeatedKeysAreDropped()
	{
		String whip = bookmarks().key(item(data.itemForId(4151)));
		config.put(Bookmarks.BOOKMARKS, "item\t4151\tNo such page\n" + whip + "\n\nnpc\tNo such NPC\n" + whip);
		config.put(Bookmarks.RECENT, "garbage");
		Bookmarks read = bookmarks();
		assertEquals(List.of("i" + data.itemForId(4151)), ids(read.bookmarks()));
		assertTrue(read.recent().isEmpty());
	}

	@Test
	public void aRevisitMovesToTheFront()
	{
		Bookmarks marks = bookmarks();
		marks.visit(item(1));
		marks.visit(item(2));
		marks.visit(item(3));
		marks.visit(item(1));
		assertEquals(List.of("i1", "i3", "i2"), ids(marks.recent()));
		assertEquals(List.of("i1", "i3", "i2"), ids(bookmarks().recent()));
	}

	@Test
	public void listsStopAtTheirCaps()
	{
		Bookmarks marks = bookmarks();
		for (int i = 0; i < Bookmarks.MAX_BOOKMARKS + 3; i++)
		{
			marks.toggle(item(i));
			marks.visit(item(i));
		}
		Bookmarks read = bookmarks();
		assertEquals(Bookmarks.MAX_BOOKMARKS, read.bookmarks().size());
		assertEquals("i" + (Bookmarks.MAX_BOOKMARKS + 2), ids(read.bookmarks()).get(0));
		// The oldest went.
		assertFalse(read.bookmarked(item(2)));
		assertTrue(read.bookmarked(item(3)));
		assertEquals(Bookmarks.MAX_RECENT, read.recent().size());
	}

	@Test
	public void toggleTakesABookmarkOff()
	{
		Bookmarks marks = bookmarks();
		assertTrue(marks.toggle(item(5)));
		assertTrue(marks.toggle(item(6)));
		assertFalse(marks.toggle(item(5)));
		assertEquals(List.of("i6"), ids(bookmarks().bookmarks()));
	}

	@Test
	public void recentIsKeptOnlyWhileRemembered()
	{
		Bookmarks marks = bookmarks();
		marks.visit(item(1));
		remember = false;
		marks.visit(item(2));
		assertEquals(List.of("i1"), ids(marks.recent()));
		// Read with the option off, the saved list is cleared, as the option says.
		assertTrue(bookmarks().recent().isEmpty());
		assertEquals("", config.get(Bookmarks.RECENT));
		remember = true;
		marks.clearRecent();
		assertTrue(bookmarks().recent().isEmpty());
		assertEquals("", config.get(Bookmarks.RECENT));
	}

	@Test
	public void anotherWritersListsAreReadAgain()
	{
		Bookmarks marks = bookmarks();
		marks.toggle(item(1));
		// Its own save is what it last wrote, so there is nothing to read.
		assertFalse(marks.reload());
		// Another profile's list (a RuneLite profile switch).
		config.put(Bookmarks.BOOKMARKS, marks.key(item(2)) + "\n" + marks.key(item(3)));
		assertTrue(marks.reload());
		assertEquals(List.of("i2", "i3"), ids(marks.bookmarks()));
		assertFalse(marks.bookmarked(item(1)));
		assertFalse(marks.reload());
	}

	@Test
	public void listsClearedElsewhereAreNotWrittenBack()
	{
		Bookmarks marks = bookmarks();
		marks.toggle(item(1));
		marks.visit(item(1));
		config.clear();
		assertTrue(marks.reload());
		assertTrue(marks.bookmarks().isEmpty() && marks.recent().isEmpty());
		marks.visit(item(2));
		assertFalse("A visit doesn't save the bookmarks", config.containsKey(Bookmarks.BOOKMARKS));
		assertEquals(marks.key(item(2)), config.get(Bookmarks.RECENT));
		marks.toggle(item(3));
		assertEquals(marks.key(item(3)), config.get(Bookmarks.BOOKMARKS));
	}
}
