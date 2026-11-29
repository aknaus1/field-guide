package com.fieldguide;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.components.IconTextField;

/**
 * One section of a page, shared by every list: a raised card whose header (a chevron, title and row count) opens and
 * closes it, then optional controls (drop-downs, a filter box, a route line), one page of rows and a pager. An open
 * section has an orange strip down its left and an orange chevron.
 * The sections of a page form a {@link Group}: each opens and closes on its own, so any number can be open, and the
 * top one starts open. A section of a group with no rows is left out of the page, and one with a single row is always
 * open. Rows stay data until their page is shown: a closed section builds none, and its on-open hook (such as asking
 * for travel times) runs only when it is first open. A section that is always open may instead fold to a short view
 * of its rows ({@link #folds}). EDT only.
 */
final class Section<T> extends JPanel
{
	/** The page's sections, which keeps whether this one is open; null for a section that is always open. */
	private final Group group;
	private final JPanel header = new JPanel(new BorderLayout(6, 0));
	/** Whether the header opens and closes the section, settled by the rows at the first fill. */
	private boolean collapsible;
	private boolean filled;
	private final int pageSize;
	/** The rows after drop-downs and sorting; must not query anything, as it runs for closed sections too. */
	private final Supplier<List<T>> source;
	private final Function<T, JComponent> build;
	private final String empty;
	private final JLabel chevron = new JLabel();
	private final JLabel title;
	private final JLabel count = Ui.label("", Ui.DIM, true);
	private final JPanel body = new JPanel(new BorderLayout(0, 4));
	private final JPanel controls = Ui.list(4);
	private final JPanel rows = Ui.list(1);
	private final JPanel pager = new JPanel(new BorderLayout());
	private final JLabel prev = new Ui.Flat("Prev", Ui.BACK, "Previous page", () -> turn(-1));
	private final JLabel next = new Ui.Flat("Next", Ui.FORWARD, "Next page", () -> turn(1));
	private final JLabel at = Ui.label("", Ui.DIM, true);
	private Function<T, String> text;
	private String hint;
	private boolean alwaysFilter;
	private IconTextField filter;
	private Runnable onOpen;
	private boolean opened;
	private int page;
	/** The short view a folding section shows its rows as while folded; null for one that doesn't fold. */
	private Function<T, JComponent> brief;
	private boolean folded;

	Section(String titleText, Group group, int pageSize, Supplier<List<T>> source, Function<T, JComponent> build,
		String empty)
	{
		super(new BorderLayout());
		this.group = group;
		this.pageSize = pageSize;
		this.source = source;
		this.build = build;
		this.empty = empty;
		setBackground(Ui.CARD);
		setBorder(Ui.cardBorder(() -> collapsible && body.isVisible()));

		title = Ui.label(titleText, Color.WHITE, false);
		header.setBackground(Ui.CARD);
		header.setBorder(new EmptyBorder(5, Ui.PAD, 5, Ui.PAD));
		header.add(title, BorderLayout.CENTER);
		header.add(count, BorderLayout.EAST);
		if (group != null)
		{
			group.sections.add(this);
		}
		add(header, BorderLayout.NORTH);

		at.setHorizontalAlignment(JLabel.CENTER);
		next.setHorizontalTextPosition(JLabel.LEADING);
		pager.setOpaque(false);
		pager.add(prev, BorderLayout.WEST);
		pager.add(at, BorderLayout.CENTER);
		pager.add(next, BorderLayout.EAST);

		body.setOpaque(false);
		body.setBorder(new EmptyBorder(0, Ui.PAD, Ui.PAD, Ui.PAD));
		body.add(controls, BorderLayout.NORTH);
		body.add(rows, BorderLayout.CENTER);
		body.add(pager, BorderLayout.SOUTH);
		add(body, BorderLayout.CENTER);
	}

	/** Adds a filter box matching {@code text}, always or only when the rows don't fit on one page; {@code hint} shows in it. */
	Section<T> filter(Function<T, String> text, boolean always, String hint)
	{
		this.text = text;
		this.hint = hint;
		alwaysFilter = always;
		return this;
	}

	/** Drop-downs side by side above the rows; null ones are left out. */
	Section<T> controls(JComponent... components)
	{
		JPanel line = new JPanel(new GridLayout(1, 0, 4, 0));
		line.setOpaque(false);
		for (JComponent component : components)
		{
			if (component != null)
			{
				line.add(component);
			}
		}
		return line.getComponentCount() == 0 ? this : extra(line);
	}

	/** Another line above the rows, such as the route links; null is left out. */
	Section<T> extra(JComponent component)
	{
		if (component != null)
		{
			controls.add(component);
		}
		return this;
	}

	/** Runs once, the first time the section is open. */
	Section<T> onOpen(Runnable action)
	{
		onOpen = action;
		return this;
	}

	/** Whether this section of a page is always open (it has one row), after its first fill: the page puts it first. */
	boolean pinned()
	{
		return group != null && !collapsible;
	}

	/** Opens the section, unless it is open already, and scrolls it into view: for a link from elsewhere on the page. */
	void bringUp()
	{
		if (collapsible && !group.isOpen(this))
		{
			group.toggle(this);
		}
		else
		{
			reveal();
		}
	}

