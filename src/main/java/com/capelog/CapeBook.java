package com.capelog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The log of the OSRS account that is logged in, and every rule about what gets logged. It knows nothing about RuneLite,
 * so the rules can be tested on their own. Used by both the game's thread and the windows, so every method is
 * synchronized.
 */
final class CapeBook
{
	/** A logged cape without a date: it was owned before the plugin could see it. */
	static final long ALREADY_OWNED = 0;

	/** A cape as the windows show it. */
	static final class Row
	{
		final int key;
		final String name;
		final String group;
		final String requirement;
		final boolean done;
		final long when;
		// The item whose game picture is shown, or below 0 when there is none.
		final int image;
		final String picture;
		final String page;
		final boolean added;

		private Row(CapeItem cape, boolean done, long when, int image, String picture)
		{
			this.key = cape.key;
			this.name = cape.name;
			this.group = cape.group;
			this.requirement = cape.requirement;
			this.done = done;
			this.when = when;
			this.image = image;
			this.picture = picture;
			this.page = cape.page;
			this.added = cape.added;
		}

		/** Bonus capes don't count toward the total. */
		boolean counts()
		{
			return !CapeList.BONUS.equals(group);
		}
	}

	/** What a look at the player's inventory and worn items led to. */
	static final class Result
	{
		// Capes logged just now, in order.
		final List<Integer> logged = new ArrayList<>();
		// Whether anything has to be saved.
		boolean changed;
	}

	private final CapeList list;
	private LogData data = new LogData();
	// Every cape on the list now, in the order shown, and the cape each item number belongs to.
	private final Map<Integer, CapeItem> capes = new LinkedHashMap<>();
	private final Map<Integer, Integer> capeOf = new HashMap<>();
	// The capes carried or worn when last checked.
	private Set<Integer> carrying = Collections.emptySet();

	CapeBook(CapeList list)
	{
		this.list = list;
		rebuild();
	}

	/** Switches to an account's log. */
	synchronized void load(LogData data)
	{
		this.data = data;
		carrying = Collections.emptySet();
		rebuild();
	}

	/** The log, to save it. Only use it while holding this object's lock. */
	synchronized LogData data()
	{
		return data;
	}

	private void rebuild()
	{
		capes.clear();
		capeOf.clear();

		for (String group : list.groups)
		{
			for (CapeItem cape : list.capes.values())
			{
				LogData.Edited edit = data.edited.get(cape.key);
				CapeItem shown = edit == null ? cape : cape.edited(edit.name, groupOr(edit.group, cape.group), edit.requirement);

				if (shown.group.equals(group) && !data.removed.contains(cape.key))
				{
					put(shown);
				}
			}

			for (LogData.Added a : data.added)
			{
				if (groupOr(a.group, CapeList.OTHER).equals(group) && !data.removed.contains(a.key))
				{
					put(new CapeItem(a.key, a.name, group, a.requirement, a.ids, a.name, a.name, Collections.emptySet(), null,
						Collections.emptyMap(), Collections.emptyList(), true));
				}
			}
		}

		for (Map.Entry<Integer, Integer> version : data.versions.entrySet())
		{
			if (capes.containsKey(version.getValue()))
			{
				capeOf.putIfAbsent(version.getKey(), version.getValue());
			}
		}
	}

	/** A saved group, or another one if an update has taken that group off the list. Otherwise the cape would vanish. */
	private String groupOr(String group, String otherwise)
	{
		return list.groups.contains(group) ? group : otherwise;
	}

	private void put(CapeItem cape)
	{
		capes.put(cape.key, cape);

		for (int id : cape.ids)
		{
			capeOf.put(id, cape.key);
		}
	}

	/** The groups, in the order shown. */
	List<String> groups()
	{
		return list.groups;
	}

	/** Whether this item number is a cape on the list, or one that is never logged. */
	synchronized boolean knows(int id)
	{
		return capeOf.containsKey(id) || list.ignored.contains(id);
	}

	// ---- Logging ----

