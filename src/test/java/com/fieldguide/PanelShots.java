package com.fieldguide;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.google.gson.Gson;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.components.IconTextField;
import net.runelite.client.ui.laf.RuneLiteLAF;
import net.runelite.client.util.AsyncBufferedImage;
import org.junit.Assume;
import org.junit.Test;

/**
 * Paints the real panel and pages to PNGs, for a look at the layout without a logged-in client. Skipped unless
 * asked for: {@code ./gradlew cleanTest test --tests '*PanelShots*' -Dfg.shots=true}. Writes build/fg-shots/, with
 * 2x crops in zoom/ and a list of cut-short or overflowing components in layout.txt.
 */
public class PanelShots
{
	private static final Path OUT = Paths.get(System.getProperty("user.dir"), "build", "fg-shots");

	private static final class Context implements Pages.Context
	{
		Boolean members = true;
		Bookmarks bookmarks;

		@Override
		public Bookmarks bookmarks()
		{
			return bookmarks;
		}

		@Override
		public Boolean members()
		{
			return members;
		}

		Access access = Access.NONE;

		@Override
		public Access access()
		{
			return access;
		}

		@Override
		public boolean dimMembers()
		{
			return true;
		}

		@Override
		public int rowsPerPage()
		{
			return 5;
		}

		@Override
		public void gePrice(int itemId, LongConsumer price)
		{
			// A made-up price, as RuneLite's prices need the running client.
			price.accept(itemId * 37L % 900_000 + 120);
		}

		@Override
		public boolean bestSetupInstalled()
		{
			return true;
		}

		@Override
		public void bestSetup(int npcId, String name, int level)
		{
		}
	}

	/** Shortest Path on, answering at once with made-up travel times. */
	private static final class Router implements Routing.Router
	{
		@Override
		public boolean canMeasure()
		{
			return true;
		}

		@Override
		public boolean canRoute()
		{
			return true;
		}

		@Override
		public boolean installed()
		{
			return true;
		}

		@Override
		public void route(Object target)
		{
		}

		@Override
		public void clear()
		{
		}

		@Override
		public void measure(Object target, Consumer<Routing.Result> result)
		{
			WorldPoint point = target instanceof WorldPoint ? (WorldPoint) target
				: (WorldPoint) ((Collection<?>) target).iterator().next();
			int ticks = Math.floorMod(point.getX() * 7 + point.getY() * 3, 420) + 15;
			result.accept(ticks % 9 == 0 ? new Routing.Result(false, -1, "NO_PATH")
				: new Routing.Result(true, ticks, "TARGET_REACHED"));
		}

		@Override
		public void forget()
		{
		}
	}

