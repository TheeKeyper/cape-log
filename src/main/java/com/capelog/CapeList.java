package com.capelog;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The list of capes that comes with the plugin (capes.json). */
final class CapeList
{
	// Capes in Bonus don't count toward the total.
	static final String BONUS = "Bonus";
	// Where newly found capes go.
	static final String OTHER = "Other";

	final List<String> groups;
	// Item numbers that are never logged: display copies, house trophies and copies used in minigames and events.
	final Set<Integer> ignored;
	final Map<Integer, CapeItem> capes;

	private CapeList(List<String> groups, Set<Integer> ignored, Map<Integer, CapeItem> capes)
	{
		this.groups = Collections.unmodifiableList(groups);
		this.ignored = Collections.unmodifiableSet(ignored);
		this.capes = Collections.unmodifiableMap(capes);
	}

	// How capes.json is written.
	private static final class Stored
	{
		List<String> groups;
		Set<Integer> ignore;
		List<StoredCape> capes;
	}

	private static final class StoredCape
	{
		String name;
		String group;
		String requirement;
		int[] ids;
		String page;
		String picture;
		Set<Integer> trimmed;
		String trimmedPicture;
		Map<Integer, String> looks;
		List<Integer> madeFrom;
	}

	static CapeList load(Gson gson) throws IOException
	{
		Stored stored;

		try (InputStream in = CapeList.class.getResourceAsStream("capes.json"))
		{
			if (in == null)
			{
				throw new IOException("capes.json is missing");
			}

			try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8))
			{
				stored = gson.fromJson(reader, Stored.class);
			}
		}

		Map<Integer, CapeItem> capes = new LinkedHashMap<>();

		for (StoredCape c : stored.capes)
		{
			String page = c.page == null ? c.name : c.page;
			capes.put(c.ids[0], new CapeItem(c.ids[0], c.name, c.group, c.requirement, c.ids, page,
				c.picture == null ? page : c.picture,
				c.trimmed == null ? Collections.emptySet() : c.trimmed, c.trimmedPicture,
				c.looks == null ? Collections.emptyMap() : c.looks,
				c.madeFrom == null ? Collections.emptyList() : c.madeFrom, false));
		}

		return new CapeList(new ArrayList<>(stored.groups), new HashSet<>(stored.ignore), capes);
	}
}
