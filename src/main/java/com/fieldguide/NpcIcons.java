package com.fieldguide;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.Model;
import net.runelite.api.ModelData;
import net.runelite.api.NPCComposition;
import net.runelite.client.callback.ClientThread;

/**
 * NPC pictures drawn from the game's own models, as {@code ItemManager} gives items theirs: the client has no NPC
 * image API, so the lit model is projected and its faces painted back to front. A page shows the placeholder
 * figure first; the picture replaces it once drawn, a few NPCs per client frame.
 */
@Slf4j
final class NpcIcons
{
	static final int WIDTH = 36;
	static final int HEIGHT = 32;
	/** Drawn this many times larger, then scaled down, for smooth edges. */
	private static final int SUPER = 3;
	private static final int MARGIN = 2 * SUPER;
	private static final double YAW = Math.toRadians(25);
	private static final double PITCH = Math.toRadians(12);
	private static final double BRIGHTNESS = 0.8;
	private static final int PER_FRAME = 2;
	/** Frames a model may take to load before this lookup gives up (the next page asks again). */
	private static final int TRIES = 100;
	private static final int KEPT = 400;
	/** NPC ids scanned per frame when a record without ids is looked up by name, and how far to scan. */
	private static final int SCAN_PER_FRAME = 1000;
	private static final int SCAN_TO = 20000;
	/** A key whose NPC has no model: the placeholder stays. */
	private static final BufferedImage NONE = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

	private final Client client;
	private final ClientThread clientThread;
	/** Decodes the bundled pictures, off the EDT. */
	private final Executor executor;
	/** EDT: drawn pictures by key (an NPC id, or a lower-case name for records without ids), least recent first. */
	private final Map<Object, BufferedImage> drawn = new LinkedHashMap<Object, BufferedImage>(64, 0.75f, true)
	{
		@Override
		protected boolean removeEldestEntry(Map.Entry<Object, BufferedImage> eldest)
		{
			return size() > KEPT;
		}
	};
	/** EDT: labels waiting for a key's picture. */
	private final Map<Object, List<JLabel>> waiting = new HashMap<>();
	private final ConcurrentLinkedDeque<Request> queue = new ConcurrentLinkedDeque<>();
	private final AtomicBoolean running = new AtomicBoolean();
	private volatile boolean stopped;
	/** Client thread: game NPC names (lower case) to the first id with a model, filled in as far as {@link #scanned}. */
	private final Map<String, Integer> names = new HashMap<>();
	private int scanned;

	NpcIcons(Client client, ClientThread clientThread, Executor executor)
	{
		this.client = client;
		this.clientThread = clientThread;
		this.executor = executor;
	}

	/** EDT: a label showing the placeholder now and the NPC's picture once it is drawn. */
	JLabel icon(GuideData.Npc npc)
	{
		JLabel label = Ui.npcIcon();
		Object key = key(npc);
		if (key == null || stopped)
		{
			return label;
		}
		BufferedImage image = drawn.get(key);
		if (image != null)
		{
			show(label, image);
			return label;
		}
		List<JLabel> labels = waiting.get(key);
		if (labels != null)
		{
			labels.add(label);
			return label;
		}
		labels = new ArrayList<>();
		labels.add(label);
		waiting.put(key, labels);
		if (npc.image != null)
		{
			// A list can show dozens of bundled pictures, so they are decoded off the EDT too.
			String base64 = npc.image;
			executor.execute(() -> finish(key, bundled(base64)));
			return label;
		}
		queue.add(new Request(key));
		if (running.compareAndSet(false, true))
		{
			clientThread.invokeLater(this::step);
		}
		return label;
	}

	/** Stops drawing; pictures already shown stay. */
	void stop()
	{
		stopped = true;
		queue.clear();
	}

	/** The first game id of the record's versions, else its name for a lookup in the game's NPC list. */
	static Object key(GuideData.Npc npc)
	{
		if (npc.isOther())
		{
			return null;
		}
		for (GuideData.Version version : npc.versions == null ? new GuideData.Version[0] : npc.versions)
		{
			if (version.ids != null && version.ids.length > 0)
			{
				return version.ids[0];
			}
		}
		return npc.name == null ? null : npc.name.toLowerCase(Locale.ROOT);
	}