	/**
	 * Looks at the item numbers the player is carrying or wearing. A cape that wasn't there before gets logged. The first
	 * time ever, everything is only remembered: every cape starts red, even one that is being worn.
	 */
	synchronized Result carried(Collection<Integer> items, long now)
	{
		Result result = new Result();
		Map<Integer, Integer> here = new LinkedHashMap<>();

		for (int id : items)
		{
			Integer key = capeOf.get(id);

			if (key != null)
			{
				here.put(key, id);
			}
		}

		carrying = here.keySet();

		if (!data.started)
		{
			data.started = true;
			data.before.addAll(here.keySet());
			data.before.removeAll(data.done.keySet());
			result.changed = true;
			return result;
		}

		result.changed = data.before.retainAll(here.keySet());

		for (Map.Entry<Integer, Integer> entry : here.entrySet())
		{
			int key = entry.getKey();

			if (!data.done.containsKey(key))
			{
				if (data.before.contains(key))
				{
					continue;
				}

				log(key, now, result.logged);
				result.changed = true;
			}

			result.changed |= look(key, entry.getValue());
		}

		return result;
	}

	/** Logs a cape, and the ones it is made from. */
	private void log(int key, long when, List<Integer> logged)
	{
		data.done.put(key, when);
		data.before.remove(key);
		logged.add(key);

		for (int part : capes.get(key).madeFrom)
		{
			if (capes.containsKey(part) && !data.done.containsKey(part))
			{
				// A moment earlier, so the cape itself is the last one logged.
				log(part, when == ALREADY_OWNED ? when : when - 1, logged);
			}
		}
	}

	/** Remembers a trimmed version or a clan cloak's color for the picture. A trimmed picture stays trimmed. */
	private boolean look(int key, int id)
	{
		CapeItem cape = capes.get(key);

		if (!cape.trimmed.contains(id) && !cape.looks.containsKey(id))
		{
			return false;
		}

		Integer old = data.looks.put(key, id);
		return old == null || old != id;
	}

	/** Import capes: logs every one of these item numbers' capes as Already owned. Returns how many were new. */
	synchronized int importCapes(Collection<Integer> items)
	{
		List<Integer> logged = new ArrayList<>();

		for (int id : items)
		{
			Integer key = capeOf.get(id);

			if (key == null)
			{
				continue;
			}

			if (!data.done.containsKey(key))
			{
				log(key, ALREADY_OWNED, logged);
			}

			look(key, id);
		}

		return logged.size();
	}

	/** Mark as done, by hand. */
	synchronized void mark(int key, long now)
	{
		if (capes.containsKey(key) && !data.done.containsKey(key))
		{
			log(key, now, new ArrayList<>());
		}
	}

	/** Mark as not done. If the player is carrying it, it stays red until it has been put away and comes back. */
	synchronized void unmark(int key)
	{
		data.done.remove(key);
		data.looks.remove(key);

		if (carrying.contains(key))
		{
			data.before.add(key);
		}
	}

	synchronized void setDate(int key, long when)
	{
		if (data.done.containsKey(key))
		{
			data.done.put(key, when);
		}
	}

	// ---- Changing the list ----

	private static boolean same(String a, String b)
	{
		return a.trim().equalsIgnoreCase(b.trim());
	}

	/** The cape on the list with this name, or null. */
	synchronized CapeItem named(String name)
	{
		for (CapeItem cape : capes.values())
		{
			if (same(cape.name, name))
			{
				return cape;
			}
		}

		return null;
	}

	/** Puts a removed cape with this name back on the list. False if there is none. */
	synchronized boolean restore(String name)
	{
		for (int key : data.removed)
		{
			CapeItem cape = list.capes.get(key);
			LogData.Edited edit = data.edited.get(key);
			boolean match = cape != null && (same(cape.name, name) || edit != null && same(edit.name, name));

			for (LogData.Added a : data.added)
			{
				match |= a.key == key && same(a.name, name);
			}

			if (match)
			{
				data.removed.remove(key);
				rebuild();
				return true;
			}
		}

		return false;
	}

