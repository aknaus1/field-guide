package com.fieldguide;

import static com.fieldguide.FieldGuidePanelTest.click;
import static com.fieldguide.FieldGuidePanelTest.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.components.IconTextField;
import org.junit.BeforeClass;
import org.junit.Test;

public class SkillBrowserTest
{
	private static GuideData data;
	private final List<Ref> opened = new ArrayList<>();
	private final Pages.Context context = mock(Pages.Context.class, CALLS_REAL_METHODS);
	private SkillBrowser browser;
	private JComponent panel;

	@BeforeClass
	public static void load() throws IOException
	{
		data = GuideData.load(new Gson());
	}

	private void setup(Access access)
	{
		when(context.access()).thenReturn(access);
		when(context.rowsPerPage()).thenReturn(5);
		browser = new SkillBrowser(data, context, opened::add, (recipe, width) -> new JLabel("GE cost"));
		panel = browser.panel();
	}

	@Test
	public void levelRangesAndFiltersSurviveOpeningAnItem() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup(Access.load("q=;s=COOKING:35;v="));
			assertTrue(says("Your level 35"));
			find(panel, IconTextField.class).get(0).setText("lobster");
			assertFalse(says("Level 40 · 120 xp"));
			find(panel, JComboBox.class).get(1).setSelectedItem("Next 5 levels");
			assertTrue(says("Level 40 · 120 xp"));
			assertTrue(says("GE cost"));
			click(find(panel, Ui.Row.class).get(0));
			assertFalse(opened.get(0).npc);
			assertEquals("Lobster", data.items[opened.get(0).index].name);
			panel = browser.panel();
			assertEquals("lobster", find(panel, IconTextField.class).get(0).getText());
			assertEquals("Next 5 levels", find(panel, JComboBox.class).get(1).getSelectedItem());
			assertTrue(says("Level 40 · 120 xp"));
			JTextField custom = find(panel, JTextField.class).get(0);
			custom.setText("34");
			assertFalse(says("Level 40 · 120 xp"));
			custom.setText("40");
			assertFalse(says("Level 40 · 120 xp"));
			find(panel, JComboBox.class).get(1).setSelectedItem("Up to level");
			assertTrue(says("Level 40 · 120 xp"));
			custom.setText("100");
			assertTrue(says("Enter a level from 1 to 99"));
			custom.setText("");
			assertFalse(says("Level 40 · 120 xp"));
		});
	}

	@Test
	public void toolsAreSearchableAndSecondarySkillsUseTheCurrentAccount() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup(Access.load("q=;s=COOKING:30,CRAFTING:1,MAGIC:20;v="));
			find(panel, JComboBox.class).get(0).setSelectedItem("Crafting");
			find(panel, JTextField.class).get(0).setText("90");
			find(panel, IconTextField.class).get(0).setText("string jewellery");
			assertTrue(says("Tool · String Jewellery"));
			assertTrue(says("Requires Magic 80 · You have 20"));
			when(context.access()).thenReturn(Access.load("q=;s=CRAFTING:1,MAGIC:80;v="));
			panel = browser.panel();
			assertTrue(says("Requires Magic 80"));
			assertFalse(says("You have 20"));
			find(panel, IconTextField.class).get(0).setText("magic 80");
			assertTrue(says("Tool · String Jewellery"));
		});
	}

	@Test
	public void loggedOutCanBrowseAllAndFollowGatheringSources() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			setup(Access.NONE);
			assertEquals("All levels", find(panel, JComboBox.class).get(1).getSelectedItem());
			find(panel, JComboBox.class).get(0).setSelectedItem("Fishing");
			find(panel, IconTextField.class).get(0).setText("raw lobster");
			assertTrue(says("Level 40 · 90 xp"));
			assertFalse(says("GE cost"));
			click(find(panel, Ui.Row.class).get(0));
			assertTrue(opened.get(0).npc);
			assertTrue(data.npcs[opened.get(0).index].name.startsWith("Fishing spot"));
			find(panel, JTextField.class).get(0).setText("39");
			assertFalse(says("Level 40 · 90 xp"));
			find(panel, JComboBox.class).get(1).setSelectedItem("All levels");
			find(panel, IconTextField.class).get(0).setText("");
			click(find(panel, Ui.Flat.class).stream().filter(b -> "Next".equals(b.getText())).findFirst().orElseThrow());
			panel = browser.panel();
			assertEquals("Fishing", find(panel, JComboBox.class).get(0).getSelectedItem());
			assertTrue(says("Page 2 of"));
		});
	}

	private boolean says(String text)
	{
		return find(panel, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains(text));
	}
}
