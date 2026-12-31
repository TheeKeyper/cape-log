package com.capelog;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.chat.ChatMessageBuilder;
import net.runelite.client.chat.ChatMessageManager;
import net.runelite.client.chat.QueuedMessage;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
import net.runelite.client.events.RuneScapeProfileChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStats;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.ImageUtil;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@PluginDescriptor(
	name = "Cape Log",
	internalName = "cape-log",
	description = "A collection log for everything worn in the cape slot.",
	tags = {"cape", "cloak", "collection", "log", "skillcape", "max", "quiver", "checklist"}
)
public class CapeLogPlugin extends Plugin
{
	private static final Logger log = LoggerFactory.getLogger(CapeLogPlugin.class);

	// The game runs this once for each item in the player's collection log, when the log's Search is clicked. The second
	// thing it is given is the item's number.
	private static final int COLLECTION_LOG_ITEM_SCRIPT = 4100;
	// After logging in, the game sends the inventory and worn items. If one hasn't come after this many ticks, it is empty.
	private static final int TICKS_TO_WAIT = 5;
	// How many items Refresh list looks at in one go, so the game doesn't freeze.
	private static final int ITEMS_AT_ONCE = 1500;

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ClientToolbar clientToolbar;

	@Inject
	private ChatMessageManager chatMessageManager;

	@Inject
	private ConfigManager configManager;

	@Inject
	private ItemManager itemManager;

	@Inject
	private OverlayManager overlayManager;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private OkHttpClient okHttpClient;

	@Inject
	private Gson gson;

	@Inject
	private CapeLogConfig config;

	@Inject
	private CapeLogStorage storage;

	@Inject
	private CapeLogOverlay overlay;

	private CapeBook book;
	private CapePictures pictures;
	private CapeLogPanel panel;
	private NavigationButton navButton;

	// The account whose log is loaded, or null. Guarded by the book.
	private String account;

	// Only used on the game's thread.
	private boolean carriedChanged;
	private int ticksLoggedIn;

	// For Import capes: the cape items seen in the bank and in the game's collection log since this account logged in.
	private final Set<Integer> inBank = ConcurrentHashMap.newKeySet();
	private final Set<Integer> inCollectionLog = ConcurrentHashMap.newKeySet();
	private volatile boolean bankSeen;
	private volatile boolean collectionLogSeen;
	private volatile boolean collectionLogOpen;

