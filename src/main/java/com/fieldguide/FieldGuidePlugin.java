package com.fieldguide;

import com.fieldguide.GuideData.Ref;
import com.google.gson.Gson;
import com.google.inject.Provides;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import javax.inject.Inject;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Skill;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.MenuEntryAdded;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarPlayerID;
import net.runelite.api.widgets.Widget;
import net.runelite.api.widgets.WidgetUtil;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.EventBus;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ExternalPluginsChanged;
import net.runelite.client.events.PluginChanged;
import net.runelite.client.events.PluginMessage;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;

@Slf4j
@PluginDescriptor(
	name = "Field Guide",
	description = "Look up items and NPCs: shops, recipes, drops, stats and locations, from a bundled OSRS Wiki snapshot",
	tags = {"item", "npc", "lookup", "shop", "drops", "recipe", "wiki", "location", "shortest path"}
)
public class FieldGuidePlugin extends Plugin
{
	@Inject
	private Client client;

	@Inject
	private FieldGuideConfig config;

	@Inject
	private Gson gson;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ItemManager itemManager;

	@Inject
	private ClientThread clientThread;

	@Inject
	private EventBus eventBus;

	@Inject
	private PluginManager pluginManager;

	@Inject
	private ConfigManager configManager;

	/** The namespace other plugins post page requests to; see {@link #lookup}. */
	static final String NAMESPACE = "fieldguide";
	/** The message another plugin sends (with "reply": its namespace) and gets back: see {@link Access#payload}. */
	static final String SHOP_ACCESS = "shopAccess";
	private static final String PROGRESS_KEY = "progress";
	private static final String BEST_GEAR_SETUP = "Best Gear Setup";
	private static final String BEST_GEAR_SETUP_NAMESPACE = "bestgearsetup";
	/** How many GE prices to look up per frame. */
	private static final int PRICE_BATCH = 2000;
	/** Settings whose change builds the shown page again. */
	private static final Set<String> REFRESH_KEYS = Set.of("dimMembers", "pageSize", "recipeProfit", "flipProfit",
		"alchProfit", "geTax", "natureRune", "minProfit", "hideLocked");

	private final Routing routing = new Routing();
	private volatile GuideData data;
	/** The account's membership, read on the client thread: null while logged out. Pages read it on the EDT. */
	private volatile Boolean members;
	/** What the account has done (quests, levels, diaries): read on the client thread, saved per account. */
	private volatile Access access = Access.NONE;
	/** The {@link Access#payload} subscribers last got, so a level no shop asks about doesn't send it again. */
	private volatile Map<String, Object> sent;
	/** Client thread: read progress at the next tick (login, a level, a finished quest or diary). */
	private boolean readPending;
	private int ticks;
	/** Client thread: progress is being saved, so the RS profile that save creates is this account's. */
	private boolean saving;
	/** Client thread: the real levels last read, so only a level change asks for a new read. */
	private final Map<Skill, Integer> levels = new HashMap<>();
	/** Client thread: the diary reward varbits the snapshot's requirements read. */
	private Set<Integer> diaryVarbits = Collections.emptySet();
	/** Namespaces of the plugins that asked for {@link Access#payload}; each gets it again when it changes. */
	private final Set<String> subscribers = ConcurrentHashMap.newKeySet();
	/** The names of the plugins that are on, or null to read them again (a plugin started, stopped or installed). */
	private volatile Set<String> activePlugins;

	private FieldGuidePanel panel;
	private NavigationButton navButton;
	/** EDT: the bookmarked and recent pages, read from the config once the snapshot has loaded. */
	private Bookmarks bookmarks;
	/** NPC pictures from the game's models; one per start, stopped at shutdown. */
	private NpcIcons npcIcons;

