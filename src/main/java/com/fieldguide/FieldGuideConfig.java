package com.fieldguide;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup(FieldGuideConfig.GROUP)
public interface FieldGuideConfig extends Config
{
	String GROUP = "fieldguide";

	@ConfigSection(
		name = "Right-click Lookup",
		description = "Where to add a Lookup option that opens the Field Guide page",
		position = 0
	)
	String lookupSection = "lookup";

	@ConfigItem(
		keyName = "lookupInventory",
		name = "Inventory items",
		description = "Add Lookup to items in the inventory, including the inventory beside the bank and shops",
		section = lookupSection,
		position = 1
	)
	default boolean lookupInventory()
	{
		return true;
	}

	@ConfigItem(
		keyName = "lookupBank",
		name = "Bank items",
		description = "Add Lookup to items in the bank",
		section = lookupSection,
		position = 2
	)
	default boolean lookupBank()
	{
		return true;
	}

	@ConfigItem(
		keyName = "lookupEquipment",
		name = "Worn items",
		description = "Add Lookup to worn equipment",
		section = lookupSection,
		position = 3
	)
	default boolean lookupEquipment()
	{
		return true;
	}

	@ConfigItem(
		keyName = "lookupShop",
		name = "Shop items",
		description = "Add Lookup to items in a shop's stock",
		section = lookupSection,
		position = 4
	)
	default boolean lookupShop()
	{
		return true;
	}

	@ConfigItem(
		keyName = "lookupGround",
		name = "Ground items",
		description = "Add Lookup to items on the ground",
		section = lookupSection,
		position = 5
	)
	default boolean lookupGround()
	{
		return true;
	}

	@ConfigItem(
		keyName = "lookupNpc",
		name = "NPCs",
		description = "Add Lookup to NPCs",
		section = lookupSection,
		position = 6
	)
	default boolean lookupNpc()
	{
		return true;
	}

	@ConfigSection(
		name = "Display",
		description = "How pages show their lists",
		position = 10
	)
	String displaySection = "display";

	@ConfigItem(
		keyName = "dimMembers",
		name = "Fade members content",
		description = "On a free-to-play account, fade members-only shops, recipes, locations and drops",
		section = displaySection,
		position = 11
	)
	default boolean dimMembers()
	{
		return true;
	}

	@Range(min = 5, max = 50)
	@ConfigItem(
		keyName = "pageSize",
		name = "Rows per page",
		description = "How many rows a section shows on one page (5 by default)",
		section = displaySection,
		position = 12
	)
	default int pageSize()
	{
		return 5;
	}

	@ConfigItem(
		keyName = "rememberRecent",
		name = "Remember recent lookups",
		description = "List the last pages you opened on the start page; turning this off clears the list",
		section = displaySection,
		position = 14
	)
	default boolean rememberRecent()
	{
		return true;
	}

	@ConfigSection(
		name = "Profit",
		description = "Which profit lines pages show, and how they count GE tax and the nature rune",
		position = 20
	)
	String profitSection = "profit";

	@ConfigItem(
		keyName = "flipProfit",
		name = "Show flip profit",
		description = "On shop rows, show how far to buy the stock down and still profit selling on the GE",
		section = profitSection,
		position = 21
	)
	default boolean flipProfit()
	{
		return true;
	}

	@ConfigItem(
		keyName = "alchProfit",
		name = "Show alch profit",
		description = "In an item's Uses, show when casting High Level Alchemy on it beats selling it on the GE",
		section = profitSection,
		position = 22
	)
	default boolean alchProfit()
	{
		return true;
	}

	@ConfigItem(
		keyName = "recipeProfit",
		name = "Show recipe profit",
		description = "On recipe rows, show what one make costs and earns at GE prices",
		section = profitSection,
		position = 23
	)
	default boolean recipeProfit()
	{
		return true;
	}

	@ConfigItem(
		keyName = "geTax",
		name = "Include GE tax",
		description = "Count the 2% GE tax on what selling there brings (flips, alchs against selling, "
			+ "recipe output); items the GE doesn't tax are never charged it",
		section = profitSection,
		position = 24
	)
	default boolean geTax()
	{
		return true;
	}

	@ConfigItem(
		keyName = "natureRune",
		name = "Include nature rune cost",
		description = "Take the cost of the nature rune that High Level Alchemy uses up off alch profits",
		section = profitSection,
		position = 25
	)
	default boolean natureRune()
	{
		return true;
	}

	@ConfigItem(
		keyName = "hideLocked",
		name = "Hide locked shops in Money makers",
		description = "Leave out shops your account can't trade with yet",
		section = profitSection,
		position = 26
	)
	default boolean hideLocked()
	{
		return false;
	}

	@Range(min = 1)
	@ConfigItem(
		keyName = "minProfit",
		name = "Minimum profit",
		description = "Hide flips, alchs and Money makers rows that make less than this many gp per item; flips"
			+ " stop buying once an item would make less",
		section = profitSection,
		position = 27
	)
	default int minProfit()
	{
		return 1;
	}
}
