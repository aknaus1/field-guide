package com.fieldguide;

import com.fieldguide.GuideData.Req;
import com.fieldguide.GuideData.Stock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import net.runelite.api.Client;
import net.runelite.api.Quest;
import net.runelite.api.QuestState;
import net.runelite.api.Skill;

/**
 * What the player has done (finished quests, real skill levels, claimed diary rewards) and what that opens: whether
 * a shop sells a row to them, and at which of its prices, and which recipe and gathering levels they lack. A
 * requirement is met, unmet, or unknown: one the plugin can't check, or any while the account's progress hasn't been
 * read yet. Unknown is never treated as met. Immutable, so pages on the EDT and messages on the client thread share one.
 */
final class Access
{
	/** No account read yet: every requirement is unknown. */
	static final Access NONE = new Access(false, Collections.emptySet(), Collections.emptyMap(), Collections.emptySet());

	private static final Map<String, String> REGIONS = new HashMap<>();

	static
	{
		REGIONS.put("LUMBRIDGE", "Lumbridge & Draynor");
		REGIONS.put("WESTERN", "Western Provinces");
		REGIONS.put("KOUREND", "Kourend & Kebos");
	}

	/** Whether this account's progress has been read (now, or at its last login). */
	final boolean known;
	private final Set<String> quests;
	private final Map<String, Integer> skills;
	private final Set<Integer> varbits;

	private Access(boolean known, Set<String> quests, Map<String, Integer> skills, Set<Integer> varbits)
	{
		this.known = known;
		this.quests = quests;
		this.skills = skills;
		this.varbits = varbits;
	}

	/** Reads every real level, and the quests and diaries the snapshot's requirements ask about. Client thread, logged in. */
	static Access read(Client client, GuideData data)
	{
		Set<String> quests = new TreeSet<>();
		Map<String, Integer> skills = new TreeMap<>();
		Set<Integer> varbits = new TreeSet<>();
		for (Skill skill : Skill.values())
		{
			// Before the stats arrive a level reads 0: leave it unknown rather than short.
			int level = client.getRealSkillLevel(skill);
			if (level > 0)
			{
				skills.put(skill.name(), level);
			}
		}
		for (Req req : data.reqs)
		{
			if ("quest".equals(req.kind))
			{
				Quest quest = quest(req.quest);
				if (quest != null && quest.getState(client) == QuestState.FINISHED)
				{
					quests.add(req.quest);
				}
			}
			else if ("diary".equals(req.kind) && client.getVarbitValue(req.varbit) >= 1)
			{
				varbits.add(req.varbit);
			}
		}
		return new Access(true, quests, skills, varbits);
	}

	/** As saved per account: "q=A,B;s=ATTACK:99,...;v=4537,...". */
	String save()
	{
		List<String> levels = new ArrayList<>();
		skills.forEach((skill, level) -> levels.add(skill + ":" + level));
		return "q=" + String.join(",", quests) + ";s=" + String.join(",", levels) + ";v="
			+ String.join(",", varbits.stream().map(String::valueOf).toArray(String[]::new));
	}

	/** An account's saved progress; {@link #NONE} when there is none or it can't be read. */
	static Access load(String saved)
	{
		if (saved == null || !saved.startsWith("q="))
		{
			return NONE;
		}
		Set<String> quests = new TreeSet<>();
		Map<String, Integer> skills = new TreeMap<>();
		Set<Integer> varbits = new TreeSet<>();
		try
		{
			for (String part : saved.split(";"))
			{
				String[] kv = part.split("=", 2);
				for (String value : kv.length < 2 || kv[1].isEmpty() ? new String[0] : kv[1].split(","))
				{
					if (kv[0].equals("q"))
					{
						quests.add(value);
					}
					else if (kv[0].equals("s"))
					{
						String[] level = value.split(":");
						skills.put(level[0], Integer.parseInt(level[1]));
					}
					else if (kv[0].equals("v"))
					{
						varbits.add(Integer.parseInt(value));
					}
				}
			}
		}
		catch (RuntimeException e)
		{
			return NONE;
		}
		return new Access(true, quests, skills, varbits);
	}

	@Override
	public boolean equals(Object o)
	{
		if (!(o instanceof Access))
		{
			return false;
		}
		Access other = (Access) o;
		return known == other.known && quests.equals(other.quests) && skills.equals(other.skills)
			&& varbits.equals(other.varbits);
	}

