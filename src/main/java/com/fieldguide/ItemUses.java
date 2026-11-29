package com.fieldguide;

import com.fieldguide.GuideData.Equipment;
import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Recipe;
import com.fieldguide.GuideData.Stock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What an item is for. An item with curated lines (tools/item-uses.json, bundled in the snapshot) shows those; any
 * other is read from the snapshot alone: the recipes it goes into or is a tool for, the gathering methods that use it
 * up and the shops that take it as currency, each a count. Both also get the slot it is worn in with the bonus it
 * ranks best on there, and its high alch against its Grand Exchange price.
 */
final class ItemUses
{
	/** One line: the lead word, shown brighter, then the rest; {@code usedIn} when the Used in section lists them. */
	static final class Use
	{
		final String lead;
		final String text;
		final String tip;
		final boolean usedIn;

		Use(String lead, String text, String tip, boolean usedIn)
		{
			this.lead = lead;
			this.text = text;
			this.tip = tip;
			this.usedIn = usedIn;
		}

		@Override
		public String toString()
		{
			return lead + text;
		}
	}

	/** Equipment bonuses in {@link #bonuses} order. */
	private static final String[] BONUSES = {"stab attack", "slash attack", "crush attack", "magic attack",
		"ranged attack", "stab defence", "slash defence", "crush defence", "magic defence", "ranged defence", "strength",
		"ranged strength", "magic damage", "prayer"};
	/** Which bonus wins a tie between equal ranks: strength and accuracy, then defence, prayer last. */
	private static final int[] PREFERENCE = {10, 1, 0, 2, 4, 11, 3, 12, 9, 5, 6, 7, 8, 13};
	private static final int SKILLS_SHOWN = 3;

	private final GuideData data;
	/** Per slot, each item name's best value of every bonus; built the first time an item of that slot is shown. */
	private final Map<String, Map<String, double[]>> slots = new HashMap<>();
	/** The Nature rune record, -1 when there is none, -2 until looked for. */
	private int natureRune = -2;

	ItemUses(GuideData data)
	{
		this.data = data;
	}

	/**
	 * The lines that need no prices, in order: the curated lines, wear, then for an item without curated lines
	 * ingredient, tool, used up and currency, and an untraded high alch when there are others.
	 */
	List<Use> of(int index)
	{
		Item item = data.items[index];
		List<Use> uses = new ArrayList<>();
		if (item.notes != null)
		{
			for (String[] note : item.notes)
			{
				uses.add(new Use(note[0], ": " + note[1], "Field Guide's own note, checked against the Wiki", false));
			}
		}
		if (item.equipment != null)
		{
			uses.add(wear(item));
		}
		if (item.notes == null)
		{
			counts(index, uses);
		}
		// Alch value alone isn't a use: the header already shows it, so it only joins other lines.
		if (!uses.isEmpty() && alchs(item) && !priced(item))
		{
			uses.add(value(item.highAlch, 0, 0, false));
		}
		return uses;
	}

