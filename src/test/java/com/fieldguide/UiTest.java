package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.Test;

/** Shared row and label helpers: the members star and a row's click. */
public class UiTest
{
	@Test
	public void starGoesAfterTheTextOfALabelWithoutAnIcon() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			JLabel label = Ui.star(new JLabel("Rune scimitar"), true);
			assertSame(Ui.STAR, label.getIcon());
			assertEquals(JLabel.LEADING, label.getHorizontalTextPosition());
		});
	}

	@Test
	public void starKeepsAnItemIcon() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			Icon item = new ImageIcon(new BufferedImage(18, 14, BufferedImage.TYPE_INT_ARGB));
			JLabel label = new JLabel("Raw shrimps");
			label.setIcon(item);
			int width = label.getPreferredSize().width;
			Ui.star(label, true);
			assertSame(item, label.getIcon());
			assertTrue("room for the star after the text", label.getPreferredSize().width > width);
		});
	}

	@Test
	public void notMembersLeavesTheLabelAlone() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			JLabel label = Ui.star(new JLabel("Bread"), false);
			assertNull(label.getIcon());
			assertNull(label.getBorder());
		});
	}

	@Test
	public void labelsAddedAfterTheRowIsBuiltOpenItToo() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			AtomicInteger opened = new AtomicInteger();
			JPanel lines = new JPanel();
			JPanel center = new JPanel();
			center.add(new JLabel("Bronze bar"));
			center.add(lines);
			Ui.row(null, center, null).click(opened::incrementAndGet);

			// As the recipe's price line is filled in once GE prices arrive.
			lines.removeAll();
			JLabel price = Ui.label("Profit +12", Ui.DIM, true);
			lines.add(price);
			click(price);
			click(center.getComponent(0));
			assertEquals(2, opened.get());
		});
	}

	@Test
	public void aLabelWithoutItsOwnTipShowsTheTipOfWhatItSitsIn() throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			JPanel row = new JPanel();
			row.setToolTipText("Members only");
			JPanel center = new JPanel();
			row.add(center);
			JLabel name = Ui.label("Rune scimitar", Ui.TEXT, true);
			center.add(name);
			MouseEvent over = new MouseEvent(name, MouseEvent.MOUSE_MOVED, 0, 0, 2, 2, 0, false);

			name.setSize(name.getPreferredSize().width + 10, 16);
			assertEquals("Members only", name.getToolTipText(over));
			// Cut short, it shows its own full text first.
			name.setSize(20, 16);
			assertEquals("Rune scimitar", name.getToolTipText(over));
			// And a tip of its own wins over both.
			name.setToolTipText("Own tip");
			assertEquals("Own tip", name.getToolTipText(over));

			JLabel alone = Ui.label("Bronze bar", Ui.TEXT, true);
			alone.setSize(alone.getPreferredSize().width + 10, 16);
			assertNull(alone.getToolTipText(new MouseEvent(alone, MouseEvent.MOUSE_MOVED, 0, 0, 2, 2, 0, false)));
		});
	}

	private static void click(Component target)
	{
		target.dispatchEvent(new MouseEvent(target, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
	}
}
