package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.GuideData.Ref;
import com.fieldguide.GuideData.Scope;
import com.google.gson.Gson;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.components.IconTextField;
import net.runelite.client.util.AsyncBufferedImage;
import org.junit.BeforeClass;
import org.junit.Test;

/** Exercises the search field, page buttons and bookmark list together at a short page size. */
public class FieldGuidePanelTest
{
	private static GuideData data;
	private FieldGuidePanel panel;
	private JTextField search;
	private Bookmarks marks;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	private void setup()
	{
		ItemManager items = mock(ItemManager.class);
		when(items.getImage(anyInt())).thenReturn(new AsyncBufferedImage(mock(ClientThread.class),
			36, 32, BufferedImage.TYPE_INT_ARGB));
		marks = new Bookmarks(data, key -> null, () -> true, (key, value) -> { });
		Pages.Context context = mock(Pages.Context.class, CALLS_REAL_METHODS);
		when(context.rowsPerPage()).thenReturn(2);
		when(context.bookmarks()).thenReturn(marks);
		when(context.access()).thenReturn(Access.NONE);
		panel = new FieldGuidePanel(items, mock(Routing.Router.class), context);
		panel.setData(data);
		search = find(panel, JTextField.class).get(0);
	}

	@Test
	public void searchFindsPageTitlesAndVersionsOnce()
	{
		assertEquals(data.itemForId(24027), data.search("elven_top (White vest)", 1).get(0).index);
		assertEquals(data.itemForId(139), data.search("Prayer potion 3 dose", 1).get(0).index);
		assertEquals(data.itemForId(11525), data.search("wimpy feather", 1).get(0).index);
		assertEquals(data.itemForId(314), data.search("feather", 1).get(0).index);
		List<Ref> hits = data.search("vorkath post-quest", 10);
		assertTrue(hits.get(0).npc);
		assertEquals("Vorkath", data.npcs[hits.get(0).index].page);
		assertEquals("Post-quest", data.npcs[hits.get(0).index].matchingVersion("vorkath post-quest").name);
		assertEquals(1, data.search("ring of the gods", 100).stream()
			.filter(r -> !r.npc && r.index == data.itemForId(13202)).count());
	}