	/** The count lines: ingredient, tool, used up and currency. */
	private void counts(int index, List<Use> uses)
	{
		List<Object[][]> materialIn = new ArrayList<>();
		List<Object[][]> toolIn = new ArrayList<>();
		for (int r : data.itemUsedIn[index])
		{
			Recipe recipe = data.recipes[r];
			boolean material = false;
			for (double[] m : recipe.materials)
			{
				material |= (int) m[0] == index;
			}
			(material ? materialIn : toolIn).add(recipe.skillRows);
		}
		if (!materialIn.isEmpty())
		{
			uses.add(skills("Ingredient", " in " + count(materialIn.size(), "recipe"), materialIn, true));
		}
		if (!toolIn.isEmpty())
		{
			uses.add(skills("Tool", " for " + count(toolIn.size(), "recipe"), toolIn, true));
		}
		List<Object[][]> usedUp = new ArrayList<>();
		for (Gather g : data.gather)
		{
			if (g.materials != null)
			{
				for (double[] m : g.materials)
				{
					if ((int) m[0] == index)
					{
						// The first skill is the gathering one; later ones are extra requirements.
						usedUp.add(new Object[][]{g.skillRows[0]});
						break;
					}
				}
			}
		}
		if (!usedUp.isEmpty())
		{
			uses.add(skills("Used up", " by " + count(usedUp.size(), "gathering method"), usedUp, false));
		}
		Set<Integer> shops = new HashSet<>();
		Set<Integer> wares = new HashSet<>();
		for (Stock stock : data.stock)
		{
			boolean takes = stock.currency == index;
			for (int[] offer : stock.offers)
			{
				takes |= offer[1] == index;
			}
			if (takes)
			{
				shops.add(stock.shop);
				wares.add(stock.item);
			}
		}
		if (!shops.isEmpty())
		{
			uses.add(new Use("Currency", " at " + count(shops.size(), "shop") + ", for " + count(wares.size(), "item"),
				"Shops that take this as payment, and how many different items they sell for it", false));
		}
	}

	/** Whether the item has a high alch value worth a line. */
	static boolean alchs(Item item)
	{
		return item.highAlch != null && item.highAlch > 0;
	}

	/** Whether RuneLite can price the item, so its high alch line waits for the Grand Exchange price. */
	static boolean priced(Item item)
	{
		return item.tradeable == 1 && item.iconId() > 0;
	}

	/**
	 * The high alch line. Unpriced, just the value; priced, against the GE price ({@code ge}) and, when its price is
	 * known, the Nature rune the spell uses up. A price of 0 is one RuneLite doesn't know.
	 */
	static Use value(int highAlch, long ge, long nature, boolean priced)
	{
		String alch = Ui.num(highAlch) + " gp";
		if (!priced)
		{
			return new Use("High alch", ": " + alch, "What the High Level Alchemy spell gives for it", false);
		}
		if (ge <= 0)
		{
			return new Use("High alch", ": " + alch + "; no GE price known", "RuneLite has no Grand Exchange price for it",
				false);
		}
		long gain = highAlch - ge - Math.max(0, nature);
		String rune = nature > 0 ? ", after a nature rune" : " (nature rune not counted)";
		String text = gain == 0 ? ": the same as selling on the GE" : ": " + Ui.num(Math.abs(gain)) + " gp "
			+ (gain > 0 ? "more" : "less") + " than selling on the GE";
		return new Use("High alch", text + (gain == 0 ? "" : rune), "High alch " + alch + ", GE price "
			+ Ui.num(ge) + " gp" + (nature > 0 ? ", nature rune " + Ui.num(nature) + " gp" : "")
			+ ", from RuneLite's Grand Exchange prices, before GE tax", false);
	}

	/** The Nature rune that High Level Alchemy uses up: the record on its own Wiki page; -1 if the data has none. */
	int natureRune()
	{
		if (natureRune == -2)
		{
			natureRune = -1;
			for (int i = 0; i < data.items.length && natureRune < 0; i++)
			{
				Item item = data.items[i];
				if ("Nature rune".equals(item.name) && item.name.equals(item.page) && priced(item))
				{
					natureRune = i;
				}
			}
		}
		return natureRune;
	}