	/**
	 * The skills whose level differs between two reads (read in only one of them included), in {@link #skillKey}
	 * form; null when more than levels changed (quests, diaries, or whether the account is known).
	 */
	static Set<String> levelChanges(Access before, Access now)
	{
		if (before.known != now.known || !before.quests.equals(now.quests) || !before.varbits.equals(now.varbits))
		{
			return null;
		}
		Set<String> changed = new HashSet<>(before.skills.keySet());
		changed.addAll(now.skills.keySet());
		changed.removeIf(skill -> Objects.equals(before.skills.get(skill), now.skills.get(skill)));
		return changed;
	}

	/** The key a skill's level is kept under ("HERBLORE"), from a recipe row's name ("Herblore", "cooking"). */
	static String skillKey(String name)
	{
		return title(name).toUpperCase(Locale.ROOT);
	}

	/** The account's real level, or null while the skill hasn't been read. */
	Integer level(String skill)
	{
		return skills.get(skillKey(skill));
	}

	/** Adds the skills a requirement (and every part of it) checks a level of. */
	static void skills(GuideData data, int index, Set<String> into)
	{
		Req req = index < 0 ? null : data.reqs[index];
		if (req != null && "skill".equals(req.kind))
		{
			into.add(req.skill);
		}
		for (int part : req == null || req.of == null ? new int[0] : req.of)
		{
			skills(data, part, into);
		}
	}

	@Override
	public int hashCode()
	{
		return save().hashCode() * 31 + (known ? 1 : 0);
	}

	/** Whether the player meets a requirement: TRUE, FALSE, or null when it can't be checked or isn't known yet. */
	Boolean meets(GuideData data, int index)
	{
		if (index < 0)
		{
			return Boolean.TRUE;
		}
		Req req = data.reqs[index];
		switch (req.kind)
		{
			case "quest":
				return !known || quest(req.quest) == null ? null : quests.contains(req.quest);
			case "skill":
				Integer level = skills.get(req.skill);
				return !known || level == null ? null : level >= req.level;
			case "diary":
				return !known ? null : varbits.contains(req.varbit);
			case "all":
			case "any":
			case "count":
				int met = 0;
				int unsure = 0;
				for (int part : req.of)
				{
					Boolean answer = meets(data, part);
					met += Boolean.TRUE.equals(answer) ? 1 : 0;
					unsure += answer == null ? 1 : 0;
				}
				int needed = req.kind.equals("all") ? req.of.length : req.kind.equals("any") ? 1 : req.count;
				return met >= needed ? Boolean.TRUE : met + unsure >= needed ? null : Boolean.FALSE;
			default:
				return null;
		}
	}

	/** A requirement as a player reads it: "Lunar Diplomacy", "99 Attack", "Lumbridge & Draynor hard diary". */
	static String text(GuideData data, int index)
	{
		Req req = data.reqs[index];
		switch (req.kind)
		{
			case "quest":
				Quest quest = quest(req.quest);
				return quest != null ? quest.getName() : req.quest;
			case "skill":
				return req.level + " " + title(req.skill);
			case "diary":
				return REGIONS.getOrDefault(req.region, title(req.region)) + " " + req.tier.toLowerCase(Locale.ROOT)
					+ " diary";
			case "count":
				String parent = parentQuest(data, req.of);
				return parent != null ? req.count + " " + parent + " subquest" + (req.count == 1 ? "" : "s")
					: req.count + " of " + join(data, req.of, ", ");
			case "any":
				return join(data, req.of, " or ");
			case "all":
				return join(data, req.of, ", ");
			default:
				return req.why;
		}
	}

	/** What the player still needs of a requirement: the parts of an "all" they haven't met, or the whole. */
	String missing(GuideData data, int index)
	{
		Req req = data.reqs[index];
		if (!"all".equals(req.kind))
		{
			return text(data, index);
		}
		List<String> parts = new ArrayList<>();
		for (int part : req.of)
		{
			if (!Boolean.TRUE.equals(meets(data, part)))
			{
				parts.add(missing(data, part));
			}
		}
		return String.join(", ", parts);
	}

