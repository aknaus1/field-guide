package com.fieldguide;

import com.fieldguide.GuideData.Ref;
import com.fieldguide.GuideData.Scope;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.IconTextField;

/**
 * The side panel: back, forward and home, a search box, and the current page or search results. Each page in the
 * history keeps which sections were open, each list's page and filter, and how far down it was, for Back and
 * Forward. EDT only.
 */
final class FieldGuidePanel extends PluginPanel
{
	private static final int RESULTS = 100;

	private final ItemManager itemManager;
	private final Routing.Router router;
	private final Pages.Context context;
	private final IconTextField search = Ui.search("Search items and NPCs", 30, this::onSearch);
	private final JLabel back = new Ui.Flat(null, Ui.BACK, "Back", this::back);
	private final JLabel forward = new Ui.Flat(null, Ui.FORWARD, "Forward", this::forward);
	private final JLabel home = new Ui.Flat(null, Ui.HOME, "Home · Bookmarks, Money makers, Planning tools and Recent", this::home);
	private final JPanel top = new JPanel(new BorderLayout(4, 3));
	private final List<Section<?>> sections = new ArrayList<>();
	private JComboBox<String> jump;
	private final Body body = new Body();
	private final JScrollPane scroll = new JScrollPane(body);
	/** Pages and searches that led to a page, oldest first. */
	private final List<Visit> history = new ArrayList<>();
	/** The start page before the first page opened, at position -1. */
	private final Visit first = new Visit(null);
	/** The start page's sections the user closed, so they stay closed when it is built again. */
	private final Set<String> closedOnStart = new HashSet<>();
	private final Section.View bookmarkView = new Section.View();
	private int position = -1;
	/** The page at {@code position}, kept while search results cover it so its travel times aren't asked again. */
	private JComponent page;
	/** The visit on screen, including a search in progress before it is added to history. */
	private Visit showing;
	/** Set while navigating history changes the search box. */
	private boolean opening;
	private Section<Ref> results;
	private List<Ref> hits = List.of();
	private final List<Ui.Row> visibleHits = new ArrayList<>();
	private GuideData data;
	private Pages pages;

	FieldGuidePanel(ItemManager itemManager, Routing.Router router, Pages.Context context)
	{
		super(false);
		// Money makers starts closed: opening it is what asks for its prices.
		closedOnStart.add(Pages.MONEY_MAKERS);
		closedOnStart.add(Pages.PLANNERS);
		this.itemManager = itemManager;
		this.router = router;
		this.context = context;
		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		// The clear button empties the box, which shows the open page again (or the start page); keep typing there.
		search.addClearListener(search::requestFocusInWindow);
		// The search field keeps focus as the selection moves across pages.
		search.setToolTipText("Up and Down select a result, Enter opens it, Escape clears the search");
		search.addActionListener(e ->
		{
			if (hasSelection())
			{
				open(hits.get(showing.selected));
			}
		});
		search.addKeyListener(new KeyAdapter()
		{
			@Override
			public void keyPressed(KeyEvent e)
			{
				if (e.getKeyCode() == KeyEvent.VK_ESCAPE && !search.getText().isEmpty())
				{
					search.setText("");
					e.consume();
				}
				else if (hasSelection() && (e.getKeyCode() == KeyEvent.VK_DOWN || e.getKeyCode() == KeyEvent.VK_UP))
				{
					moveSelection(e.getKeyCode() == KeyEvent.VK_DOWN ? 1 : -1);
					e.consume();
				}
			}
		});
		JPanel buttons = new JPanel(new GridLayout(1, 3, 4, 0));
		buttons.setOpaque(false);
		buttons.add(back);
		buttons.add(forward);
		buttons.add(home);

		top.setOpaque(false);
		top.setBorder(new EmptyBorder(4, 3, 4, 3));
		top.add(buttons, BorderLayout.WEST);
		top.add(search, BorderLayout.CENTER);

		body.setLayout(new BorderLayout());
		body.setBackground(ColorScheme.DARK_GRAY_COLOR);
		body.setBorder(new EmptyBorder(0, 3, 3, 3));
		scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		// Always there, so opening and closing sections doesn't change the width and reflow every row.
		scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
		scroll.setBorder(null);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		add(top, BorderLayout.NORTH);
		add(scroll, BorderLayout.CENTER);
		updateButtons();
		show(message("Loading the Wiki data…"), null);
	}