	/**
	 * The wear line: the slot, then the bonus the item ranks best on among the slot's items that give that bonus at
	 * all (for a weapon or ammo, an attack or strength bonus), with its rank among every item of the slot. Ranks
	 * count names, so look-alike versions count once.
	 */
	Use wear(Item item)
	{
		Equipment eq = item.equipment;
		String key = "2h".equals(eq.slot) ? "weapon" : Ui.text(eq.slot);
		String slot = "2h".equals(eq.slot) ? "two-handed weapon" : key.isEmpty() ? "equipment" : key;
		Map<String, double[]> pool = slots.computeIfAbsent(key, this::pool);
		double[] own = bonuses(eq);
		// A weapon or ammo is ranked on what it attacks with, unless it gives no attack bonus at all.
		boolean attacks = false;
		for (int b = 0; b < BONUSES.length; b++)
		{
			attacks |= offence(b) && own[b] > 0 && (key.equals("weapon") || key.equals("ammo"));
		}
		int best = -1;
		double share = 2;
		int rank = 0;
		boolean joint = false;
		for (int b : PREFERENCE)
		{
			if (own[b] <= 0 || attacks && !offence(b))
			{
				continue;
			}
			int higher = 0;
			int equal = 0;
			int giving = 0;
			for (Map.Entry<String, double[]> other : pool.entrySet())
			{
				double v = other.getValue()[b];
				if (!other.getKey().equals(item.name))
				{
					giving += v > 0 ? 1 : 0;
					higher += v > own[b] ? 1 : 0;
					equal += v == own[b] ? 1 : 0;
				}
			}
			double s = (higher + 1.0) / (giving + 1);
			if (s < share)
			{
				best = b;
				share = s;
				rank = higher + 1;
				joint = equal > 0;
			}
		}
		if (best < 0)
		{
			return new Use("Wear", ": " + slot + ", no combat bonuses", null, false);
		}
		String amount = best == 12 ? "+" + Ui.qty(own[best]) + "%" : "+" + Ui.num((long) own[best]);
		String of = Ui.num(pool.size()) + " " + (key.isEmpty() ? "equipment" : key) + " slot items";
		return new Use("Wear", ": " + slot + ", for " + role(best, own) + ". " + amount + " " + BONUSES[best]
			+ " ranks " + (joint ? "joint " : "") + ordinal(rank) + " of " + of,
			"Its rank by this one bonus among every item worn in the " + (key.isEmpty() ? "same" : key) + " slot"
				+ ("weapon".equals(key) ? " (two-handed weapons included)" : "") + ", each name once. Equal bonuses"
				+ " share a rank. The bonus shown is the one it ranks best on among the items that give it"
				+ (attacks ? " (attack and strength bonuses only, for a weapon or ammo)." : "."), false);
	}

	/** Each item name of a slot with its best value of every bonus. */
	private Map<String, double[]> pool(String key)
	{
		Map<String, double[]> pool = new HashMap<>();
		for (Item item : data.items)
		{
			Equipment eq = item.equipment;
			if (eq != null && key.equals("2h".equals(eq.slot) ? "weapon" : Ui.text(eq.slot)))
			{
				double[] bonuses = bonuses(eq);
				double[] best = pool.computeIfAbsent(item.name, n -> bonuses.clone());
				for (int b = 0; b < best.length; b++)
				{
					best[b] = Math.max(best[b], bonuses[b]);
				}
			}
		}
		return pool;
	}

	private static double[] bonuses(Equipment eq)
	{
		double[] b = new double[BONUSES.length];
		for (int i = 0; i < 5; i++)
		{
			b[i] = eq.attack == null ? 0 : eq.attack[i];
			b[5 + i] = eq.defence == null ? 0 : eq.defence[i];
		}
		b[10] = eq.strength;
		b[11] = eq.rangedStrength;
		b[12] = eq.magicDamage;
		b[13] = eq.prayer;
		return b;
	}

	/** Attack and strength bonuses, as against defence and prayer. */
	private static boolean offence(int bonus)
	{
		return bonus <= 4 || bonus >= 10 && bonus <= 12;
	}

