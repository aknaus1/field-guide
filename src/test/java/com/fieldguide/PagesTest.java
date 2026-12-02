package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.google.gson.Gson;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import net.runelite.api.coords.WorldPoint;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.game.ItemManager;
import net.runelite.client.ui.components.IconTextField;
import net.runelite.client.util.AsyncBufferedImage;
import org.junit.BeforeClass;
import org.junit.Test;

/** Builds pages from the real snapshot, so data edge cases surface as exceptions here and not in the client. */
public class PagesTest
{
	private static final int ROWS = 10;
	private static GuideData data;
	private static ItemManager itemManager;
	private static Pages pages;
	private static Pages offline;
	private static final List<GuideData.Ref> opened = new ArrayList<>();
	private static final FakeRouter router = new FakeRouter(true);

	/** A logged-in account whose membership the test sets. */
	private static final class FakeContext implements Pages.Context
	{
		Boolean members = true;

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
			return ROWS;
		}

		boolean flipProfit = true;
		boolean alchProfit = true;

		@Override
		public boolean flipProfit()
		{
			return flipProfit;
		}

		@Override
		public boolean alchProfit()
		{
			return alchProfit;
		}

		/** Prices by game id besides the whip's; answered later, as the client does, while {@code later} is set. */
		final java.util.Map<Integer, Long> prices = new java.util.HashMap<>();
		List<Runnable> later;

		@Override
		public void gePrice(int itemId, LongConsumer price)
		{
			long value = itemId == 4151 ? 1_500_000 : prices.getOrDefault(itemId, 0L);
			if (later != null)
			{
				later.add(() -> price.accept(value));
			}
			else
			{
				price.accept(value);
			}
		}

		boolean bestSetup;
		final List<String> bestSetups = new ArrayList<>();

		@Override
		public boolean bestSetupInstalled()
		{
			return bestSetup;
		}