	@Provides
	CapeLogConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(CapeLogConfig.class);
	}

	@Override
	protected void startUp() throws IOException
	{
		Filepath directory = getPluginDirectory();
		storage.init(directory);
		book = new CapeBook(CapeList.load(gson));
		panel = new CapeLogPanel(this);
		pictures = new CapePictures(okHttpClient, executor, directory, panel::repaintLog);

		BufferedImage icon = ImageUtil.loadImageResource(getClass(), "capelog_icon.png");
		navButton = NavigationButton.builder()
			.tooltip("Cape Log")
			.icon(icon)
			.priority(6)
			.panel(panel)
			.build();
		clientToolbar.addNavigation(navButton);
		overlayManager.add(overlay);
		loadAccount();
	}

	@Override
	protected void shutDown()
	{
		storage.flushBackups();
		clientToolbar.removeNavigation(navButton);
		overlayManager.remove(overlay);
		overlay.clear();

		synchronized (book)
		{
			account = null;
		}

		CapeLogPanel closing = panel;
		CapePictures stopping = pictures;
		SwingUtilities.invokeLater(() ->
		{
			closing.closeWindows();
			stopping.stop();
		});
		panel = null;
	}

	// ---- The account that is logged in ----

	/** Switches to whichever OSRS account is logged in. Reads its log away from the game's thread. */
	private void loadAccount()
	{
		String now = storage.account();

		synchronized (book)
		{
			account = null;
			book.load(new LogData());
		}

		inBank.clear();
		inCollectionLog.clear();
		bankSeen = false;
		collectionLogSeen = false;
		refreshViews();

		if (now == null)
		{
			return;
		}

		executor.execute(() ->
		{
			LogData data = storage.load(now);

			synchronized (book)
			{
				if (!now.equals(storage.account()) || panel == null)
				{
					// Switched again in the meantime: that account loads by itself.
					return;
				}

				book.load(data);
				account = now;
			}

			refreshViews();
			clientThread.invokeLater(() ->
			{
				carriedChanged = true;
			});
		});
	}

	/** Saves the log. Call while holding the book's lock. */
	private void save()
	{
		if (account != null)
		{
			storage.save(account, book.data());
		}
	}

	/** Makes a change to the log, saves it and shows it. */
	private void change(Consumer<CapeBook> what)
	{
		synchronized (book)
		{
			if (account == null)
			{
				return;
			}

			what.accept(book);
			save();
		}

		refreshViews();
	}

	private void refreshViews()
	{
		List<CapeBook.Row> rows;
		boolean loggedIn;

		synchronized (book)
		{
			rows = book.rows();
			loggedIn = account != null;
		}

		if (!config.showBonus())
		{
			rows.removeIf(row -> CapeList.BONUS.equals(row.group));
		}

		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				panel.setData(rows, loggedIn);
			}
		});
	}

	@Subscribe
	public void onRuneScapeProfileChanged(RuneScapeProfileChanged event)
	{
		loadAccount();
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event)
	{
		refreshViews();
		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				panel.settingsChanged();
			}
		});
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event)
	{
		GameState state = event.getGameState();

		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING || state == GameState.LOGGING_IN)
		{
			ticksLoggedIn = 0;
			carriedChanged = true;
			collectionLogOpen = false;
		}

		if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING)
		{
			executor.execute(storage::flushBackups);
		}
	}

	// ---- Seeing capes ----

	@Subscribe
	public void onItemContainerChanged(ItemContainerChanged event)
	{
		int id = event.getContainerId();

		if (id == InventoryID.INV || id == InventoryID.WORN)
		{
			carriedChanged = true;
		}
		else if (id == InventoryID.BANK)
		{
			Set<Integer> found = new HashSet<>();
			findCapes(event.getItemContainer(), found);
			inBank.addAll(found);
			inBank.retainAll(found);
			bankSeen = true;
		}
	}

	@Subscribe
	public void onGameTick(GameTick event)
	{
		ticksLoggedIn++;
		collectionLogOpen = client.getWidget(InterfaceID.Collection.UNIVERSE) != null;

		// Everything the game sends in a tick has arrived by now, so a cape that is being put on is never seen as gone.
		if (carriedChanged && checkCarried())
		{
			carriedChanged = false;
		}
	}

	@Subscribe
	public void onScriptPreFired(ScriptPreFired event)
	{
		if (event.getScriptId() != COLLECTION_LOG_ITEM_SCRIPT || event.getScriptEvent() == null)
		{
			return;
		}

		Object[] arguments = event.getScriptEvent().getArguments();

		if (arguments != null && arguments.length > 1 && arguments[1] instanceof Integer)
		{
			int id = capeId((Integer) arguments[1]);

			if (id >= 0)
			{
				inCollectionLog.add(id);
			}

			collectionLogSeen = true;
		}
	}

	/** Logs new capes in the inventory or worn. Returns false while the game hasn't sent everything yet. */
	private boolean checkCarried()
	{
		ItemContainer inventory = client.getItemContainer(InventoryID.INV);
		ItemContainer worn = client.getItemContainer(InventoryID.WORN);

		if ((inventory == null || worn == null) && ticksLoggedIn < TICKS_TO_WAIT)
		{
			return false;
		}

		Set<Integer> items = new LinkedHashSet<>();
		findCapes(inventory, items);
		findCapes(worn, items);
		CapeBook.Result result;
		List<CapeBook.Row> logged;

		synchronized (book)
		{
			if (account == null)
			{
				// Asked for again once the log has been read.
				return true;
			}

			result = book.carried(items, System.currentTimeMillis());
			logged = book.rowsOf(result.logged);

			if (result.changed)
			{
				save();
			}
		}

		if (result.changed)
		{
			refreshViews();
		}

		announce(logged);
		return true;
	}

	/** Adds the item numbers of the capes in a container. */
	private void findCapes(ItemContainer container, Set<Integer> into)
	{
		if (container == null)
		{
			return;
		}

		for (Item item : container.getItems())
		{
			int id = capeId(item.getId());

			if (id >= 0)
			{
				into.add(id);
			}
		}
	}

	/**
	 * The item number the log knows this item by, or -1 if it isn't a cape on the log. An empty bank placeholder is not a
	 * cape. The number itself comes first: some copies only look like the real thing once RuneLite has converted them.
	 */
	private int capeId(int item)
	{
		if (item <= 0)
		{
			return -1;
		}

		if (book.knows(item))
		{
			return item;
		}

		if (itemManager.getItemComposition(item).getPlaceholderTemplateId() != -1)
		{
			return -1;
		}

		int plain = itemManager.canonicalize(item);
		return plain != item && book.knows(plain) ? plain : -1;
	}

	/** The banner, sound and chat message for new entries. Only on the game's thread. */
	private void announce(List<CapeBook.Row> logged)
	{
		if (logged.isEmpty())
		{
			return;
		}

		for (CapeBook.Row cape : logged)
		{
			if (config.showBanner())
			{
				overlay.show(cape.name, gamePicture(cape.image));
			}

			if (config.announceNewCape())
			{
				String message = new ChatMessageBuilder().append("Cape Log: new entry added - ").append(cape.name).build();
				chatMessageManager.queue(QueuedMessage.builder()
					.type(ChatMessageType.CONSOLE)
					.runeLiteFormattedMessage(message)
					.build());
			}
		}

		if (config.playSound())
		{
			client.playSoundEffect(config.soundChoice().getId());
		}
	}

	// ---- Import capes ----

	/** The places Import capes looks in. */
	boolean bankReady()
	{
		return bankSeen;
	}

	boolean collectionLogReady()
	{
		return collectionLogSeen;
	}

	boolean collectionLogOpen()
	{
		return collectionLogOpen;
	}

	/** Logs every cape the player is carrying, has in the bank, or has in the game's collection log. */
	void importCapes(Consumer<Integer> whenDone)
	{
		clientThread.invokeLater(() ->
		{
			Set<Integer> items = new LinkedHashSet<>();
			findCapes(client.getItemContainer(InventoryID.WORN), items);
			findCapes(client.getItemContainer(InventoryID.INV), items);
			items.addAll(inBank);
			items.addAll(inCollectionLog);
			int[] count = {0};
			change(b -> count[0] = b.importCapes(items));
			SwingUtilities.invokeLater(() -> whenDone.accept(count[0]));
		});
	}

	// ---- Changing the log by hand ----

	void mark(int key)
	{
		change(b -> b.mark(key, System.currentTimeMillis()));
	}

	void unmark(int key)
	{
		change(b -> b.unmark(key));
	}

	void setDate(int key, long when)
	{
		change(b -> b.setDate(key, when));
	}

	void edit(int key, String name, String group, String requirement)
	{
		change(b -> b.edit(key, name, group, requirement));
	}

	void remove(int key)
	{
		change(b -> b.remove(key));
	}

	/** Whether another cape on the list already has this name. */
	boolean nameTaken(String name, int exceptKey)
	{
		CapeItem cape = book.named(name);
		return cape != null && cape.key != exceptKey;
	}

	/** Add cape. Tells whenDone what happened, in words. */
	void add(String name, String group, String requirement, Consumer<String> whenDone)
	{
		boolean[] restored = {false};
		change(b -> restored[0] = b.restore(name));

		if (restored[0])
		{
			whenDone.accept(name + " is back on your list.");
			carriedAgain();
			return;
		}

		// Looks for the game's own item with that name, so the cape can tick by itself.
		List<Integer> inCapeSlot = new ArrayList<>();
		List<Integer> anywhere = new ArrayList<>();
		lookThroughItems((id, item) ->
		{
			if (item.getName().equalsIgnoreCase(name.trim()) && !book.knows(id))
			{
				(isCape(id) ? inCapeSlot : anywhere).add(id);
			}
		}, () ->
		{
			List<Integer> found = inCapeSlot.isEmpty() ? anywhere : inCapeSlot;
			change(b -> b.add(name, group, requirement, found.stream().mapToInt(i -> i).toArray()));
			SwingUtilities.invokeLater(() -> whenDone.accept(found.isEmpty()
				? name + " was added. The game has no other item with that exact name, so it can't tick by itself. "
				+ "Right-click it to mark it as done."
				: name + " was added. It turns green when it comes into your inventory."));
			carriedChanged = true;
		});
	}

	private void carriedAgain()
	{
		clientThread.invokeLater(() ->
		{
			carriedChanged = true;
		});
	}

	/** Refresh list: looks for cape-slot items the log has never heard of. Tells whenDone the new ones' names. */
	void refreshList(Consumer<List<String>> whenDone)
	{
		Map<Integer, String> found = new LinkedHashMap<>();
		lookThroughItems((id, item) ->
		{
			if (!book.knows(id) && isCape(id))
			{
				found.put(id, item.getName());
			}
		}, () ->
		{
			List<String> names = new ArrayList<>();
			change(b -> names.addAll(b.addNew(found)));
			SwingUtilities.invokeLater(() -> whenDone.accept(names));
			carriedChanged = true;
		});
	}

	private boolean isCape(int id)
	{
		ItemStats stats = itemManager.getItemStats(id);
		return stats != null && stats.isEquipable() && stats.getEquipment() != null
			&& stats.getEquipment().getSlot() == EquipmentInventorySlot.CAPE.getSlotIdx();
	}

	private interface ItemLook
	{
		void at(int id, ItemComposition item);
	}

	/** Goes through every item in the game on its own thread, a part at a time, skipping noted ones and placeholders. */
	private void lookThroughItems(ItemLook look, Runnable whenDone)
	{
		int[] next = {0};
		clientThread.invokeLater(() ->
		{
			int count = client.getItemCount();
			int end = Math.min(count, next[0] + ITEMS_AT_ONCE);

			for (; next[0] < end; next[0]++)
			{
				ItemComposition item = client.getItemDefinition(next[0]);

				if (item.getName() != null && !"null".equals(item.getName()) && item.getNote() == -1
					&& item.getPlaceholderTemplateId() == -1)
				{
					look.at(next[0], item);
				}
			}

			if (next[0] < count)
			{
				return false;
			}

			whenDone.run();
			return true;
		});
	}

	void saveBackup(Filepath file) throws IOException
	{
		synchronized (book)
		{
			storage.writeBackup(file, book.data());
		}
	}

	void loadBackup(Filepath file) throws IOException, JsonParseException
	{
		LogData backup = storage.readBackup(file);
		change(b -> b.merge(backup));
	}

	// ---- Settings and pictures, for the windows ----

	@Subscribe
	public void onConfigChanged(ConfigChanged event)
	{
		// Changes with a profile are the log itself being saved.
		if (!CapeLogConfig.GROUP.equals(event.getGroup()) || event.getProfile() != null)
		{
			return;
		}

		if ("soundChoice".equals(event.getKey()) && event.getNewValue() != null)
		{
			clientThread.invokeLater(() -> client.playSoundEffect(config.soundChoice().getId()));
		}

		if ("showBonus".equals(event.getKey()))
		{
			refreshViews();
		}

		SwingUtilities.invokeLater(() ->
		{
			if (panel != null)
			{
				panel.settingsChanged();
			}
		});
	}

	CapeLogConfig config()
	{
		return config;
	}

	void setSetting(String key, Object value)
	{
		configManager.setConfiguration(CapeLogConfig.GROUP, key, value);
	}

	void resetSetting(String key)
	{
		configManager.unsetConfiguration(CapeLogConfig.GROUP, key);
	}

	List<String> groups()
	{
		return book == null ? Collections.emptyList() : book.groups();
	}

	/** The game's own picture of an item. It fills in by itself a moment later if it isn't loaded yet. */
	BufferedImage gamePicture(int item)
	{
		return item < 0 ? null : itemManager.getImage(item);
	}

	/** The wiki's picture, or null while there is none. */
	BufferedImage wikiPicture(String name)
	{
		return pictures == null ? null : pictures.get(name);
	}
}
