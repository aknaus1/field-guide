package com.fieldguide;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.client.callback.ClientThread;
import org.junit.Test;

/** Drawing an NPC's picture from a lit model, and which game NPC a record asks for. */
public class NpcIconsTest
{
	private static final int RED = 7 << 7 | 64;
	private static final int BLUE = 42 << 10 | 7 << 7 | 64;

	@Test
	public void gameColoursConvertToRgb()
	{
		assertEquals(0, NpcIcons.rgb(0));
		int white = NpcIcons.rgb(127);
		assertTrue((white >> 16 & 0xFF) > 240 && (white >> 8 & 0xFF) > 240 && (white & 0xFF) > 240);
		int red = NpcIcons.rgb(RED);
		assertTrue((red >> 16 & 0xFF) > 2 * (red >> 8 & 0xFF) && (red >> 16 & 0xFF) > 2 * (red & 0xFF));
		int blue = NpcIcons.rgb(BLUE);
		assertTrue((blue & 0xFF) > 2 * (blue >> 16 & 0xFF) && (blue & 0xFF) > 2 * (blue >> 8 & 0xFF));
	}

	@Test
	public void keysAreTheFirstGameIdElseTheName()
	{
		GuideData.Npc withIds = npc("Wild kebbit", "npc", new int[0], new int[]{1349, 1350});
		assertEquals(1349, NpcIcons.key(withIds));
		assertEquals("razor-backed kebbit", NpcIcons.key(npc("Razor-backed kebbit", "npc", (int[]) null)));
		assertNull(NpcIcons.key(npc("Crystal chest", "other", new int[]{1})));
	}

	@Test
	public void nearerFacesCoverFartherOnesWhateverTheirOrder()
	{
		// The same triangle twice: blue nearer the viewer (south, -z), red behind it, listed first.
		Model model = model(new float[]{-50, 50, 0, -50, 50, 0}, new float[]{-50, -50, 50, -50, -50, 50},
			new float[]{-100, -100, -100, 100, 100, 100}, new int[]{BLUE, RED}, new int[]{-1, -1});
		BufferedImage image = NpcIcons.render(model, 128, 128, 0, 0);
		assertNotNull(image);
		int blue = 0;
		int red = 0;
		for (int x = 0; x < image.getWidth(); x++)
		{
			for (int y = 0; y < image.getHeight(); y++)
			{
				int argb = image.getRGB(x, y);
				if ((argb >>> 24) > 200)
				{
					blue += (argb & 0xFF) > (argb >> 16 & 0xFF) ? 1 : 0;
					red += (argb >> 16 & 0xFF) > (argb & 0xFF) ? 1 : 0;
				}
			}
		}
		assertTrue("the blue face shows", blue > 100);
		assertEquals("the red face is hidden behind it", 0, red);
	}

	@Test
	public void hiddenFacesAreNotDrawn()
	{
		Model model = model(new float[]{-50, 50, 0, -50, 50, 0}, new float[]{-50, -50, 50, -50, -50, 50},
			new float[]{0, 0, 0, 0, 0, 0}, new int[]{BLUE, RED}, new int[]{-2, -2});
		assertNull(NpcIcons.render(model, 128, 128));
	}

	@Test
	public void aModelFillsTheIconWhateverItsSize()
	{
		Model model = model(new float[]{-5000, 5000, 0, -5000, 5000, 0}, new float[]{-9000, -9000, 9000, -9000, -9000, 9000},
			new float[]{0, 0, 0, 1, 1, 1}, new int[]{BLUE, BLUE}, new int[]{-1, -1});
		BufferedImage image = NpcIcons.render(model, 128, 128);
		assertEquals(NpcIcons.WIDTH, image.getWidth());
		assertEquals(NpcIcons.HEIGHT, image.getHeight());
		assertTrue("drawn near the middle", (image.getRGB(NpcIcons.WIDTH / 2, NpcIcons.HEIGHT / 2) >>> 24) > 200);
	}

