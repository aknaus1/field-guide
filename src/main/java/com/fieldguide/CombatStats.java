package com.fieldguide;

import com.fieldguide.GuideData.Stats;
import com.fieldguide.GuideData.Version;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.util.ImageUtil;

/**
 * A monster version's combat stats drawn as the Wiki's infobox lays them out: level tiles with skill icons, a bonus
 * table, defence bars with the lowest picked out, max hits per attack and the attack styles and immunities as chips.
 * Every number and word is a label; only bar fills and chip outlines are painted.
 */
final class CombatStats
{
	static final Color MELEE = new Color(0xD0665E);
	static final Color MAGIC = new Color(0x6A9BE0);
	static final Color RANGED = new Color(0x7DBA5E);
	/** The lowest defence bonus: the attack type that lands most often. */
	static final Color LOWEST = new Color(0x7DBA5E);
	private static final Color BAR = new Color(0x666666);
	private static final Color HIT_BAR = new Color(0x9A4E47);
	private static final Map<String, Icon> ICONS = new HashMap<>();
	/** Skill icons are drawn centred on a square this size, as the bundled ones are 14 to 18 pixels. */
	private static final int ICON = 18;
	private static final Icon NO_ICON = new ImageIcon(new BufferedImage(ICON, ICON, BufferedImage.TYPE_INT_ARGB));
	/** One attack in a max hit list: "30 (Magic)", "17x2 (default)", "121" or "? (Magic)". */
	private static final Pattern HIT = Pattern.compile("(~?\\d+\\+?(?: ?x ?\\d+)?|\\?+)(?: \\(([^()]+)\\))?");
	/** The commas between attacks, not inside a note. */
	private static final Pattern BETWEEN = Pattern.compile(",\\s*(?![^()]*\\))");
	private static final int WIDTH = Ui.INNER - 12;

	private CombatStats()
	{
	}

	/** Everything but the level tiles ({@link #levels}): bonuses, defences, max hit, style and immunities. */
	static JComponent details(Version version)
	{
		Stats s = version.stats;
		JPanel box = Ui.list(4);
		JComponent bonuses = bonuses(s);
		if (bonuses != null)
		{
			rule(box);
			box.add(bonuses);
		}
		JComponent defence = defence(s);
		if (defence != null)
		{
			rule(box);
			box.add(defence);
		}
		List<JComponent> attack = new ArrayList<>();
		if (s.maxHit != null)
		{
			attack.add(maxHit(s.maxHit));
		}
		if (s.style != null)
		{
			attack.add(chips("Style", styles(s.style)));
		}
		List<Object> facts = facts(s);
		if (!facts.isEmpty())
		{
			attack.add(Ui.pairs(1, facts));
		}
		List<JLabel> immune = new ArrayList<>();
		for (Object[] flag : new Object[][]{{s.poisonImmune, "Poison"}, {s.venomImmune, "Venom"},
			{s.cannonImmune, "Cannons"}, {s.thrallImmune, "Thralls"}})
		{
			if ((int) flag[0] == 1)
			{
				immune.add(chip((String) flag[1], Ui.TEXT));
			}
		}
		if (!immune.isEmpty())
		{
			attack.add(chips("Immune to", immune));
		}
		if (s.venomPoisons == 1)
		{
			attack.add(Ui.wrapped("Venom only poisons it.", Ui.DIM, WIDTH));
		}
		if (!attack.isEmpty())
		{
			rule(box);
			attack.forEach(box::add);
		}
		return box;
	}

	/** A rule before the next part of the box, unless it is the first. */
	private static void rule(JPanel box)
	{
		if (box.getComponentCount() > 0)
		{
			box.add(Ui.rule());
		}
	}

