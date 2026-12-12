package com.fieldguide;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.Box;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.DynamicGridLayout;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.ui.components.IconTextField;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.QuantityFormatter;

/**
 * Swing building blocks and text formatting shared by the panel, its sections and pages. The look follows the Best Gear
 * Setup plugin: sections are raised cards, inputs dark wells with an outline, buttons raised grey chips. Swing calls
 * belong on the EDT.
 */
final class Ui
{
	/** The width a page gets: the side panel, less the client's 7px scroll bar and the 3px padding each side. */
	static final int WIDTH = PluginPanel.PANEL_WIDTH + PluginPanel.SCROLLBAR_WIDTH - 7 - 6;
	/** A card's padding inside its outline. */
	static final int PAD = 3;
	/** Tooltips longer than this many characters wrap at {@link #TIP_WIDTH} pixels. */
	private static final int TIP_CHARS = 48;
	private static final int TIP_WIDTH = 220;
	/** The width of a row inside a card: the page, less the card's outline (2px at the left, for its strip) and padding. */
	static final int INNER = WIDTH - 3 - 2 * PAD;
	static final Color ACCENT = ColorScheme.BRAND_ORANGE;
	static final Color MUTED = new Color(0x7A7A7A);
	static final Color TEXT = ColorScheme.TEXT_COLOR;
	static final Color DIM = ColorScheme.LIGHT_GRAY_COLOR;
	/** Rows and inputs: a dark well. */
	static final Color ROW = ColorScheme.DARKER_GRAY_COLOR;
	static final Color HOVER = ColorScheme.DARKER_GRAY_HOVER_COLOR;
	static final Color CARD = new Color(0x323232);
	static final Color CARD_OUTLINE = new Color(0x424242);
	static final Color OUTLINE = new Color(0x3E3E3E);
	/** A loss or a penalty, the soft red that matches {@link Margin#PROFIT}'s green. */
	static final Color LOSS = new Color(0xD99080);
	static final Icon STAR = new ImageIcon(drawStar());
	/** The members star after the text of a label whose icon is taken. */
	private static final Border TRAILING_STAR = new AbstractBorder()
	{
		@Override
		public Insets getBorderInsets(Component c, Insets insets)
		{
			insets.set(0, 0, 0, STAR.getIconWidth() + 4);
			return insets;
		}

		@Override
		public void paintBorder(Component c, Graphics g, int x, int y, int width, int height)
		{
			STAR.paintIcon(c, g, x + width - STAR.getIconWidth(), y + (height - STAR.getIconHeight()) / 2);
		}
	};
	static final Icon OPEN = chevron(1, ACCENT);
	static final Icon CLOSED = chevron(0, DIM);
	static final Icon BACK = chevron(2, ACCENT);
	static final Icon FORWARD = chevron(0, ACCENT);
	static final Icon HOME = house(ACCENT);
	static final Icon ROUTE = routeIcon(DIM);
	static final Icon ROUTE_LIT = routeIcon(ACCENT);
	static final Icon BOOKMARK = ribbon(false);
	static final Icon BOOKMARKED = ribbon(true);
	/** Marks a component that handles its own clicks, so a clickable row around it leaves them alone. */
	private static final String OWN_CLICK = "fieldguide.click";
	static final BufferedImage NPC_ICON = drawNpcIcon();

	private Ui()
	{
	}

	/** A vertical list whose children each take the full width at their preferred height. */
	static JPanel list(int gap)
	{
		JPanel panel = new JPanel(new DynamicGridLayout(0, 1, 0, gap));
		panel.setOpaque(false);
		return panel;
	}

	/** A plain-text label; text too long for its space ends in "..." and shows in full as a tooltip. */
	static JLabel label(String text, Color color, boolean small)
	{
		JLabel label = new Text(text);
		label.setForeground(color);
		label.setFont(small ? FontManager.getRunescapeSmallFont() : FontManager.getRunescapeFont());
		return label;
	}

