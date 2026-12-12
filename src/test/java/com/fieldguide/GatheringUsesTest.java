package com.fieldguide;

import static com.fieldguide.FieldGuidePanelTest.click;
import static com.fieldguide.FieldGuidePanelTest.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import net.runelite.client.ui.components.IconTextField;
import org.junit.BeforeClass;
import org.junit.Test;

public class GatheringUsesTest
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
	public void exactToolsExcludeNamesakesAlternativesAndAmbiguousForms()
	{
		GatheringUses uses = new GatheringUses(data, context, opened::add);
		assertEquals(14, uses.methods(data.itemForId(303)).size());
		assertTrue(uses.methods(data.itemForId(6209)).isEmpty()); // Small fishing net (Evil Bob)
		assertTrue(uses.methods(data.itemForId(3157)).isEmpty()); // Karambwan vessel has two versions.
		assertTrue(uses.methods(data.itemForId(307)).stream().allMatch(g -> "Fishing rod".equals(g.tool)));
		assertEquals(2, uses.methods(data.itemForId(301)).size());
		assertEquals(13, uses.methods(data.itemForId(313)).size());
	}

	@Test
	public void toolsLinkToTheProductAndTheSource() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			GatheringUses uses = setup();
			Section.Group group = new Section.Group();
			assertFalse(uses.panel(data.itemForId(1333), group).isVisible());
			Section<Gather> list = uses.panel(data.itemForId(301), group);
			assertFalse(list.isOpen());
			list.jump();
			assertTrue(says(list, "Fishing 40 · 90 xp"));
			assertTrue(says(list, "Needs 40 Fishing"));
			assertTrue(says(list, "Dark fishing bait"));
			click(find(list, JLabel.class).stream().filter(l -> "Raw lobster".equals(l.getText())).findFirst().orElseThrow());
			click(find(list, Ui.Row.class).get(0));
			assertEquals(2, opened.size());
			assertEquals(data.itemForId(377), opened.get(0).index);
			assertFalse(opened.get(0).npc);
			assertTrue(opened.get(1).npc);
			assertEquals("Fishing spot (cage, harpoon)", data.npcs[opened.get(1).index].page);
		});
	}

	@Test
	public void baitCanBeFilteredByProductWithoutClaimingAllMaterialsAreRequired() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			GatheringUses uses = setup();
			Section.Group group = new Section.Group();
			Section<Gather> list = uses.panel(data.itemForId(313), group);
			list.jump();
			find(list, IconTextField.class).get(0).setText("leaping trout");
			assertEquals(1, find(list, Ui.Row.class).size());
			assertTrue(says(list, "Barbarian rod"));
			assertTrue(says(list, "Fishing 48 · 50 xp"));
			assertTrue(says(list, "Strength 15 · 5 xp"));
			assertTrue(says(list, "Agility 15 · 5 xp"));
			assertTrue(says(list, "may be alternatives"));
			assertTrue(says(list, "Fishing bait"));
			Section<Gather> rebuilt = uses.panel(data.itemForId(313), group.again());
			assertTrue(says(rebuilt, "Leaping trout"));
			assertEquals(1, find(rebuilt, Ui.Row.class).size());
		});
	}

	private GatheringUses setup()
	{
		when(context.access()).thenReturn(Access.load("q=;s=FISHING:20;v="));
		when(context.rowsPerPage()).thenReturn(5);
		return new GatheringUses(data, context, opened::add);
	}

	private static boolean says(Section<?> list, String text)
	{
		return find(list, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains(text));
	}
}