	void setData(GuideData data)
	{
		this.data = data;
		pages = new Pages(data, itemManager, router, this::open, context);
		pages.onViewList(this::viewList);
		refresh();
	}

	void loadFailed()
	{
		show(message("The bundled Wiki data couldn't be read."), null);
	}

	boolean isLoaded()
	{
		return data != null;
	}

	/** Builds what's shown again, after the account's membership or a display setting changed. */
	void refresh()
	{
		if (pages == null)
		{
			return;
		}
		page = null;
		if (results != null)
		{
			router.forget();
			showResults(showing);
		}
		else if (search.getText().isEmpty() && position >= 0)
		{
			go(position);
		}
		else
		{
			onSearch();
		}
	}

	/** As {@link #refresh()}; given the skills whose levels changed, only if the open page checked one of them. */
	void refresh(Set<String> skills)
	{
		if (skills == null || pages != null && (atStart()
			? !closedOnStart.contains(Pages.PLANNERS) || !closedOnStart.contains(Pages.MONEY_MAKERS)
			: pages.checked(skills)))
		{
			refresh();
		}
	}

	/** Rebuilds Home or the search ribbons after a bookmark change, including a RuneLite profile switch. */
	void refreshStart()
	{
		if (results != null)
		{
			// The results can also cover a page whose header now needs a different ribbon.
			refresh();
		}
		else if (pages != null && atStart() && search.getText().isEmpty())
		{
			show(start(), visit(position));
		}
	}

	/** Shows a page, dropping any forward history, and puts it first among the recent ones. */
	void open(Ref ref)
	{
		Bookmarks marks = context.bookmarks();
		if (marks != null)
		{
			marks.visit(ref);
		}
		push(ref);
	}

	/** Adds a visit after the current one, dropping any forward history, and shows it. */
	private void push(Ref ref)
	{
		while (history.size() > position + 1)
		{
			history.remove(history.size() - 1);
		}
		// Keep one search per lookup, never one entry per keystroke.
		if (results != null && showing != visit(position))
		{
			history.add(showing);
		}
		history.add(new Visit(ref));
		go(history.size() - 1);
	}

	/** Back: with search results showing, the page under them; else the page before. */
	private void back()
	{
		if (!search.getText().isEmpty())
		{
			search.setText("");
		}
		else
		{
			go(position - 1);
		}
	}

	private void forward()
	{
		go(position + 1);
	}

	/** The start page, as a new visit Back returns from; already on it, Home only puts away search results. */
	private void home()
	{
		if (atStart())
		{
			search.setText("");
		}
		else if (pages != null)
		{
			push(null);
		}
	}

	/** Treat the shopping list as a Home visit so Back returns to the item that added the supplies. */
	private void viewList()
	{
		pages.showShoppingList();
		closedOnStart.remove(Pages.PLANNERS);
		push(null);
		for (Section<?> section : sections)
		{
			if (Pages.PLANNERS.equals(section.title()))
			{
				section.jump();
				break;
			}
		}
	}

	private Visit visit(int at)
	{
		return at < 0 ? first : history.get(at);
	}

	/** Whether the current visit is the start page. */
	private boolean atStart()
	{
		return visit(position).query == null && visit(position).ref == null;
	}

