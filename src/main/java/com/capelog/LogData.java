package com.capelog;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** One OSRS account's log. Also the backup file format. Capes are saved by the first of their item numbers. */
final class LogData
{
	int version = 1;

	// When this copy was last saved (milliseconds since 1970). Tells whether the safety copy on disk is newer than
	// RuneLite's saved settings, for example after RuneLite was closed suddenly.
	long savedAt = 0;

	// Whether the plugin has looked at what this account was carrying when it was first used.
	boolean started = false;

	// cape -> when it was logged (milliseconds since 1970), or 0 for "Already owned"
	Map<Integer, Long> done = new TreeMap<>();

	// cape -> the item number its picture comes from: a trimmed skill cape, or the clan cloak's latest color
	Map<Integer, Integer> looks = new TreeMap<>();

	// Capes the player was already carrying at the start, or while marking them as not done. They stay red until they
	// have been put away and come back.
	Set<Integer> before = new LinkedHashSet<>();

	// Capes the player removed from the list. Refresh list never adds these back.
	Set<Integer> removed = new LinkedHashSet<>();

	// Capes the player added, and new ones found by Refresh list
	List<Added> added = new ArrayList<>();

	// What the player changed about a cape that comes with the plugin
	Map<Integer, Edited> edited = new TreeMap<>();

	// item number -> cape, for new versions (locked, broken...) of capes already on the list, found by Refresh list
	Map<Integer, Integer> versions = new TreeMap<>();

	static final class Added
	{
		int key;
		int[] ids;
		String name;
		String group;
		String requirement;
	}

	static final class Edited
	{
		String name;
		String group;
		String requirement;
	}
}