	/**
	 * The combat style a bonus serves; melee strength names the attack type the item gives most. An attack bonus
	 * that another style's attack matches names every such style, as the rank alone can't choose between them.
	 */
	private static String role(int bonus, double[] own)
	{
		double melee = Math.max(own[0], Math.max(own[1], own[2]));
		if (bonus == 10)
		{
			int type = own[1] >= own[0] && own[1] >= own[2] ? 1 : own[0] >= own[2] ? 0 : 2;
			return own[type] > 0 ? "melee (" + BONUSES[type].split(" ")[0] + ")" : "melee";
		}
		if (bonus <= 4)
		{
			List<String> styles = new ArrayList<>();
			for (Object[] style : new Object[][]{{melee, "melee"}, {own[4], "ranged"}, {own[3], "magic"}})
			{
				if ((double) style[0] >= own[bonus])
				{
					styles.add((String) style[1]);
				}
			}
			return styles.size() == 3 ? "every style" : String.join(" and ", styles);
		}
		return bonus == 12 ? "magic" : bonus == 11 ? "ranged" : bonus == 13 ? "prayer" : "defence";
	}

	/**
	 * A count line with the skills its rows need, the most used first, each with its level range: "Herblore 3–81,
	 * Cooking 10–68, 2 more skills, 1 with no skill". The tooltip gives every skill's count.
	 */
	private static Use skills(String lead, String text, List<Object[][]> rows, boolean usedIn)
	{
		Map<String, int[]> bySkill = new HashMap<>();
		int none = 0;
		for (Object[][] skillRows : rows)
		{
			if (skillRows == null || skillRows.length == 0)
			{
				none++;
				continue;
			}
			Set<String> seen = new HashSet<>();
			for (Object[] row : skillRows)
			{
				// A few recipes spell a skill in lower case; a level of 0 or less is one the Wiki doesn't give.
				String name = Access.title(String.valueOf(row[0]));
				int level = ((Number) row[1]).intValue();
				// Count, lowest and highest known level.
				int[] s = bySkill.computeIfAbsent(name, k -> new int[]{0, Integer.MAX_VALUE, -1});
				s[0] += seen.add(name) ? 1 : 0;
				if (level > 0)
				{
					s[1] = Math.min(s[1], level);
					s[2] = Math.max(s[2], level);
				}
			}
		}
		List<Map.Entry<String, int[]>> sorted = bySkill.entrySet().stream()
			.sorted(Comparator.comparingInt((Map.Entry<String, int[]> e) -> -e.getValue()[0])
				.thenComparing(Map.Entry::getKey))
			.collect(Collectors.toList());
		List<String> parts = new ArrayList<>();
		for (int i = 0; i < Math.min(SKILLS_SHOWN, sorted.size()); i++)
		{
			int[] s = sorted.get(i).getValue();
			parts.add(sorted.get(i).getKey() + (s[2] < 0 ? "" : " " + (s[1] == s[2] ? s[1] : s[1] + "–" + s[2])));
		}
		if (sorted.size() > SKILLS_SHOWN)
		{
			parts.add(count(sorted.size() - SKILLS_SHOWN, "more skill"));
		}
		if (none > 0 && !sorted.isEmpty())
		{
			parts.add(none + " with no skill");
		}
		List<String> tip = sorted.stream().map(e -> e.getKey() + " " + Ui.num(e.getValue()[0]))
			.collect(Collectors.toList());
		if (none > 0)
		{
			tip.add("no skill " + Ui.num(none));
		}
		// One recipe can need several skills, so the counts can add up to more than the total.
		return new Use(lead, text + (parts.isEmpty() ? "" : ": " + String.join(", ", parts)),
			("Per skill: " + String.join(", ", tip) + "." + (usedIn ? " Click to see them in Used in." : "")), usedIn);
	}

	private static String count(int n, String noun)
	{
		return Ui.num(n) + " " + noun + (n == 1 ? "" : "s");
	}

	/** "1st", "2nd", "11th", "23rd". */
	static String ordinal(int n)
	{
		int tens = n % 100;
		int ones = n % 10;
		return Ui.num(n) + (tens >= 11 && tens <= 13 ? "th" : ones == 1 ? "st" : ones == 2 ? "nd" : ones == 3 ? "rd" : "th");
	}
}