	/** Shows the page or search at {@code to} in the history (-1: the initial start page). */
	private void go(int to)
	{
		if (to < -1 || to >= history.size() || pages == null)
		{
			return;
		}
		Visit left = visit(position);
		if (to != position && left.group != null)
		{
			// Only how the page was left is kept, not the page itself, so a long history holds no old pages.
			left.group = left.group.again();
		}
		position = to;
		// Travel times still on their way are for the page being replaced; the new page asks again.
		router.forget();
		page = null;
		Visit visit = visit(to);
		opening = true;
		search.setText(visit.query == null ? "" : visit.query);
		opening = false;
		updateButtons();
		if (visit.query != null)
		{
			showResults(visit);
			return;
		}
		showPageOrStart();
	}

	private void showPageOrStart()
	{
		Visit visit = visit(position);
		results = null;
		visibleHits.clear();
		hits = List.of();
		if (page == null && visit.ref != null)
		{
			page = pages.page(visit.ref, visit.group);
			visit.group = pages.group();
		}
		show(page != null ? page : start(), visit);
	}

	/** Scrolls to {@code y} once the new content is laid out, no further than its end. */
	private void scrollTo(int y)
	{
		if (y <= 0)
		{
			return;
		}
		SwingUtilities.invokeLater(() ->
		{
			scroll.validate();
			int end = Math.max(0, body.getHeight() - scroll.getViewport().getHeight());
			scroll.getViewport().setViewPosition(new Point(0, Math.min(y, end)));
		});
	}

	private void updateButtons()
	{
		boolean searching = !search.getText().isEmpty();
		back.setEnabled(position >= 0 || searching);
		forward.setEnabled(position + 1 < history.size());
		home.setEnabled(!atStart() || searching);
	}

	private void onSearch()
	{
		if (data == null || opening)
		{
			return;
		}
		// A restored search sits directly after its underlying page. Editing it starts a new search over
		// that same page. Clearing it returns there and leaves the original search available via Forward.
		if (visit(position).query != null)
		{
			position--;
		}
		updateButtons();
		if (search.getText().trim().isEmpty())
		{
			showPageOrStart();
			return;
		}
		Visit query = new Visit(null);
		query.query = search.getText();
		if (results != null)
		{
			query.scope = showing.scope;
		}
		showResults(query);
	}

	private void showResults(Visit visit)
	{
		hits = data.search(visit.query, RESULTS + 1, visit.scope);
		boolean truncated = hits.size() > RESULTS;
		if (truncated)
		{
			hits = hits.subList(0, RESULTS);
		}
		visibleHits.clear();
		int size = context.rowsPerPage();
		JComboBox<String> scope = Ui.combo("Limit search results by type", "All results", "Items", "NPCs", "Drop sources");
		scope.setSelectedIndex(visit.scope.ordinal());
		scope.addActionListener(e ->
		{
			visit.scope = Scope.values()[scope.getSelectedIndex()];
			visit.selected = 0;
			scroll.getViewport().setViewPosition(new Point());
			showResults(visit);
		});
		results = new Section<>(truncated ? "First " + RESULTS + " results" : "Results", null,
			size, () -> hits, hit ->
			{
				int index = hits.indexOf(hit);
				if (index % size == 0)
				{
					visibleHits.clear();
					// Clicking Next or Prev starts at the first result on the new page.
					if (visit.selected / size != index / size)
					{
						visit.selected = index;
					}
				}
				Ui.Row row = result(hit, false);
				row.select(visit.selected == index);
				visibleHits.add(row);
				return row;
			}, "No matches for \"" + visit.query.trim() + "\"");
		results.controls(scope);
		fillResults(visit.selected);
		show(results, visit);
	}

	private void fillResults(int selected)
	{
		Section.View view = new Section.View();
		view.page = selected / context.rowsPerPage();
		results.keep(view).refill();
	}

	private boolean hasSelection()
	{
		return results != null && results.isOpen() && !hits.isEmpty();
	}

	private void moveSelection(int by)
	{
		int old = showing.selected;
		int next = Math.max(0, Math.min(old + by, hits.size() - 1));
		int size = context.rowsPerPage();
		showing.selected = next;
		if (old / size != next / size)
		{
			fillResults(next);
		}
		else
		{
			visibleHits.get(old % size).select(false);
		}
		Ui.Row row = visibleHits.get(next % size);
		row.select(true);
		SwingUtilities.invokeLater(() -> row.scrollRectToVisible(new Rectangle(row.getSize())));
	}