	/** Adds a cape. Without item numbers it can only be marked by hand. */
	synchronized void add(String name, String group, String requirement, int[] ids)
	{
		LogData.Added a = new LogData.Added();
		a.name = name.trim();
		a.group = group;
		a.requirement = requirement.trim();
		a.ids = ids;
		a.key = ids.length > 0 ? ids[0] : -1;

		for (LogData.Added other : data.added)
		{
			if (ids.length == 0)
			{
				a.key = Math.min(a.key, other.key - 1);
			}
		}

		data.added.add(a);
		rebuild();
	}

	synchronized void edit(int key, String name, String group, String requirement)
	{
		for (LogData.Added a : data.added)
		{
			if (a.key == key)
			{
				a.name = name.trim();
				a.group = group;
				a.requirement = requirement.trim();
				rebuild();
				return;
			}
		}

		LogData.Edited edit = new LogData.Edited();
		edit.name = name.trim();
		edit.group = group;
		edit.requirement = requirement.trim();
		data.edited.put(key, edit);
		rebuild();
	}

	/** Takes a cape off the list, with its date. Refresh list doesn't add it back; Add cape with its name does. */
	synchronized void remove(int key)
	{
		data.removed.add(key);
		data.done.remove(key);
		data.looks.remove(key);
		data.before.remove(key);
		rebuild();
	}

	/**
	 * Refresh list: sorts the cape-slot items the plugin has never heard of. A new locked, broken or open version of a cape
	 * on the list goes to that cape. Anything else becomes a new box under Other. Returns the new boxes' names.
	 */
	synchronized List<String> addNew(Map<Integer, String> items)
	{
		Map<String, List<Integer>> fresh = new LinkedHashMap<>();
		Set<Integer> known = everKnown();

		for (Map.Entry<Integer, String> item : items.entrySet())
		{
			if (known.contains(item.getKey()))
			{
				continue;
			}

			String name = item.getValue();
			String plain = plainName(name);
			CapeItem original = plain.equals(name) ? null : onlyOne(plain);

			if (original != null)
			{
				data.versions.put(item.getKey(), original.key);
			}
			else
			{
				fresh.computeIfAbsent(plain, k -> new ArrayList<>()).add(item.getKey());
			}
		}

		List<String> names = new ArrayList<>();

		for (Map.Entry<String, List<Integer>> entry : fresh.entrySet())
		{
			// Many capes share a name in the game, like the graceful capes. A new one gets a number, and Edit cape can
			// give it a better name.
			String name = entry.getKey();

			for (int n = 2; named(name) != null; n++)
			{
				name = entry.getKey() + " (" + n + ")";
			}

			add(name, CapeList.OTHER, "New, see its wiki page", entry.getValue().stream().mapToInt(i -> i).toArray());
			names.add(name);
		}

		rebuild();
		return names;
	}

	/** Every item number the plugin has ever had, including those of removed capes. */
	private Set<Integer> everKnown()
	{
		Set<Integer> known = new HashSet<>(list.ignored);
		known.addAll(data.versions.keySet());

		for (CapeItem cape : list.capes.values())
		{
			for (int id : cape.ids)
			{
				known.add(id);
			}
		}

		for (LogData.Added a : data.added)
		{
			for (int id : a.ids)
			{
				known.add(id);
			}
		}

		return known;
	}

	/** The cape a new version belongs to, or null when more than one could be meant. */
	private CapeItem onlyOne(String name)
	{
		CapeItem found = named(name);

		if (found != null)
		{
			return found;
		}

		String start = name.toLowerCase(Locale.ROOT) + " (";

		for (CapeItem cape : capes.values())
		{
			if (same(cape.page, name) || cape.name.toLowerCase(Locale.ROOT).startsWith(start))
			{
				if (found != null)
				{
					return null;
				}

				found = cape;
			}
		}

		return found;
	}

