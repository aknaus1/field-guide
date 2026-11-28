package com.fieldguide;

import com.fieldguide.GuideData.Drop;
import com.fieldguide.GuideData.Npc;
import java.util.Set;

/**
 * What one drop row's rate means in kills (tries, for a source that isn't killed): how many it takes to reach a chance
 * of at least one drop, and how many per drop on average. Other rows for the same item aren't counted.
 */
final class DropOdds
{
	/** The Wiki's drop types other than combat, which lead a row's notes ("thieving", "reward; (m)"). */
	static final Set<String> NOT_KILLED = Set.of("reward", "hunter", "thieving", "fishing", "sailing", "woodcutting",
		"crafting", "farming", "mining", "construction", "firemaking", "smithing", "agility");

	private DropOdds()
	{
	}

	/** Whether the rate is one real chance, so the kill counts mean something; "Always" and unknown rates aren't. */
	static boolean applies(double rarity, double rolls)
	{
		return rarity > 0 && rarity < 1 && rolls > 0;
	}

	/** Whether a row's figures are rough: the Wiki marks its rate approximate, or it gives a fractional roll count. */
	static boolean rough(Drop drop)
	{
		return (drop.flags & GuideData.APPROXIMATE) != 0 || drop.rolls != Math.rint(drop.rolls);
	}

	/** Whether a row's drop comes from killing its source: an NPC, and notes that name no other drop type. */
	static boolean killed(Npc source, String notes)
	{
		return !source.isOther() && !NOT_KILLED.contains(notes.split(";")[0].trim());
	}

	/** Kills for this chance (0 to 1, exclusive) of at least one drop; at least 1. */
	static double kills(double rarity, double rolls, double chance)
	{
		return Math.max(1, Math.ceil(Math.log1p(-chance) / (rolls * Math.log1p(-rarity)) - 1e-9));
	}

	/** The chance of at least one drop in this many kills. */
	static double chance(double rarity, double rolls, double kills)
	{
		return -Math.expm1(kills * rolls * Math.log1p(-rarity));
	}

	/** Kills per drop on average: each kill gives rolls × rarity drops. */
	static double average(double rarity, double rolls)
	{
		return 1 / (rolls * rarity);
	}

	/** The short form shown in the row, such as "50% by 355 · 90% by 1,179" ("~355" when rough). */
	static String brief(double rarity, double rolls, boolean rough)
	{
		String about = rough ? "~" : "";
		return "50% by " + about + Ui.qty(kills(rarity, rolls, 0.5)) + " · 90% by " + about
			+ Ui.qty(kills(rarity, rolls, 0.9));
	}

	/** The fuller wording, as a tooltip; {@code killed} says kills, else tries. */
	static String full(double rarity, double rolls, boolean rough, boolean killed)
	{
		String about = rough ? "~" : "";
		double each = average(rarity, rolls);
		// More than one drop a kill on average reads better the other way up.
		String average = each <= 1 ? about + Ui.qty(Math.round(10 / each) / 10.0) + " per " + (killed ? "kill" : "try")
			: "1 per " + about + Ui.qty(each < 10 ? Math.round(each * 10) / 10.0 : Math.round(each))
			+ (killed ? " kills" : " tries");
		return "<html>" + (killed ? "Kills" : "Tries") + " for at least one drop at this row's rate:<br>50% by " + about
			+ Ui.qty(kills(rarity, rolls, 0.5)) + "<br>90% by " + about + Ui.qty(kills(rarity, rolls, 0.9))
			+ "<br>99% by " + about + Ui.qty(kills(rarity, rolls, 0.99)) + "<br>On average " + average;
	}
}