	private Ui.Row result(Ref hit, boolean recent)
	{
		JLabel name;
		String kind;
		JComponent icon;
		if (hit.npc)
		{
			GuideData.Npc npc = data.npcs[hit.index];
			name = Ui.star(Ui.label(npc.label(), Color.WHITE, false), Pages.starred(context, npc.members));
			GuideData.Version matched = hit.version;
			Integer combat = matched == null ? null : matched.combat;
			if (matched == null && npc.versions != null)
			{
				for (GuideData.Version version : npc.versions)
				{
					if (version.combat != null)
					{
						combat = version.combat;
						break;
					}
				}
			}
			kind = npc.isOther() ? "Drop source" : combat != null ? "NPC · combat " + combat : "NPC";
			if (matched != null)
			{
				kind += " · " + matched.name;
			}
			icon = npc.isOther() ? Ui.noIcon() : context.npcIcon(npc);
		}
		else
		{
			GuideData.Item item = data.items[hit.index];
			name = Ui.star(Ui.label(item.label(), Color.WHITE, false), Pages.starred(context, item.members));
			kind = item.stub == 1 ? "Item (no Wiki page)" : "Item";
			icon = item.iconId() < 0 ? Ui.noIcon() : Ui.itemIcon(itemManager, item.iconId());
		}
		JComponent action = rowAction(hit, recent);
		int width = Ui.INNER - 52 - (action == null ? 0 : action.getPreferredSize().width + 4);
		JPanel center = Ui.list(1);
		center.add(Ui.wrapName(name, width));
		center.add(Ui.wrapName(Ui.label(kind, Ui.DIM, true), width));
		return Ui.row(icon, center, action).click(() ->
		{
			if (results != null)
			{
				showing.selected = hits.indexOf(hit);
			}
			open(hit);
		});
	}

	/** The small button has its own click, so managing a list never opens the page or adds a recent lookup. */
	private JComponent rowAction(Ref hit, boolean recent)
	{
		Bookmarks marks = context.bookmarks();
		if (marks == null)
		{
			return null;
		}
		JPanel side = new JPanel(new GridBagLayout());
		side.setOpaque(false);
		if (recent)
		{
			side.add(new Ui.Flat("×", null, "Remove from Recent", () ->
			{
				marks.forget(hit);
				refreshStart();
			}));
		}
		else
		{
			boolean marked = marks.bookmarked(hit);
			side.add(new Ui.Flat(null, marked ? Ui.BOOKMARKED : Ui.BOOKMARK,
				marked ? "Remove bookmark" : "Bookmark this page", () ->
				{
					marks.toggle(hit);
					refreshStart();
				}));
		}
		return side;
	}

	/**
	 * The start page keeps the tools above the long Recent list and shortens the introduction after the first lookup.
	 */
	private JComponent start()
	{
		JPanel start = Ui.list(4);
		JPanel text = Ui.list(6);
		JLabel title = Ui.label("Field Guide", Color.WHITE, false);
		title.setFont(FontManager.getRunescapeBoldFont());
		text.add(title);
		Bookmarks marks = context.bookmarks();
		List<Ref> marked = marks == null ? List.of() : marks.bookmarks();
		List<Ref> recent = marks == null ? List.of() : marks.recent();
		if (marked.isEmpty() && recent.isEmpty())
		{
			text.add(Ui.wrapped("Search for an item or NPC above, or right-click one in the game and choose Lookup.",
				Ui.TEXT, Ui.WIDTH - 24));
		}
		if (marks != null && marked.isEmpty())
		{
			text.add(Ui.wrapped("Bookmark a page with the ribbon in its header to keep it here.", Ui.TEXT,
				Ui.WIDTH - 24));
		}
		text.add(Ui.wrapped("OSRS Wiki snapshot"
			+ (data.generated != null && data.generated.length() >= 10 ? ", as of " + data.generated.substring(0, 10) : "")
			+ ".", Ui.DIM, Ui.WIDTH - 24));
		start.add(Ui.card(text));
		if (!marked.isEmpty())
		{
			start.add(new Section<>("Bookmarks", null, context.rowsPerPage(), () -> marked, r -> result(r, false), "")
				.filter(this::label, false, "Filter bookmarks").remember(closedOnStart).keep(bookmarkView).refill());
		}
		start.add(pages.moneyMakers(closedOnStart));
		start.add(pages.planners(closedOnStart));
		if (!recent.isEmpty())
		{
			JLabel clear = Ui.link("Clear", Ui.TEXT, true, () ->
			{
				marks.clearRecent();
				show(start(), visit(position));
			});
			clear.setToolTipText("Forget these pages");
			start.add(new Section<>("Recent", null, Bookmarks.MAX_RECENT, () -> recent, r -> result(r, true), "")
				.extra(Ui.line(Ui.label("The last pages you opened", Ui.DIM, true), clear)).remember(closedOnStart).refill());
		}
		return start;
	}