	@Test
	public void render() throws Exception
	{
		Assume.assumeTrue("Set -Dfg.shots=true to render the panel", Boolean.getBoolean("fg.shots"));
		Files.createDirectories(OUT.resolve("zoom"));
		GuideData data = GuideData.load(new Gson());
		StringBuilder report = new StringBuilder();
		SwingUtilities.invokeAndWait(() ->
		{
			try
			{
				report.append("Look and feel: ").append(RuneLiteLAF.setup() ? "RuneLite" : "fallback");
			}
			catch (Throwable e)
			{
				report.append("Look and feel: fallback (").append(e).append(')');
			}
			report.append(", active: ").append(UIManager.getLookAndFeel().getName()).append('\n');

			ItemManager items = mock(ItemManager.class);
			when(items.getImage(anyInt())).thenAnswer(i -> grey());
			Context context = new Context();
			FieldGuidePanel panel = new FieldGuidePanel(items, new Router(), context);
			panel.setData(data);
			IconTextField search = find(panel, IconTextField.class).get(0);

			shot(panel, "01-start", report);
			search.setText("hammer");
			shot(panel, "02-search-hammer", report);
			panel.open(new GuideData.Ref(false, data.itemForId(4151)));
			open(panel, "Equipment bonuses");
			shot(panel, "03-abyssal-whip", report);
			panel.open(new GuideData.Ref(false, data.itemForId(2347)));
			shot(panel, "11-hammer-default", report);
			open(panel, "Shops");
			shot(panel, "04-hammer", report);
			panel.open(new GuideData.Ref(false, data.itemForId(2349)));
			open(panel, "Used in");
			shot(panel, "05-bronze-bar", report);
			panel.open(new GuideData.Ref(false, data.itemForId(1391)));
			open(panel, "Shops");
			shot(panel, "10-battlestaff", report);
			// A shopkeeper's page: the stock rows' flip lines at the made-up prices.
			int bob = 0;
			while (!data.shops[bob].name.startsWith("Bob's Brilliant Axes"))
			{
				bob++;
			}
			panel.open(new GuideData.Ref(true, data.shops[bob].owner));
			open(panel, data.shops[bob].name);
			shot(panel, "19-bob-store", report);
			panel.open(new GuideData.Ref(true, npc(data, "Goblin")));
			open(panel, "Locations");
			shot(panel, "06-goblin", report);
			panel.open(new GuideData.Ref(true, npc(data, "Vorkath")));
			open(panel, "Drops");
			shot(panel, "07-vorkath", report);
			panel.open(new GuideData.Ref(false, data.itemForId(377)));
			open(panel, "Gathering");
			shot(panel, "13-raw-lobster", report);
			panel.open(new GuideData.Ref(true, npc(data, "Crimson swift")));
			shot(panel, "14-crimson-swift", report);
			// Combat stats edge cases: 4-digit levels, a 10000 defence, a long style, unlisted max hit, blank
			// ranged defence, and a version picked from the drop-down.
			String[][] fights = {{"Durial321", "43"}, {"The Shaikahan", "44"}, {"Death spawn", "45"},
				{"Guard (Deadman Mode)", "46"}, {"Angry bear", "47"}};
			for (String[] fight : fights)
			{
				panel.open(new GuideData.Ref(true, npc(data, fight[0])));
				shot(panel, fight[1] + "-stats-" + fight[0].toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("-$", ""), report);
			}
			panel.open(new GuideData.Ref(true, npc(data, "Angry bear")));
			find(open(panel, "Combat stats"), JComboBox.class).get(0).setSelectedIndex(1);
			shot(panel, "48-stats-angry-bear-level-40", report);
			panel.open(new GuideData.Ref(true, npc(data, "Vorkath")));
			close(panel, "Combat stats");
			shot(panel, "49-stats-vorkath-closed", report);

			context.members = false;
			panel.refresh();
			panel.open(new GuideData.Ref(false, data.itemForId(2349)));
			open(panel, "Used in");
			shot(panel, "08-bronze-bar-f2p", report);

			context.members = true;
			panel.open(new GuideData.Ref(false, data.itemForId(2347)));
			// Shops narrowed by region and sorted by travel time; one section is open at a time.
			open(panel, "Shops");
			JComboBox<?> region = find(open(panel, "Shops"), JComboBox.class).get(1);
			region.setSelectedIndex(1);
			find(open(panel, "Shops"), JComboBox.class).get(0).setSelectedIndex(1);
			shot(panel, "09-hammer-filtered", report);
			find(open(panel, "Used in"), IconTextField.class).get(0).setText("arrow");
			shot(panel, "12-hammer-used-in-filtered", report);
			recipeShots(panel, data, context, report);
			planningShots(panel, data, report);
		});
		Files.write(OUT.resolve("layout.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** The start page with bookmarks and recent pages, and page headers with the bookmark button. */
	@Test
	public void bookmarks() throws Exception
	{
		Assume.assumeTrue("Set -Dfg.shots=true to render the panel", Boolean.getBoolean("fg.shots"));
		Files.createDirectories(OUT.resolve("zoom"));
		GuideData data = GuideData.load(new Gson());
		StringBuilder report = new StringBuilder();
		SwingUtilities.invokeAndWait(() ->
		{
			try
			{
				RuneLiteLAF.setup();
			}
			catch (Throwable e)
			{
				report.append("Look and feel: fallback (").append(e).append(")\n");
			}
			ItemManager items = mock(ItemManager.class);
			when(items.getImage(anyInt())).thenAnswer(i -> grey());
			Context context = new Context();
			context.bookmarks = new Bookmarks(data, key -> null, () -> true, (key, value) -> { });
			FieldGuidePanel panel = new FieldGuidePanel(items, new Router(), context);
			panel.setData(data);
			shot(panel, "20-start-empty", report);
			for (int id : new int[]{4151, 2347, 22322, 11774})
			{
				context.bookmarks.toggle(new GuideData.Ref(false, data.itemForId(id)));
			}
			context.bookmarks.toggle(new GuideData.Ref(true, npc(data, "Vorkath")));
			panel.open(new GuideData.Ref(true, npc(data, "Goblin")));
			panel.open(new GuideData.Ref(false, data.itemForId(2349)));
			panel.open(new GuideData.Ref(false, data.itemForId(13202)));
			shot(panel, "21-header-unmarked", report);
			panel.open(new GuideData.Ref(false, data.itemForId(4151)));
			shot(panel, "22-header-marked", report);
			panel.open(new GuideData.Ref(true, npc(data, "Vorkath")));
			shot(panel, "23-npc-header-marked", report);
			int stub = 0;
			while (data.items[stub].stub != 1)
			{
				stub++;
			}
			panel.open(new GuideData.Ref(false, stub));
			shot(panel, "25-stub-header", report);
			int other = 0;
			while (!data.npcs[other].isOther())
			{
				other++;
			}
			panel.open(new GuideData.Ref(true, other));
			shot(panel, "26-drop-source-header", report);
			// Back from the first page is the start page.
			while (find(panel, Ui.Flat.class).get(0).isEnabled())
			{
				Ui.Flat back = find(panel, Ui.Flat.class).get(0);
				back.dispatchEvent(new MouseEvent(back, MouseEvent.MOUSE_CLICKED,
					0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
			}
			shot(panel, "24-start-bookmarks", report);
			close(panel, "Bookmarks");
			shot(panel, "27-start-bookmarks-closed", report);
			// Money makers, at made-up prices, in each mode.
			close(panel, "Recent");
			open(panel, Pages.MONEY_MAKERS);
			JComboBox<?> mode = find(open(panel, Pages.MONEY_MAKERS), JComboBox.class).get(0);
			for (int m = 0; m < mode.getItemCount(); m++)
			{
				mode.setSelectedIndex(m);
				shot(panel, (50 + m) + "-money-makers-" + MoneyMakers.Mode.values()[m].name().toLowerCase(Locale.ROOT)
					.replace('_', '-'), report);
			}
			Section<?> money = open(panel, Pages.MONEY_MAKERS);
			find(money, JComboBox.class).get(3).setSelectedItem("Lowest cost");
			find(money, JTextField.class).get(0).setText("1,000");
			shot(panel, "80-starting-cost", report);
			find(panel, IconTextField.class).get(0).setText("Vorkath post-quest");
			shot(panel, "81-save-search", report);
		});
		Files.write(OUT.resolve("layout-bookmarks.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** Item pages for the Uses summary, with their own list of cut-short components in layout-uses.txt. */
	@Test
	public void renderUses() throws Exception
	{
		Assume.assumeTrue("Set -Dfg.shots=true to render the panel", Boolean.getBoolean("fg.shots"));
		Files.createDirectories(OUT.resolve("zoom"));
		GuideData data = GuideData.load(new Gson());
		StringBuilder report = new StringBuilder();
		SwingUtilities.invokeAndWait(() ->
		{
			try
			{
				RuneLiteLAF.setup();
			}
			catch (Throwable e)
			{
				report.append("Look and feel: fallback (").append(e).append(")\n");
			}
			ItemManager items = mock(ItemManager.class);
			when(items.getImage(anyInt())).thenAnswer(i -> grey());
			FieldGuidePanel panel = new FieldGuidePanel(items, new Router(), new Context());
			panel.setData(data);
			// Fishing bait, Tokkul, the Bandos chestplate, a Chisel, Nature rune, and a book with no uses.
			int[][] shots = {{313, 31}, {6529, 32}, {11832, 33}, {1755, 34}, {561, 35}, {24051, 36}};
			for (int[] s : shots)
			{
				panel.open(new GuideData.Ref(false, data.itemForId(s[0])));
				shot(panel, s[1] + "-uses-" + data.items[data.itemForId(s[0])].name.toLowerCase(Locale.ROOT).replace(' ', '-'),
					report);
			}
		});
		Files.write(OUT.resolve("layout-uses.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** The drop odds line and tooltip, on an item's Dropped by and an NPC's Drops. */
	@Test
	public void dropOdds() throws Exception
	{
		Assume.assumeTrue("Set -Dfg.shots=true to render the panel", Boolean.getBoolean("fg.shots"));
		Files.createDirectories(OUT.resolve("zoom"));
		GuideData data = GuideData.load(new Gson());
		StringBuilder report = new StringBuilder();
		SwingUtilities.invokeAndWait(() ->
		{
			ItemManager items = mock(ItemManager.class);
			when(items.getImage(anyInt())).thenAnswer(i -> grey());
			FieldGuidePanel panel = new FieldGuidePanel(items, new Router(), new Context());
			panel.setData(data);
			panel.open(new GuideData.Ref(true, npc(data, "Vorkath")));
			open(panel, "Drops");
			shot(panel, "41-drop-odds-npc", report);
			panel.open(new GuideData.Ref(false, data.itemForId(11286)));
			open(panel, "Dropped by");
			shot(panel, "42-drop-odds-item", report);
		});
		Files.write(OUT.resolve("layout-drop-odds.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** Recipe profit at the made-up prices, and the levels a low account lacks. */
	private static void recipeShots(FieldGuidePanel panel, GuideData data, Context context, StringBuilder report)
	{
		context.access = Access.load("q=;s=HERBLORE:30,FISHING:30,CONSTRUCTION:20,SMITHING:5;v=");
		panel.refresh();
		panel.open(new GuideData.Ref(false, data.itemForId(139)));
		open(panel, "Made by");
		shot(panel, "15-prayer-potion-made-by", report);
		panel.open(new GuideData.Ref(false, data.itemForId(231)));
		open(panel, "Used in");
		shot(panel, "16-snape-grass-used-in", report);
		panel.open(new GuideData.Ref(false, data.itemForId(960)));
		open(panel, "Used in");
		shot(panel, "17-plank-used-in", report);
		panel.open(new GuideData.Ref(false, data.itemForId(377)));
		open(panel, "Gathering");
		shot(panel, "18-raw-lobster-needs", report);
		panel.open(new GuideData.Ref(false, data.itemForId(2434)));
		open(panel, "Other versions");
		shot(panel, "82-dose-costs", report);
		panel.open(new GuideData.Ref(false, data.itemForId(313)));
		Section<?> uses = open(panel, "Gathering uses");
		find(uses, IconTextField.class).get(0).setText("leaping trout");
		shot(panel, "83-gathering-uses", report);
		context.access = Access.NONE;
	}

	private static void planningShots(FieldGuidePanel panel, GuideData data, StringBuilder report)
	{
		panel.open(new GuideData.Ref(false, data.itemForId(1127)));
		open(panel, "Sell to");
		shot(panel, "60-sell", report);
		panel.open(new GuideData.Ref(false, data.itemForId(1119)));
		Section<?> made = open(panel, "Made by");
		press(made, "Plan batch");
		JTextField count = find(made, JTextField.class).get(0);
		count.setText("20");
		count.postActionEvent();
		press(made, "How to make");
		shot(panel, "61-batch", report);
		find(made, JComboBox.class).get(0).setSelectedItem("Smithing XP to gain");
		count.setText("5000");
		count.postActionEvent();
		shot(panel, "70-xp-target", report);
		panel.open(new GuideData.Ref(false, data.itemForId(11286)));
		press(open(panel, "Dropped by"), "Calculate");
		shot(panel, "62-odds", report);
		for (int id : new int[]{590, 1925, 952})
		{
			panel.open(new GuideData.Ref(false, data.itemForId(id)));
			press(panel, "Add to shopping list");
		}
		open(panel, "Spawns");
		shot(panel, "63-spawns", report);
		Ui.Flat home = find(panel, Ui.Flat.class).get(2);
		home.dispatchEvent(new MouseEvent(home, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
		Section<?> tools = open(panel, Pages.PLANNERS);
		shot(panel, "64-shopping", report);
		find(tools, JComboBox.class).get(0).setSelectedIndex(1);
		shot(panel, "65-skills", report);
		panel.open(new GuideData.Ref(false, data.itemForId(1333)));
		open(panel, "Used in");
		shot(panel, "66-variants", report);
		Section<?> bonuses = open(panel, "Equipment bonuses");
		press(bonuses, "Compare gear");
		IconTextField gear = find(bonuses, IconTextField.class).get(0);
		gear.setText("Dragon scimitar");
		find(gear, JTextField.class).get(0).postActionEvent();
		shot(panel, "71-compare-gear", report);
		panel.open(new GuideData.Ref(false, data.itemForId(11849)));
		Section<?> spend = open(panel, "Spend currency");
		find(spend, JTextField.class).get(0).setText("40");
		shot(panel, "72-budget", report);
		panel.open(new GuideData.Ref(false, data.itemForId(19677)));
		Section<?> sources = open(panel, "Dropped by");
		find(sources, IconTextField.class).get(0).setText("Moss giant");
		press(sources, "Locations (1)");
		shot(panel, "73-drop-locations", report);
		panel.open(new GuideData.Ref(false, data.itemForId(1351)));
		Section<?> goblins = open(panel, "Dropped by");
		find(goblins, IconTextField.class).get(0).setText("Goblin Drop table 2");
		List<GuideData.Location> sites = Pages.dropLocations(data.npcs[npc(data, "Goblin")], "Drop table 2");
		press(goblins, "Locations (" + sites.size() + ")");
		JComboBox<?> pick = find(goblins, JComboBox.class).stream().filter(c -> c.getItemCount() == sites.size())
			.findFirst().orElseThrow();
		for (int i = 0; i < sites.size(); i++)
		{
			if ("Underground Pass".equals(sites.get(i).name))
			{
				pick.setSelectedIndex(i);
			}
		}
		shot(panel, "75-same-named-sites", report);
		find(panel, IconTextField.class).get(0).setText("dragon");
		find(panel, JComboBox.class).get(0).setSelectedItem("NPCs");
		shot(panel, "74-search-types", report);
	}

	private static void press(Component parent, String text)
	{
		JLabel label = find(parent, JLabel.class).stream().filter(l -> text.equals(l.getText())).findFirst().orElseThrow();
		label.dispatchEvent(new MouseEvent(label, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
	}

	/** Closes a section by its title, as a click on its header does, unless it is closed already. */
	private static void close(Component panel, String title)
	{
		Section<?> section = open(panel, title);
		JPanel header = header(section);
		header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
	}

	private static Section<?> open(Component panel, String title)
	{
		for (Section<?> section : find(panel, Section.class))
		{
			JPanel header = header(section);
			if (title.equals(((JLabel) header.getComponent(0)).getText()))
			{
				if (section.getComponent(1).isVisible())
				{
					return section;
				}
				header.dispatchEvent(new MouseEvent(header, MouseEvent.MOUSE_CLICKED,
					0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
				return section;
			}
		}
		throw new AssertionError("No section " + title);
	}

	private static int npc(GuideData data, String page)
	{
		for (int i = 0; i < data.npcs.length; i++)
		{
			if (page.equals(data.npcs[i].page) && !data.npcs[i].isOther())
			{
				return i;
			}
		}
		throw new AssertionError(page);
	}

	/** A stand-in item icon: a grey square, as the real icons need the game cache. */
	private static AsyncBufferedImage grey()
	{
		AsyncBufferedImage image = new AsyncBufferedImage(mock(ClientThread.class), 36, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setColor(new Color(0x7A7A7A));
		g.fillRoundRect(7, 5, 22, 22, 6, 6);
		g.setColor(new Color(0x9A9A9A));
		g.drawRoundRect(7, 5, 22, 22, 6, 6);
		g.dispose();
		return image;
	}

	/** Lays the panel out at its real width and full page height, then paints it, with 2x crops to read. */
	private static void shot(FieldGuidePanel panel, String name, StringBuilder report)
	{
		JScrollPane scroll = find(panel, JScrollPane.class).get(0);
		// As in the client with a long page: the scroll bar takes its width from the page.
		scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
		scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		int width = panel.getPreferredSize().width;
		panel.setSize(width, 4000);
		layout(panel);
		int height = 4000 - scroll.getHeight() + scroll.getViewport().getView().getPreferredSize().height;
		panel.setSize(width, height);
		layout(panel);
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = image.createGraphics();
		panel.printAll(g);
		g.dispose();
		try
		{
			ImageIO.write(image, "png", OUT.resolve(name + ".png").toFile());
			for (int y = 0, part = 1; y < height; y += 650, part++)
			{
				int h = Math.min(650, height - y);
				BufferedImage zoom = new BufferedImage(width * 2, h * 2, BufferedImage.TYPE_INT_RGB);
				Graphics2D z = zoom.createGraphics();
				z.drawImage(image, 0, 0, width * 2, h * 2, 0, y, width, y + h, null);
				z.dispose();
				ImageIO.write(zoom, "png", OUT.resolve("zoom").resolve(name + "-" + part + ".png").toFile());
			}
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		report.append("\n== ").append(name).append(' ').append(width).append('x').append(height).append('\n');
		check(panel, report);
	}

	private static void layout(Component component)
	{
		component.doLayout();
		if (component instanceof Container)
		{
			for (Component child : ((Container) component).getComponents())
			{
				layout(child);
			}
		}
	}

	/** Notes components that stick out of their parent and labels cut short. */
	private static void check(Component component, StringBuilder report)
	{
		Container parent = component.getParent();
		if (component.isVisible() && parent != null && parent.getWidth() > 0 && !(parent instanceof JViewport)
			&& (component.getX() < 0 || component.getX() + component.getWidth() > parent.getWidth()))
		{
			report.append("overflow: ").append(component.getClass().getSimpleName()).append(' ')
				.append(component.getBounds()).append(" in ").append(parent.getWidth()).append('\n');
		}
		if (component instanceof JLabel && component.isVisible() && ((JLabel) component).getText() != null
			&& !((JLabel) component).getText().isEmpty()
			&& ((JLabel) component).getUI().getPreferredSize((JLabel) component).width > component.getWidth())
		{
			report.append("cut: \"").append(((JLabel) component).getText()).append("\" ")
				.append(((JLabel) component).getUI().getPreferredSize((JLabel) component).width).append(" > ").append(component.getWidth()).append('\n');
		}
		if (component instanceof Container && component.isVisible())
		{
			for (Component child : ((Container) component).getComponents())
			{
				check(child, report);
			}
		}
	}

	private static <T extends Component> List<T> find(Component component, Class<T> type)
	{
		List<T> out = new ArrayList<>();
		collect(component, type, out);
		return out;
	}

	private static <T extends Component> void collect(Component component, Class<T> type, List<T> out)
	{
		if (type.isInstance(component))
		{
			out.add(type.cast(component));
		}
		if (component instanceof Container && !(component instanceof JComboBox))
		{
			for (Component child : ((Container) component).getComponents())
			{
				collect(child, type, out);
			}
		}
	}

	/** A section's header: the first part of the block at its top, above the short view. */
	private static JPanel header(Section<?> section)
	{
		return (JPanel) ((JPanel) section.getComponent(0)).getComponent(0);
	}
}