		@Override
		public void bestSetup(int npcId, String name, int level)
		{
			bestSetups.add(npcId + " " + name + " " + level);
		}
	}

	private static final FakeContext CONTEXT = new FakeContext();

	/** Answers every query at once: the travel time is the target's x coordinate in ticks. */
	private static final class FakeRouter implements Routing.Router
	{
		final boolean on;
		/** Shortest Path is on; {@code on} adds being logged in. */
		boolean installed;
		final List<Object> routed = new ArrayList<>();
		int measured;

		FakeRouter(boolean on)
		{
			this.on = on;
			installed = on;
		}

		@Override
		public boolean canMeasure()
		{
			return on;
		}

		@Override
		public boolean canRoute()
		{
			return on;
		}

		@Override
		public boolean installed()
		{
			return installed;
		}

		@Override
		public void route(Object target)
		{
			routed.add(target);
		}

		@Override
		public void clear()
		{
		}

		@Override
		public void measure(Object target, Consumer<Routing.Result> result)
		{
			measured++;
			WorldPoint point = target instanceof WorldPoint ? (WorldPoint) target
				: ((Collection<?>) target).stream().map(WorldPoint.class::cast).findFirst().orElseThrow();
			result.accept(new Routing.Result(true, point.getX(), "TARGET_REACHED"));
		}

		@Override
		public void forget()
		{
		}
	}

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
		itemManager = mock(ItemManager.class);
		ClientThread clientThread = mock(ClientThread.class);
		when(itemManager.getImage(anyInt()))
			.thenAnswer(i -> new AsyncBufferedImage(clientThread, 36, 32, BufferedImage.TYPE_INT_ARGB));
		pages = new Pages(data, itemManager, router, opened::add, CONTEXT);
		offline = new Pages(data, itemManager, new FakeRouter(false), opened::add, CONTEXT);
	}

	private static List<String> texts(Component component, List<String> out)
	{
		if (component instanceof JLabel)
		{
			out.add(((JLabel) component).getText());
		}
		if (component instanceof Container)
		{
			for (Component child : ((Container) component).getComponents())
			{
				texts(child, out);
			}
		}
		return out;
	}

	/** A page's text after opening each section in turn, so every section's first page of rows is built. */
	private static String pageText(boolean npc, int index)
	{
		return String.join("\n", texts(openAll(pages.page(new GuideData.Ref(npc, index))), new ArrayList<>()));
	}

	/** Opens a section by its title, as a click on its header does, unless it is open already. */
	private static Section<?> open(JPanel page, String title)
	{
		Section<?> section = section(page, title);
		if (!isOpen(section))
		{
			click(header(section));
		}
		return section;
	}

	/** Opens every section that is closed, as clicks on their headers do; then all of them are open at once. */
	private static JPanel openAll(JPanel page)
	{
		List<Section> sections = find(page, Section.class, new ArrayList<Section>());
		for (Section<?> section : sections)
		{
			if (!isOpen(section))
			{
				click(header(section));
			}
		}
		for (Section<?> section : sections)
		{
			assertTrue(!section.isVisible() || isOpen(section));
		}
		return page;
	}

	private static void click(Component target)
	{
		target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
	}

	private static boolean isOpen(Section<?> section)
	{
		return section.getComponent(1).isVisible();
	}

	@Test
	public void everyNpcPageBuilds()
	{
		for (int i = 0; i < data.npcs.length; i++)
		{
			openAll(pages.page(new GuideData.Ref(true, i)));
		}
	}

	@Test
	public void sampledItemPagesBuild()
	{
		for (int i = 0; i < data.items.length; i += 7)
		{
			openAll(pages.page(new GuideData.Ref(false, i)));
		}
	}

	@Test
	public void whipPage()
	{
		String text = pageText(false, data.itemForId(4151));
		assertTrue(text, text.contains("Abyssal whip"));
		assertTrue(text, text.contains("120,001 gp"));
		assertTrue(text, text.contains("+82"));
		assertTrue(text, text.contains("GE price") && text.contains("1,500,000 gp"));
		assertEquals("4", count(pages.page(new GuideData.Ref(false, data.itemForId(4151))), "Dropped by"));
	}

	@Test
	public void topSectionStartsOpenAndEachOpensOnItsOwn()
	{
		Pages fresh = new Pages(data, itemManager, router, opened::add, CONTEXT);
		GuideData.Ref ref = new GuideData.Ref(false, data.itemForId(2347));
		JPanel hammer = fresh.page(ref);
		Section<?> shops = section(hammer, "Shops");
		Section<?> usedIn = section(hammer, "Used in");
		assertTrue(isOpen(shops));
		assertFalse(isOpen(usedIn));
		// A closed section builds no rows but still shows its count; an empty one is left out.
		assertTrue(find(section(hammer, "Dropped by"), Ui.Row.class, new ArrayList<>()).isEmpty());
		assertEquals("38", count(hammer, "Dropped by"));
		assertEquals(List.of("Shops", "Used in", "Dropped by"), titles(hammer));

		// Opening another section leaves the open one open; closing one leaves the others.
		open(hammer, "Used in");
		assertTrue(isOpen(shops));
		assertTrue(isOpen(usedIn));
		open(hammer, "Dropped by");
		assertTrue(isOpen(shops) && isOpen(usedIn) && isOpen(section(hammer, "Dropped by")));
		click(header(shops));
		assertFalse(isOpen(shops));
		assertTrue(isOpen(usedIn) && isOpen(section(hammer, "Dropped by")));

		// Built again for the same visit (a setting changed), the page keeps its open sections.
		JPanel rebuilt = fresh.page(ref);
		assertFalse(isOpen(section(rebuilt, "Shops")));
		assertTrue(isOpen(section(rebuilt, "Used in")) && isOpen(section(rebuilt, "Dropped by")));
		JPanel again = fresh.page(new GuideData.Ref(false, data.itemForId(2347)));
		assertTrue(isOpen(section(again, "Shops")));
		assertFalse(isOpen(section(again, "Used in")));
		click(header(section(again, "Shops")));
		assertFalse(isOpen(section(again, "Shops")));

		// A section with a single row, or one block such as a stats table, starts open, and its header closes it too.
		// It doesn't count as the top section: the first with more rows still starts open, and the rest closed.
		GuideData.Ref staffRef = new GuideData.Ref(false, data.itemForId(1391));
		JPanel staff = fresh.page(staffRef);
		Section<?> madeBy = section(staff, "Made by");
		assertEquals("1", count(staff, "Made by"));
		assertTrue(isOpen(madeBy) && isOpen(section(staff, "Equipment bonuses")));
		assertTrue(isOpen(section(staff, "Shops")));
		assertFalse(isOpen(section(staff, "Used in")));
		assertEquals(3, header(madeBy).getComponentCount());
		click(header(madeBy));
		assertFalse(isOpen(madeBy));
		click(header(section(staff, "Equipment bonuses")));
		assertFalse(isOpen(section(staff, "Equipment bonuses")));
		// Built again for the same visit, the closed ones stay closed; a new visit opens them again.
		JPanel staffAgain = fresh.page(staffRef);
		assertFalse(isOpen(section(staffAgain, "Made by")) || isOpen(section(staffAgain, "Equipment bonuses")));
		assertTrue(isOpen(section(staffAgain, "Shops")));
		click(header(section(staffAgain, "Made by")));
		assertTrue(isOpen(section(staffAgain, "Made by")));
		JPanel staffNew = fresh.page(new GuideData.Ref(false, data.itemForId(1391)));
		assertTrue(isOpen(section(staffNew, "Made by")) && isOpen(section(staffNew, "Equipment bonuses")));

		// Single-row sections come first, under the header card; the rest keep page order.
		assertEquals(List.of("Equipment bonuses", "Made by", "Shops", "Used in", "Dropped by"), titles(staff));
		assertEquals(List.of("Uses", "Used in", "Shops", "Dropped by"),
			titles(fresh.page(new GuideData.Ref(false, data.itemForId(6571)))));
	}

	@Test
	public void usesSummaryShowsOnlyWhatStandsOut()
	{
		Pages fresh = new Pages(data, itemManager, router, opened::add, CONTEXT);
		// Used in already lists a saw's and a hammer's recipes, and Shops where to buy a hammer, so neither has a Uses
		// section; nor has a book with nothing to say.
		for (int id : new int[]{8794, 2347, 24051})
		{
			assertFalse(titles(fresh.page(new GuideData.Ref(false, data.itemForId(id)))).contains("Uses"));
		}
		// Curated lines lead the air rune's Uses, less the one Made by already covers.
		String rune = String.join("\n", texts(section(fresh.page(new GuideData.Ref(false, data.itemForId(556))),
			"Uses"), new ArrayList<>()));
		assertTrue(rune, rune.contains("Spells</font>: Used by every elemental combat spell"));
		assertFalse(rune, rune.contains("Runecraft</font>"));

		// The whip alchs for far less than its GE price, so it gets no alch row.
		String whip = String.join("\n", texts(section(fresh.page(new GuideData.Ref(false, data.itemForId(4151))),
			"Uses"), new ArrayList<>()));
		assertFalse(whip, whip.contains("High alch"));

		// A rune platebody under its alch value gets the profit row once the price comes in.
		int plate = data.itemForId(1127);
		CONTEXT.prices.put(1127, data.items[plate].highAlch - 1000L);
		CONTEXT.later = new ArrayList<>();
		try
		{
			Section<?> uses = section(fresh.page(new GuideData.Ref(false, plate)), "Uses");
			int before = find(uses, Ui.Row.class, new ArrayList<>()).size();
			CONTEXT.later.forEach(Runnable::run);
			List<Ui.Row> rows = find(uses, Ui.Row.class, new ArrayList<>());
			assertEquals(before + 1, rows.size());
			String text = String.join("\n", texts(rows.get(rows.size() - 1), new ArrayList<>()));
			assertTrue(text, text.contains("1,760 gp more than selling on the GE (nature rune not counted)"));

			// Show alch profit off: the price still comes in, but no row follows it.
			CONTEXT.alchProfit = false;
			CONTEXT.later.clear();
			Section<?> off = section(fresh.page(new GuideData.Ref(false, plate)), "Uses");
			CONTEXT.later.forEach(Runnable::run);
			assertFalse(String.join("\n", texts(off, new ArrayList<>())).contains("more than selling on the GE"));
		}
		finally
		{
			CONTEXT.alchProfit = true;
			CONTEXT.later = null;
			CONTEXT.prices.remove(1127);
		}
	}

	/** The titles of a page's sections, in order; every part of the page is shown, so none leaves a gap. */
	private static List<String> titles(JPanel page)
	{
		List<String> titles = new ArrayList<>();
		for (Component part : page.getComponents())
		{
			assertTrue(part.isVisible());
			if (part instanceof Section)
			{
				titles.add(((JLabel) header((Section<?>) part).getComponent(0)).getText());
			}
		}
		return titles;
	}

	@Test
	public void monsterPagesShowCombatStats()
	{
		int vorkath = -1;
		for (int i = 0; i < data.npcs.length && vorkath < 0; i++)
		{
			if ("Vorkath".equals(data.npcs[i].page) && !data.npcs[i].isOther())
			{
				vorkath = i;
			}
		}
		JPanel page = pages.page(new GuideData.Ref(true, vorkath));
		Section<?> stats = section(page, "Combat stats");
		assertTrue(isOpen(stats));
		List<JComboBox> versions = find(stats, JComboBox.class, new ArrayList<JComboBox>());
		if (!versions.isEmpty())
		{
			versions.get(0).setSelectedItem("Post-quest");
		}
		String text = String.join("\n", texts(stats, new ArrayList<>()));
		assertTrue(text, text.contains("732") && text.contains("750") && text.contains("+240"));
		assertTrue(text, text.contains("Fire 40%") && text.contains("7 × 7"));
		// Immunities and attack styles are chips, one label each.
		assertTrue(text, text.contains("Immune to\nPoison\nVenom\nCannons\nThralls"));
		assertTrue(text, text.contains("Style\nSlash\nMagic\nRanged\nDragonfire"));
		assertTrue(text, text.contains("Aggressive stats") && text.contains("Defensive stats") && text.contains("lowest"));
		assertTrue(text, text.contains("Dragonfire Bomb/Special"));
		assertFalse(text.contains("Best setup"));

		// The level tiles are its short view, under the header; the rest of the card is below them.
		String brief = String.join("\n", texts(stats.getComponent(0), new ArrayList<>()));
		assertTrue(brief, brief.contains("732") && brief.contains("750"));
		assertFalse(brief, brief.contains("Defensive stats") || brief.contains("Max hit"));
		assertTrue(String.join("\n", texts(stats.getComponent(1), new ArrayList<>())).contains("Defensive stats"));

		// Its header closes it, drop-down and all, like any other section, and the tiles stay in view.
		click(header(stats));
		assertFalse(isOpen(stats));
		assertTrue(stats.getComponent(0).isVisible());
		brief = String.join("\n", texts(stats.getComponent(0), new ArrayList<>()));
		assertTrue(brief, brief.contains("732") && brief.contains("750"));
		if (!versions.isEmpty())
		{
			// Picking another version changes the tiles shown, open or closed.
			versions.get(0).setSelectedIndex(0);
			assertFalse(brief.equals(String.join("\n", texts(stats.getComponent(0), new ArrayList<>()))));
			versions.get(0).setSelectedItem("Post-quest");
		}
		click(header(stats));
		assertTrue(isOpen(stats));
		String reopened = String.join("\n", texts(stats, new ArrayList<>()));
		assertTrue(reopened, reopened.contains("Defensive stats") && reopened.contains("732"));
		assertEquals(versions.size(), find(stats, JComboBox.class, new ArrayList<JComboBox>()).size());

		// With Best Gear Setup on, the section offers it for the version shown.
		CONTEXT.bestSetup = true;
		try
		{
			Section<?> again = section(pages.page(new GuideData.Ref(true, vorkath)), "Combat stats");
			List<JComboBox> picks = find(again, JComboBox.class, new ArrayList<JComboBox>());
			if (!picks.isEmpty())
			{
				picks.get(0).setSelectedItem("Post-quest");
			}
			Ui.Flat best = find(again, Ui.Flat.class, new ArrayList<Ui.Flat>()).stream()
				.filter(b -> "Best setup".equals(b.getText())).findFirst().orElseThrow();
			click(best);
			assertEquals(List.of("8059 Vorkath 732"), CONTEXT.bestSetups);
		}
		finally
		{
			CONTEXT.bestSetup = false;
			CONTEXT.bestSetups.clear();
		}
	}

	@Test
	public void gatheringShowsHowItemsAreGatheredAndWhatSourcesGive()
	{
		JPanel lobster = pages.page(new GuideData.Ref(false, data.itemForId(377)));
		Section<?> fished = open(lobster, "Gathering");
		String text = String.join("\n", texts(fished, new ArrayList<>()));
		assertTrue(text, text.contains("Fishing spot (cage, harpoon)"));
		assertTrue(text, text.contains("Lobster pot (Cage) · Fishing 40 · 90 xp"));
		assertEquals(1, routeControls(fished));

		int swift = -1;
		for (int i = 0; i < data.npcs.length && swift < 0; i++)
		{
			if ("Crimson swift".equals(data.npcs[i].page))
			{
				swift = i;
			}
		}
		Section<?> caught = section(pages.page(new GuideData.Ref(true, swift)), "Gathering");
		String swiftText = String.join("\n", texts(caught, new ArrayList<>()));
		assertTrue(swiftText, swiftText.contains("Bird snare · Hunter 1 · 34 xp"));
		assertTrue(swiftText, swiftText.contains("Red feather"));
	}

	@Test
	public void recipeRowsShowProfitOnceThePricesAnswerAndTheLevelsTheAccountLacks()
	{
		int potion = data.itemForId(139);
		CONTEXT.prices.put(139, 12_000L);
		CONTEXT.prices.put(99, 9_000L);
		CONTEXT.prices.put(231, 300L);
		CONTEXT.later = new ArrayList<>();
		try
		{
			CONTEXT.access = Access.load("q=;s=HERBLORE:30;v=");
			JPanel page = pages.page(new GuideData.Ref(false, potion));
			String waiting = String.join("\n", texts(section(page, "Made by"), new ArrayList<>()));
			assertTrue(waiting, waiting.contains("GE prices…"));
			assertTrue(waiting, waiting.contains("Needs 38 Herblore (boostable)"));
			CONTEXT.later.forEach(Runnable::run);
			String text = String.join("\n", texts(section(page, "Made by"), new ArrayList<>()));
			// 9,000 + 300 against 12,000 less the 2% GE tax (11,760), over 87.5 xp.
			assertTrue(text, text.contains("Cost 9,300 gp") && text.contains("Profit +2,460 gp") && text.contains("28 gp/xp"));
			assertFalse(text, text.contains("GE prices…"));
			// Rows built again on the same page (a filter, a page turn) fill from the prices already got.
			int asked = CONTEXT.later.size();
			section(page, "Made by").refill();
			assertEquals(asked, CONTEXT.later.size());
			assertFalse(String.join("\n", texts(section(page, "Made by"), new ArrayList<>())).contains("GE prices…"));

			CONTEXT.later = null;
			CONTEXT.access = Access.load("q=;s=HERBLORE:38;v=");
			assertFalse(pageText(false, potion).contains("Needs"));
			CONTEXT.access = Access.NONE;
			assertFalse("Never claims a level is short while levels aren't known", pageText(false, potion).contains("Needs"));

			CONTEXT.access = Access.load("q=;s=FISHING:30;v=");
			String lobster = String.join("\n", texts(open(pages.page(new GuideData.Ref(false, data.itemForId(377))),
				"Gathering"), new ArrayList<>()));
			assertTrue(lobster, lobster.contains("Needs 40 Fishing"));

			// Bronze bar's Used in can hide what Smithing 5 can't make; unknown levels keep their rows.
			CONTEXT.access = Access.load("q=;s=SMITHING:5;v=");
			JPanel bar = pages.page(new GuideData.Ref(false, data.itemForId(2349)));
			Section<?> usedIn = open(bar, "Used in");
			int all = Integer.parseInt(count(bar, "Used in"));
			JComboBox<?> only = find(usedIn, JComboBox.class, new ArrayList<JComboBox>()).get(0);
			assertEquals("Only levels I have", only.getItemAt(1));
			only.setSelectedIndex(1);
			int can = Integer.parseInt(count(bar, "Used in"));
			assertTrue(can + " of " + all, can > 0 && can < all);
			assertFalse(String.join("\n", texts(usedIn, new ArrayList<>())).contains("Needs"));
		}
		finally
		{
			CONTEXT.later = null;
			CONTEXT.prices.clear();
			CONTEXT.access = Access.NONE;
		}
	}

	@Test
	public void aPriceNotKnownYetIsAskedAgain()
	{
		try
		{
			// The potion itself has no price yet, as before RuneLite's prices load.
			CONTEXT.prices.put(99, 9_000L);
			CONTEXT.prices.put(231, 300L);
			JPanel page = pages.page(new GuideData.Ref(false, data.itemForId(139)));
			Section<?> madeBy = section(page, "Made by");
			String before = String.join("\n", texts(madeBy, new ArrayList<>()));
			assertTrue(before, before.contains("No GE price") && !before.contains("Profit"));
			CONTEXT.prices.put(139, 12_000L);
			madeBy.refill();
			String after = String.join("\n", texts(madeBy, new ArrayList<>()));
			assertTrue(after, after.contains("Profit +2,460 gp"));
		}
		finally
		{
			CONTEXT.prices.clear();
		}
	}

	@Test
	public void pagesNoteTheSkillsTheyCheck()
	{
		try
		{
			CONTEXT.access = Access.load("q=;s=HERBLORE:30;v=");
			pages.page(new GuideData.Ref(false, data.itemForId(139)));
			assertTrue(pages.checked(java.util.Set.of("HERBLORE", "ATTACK")));
			assertFalse(pages.checked(java.util.Set.of("WOODCUTTING")));
			int goblin = 0;
			while (!"Goblin".equals(data.npcs[goblin].page))
			{
				goblin++;
			}
			openAll(pages.page(new GuideData.Ref(true, goblin)));
			assertFalse("A page with no level checks", pages.checked(java.util.Set.of("HERBLORE")));
			// A shop whose stock needs 40 Ranged, on its owner's page.
			assertEquals("skill", data.reqs[data.shops[0].req[0]].kind);
			pages.page(new GuideData.Ref(true, data.shops[0].owner));
			assertTrue(pages.checked(java.util.Set.of(data.reqs[data.shops[0].req[0]].skill)));
		}
		finally
		{
			CONTEXT.access = Access.NONE;
		}
	}

	@Test
	public void loggedOutRouteButtonsShowGreyed()
	{
		FakeRouter loggedOut = new FakeRouter(false);
		loggedOut.installed = true;
		JPanel hammer = new Pages(data, itemManager, loggedOut, opened::add, CONTEXT)
			.page(new GuideData.Ref(false, data.itemForId(2347)));
		List<Ui.Flat> buttons = find(hammer, Ui.Flat.class, new ArrayList<Ui.Flat>()).stream()
			.filter(b -> b.getText().startsWith("Path to closest") || b.getText().startsWith("Clear path"))
			.collect(java.util.stream.Collectors.toList());
		assertEquals(2, buttons.size());
		assertTrue(buttons.stream().noneMatch(JLabel::isEnabled));
		click(buttons.get(0));
		assertTrue(loggedOut.routed.isEmpty());
	}

	@Test
	public void longListsAreCapped()
	{
		JPanel coins = pages.page(new GuideData.Ref(false, data.itemForId(995)));
		open(coins, "Dropped by");
		String text = String.join("\n", texts(coins, new ArrayList<>()));
		assertEquals("2,039", count(coins, "Dropped by"));
		assertTrue(text, text.contains("Page 1 of 204"));
		JLabel next = find(section(coins, "Dropped by"), JLabel.class, new ArrayList<>()).stream()
			.filter(l -> l.getText().startsWith("Next")).findFirst().orElseThrow();
		click(next);
		assertTrue(texts(coins, new ArrayList<>()).contains("Page 2 of 204"));
	}

	@Test
	public void npcDropsFilterByVersion()
	{
		int goblin = -1;
		for (int i = 0; i < data.npcs.length && goblin < 0; i++)
		{
			if ("Goblin".equals(data.npcs[i].page))
			{
				goblin = i;
			}
		}
		String text = pageText(true, goblin);
		// The first version is shown, with the rows that apply to every version.
		assertEquals("24", count(pages.page(new GuideData.Ref(true, goblin)), "Drops"));
		assertTrue(text, text.contains("Drops: Drop table 1, Drop table 2"));
		// Lumbridge has 121 goblin spawns in the Wiki's location table.
		assertTrue(text, text.contains("121 spawns · Misthalin"));
	}

	private static <T extends Component> List<T> find(Component component, Class<T> type, List<T> out)
	{
		if (type.isInstance(component))
		{
			out.add(type.cast(component));
		}
		if (component instanceof Container)
		{
			for (Component child : ((Container) component).getComponents())
			{
				find(child, type, out);
			}
		}
		return out;
	}

	/** The travel times shown, in seconds, in page order. */
	private static List<Integer> travelSeconds(JPanel page)
	{
		List<Integer> seconds = new ArrayList<>();
		for (JLabel label : find(page, JLabel.class, new ArrayList<>()))
		{
			String text = label.getText();
			if (label.getClass().getSimpleName().equals("Distance") && text.endsWith("s"))
			{
				String[] parts = text.replace("s", "").split("m ");
				seconds.add(parts.length == 1 ? Integer.parseInt(parts[0])
					: Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]));
			}
		}
		return seconds;
	}

	@Test
	public void shopsSortByTravelTime()
	{
		int before = router.measured;
		JPanel hammer = pages.page(new GuideData.Ref(false, data.itemForId(2347)));
		open(hammer, "Shops");
		assertTrue(router.measured - before > 40);
		JComboBox<?> sort = find(hammer, JComboBox.class, new ArrayList<>()).get(0);
		assertEquals("By travel time", sort.getItemAt(1));
		List<Integer> byPrice = travelSeconds(hammer);
		sort.setSelectedIndex(1);
		List<Integer> byDistance = travelSeconds(hammer);
		assertEquals(ROWS, byDistance.size());
		List<Integer> sorted = new ArrayList<>(byDistance);
		sorted.sort(null);
		assertEquals(sorted, byDistance);
		assertTrue(!byPrice.equals(byDistance));

		List<String> texts = texts(hammer, new ArrayList<>());
		assertTrue(texts.contains("Path to closest"));
		assertEquals(ROWS, routeControls(hammer));
	}

	@Test
	public void withoutShortestPathThereAreNoDistancesOrRoutes()
	{
		JPanel hammer = offline.page(new GuideData.Ref(false, data.itemForId(2347)));
		open(hammer, "Shops");
		// Shops sort by price alone: no drop-down offers travel time.
		for (JComboBox<?> combo : find(hammer, JComboBox.class, new ArrayList<JComboBox>()))
		{
			for (int i = 0; i < combo.getItemCount(); i++)
			{
				assertFalse("By travel time".equals(combo.getItemAt(i)));
			}
		}
		List<String> texts = texts(hammer, new ArrayList<>());
		assertFalse(texts.contains("Path to closest"));
		assertEquals(0, routeControls(hammer));
		assertTrue(travelSeconds(hammer).isEmpty());
	}

	/** How many rows offer to set the route: their travel-time control says so and shows the arrowhead. */
	private static long routeControls(JPanel page)
	{
		return find(page, JLabel.class, new ArrayList<>()).stream()
			.filter(l -> l.getIcon() == Ui.ROUTE && String.valueOf(l.getToolTipText()).contains("route destination"))
			.count();
	}

	/** A section's header count, found by its title. */
	private static String count(JPanel page, String title)
	{
		JPanel header = header(section(page, title));
		return ((JLabel) header.getComponent(1)).getText();
	}

	private static Section<?> section(JPanel page, String title)
	{
		for (Section<?> section : find(page, Section.class, new ArrayList<Section>()))
		{
			JPanel header = header(section);
			if (title.equals(((JLabel) header.getComponent(0)).getText()))
			{
				return section;
			}
		}
		throw new AssertionError("No section " + title);
	}

	@Test
	public void filterAndRegionNarrowTheRows() throws Exception
	{
		// The filter box, like every Swing control, belongs on the EDT.
		SwingUtilities.invokeAndWait(() ->
		{
			JPanel hammer = pages.page(new GuideData.Ref(false, data.itemForId(2347)));
			Section<?> usedIn = open(hammer, "Used in");
			find(usedIn, IconTextField.class, new ArrayList<>()).get(0).setText("ARROWTIPS");
			String count = count(hammer, "Used in");
			assertTrue(count, count.matches("[0-9,]+ of 960"));
			assertTrue(texts(usedIn, new ArrayList<>()).stream().allMatch(t -> !t.startsWith("Page ") || t.startsWith("Page 1 ")));

			Section<?> shops = open(hammer, "Shops");
			String all = count(hammer, "Shops");
			JComboBox<?> region = find(shops, JComboBox.class, new ArrayList<JComboBox>()).get(1);
			assertEquals(Pages.ALL_REGIONS, region.getItemAt(0));
			region.setSelectedItem("Misthalin");
			assertTrue(Integer.parseInt(count(hammer, "Shops")) < Integer.parseInt(all));
		});
	}

	@Test
	public void membersRowsFadeOnlyForFreePlayers()
	{
		CONTEXT.members = false;
		JPanel f2p = openAll(pages.page(new GuideData.Ref(false, data.itemForId(2347))));
		CONTEXT.members = null;
		JPanel unknown = openAll(pages.page(new GuideData.Ref(false, data.itemForId(2347))));
		CONTEXT.members = true;
		assertTrue(find(f2p, Ui.Row.class, new ArrayList<>()).stream().anyMatch(r -> "Members only".equals(r.getToolTipText())));
		assertTrue(find(unknown, Ui.Row.class, new ArrayList<>()).stream().noneMatch(r -> "Members only".equals(r.getToolTipText())));
	}

	@Test
	public void wikiAddresses()
	{
		assertEquals("https://oldschool.runescape.wiki/w/Abyssal_whip", Pages.wikiUrl("Abyssal whip", null));
		assertEquals("https://oldschool.runescape.wiki/w/Rune_scimitar#Cracked_%28broken%29",
			Pages.wikiUrl("Rune scimitar", "Cracked (broken)"));
		assertEquals("https://oldschool.runescape.wiki/w/Tome_of_fire/Uncharged",
			Pages.wikiUrl("Tome of fire/Uncharged", null));
	}

	@Test
	public void formatting()
	{
		assertEquals("1,234", Ui.num(1234));
		assertEquals("2", Ui.qty(2.0));
		assertEquals("1.33", Ui.qty(1.33));
		assertEquals("\u221E", Ui.stock(GuideData.INFINITE));
		assertEquals("?", Ui.stock(GuideData.UNKNOWN));
		assertEquals("?", Ui.dropQty(0, 0));
		assertEquals("5", Ui.dropQty(5, 5));
		assertEquals("5\u201315", Ui.dropQty(5, 15));
		assertEquals("45s", Ui.travel(75));
		assertEquals("2m 05s", Ui.travel(208));
		assertEquals("a &amp; &lt;b&gt;", Ui.esc("a & <b>"));
	}
	@Test
	public void shopRowsShowTheAccountsPriceAndWhatItStillNeeds()
	{
		int gloves = data.itemForId(7462);
		try
		{
			CONTEXT.access = Access.NONE;
			assertTrue(pageText(false, gloves).contains("Log in to check: Recipe for Disaster"));
			CONTEXT.access = Access.load("q=RECIPE_FOR_DISASTER__ANOTHER_COOKS_QUEST;s=;v=");
			assertTrue(pageText(false, gloves).contains("Needs Recipe for Disaster"));
			CONTEXT.access = Access.load("q=RECIPE_FOR_DISASTER,RECIPE_FOR_DISASTER__ANOTHER_COOKS_QUEST;s=;v=4538");
			String page = pageText(false, gloves);
			assertTrue(page, page.contains("104,000"));
			assertTrue(page, page.contains("Discount: Lumbridge &amp; Draynor elite diary"));
		}
		finally
		{
			CONTEXT.access = Access.NONE;
		}
	}

	@Test
	public void shopRowsShowHowFarToBuyDownToFlipOnTheGe()
	{
		// A steel axe at 210 gp on the GE, 206 after tax; the shops sell it for 200 at 2% (Bob's) or 1% per unit.
		int axe = data.itemForId(1353);
		assertFalse(pageText(false, axe).contains("Flip:"));
		CONTEXT.prices.put(1353, 210L);
		CONTEXT.later = new ArrayList<>();
		try
		{
			JPanel page = pages.page(new GuideData.Ref(false, axe));
			Section<?> shops = open(page, "Shops");
			assertFalse(String.join("\n", texts(shops, new ArrayList<>())).contains("Flip:"));
			CONTEXT.later.forEach(Runnable::run);
			String text = String.join("\n", texts(shops, new ArrayList<>()));
			assertTrue(text, text.contains("Flip: buy down to 1 left, +8 gp"));
			assertTrue(text, text.contains("Flip: buy all 3, +12 gp"));
			// The 300 gp Armoury and the 640 gp shop make nothing.
			assertEquals(text, 3, text.split("Flip:", -1).length - 1);

			// Show flip profit off: no flip lines, even once the price is in.
			CONTEXT.flipProfit = false;
			CONTEXT.later.clear();
			Section<?> off = open(pages.page(new GuideData.Ref(false, axe)), "Shops");
			CONTEXT.later.forEach(Runnable::run);
			assertFalse(String.join("\n", texts(off, new ArrayList<>())).contains("Flip:"));
		}
		finally
		{
			CONTEXT.flipProfit = true;
			CONTEXT.later = null;
			CONTEXT.prices.remove(1353);
		}
	}

	@Test
	public void moneyMakersLoadThenListTheBestAndKeepTheirMode()
	{
		// Only the steel axe (and the whip) has a price: three shops sell axes for 200 against 206 after tax.
		CONTEXT.prices.put(1353, 210L);
		CONTEXT.later = new ArrayList<>();
		java.util.Set<String> closed = new java.util.HashSet<>();
		try
		{
			JComponent list = pages.moneyMakers(closed);
			String loading = String.join("|", texts(list, new ArrayList<>()));
			assertTrue(loading, loading.contains("Loading prices…") && loading.contains("Buy from a shop, sell on the GE"));
			new ArrayList<>(CONTEXT.later).forEach(Runnable::run);
			String text = String.join("|", texts(list, new ArrayList<>()));
			assertEquals(text, 3, text.split("Steel axe\\|\\+6 gp\\|", -1).length - 1);
			assertFalse(text, text.contains("Loading"));
			// A shop's name opens its keeper's page, not the item's.
			JLabel bob = find(list, JLabel.class, new ArrayList<>()).stream()
				.filter(l -> l.getText().startsWith("Bob's Brilliant Axes")).findFirst().orElseThrow(AssertionError::new);
			GuideData.Shop shop = java.util.Arrays.stream(data.shops).filter(s -> s.name.equals(bob.getText()))
				.findFirst().orElseThrow(AssertionError::new);
			int before = opened.size();
			click(bob);
			assertEquals(before + 1, opened.size());
			assertTrue(opened.get(before).npc);
			assertEquals((int) shop.owner, opened.get(before).index);

			// Another mode loads its own prices; nothing priced alchs for more than it costs.
			CONTEXT.later.clear();
			find(list, JComboBox.class, new ArrayList<>()).get(0).setSelectedIndex(1);
			assertTrue(String.join("|", texts(list, new ArrayList<>())).contains("Loading prices…"));
			new ArrayList<>(CONTEXT.later).forEach(Runnable::run);
			assertTrue(String.join("|", texts(list, new ArrayList<>())).contains("Nothing makes a profit this way"));

			// Built again (Back to the start page), it keeps the mode, and prices it already has show at once.
			CONTEXT.later.clear();
			JComponent again = pages.moneyMakers(closed);
			assertEquals(1, find(again, JComboBox.class, new ArrayList<>()).get(0).getSelectedIndex());
			String shown = String.join("|", texts(again, new ArrayList<>()));
			assertTrue(shown, shown.contains("Nothing makes a profit this way") && !shown.contains("Loading"));
			find(again, JComboBox.class, new ArrayList<>()).get(0).setSelectedIndex(0);
			shown = String.join("|", texts(again, new ArrayList<>()));
			assertEquals(shown, 3, shown.split("Steel axe\\|\\+6 gp\\|", -1).length - 1);
			// The fresh prices for the first build, answered late, don't touch the list now shown.
			new ArrayList<>(CONTEXT.later).forEach(Runnable::run);
			assertEquals(shown, String.join("|", texts(again, new ArrayList<>())));
		}
		finally
		{
			CONTEXT.later = null;
			CONTEXT.prices.remove(1353);
		}
	}

	@Test
	public void lockedMoneyMakersSayWhatTheyNeed() throws Exception
	{
		Access none = Access.load("q=;s=;v=");
		GuideData.Stock locked = java.util.Arrays.stream(data.stock).filter(s ->
		{
			Access.Offer offer = none.offer(data, s);
			return offer.status == Access.Status.LOCKED && offer.currency >= 0
				&& "Coins".equals(data.items[offer.currency].name) && Margin.priceable(data.items[s.item])
				&& s.stock == GuideData.INFINITE;
		}).findFirst().orElseThrow(AssertionError::new);
		int id = data.items[locked.item].iconId();
		CONTEXT.prices.put(id, none.offer(data, locked).price * 10L);
		CONTEXT.access = none;
		try
		{
			SwingUtilities.invokeAndWait(() ->
			{
				JComponent list = pages.moneyMakers(new java.util.HashSet<>());
				find(list, JComboBox.class, new ArrayList<>()).get(0).setSelectedIndex(0);
				find(list, IconTextField.class, new ArrayList<>()).get(0).setText(data.items[locked.item].name);
				String text = String.join("|", texts(list, new ArrayList<>()));
				assertTrue(text, text.contains("Needs " + Ui.esc(none.offer(data, locked).reason)));
				// The profit says its unit, and is per item.
				assertTrue(text, text.matches("(?s).*\\|\\+[\\d,]+ gp\\|.*"));
				assertTrue(text, text.contains("profit per item"));

				// The filter offers shops only in the ways that have them.
				javax.swing.JTextField box = find(list, javax.swing.JTextField.class, new ArrayList<>()).get(0);
				assertEquals("Filter items or shops", box.getClientProperty("JTextField.placeholderText"));
				find(list, JComboBox.class, new ArrayList<>()).get(0).setSelectedIndex(MoneyMakers.Mode.GE_ALCH.ordinal());
				assertEquals("Filter items", box.getClientProperty("JTextField.placeholderText"));
			});
		}
		finally
		{
			CONTEXT.access = Access.NONE;
			CONTEXT.prices.remove(id);
		}
	}

	@Test
	public void aLongTitleWrapsAndAShortOneStaysOnOneLine()
	{
		int longest = 0;
		for (int i = 0; i < data.items.length; i++)
		{
			if (data.items[i].stub == 0 && data.items[i].name.length() > data.items[longest].name.length())
			{
				longest = i;
			}
		}
		String name = data.items[longest].name;
		List<String> texts = texts(pages.page(new GuideData.Ref(false, longest)), new ArrayList<>());
		assertTrue(name, texts.stream().anyMatch(t -> t.startsWith("<html>") && t.contains(Ui.esc(name))));

		List<String> whip = texts(pages.page(new GuideData.Ref(false, data.itemForId(4151))), new ArrayList<>());
		assertTrue(whip.contains("Abyssal whip"));
		assertTrue(whip.toString(), whip.contains("70 per 4 hours") && whip.contains("Members"));
	}

	@Test
	public void aSingleShopKeepsClearPathButNotClosest()
	{
		for (int i = 0; i < data.items.length; i++)
		{
			if (data.itemStock[i].length != 1)
			{
				continue;
			}
			JPanel page = pages.page(new GuideData.Ref(false, i));
			if (!titles(page).contains("Shops") || !"1".equals(count(page, "Shops")))
			{
				continue;
			}
			open(page, "Shops");
			if (routeControls(page) == 0)
			{
				continue;
			}
			// The page's other drop-downs (a Dropped by sort) don't count: the Shops section has none.
			List<String> texts = texts(page, new ArrayList<>());
			assertTrue(texts.toString(), texts.contains("Clear path"));
			assertFalse(texts.contains("Path to closest"));
			assertTrue(find(section(page, "Shops"), JComboBox.class, new ArrayList<>()).isEmpty());
			return;
		}
		throw new AssertionError("No item with one routable shop");
	}

	/** The panel's button with this tooltip. */
	private static Ui.Flat button(FieldGuidePanel panel, String tip)
	{
		return find(panel, Ui.Flat.class, new ArrayList<Ui.Flat>()).stream()
			.filter(b -> tip.equals(b.getToolTipText())).findFirst().orElseThrow(AssertionError::new);
	}

	@Test
	public void backHomeAndSearchMoveThroughTheHistory() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			FieldGuidePanel panel = new FieldGuidePanel(itemManager, router, CONTEXT);
			panel.setData(data);
			IconTextField search = find(panel, IconTextField.class, new ArrayList<>()).get(0);
			Ui.Flat back = button(panel, "Back");
			Ui.Flat forward = button(panel, "Forward");
			Ui.Flat home = button(panel, "Start page: bookmarks, recent and Money makers");
			assertFalse(back.isEnabled() || forward.isEnabled() || home.isEnabled());
			assertTrue(texts(panel, new ArrayList<>()).contains("Field Guide"));

			// The bronze bar's long Used in list, turned to its second page.
			GuideData.Ref bar = new GuideData.Ref(false, data.itemForId(2349));
			panel.open(bar);
			assertTrue(back.isEnabled() && home.isEnabled() && !forward.isEnabled());
			Section<?> usedIn = section((JPanel) find(panel, Section.class, new ArrayList<Section>()).get(0).getParent(),
				"Used in");
			if (!isOpen(usedIn))
			{
				click(header(usedIn));
			}
			click(find(usedIn, Ui.Flat.class, new ArrayList<Ui.Flat>()).stream()
				.filter(b -> "Next".equals(b.getText())).findFirst().orElseThrow(AssertionError::new));
			assertTrue(texts(usedIn, new ArrayList<>()).stream().anyMatch(t -> t.startsWith("Page 2 of ")));

			panel.open(new GuideData.Ref(false, data.itemForId(4151)));
			assertTrue(texts(panel, new ArrayList<>()).contains("Abyssal whip"));

			// Back over search results puts them away, showing the page under them.
			search.setText("goblin");
			assertTrue(texts(panel, new ArrayList<>()).contains("Results"));
			click(back);
			assertEquals("", search.getText());
			assertTrue(texts(panel, new ArrayList<>()).contains("Abyssal whip"));

			// Back to the bar: its Used in list is open at the page it was left at.
			click(back);
			List<String> barText = texts(panel, new ArrayList<>());
			assertTrue(barText.stream().anyMatch(t -> t.startsWith("Page 2 of ")));

			// Home is a visit of its own: Back returns from it, and it drops what was ahead.
			click(forward);
			assertTrue(texts(panel, new ArrayList<>()).contains("Abyssal whip"));
			click(home);
			assertTrue(texts(panel, new ArrayList<>()).contains("Field Guide"));
			assertFalse(home.isEnabled() || forward.isEnabled());
			search.setText("goblin");
			assertTrue(home.isEnabled());
			click(home);
			assertEquals("", search.getText());
			assertTrue(texts(panel, new ArrayList<>()).contains("Field Guide"));
			click(back);
			assertTrue(texts(panel, new ArrayList<>()).contains("Abyssal whip"));
			assertTrue(forward.isEnabled());
		});
	}

	@Test
	public void storePagesShowTheFlipOnEachStockRow()
	{
		int shop = -1;
		for (int s = 0; s < data.shops.length && shop < 0; s++)
		{
			shop = data.shops[s].name.startsWith("Bob's Brilliant Axes") ? s : -1;
		}
		// Bob's steel axe: 200 gp at 2% per unit, 210 on the GE; his other stock has no price here.
		CONTEXT.prices.put(1353, 210L);
		CONTEXT.later = new ArrayList<>();
		try
		{
			Section<?> stock = open(pages.page(new GuideData.Ref(true, data.shops[shop].owner)), data.shops[shop].name);
			assertFalse(String.join("\n", texts(stock, new ArrayList<>())).contains("Flip:"));
			CONTEXT.later.forEach(Runnable::run);
			String text = String.join("\n", texts(stock, new ArrayList<>()));
			assertTrue(text, text.contains("Flip: buy down to 1 left, +8 gp"));
			assertEquals(text, 1, text.split("Flip:", -1).length - 1);
			// Each row also says what Bob pays for one, under its price and above the flip.
			assertTrue(text, text.contains("Steel axe\n200 · stock 3\nBuys for 120 gp\nFlip:"));
			assertTrue(text, text.contains("Buys for 9 gp"));
		}
		finally
		{
			CONTEXT.later = null;
			CONTEXT.prices.remove(1353);
		}
	}

	/** A section's header: the first part of the block at its top, above the short view. */
	private static JPanel header(Section<?> section)
	{
		return (JPanel) ((JPanel) section.getComponent(0)).getComponent(0);
	}
}