	private String label(Ref ref)
	{
		return ref.npc ? data.npcs[ref.index].label() + (ref.version == null ? "" : " " + ref.version.name)
			: data.items[ref.index].label();
	}

	private static JComponent message(String text)
	{
		return Ui.card(Ui.wrapped(Ui.esc(text), Ui.DIM, Ui.WIDTH - 24));
	}

	/** Keep destinations available above long pages. Only direct sections belong here, in display order. */
	private void destinations(JComponent content, Visit visit)
	{
		if (jump != null)
		{
			top.remove(jump);
			jump = null;
		}
		sections.clear();
		for (Component child : content.getComponents())
		{
			if (child instanceof Section && child.isVisible())
			{
				sections.add((Section<?>) child);
			}
		}
		if (visit != null && visit.ref != null && sections.size() >= 3)
		{
			List<String> names = new ArrayList<>(List.of("Jump to section…", "Top of page"));
			sections.forEach(section -> names.add(section.title()));
			jump = Ui.combo("Open a section and scroll to it", names.toArray(new String[0]));
			jump.addActionListener(e ->
			{
				int index = jump.getSelectedIndex();
				if (index == 1)
				{
					scroll.getViewport().setViewPosition(new Point());
				}
				else if (index > 1)
				{
					sections.get(index - 2).jump();
				}
				if (index > 0)
				{
					jump.setSelectedIndex(0);
				}
			});
			top.add(jump, BorderLayout.SOUTH);
		}
		top.revalidate();
		top.repaint();
	}

	/**
	 * Shows {@code content}: the page of {@code visit} where the player left it, or anything else (search results, a
	 * message) from its top. The page it replaces keeps how far down it was.
	 */
	private void show(JComponent content, Visit visit)
	{
		if (showing != null)
		{
			showing.y = scroll.getViewport().getViewPosition().y;
		}
		showing = visit;
		destinations(content, visit);
		body.removeAll();
		body.add(content, BorderLayout.NORTH);
		body.revalidate();
		body.repaint();
		scroll.getViewport().setViewPosition(new Point(0, 0));
		if (visit != null)
		{
			scrollTo(visit.y);
		}
	}

	/** A page in the history and how the player left it. */
	private static final class Visit
	{
		/** The item or NPC; null for the start page. */
		private final Ref ref;
		/** For a search, its exact input and selected row across all pages. */
		private String query;
		private Scope scope = Scope.ALL;
		private int selected;
		/** How its sections were left (open, page, filter, drop-downs); null until it is first built. */
		private Section.Group group;
		/** How far down it was scrolled. */
		private int y;

		Visit(Ref ref)
		{
			this.ref = ref;
		}
	}

	/** The scrolled content: as wide as the viewport, as tall as it needs. */
	private static final class Body extends JPanel implements Scrollable
	{
		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
		{
			return visible.height;
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}
	}
}