	@Test
	public void bundledPicturesAreCentredOnTheIcon() throws Exception
	{
		BufferedImage tall = new BufferedImage(26, 32, BufferedImage.TYPE_INT_ARGB);
		for (int x = 0; x < 26; x++)
		{
			for (int y = 0; y < 32; y++)
			{
				tall.setRGB(x, y, 0xFF336699);
			}
		}
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		ImageIO.write(tall, "png", png);
		BufferedImage icon = NpcIcons.bundled(Base64.getEncoder().encodeToString(png.toByteArray()));
		assertEquals(NpcIcons.WIDTH, icon.getWidth());
		assertEquals(NpcIcons.HEIGHT, icon.getHeight());
		assertEquals(0xFF336699, icon.getRGB(NpcIcons.WIDTH / 2, NpcIcons.HEIGHT / 2));
		assertEquals("transparent either side", 0, icon.getRGB(0, NpcIcons.HEIGHT / 2) >>> 24);
	}

	@Test
	public void anUnreadableBundledPictureKeepsThePlaceholder()
	{
		assertEquals(1, NpcIcons.bundled("not a picture").getWidth());
		assertEquals(1, NpcIcons.bundled(Base64.getEncoder().encodeToString(new byte[]{1, 2, 3})).getWidth());
	}

	/** Two faces over vertices 0-2 and 3-5, each one colour (or hidden, by its third colour). */
	private static Model model(float[] x, float[] y, float[] z, int[] colours, int[] third)
	{
		Model model = mock(Model.class);
		when(model.getVerticesCount()).thenReturn(x.length);
		when(model.getVerticesX()).thenReturn(x);
		when(model.getVerticesY()).thenReturn(y);
		when(model.getVerticesZ()).thenReturn(z);
		when(model.getFaceCount()).thenReturn(2);
		when(model.getFaceIndices1()).thenReturn(new int[]{0, 3});
		when(model.getFaceIndices2()).thenReturn(new int[]{1, 4});
		when(model.getFaceIndices3()).thenReturn(new int[]{2, 5});
		when(model.getFaceColors1()).thenReturn(colours);
		when(model.getFaceColors2()).thenReturn(colours);
		when(model.getFaceColors3()).thenReturn(third);
		return model;
	}

	@Test
	public void bundledPicturesAreDecodedOffThePanelsThreadOncePerNpc() throws Exception
	{
		BufferedImage picture = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
		ByteArrayOutputStream png = new ByteArrayOutputStream();
		ImageIO.write(picture, "png", png);
		GuideData.Npc kebbit = npc("Razor-backed kebbit", "npc", (int[]) null);
		kebbit.image = Base64.getEncoder().encodeToString(png.toByteArray());
		List<Runnable> decodes = new ArrayList<>();
		NpcIcons icons = new NpcIcons(mock(Client.class), mock(ClientThread.class), decodes::add);
		JLabel[] labels = new JLabel[2];
		SwingUtilities.invokeAndWait(() ->
		{
			labels[0] = icons.icon(kebbit);
			labels[1] = icons.icon(kebbit);
		});
		// Both labels wait for one decode, which the EDT hasn't run.
		assertEquals(1, decodes.size());
		Icon placeholder = labels[0].getIcon();
		decodes.get(0).run();
		SwingUtilities.invokeAndWait(() ->
		{
			assertNotSame(placeholder, labels[0].getIcon());
			assertNotSame(placeholder, labels[1].getIcon());
			// Kept once decoded: the next label shows it at once.
			assertNotSame(placeholder, icons.icon(kebbit).getIcon());
		});
		assertEquals(1, decodes.size());
	}

	private static GuideData.Npc npc(String name, String kind, int[]... ids)
	{
		GuideData.Npc npc = new GuideData.Npc();
		npc.name = name;
		npc.kind = kind;
		npc.versions = new GuideData.Version[ids.length];
		for (int i = 0; i < ids.length; i++)
		{
			npc.versions[i] = new GuideData.Version();
			npc.versions[i].ids = ids[i];
		}
		return npc;
	}
}
