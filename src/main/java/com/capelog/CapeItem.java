package com.capelog;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** One box in the log: a cape, or anything else worn in the cape slot. */
final class CapeItem
{
	// The first of its item numbers. A tick is saved under it. Below 0 for something added by hand that the game has no
	// item for.
	final int key;
	final String name;
	final String group;
	final String requirement;
	// Every item number that is this cape: worn, locked, broken, trimmed, open and so on.
	final int[] ids;
	// Its page on the OSRS Wiki, and the name of its picture there (empty when the wiki has none).
	final String page;
	final String picture;
	// The trimmed versions, and their picture.
	final Set<Integer> trimmed;
	final String trimmedPicture;
	// Versions with their own picture, by item number: the clan cloak's colors.
	final Map<Integer, String> looks;
	// The capes this one is made from. Having it means having had those.
	final List<Integer> madeFrom;
	// Whether the player added it.
	final boolean added;

	CapeItem(int key, String name, String group, String requirement, int[] ids, String page, String picture,
		Set<Integer> trimmed, String trimmedPicture, Map<Integer, String> looks, List<Integer> madeFrom, boolean added)
	{
		this.key = key;
		this.name = name;
		this.group = group;
		this.requirement = requirement;
		this.ids = ids;
		this.page = page;
		this.picture = picture;
		this.trimmed = trimmed;
		this.trimmedPicture = trimmedPicture;
		this.looks = looks;
		this.madeFrom = madeFrom;
		this.added = added;
	}

	/** The same cape with what the player typed in Edit cape. */
	CapeItem edited(String name, String group, String requirement)
	{
		return new CapeItem(key, name, group, requirement, ids, page, picture, trimmed, trimmedPicture, looks, madeFrom, added);
	}
}