	@Test
	public void searchNavigationRestoresSelectionAndHistory() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			List<Ref> hits = data.search("hammer", 100);
			search.setText("hammer");
			click(button("Next page"));
			search.postActionEvent();
			assertRecent(hits.get(2));
			click(button("Back"));
			assertEquals("hammer", search.getText());
			assertTrue(onPage(2));
			key(KeyEvent.VK_DOWN);
			key(KeyEvent.VK_DOWN);
			assertTrue(onPage(3));
			key(KeyEvent.VK_UP);
			assertTrue(onPage(2));
			panel.refresh();
			search.postActionEvent();
			assertRecent(hits.get(3));
			click(button("Back"));
			click(button("Back"));
			assertEquals("", search.getText());
			assertFalse(button("Back").isEnabled());
			click(button("Forward"));
			assertTrue(onPage(2));
			search.postActionEvent();
			assertRecent(hits.get(3));
			click(button("Back"));
			search.setText("vorkath");
			search.postActionEvent();
			assertRecent(data.search("vorkath", 1).get(0));
			click(button("Back"));
			key(KeyEvent.VK_ESCAPE);
			assertEquals("", search.getText());
			assertFalse(button("Back").isEnabled());
		});
	}

	@Test
	public void typeFilterRunsBeforeTheResultLimitAndSurvivesBack() throws Exception
	{
		for (Scope scope : List.of(Scope.ITEMS, Scope.NPCS, Scope.DROP_SOURCES))
		{
			List<Ref> hits = data.search("a", 100, scope);
			assertEquals(100, hits.size());
			for (Ref hit : hits)
			{
				assertEquals(scope != Scope.ITEMS, hit.npc);
				if (hit.npc)
				{
					assertEquals(scope == Scope.DROP_SOURCES, data.npcs[hit.index].isOther());
				}
			}
		}
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			search.setText("a");
			click(button("Next page"));
			find(panel, JComboBox.class).get(0).setSelectedItem("NPCs");
			assertTrue(onPage(1));
			search.postActionEvent();
			assertRecent(data.search("a", 1, Scope.NPCS).get(0));
			click(button("Back"));
			assertEquals("NPCs", find(panel, JComboBox.class).get(0).getSelectedItem());
			find(panel, JComboBox.class).get(0).setSelectedItem("Drop sources");
			search.postActionEvent();
			assertRecent(data.search("a", 1, Scope.DROP_SOURCES).get(0));
		});
	}

	@Test
	public void jumpOpensASectionWithoutClosingOthersAndViewListKeepsBack() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			panel.open(new Ref(false, data.itemForId(2347)));
			JComboBox<?> jump = find(panel, JComboBox.class).get(0);
			assertEquals("Jump to section…", jump.getSelectedItem());
			assertFalse(section("Used in").isOpen());
			jump.setSelectedItem("Used in");
			assertTrue(section("Used in").isOpen());
			assertTrue(section("Shops").isOpen());
			assertEquals(0, jump.getSelectedIndex());
			jump.setSelectedItem("Used in");
			assertTrue(section("Used in").isOpen());
			click(label("Add to shopping list"));
			click(label("View list"));
			assertTrue(section(Pages.PLANNERS).isOpen());
			assertTrue(find(panel, JComboBox.class).stream().anyMatch(c -> "Shopping list".equals(c.getSelectedItem())));
			assertTrue(find(section(Pages.PLANNERS), JLabel.class).stream().anyMatch(l -> "Hammer".equals(l.getText())));
			click(button("Back"));
			assertTrue(section("Used in").isOpen());
			click(button("Forward"));
			assertTrue(section(Pages.PLANNERS).isOpen());
		});
	}

	private Section<?> section(String name)
	{
		return find(panel, Section.class).stream().filter(s -> name.equals(s.title())).findFirst()
			.orElseThrow(AssertionError::new);
	}

	private JLabel label(String name)
	{
		return find(panel, JLabel.class).stream().filter(l -> name.equals(l.getText())).findFirst()
			.orElseThrow(AssertionError::new);
	}

	@Test
	public void exactVariantWinsOverAnEarlierPartialMatch() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			search.setText("Muttadile_(Large)");
			click(button("Bookmark this page"));
			assertEquals("Large", marks.bookmarks().get(0).version.name);
			search.postActionEvent();
			assertEquals(Integer.valueOf(250), marks.recent().get(0).version.hitpoints);
			assertEquals("Large (Challenge Mode)", data.search("Muttadile Large Chal", 1).get(0).version.name);
		});
	}

	@Test
	public void listActionsDoNotOpenTheRow() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			search.setText("vorkath post-quest");
			click(button("Bookmark this page"));
			assertEquals("vorkath post-quest", search.getText());
			assertEquals("Post-quest", marks.bookmarks().get(0).version.name);
			assertTrue(marks.recent().isEmpty());
			key(KeyEvent.VK_ESCAPE);
			assertTrue(find(section("Bookmarks"), JLabel.class).stream().anyMatch(l ->
				l.getText() != null && l.getText().contains("Post-quest")));
			click(button("Remove bookmark"));
			assertTrue(marks.bookmarks().isEmpty());
			assertTrue(marks.recent().isEmpty());
			panel.open(new Ref(false, data.itemForId(2347)));
			click(button("Back"));
			click(button("Remove from Recent"));
			assertTrue(marks.recent().isEmpty());
			assertFalse(button("Back").isEnabled());
		});
	}

	@Test
	public void longBookmarkFitsBesideTheRibbonAndRemovalKeepsTheFilter() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			for (int id : new int[]{2347, 4151, 13202})
			{
				marks.toggle(new Ref(false, data.itemForId(id)));
			}
			panel.refreshStart();
			Section<?> pins = section("Bookmarks");
			find(pins, IconTextField.class).get(0).setText("Nightmare Zone");
			Ui.Row row = find(pins, Ui.Row.class).get(0);
			assertTrue(row.getPreferredSize().width <= Ui.INNER);
			click(button("Remove bookmark"));
			assertEquals("Nightmare Zone", find(section("Bookmarks"), IconTextField.class).get(0).getText());
			assertTrue(find(section("Bookmarks"), Ui.Row.class).isEmpty());
		});
	}

	@Test
	public void bookmarkPageAndFilterSurviveAVisit() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup();
			for (int id : new int[]{4151, 20405, 4178, 2349})
			{
				marks.toggle(new Ref(false, data.itemForId(id)));
			}
			panel.refreshStart();
			find(panel, IconTextField.class).get(1).setText("whip");
			click(button("Next page"));
			click(find(panel, Ui.Row.class).get(0));
			click(button("Back"));
			assertEquals("whip", find(panel, IconTextField.class).get(1).getText());
			assertTrue(onPage(2));
		});
	}

	private void assertRecent(Ref expected)
	{
		Ref opened = marks.recent().get(0);
		assertEquals(expected.npc, opened.npc);
		assertEquals(expected.index, opened.index);
	}

	private boolean onPage(int page)
	{
		return find(panel, JLabel.class).stream().anyMatch(l -> l.getText() != null
			&& l.getText().startsWith("Page " + page + " of "));
	}

	private void key(int key)
	{
		KeyEvent event = new KeyEvent(search, KeyEvent.KEY_PRESSED, 0, 0, key, KeyEvent.CHAR_UNDEFINED);
		for (KeyListener listener : search.getKeyListeners())
		{
			listener.keyPressed(event);
		}
		assertTrue(event.isConsumed());
	}

	private Ui.Flat button(String tip)
	{
		return find(panel, Ui.Flat.class).stream().filter(b -> tip.equals(b.getToolTipText()))
			.findFirst().orElseThrow(AssertionError::new);
	}

	static void click(Component component)
	{
		component.dispatchEvent(new MouseEvent(component, MouseEvent.MOUSE_CLICKED, 0, 0, 4, 4, 1, false,
			MouseEvent.BUTTON1));
	}

	static <T extends Component> List<T> find(Container parent, Class<T> type)
	{
		List<T> matches = new ArrayList<>();
		for (Component child : parent.getComponents())
		{
			if (type.isInstance(child))
			{
				matches.add(type.cast(child));
			}
			else if (child instanceof Container)
			{
				matches.addAll(find((Container) child, type));
			}
		}
		return matches;
	}
}
