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
import javax.swing.JTextField;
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
			assertTrue(texts(list).containsAll(List.of("r11", "r12", "Page 3 of 3")));
			assertEquals(2, view.page);
			// Built again with a filter typed earlier, it filters the same way.
			view.filter = "r1";
			view.page = 0;
			Section<String> again = new Section<>("Money makers", null, 5, () -> rows, JLabel::new, "None")
				.filter(r -> r, true, "Filter").keep(view).refill();
			assertTrue(labels(again).containsAll(List.of("4 of 12", "r1", "r10", "r11", "r12")));
		});
	}

	@Test
	public void directPageJumpValidatesInputAndKeepsTheChosenPage() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Section.View view = new Section.View();
			Section<String> list = new Section<>("Results", null, 1, () -> List.of("A", "B", "C", "D"),
				JLabel::new, "").keep(view).refill();
			click(FieldGuidePanelTest.find(list, JLabel.class).stream()
				.filter(label -> "Page 1 of 4".equals(label.getText())).findFirst().orElseThrow());
			JTextField number = FieldGuidePanelTest.find(list, JTextField.class).get(0);
			for (String invalid : List.of("x", "0", "5", "99999999999999"))
			{
				number.setText(invalid);
				number.postActionEvent();
				assertEquals(0, view.page);
				assertTrue(labels(list).contains("A"));
			}
			number.setText("4");
			number.postActionEvent();
			assertTrue(FieldGuidePanelTest.find(list, JTextField.class).isEmpty());
			assertEquals(3, view.page);
			assertTrue(labels(list).containsAll(List.of("D", "Page 4 of 4")));
			click(pagerButton(list, "Prev"));
			assertTrue(labels(list).containsAll(List.of("C", "Page 3 of 4")));
		});
	}

	@Test
	public void turningPagesNeverMakesTheListShorter() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			// 12 rows over 3 pages; r7, on the middle page, has a second line, and the last page has 2 rows.
			List<String> rows = new ArrayList<>();
			for (int i = 1; i <= 12; i++)
			{
				rows.add("r" + i);
			}
			List<JPanel> built = new ArrayList<>();
			Section<String> list = new Section<>("Drops", null, 5, () -> rows, r ->
			{
				JPanel row = row(r);
				built.add(row);
				return row;
			}, "").refill();
			// Only the shown page is built: building a row can ask for prices, pictures and travel times.
			assertEquals(5, built.size());
			int first = list.getPreferredSize().height;
			click(pagerButton(list, "Next"));
			assertTrue(labels(list).contains("Page 2 of 3"));
			int tallest = list.getPreferredSize().height;
			assertTrue("r7's second line makes page 2 taller", tallest > first);
			click(pagerButton(list, "Next"));
			assertTrue(labels(list).contains("Page 3 of 3"));
			assertEquals(tallest, list.getPreferredSize().height);
			click(pagerButton(list, "Prev"));
			click(pagerButton(list, "Prev"));
			assertEquals(tallest, list.getPreferredSize().height);

			// A row that grows once it is shown (price lines arriving) raises the height, which then stays: page 1
			// with two more lines is taller than page 2 with one.
			JPanel shown = built.get(built.size() - 1);
			shown.add(new JLabel("Cost 100 gp"));
			shown.add(new JLabel("Profit +10 gp"));
			shown.invalidate();
			int grown = list.getPreferredSize().height;
			assertTrue(grown > tallest);
			click(pagerButton(list, "Next"));
			assertEquals(grown, list.getPreferredSize().height);

			// Other rows (a filter or drop-down change) start again from their own height.
			list.firstPage();
			assertEquals(first, list.getPreferredSize().height);

			// Opened at its short last page (left there, the page built again), it reserves a full page of rows.
			Section.View view = new Section.View();
			view.page = 2;
			Section<String> again = new Section<>("Drops", null, 5, () -> rows, SectionTest::row, "").keep(view)
				.refill();
			assertTrue(labels(again).contains("Page 3 of 3"));
			assertEquals(first, again.getPreferredSize().height);

			// Rows that fit on one page have no pager and take only their own height.
			Section<String> one = new Section<>("Drops", null, 5, () -> rows.subList(0, 2), SectionTest::row, "")
				.refill();
			assertTrue(one.getPreferredSize().height < first);
		});
	}

	@Test
	public void rowsStillToComeShowNoCountUntilTheyAreLoaded() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>();
			// Money makers starts closed while its prices load: a 0 there would read as an empty list.
			Section<String> list = section("Money makers", null, rows, "Loading").pending().refill();
			assertEquals("", count(list));
			click(header(list));
			assertFalse(isOpen(list));
			assertEquals("", count(list));
			rows.addAll(List.of("A", "B", "C"));
			list.loaded().refill();
			assertEquals("3", count(list));
			// Loading again (another mode picked) hides it again; loaded with nothing, it says 0.
			rows.clear();
			list.pending().refill();
			assertEquals("", count(list));
			list.loaded().refill();
			assertEquals("0", count(list));
		});
	}

	@Test
	public void aFilteredListWithNoRowsAtAllShowsItsEmptyText() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>(List.of("r1", "r2", "r3"));
			Section.View view = new Section.View();
			view.filter = "zz";
			Section<String> list = new Section<>("Money makers", null, 5, () -> rows, JLabel::new, "None")
				.filter(r -> r, true, "Filter").keep(view).refill();
			assertTrue(texts(list).stream().anyMatch(t -> t.contains("Nothing here matches")));
			// Another mode picked: its rows are loading, which the kept filter didn't cause.
			rows.clear();
			list.empty("Loading prices").refill();
			assertTrue(texts(list).stream().anyMatch(t -> t.contains("Loading prices")));
			assertFalse(texts(list).stream().anyMatch(t -> t.contains("matches")));
		});
	}

	@Test
	public void aKeptFilterBuildsItsPageOnce() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>();
			for (int i = 1; i <= 12; i++)
			{
				rows.add("r" + i);
			}
			Section.View view = new Section.View();
			view.filter = "r";
			view.page = 1;
			int[] built = {0};
			Section<String> list = new Section<String>("Money makers", null, 5, () -> rows, row ->
			{
				built[0]++;
				return new JLabel(row);
			}, "None").filter(r -> r, true, "Filter").keep(view).refill();
			// One fill builds only the shown page's rows.
			assertEquals(5, built[0]);
			assertTrue(texts(list).containsAll(List.of("r6", "r10", "Page 2 of 3")));
			assertEquals(1, view.page);
			assertEquals("r", view.filter);
		});
	}

	@Test
	public void thePageBuiltAgainKeepsEachListsPageAndFilter() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			List<String> rows = new ArrayList<>();
			for (int i = 0; i < 12; i++)
			{
				rows.add("Row " + i);
			}
			Section.Group group = new Section.Group();
			javax.swing.JComboBox<String> sort = new javax.swing.JComboBox<>(new String[]{"By price", "By name"});
			Section<String> list = section("Used in", group, rows, "").filter(s -> s, true, "Filter").controls(sort)
				.refill();
			Section<String> other = section("Made by", group, rows, "").refill();
			assertTrue(isOpen(list) && !isOpen(other));
			// Next, to the second of three pages, sorted by name.
			click(pagerButton(list, "Next"));
			assertTrue(texts(list).contains("Page 2 of 3"));
			sort.setSelectedIndex(1);

			Section.Group kept = group.again();
			// A late fill of the build being replaced doesn't change what the next build starts from.
			click(pagerButton(list, "Next"));
			javax.swing.JComboBox<String> sortAgain = new javax.swing.JComboBox<>(new String[]{"By price", "By name"});
			Section<String> again = section("Used in", kept, rows, "").filter(s -> s, true, "Filter").controls(sortAgain)
				.refill();
			assertTrue(texts(again).toString(), texts(again).contains("Page 2 of 3"));
			assertTrue(texts(again).contains("Row 5"));
			assertEquals(1, sortAgain.getSelectedIndex());

			// A fresh visit starts over at the first page.
			Section<String> fresh = section("Used in", new Section.Group(), rows, "").refill();
			assertTrue(texts(fresh).contains("Page 1 of 3"));
		});
	}

	@Test
	public void theFilterHintFollowsWhatTheRowsAre() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Section<String> list = section("Money makers", null, List.of("A", "B"), "").filter(s -> s, true, "Filter items or shops")
				.refill();
			javax.swing.JTextField box = find(list, javax.swing.JTextField.class);
			assertEquals("Filter items or shops", box.getClientProperty("JTextField.placeholderText"));
			list.hint("Filter items");
			assertEquals("Filter items", box.getClientProperty("JTextField.placeholderText"));
		});
	}

	private static <T> T find(Container parent, Class<T> type)
	{
		for (Component child : parent.getComponents())
		{
			if (type.isInstance(child))
			{
				return type.cast(child);
			}
			T found = child instanceof Container ? find((Container) child, type) : null;
			if (found != null)
			{
				return found;
			}
		}
		return null;
	}

	private static Ui.Flat pagerButton(Section<?> section, String text)
	{
		List<Ui.Flat> buttons = new ArrayList<>();
		flats(section, buttons);
		return buttons.stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
	}

	private static void flats(Container parent, List<Ui.Flat> out)
	{
		for (Component child : parent.getComponents())
		{
			if (child instanceof Ui.Flat)
			{
				out.add((Ui.Flat) child);
			}
			if (child instanceof Container)
			{
				flats((Container) child, out);
			}
		}
	}

	/** A row of one line, or two for r7. */
	private static JPanel row(String text)
	{
		JPanel row = Ui.list(2);
		row.add(new JLabel(text));
		if ("r7".equals(text))
		{
			row.add(new JLabel("needs 70 Smithing"));
		}
		return row;
	}

	private static String count(Section<?> section)
	{
		return ((JLabel) header(section).getComponent(1)).getText();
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
