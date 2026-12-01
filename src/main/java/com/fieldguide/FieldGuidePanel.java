package com.fieldguide;

import com.fieldguide.GuideData.Ref;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
	private final JLabel home = new Ui.Flat(null, Ui.HOME, "Start page: bookmarks, recent and Money makers", this::home);
	private final Body body = new Body();
	private final JScrollPane scroll = new JScrollPane(body);
	/** The pages visited, oldest first; the start page (opened with Home) has a null ref. */
	private final List<Visit> history = new ArrayList<>();
	/** The start page before the first page opened, at position -1. */
	private final Visit first = new Visit(null);
	/** The start page's sections the user closed, so they stay closed when it is built again. */
	private final Set<String> closedOnStart = new HashSet<>();
	private int position = -1;
	/** The page at {@code position}, kept while search results cover it so its travel times aren't asked again. */
	private JComponent page;
	/** The visit whose page is showing (not covered by search results), which keeps how far down it was. */
	private Visit showing;
	/** Set while opening a page empties the search box, so that doesn't count as a search. */
	private boolean opening;
	/** The search results shown, so Enter can open the first. */
	private List<Ref> hits = List.of();
	private GuideData data;
	private Pages pages;

	FieldGuidePanel(ItemManager itemManager, Routing.Router router, Pages.Context context)
	{
		super(false);
		// Money makers starts closed: opening it is what asks for its prices.
		closedOnStart.add(Pages.MONEY_MAKERS);
		this.itemManager = itemManager;
		this.router = router;
		this.context = context;
		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		// The clear button empties the box, which shows the open page again (or the start page); keep typing there.
		search.addClearListener(search::requestFocusInWindow);
		// Enter opens the first result; Escape empties the box, which shows the page under the results again.
		search.addActionListener(e ->
		{
			if (!search.getText().trim().isEmpty() && !hits.isEmpty())
			{
				open(hits.get(0));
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
				}
			}
		});
		JPanel buttons = new JPanel(new GridLayout(1, 3, 4, 0));
		buttons.setOpaque(false);
		buttons.add(back);
		buttons.add(forward);
		buttons.add(home);

		JPanel top = new JPanel(new BorderLayout(4, 0));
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
		// The same page built again, after a level or setting changed: stay where the player was reading. A page
		// keeps its own place; search results are built again from their top, so they go back to it here.
		int y = scroll.getViewport().getViewPosition().y;
		if (search.getText().isEmpty() && position >= 0)
		{
			go(position);
		}
		else
		{
			onSearch();
		}
		if (showing == null)
		{
			scrollTo(y);
		}
	}

	/** As {@link #refresh()}; given the skills whose levels changed, only if the open page checked one of them. */
	void refresh(Set<String> skills)
	{
		if (skills == null || pages != null && !atStart() && pages.checked(skills))
		{
			refresh();
		}
	}

	/** Builds the start page again if it is showing, after the bookmarks changed elsewhere. */
	void refreshStart()
	{
		if (pages != null && atStart() && search.getText().isEmpty())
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

	private Visit visit(int at)
	{
		return at < 0 ? first : history.get(at);
	}

	/** Whether the current visit is the start page. */
	private boolean atStart()
	{
		return visit(position).ref == null;
	}

	/** Shows the page at {@code to} in the history (-1: the start page, back from the first), emptying the search box. */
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
		Visit visit = visit(to);
		page = visit.ref == null ? null : pages.page(visit.ref, visit.group);
		if (page != null)
		{
			visit.group = pages.group();
		}
		opening = true;
		search.setText("");
		opening = false;
		updateButtons();
		showPageOrStart();
	}

	private void showPageOrStart()
	{
		show(page != null ? page : start(), visit(position));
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
		updateButtons();
		String query = search.getText().trim();
		if (query.isEmpty())
		{
			if (page == null && position >= 0)
			{
				go(position);
			}
			else
			{
				showPageOrStart();
			}
			return;
		}
		hits = data.search(query, RESULTS);
		show(new Section<>(hits.size() == RESULTS ? "First " + RESULTS + " results" : "Results", null,
			context.rowsPerPage(), () -> hits, this::result, "No items or NPCs match \"" + query + "\"").refill(), null);
	}

	private JComponent result(Ref hit)
	{
		JLabel name;
		String kind;
		JComponent icon;
		if (hit.npc)
		{
			GuideData.Npc npc = data.npcs[hit.index];
			name = Ui.star(Ui.label(npc.label(), Color.WHITE, false), Pages.starred(context, npc.members));
			Integer combat = null;
			for (GuideData.Version version : npc.versions == null ? new GuideData.Version[0] : npc.versions)
			{
				combat = combat == null ? version.combat : combat;
			}
			kind = npc.isOther() ? "Drop source" : combat != null ? "NPC · combat " + combat : "NPC";
			icon = npc.isOther() ? Ui.noIcon() : context.npcIcon(npc);
		}
		else
		{
			GuideData.Item item = data.items[hit.index];
			name = Ui.star(Ui.label(item.label(), Color.WHITE, false), Pages.starred(context, item.members));
			kind = item.stub == 1 ? "Item (no Wiki page)" : "Item";
			icon = item.iconId() < 0 ? Ui.noIcon() : Ui.itemIcon(itemManager, item.iconId());
		}
		JPanel center = Ui.list(1);
		center.add(name);
		center.add(Ui.label(kind, Ui.DIM, true));
		return Ui.row(icon, center, null).click(() -> open(hit));
	}

	/**
	 * The start page: what the panel does and how old its data is, the bookmarked and recent pages, then Money
	 * makers.
	 */
	private JComponent start()
	{
		JPanel start = Ui.list(4);
		JPanel text = Ui.list(6);
		JLabel title = Ui.label("Field Guide", Color.WHITE, false);
		title.setFont(FontManager.getRunescapeBoldFont());
		text.add(title);
		text.add(Ui.wrapped("Search for an item or NPC above, or right-click one in the game and choose Lookup.",
			Ui.TEXT, Ui.WIDTH - 24));
		Bookmarks marks = context.bookmarks();
		List<Ref> marked = marks == null ? List.of() : marks.bookmarks();
		if (marks != null && marked.isEmpty())
		{
			text.add(Ui.wrapped("Bookmark a page with the ribbon in its header to keep it here.", Ui.TEXT,
				Ui.WIDTH - 24));
		}
		text.add(Ui.wrapped("Shops, recipes, drops, stats and locations from the OSRS Wiki"
			+ (data.generated != null && data.generated.length() >= 10 ? ", as of " + data.generated.substring(0, 10) : "")
			+ ".", Ui.DIM, Ui.WIDTH - 24));
		start.add(Ui.card(text));
		List<Ref> recent = marks == null ? List.of() : marks.recent();
		if (!marked.isEmpty())
		{
			start.add(new Section<>("Bookmarks", null, context.rowsPerPage(), () -> marked, this::result, "")
				.filter(this::label, false, "Filter bookmarks").remember(closedOnStart).refill());
		}
		if (!recent.isEmpty())
		{
			JLabel clear = Ui.link("Clear", Ui.TEXT, true, () ->
			{
				marks.clearRecent();
				show(start(), visit(position));
			});
			clear.setToolTipText("Forget these pages");
			start.add(new Section<>("Recent", null, Bookmarks.MAX_RECENT, () -> recent, this::result, "")
				.extra(Ui.line(Ui.label("The last pages you opened", Ui.DIM, true), clear)).remember(closedOnStart).refill());
		}
		start.add(pages.moneyMakers(closedOnStart));
		return start;
	}

	private String label(Ref ref)
	{
		return ref.npc ? data.npcs[ref.index].label() : data.items[ref.index].label();
	}

	private static JComponent message(String text)
	{
		return Ui.card(Ui.wrapped(Ui.esc(text), Ui.DIM, Ui.WIDTH - 24));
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