	/**
	 * What [skill, level, xp, boostable] rows ask that the account's real levels are known not to reach, as a player
	 * reads it ("72 Herblore (boostable), 60 Crafting"), and its levels in those skills ("Herblore 65, Crafting 41");
	 * null when nothing is known to be short. A skill not read, or a level the Wiki doesn't give, never counts as short.
	 */
	String[] levelsShort(Object[][] rows)
	{
		List<String> needs = new ArrayList<>();
		List<String> have = new ArrayList<>();
		for (Object[] row : !known || rows == null ? new Object[0][] : rows)
		{
			String skill = title((String) row[0]);
			Integer level = level(skill);
			int needed = ((Number) row[1]).intValue();
			if (level != null && needed > level)
			{
				needs.add(needed + " " + skill + (((Number) row[3]).intValue() == 1 ? " (boostable)" : ""));
				have.add(skill + " " + level);
			}
		}
		return needs.isEmpty() ? null : new String[]{String.join(", ", needs), String.join(", ", have)};
	}

	/** Whether a stock row sells to the player, and at which price. */
	enum Status
	{
		/** On sale to them. */
		OPEN,
		/** They don't meet what the shop or row needs. */
		LOCKED,
		/** It needs something not known yet (logged out, never seen) or not checkable. */
		UNKNOWN
	}

	/** A stock row for this player: its status, the price they pay, and what it needs or what cheapens it. */
	static final class Offer
	{
		final Status status;
		final int price;
		final int currency;
		/** While locked or unknown: what is missing. Open at a discount: the requirement that gives it. Else null. */
		final String reason;
		/** Whether a cheaper price applies than the row's highest. */
		final boolean discounted;

		Offer(Status status, int price, int currency, String reason, boolean discounted)
		{
			this.status = status;
			this.price = price;
			this.currency = currency;
			this.reason = reason;
			this.discounted = discounted;
		}

		/** Membership is checked live, independently of saved quest and skill progress. */
		Offer forMembership(Boolean member, int members)
		{
			if (members == 0 || Boolean.TRUE.equals(member) || member == null && status == Status.LOCKED)
			{
				return this;
			}
			Status required = member == null ? Status.UNKNOWN : Status.LOCKED;
			String need = status == required ? reason + "; membership" : "membership";
			return new Offer(required, price, currency, need, false);
		}
	}

	/**
	 * Selling to a shop for {@code pay}: only the shop's own requirements apply, as a stock row's are about buying.
	 * Locked or unknown, the reason says what is missing.
	 */
	Offer selling(GuideData data, int shop, int pay, int currency)
	{
		List<String> missing = new ArrayList<>();
		boolean locked = shopLocked(data, shop, missing);
		return missing.isEmpty() ? new Offer(Status.OPEN, pay, currency, null, false)
			: new Offer(locked ? Status.LOCKED : Status.UNKNOWN, pay, currency, String.join("; ", missing), false);
	}

	/** Every shop requirement is mandatory. A known failure decides access even if another is unknown. */
	private boolean shopLocked(GuideData data, int shop, List<String> missing)
	{
		boolean locked = false;
		for (int req : data.shops[shop].req)
		{
			Boolean answer = meets(data, req);
			if (!Boolean.TRUE.equals(answer))
			{
				missing.add(missing(data, req));
				locked |= Boolean.FALSE.equals(answer);
			}
		}
		return locked;
	}

	/** A planned purchase requires access to the shop, the item and the selected currency. */
	Offer offer(GuideData data, Stock stock, Boolean member)
	{
		Offer offer = offer(data, stock);
		int currency = offer.currency < 0 ? 0 : data.items[offer.currency].members;
		return offer.forMembership(member, data.shops[stock.shop].members | data.items[stock.item].members | currency);
	}

	/** The row's offer for this player. */
	Offer offer(GuideData data, Stock stock)
	{
		List<String> missing = new ArrayList<>();
		boolean locked = shopLocked(data, stock.shop, missing);
		int[][] offers = stock.offers.length == 0 ? new int[][]{{stock.price, stock.currency, -1}} : stock.offers;
		int[] best = null;
		int highest = 0;
		Set<String> rowMissing = new HashSet<>();
		boolean rowUnsure = false;
		List<String> rowOrder = new ArrayList<>();
		for (int[] offer : offers)
		{
			highest = Math.max(highest, offer[0]);
			Boolean answer = meets(data, offer[2]);
			if (Boolean.TRUE.equals(answer))
			{
				if (best == null || offer[0] < best[0])
				{
					best = offer;
				}
			}
			else
			{
				rowUnsure |= answer == null;
				String need = missing(data, offer[2]);
				if (rowMissing.add(need))
				{
					rowOrder.add(need);
				}
			}
		}
		if (best == null)
		{
			// The cheapest requirement isn't always the easiest; show the first, as the Wiki lists them.
			missing.add(rowOrder.isEmpty() ? "" : rowOrder.get(0));
			// Prices are alternatives: this row alone locks only when every price is ruled out.
			locked |= !rowUnsure;
		}
		if (!missing.isEmpty())
		{
			int[] shown = best != null ? best : offers[0];
			return new Offer(locked ? Status.LOCKED : Status.UNKNOWN, shown[0], shown[1], String.join("; ", missing),
				false);
		}
		boolean discounted = best[0] < highest;
		return new Offer(Status.OPEN, best[0], best[1], discounted && best[2] >= 0 ? text(data, best[2]) : null,
			discounted);
	}

