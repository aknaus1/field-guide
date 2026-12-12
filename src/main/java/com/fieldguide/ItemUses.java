package com.fieldguide;

import com.fieldguide.GuideData.Equipment;
import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Item;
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
 * What stands out about an item: only what the rest of its page doesn't already show. An item with curated lines
 * (tools/item-uses.json, bundled in the snapshot) shows those, less a "Made from" or "Get it" line the page's own
 * sections already cover; any other gets the gathering methods that use it up and the shops that take it as currency,
 * each a count. Both also get a worn item's rank in its slot when it is near the top, and a high alch that beats
 * selling on the Grand Exchange.
 */
final class ItemUses
{
	/** One line: the lead word, shown brighter, then the rest. */
	static final class Use
	{
		final String lead;
		final String text;
		final String tip;

		Use(String lead, String text, String tip)
		{
			this.lead = lead;
			this.text = text;
			this.tip = tip;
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
	/** A wear rank stands out at this place or better, shared by no more than this many items. */
	static final int TOP_RANK = 5;
	static final int MAX_TIE = 5;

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
	 * The lines that need no prices, in order: the curated lines the page doesn't already cover, wear, then for an
	 * item without curated lines used up and currency. Empty when nothing stands out.
	 */
	List<Use> of(int index)
	{
		Item item = data.items[index];
		List<Use> uses = new ArrayList<>();
		if (item.notes != null)
		{
			for (String[] note : item.notes)
			{
				if (!covered(note[0], index))
				{
					uses.add(new Use(note[0], ": " + note[1], "Field Guide's own note, checked against the Wiki"));
				}
			}
		}
		Use wear = item.equipment == null ? null : wear(item);
		if (wear != null)
		{
			uses.add(wear);
		}
		if (item.notes == null)
		{
			counts(index, uses);
		}
		return uses;
	}

	/** Whether a curated line only repeats one of the page's sections: Made by, or every way to get the item. */
	private boolean covered(String lead, int index)
	{
		boolean made = data.itemMadeBy[index].length > 0;
		if ("Made from".equals(lead))
		{
			return made;
		}
		return "Get it".equals(lead) && (made || data.itemDrops[index].length > 0
			|| data.itemGathering[index].length > 0 || data.itemStock[index].length > 0);
	}

	/** The count lines the page has no section for: used up by gathering, and currency. */
	private void counts(int index, List<Use> uses)
	{
		List<Object[]> usedUp = new ArrayList<>();
		for (Gather g : data.gather)
		{
			if (g.materials != null)
			{
				for (double[] m : g.materials)
				{
					if ((int) m[0] == index)
					{
						// The first skill is the gathering one; later ones are extra requirements.
						usedUp.add(g.skillRows[0]);
						break;
					}
				}
			}
		}
		if (!usedUp.isEmpty())
		{
			uses.add(skills(" by " + count(usedUp.size(), "gathering method"), usedUp));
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
				"Shops that take this as payment, and how many different items they sell for it"));
		}
	}

	/** Whether the item has a high alch value worth a line. */
	static boolean alchs(Item item)
	{
		return item.highAlch != null && item.highAlch > 0;
	}

	/** Whether RuneLite can price the item, so a high alch that beats the Grand Exchange can be found. */
	static boolean priced(Item item)
	{
		return item.tradeable == 1 && item.iconId() > 0;
	}

