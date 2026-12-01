package com.fieldguide;

import com.fieldguide.GuideData.Ref;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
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
import javax.swing.border.EmptyBorder;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.IconTextField;

/** The side panel: back and forward, a search box, and the current page or search results. EDT only. */
final class FieldGuidePanel extends PluginPanel
{
	private static final int RESULTS = 100;

	private final ItemManager itemManager;
	private final Routing.Router router;
	private final Pages.Context context;
	private final IconTextField search = Ui.search("Search items and NPCs", 30, this::onSearch);
	private final JLabel back = new Ui.Flat(null, Ui.BACK, "Back", () -> go(position() - 1));
	private final JLabel forward = new Ui.Flat(null, Ui.FORWARD, "Forward", () -> go(position() + 1));
	private final Body body = new Body();
	private final JScrollPane scroll = new JScrollPane(body);
	private final List<Ref> history = new ArrayList<>();
	/** The start page's sections the user closed, so they stay closed when it is built again. */
	private final Set<String> closedOnStart = new HashSet<>();
	private int position = -1;
	/** The page at {@code position}, kept while search results cover it so its travel times aren't asked again. */
	private JComponent page;
	/** Set while opening a page empties the search box, so that doesn't count as a search. */
	private boolean opening;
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
		JPanel buttons = new JPanel(new GridLayout(1, 2, 4, 0));
		buttons.setOpaque(false);
		buttons.add(back);
		buttons.add(forward);

		JPanel top = new JPanel(new BorderLayout(4, 0));
		top.setOpaque(false);
		top.setBorder(new EmptyBorder(4, 3, 4, 3));
		top.add(buttons, BorderLayout.WEST);
		top.add(search, BorderLayout.CENTER);

		body.setLayout(new BorderLayout());
		body.setBackground(ColorScheme.DARK_GRAY_COLOR);
		body.setBorder(new EmptyBorder(0, 3, 3, 3));
		scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(null);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		add(top, BorderLayout.NORTH);
		add(scroll, BorderLayout.CENTER);
		updateButtons();
		show(message("Loading the Wiki data…"));
	}

	void setData(GuideData data)
	{
		this.data = data;
		pages = new Pages(data, itemManager, router, this::open, context);
		refresh();
	}

	void loadFailed()
	{
		show(message("The bundled Wiki data couldn't be read."));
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
		if (search.getText().isEmpty() && position >= 0)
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
		if (skills == null || pages != null && position >= 0 && pages.checked(skills))
		{
			refresh();
		}
	}

	/** Builds the start page again if it is showing, after the bookmarks changed elsewhere. */
	void refreshStart()
	{
		if (pages != null && position < 0 && search.getText().isEmpty())
		{
			show(start());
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
		while (history.size() > position + 1)
		{
			history.remove(history.size() - 1);
		}
		history.add(ref);
		go(history.size() - 1);
	}

	private int position()
	{
		return position;
	}

	/** Shows the page at {@code to} in the history (-1: the start page, back from the first), emptying the search box. */
	private void go(int to)
	{
		if (to < -1 || to >= history.size() || pages == null)
		{
			return;
		}
		position = to;
		updateButtons();
		// Travel times still on their way are for the page being replaced; the new page asks again.
		router.forget();
		page = to < 0 ? null : pages.page(history.get(position));
		opening = true;
		search.setText("");
		opening = false;
		show(page != null ? page : start());
	}

	private void updateButtons()
	{
		back.setEnabled(position >= 0);
		forward.setEnabled(position + 1 < history.size());
	}

	private void onSearch()
	{
		if (data == null || opening)
		{
			return;
		}
		String query = search.getText().trim();
		if (query.isEmpty())
		{
			if (page == null && position >= 0)
			{
				go(position);
			}
			else
			{
				show(page != null ? page : start());
			}
			return;
		}
		List<Ref> hits = data.search(query, RESULTS);
		show(new Section<>(hits.size() == RESULTS ? "First " + RESULTS + " results" : "Results", null,
			context.rowsPerPage(), () -> hits, this::result, "No items or NPCs match \"" + query + "\"").refill());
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
		text.add(Ui.wrapped("Shops, recipes, drops, stats and locations from the OSRS Wiki"
			+ (data.generated != null && data.generated.length() >= 10 ? ", as of " + data.generated.substring(0, 10) : "")
			+ ".", Ui.DIM, Ui.WIDTH - 24));
		start.add(Ui.card(text));
		Bookmarks marks = context.bookmarks();
		List<Ref> marked = marks == null ? List.of() : marks.bookmarks();
		List<Ref> recent = marks == null ? List.of() : marks.recent();
		if (!marked.isEmpty())
		{
			start.add(new Section<>("Bookmarks", null, context.rowsPerPage(), () -> marked, this::result, "")
				.filter(this::label, false, "Filter bookmarks").remember(closedOnStart).refill());
		}
		if (!recent.isEmpty())
		{
			JLabel clear = Ui.link("Clear", Ui.DIM, true, () ->
			{
				marks.clearRecent();
				show(start());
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

	private void show(JComponent content)
	{
		body.removeAll();
		body.add(content, BorderLayout.NORTH);
		body.revalidate();
		body.repaint();
		scroll.getViewport().setViewPosition(new Point(0, 0));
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
