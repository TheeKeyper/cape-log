package com.capelog;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup(CapeLogConfig.GROUP)
public interface CapeLogConfig extends Config
{
	String GROUP = "cape-log";

	@ConfigSection(
		name = "Notifications",
		description = "The banner, chat message and sound for a new entry",
		position = 1
	)
	String notificationsSection = "notifications";

	@ConfigItem(
		keyName = "showBanner",
		name = "Show banner",
		description = "Show a banner on screen with the cape's name and picture the first time you log it",
		position = 1,
		section = notificationsSection
	)
	default boolean showBanner()
	{
		return true;
	}

	@Range(min = 2, max = 10)
	@Units(Units.SECONDS)
	@ConfigItem(
		keyName = "bannerSeconds",
		name = "Banner duration",
		description = "How long each banner stays on screen",
		position = 2,
		section = notificationsSection
	)
	default int bannerSeconds()
	{
		return 6;
	}

	@ConfigItem(
		keyName = "announceNewCape",
		name = "Chat message",
		description = "Also send a chat message when you log a new cape",
		position = 3,
		section = notificationsSection
	)
	default boolean announceNewCape()
	{
		return true;
	}

	@ConfigItem(
		keyName = "playSound",
		name = "Play sound",
		description = "Play a sound when you log a new cape. Uses the game's sound effect volume.",
		position = 4,
		section = notificationsSection
	)
	default boolean playSound()
	{
		return true;
	}

	@ConfigItem(
		keyName = "soundChoice",
		name = "Sound",
		description = "Which sound to play. Picking one plays a preview.",
		position = 5,
		section = notificationsSection
	)
	default NewEntrySound soundChoice()
	{
		return NewEntrySound.UNIQUE_DROP;
	}

	@ConfigSection(
		name = "Log",
		description = "What the Cape Log window shows",
		position = 2
	)
	String logSection = "log";

	@ConfigItem(
		keyName = "pictures",
		name = "Pictures",
		description = "Wiki: each cape's picture is downloaded once from the OSRS Wiki (oldschool.runescape.wiki) and "
			+ "saved on your computer. The wiki's server can see your IP address. No account, character or game data is "
			+ "sent. Game: the game's own item pictures, with no downloads.",
		position = 1,
		section = logSection
	)
	default PictureSource pictures()
	{
		return PictureSource.WIKI;
	}

	@ConfigItem(
		keyName = "showBonus",
		name = "Show Bonus capes",
		description = "Show the Bonus group: event capes and capes you can't get anymore. They never count toward the total.",
		position = 2,
		section = logSection
	)
	default boolean showBonus()
	{
		return true;
	}

	// The "Show in boxes" ticks in the window.
	@ConfigItem(
		keyName = "boxRequirements",
		name = "Requirements in boxes",
		description = "",
		hidden = true
	)
	default boolean boxRequirements()
	{
		return true;
	}

	@ConfigItem(
		keyName = "boxDate",
		name = "Date in boxes",
		description = "",
		hidden = true
	)
	default boolean boxDate()
	{
		return true;
	}
}