	/** Combat level, hitpoints and the five combat skills as tiles, each a skill icon over its level. */
	static JComponent levels(Version version)
	{
		Stats s = version.stats;
		Object[][] tiles = {{"combat", "Combat level", version.combat}, {"hitpoints", "Hitpoints", version.hitpoints},
			{"attack", "Attack", s.attack}, {"strength", "Strength", s.strength}, {"defence", "Defence", s.defence},
			{"magic", "Magic", s.magic}, {"ranged", "Ranged", s.ranged}};
		JPanel row = new JPanel(new GridLayout(1, tiles.length, 2, 0));
		row.setOpaque(false);
		for (Object[] tile : tiles)
		{
			JPanel cell = new JPanel(new BorderLayout(0, 1));
			cell.setBackground(Ui.ROW);
			cell.setBorder(new EmptyBorder(3, 0, 2, 0));
			JLabel icon = new JLabel(icon((String) tile[0]));
			icon.setHorizontalAlignment(JLabel.CENTER);
			JLabel value = Ui.label(Pages.dash((Integer) tile[2]), tile[0].equals("combat") ? Ui.ACCENT : Color.WHITE, true);
			value.setHorizontalAlignment(JLabel.CENTER);
			String tip = tile[1] + " " + Pages.dash((Integer) tile[2]);
			cell.setToolTipText(tip);
			icon.setToolTipText(tip);
			value.setToolTipText(tip);
			cell.add(icon, BorderLayout.CENTER);
			cell.add(value, BorderLayout.SOUTH);
			row.add(cell);
		}
		return row;
	}

	/** Accuracy and strength bonuses, a line for each style; null when the Wiki gives none. */
	private static JComponent bonuses(Stats s)
	{
		Object[][] lines = {{"attack", "Melee", s.attackBonus, s.strengthBonus, ""},
			{"magic", "Magic", s.magicBonus, s.magicDamageBonus, "%"},
			{"ranged", "Ranged", s.rangedBonus, s.rangedStrengthBonus, ""}};
		JPanel table = Ui.list(1);
		for (Object[] line : lines)
		{
			if (line[2] != null || line[3] != null)
			{
				JPanel row = Ui.tableRow(Ui.TEXT, (String) line[1], bonus((Integer) line[2], ""),
					bonus((Integer) line[3], (String) line[4]));
				JLabel name = (JLabel) row.getComponent(0);
				name.setIcon(icon((String) line[0]));
				name.setIconTextGap(4);
				table.add(row);
			}
		}
		if (table.getComponentCount() == 0)
		{
			return null;
		}
		JPanel header = Ui.tableRow(Ui.DIM, "Aggressive stats", "Accuracy", "Strength");
		header.getComponent(0).setForeground(Color.WHITE);
		table.add(header, 0);
		return table;
	}

	private static String bonus(Integer value, String unit)
	{
		return value == null ? "–" : Pages.signed(value) + unit;
	}

	/** Defence bonuses as bars against the highest, the lowest (ties too) in green; null when the Wiki gives none. */
	private static JComponent defence(Stats s)
	{
		Object[][] lines = {{"attack", "Stab", s.stabDefence}, {null, "Slash", s.slashDefence},
			{null, "Crush", s.crushDefence}, {"magic", "Magic", s.magicDefence}, {"ranged", "Light", s.lightRangedDefence},
			{null, "Standard", s.standardRangedDefence}, {null, "Heavy", s.heavyRangedDefence}};
		int high = Integer.MIN_VALUE;
		int low = Integer.MAX_VALUE;
		boolean blank = false;
		for (Object[] line : lines)
		{
			if (line[2] != null)
			{
				high = Math.max(high, (Integer) line[2]);
				low = Math.min(low, (Integer) line[2]);
			}
			blank |= line[2] == null;
		}
		if (high == Integer.MIN_VALUE)
		{
			return null;
		}
		JLabel title = Ui.label("Defensive stats", Color.WHITE, true);
		if (low == high && !blank)
		{
			// Bars of one length say nothing; a weak monster has +0 against everything.
			String all = Pages.signed(low);
			return Ui.line(title, Ui.right(Ui.label(all + " against all", Ui.tint(all, Ui.TEXT), true)));
		}
		JPanel list = Ui.list(1);
		list.add(Ui.line(title, Ui.right(Ui.label(low < high ? "lowest" : "", LOWEST, true))));
		for (Object[] line : lines)
		{
			Integer value = (Integer) line[2];
			boolean lowest = value != null && value == low && low < high;
			JLabel name = Ui.label((String) line[1], lowest ? LOWEST : Ui.DIM, true);
			name.setIcon(line[0] == null ? NO_ICON : icon((String) line[0]));
			name.setIconTextGap(4);
			name.setPreferredSize(new Dimension(70, name.getPreferredSize().height));
			String text = value == null ? "–" : Pages.signed(value);
			JLabel shown = Ui.right(Ui.label(text, lowest ? LOWEST : Ui.tint(text, Ui.TEXT), true));
			shown.setPreferredSize(new Dimension(42, shown.getPreferredSize().height));
			JPanel row = new JPanel(new BorderLayout(4, 0));
			row.setOpaque(false);
			row.add(name, BorderLayout.WEST);
			row.add(new Bar(value == null ? 0 : value / (double) Math.max(1, high), lowest ? LOWEST : BAR, 6),
				BorderLayout.CENTER);
			row.add(shown, BorderLayout.EAST);
			if (lowest)
			{
				row.setToolTipText("Lowest defence bonus");
				name.setToolTipText("Lowest defence bonus");
			}
			list.add(row);
		}
		return list;
	}

