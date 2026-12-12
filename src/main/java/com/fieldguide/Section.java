package com.fieldguide;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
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
 * top one with more than one row starts open. A section of a group with no rows is left out of the page, and one with
 * a single row starts open too. A section of no group (search results, the start page's lists) starts open. Rows stay
 * data until their page is shown: a closed section builds none, and its on-open hook (such as asking for travel
 * times) runs only when it is first open. A list of several pages never gets shorter as its pages turn, so its pager
 * stays put and a short last page leaves space under its rows. A section may also have a short view of its rows
 * ({@link #brief}), shown under the header whether it is open or closed. EDT only.
 */
final class Section<T> extends JPanel
{
	/** The space between rows. */
	private static final int ROW_GAP = 1;
	/** The page's sections, which keeps whether this one is open; null for a section on its own. */
	private final Group group;
	/** Whether a section of no group is open. */
	private boolean alone = true;
	/** The titles of the sections of no group that were closed, kept across rebuilds; null to start open each time. */
	private Set<String> closed;
	private final String name;
	private final JPanel header = new JPanel(new BorderLayout(6, 0));
	/** The short view of the rows under the header, shown open or closed; empty for a section without one. */
	private final JPanel summary = Ui.list(4);
	private Function<T, JComponent> brief;
	/** Whether this section of a page had a single row at its first fill. */
	private boolean single;
	private boolean filled;
	private final int pageSize;
	/** The rows after drop-downs and sorting; must not query anything, as it runs for closed sections too. */
	private final Supplier<List<T>> source;
	private final Function<T, JComponent> build;
	private String empty;
	/** Where a list built again for the same view was left, or null. */
	private View view;
	private final JLabel chevron = new JLabel();
	private final JLabel title;
	private final JLabel count = Ui.label("", Ui.DIM, true);
	private final JPanel body = new JPanel(new BorderLayout(0, 4));
	private final JPanel controls = Ui.list(4);
	private final JPanel rows = Ui.list(ROW_GAP);
	/**
	 * Holds the rows at their own height and, for a list of several pages, at least {@link #tallest}: the list never
	 * gets shorter as its pages turn, so the pager stays put and a short last page leaves space under its rows. Only
	 * the shown page is built, so a page taller than any shown before (or a row that grows, such as a price line
	 * arriving) raises the height once.
	 */
	private final JPanel frame = new JPanel(new BorderLayout())
	{
		@Override
		public Dimension getPreferredSize()
		{
			Dimension size = super.getPreferredSize();
			if (paged)
			{
				tallest = Math.max(tallest, size.height);
				size.height = tallest;
			}
			return size;
		}
	};
	/** Whether the rows fill more than one page, so {@link #frame} holds them at {@link #tallest}. */
	private boolean paged;
	/** The tallest page of rows shown since the rows last changed; 0 when they haven't been shown. */
	private int tallest;
	private final JPanel pager = new JPanel(new BorderLayout());
	private final JLabel prev = new Ui.Flat("Prev", Ui.BACK, "Previous page", () -> turn(-1));
	private final JLabel next = new Ui.Flat("Next", Ui.FORWARD, "Next page", () -> turn(1));
	private final JLabel at = Ui.link("", Ui.TEXT, true, this::choosePage);
	private JTextField pageNumber;
	private int pageCount;
	private Function<T, String> text;
	private String hint;
	private boolean alwaysFilter;
	private IconTextField filter;
	/** Set while the filter box gets its kept text, which is already the text the current fill applies. */
	private boolean restoring;
	/** Whether the rows are still on their way, so the header shows no count yet. */
	private boolean pending;
	/** How many drop-downs the section has, which numbers each one's kept choice. */
	private int combos;
	private Runnable onOpen;
	private Consumer<List<T>> onMatches;
	private boolean folded;
	private boolean opened;
	private int page;

	Section(String titleText, Group group, int pageSize, Supplier<List<T>> source, Function<T, JComponent> build,
		String empty)
	{
		super(new BorderLayout());
		this.group = group;
		this.pageSize = pageSize;
		this.source = source;
		this.build = build;
		this.empty = empty;
		name = titleText;
		setBackground(Ui.CARD);
		setBorder(Ui.cardBorder(() -> filled && body.isVisible()));

		title = Ui.label(titleText, Color.WHITE, false);
		header.setBackground(Ui.CARD);
		header.setBorder(new EmptyBorder(5, Ui.PAD, 5, Ui.PAD));
		header.add(title, BorderLayout.CENTER);
		header.add(count, BorderLayout.EAST);
		header.add(chevron, BorderLayout.WEST);
		header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		header.setToolTipText("Open or close this section");
		Ui.hover(header, Ui.CARD, this::toggle);
		if (group != null)
		{
			group.sections.add(this);
			// The same page built again (Back, a setting changed) opens this list at its last page and filter.
			keep(group.view(group.sections.size() - 1));
		}
		summary.setBorder(new EmptyBorder(0, Ui.PAD, Ui.PAD, Ui.PAD));
		JPanel top = new JPanel(new BorderLayout());
		top.setOpaque(false);
		top.add(header, BorderLayout.NORTH);
		top.add(summary, BorderLayout.CENTER);
		add(top, BorderLayout.NORTH);

		at.setHorizontalAlignment(JLabel.CENTER);
		at.setToolTipText("Click to enter a page number");
		next.setHorizontalTextPosition(JLabel.LEADING);
		pager.setOpaque(false);
		pager.add(prev, BorderLayout.WEST);
		pager.add(at, BorderLayout.CENTER);
		pager.add(next, BorderLayout.EAST);

		body.setOpaque(false);
		body.setBorder(new EmptyBorder(0, Ui.PAD, Ui.PAD, Ui.PAD));
		body.add(controls, BorderLayout.NORTH);
		frame.setOpaque(false);
		frame.add(rows, BorderLayout.NORTH);
		body.add(frame, BorderLayout.CENTER);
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

	/** Changes what the filter box says while empty, such as after a drop-down changed what the rows are. */
	Section<T> hint(String hint)
	{
		this.hint = hint;
		if (filter != null)
		{
			Ui.hint(filter, hint);
		}
		return this;
	}

	/**
	 * Drop-downs side by side above the rows; null ones are left out. Each drop-down starts at the choice the kept
	 * view has for it (the same page built again), so add them before listening to them.
	 */
	Section<T> controls(JComponent... components)
	{
		// A single control can hide when the mode changes. BorderLayout then gives it zero height.
		JPanel line = new JPanel(components.length == 1 ? new BorderLayout() : new GridLayout(1, 0, 4, 0));
		line.setOpaque(false);
		for (JComponent component : components)
		{
			if (component instanceof JComboBox)
			{
				keepChoice((JComboBox<?>) component);
			}
			if (component != null)
			{
				line.add(component);
			}
		}
		return line.getComponentCount() == 0 ? this : extra(line);
	}

	/** Starts a drop-down at its kept choice, and keeps each new one. */
	private void keepChoice(JComboBox<?> combo)
	{
		int at = combos++;
		Integer kept = view == null ? null : view.choices.get(at);
		if (kept != null && kept < combo.getItemCount())
		{
			combo.setSelectedIndex(kept);
		}
		combo.addActionListener(e ->
		{
			if (view != null)
			{
				view.choices.put(at, combo.getSelectedIndex());
			}
		});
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

	/** Update actions that apply to every matching row, including other pages. */
	Section<T> onMatches(Consumer<List<T>> action)
	{
		onMatches = action;
		return this;
	}

	/** Secondary lists such as shop buyers should not displace the item's main sources. */
	Section<T> folded()
	{
		folded = true;
		return this;
	}

	/** Whether this section of a page has a single row, after its first fill: the page puts it first. */
	boolean single()
	{
		return single;
	}

	/**
	 * For a section of no group that is built again (the start page's lists): it starts closed if one with its title
	 * was closed, and records its own opening and closing in {@code closed}.
	 */
	Section<T> remember(Set<String> closed)
	{
		this.closed = closed;
		alone = !closed.contains(name);
		return this;
	}

	/** What the section says when it has no rows, from now on. */
	Section<T> empty(String text)
	{
		empty = text;
		return this;
	}

	/** For a list built again (Back to the start page): it opens at the page and filter {@code view} last had. */
	Section<T> keep(View view)
	{
		this.view = view;
		page = view.page;
		return this;
	}

	/** Adds a short view of each row, such as a monster's level tiles, shown under the header open or closed. */
	Section<T> brief(Function<T, JComponent> brief)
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

	/**
	 * For rows that come later (prices still loading): the header shows no count until {@link #loaded}, as a 0 would
	 * read as an empty list. Takes effect at the next fill.
	 */
	Section<T> pending()
	{
		pending = true;
		return this;
	}

	/** The rows came, so the header counts them again from the next fill, even if there are none. */
	Section<T> loaded()
	{
		pending = false;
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
		// Different rows (another drop-down choice, filter text) start again from their own height.
		tallest = 0;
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
			if (group != null && !all.isEmpty())
			{
				single = !folded && all.size() == 1;
				if (!folded)
				{
					group.claim(this, single);
				}
			}
		}
		boolean open = isOpen();
		chevron.setIcon(open ? Ui.OPEN : Ui.CLOSED);
		title.setFont(open ? FontManager.getRunescapeBoldFont() : FontManager.getRunescapeFont());
		if (open && !opened)
		{
			opened = true;
			if (onOpen != null)
			{
				onOpen.run();
			}
		}
		// Removing a bookmark can shrink the list to one page while a filter is still in use.
		if (open && filter == null && text != null && !all.isEmpty()
			&& (all.size() > 1 && (alwaysFilter || all.size() > pageSize) || view != null && !view.filter.isEmpty()))
		{
			addFilter();
		}
		if (view != null && filter != null)
		{
			view.filter = filter.getText();
		}
		String query = filter == null ? "" : filter.getText().trim().toLowerCase(Locale.ROOT);
		List<T> shown = query.isEmpty() ? all : all.stream()
			.filter(row -> text.apply(row).toLowerCase(Locale.ROOT).contains(query)).collect(Collectors.toList());
		if (open && onMatches != null)
		{
			onMatches.accept(shown);
		}
		count.setText(pending ? ""
			: query.isEmpty() ? Ui.num(all.size()) : Ui.num(shown.size()) + " of " + Ui.num(all.size()));
		summary.removeAll();
		if (brief != null)
		{
			all.forEach(row -> summary.add(brief.apply(row)));
		}
		summary.setVisible(summary.getComponentCount() > 0);
		body.setVisible(open);
		if (open)
		{
			int pages = Math.max(1, (shown.size() + pageSize - 1) / pageSize);
			if (pages != pageCount)
			{
				finishChoosing();
				pageCount = pages;
			}
			// No rows yet (still loading) keeps the page: the rows may come back.
			page = shown.isEmpty() ? page : Math.max(0, Math.min(page, pages - 1));
			if (view != null)
			{
				view.page = page;
			}
			fillRows(shown, pages);
			if (shown.isEmpty())
			{
				// With no rows at all (still loading), the filter isn't what left it empty.
				rows.add(Ui.empty(all.isEmpty() || query.isEmpty() ? empty : "Nothing here matches \"" + query + "\""));
			}
			controls.setVisible(controls.getComponentCount() > 0);
			pager.setVisible(pages > 1);
			at.setText("Page " + Math.min(page + 1, pages) + " of " + pages);
			prev.setEnabled(page > 0);
			next.setEnabled(page < pages - 1);
		}
		else
		{
			finishChoosing();
		}
		revalidate();
		repaint();
		return this;
	}

	/**
	 * Builds the current page's rows only: building a row can ask for prices, pictures and travel times. A list of
	 * several pages keeps the height of the tallest page shown ({@link #frame}); opened at a short last page (a page
	 * left there and opened again), it reserves a full page of rows like those shown.
	 */
	private void fillRows(List<T> shown, int pages)
	{
		rows.removeAll();
		int from = page * pageSize;
		int to = Math.min(shown.size(), from + pageSize);
		// No rows yet (still loading) keeps a later page, past the end.
		for (int i = from; i < to; i++)
		{
			rows.add(build.apply(shown.get(i)));
		}
		paged = pages > 1;
		if (!paged)
		{
			tallest = 0;
		}
		else if (tallest == 0 && to - from < pageSize && to > from)
		{
			int count = to - from;
			int each = (rows.getPreferredSize().height - ROW_GAP * (count - 1)) / count;
			tallest = each * pageSize + ROW_GAP * (pageSize - 1);
		}
	}

	private void addFilter()
	{
		filter = Ui.search(hint, 24, this::typed);
		filter.setToolTipText("Filter these rows");
		if (view != null && !view.filter.isEmpty())
		{
			// The fill that added the box applies the kept text at the kept page, so this doesn't fill again.
			restoring = true;
			try
			{
				filter.setText(view.filter);
			}
			finally
			{
				restoring = false;
			}
		}
		controls.add(filter);
	}

	/** The filter text changed: the first page of what matches it. */
	private void typed()
	{
		if (!restoring)
		{
			firstPage();
		}
	}

	private void turn(int by)
	{
		finishChoosing();
		page += by;
		refill();
		reveal(false);
	}

	/** Swap the page count for a number field only while the player is choosing a page. */
	private void choosePage()
	{
		if (pageNumber != null || pageCount < 2)
		{
			return;
		}
		JTextField field = new JTextField(Integer.toString(page + 1));
		pageNumber = field;
		field.setFont(at.getFont());
		field.setHorizontalAlignment(JTextField.CENTER);
		field.setBackground(Ui.ROW);
		field.setForeground(Color.WHITE);
		field.setCaretColor(Color.WHITE);
		field.setToolTipText("Enter a page from 1 to " + pageCount + " or press Escape to cancel");
		field.addActionListener(e ->
		{
			int target;
			try
			{
				target = Integer.parseInt(field.getText().trim());
			}
			catch (NumberFormatException ex)
			{
				target = 0;
			}
			if (target > 0 && target <= pageCount)
			{
				turn(target - 1 - page);
			}
			else
			{
				field.setText("1 to " + pageCount);
				field.selectAll();
			}
		});
		field.addKeyListener(new KeyAdapter()
		{
			@Override
			public void keyPressed(KeyEvent e)
			{
				if (e.getKeyCode() == KeyEvent.VK_ESCAPE)
				{
					e.consume();
					finishChoosing();
				}
			}
		});
		field.addFocusListener(new FocusAdapter()
		{
			@Override
			public void focusLost(FocusEvent e)
			{
				if (pageNumber == field)
				{
					finishChoosing();
				}
			}
		});
		pager.remove(at);
		pager.add(field, BorderLayout.CENTER);
		pager.revalidate();
		pager.repaint();
		field.requestFocusInWindow();
		field.selectAll();
	}

	private void finishChoosing()
	{
		if (pageNumber != null)
		{
			pager.remove(pageNumber);
			pageNumber = null;
			at.setForeground(Ui.TEXT);
			pager.add(at, BorderLayout.CENTER);
			pager.revalidate();
			pager.repaint();
		}
	}

	boolean isOpen()
	{
		return group == null ? alone : group.isOpen(this);
	}

	String title()
	{
		return name;
	}

	/** A jump opens a closed section and returns to the start of one that is already open. */
	void jump()
	{
		if (isOpen())
		{
			reveal(true);
		}
		else
		{
			toggle();
		}
	}

	/** A collapsed calculator shouldn't reserve a whole expanded batch's worth of empty space. */
	static void resizeRows(JComponent child)
	{
		Section<?> section = (Section<?>) SwingUtilities.getAncestorOfClass(Section.class, child);
		if (section != null)
		{
			section.tallest = 0;
			section.revalidate();
		}
	}

	private void toggle()
	{
		if (group != null)
		{
			group.toggle(this);
			return;
		}
		alone = !alone;
		if (closed != null && !closed.remove(name))
		{
			closed.add(name);
		}
		refill();
		if (alone)
		{
			reveal(true);
		}
	}

	/**
	 * Scrolls the section into view from its top, or as much of it as fits: always for one just opened, and for a page
	 * turned only if its header is above the view, so the new page is seen from its first row.
	 */
	private void reveal(boolean always)
	{
		SwingUtilities.invokeLater(() ->
		{
			JViewport view = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
			if (view == null)
			{
				return;
			}
			// Opening this section or turning its page just resized it; lay out first so the bounds are current.
			view.validate();
			if (always || SwingUtilities.convertPoint(this, 0, 0, view).y < 0)
			{
				scrollRectToVisible(new Rectangle(0, 0, getWidth(), Math.min(getHeight(), view.getHeight())));
			}
		});
	}

	/** A list's page, filter text and drop-down choices, kept across the builds of one view. */
	static final class View
	{
		int page;
		String filter = "";
		/** Each drop-down's chosen index, by its order among the section's drop-downs. */
		private final Map<Integer, Integer> choices = new HashMap<>();

		View()
		{
		}

		/** A copy, so a build being replaced can't change what the next build starts from. */
		private View(View from)
		{
			page = from.page;
			filter = from.filter;
			choices.putAll(from.choices);
		}
	}

	/** Small controls in a row. Keep their values in history without retaining any Swing components. */
	static final class Input
	{
		boolean expanded;
		String text;
		int choice;
		GuideData.Ref selected;

		Input copy()
		{
			Input copy = new Input();
			copy.expanded = expanded;
			copy.text = text;
			copy.choice = choice;
			copy.selected = selected;
			return copy;
		}
	}

	/** The sections of one page and which of them are open; each opens and closes without touching the others. */
	static final class Group
	{
		private final List<Section<?>> sections = new ArrayList<>();
		/** The positions on the page of the open sections. */
		private final Set<Integer> open = new HashSet<>();
		/** The positions on the page of the sections that have had their first fill, so are open or closed by choice. */
		private final Set<Integer> settled = new HashSet<>();
		/** Each section's page and filter text, by its position on the page. */
		private final Map<Integer, View> views = new HashMap<>();
		private final Map<List<Object>, Input> inputs = new HashMap<>();
		/** Whether the top section with more than one row is still to be opened, at its first fill. */
		private boolean top = true;

		/**
		 * For the same page built again (Back to it, a setting changed): the same sections start open, the rest
		 * closed, and each list at the page and filter it was left at.
		 */
		Group again()
		{
			Group again = new Group();
			again.open.addAll(open);
			again.settled.addAll(settled);
			views.forEach((at, view) -> again.views.put(at, new View(view)));
			inputs.forEach((key, value) -> again.inputs.put(key, value.copy()));
			again.top = top;
			return again;
		}

		/** Sorting and filtering can move a row. Use the snapshot record as its identity. */
		Input input(String tool, Object row)
		{
			return inputs.computeIfAbsent(List.of(tool, row), k -> new Input());
		}

		private View view(int at)
		{
			return views.computeIfAbsent(at, k -> new View());
		}

		/**
		 * Sections with rows call this at their first fill, in page order: one with a single row starts open, and so
		 * does the first with more. A section already settled (the same page built again) keeps its state.
		 */
		private void claim(Section<?> section, boolean single)
		{
			int at = sections.indexOf(section);
			if (!settled.add(at))
			{
				return;
			}
			if (single || top)
			{
				open.add(at);
				top = top && single;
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
				section.reveal(true);
			}
		}
	}
}