	/** An item's name without what the game adds for a version: "Fire cape (l) (broken)" is "Fire cape". */
	static String plainName(String name)
	{
		String plain = name;
		String before;

		do
		{
			before = plain;
			plain = plain.replaceFirst("(?i)\\s*\\((t|l|broken|mangled|uncharged|deadman mode)\\)$", "");
		}
		while (!plain.equals(before));

		return plain.startsWith("Open ") ? plain.substring(5, 6).toUpperCase(Locale.ROOT) + plain.substring(6) : plain;
	}

	// ---- What the windows show ----

	synchronized List<Row> rows()
	{
		List<Row> rows = new ArrayList<>();

		for (CapeItem cape : capes.values())
		{
			rows.add(row(cape));
		}

		return rows;
	}

	private Row row(CapeItem cape)
	{
		Long when = data.done.get(cape.key);
		Integer look = data.looks.get(cape.key);
		String picture = cape.picture;

		if (look != null)
		{
			picture = cape.trimmed.contains(look) ? cape.trimmedPicture : cape.looks.getOrDefault(look, picture);
		}

		return new Row(cape, when != null, when == null ? 0 : when, look == null ? cape.key : look, picture);
	}

	synchronized List<Row> rowsOf(List<Integer> keys)
	{
		return keys.stream().filter(capes::containsKey).map(key -> row(capes.get(key))).collect(Collectors.toList());
	}

	/** Puts another log into this one, for Load a backup. Nothing is taken away. */
	synchronized void merge(LogData other)
	{
		merge(data, other);
		rebuild();
	}

	/**
	 * Puts "from" into "into". No tick is ever lost. Where both know something different, the one saved last wins, except
	 * that a real date always beats "Already owned" from an older log.
	 */
	static void merge(LogData into, LogData from)
	{
		boolean newer = from.savedAt > into.savedAt;

		// Capes without an item number are numbered per log, so the same number can be two different capes.
		Map<Integer, Integer> renumbered = new HashMap<>();

		for (LogData.Added a : from.added)
		{
			LogData.Added match = null;
			int lowest = 0;

			for (LogData.Added mine : into.added)
			{
				lowest = Math.min(lowest, mine.key);

				if (a.key >= 0 ? a.key == mine.key : mine.key < 0 && same(a.name, mine.name))
				{
					match = mine;
				}
			}

			if (match == null)
			{
				LogData.Added copy = new LogData.Added();
				copy.key = a.key >= 0 ? a.key : lowest - 1;
				copy.ids = a.ids;
				copy.name = a.name;
				copy.group = a.group;
				copy.requirement = a.requirement;
				into.added.add(copy);
				match = copy;
			}

			renumbered.put(a.key, match.key);
		}

		for (Map.Entry<Integer, Long> entry : from.done.entrySet())
		{
			int key = renumbered.getOrDefault(entry.getKey(), entry.getKey());
			long when = entry.getValue();
			Long mine = into.done.get(key);

			if (mine == null || newer || mine == ALREADY_OWNED)
			{
				into.done.put(key, when);
			}
		}

		for (Map.Entry<Integer, Integer> look : from.looks.entrySet())
		{
			if (newer || !into.looks.containsKey(look.getKey()))
			{
				into.looks.put(look.getKey(), look.getValue());
			}
		}

		for (Map.Entry<Integer, LogData.Edited> edit : from.edited.entrySet())
		{
			if (newer || !into.edited.containsKey(edit.getKey()))
			{
				into.edited.put(edit.getKey(), edit.getValue());
			}
		}

		for (Map.Entry<Integer, Integer> version : from.versions.entrySet())
		{
			into.versions.putIfAbsent(version.getKey(), version.getValue());
		}

		for (int key : from.removed)
		{
			into.removed.add(renumbered.getOrDefault(key, key));
		}

		if (newer)
		{
			into.before = new LinkedHashSet<>(from.before);
		}

		// A cape with a tick always stays on the list.
		into.removed.removeAll(into.done.keySet());
		into.before.removeAll(into.done.keySet());
		into.started |= from.started;
	}
}