	/**
	 * What shops sell this player, for another plugin: {"version": 1, "known": whether progress has been read,
	 * "coins": {item id: cheapest coin price}, "other": {item id: "90,000 Tokkul"} for items no open coin row sells}.
	 * Every id of an item record is listed. Only plain JDK types, as plugins don't share classes.
	 */
	Map<String, Object> payload(GuideData data)
	{
		int coinsItem = data.itemForId(995);
		Map<Integer, Integer> coins = new HashMap<>();
		Map<Integer, int[]> other = new HashMap<>();
		Map<Integer, String> otherName = new HashMap<>();
		for (Stock stock : data.stock)
		{
			Offer offer = offer(data, stock);
			int[] ids = data.items[stock.item].ids;
			if (offer.status != Status.OPEN || ids == null)
			{
				continue;
			}
			for (int id : ids)
			{
				if (offer.currency == coinsItem && coinsItem >= 0)
				{
					coins.merge(id, offer.price, Math::min);
				}
				else if (!other.containsKey(id) || other.get(id)[0] > offer.price)
				{
					other.put(id, new int[]{offer.price});
					otherName.put(id, String.format(Locale.ROOT, "%,d %s", offer.price, currencyName(data, stock, offer)));
				}
			}
		}
		Map<Integer, String> others = new HashMap<>();
		otherName.forEach((id, name) ->
		{
			if (!coins.containsKey(id))
			{
				others.put(id, name);
			}
		});
		// Every subscriber gets the same map, so none of them can change what the others see.
		Map<String, Object> payload = new HashMap<>();
		payload.put("version", 1);
		payload.put("known", known);
		payload.put("coins", Collections.unmodifiableMap(coins));
		payload.put("other", Collections.unmodifiableMap(others));
		return Collections.unmodifiableMap(payload);
	}

	/** An offer's currency name: its item's, or the row's own, named first in its notes. */
	static String currencyName(GuideData data, Stock stock, Offer offer)
	{
		if (offer.currency >= 0)
		{
			return data.items[offer.currency].name;
		}
		int split = stock.notes.indexOf("; ");
		return split < 0 ? stock.notes : stock.notes.substring(0, split);
	}

	/** The quest every part is a subquest of ("Recipe for Disaster - Pirate Pete"), or null. */
	private static String parentQuest(GuideData data, int[] parts)
	{
		String parent = null;
		for (int part : parts)
		{
			Req req = data.reqs[part];
			Quest quest = "quest".equals(req.kind) ? quest(req.quest) : null;
			int dash = quest == null ? -1 : quest.getName().indexOf(" - ");
			String name = dash < 0 ? null : quest.getName().substring(0, dash);
			if (name == null || parent != null && !parent.equals(name))
			{
				return null;
			}
			parent = name;
		}
		return parent;
	}

	private static String join(GuideData data, int[] parts, String separator)
	{
		List<String> texts = new ArrayList<>();
		for (int part : parts)
		{
			texts.add(text(data, part));
		}
		return String.join(separator, texts);
	}

	/** "HERBLORE", "herblore" or "Herblore" as "Herblore". */
	static String title(String constant)
	{
		String lower = constant.toLowerCase(Locale.ROOT).replace('_', ' ');
		return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
	}

	/** RuneLite's quests by constant name, for the requirement checks every shop row makes. */
	private static final Map<String, Quest> QUESTS = new HashMap<>();

	static
	{
		for (Quest quest : Quest.values())
		{
			QUESTS.put(quest.name(), quest);
		}
	}

	/** RuneLite's quest for a constant name, or null when this client has none by that name. */
	static Quest quest(String name)
	{
		return name == null ? null : QUESTS.get(name);
	}

}
