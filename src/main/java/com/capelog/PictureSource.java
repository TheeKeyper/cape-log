package com.capelog;

/** Which pictures the log shows. The new-entry banner always uses the game's. */
public enum PictureSource
{
	WIKI("Wiki"),
	GAME("Game");

	private final String label;

	PictureSource(String label)
	{
		this.label = label;
	}

	@Override
	public String toString()
	{
		return label;
	}
}
