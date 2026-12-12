package com.fieldguide;

import static com.fieldguide.FieldGuidePanelTest.click;
import static com.fieldguide.FieldGuidePanelTest.find;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.BeforeClass;
import org.junit.Test;

public class ItemVersionsTest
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
	public void exactPageOnlyAndNumericVersionOrder()
	{
		ItemVersions versions = new ItemVersions(data, context, opened::add);
		assertTrue(versions.others(data.itemForId(303)).isEmpty()); // Another small fishing net has its own page.
		assertEquals(List.of(data.itemForId(33)), versions.others(data.itemForId(36)));
		List<Integer> masks = versions.others(data.itemForId(8921));
		assertEquals(10, masks.size());
		assertEquals(data.itemForId(8901), masks.get(9).intValue());
		assertEquals(0, ItemVersions.doses(data.items[masks.get(9)]));
		assertEquals(0, ItemVersions.doses(data.items[data.itemForId(2552)]));
	}

	@Test
	public void openingRequestsOneQuoteBatchAndComparesEveryDoseIncludingCurrent() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			when(context.rowsPerPage()).thenReturn(5);
			List<Consumer<Map<Integer, Long>>> callbacks = new ArrayList<>();
			doAnswer(call ->
			{
				int[] ids = call.getArgument(0);
				assertEquals(List.of(139, 141, 143, 2434), Arrays.stream(ids).sorted().boxed().collect(Collectors.toList()));
				callbacks.add(call.getArgument(1));
				return null;
			}).when(context).gePrices(any(), any());
			ItemVersions versions = new ItemVersions(data, context, opened::add);
			Section.Group group = new Section.Group();
			assertFalse(versions.panel(data.itemForId(313), group).isVisible());
			Section<Integer> list = versions.panel(data.itemForId(2434), group);
			assertFalse(list.isOpen());
			assertTrue(callbacks.isEmpty());
			list.jump();
			assertEquals(1, callbacks.size());
			assertTrue(says(list, "Checking GE price"));
			callbacks.get(0).accept(Map.of(2434, 9600L, 141, 4900L, 139, 7500L));
			assertTrue(says(list, "Current · Prayer potion(4)"));
			assertTrue(says(list, "2,400 gp/dose"));
			assertTrue(says(list, "2,450 gp/dose"));
			assertTrue(says(list, "2,500 gp/dose"));
			assertTrue(says(list, "No GE price"));
			click(find(list, Ui.Row.class).get(0));
			assertEquals(data.itemForId(143), opened.get(0).index);
			assertFalse(opened.get(0).npc);
		});
	}

	private static boolean says(Section<?> list, String text)
	{
		return find(list, JLabel.class).stream().anyMatch(l -> l.getText() != null && l.getText().contains(text));
	}
}
