package com.fieldguide;

import static com.fieldguide.FieldGuidePanelTest.click;
import static com.fieldguide.FieldGuidePanelTest.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.CurrencyShops.Reward;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.junit.BeforeClass;
import org.junit.Test;

public class CurrencyShopsTest
{
	private static GuideData data;
	private final Pages.Context context = mock(Pages.Context.class);
	private final List<Ref> opened = new ArrayList<>();

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	private CurrencyShops setup()
	{
		when(context.access()).thenReturn(Access.NONE);
		when(context.members()).thenReturn(true);
		when(context.rowsPerPage()).thenReturn(5);
		return new CurrencyShops(data, context, opened::add);
	}

	@Test
	public void discountedOffersUseOneRowAndThePriceForThisAccount()
	{
		CurrencyShops shops = setup();
		int sticks = data.itemForId(6306);
		assertTrue(shops.stock(data.itemForId(995)).isEmpty());
		assertEquals(23, shops.stock(sticks).size());
		List<Reward> rows = shops.rewards(sticks);
		assertTrue(shops.within(rows, "100").isEmpty());
		when(context.access()).thenReturn(Access.load("q=;s=;v=3577"));
		List<Reward> discounted = shops.within(shops.rewards(sticks), "100");
		assertEquals(4, discounted.size());
		assertTrue(discounted.stream().allMatch(r -> r.offer.discounted && r.offer.price == 100));
	}

	@Test
	public void budgetExcludesUnverifiedLockedAndMembersOnlyRewards()
	{
		CurrencyShops shops = setup();
		List<Reward> pearls = shops.rewards(data.itemForId(22820));
		assertTrue(pearls.stream().anyMatch(r -> r.offer.status == Access.Status.UNKNOWN));
		assertTrue(shops.within(pearls, "10,000").stream().allMatch(r -> r.offer.status == Access.Status.OPEN));
		when(context.access()).thenReturn(Access.load("q=;s=WOODCUTTING:98;v="));
		List<Reward> bark = shops.rewards(data.itemForId(28134));
		assertTrue(bark.stream().anyMatch(r -> r.offer.status == Access.Status.LOCKED));
		assertTrue(shops.within(bark, "10,000").stream().allMatch(r -> r.offer.status == Access.Status.OPEN));
		assertEquals(1, shops.within(bark, "0").size());
		assertTrue(shops.within(bark, "-1").isEmpty());
		when(context.members()).thenReturn(false);
		assertTrue(shops.within(pearls, "10,000").isEmpty());
		assertEquals(9, shops.within(pearls, "").size());
	}

	@Test
	public void membersRewardsRequireConfirmedMembershipForNumericBudgets()
	{
		CurrencyShops shops = setup();
		List<Reward> marks = shops.rewards(data.itemForId(11849));
		assertTrue(shops.within(marks, "35").stream().anyMatch(r -> r.stock.item == data.itemForId(11850)));
		when(context.members()).thenReturn(null);
		assertTrue(shops.within(marks, "35").isEmpty());
		assertEquals(marks, shops.within(marks, ""));
	}

	@Test
	public void spendSectionOpensOnlyOnRequestAndLinksToTheRewardAndShopkeeper() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			CurrencyShops shops = setup();
			Section.Group group = new Section.Group();
			assertFalse(shops.panel(data.itemForId(1333), group).isVisible());
			Section<Reward> list = shops.panel(data.itemForId(11849), group);
			assertFalse(list.isOpen());
			list.jump();
			assertTrue(says(list, "Page 1 of 2"));
			JTextField budget = find(list, JTextField.class).get(0);
			budget.setText("40");
			assertEquals(5, find(list, Ui.Row.class).size());
			assertTrue(says(list, "Graceful hood"));
			assertFalse(says(list, "Graceful legs"));
			click(find(list, Ui.Row.class).get(0));
			assertFalse(opened.get(0).npc);
			assertEquals("Amylase pack", data.items[opened.get(0).index].name);
			click(find(list, JLabel.class).stream().filter(l -> "Grace's Graceful Clothing".equals(l.getText()))
				.findFirst().orElseThrow());
			assertEquals(2, opened.size());
			assertTrue(opened.get(1).npc);
			budget.setText("4,0");
			assertTrue(says(list, "Enter a whole number"));
			budget.setText("9");
			assertTrue(says(list, "No open offers"));
			Section.Group back = group.again();
			shops.panel(data.itemForId(1333), back);
			Section<Reward> restored = shops.panel(data.itemForId(11849), back);
			assertTrue(restored.isVisible() && restored.isOpen());
			assertEquals("9", find(restored, JTextField.class).get(0).getText());
			assertTrue(says(restored, "No open offers"));
			budget.setText("");
			assertTrue(says(list, "Page 1 of 2"));
		});
	}

	private static boolean says(Section<?> list, String text)
	{
		return find(list, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains(text));
	}
}
