package com.capelog;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.util.Filepath;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Saves each OSRS account's log in RuneLite's per-account settings (so it follows RuneLite's profile sync), plus a safety
 * copy on disk that is rewritten after every change. If the settings are ever empty, damaged or older than that copy
 * (RuneLite can lose its last few minutes of settings if it is closed suddenly, for example by a crash or IntelliJ's Stop
 * button), the log is restored from that copy.
 */
@Singleton
public class CapeLogStorage
{
	private static final Logger log = LoggerFactory.getLogger(CapeLogStorage.class);
	private static final String KEY_LOG = "log";

	private final ConfigManager configManager;
	private final ScheduledExecutorService executor;
	private final Gson gson;
	private Filepath backupDir;
	private final Map<Filepath, String> pendingBackups = new HashMap<>();
	private boolean flushScheduled = false;

	@Inject
	public CapeLogStorage(ConfigManager configManager, ScheduledExecutorService executor, Gson gson)
	{
		this.configManager = configManager;
		this.executor = executor;
		this.gson = gson;
	}

	/** Sets the plugin's data folder (from Plugin#getPluginDirectory). Call once at startup. */
	void init(Filepath pluginDirectory)
	{
		this.backupDir = pluginDirectory.joinSegment("backups");
	}

	/** The OSRS account that is logged in, as RuneLite names it, or null. */
	String account()
	{
		return configManager.getRSProfileKey();
	}

	/** Loads an account's log, restoring from the safety copy if needed. Reads from disk, so not on the game's thread. */
	LogData load(String account)
	{
		LogData data = null;
		String json = configManager.getConfiguration(CapeLogConfig.GROUP, account, KEY_LOG);

		if (json != null)
		{
			try
			{
				data = tidy(gson.fromJson(json, LogData.class));
			}
			catch (JsonParseException e)
			{
				// Kept, so nothing is silently thrown away.
				log.warn("Cape Log: the saved log was unreadable; kept a copy", e);
				configManager.setConfiguration(CapeLogConfig.GROUP, account, KEY_LOG + ".unreadable", json);
			}
		}

		// The safety copy is written a few seconds after every change, so after a sudden close it can be newer.
		Filepath file = backupFile(account);
		LogData backup = tidy(SafeFiles.readJson(gson, file, LogData.class));

		if (data == null)
		{
			data = new LogData();
		}

		if (backup != null && backup.savedAt > data.savedAt)
		{
			log.info("Cape Log: restoring from safety copy (settings saved at {}, copy saved at {})", data.savedAt, backup.savedAt);
			CapeBook.merge(data, backup);
			save(account, data);
		}

		return data;
	}

	/** Saves to the account's settings and refreshes the safety copy. */
	void save(String account, LogData data)
	{
		// Stamped so the next load can tell whether the safety copy is newer than these settings.
		data.savedAt = System.currentTimeMillis();
		String json = gson.toJson(data);
		configManager.setConfiguration(CapeLogConfig.GROUP, account, KEY_LOG, json);

		// The safety copy is written a few seconds later, so several changes in a row cause one disk write.
		Filepath file = backupFile(account);

		if (file == null)
		{
			return;
		}

		synchronized (pendingBackups)
		{
			pendingBackups.put(file, json);

			if (!flushScheduled)
			{
				flushScheduled = true;
				executor.schedule(() ->
				{
					synchronized (pendingBackups)
					{
						flushScheduled = false;
					}

					flushBackups();
				}, 5, TimeUnit.SECONDS);
			}
		}
	}

	/** Writes any safety copies still waiting. Also called on logout and shutdown. */
	void flushBackups()
	{
		Map<Filepath, String> toWrite;

		synchronized (pendingBackups)
		{
			toWrite = new HashMap<>(pendingBackups);
			pendingBackups.clear();
		}

		for (Map.Entry<Filepath, String> entry : toWrite.entrySet())
		{
			try
			{
				SafeFiles.writeAtomically(gson, entry.getKey(), entry.getValue());
			}
			catch (IOException e)
			{
				log.warn("Cape Log: could not write safety copy", e);
			}
		}
	}

	/** Save a backup. */
	void writeBackup(Filepath file, LogData data) throws IOException
	{
		file.write(gson.toJson(data));
	}

	/** Load a backup. */
	LogData readBackup(Filepath file) throws IOException
	{
		try (Reader reader = file.openBufferedReader())
		{
			LogData data = tidy(gson.fromJson(reader, LogData.class));

			// Any other JSON file reads as an empty log, so a file with nothing of a Cape Log in it is refused.
			if (data == null || data.savedAt == 0 && data.done.isEmpty() && data.added.isEmpty())
			{
				throw new JsonParseException("Not a Cape Log backup");
			}

			return data;
		}
	}

	/** Fills in whatever a file left out, and drops what can't be right. */
	static LogData tidy(LogData data)
	{
		if (data == null)
		{
			return null;
		}

		data.done = clean(data.done);
		data.done.values().removeIf(when -> when < 0);
		data.looks = clean(data.looks);
		data.edited = clean(data.edited);
		data.edited.values().removeIf(e -> e.name == null || e.group == null || e.requirement == null);
		data.versions = clean(data.versions);
		data.before = clean(data.before);
		data.removed = clean(data.removed);
		List<LogData.Added> added = new ArrayList<>();

		if (data.added != null)
		{
			for (LogData.Added a : data.added)
			{
				if (a != null && a.name != null && a.group != null && a.requirement != null)
				{
					a.ids = a.ids == null ? new int[0] : a.ids;
					added.add(a);
				}
			}
		}

		data.added = added;
		return data;
	}

	private static <V> Map<Integer, V> clean(Map<Integer, V> map)
	{
		Map<Integer, V> clean = new TreeMap<>();

		if (map != null)
		{
			map.forEach((key, value) ->
			{
				if (key != null && value != null)
				{
					clean.put(key, value);
				}
			});
		}

		return clean;
	}

	private static Set<Integer> clean(Set<Integer> set)
	{
		Set<Integer> clean = new LinkedHashSet<>();

		if (set != null)
		{
			set.stream().filter(Objects::nonNull).forEach(clean::add);
		}

		return clean;
	}

	private Filepath backupFile(String account)
	{
		if (backupDir == null)
		{
			return null;
		}

		try
		{
			return backupDir.joinSegment(account.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
		}
		catch (IllegalArgumentException e)
		{
			// Filepath refuses some names (e.g. Windows reserved ones).
			log.warn("Cape Log: could not name a safety copy for this account", e);
			return null;
		}
	}
}