	/**
	 * The high alch line when alching beats selling at the GE price ({@code ge}) by the settings' minimum, against the
	 * sale after GE tax and paying for the Nature rune the spell uses up, when the settings count them and its price
	 * is known; null otherwise, as the header already shows both values. A price of 0 is one RuneLite doesn't know.
	 */
	static Use alchProfit(int highAlch, long ge, long nature, Profit settings)
	{
		long rune = settings.nature ? Math.max(0, nature) : 0;
		long gain = highAlch - settings.sale(ge) - rune;
		if (ge <= 0 || settings.nature && nature <= 0 || gain < settings.min)
		{
			return null;
		}
		return new Use("High alch", ": " + Ui.num(gain) + " gp more than selling on the GE"
			+ (rune > 0 ? ", after a nature rune" : " (nature rune not counted)"), "High alch " + Ui.num(highAlch)
			+ " gp, GE price " + Ui.num(ge) + " gp" + (rune > 0 ? ", nature rune " + Ui.num(rune) + " gp" : "")
			+ ", from RuneLite's Grand Exchange prices, " + settings.taxNote());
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
	 * The wear line when the item stands out in its slot ({@link #standout}) on the bonus it ranks best on among
	 * the slot's items that give that bonus at all (for a weapon or ammo, an attack or strength bonus); null otherwise,
	 * as Equipment bonuses already shows the slot and every bonus. Ranks count names, so look-alike versions count once.
	 */
	Use wear(Item item)
	{
		int[] r = rank(item);
		if (r == null || !standout(r[1], r[2], r[3]))
		{
			return null;
		}
		Equipment eq = item.equipment;
		double own = bonuses(eq)[r[0]];
		String key = slotKey(eq);
		String amount = r[0] == 12 ? "+" + Ui.qty(own) + "%" : "+" + Ui.num((long) own);
		return new Use("Wear", ": " + (r[3] > 0 ? "joint " : "") + (r[1] == 1 ? "" : ordinal(r[1]) + " ") + "best "
			+ BONUSES[r[0]] + " of "
			+ Ui.num(r[4]) + " " + (key.isEmpty() ? "equipment" : key) + " slot items (" + amount + ")",
			"Its rank by this one bonus among every item worn in the " + (key.isEmpty() ? "same" : key) + " slot"
				+ ("weapon".equals(key) ? " (two-handed weapons included)" : "") + ", each name once. Equal bonuses"
				+ " share a rank.");
	}

	/**
	 * Whether a rank is worth a line: shared with fewer than {@link #MAX_TIE} other items, and the best in the slot or
	 * in the top {@link #TOP_RANK} and the top tenth of the items that give the bonus.
	 */
	static boolean standout(int rank, int giving, int tied)
	{
		return tied < MAX_TIE && (rank == 1 || rank <= TOP_RANK && rank * 10 <= giving);
	}

	/**
	 * The item's best rank in its slot: {bonus, rank, items giving that bonus, other items sharing the rank, items in
	 * the slot}; null when it gives no bonus.
	 */
	int[] rank(Item item)
	{
		Equipment eq = item.equipment;
		String key = slotKey(eq);
		Map<String, double[]> pool = slots.computeIfAbsent(key, this::pool);
		double[] own = bonuses(eq);
		// A weapon or ammo is ranked on what it attacks with, unless it gives no attack bonus at all.
		boolean attacks = false;
		for (int b = 0; b < BONUSES.length; b++)
		{
			attacks |= offence(b) && own[b] > 0 && (key.equals("weapon") || key.equals("ammo"));
		}
		int[] best = null;
		double share = 2;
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
				share = s;
				best = new int[]{b, higher + 1, giving + 1, equal, pool.size()};
			}
		}
		return best;
	}

	/** The slot a pool is keyed by: two-handed weapons rank with the rest. */
	static String slotKey(Equipment eq)
	{
		return "2h".equals(eq.slot) ? "weapon" : Ui.text(eq.slot);
	}

	/** Each item name of a slot with its best value of every bonus. */
	private Map<String, double[]> pool(String key)
	{
		Map<String, double[]> pool = new HashMap<>();
		for (Item item : data.items)
		{
			Equipment eq = item.equipment;
			if (eq != null && key.equals(slotKey(eq)))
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

	static String bonusName(int index)
	{
		return BONUSES[index];
	}

	static double[] bonuses(Equipment eq)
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
	 * The used up line with the gathering skills its methods are in, the most used first, each with its level range:
	 * "Fishing 20–70, Hunter 9". The tooltip gives every skill's count.
	 */
	private static Use skills(String text, List<Object[]> rows)
	{
		Map<String, int[]> bySkill = new HashMap<>();
		for (Object[] row : rows)
		{
			// A level of 0 or less is one the Wiki doesn't give.
			int level = ((Number) row[1]).intValue();
			// Count, lowest and highest known level.
			int[] s = bySkill.computeIfAbsent(Access.title(String.valueOf(row[0])),
				k -> new int[]{0, Integer.MAX_VALUE, -1});
			s[0]++;
			if (level > 0)
			{
				s[1] = Math.min(s[1], level);
				s[2] = Math.max(s[2], level);
			}
		}
		List<Map.Entry<String, int[]>> sorted = bySkill.entrySet().stream()
			.sorted(Comparator.comparingInt((Map.Entry<String, int[]> e) -> -e.getValue()[0])
				.thenComparing(Map.Entry::getKey))
			.collect(Collectors.toList());
		List<String> parts = new ArrayList<>();
		for (Map.Entry<String, int[]> e : sorted)
		{
			int[] s = e.getValue();
			parts.add(e.getKey() + (s[2] < 0 ? "" : " " + (s[1] == s[2] ? s[1] : s[1] + "–" + s[2])));
		}
		return new Use("Used up", text + ": " + String.join(", ", parts), "Per skill: " + sorted.stream()
			.map(e -> e.getKey() + " " + Ui.num(e.getValue()[0])).collect(Collectors.joining(", ")) + ".");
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
