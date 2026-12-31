package com.capelog;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Locale;

/** Writes and reads the dates in the log. */
final class Dates
{
	static final String OWNED = "Already owned";

	private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US);
	private static final DateTimeFormatter[] READ = {reader("MMM d, yyyy"), reader("MMM d yyyy"), reader("MMMM d, yyyy"),
		reader("MMMM d yyyy"), reader("M/d/yyyy"), reader("yyyy-M-d")};

	private Dates()
	{
	}

	private static DateTimeFormatter reader(String pattern)
	{
		return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.US);
	}

	private static LocalDate day(long when)
	{
		return Instant.ofEpochMilli(when).atZone(ZoneId.systemDefault()).toLocalDate();
	}

	/** "Dec 28, 2026", or "Already owned". */
	static String full(long when)
	{
		return when <= 0 ? OWNED : LONG.format(day(when));
	}

	/** Reads a typed date like Dec 28, 2026 or 12/28/2026. Returns -1 if it isn't one, or if it is in the future. */
	static long read(String text)
	{
		String typed = text.trim();

		for (DateTimeFormatter format : READ)
		{
			try
			{
				LocalDate day = LocalDate.parse(typed, format);

				if (day.isAfter(LocalDate.now()) || day.getYear() < 2013)
				{
					return -1;
				}

				// The middle of the day, so it stays the same day if the clock's time zone changes a little.
				return day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
			}
			catch (DateTimeException e)
			{
				// Not written this way: try the next.
			}
		}

		return -1;
	}
}
