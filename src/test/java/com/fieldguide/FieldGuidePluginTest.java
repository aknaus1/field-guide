package com.fieldguide;

import net.runelite.client.RuneLite;
import net.runelite.client.externalplugins.ExternalPluginManager;

/**
 * Launches a RuneLite client with this plugin loaded, for local development.
 */
public class FieldGuidePluginTest
{
	public static void main(String[] args) throws Exception
	{
		ExternalPluginManager.loadBuiltin(FieldGuidePlugin.class);
		RuneLite.main(args);
	}
}