	/** Max hits, a line each with a bar against the biggest, or the Wiki's text when it isn't a plain list. */
	private static JComponent maxHit(String text)
	{
		List<String[]> hits = maxHits(text);
		JLabel title = Ui.label("Max hit", Color.WHITE, true);
		if (hits == null)
		{
			return Ui.wrapped("<font color='white'>Max hit</font>&nbsp; " + Ui.esc(text), Ui.TEXT, WIDTH);
		}
		if (hits.size() == 1 && hits.get(0)[1] == null)
		{
			return Ui.line(title, Ui.right(Ui.label(hits.get(0)[0], Color.WHITE, true)));
		}
		int high = 1;
		for (String[] hit : hits)
		{
			high = Math.max(high, leading(hit[0]));
		}
		JPanel list = Ui.list(2);
		list.add(title);
		for (String[] hit : hits)
		{
			JPanel row = Ui.list(1);
			row.add(Ui.line(Ui.label(hit[1], Ui.DIM, true),
				Ui.right(Ui.label(hit[0], Color.WHITE, true))));
			row.add(new Bar(leading(hit[0]) / (double) high, HIT_BAR, 2));
			list.add(row);
		}
		return list;
	}

	/**
	 * A max hit text split into [value, attack] pairs, attack null for a lone unnamed hit; null when any part isn't a
	 * number (or "?") with an optional name in brackets, such as "Varies" or "15 (melee) 33 (special attack)", or
	 * when a list leaves one attack unnamed ("8, 14 (without Nose peg)"), as there is no telling what to call it.
	 */
	static List<String[]> maxHits(String text)
	{
		List<String[]> hits = new ArrayList<>();
		for (String part : BETWEEN.split(text.trim()))
		{
			Matcher m = HIT.matcher(part.trim());
			if (!m.matches())
			{
				return null;
			}
			hits.add(new String[]{m.group(1), m.group(2)});
		}
		return hits.size() > 1 && hits.stream().anyMatch(h -> h[1] == null) ? null : hits;
	}

	/** The number a max hit starts with, 0 for "?". */
	private static int leading(String value)
	{
		Matcher m = Pattern.compile("\\d+").matcher(value);
		return m.find() ? Integer.parseInt(m.group()) : 0;
	}

	/** Attack styles as chips coloured by combat style. */
	private static List<JLabel> styles(String text)
	{
		List<JLabel> chips = new ArrayList<>();
		for (String style : text.split(","))
		{
			String name = style.trim();
			if (!name.isEmpty())
			{
				chips.add(chip(name, styleColor(name)));
			}
		}
		return chips;
	}

	static Color styleColor(String style)
	{
		String s = style.toLowerCase(Locale.ROOT);
		return s.startsWith("magic") ? MAGIC : s.startsWith("ranged") ? RANGED
			: s.startsWith("melee") || s.startsWith("stab") || s.startsWith("slash") || s.startsWith("crush") ? MELEE
			: Ui.TEXT;
	}

