package com.fieldguide;

import static com.fieldguide.FieldGuidePanelTest.click;
import static com.fieldguide.FieldGuidePanelTest.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.components.IconTextField;
import org.junit.BeforeClass;
import org.junit.Test;

public class EquipmentCompareTest
{
	private static GuideData data;
	private final Pages.Context context = mock(Pages.Context.class);
	private final List<Ref> opened = new ArrayList<>();

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	@Test
	public void searchOnlyReturnsOtherItemsOfTheSameSlot()
	{
		EquipmentCompare compare = new EquipmentCompare(data, context, opened::add);
		int rune = data.itemForId(1333);
		assertEquals(data.itemForId(4587), compare.matches(rune, "dragon scimitar", 1).get(0).index);
		assertEquals(data.itemForId(1319), compare.matches(rune, "rune 2h sword", 1).get(0).index);
		assertTrue(compare.matches(rune, "amulet of strength", 5).isEmpty());
		assertFalse(compare.matches(rune, "rune scimitar", 5).stream().anyMatch(r -> r.index == rune));
	}

	@Test
	public void compareChangesAndOpenSelectedItem() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			when(context.rowsPerPage()).thenReturn(5);
			EquipmentCompare compare = new EquipmentCompare(data, context, opened::add);
			Section.Input state = new Section.Input();
			JComponent box = compare.panel(data.itemForId(1333), state);
			click(label(box, "Compare gear"));
			IconTextField search = find(box, IconTextField.class).get(0);
			search.setText("dragon scimitar");
			find(search, JTextField.class).get(0).postActionEvent();
			assertEquals(2, find(box, JLabel.class).stream().filter(l -> "+22".equals(l.getText())).count());
			assertTrue(says(box, "Slash attack"));
			assertTrue(says(box, "Strength"));
			assertFalse(says(box, "Crush attack"));
			assertTrue(says(box, "4 → 4"));
			click(label(box, "Dragon scimitar"));
			assertEquals(data.itemForId(4587), opened.get(0).index);
			assertFalse(opened.get(0).npc);
			JComponent restored = compare.panel(data.itemForId(1333), state.copy());
			assertEquals("dragon scimitar", find(restored, IconTextField.class).get(0).getText());
			assertTrue(says(restored, "Slash attack"));
			click(label(box, "Choose another"));
			search.setText("Rune 2h sword");
			click(find(box, Ui.Row.class).get(0));
			assertTrue(says(box, "both hands"));
			assertTrue(says(box, "4 → 7"));
		});
	}

	@Test
	public void preservesFractionalMagicBonusAndNegativeDifferences() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			JComponent diff = EquipmentCompare.changes(data.items[data.itemForId(11770)], data.items[data.itemForId(6731)]);
			assertTrue(says(diff, "Magic damage"));
			assertTrue(says(diff, "-0.3%"));
			assertTrue(says(diff, "0.2%"));
		});
	}

	private static JLabel label(JComponent box, String text)
	{
		return find(box, JLabel.class).stream().filter(l -> text.equals(l.getText())).findFirst().orElseThrow();
	}

	private static boolean says(JComponent box, String text)
	{
		return find(box, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains(text));
	}
}