	/** Lets an always-open section fold to {@code brief}, a short view of each row, with its controls still shown. */
	Section<T> folds(Function<T, JComponent> brief)
	{
		this.brief = brief;
		return this;
	}

	/** For content that isn't a list of rows. */
	Section<T> noCount()
	{
		count.setVisible(false);
		return this;
	}

	Section<T> star(boolean members)
	{
		Ui.star(title, members);
		return this;
	}

	/** Shows the first page again, after the rows changed (a different drop-down choice). */
	void firstPage()
	{
		page = 0;
		refill();
	}

	/** Re-reads the rows (sorted again, travel times changed) and shows the current page. Returns the section. */
	Section<T> refill()
	{
		List<T> all = source.get();
		if (!filled)
		{
			filled = true;
			// Settled once, by the rows the default drop-down choices give: other choices can't empty a section.
			setVisible(group == null || !all.isEmpty());
			if (group != null && all.size() > 1)
			{
				collapsible = true;
				header.add(chevron, BorderLayout.WEST);
				header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				header.setToolTipText("Open or close this section");
				Ui.hover(header, Ui.CARD, this::toggle);
				group.claim(this);
			}
			else if (brief != null)
			{
				header.add(chevron, BorderLayout.WEST);
				header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
				header.setToolTipText("Show more or less");
				Ui.hover(header, Ui.CARD, () ->
				{
					folded = !folded;
					refill();
				});
			}
		}
		boolean open = !collapsible || group.isOpen(this);
		boolean full = open && !(brief != null && folded);
		chevron.setIcon(full ? Ui.OPEN : Ui.CLOSED);
		title.setFont(full ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeFont());
		if (open && !opened)
		{
			opened = true;
			if (onOpen != null)
			{
				onOpen.run();
			}
		}
		if (open && filter == null && text != null && all.size() > 1 && (alwaysFilter || all.size() > pageSize))
		{
			addFilter();
		}
		String query = filter == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
		List<T> shown = query.isEmpty() ? all : all.stream()
			.filter(row -> text.apply(row).toLowerCase(Locale.ROOT).contains(query)).collect(Collectors.toList());
		count.setText(query.isEmpty() ? Ui.num(all.size()) : Ui.num(shown.size()) + " of " + Ui.num(all.size()));
		body.setVisible(open);
		if (open)
		{
			int pages = Math.max(1, (shown.size() + pageSize - 1) / pageSize);
			page = Math.max(0, Math.min(page, pages - 1));
			rows.removeAll();
			for (int i = page * pageSize; i < Math.min(shown.size(), (page + 1) * pageSize); i++)
			{
				rows.add((full ? build : brief).apply(shown.get(i)));
			}
			if (shown.isEmpty())
			{
				rows.add(Ui.empty(query.isEmpty() ? empty : "Nothing here matches \"" + query + "\""));
			}
			controls.setVisible(controls.getComponentCount() > 0);
			pager.setVisible(pages > 1);
			at.setText("page " + (page + 1) + " of " + pages);
			prev.setEnabled(page > 0);
			next.setEnabled(page < pages - 1);
		}
		revalidate();
		repaint();
		return this;
	}

	private void addFilter()
	{
		filter = Ui.search(hint, 24, this::firstPage);
		filter.setToolTipText("Filter these rows");
		controls.add(filter);
	}

	private void turn(int by)
	{
		page += by;
		refill();
	}

	private void toggle()
	{
		group.toggle(this);
	}

	/** Scrolls a section that was just opened to the top of the view, or as much of it as fits. */
	private void reveal()
	{
		SwingUtilities.invokeLater(() ->
		{
			JViewport view = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
			if (view == null)
			{
				return;
			}
			// Opening this section just grew it; lay out first so the bounds are current.
			view.validate();
			scrollRectToVisible(new Rectangle(0, 0, getWidth(), Math.min(getHeight(), view.getHeight())));
		});
	}

	/** The sections of one page and which of them are open; each opens and closes without touching the others. */
	static final class Group
	{
		private final List<Section<?>> sections = new ArrayList<>();
		/** The positions on the page of the open sections. */
		private final Set<Integer> open;
		/** Whether the top section that opens and closes is still to be opened, at its first fill. */
		private boolean top;

		/** A page whose top section that opens and closes starts open. */
		Group()
		{
			open = new HashSet<>();
			top = true;
		}

		/** For the same page built again (a setting changed): the same sections start open. */
		Group again()
		{
			Group again = new Group();
			again.open.addAll(open);
			again.top = top;
			return again;
		}

		/** Sections that open and close call this at their first fill, in page order; the first one starts open. */
		private void claim(Section<?> section)
		{
			if (top)
			{
				top = false;
				open.add(sections.indexOf(section));
			}
		}

		private boolean isOpen(Section<?> section)
		{
			return open.contains(sections.indexOf(section));
		}

		private void toggle(Section<?> section)
		{
			int at = sections.indexOf(section);
			boolean opening = open.add(at);
			if (!opening)
			{
				open.remove(at);
			}
			section.refill();
			if (opening)
			{
				section.reveal();
			}
		}
	}
}