	static JLabel right(JLabel label)
	{
		label.setHorizontalAlignment(JLabel.RIGHT);
		return label;
	}

	/** A label whose text wraps at {@code width} pixels; {@code html} is already escaped. */
	static JLabel wrapped(String html, Color color, int width)
	{
		return label(wrap(html, width), color, true);
	}

	/** Plain text as a label's HTML that wraps at {@code width} pixels, for a wrapped label's new text. */
	static String wrappedText(String text, int width)
	{
		return wrap(esc(text), width);
	}

	/** Keeps variant names visible, leaving space for an item icon and a members star. */
	static JLabel wrapName(JLabel label, int width)
	{
		if (label.getPreferredSize().width > width)
		{
			int icon = label.getIcon() == null ? 0 : label.getIcon().getIconWidth() + label.getIconTextGap();
			Insets insets = label.getInsets();
			label.setText(wrappedText(label.getText(), Math.max(1, width - icon - insets.left - insets.right)));
		}
		return label;
	}

	private static String wrap(String html, int width)
	{
		// Swing's HTML counts a CSS pixel as 1.3 screen pixels.
		return "<html><div style='width:" + width * 10 / 13 + "px'>" + html + "</div></html>";
	}

	/** Text that opens something: it turns orange under the mouse. */
	static JLabel link(String text, Color color, boolean small, Runnable action)
	{
		JLabel label = ownClick(label(text, color, small));
		label.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		label.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					action.run();
				}
			}

			@Override
			public void mouseEntered(MouseEvent e)
			{
				label.setForeground(ACCENT);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				label.setForeground(color);
			}
		});
		return label;
	}

	/** A button: a raised grey chip that lightens under the mouse and darkens while pressed; greyed and dead while disabled. */
	static final class Flat extends JLabel
	{
		private boolean over;
		private boolean down;

		Flat(String text, Icon icon, String tooltip, Runnable action)
		{
			super(text == null ? "" : text, icon, CENTER);
			// The chevrons draw greyed themselves.
			setDisabledIcon(icon);
			setOpaque(true);
			setForeground(Color.WHITE);
			setFont(FontManager.getRunescapeSmallFont());
			setToolTipText(tooltip);
			ownClick(this);
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mouseClicked(MouseEvent e)
				{
					if (SwingUtilities.isLeftMouseButton(e) && isEnabled())
					{
						action.run();
					}
				}

				@Override
				public void mouseEntered(MouseEvent e)
				{
					over = true;
					look();
				}

				@Override
				public void mouseExited(MouseEvent e)
				{
					over = false;
					down = false;
					look();
				}

				@Override
				public void mousePressed(MouseEvent e)
				{
					down = true;
					look();
				}

				@Override
				public void mouseReleased(MouseEvent e)
				{
					down = false;
					look();
				}
			});
			look();
		}

		@Override
		public void setEnabled(boolean enabled)
		{
			super.setEnabled(enabled);
			look();
		}

		private void look()
		{
			boolean live = isEnabled();
			// An icon alone (the top bar's arrows) needs less room either side than text does.
			int side = getText().isEmpty() ? 4 : 6;
			setBackground(!live ? ColorScheme.DARK_GRAY_COLOR : down ? new Color(0x2C2C2C) : over ? CARD_OUTLINE
				: new Color(0x363636));
			setBorder(new CompoundBorder(new LineBorder(!live ? OUTLINE : new Color(over ? 0x5C5C5C : 0x4A4A4A)),
				new EmptyBorder(3, side, 3, side)));
			setCursor(Cursor.getPredefinedCursor(live ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
		}
	}

	/** Marks a component as handling its own clicks inside a clickable row. */
	static <T extends JComponent> T ownClick(T component)
	{
		component.putClientProperty(OWN_CLICK, true);
		return component;
	}

	/** Puts the members star after a label's text. */
	static JLabel star(JLabel label, boolean members)
	{
		if (members && label.getIcon() == null)
		{
			label.setIcon(STAR);
			label.setHorizontalTextPosition(JLabel.LEADING);
			label.setIconTextGap(4);
		}
		else if (members)
		{
			// The label's icon (an item's) stays before the text, so the star is drawn in a border after it.
			label.setBorder(label.getBorder() == null ? TRAILING_STAR : new CompoundBorder(label.getBorder(), TRAILING_STAR));
		}
		return label;
	}

	/** A shaded row: an optional icon, the main text column and an optional control column. */
	static Row row(JComponent west, JComponent center, JComponent east)
	{
		Row row = new Row();
		if (west != null)
		{
			row.add(west, BorderLayout.WEST);
		}
		row.add(center, BorderLayout.CENTER);
		if (east != null)
		{
			row.add(east, BorderLayout.EAST);
		}
		return row;
	}

	/** A list row: shaded, lit under the mouse when a click opens something, faded for members content a free player can't use. */
	static final class Row extends JPanel
	{
		private boolean faded;

		Row()
		{
			super(new BorderLayout(4, 0));
			setBackground(ROW);
			select(false);
		}

		/** The search result Enter will open. Its marker stays visible while hovering another result. */
		void select(boolean selected)
		{
			setBorder(selected ? new CompoundBorder(new LineBorder(ACCENT), new EmptyBorder(3, 4, 3, 4))
				: new EmptyBorder(4, 5, 4, 5));
		}

		Row fade(boolean fade)
		{
			faded = fade;
			if (fade)
			{
				// Painted translucent, so not opaque: Swing then paints what is behind it first.
				setOpaque(false);
				setToolTipText("Members only");
			}
			return this;
		}

		/** Opens something when any part of the row is clicked. */
		Row click(Runnable action)
		{
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			hover(this, ROW, action);
			return this;
		}

		@Override
		public void paint(Graphics g)
		{
			if (!faded)
			{
				super.paint(g);
				return;
			}
			Graphics2D g2 = (Graphics2D) g.create();
			// Keep the star and small prices readable on a free account.
			g2.setComposite(AlphaComposite.SrcOver.derive(0.8f));
			g2.setColor(getBackground());
			g2.fillRect(0, 0, getWidth(), getHeight());
			super.paint(g2);
			g2.dispose();
		}
	}

	/** Lights {@code target} while the mouse is over it or any of its children, and runs {@code click} on a click. */
	static void hover(JComponent target, Color normal, Runnable click)
	{
		MouseAdapter light = new MouseAdapter()
		{
			@Override
			public void mouseEntered(MouseEvent e)
			{
				target.setBackground(HOVER);
			}

			@Override
			public void mouseExited(MouseEvent e)
			{
				if (target.getMousePosition(true) == null)
				{
					target.setBackground(normal);
				}
			}
		};
		MouseAdapter press = new MouseAdapter()
		{
			@Override
			public void mouseClicked(MouseEvent e)
			{
				if (SwingUtilities.isLeftMouseButton(e))
				{
					click.run();
				}
			}
		};
		addAll(target, light, press);
	}

	/** Children with a click of their own (links, buttons) light the row but keep their click to themselves. */
	private static void addAll(Component component, MouseAdapter light, MouseAdapter press)
	{
		component.addMouseListener(light);
		if (!(component instanceof JComponent) || ((JComponent) component).getClientProperty(OWN_CLICK) == null)
		{
			component.addMouseListener(press);
		}
		if (component instanceof JPanel)
		{
			for (Component child : ((JPanel) component).getComponents())
			{
				addAll(child, light, press);
			}
			// Children added later (prices that arrive after the row is built) light and click the row too.
			((JPanel) component).addContainerListener(new ContainerAdapter()
			{
				@Override
				public void componentAdded(ContainerEvent e)
				{
					addAll(e.getChild(), light, press);
				}
			});
		}
	}

	/** Two components on one line: the left takes the spare width (and is cut short first), the right its own. */
	static JPanel line(JComponent left, JComponent right)
	{
		JPanel line = new JPanel(new BorderLayout(6, 0));
		line.setOpaque(false);
		line.add(left, BorderLayout.CENTER);
		if (right != null)
		{
			line.add(right, BorderLayout.EAST);
		}
		return line;
	}

	/** Lays parts out left to right, starting a new line when the next one doesn't fit in {@code width}. */
	static JPanel flow(List<JLabel> parts, int width)
	{
		JPanel lines = list(1);
		JPanel line = null;
		int used = 0;
		for (JLabel part : parts)
		{
			int w = cap(part, width).getPreferredSize().width;
			if (line == null || used + 8 + w > width)
			{
				line = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
				line.setOpaque(false);
				lines.add(line);
				used = 0;
			}
			else
			{
				line.add(Box.createHorizontalStrut(8));
				used += 8;
			}
			line.add(part);
			used += w;
		}
		return lines;
	}

	/** A thin dividing line inside a card. */
	static JComponent rule()
	{
		JPanel rule = new JPanel();
		rule.setBackground(ColorScheme.MEDIUM_GRAY_COLOR);
		rule.setPreferredSize(new Dimension(1, 1));
		return rule;
	}

	/** A bonus's colour: zero is muted and a penalty red, so the ones that matter stand out. */
	static Color tint(String value, Color color)
	{
		return value.startsWith("-") ? LOSS
			: value.equals("+0") || value.equals("+0%") ? MUTED : color;
	}

	/** Static content in a dark well, as a row is. */
	static JPanel box(JComponent content)
	{
		JPanel box = new JPanel(new BorderLayout());
		box.setBackground(ROW);
		box.setBorder(new EmptyBorder(6, 6, 6, 6));
		box.add(content);
		return box;
	}

	/** Static content on a raised card, as a section is: a page's header, the start page, a message. */
	static JPanel card(JComponent content)
	{
		JPanel card = new JPanel(new BorderLayout());
		card.setBackground(CARD);
		card.setBorder(new CompoundBorder(cardBorder(() -> false), new EmptyBorder(5, PAD, 5, PAD)));
		card.add(content);
		return card;
	}

	/** A card's outline, with an orange strip down its left while {@code lit} (the open section). */
	static Border cardBorder(BooleanSupplier lit)
	{
		return new AbstractBorder()
		{
			@Override
			public void paintBorder(Component c, Graphics g, int x, int y, int width, int height)
			{
				g.setColor(CARD_OUTLINE);
				g.drawRect(x, y, width - 1, height - 1);
				if (lit.getAsBoolean())
				{
					g.setColor(ACCENT);
					g.fillRect(x, y, 2, height);
				}
			}

			@Override
			public Insets getBorderInsets(Component c)
			{
				return new Insets(1, 2, 1, 1);
			}
		};
	}

	/** A dim message in a dark well, for an empty section. */
	static JComponent empty(String text)
	{
		return box(wrapped(esc(text), DIM, INNER - 20));
	}

	/** Name and value pairs, {@code columns} pairs a line, each name at the left of its cell and the value right. */
	static JPanel pairs(int columns, List<?> cells)
	{
		JPanel grid = new JPanel(new GridLayout(0, columns, 8, 2));
		grid.setOpaque(false);
		for (int i = 0; i + 1 < cells.size(); i += 2)
		{
			JPanel cell = new JPanel(new BorderLayout(4, 0));
			cell.setOpaque(false);
			Object value = cells.get(i + 1);
			// A value may be a label to fill in later, such as a price.
			JLabel shown = value instanceof JLabel ? (JLabel) value
				: label(String.valueOf(value), tint(String.valueOf(value), TEXT), true);
			cell.add(label(String.valueOf(cells.get(i)), DIM, true), BorderLayout.WEST);
			cell.add(right(shown), BorderLayout.CENTER);
			grid.add(cell);
		}
		return grid;
	}

	/** A table line: a name, then values in fixed-width right-aligned columns. */
	static JPanel tableRow(Color color, String name, String... values)
	{
		JPanel line = new JPanel(new BorderLayout(4, 0));
		line.setOpaque(false);
		line.add(label(name, DIM, true), BorderLayout.CENTER);
		JPanel columns = new JPanel(new GridLayout(1, values.length, 4, 0));
		columns.setOpaque(false);
		for (String value : values)
		{
			JLabel cell = right(label(value, tint(value, color), true));
			cell.setPreferredSize(new Dimension(48, cell.getPreferredSize().height));
			columns.add(cell);
		}
		line.add(columns, BorderLayout.EAST);
		return line;
	}

	/** Limits a label's width; longer text ends in "..." with a tooltip. */
	static JLabel cap(JLabel label, int width)
	{
		Dimension size = label.getPreferredSize();
		label.setPreferredSize(new Dimension(Math.min(size.width, width), size.height));
		return label;
	}

	/** A drop-down: a dark well with an outline. */
	static JComboBox<String> combo(String tooltip, String... options)
	{
		JComboBox<String> combo = new JComboBox<>(options);
		// The style goes first: setting one reinstalls the UI, which replaces a font the look and feel supplied.
		combo.putClientProperty("FlatLaf.style", "focusWidth: 0; arc: 0; borderColor: #3E3E3E");
		combo.setBackground(ROW);
		Font font = FontManager.getRunescapeSmallFont();
		combo.setFont(font.deriveFont(font.getStyle()));
		combo.setFocusable(false);
		combo.setToolTipText(tooltip);
		return combo;
	}

	/** A search box: a dark well whose outline turns orange while typing in it, with {@code hint} while it is empty. */
	static IconTextField search(String hint, int height, Runnable change)
	{
		IconTextField search = new IconTextField();
		search.setIcon(IconTextField.Icon.SEARCH);
		// A list lays its parts out no wider than the widest asks for, so this asks for some width.
		search.setPreferredSize(new Dimension(100, height));
		search.setBackground(ROW);
		search.setHoverBackgroundColor(ColorScheme.DARK_GRAY_HOVER_COLOR);
		search.setBorder(new LineBorder(OUTLINE));
		search.getDocument().addDocumentListener(onChange(change));
		hint(search, hint);
		JTextField input = textField(search);
		if (input != null)
		{
			input.addFocusListener(new FocusAdapter()
			{
				@Override
				public void focusGained(FocusEvent e)
				{
					search.setBorder(new LineBorder(ACCENT));
				}

				@Override
				public void focusLost(FocusEvent e)
				{
					search.setBorder(new LineBorder(OUTLINE));
				}
			});
		}
		return search;
	}

	/** What a search box shows while it is empty. */
	static void hint(IconTextField search, String hint)
	{
		JTextField input = textField(search);
		if (input != null)
		{
			input.putClientProperty("JTextField.placeholderText", hint);
			input.repaint();
		}
	}

	/** The text field inside a search box. */
	private static JTextField textField(Container container)
	{
		for (Component child : container.getComponents())
		{
			JTextField found = child instanceof JTextField ? (JTextField) child
				: child instanceof Container ? textField((Container) child) : null;
			if (found != null)
			{
				return found;
			}
		}
		return null;
	}

	static DocumentListener onChange(Runnable action)
	{
		return new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				action.run();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				action.run();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				action.run();
			}
		};
	}

	/** An item's icon, loaded as the client draws it; null for records without a game id. */
	static JLabel itemIcon(ItemManager itemManager, int itemId)
	{
		if (itemId < 0)
		{
			return null;
		}
		JLabel icon = new JLabel();
		icon.setPreferredSize(new Dimension(36, 32));
		itemManager.getImage(itemId).addTo(icon);
		return icon;
	}

	/** Puts a half-size item icon (a currency) before a label's text, drawn from the image once it has loaded. */
	static void smallIcon(JLabel label, ItemManager itemManager, int itemId)
	{
		AsyncBufferedImage image = itemManager.getImage(itemId);
		label.setIcon(new Icon()
		{
			@Override
			public void paintIcon(Component c, Graphics g, int x, int y)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				g2.drawImage(image, x, y - 1, 18, 16, null);
				g2.dispose();
			}

			@Override
			public int getIconWidth()
			{
				return 18;
			}

			@Override
			public int getIconHeight()
			{
				return 14;
			}
		});
		label.setIconTextGap(2);
		image.onLoaded(() -> SwingUtilities.invokeLater(label::repaint));
	}

	static JLabel npcIcon()
	{
		JLabel icon = new JLabel(new ImageIcon(NPC_ICON));
		icon.setPreferredSize(new Dimension(36, 32));
		return icon;
	}

	/** An empty icon-sized space, so rows without an icon line up with rows that have one. */
	static JComponent noIcon()
	{
		JLabel blank = new JLabel();
		blank.setPreferredSize(new Dimension(36, 32));
		return blank;
	}

	/**
	 * A label that shows its full text as a tooltip when it is cut short; otherwise, with no tip of its own, the tip of
	 * what it sits in (a section header's, a faded row's), which the label would else hide.
	 */
	private static final class Text extends JLabel
	{
		Text(String text)
		{
			super(text);
			ToolTipManager.sharedInstance().registerComponent(this);
		}

		@Override
		public String getToolTipText(MouseEvent e)
		{
			String tip = super.getToolTipText(e);
			// The UI's size, as a capped label has a smaller preferred size set.
			if (tip == null && getUI().getPreferredSize(this).width > getWidth())
			{
				return getText();
			}
			for (Container parent = getParent(); tip == null && parent instanceof JComponent
				&& !(parent instanceof JViewport); parent = parent.getParent())
			{
				tip = ((JComponent) parent).getToolTipText();
			}
			return tip;
		}
	}

	/**
	 * A small chevron, 0 pointing right, 1 down and 2 left, drawn because the RuneScape fonts have no arrow glyphs.
	 * It is muted while its component is disabled.
	 */
	private static Icon chevron(int direction, Color color)
	{
		return new Icon()
		{
			@Override
			public void paintIcon(Component c, Graphics g, int x, int y)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.setColor(c.isEnabled() ? color : MUTED);
				g2.translate(x, y);
				int[] across = direction == 0 ? new int[]{3, 7, 3} : direction == 2 ? new int[]{6, 2, 6} : new int[]{1, 5, 9};
				int[] down = direction == 1 ? new int[]{3, 7, 3} : new int[]{1, 5, 9};
				g2.drawPolyline(across, down, 3);
				g2.dispose();
			}

			@Override
			public int getIconWidth()
			{
				return 10;
			}

			@Override
			public int getIconHeight()
			{
				return 10;
			}
		};
	}

	/** A small house, for the start page; muted while its component is disabled. */
	private static Icon house(Color color)
	{
		return new Icon()
		{
			@Override
			public void paintIcon(Component c, Graphics g, int x, int y)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.setColor(c.isEnabled() ? color : MUTED);
				g2.translate(x, y);
				g2.drawPolyline(new int[]{1, 5, 9}, new int[]{5, 1, 5}, 3);
				g2.drawPolyline(new int[]{2, 2, 8, 8}, new int[]{4, 9, 9, 4}, 4);
				g2.dispose();
			}

			@Override
			public int getIconWidth()
			{
				return 10;
			}

			@Override
			public int getIconHeight()
			{
				return 10;
			}
		};
	}

	/** A small arrowhead marking a travel time that sets the route when clicked. */
	private static Icon routeIcon(Color color)
	{
		BufferedImage img = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(color);
		g.fillPolygon(new int[]{0, 9, 0, 3}, new int[]{0, 4, 9, 4}, 4);
		g.dispose();
		return new ImageIcon(img);
	}

	/** A bookmark ribbon: an outline, or filled orange for a bookmarked page. */
	private static Icon ribbon(boolean on)
	{
		BufferedImage img = new BufferedImage(10, 11, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		int[] xs = {1, 9, 9, 5, 1};
		int[] ys = {0, 0, 10, 6, 10};
		g.setColor(on ? ACCENT : DIM);
		if (on)
		{
			g.fillPolygon(xs, ys, 5);
		}
		else
		{
			g.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g.translate(0.5, 0.5);
			g.drawPolygon(new int[]{1, 8, 8, 4, 1}, new int[]{0, 0, 9, 6, 9}, 5);
		}
		g.dispose();
		return new ImageIcon(img);
	}

	/** The members star, a muted gold: shown only to players who aren't known to be members. */
	private static BufferedImage drawStar()
	{
		BufferedImage img = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		int[] xs = new int[10];
		int[] ys = new int[10];
		for (int i = 0; i < 10; i++)
		{
			double r = i % 2 == 0 ? 4.4 : 1.9;
			double a = Math.PI * i / 5 - Math.PI / 2;
			xs[i] = (int) Math.round(4.5 + r * Math.cos(a));
			ys[i] = (int) Math.round(4.8 + r * Math.sin(a));
		}
		g.setColor(new Color(0xC9A227));
		g.fillPolygon(xs, ys, 10);
		g.dispose();
		return img;
	}

	/** A plain head-and-shoulders figure: an NPC's picture until its model is drawn, or for good if it has none. */
	private static BufferedImage drawNpcIcon()
	{
		BufferedImage img = new BufferedImage(36, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0x8A8A8A));
		g.fillOval(12, 3, 12, 12);
		g.fillRoundRect(7, 17, 22, 13, 10, 10);
		g.setColor(new Color(0x4A4A4A));
		g.setStroke(new BasicStroke(1f));
		g.drawOval(12, 3, 12, 12);
		g.dispose();
		return img;
	}

	/** The side-bar button icon: an open book. */
	static BufferedImage navIcon()
	{
		BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0xC8A063));
		g.fillPolygon(new int[]{1, 7, 7, 1}, new int[]{3, 4, 14, 13}, 4);
		g.fillPolygon(new int[]{9, 15, 15, 9}, new int[]{4, 3, 13, 14}, 4);
		g.setColor(new Color(0x6B4A1E));
		g.setStroke(new BasicStroke(1.2f));
		g.drawLine(8, 4, 8, 14);
		g.drawLine(3, 6, 5, 6);
		g.drawLine(3, 9, 5, 9);
		g.drawLine(11, 6, 13, 6);
		g.drawLine(11, 9, 13, 9);
		g.dispose();
		return img;
	}

	/** A tooltip that wraps instead of spreading across the game: long text goes in a narrow HTML block. */
	static String tip(String text)
	{
		return text == null || text.length() <= TIP_CHARS ? text : wrappedText(text, TIP_WIDTH);
	}

	static String esc(String text)
	{
		return text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	static String num(long n)
	{
		return QuantityFormatter.formatNumber(n);
	}

	/** A quantity: whole numbers without decimals, others to three places. */
	static String qty(double n)
	{
		return QuantityFormatter.formatNumber(n);
	}

	static String stock(int stock)
	{
		return stock == GuideData.INFINITE ? "∞" : stock == GuideData.UNKNOWN ? "?" : num(stock);
	}

	/** A drop quantity range; 0-0 means the Wiki gives none. */
	static String dropQty(int low, int high)
	{
		return low == 0 && high == 0 ? "?" : low == high ? num(low) : num(low) + "–" + num(high);
	}

	/** A travel cost in game ticks as a time, such as "45s" or "2m 05s". */
	static String travel(int ticks)
	{
		int seconds = (int) Math.round(ticks * 0.6);
		return seconds < 60 ? seconds + "s" : String.format("%dm %02ds", seconds / 60, seconds % 60);
	}

	static String text(String text)
	{
		return text == null ? "" : text;
	}
}
