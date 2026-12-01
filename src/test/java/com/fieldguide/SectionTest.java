package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.Test;

/** Every section's header opens and closes it, and which start open: on a page, and on its own. */
public class SectionTest
{
	@Test
	public void sectionOfNoGroupStartsOpenAndItsHeaderClosesIt() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			// Search results and the start page's Bookmarks and Recent belong to no page.
			Section<String> results = section("Results", null, List.of("Bronze bar"), "Nothing").refill();
			assertTrue(results.isVisible());
			assertTrue(isOpen(results));
			assertEquals(3, header(results).getComponentCount());
			assertTrue(texts(results).contains("Bronze bar"));
			click(header(results));
			assertFalse(isOpen(results));
			click(header(results));
			assertTrue(isOpen(results));
			assertTrue(texts(results).contains("Bronze bar"));
		});
	}

	@Test
	public void startPageSectionsStayClosedWhenBuiltAgain() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Set<String> closed = new HashSet<>();
			Section<String> bookmarks = section("Bookmarks", null, List.of("A", "B"), "").remember(closed).refill();
			Section<String> recent = section("Recent", null, List.of("C"), "").remember(closed).refill();
			assertTrue(isOpen(bookmarks) && isOpen(recent));
			click(header(bookmarks));
			assertEquals(Set.of("Bookmarks"), closed);
			// Built again (the account's membership became known), Bookmarks stays closed and Recent open.
			Section<String> bookmarks2 = section("Bookmarks", null, List.of("A", "B"), "").remember(closed).refill();
			Section<String> recent2 = section("Recent", null, List.of("C"), "").remember(closed).refill();
			assertFalse(isOpen(bookmarks2));
			assertTrue(isOpen(recent2));
			click(header(bookmarks2));
			assertTrue(closed.isEmpty());
			assertTrue(isOpen(section("Bookmarks", null, List.of("A"), "").remember(closed).refill()));
		});
	}

	@Test
	public void shortViewShowsUnderTheHeaderOpenOrClosed() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>(List.of("Vorkath"));
			Section<String> stats = new Section<String>("Combat stats", new Section.Group(), 1, () -> rows,
				row -> new JLabel(row + " details"), "").brief(row -> new JLabel(row + " tiles")).refill();
			JPanel summary = (JPanel) ((JPanel) stats.getComponent(0)).getComponent(1);
			assertTrue(isOpen(stats) && summary.isVisible());
			assertEquals(List.of("Vorkath tiles"), labels(summary));
			assertTrue(texts(stats).contains("Vorkath details"));
			assertFalse(texts(stats).contains("Vorkath tiles"));
			click(header(stats));
			assertFalse(isOpen(stats));
			assertTrue(summary.isVisible());
			// The rows changing (another version picked) changes it while closed.
			rows.set(0, "Vorkath (post-quest)");
			stats.refill();
			assertEquals(List.of("Vorkath (post-quest) tiles"), labels(summary));

			// Without one, there is nothing between the header and the rows.
			Section<String> plain = section("Shops", null, List.of("A"), "").refill();
			assertFalse(((JPanel) plain.getComponent(0)).getComponent(1).isVisible());
		});
	}

	@Test
	public void emptySectionOfNoGroupStillShowsItsMessage() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Section<String> results = section("Results", null, List.of(), "No items or NPCs match \"zz\"").refill();
			assertTrue(results.isVisible());
			assertTrue(isOpen(results));
			assertTrue(texts(results).toString(), String.join("\n", texts(results)).contains("No items or NPCs match"));
			click(header(results));
			assertFalse(isOpen(results));
		});
	}

	@Test
	public void singleRowSectionsStartOpenWithoutTakingTheTopSectionsPlace() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Section.Group group = new Section.Group();
			Section<String> uses = section("Uses", group, List.of("Tool"), "").refill();
			Section<String> empty = section("Dropped by", group, List.of(), "").refill();
			Section<String> shops = section("Shops", group, List.of("A", "B"), "").refill();
			Section<String> usedIn = section("Used in", group, List.of("C", "D"), "").refill();
			Section<String> madeBy = section("Made by", group, List.of("E"), "").refill();
			assertFalse(empty.isVisible());
			assertTrue(uses.single() && madeBy.single());
			assertFalse(shops.single() || empty.single());
			assertTrue(isOpen(uses) && isOpen(madeBy) && isOpen(shops));
			assertFalse(isOpen(usedIn));

			// Every header opens and closes its section, a single-row one too.
			for (Section<String> section : List.of(uses, shops, usedIn, madeBy))
			{
				boolean was = isOpen(section);
				click(header(section));
				assertEquals(!was, isOpen(section));
			}

			// The same page built again keeps those choices.
			Section.Group again = group.again();
			Section<String> uses2 = section("Uses", again, List.of("Tool"), "").refill();
			section("Dropped by", again, List.of(), "").refill();
			Section<String> shops2 = section("Shops", again, List.of("A", "B"), "").refill();
			Section<String> usedIn2 = section("Used in", again, List.of("C", "D"), "").refill();
			Section<String> madeBy2 = section("Made by", again, List.of("E"), "").refill();
			assertFalse(isOpen(uses2) || isOpen(shops2) || isOpen(madeBy2));
			assertTrue(isOpen(usedIn2));
		});
	}

	@Test
	public void pageWhoseOnlySectionsHaveOneRowOpensTheFirstLongerOneLaterOnTheList() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Section.Group group = new Section.Group();
			Section<String> first = section("Versions", group, List.of("Table"), "").refill();
			Section<String> list = section("Drops", group, List.of("A", "B", "C"), "").refill();
			Section<String> next = section("Shops", group, List.of("A", "B"), "").refill();
			assertTrue(isOpen(first) && isOpen(list));
			assertFalse(isOpen(next));
		});
	}

	@Test
	public void aKeptViewComesBackAtItsPageAndFilter() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>();
			for (int i = 1; i <= 12; i++)
			{
				rows.add("r" + i);
			}
			List<String> loading = new ArrayList<>();
			Section.View view = new Section.View();
			view.page = 2;
			// Still loading, it keeps the page; once the rows come, it shows that page.
			Section<String> list = new Section<>("Money makers", null, 5, () -> loading, JLabel::new, "Loading")
				.filter(r -> r, true, "Filter").keep(view).refill();
			assertTrue(texts(list).stream().anyMatch(t -> t.contains("Loading")));
			loading.addAll(rows);
			list.empty("None").refill();
			assertTrue(texts(list).containsAll(List.of("r11", "r12", "page 3 of 3")));
			assertEquals(2, view.page);
			// Built again with a filter typed earlier, it filters the same way.
			view.filter = "r1";
			view.page = 0;
			Section<String> again = new Section<>("Money makers", null, 5, () -> rows, JLabel::new, "None")
				.filter(r -> r, true, "Filter").keep(view).refill();
			assertTrue(labels(again).containsAll(List.of("4 of 12", "r1", "r10", "r11", "r12")));
		});
	}

	private static Section<String> section(String title, Section.Group group, List<String> rows, String empty)
	{
		return new Section<>(title, group, 5, () -> rows, JLabel::new, empty);
	}

	private static JPanel header(Section<?> section)
	{
		return (JPanel) ((JPanel) section.getComponent(0)).getComponent(0);
	}

	private static boolean isOpen(Section<?> section)
	{
		return section.getComponent(1).isVisible();
	}

	private static void click(Component target)
	{
		target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
	}

	/** The text of every label in the section's body while it is open. */
	private static List<String> texts(Section<?> section)
	{
		return labels((Container) section.getComponent(1));
	}

	private static List<String> labels(Container parent)
	{
		List<String> texts = new ArrayList<>();
		collect(parent, texts);
		return texts;
	}

	private static void collect(Container parent, List<String> texts)
	{
		for (Component child : parent.getComponents())
		{
			if (child instanceof JLabel && child.isVisible())
			{
				texts.add(((JLabel) child).getText());
			}
			if (child instanceof Container)
			{
				collect((Container) child, texts);
			}
		}
	}
}
