package com.fieldguide;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.google.gson.Gson;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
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
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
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

		@Override
		public Boolean members()
		{
			return members;
		}

		@Override
		public Access access()
		{
			return Access.NONE;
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

			context.members = false;
			panel.refresh();
			panel.open(new GuideData.Ref(false, data.itemForId(2349)));
			open(panel, "Used in");
			shot(panel, "08-bronze-bar-f2p", report);

			context.members = true;
			panel.open(new GuideData.Ref(false, data.itemForId(2347)));
			// Shops narrowed by region; one section is open at a time.
			open(panel, "Shops");
			JComboBox<?> region = find(panel, JComboBox.class).get(1);
			region.setSelectedIndex(1);
			shot(panel, "09-hammer-filtered", report);
			find(open(panel, "Used in"), IconTextField.class).get(0).setText("arrow");
			shot(panel, "12-hammer-used-in-filtered", report);
		});
		Files.write(OUT.resolve("layout.txt"), report.toString().getBytes(StandardCharsets.UTF_8));
	}

	/** Opens the section with this title, as a click on its header does. */
	private static Section<?> open(Component panel, String title)
	{
		for (Section<?> section : find(panel, Section.class))
		{
			JPanel header = (JPanel) section.getComponent(0);
			if (title.equals(((JLabel) header.getComponent(0)).getText()))
			{
				if (section.getComponent(1).isVisible())
				{
					return section;
				}
				header.dispatchEvent(new java.awt.event.MouseEvent(header, java.awt.event.MouseEvent.MOUSE_CLICKED,
					0, 0, 5, 5, 1, false, java.awt.event.MouseEvent.BUTTON1));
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
}