	@Provides
	FieldGuideConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(FieldGuideConfig.class);
	}

	@Override
	protected void startUp()
	{
		npcIcons = new NpcIcons(client, clientThread, executor);
		panel = new FieldGuidePanel(itemManager, new Router(), new Settings());
		navButton = NavigationButton.builder()
			.tooltip("Field Guide")
			.icon(Ui.navIcon())
			.priority(7)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		FieldGuidePanel shown = panel;
		executor.execute(() ->
		{
			GuideData loaded = load();
			SwingUtilities.invokeLater(() ->
			{
				if (panel != shown)
				{
					// Stopped (or restarted) while loading: don't keep this copy alive.
					return;
				}
				data = loaded;
				if (loaded == null)
				{
					shown.loadFailed();
				}
				else
				{
					bookmarks = new Bookmarks(loaded, key -> configManager.getConfiguration(FieldGuideConfig.GROUP, key),
						config::rememberRecent,
						(key, value) -> configManager.setConfiguration(FieldGuideConfig.GROUP, key, value));
					shown.setData(loaded);
					clientThread.invokeLater(() -> dataLoaded(loaded));
				}
			});
		});
		access = Access.load(configManager.getRSProfileConfiguration(FieldGuideConfig.GROUP, PROGRESS_KEY));
		clientThread.invokeLater(this::updateMembers);
	}

	/** Client thread: shops can be answered now; read the account and tell other plugins. */
	private void dataLoaded(GuideData loaded)
	{
		if (data != loaded)
		{
			// Stopped (or restarted) since the load: don't announce data that's gone.
			return;
		}
		Set<Integer> varbits = new HashSet<>();
		for (GuideData.Req req : loaded.reqs)
		{
			if ("diary".equals(req.kind))
			{
				varbits.add(req.varbit);
			}
		}
		diaryVarbits = varbits;
		readPending = true;
		Map<String, Object> ready = new HashMap<>();
		ready.put("version", 1);
		eventBus.post(new PluginMessage(NAMESPACE, "ready", ready));
		sent = null;
		publishChanged();
	}

	@Override
	protected void shutDown()
	{
		Map<String, Object> stopped = new HashMap<>();
		stopped.put("version", 1);
		stopped.put("stopped", true);
		Set<String> told = new HashSet<>(subscribers);
		subscribers.clear();
		sent = null;
		access = Access.NONE;
		// Other plugins' messages and the levels are the client thread's, like every other post and read.
		clientThread.invoke(() ->
		{
			told.forEach(ns -> eventBus.post(new PluginMessage(ns, SHOP_ACCESS, stopped)));
			levels.clear();
		});
		clientToolbar.removeNavigation(navButton);
		navButton = null;
		activePlugins = null;
		panel = null;
		bookmarks = null;
		npcIcons.stop();
		npcIcons = null;
		data = null;
		members = null;
		routing.forget();
	}

	private GuideData load()
	{
		try
		{
			return GuideData.load(gson);
		}
		catch (Exception e)
		{
			log.warn("Field Guide could not read its bundled data", e);
			return null;
		}
	}

	/** Adds Lookup beside the Examine option of NPCs, ground items and items in the enabled interfaces. */
	@Subscribe
	public void onMenuEntryAdded(MenuEntryAdded event)
	{
		GuideData guide = data;
		MenuEntry entry = event.getMenuEntry();
		if (guide == null)
		{
			return;
		}
		if (entry.getType() == MenuAction.EXAMINE_NPC)
		{
			NPC npc = entry.getNpc();
			if (config.lookupNpc() && npc != null)
			{
				// Multiloc NPCs (quest stages, transforming bosses) show as their transformed form.
				NPCComposition shown = npc.getTransformedComposition();
				int id = shown != null ? shown.getId() : npc.getId();
				String name = shown != null ? shown.getName() : npc.getName();
				int index = guide.npcFor(id, name);
				addLookup(entry, index < 0 ? guide.npcFor(npc.getId(), name) : index, true);
			}
			return;
		}
		if (entry.getType() == MenuAction.EXAMINE_ITEM_GROUND)
		{
			if (config.lookupGround())
			{
				addLookup(entry, item(guide, entry.getIdentifier()), false);
			}
			return;
		}
		Widget widget = entry.getWidget();
		if (widget == null || !"Examine".equals(entry.getOption()))
		{
			return;
		}
		int itemId = widget.getItemId();
		boolean wanted;
		switch (WidgetUtil.componentToInterface(widget.getId()))
		{
			case InterfaceID.INVENTORY:
			case InterfaceID.BANKSIDE:
			case InterfaceID.SHARED_BANK_SIDE:
			case InterfaceID.EQUIPMENT_SIDE:
			case InterfaceID.SHOPSIDE:
				wanted = config.lookupInventory();
				break;
			case InterfaceID.BANKMAIN:
				if (widget.getParentId() == InterfaceID.Bankmain.WORNITEMS_CONTAINER)
				{
					wanted = config.lookupEquipment();
					itemId = wornItem(widget);
				}
				else
				{
					wanted = widget.getParentId() == InterfaceID.Bankmain.ITEMS && config.lookupBank();
				}
				break;
			case InterfaceID.SHARED_BANK:
				wanted = config.lookupBank();
				break;
			case InterfaceID.WORNITEMS:
			case InterfaceID.EQUIPMENT:
				wanted = config.lookupEquipment();
				itemId = wornItem(widget);
				break;
			case InterfaceID.SHOPMAIN:
				wanted = config.lookupShop();
				break;
			default:
				wanted = false;
		}
		if (wanted)
		{
			addLookup(entry, item(guide, itemId > 0 ? itemId : entry.getItemId()), false);
		}
	}

	/** A worn-equipment slot draws its item in child 1. */
	private static int wornItem(Widget slot)
	{
		Widget item = slot.getChild(1);
		return item != null ? item.getItemId() : slot.getItemId();
	}

	/** The item record for a game item id, with noted and placeholder ids made canonical. Client thread. */
	private int item(GuideData guide, int itemId)
	{
		if (itemId <= 0)
		{
			return -1;
		}
		int canonical = itemManager.canonicalize(itemId);
		int index = guide.itemForId(canonical);
		return index >= 0 ? index : guide.itemFor(itemId, itemManager.getItemComposition(canonical).getName());
	}

	private void addLookup(MenuEntry entry, int index, boolean npc)
	{
		FieldGuidePanel target = panel;
		NavigationButton button = navButton;
		if (index < 0 || target == null)
		{
			return;
		}
		Ref ref = new Ref(npc, index);
		client.getMenu().createMenuEntry(-1)
			.setOption("Lookup")
			.setTarget(entry.getTarget())
			.setType(MenuAction.RUNELITE)
			.onClick(e -> show(target, button, ref));
	}

	private void show(FieldGuidePanel target, NavigationButton button, Ref ref)
	{
		SwingUtilities.invokeLater(() ->
		{
			target.open(ref);
			clientToolbar.openPanel(button);
		});
	}

	/**
	 * Another plugin (Best Gear Setup) asks for a page: {"item": id} or {"npc": id, "name": optional}. Noted and
	 * placeholder items open the base item. Anything else is ignored.
	 */
	private void lookup(Map<String, Object> request)
	{
		Object item = request == null ? null : request.get("item");
		Object npc = request == null ? null : request.get("npc");
		Object name = request == null ? null : request.get("name");
		if (!(item instanceof Integer) && !(npc instanceof Integer))
		{
			return;
		}
		// Item ids are made canonical through item definitions, which belong to the client thread.
		clientThread.invoke(() ->
		{
			GuideData guide = data;
			FieldGuidePanel target = panel;
			NavigationButton button = navButton;
			if (guide == null || target == null)
			{
				return;
			}
			boolean isNpc = !(item instanceof Integer);
			int index = isNpc ? guide.npcFor((Integer) npc, name instanceof String ? (String) name : null)
				: item(guide, (Integer) item);
			if (index >= 0)
			{
				show(target, button, new Ref(isNpc, index));
			}
		});
	}

	/** Whether a plugin with this name is installed and on. Pages ask per row, so the answer is kept until one changes. */
	private boolean active(String name)
	{
		Set<String> on = activePlugins;
		if (on == null)
		{
			on = new HashSet<>();
			for (Plugin plugin : pluginManager.getPlugins())
			{
				if (pluginManager.isPluginActive(plugin))
				{
					on.add(plugin.getName());
				}
			}
			activePlugins = on;
		}
		return on.contains(name);
	}

	@Subscribe
	public void onPluginChanged(PluginChanged event)
	{
		activePlugins = null;
	}

	@Subscribe
	public void onExternalPluginsChanged(ExternalPluginsChanged event)
	{
		activePlugins = null;
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		updateMembers();
		if (event.getGameState() == GameState.LOGGED_IN)
		{
			readPending = true;
		}
		else if (event.getGameState() == GameState.LOGIN_SCREEN)
		{
			// Logged in again, each skill's first level counts as a change, in case the first read beat the stats.
			levels.clear();
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged event)
	{
		if (event.getVarpId() == VarPlayerID.ACCOUNT_CREDIT)
		{
			updateMembers();
		}
		if (event.getVarbitId() != -1 && diaryVarbits.contains(event.getVarbitId()))
		{
			readPending = true;
		}
	}

	/** A real level change or a skill's first level since login, not each experience drop or boost, asks for a new read. */
	@Subscribe
	public void onStatChanged(StatChanged event)
	{
		Integer before = levels.put(event.getSkill(), event.getLevel());
		if (before == null || before != event.getLevel())
		{
			readPending = true;
		}
	}

	/** Quest and miniquest completion messages ("you've completed a quest"). */
	@Subscribe
	public void onChatMessage(ChatMessage event)
	{
		if (event.getType() == ChatMessageType.GAMEMESSAGE && event.getMessage().contains("completed"))
		{
			readPending = true;
		}
	}

	/** Reads the account when asked, and once a minute in case a quest finished without a message. */
	@Subscribe
	public void onGameTick(GameTick event)
	{
		GuideData guide = data;
		if (guide == null || client.getGameState() != GameState.LOGGED_IN || !readPending && ++ticks % 100 != 0)
		{
			return;
		}
		readPending = false;
		Access now = Access.read(client, guide);
		if (!now.equals(access))
		{
			Set<String> skills = Access.levelChanges(access, now);
			access = now;
			// The first save on an account RuneLite has no RS profile for creates one, and announces it before the
			// value is written: that profile is this account's, so don't reload it as empty.
			saving = true;
			try
			{
				configManager.setRSProfileConfiguration(FieldGuideConfig.GROUP, PROGRESS_KEY, now.save());
			}
			finally
			{
				saving = false;
			}
			// A level-up alone rebuilds the page (its scroll, filters and prices) only if the page checked that skill.
			refreshPanel(publishChanged() ? null : skills);
		}
	}

	/** Logged out, another account's pages use what it had at its last login. */
	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		if (saving)
		{
			return;
		}
		// RuneLite announces a profile change on the thread that caused it; the levels and messages are the client's.
		clientThread.invoke(() ->
		{
			access = Access.load(configManager.getRSProfileConfiguration(FieldGuideConfig.GROUP, PROGRESS_KEY));
			levels.clear();
			readPending = true;
			refreshPanel();
			publishChanged();
		});
	}

	/** Sends what shops sell this account to every subscriber, unless it is what they last got; true if it sent. */
	private boolean publishChanged()
	{
		GuideData guide = data;
		Map<String, Object> payload = guide == null ? null : access.payload(guide);
		if (payload == null || payload.equals(sent))
		{
			return false;
		}
		sent = payload;
		subscribers.forEach(ns -> eventBus.post(new PluginMessage(ns, SHOP_ACCESS, payload)));
		return true;
	}

	/** Sends what shops sell this account to one plugin, in its namespace. */
	private void publish(String namespace)
	{
		GuideData guide = data;
		if (guide != null)
		{
			eventBus.post(new PluginMessage(namespace, SHOP_ACCESS, access.payload(guide)));
		}
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		if (FieldGuideConfig.GROUP.equals(event.getGroup()) && REFRESH_KEYS.contains(event.getKey()))
		{
			refreshPanel();
		}
		if (FieldGuideConfig.GROUP.equals(event.getGroup()) && "rememberRecent".equals(event.getKey())
			&& !config.rememberRecent())
		{
			SwingUtilities.invokeLater(() ->
			{
				if (bookmarks != null)
				{
					bookmarks.clearRecent();
				}
			});
			refreshPanel();
		}
		if (FieldGuideConfig.GROUP.equals(event.getGroup())
			&& (Bookmarks.BOOKMARKS.equals(event.getKey()) || Bookmarks.RECENT.equals(event.getKey())))
		{
			reloadBookmarks();
		}
	}

	/** Another RuneLite profile has its own bookmarks and recent pages. */
	@Subscribe
	public void onProfileChanged(ProfileChanged event)
	{
		reloadBookmarks();
	}

	/** Reads the bookmarks again if the config changed under them (not by their own save), on the EDT. */
	private void reloadBookmarks()
	{
		SwingUtilities.invokeLater(() ->
		{
			FieldGuidePanel shown = panel;
			if (bookmarks != null && bookmarks.reload() && shown != null)
			{
				shown.refreshStart();
			}
		});
	}

	/**
	 * Reads whether the account is members (membership days left), on the client thread. Loading screens, hops and
	 * a lost connection keep the last answer; logged out, it isn't known.
	 */
	private void updateMembers()
	{
		GameState state = client.getGameState();
		if (state == GameState.LOADING || state == GameState.HOPPING || state == GameState.CONNECTION_LOST)
		{
			return;
		}
		Boolean now = state == GameState.LOGGED_IN ? client.getVarpValue(VarPlayerID.ACCOUNT_CREDIT) > 0 : null;
		if (!Objects.equals(now, members))
		{
			members = now;
			refreshPanel();
		}
	}

	/** Builds the shown page again on the EDT, so members marks, dimming and page sizes are current. */
	private void refreshPanel()
	{
		refreshPanel(null);
	}

	/** As {@link #refreshPanel()}, but with {@code skills} (levels changed) only if the page checked one of them. */
	private void refreshPanel(Set<String> skills)
	{
		FieldGuidePanel shown = panel;
		if (shown != null)
		{
			SwingUtilities.invokeLater(() -> shown.refresh(skills));
		}
	}

	/** What pages read: the cached membership and the display settings. */
	private final class Settings implements Pages.Context
	{
		@Override
		public Boolean members()
		{
			return members;
		}

		@Override
		public Access access()
		{
			return access;
		}

		@Override
		public boolean dimMembers()
		{
			return config.dimMembers();
		}

		@Override
		public Bookmarks bookmarks()
		{
			return bookmarks;
		}

		@Override
		public int rowsPerPage()
		{
			return Math.max(5, Math.min(50, config.pageSize()));
		}

		@Override
		public boolean recipeProfit()
		{
			return config.recipeProfit();
		}

		@Override
		public boolean flipProfit()
		{
			return config.flipProfit();
		}

		@Override
		public boolean alchProfit()
		{
			return config.alchProfit();
		}

		@Override
		public Profit profit()
		{
			return new Profit(config.geTax(), config.natureRune(), config.minProfit());
		}

		@Override
		public boolean hideLocked()
		{
			return config.hideLocked();
		}

		/** Prices a batch per frame, so a long list doesn't hold up the game, then answers on the EDT. */
		@Override
		public void gePrices(int[] ids, Consumer<Map<Integer, Long>> prices)
		{
			Map<Integer, Long> got = new HashMap<>();
			int[] next = {0};
			// A task that returns false stays queued for the next frame.
			clientThread.invokeLater(() ->
			{
				int to = Math.min(ids.length, next[0] + PRICE_BATCH);
				for (int i = next[0]; i < to; i++)
				{
					got.put(ids[i], (long) itemManager.getItemPrice(ids[i]));
				}
				next[0] = to;
				if (to < ids.length)
				{
					return false;
				}
				SwingUtilities.invokeLater(() -> prices.accept(got));
				return true;
			});
		}

		@Override
		public JLabel npcIcon(GuideData.Npc npc)
		{
			NpcIcons icons = npcIcons;
			return icons == null ? Ui.npcIcon() : icons.icon(npc);
		}

		@Override
		public boolean bestSetupInstalled()
		{
			// Only Best Gear Setup 1.1.5 and later answer "lookup", and those subscribe to shopAccess when they start.
			return active(BEST_GEAR_SETUP) && subscribers.contains(BEST_GEAR_SETUP_NAMESPACE);
		}

		@Override
		public void bestSetup(int npcId, String name, int level)
		{
			Map<String, Object> request = new HashMap<>();
			request.put("npc", npcId);
			if (name != null)
			{
				request.put("name", name);
			}
			if (level > 0)
			{
				request.put("level", level);
			}
			// Best Gear Setup's own menu opens it from the client thread; ask from there too.
			clientThread.invoke(() -> eventBus.post(new PluginMessage(BEST_GEAR_SETUP_NAMESPACE, "lookup", request)));
		}

		@Override
		public void gePrice(int itemId, LongConsumer price)
		{
			// Item definitions belong to the client thread; the label belongs to the EDT.
			clientThread.invoke(() ->
			{
				long value = itemManager.getItemPrice(itemId);
				SwingUtilities.invokeLater(() -> price.accept(value));
			});
		}
	}

	@Subscribe
	public void onPluginMessage(PluginMessage message)
	{
		if (NAMESPACE.equals(message.getNamespace()) && "lookup".equals(message.getName()))
		{
			lookup(message.getData());
			return;
		}
		if (NAMESPACE.equals(message.getNamespace()) && SHOP_ACCESS.equals(message.getName()))
		{
			Object reply = message.getData() == null ? null : message.getData().get("reply");
			if (reply instanceof String && !((String) reply).isEmpty() && !NAMESPACE.equals(reply))
			{
				subscribers.add((String) reply);
				clientThread.invoke(() -> publish((String) reply));
			}
			return;
		}
		routing.onMessage(message);
	}

	/**
	 * Shortest Path, or GPS for shown routes when it is on (GPS also reads Shortest Path's messages, so sending to
	 * both would route twice). Travel times always come from Shortest Path. Which plugin is on is checked per call.
	 */
	private final class Router implements Routing.Router
	{
		private static final String SHORTEST_PATH = "Shortest Path";
		private static final String GPS = "GPS";

		@Override
		public boolean canMeasure()
		{
			return client.getGameState() == GameState.LOGGED_IN && active(SHORTEST_PATH);
		}

		@Override
		public boolean canRoute()
		{
			return client.getGameState() == GameState.LOGGED_IN && (active(GPS) || active(SHORTEST_PATH));
		}

		@Override
		public boolean installed()
		{
			return active(GPS) || active(SHORTEST_PATH);
		}

		@Override
		public void route(Object target)
		{
			post(Routing.path(active(GPS) ? Routing.GPS : Routing.SHORTEST_PATH, target));
		}

		@Override
		public void clear()
		{
			post(Routing.clear(active(GPS) ? Routing.GPS : Routing.SHORTEST_PATH));
		}

		@Override
		public void measure(Object target, Consumer<Routing.Result> result)
		{
			post(routing.query(target, r -> SwingUtilities.invokeLater(() -> result.accept(r))));
		}

		@Override
		public void forget()
		{
			routing.forget();
		}

		/** Route plugins read the player's position when they handle a message, so post on the client thread. */
		private void post(PluginMessage message)
		{
			clientThread.invoke(() -> eventBus.post(message));
		}
	}
}