	/** A bundled Wiki picture (a thumbnail that fits the icon), centred on an icon-sized canvas; NONE if unreadable. */
	static BufferedImage bundled(String base64)
	{
		BufferedImage picture;
		try
		{
			picture = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(base64)));
		}
		catch (IOException | IllegalArgumentException e)
		{
			picture = null;
		}
		if (picture == null)
		{
			return NONE;
		}
		double scale = Math.min(1, Math.min((double) WIDTH / picture.getWidth(), (double) HEIGHT / picture.getHeight()));
		int w = (int) Math.round(picture.getWidth() * scale);
		int h = (int) Math.round(picture.getHeight() * scale);
		BufferedImage icon = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = icon.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.drawImage(picture, (WIDTH - w) / 2, (HEIGHT - h) / 2, w, h, null);
		g.dispose();
		return icon;
	}

	private static void show(JLabel label, BufferedImage image)
	{
		if (image != NONE)
		{
			label.setIcon(new ImageIcon(image));
			label.repaint();
		}
	}

	/** Client thread, once a frame while requests wait: draws a few; true (done) once none are left. */
	private boolean step()
	{
		for (int i = 0; i < PER_FRAME && !stopped; i++)
		{
			Request request = queue.poll();
			if (request == null)
			{
				break;
			}
			if (request.key instanceof String && scanned < SCAN_TO)
			{
				scan();
				queue.addFirst(request);
				return false;
			}
			BufferedImage image;
			try
			{
				image = draw(request.key);
			}
			catch (RuntimeException e)
			{
				log.debug("NPC picture for {} failed", request.key, e);
				image = NONE;
			}
			if (image == null && --request.tries > 0)
			{
				queue.add(request);
			}
			else
			{
				finish(request.key, image);
			}
		}
		if (!queue.isEmpty() && !stopped)
		{
			return false;
		}
		running.set(false);
		// A request added after the queue was found empty, but before running was cleared, still gets drawn.
		return queue.isEmpty() || stopped || !running.compareAndSet(false, true);
	}

	private void finish(Object key, BufferedImage image)
	{
		SwingUtilities.invokeLater(() ->
		{
			List<JLabel> labels = waiting.remove(key);
			if (image == null)
			{
				return;
			}
			drawn.put(key, image);
			if (labels != null)
			{
				labels.forEach(label -> show(label, image));
			}
		});
	}

	/** Client thread: the next stretch of the game's NPC list, by name. */
	private void scan()
	{
		int end = Math.min(SCAN_TO, scanned + SCAN_PER_FRAME);
		for (int id = scanned; id < end; id++)
		{
			try
			{
				NPCComposition npc = client.getNpcDefinition(id);
				if (npc != null && npc.getName() != null && npc.getModels() != null && npc.getModels().length > 0)
				{
					names.putIfAbsent(npc.getName().toLowerCase(Locale.ROOT), id);
				}
			}
			catch (RuntimeException e)
			{
				// Past the end of the game's NPC list, or an id it can't build: not a match.
			}
		}
		scanned = end;
	}

	/** Client thread: the key's picture, NONE if it has no model, or null while a model is still loading. */
	private BufferedImage draw(Object key)
	{
		Integer id = key instanceof Integer ? (Integer) key : names.get(key);
		NPCComposition npc = id == null ? null : withModel(client.getNpcDefinition(id));
		if (npc == null)
		{
			return NONE;
		}
		int[] models = npc.getModels();
		ModelData[] parts = new ModelData[models.length];
		for (int i = 0; i < models.length; i++)
		{
			parts[i] = client.loadModelData(models[i]);
			if (parts[i] == null)
			{
				return null;
			}
		}
		// Copied before recolouring: the loaded parts are the client's cached models.
		ModelData data = (parts.length == 1 ? parts[0] : client.mergeModels(parts)).cloneColors();
		short[] find = npc.getColorToReplace();
		short[] replace = npc.getColorToReplaceWith();
		if (find != null && replace != null)
		{
			for (int i = 0; i < Math.min(find.length, replace.length); i++)
			{
				data = data.recolor(find[i], replace[i]);
			}
		}
		// The light the game gives NPCs.
		Model model = data.light(64, 850, -30, -50, -30);
		BufferedImage image = render(model, npc.getWidthScale(), npc.getHeightScale());
		return image == null ? NONE : image;
	}

	/** The composition itself, or for an NPC that changes form, its current form or else the first with a model. */
	private NPCComposition withModel(NPCComposition npc)
	{
		if (npc == null || npc.getConfigs() == null)
		{
			return hasModel(npc) ? npc : null;
		}
		NPCComposition now = null;
		try
		{
			now = npc.transform();
		}
		catch (RuntimeException e)
		{
			// Logged out, the varbits that pick the form aren't there.
		}
		if (hasModel(now))
		{
			return now;
		}
		for (int form : npc.getConfigs())
		{
			NPCComposition other = form < 0 ? null : client.getNpcDefinition(form);
			if (hasModel(other))
			{
				return other;
			}
		}
		return hasModel(npc) ? npc : null;
	}

	private static boolean hasModel(NPCComposition npc)
	{
		return npc != null && npc.getModels() != null && npc.getModels().length > 0;
	}

	/**
	 * Paints a lit model, turned a little to show one side and seen from slightly above, scaled to fit the icon;
	 * null if it has no visible face.
	 */
	static BufferedImage render(Model model, int widthScale, int heightScale)
	{
		return render(model, widthScale, heightScale, YAW, PITCH);
	}

	static BufferedImage render(Model model, int widthScale, int heightScale, double yaw, double pitch)
	{
		int count = model.getVerticesCount();
		float[] vx = model.getVerticesX();
		float[] vy = model.getVerticesY();
		float[] vz = model.getVerticesZ();
		double wide = widthScale > 0 ? widthScale / 128.0 : 1;
		double tall = heightScale > 0 ? heightScale / 128.0 : 1;
		double cy = Math.cos(yaw);
		double sy = Math.sin(yaw);
		double cp = Math.cos(pitch);
		double sp = Math.sin(pitch);
		// Scene axes: x east, y down, z north; a model faces south, so the viewer stands south looking north.
		double[] x = new double[count];
		double[] y = new double[count];
		double[] z = new double[count];
		for (int i = 0; i < count; i++)
		{
			double ex = vx[i] * wide;
			double ey = vy[i] * tall;
			double ez = vz[i] * wide;
			double tx = ex * cy + ez * sy;
			double tz = -ex * sy + ez * cy;
			x[i] = tx;
			y[i] = ey * cp - tz * sp;
			z[i] = ey * sp + tz * cp;
		}

		int faces = model.getFaceCount();
		int[] a = model.getFaceIndices1();
		int[] b = model.getFaceIndices2();
		int[] c = model.getFaceIndices3();
		int[] c1 = model.getFaceColors1();
		int[] c2 = model.getFaceColors2();
		int[] c3 = model.getFaceColors3();
		byte[] alpha = model.getFaceTransparencies();
		short[] textures = model.getFaceTextures();
		List<Integer> shown = new ArrayList<>();
		double minX = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double minY = Double.MAX_VALUE;
		double maxY = -Double.MAX_VALUE;
		for (int f = 0; f < faces; f++)
		{
			if (c3[f] == -2 || alpha != null && (alpha[f] & 0xFF) >= 250)
			{
				continue;
			}
			shown.add(f);
			for (int v : new int[]{a[f], b[f], c[f]})
			{
				minX = Math.min(minX, x[v]);
				maxX = Math.max(maxX, x[v]);
				minY = Math.min(minY, y[v]);
				maxY = Math.max(maxY, y[v]);
			}
		}
		if (shown.isEmpty())
		{
			return null;
		}

		int width = WIDTH * SUPER;
		int height = HEIGHT * SUPER;
		double scale = Math.min((width - 2 * MARGIN) / Math.max(1, maxX - minX),
			(height - 2 * MARGIN) / Math.max(1, maxY - minY));
		double left = (width - (maxX - minX) * scale) / 2 - minX * scale;
		double top = (height - (maxY - minY) * scale) / 2 - minY * scale;

		// Far faces first, so nearer ones cover them.
		Integer[] order = shown.toArray(new Integer[0]);
		double[] depth = new double[faces];
		for (int f : order)
		{
			depth[f] = z[a[f]] + z[b[f]] + z[c[f]];
		}
		Arrays.sort(order, (p, q) -> Double.compare(depth[q], depth[p]));

		BufferedImage big = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = big.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		Path2D.Double triangle = new Path2D.Double();
		for (int f : order)
		{
			boolean textured = textures != null && textures[f] != -1;
			int rgb = textured ? grey(c1[f])
				: c3[f] == -1 ? rgb(c1[f]) : average(rgb(c1[f]), rgb(c2[f]), rgb(c3[f]));
			int opacity = alpha == null ? 255 : 255 - (alpha[f] & 0xFF);
			g.setColor(new Color(rgb >> 16 & 0xFF, rgb >> 8 & 0xFF, rgb & 0xFF, opacity));
			triangle.reset();
			triangle.moveTo(left + x[a[f]] * scale, top + y[a[f]] * scale);
			triangle.lineTo(left + x[b[f]] * scale, top + y[b[f]] * scale);
			triangle.lineTo(left + x[c[f]] * scale, top + y[c[f]] * scale);
			triangle.closePath();
			g.fill(triangle);
		}
		g.dispose();

		BufferedImage icon = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
		Graphics2D small = icon.createGraphics();
		small.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		small.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		small.drawImage(big.getScaledInstance(WIDTH, HEIGHT, Image.SCALE_AREA_AVERAGING), 0, 0, null);
		small.dispose();
		return icon;
	}

	/** The game's 16-bit colour (6 bits hue, 3 saturation, 7 lightness) as RGB, as its palette builds it. */
	static int rgb(int hsl)
	{
		double hue = (hsl >> 10 & 63) / 64.0 + 0.0078125;
		double saturation = (hsl >> 7 & 7) / 8.0 + 0.0625;
		double lightness = (hsl & 127) / 128.0;
		double q = lightness < 0.5 ? lightness * (1 + saturation) : lightness + saturation - lightness * saturation;
		double p = 2 * lightness - q;
		int r = channel(p, q, hue + 1 / 3.0);
		int g = channel(p, q, hue);
		int b = channel(p, q, hue - 1 / 3.0);
		return r << 16 | g << 8 | b;
	}

	private static int channel(double p, double q, double t)
	{
		t = t < 0 ? t + 1 : t > 1 ? t - 1 : t;
		double v = t < 1 / 6.0 ? p + (q - p) * 6 * t
			: t < 0.5 ? q
			: t < 2 / 3.0 ? p + (q - p) * (2 / 3.0 - t) * 6
			: p;
		return (int) Math.min(255, Math.round(Math.pow(Math.max(0, v), BRIGHTNESS) * 256));
	}

	/** A textured face's lit colour is its lightness alone: drawn as a grey of that lightness. */
	private static int grey(int lightness)
	{
		return rgb(Math.max(0, Math.min(127, lightness)));
	}

	private static int average(int x, int y, int z)
	{
		int r = ((x >> 16 & 0xFF) + (y >> 16 & 0xFF) + (z >> 16 & 0xFF)) / 3;
		int g = ((x >> 8 & 0xFF) + (y >> 8 & 0xFF) + (z >> 8 & 0xFF)) / 3;
		int b = ((x & 0xFF) + (y & 0xFF) + (z & 0xFF)) / 3;
		return r << 16 | g << 8 | b;
	}

	private static final class Request
	{
		final Object key;
		int tries = TRIES;

		Request(Object key)
		{
			this.key = key;
		}
	}
}