	private static List<Object> facts(Stats s)
	{
		List<Object> facts = new ArrayList<>();
		if (s.speed != null)
		{
			Pages.pair(facts, "Attack speed", s.speed + " (" + Ui.qty(Math.round(s.speed * 6) / 10.0) + "s)");
		}
		yes(facts, "Aggressive", s.aggressive, s.aggressiveNote);
		yes(facts, "Poisonous", s.poisonous, s.poisonousNote);
		if (s.elementalWeakness != null)
		{
			Pages.pair(facts, "Weakness", Ui.label(s.elementalWeakness
				+ (s.elementalWeaknessPercent == null ? "" : " " + s.elementalWeaknessPercent + "%"),
				elementColor(s.elementalWeakness), true));
		}
		if (s.size != null)
		{
			Pages.pair(facts, "Size", s.size + " × " + s.size);
		}
		if (s.slayerLevel != null)
		{
			Pages.pair(facts, "Slayer level", String.valueOf(s.slayerLevel));
		}
		if (s.slayerXp != null && s.slayerXp > 0)
		{
			Pages.pair(facts, "Slayer XP", Ui.qty(s.slayerXp));
		}
		if (s.xpBonus != null)
		{
			Pages.pair(facts, "XP bonus", (s.xpBonus < 0 ? "" : "+") + Ui.qty(s.xpBonus) + "%");
		}
		return facts;
	}

	/** A yes-or-no fact the Wiki only marks when yes: its note when it says more, else "Yes"; left out otherwise. */
	private static void yes(List<Object> cells, String name, int flag, String note)
	{
		if (note != null || flag == 1)
		{
			Pages.pair(cells, name, note != null ? note : "Yes");
		}
	}

	private static Color elementColor(String element)
	{
		switch (element)
		{
			case "Fire":
				return new Color(0xE8833A);
			case "Water":
				return MAGIC;
			case "Earth":
				return new Color(0xB59B5F);
			default:
				return Ui.TEXT;
		}
	}

	/** A dim name, then chips that wrap onto more lines when they don't fit. */
	private static JComponent chips(String name, List<JLabel> chips)
	{
		List<JLabel> parts = new ArrayList<>();
		parts.add(Ui.label(name, Ui.DIM, true));
		parts.addAll(chips);
		return Ui.flow(parts, WIDTH);
	}

	private static JLabel chip(String text, Color color)
	{
		JLabel chip = Ui.label(text, color, true);
		chip.setOpaque(true);
		chip.setBackground(Ui.ROW);
		chip.setBorder(new CompoundBorder(new LineBorder(blend(color, Ui.ROW)), new EmptyBorder(0, 3, 0, 3)));
		return chip;
	}

	/** Halfway between two colours: a chip's outline, quieter than its text. */
	private static Color blend(Color a, Color b)
	{
		return new Color((a.getRed() + b.getRed()) / 2, (a.getGreen() + b.getGreen()) / 2,
			(a.getBlue() + b.getBlue()) / 2);
	}

	/** A skill icon from the client's bundled small icons, so it needs no game cache. */
	static Icon icon(String skill)
	{
		return ICONS.computeIfAbsent(skill, k ->
		{
			BufferedImage image = ImageUtil.loadImageResource(SkillIconManager.class, "/skill_icons_small/" + k + ".png");
			BufferedImage square = new BufferedImage(ICON, ICON, BufferedImage.TYPE_INT_ARGB);
			Graphics g = square.getGraphics();
			g.drawImage(image, (ICON - image.getWidth()) / 2, (ICON - image.getHeight()) / 2, null);
			g.dispose();
			return new ImageIcon(square);
		});
	}

	/** A horizontal bar filled to {@code fill} (0 to 1) of its width, on a dark track. */
	private static final class Bar extends JComponent
	{
		private final double fill;
		private final Color color;
		private final int thickness;

		Bar(double fill, Color color, int thickness)
		{
			this.fill = Math.max(0, Math.min(1, fill));
			this.color = color;
			this.thickness = thickness;
			setPreferredSize(new Dimension(10, thickness));
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			int y = (getHeight() - thickness) / 2;
			g.setColor(Ui.ROW);
			g.fillRect(0, y, getWidth(), thickness);
			int w = (int) Math.round(fill * getWidth());
			if (w == 0 && fill > 0)
			{
				w = 1;
			}
			g.setColor(color);
			g.fillRect(0, y, w, thickness);
		}
	}
}
