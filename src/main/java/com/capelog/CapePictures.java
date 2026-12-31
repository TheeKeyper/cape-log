package com.capelog;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import net.runelite.client.util.Filepath;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The OSRS Wiki's cape pictures. Each is downloaded once, shrunk, and saved on the player's computer. At most two are
 * downloaded at a time. Until a picture is there (or if there is none), the window shows the game's own picture.
 * Everything here is used from the Swing thread, except where noted.
 */
final class CapePictures
{
	private static final Logger log = LoggerFactory.getLogger(CapePictures.class);
	private static final String USER_AGENT = "CapeLog-RuneLite-Plugin/1.0 (+https://github.com/TheeKeyper/cape-log)";
	private static final HttpUrl IMAGES = HttpUrl.parse("https://oldschool.runescape.wiki/images/");
	private static final long MAX_DOWNLOAD_BYTES = 3_000_000;
	// The biggest a saved picture gets. The boxes draw them smaller than this.
	private static final int MAX_SIZE = 180;
	private static final int MAX_RUNNING = 2;
	// A picture that couldn't be downloaded is tried again after this long.
	private static final long RETRY_MS = 10 * 60 * 1000;

	private final OkHttpClient okHttpClient;
	private final Executor executor;
	private final Filepath directory;

	private final Map<String, BufferedImage> ready = new HashMap<>();
	// Pictures already asked for, and when they may be tried again.
	private final Map<String, Long> asked = new HashMap<>();
	private final Deque<String> waiting = new ArrayDeque<>();
	private int running;
	private boolean stopped;
	// Called on the Swing thread when a picture has arrived.
	private final Runnable onArrival;

	CapePictures(OkHttpClient okHttpClient, Executor executor, Filepath pluginDirectory, Runnable onArrival)
	{
		this.okHttpClient = okHttpClient;
		this.executor = executor;
		this.directory = pluginDirectory.joinSegment("pictures");
		this.onArrival = onArrival;
	}

	/** The picture with this name, or null while it isn't there yet. */
	BufferedImage get(String name)
	{
		if (stopped || name == null || name.isEmpty())
		{
			return null;
		}

		BufferedImage image = ready.get(name);

		if (image == null && asked.getOrDefault(name, 0L) <= System.currentTimeMillis())
		{
			asked.put(name, Long.MAX_VALUE);
			executor.execute(() -> readSaved(name));
		}

		return image;
	}

	void stop()
	{
		stopped = true;
		waiting.clear();
		ready.clear();
	}

	/** Its file's name: letters, digits and dashes only, so every computer accepts it. */
	private Filepath fileOf(String name)
	{
		return directory.joinSegment(name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-") + "-"
			+ Integer.toHexString(name.hashCode()) + ".png");
	}

	/** Looks for the saved copy, then queues a download. Not on the Swing thread. */
	private void readSaved(String name)
	{
		BufferedImage image = null;

		try
		{
			Filepath file = fileOf(name);

			if (file.exists())
			{
				try (InputStream in = file.openInputStream())
				{
					image = ImageIO.read(in);
				}
			}
		}
		catch (IOException | RuntimeException e)
		{
			log.debug("Cape Log: could not read the saved picture of {}", name, e);
		}

		BufferedImage saved = image;
		SwingUtilities.invokeLater(() ->
		{
			if (saved != null)
			{
				arrived(name, saved);
			}
			else if (!stopped)
			{
				waiting.add(name);
				startNext();
			}
		});
	}

	private void arrived(String name, BufferedImage image)
	{
		if (!stopped)
		{
			ready.put(name, image);
			onArrival.run();
		}
	}

	private void startNext()
	{
		while (!stopped && running < MAX_RUNNING && !waiting.isEmpty())
		{
			running++;
			download(waiting.poll());
		}
	}

	private void download(String name)
	{
		HttpUrl url = IMAGES.newBuilder().addPathSegment(name.replace(' ', '_') + "_detail.png").build();
		Request request = new Request.Builder().url(url).header("User-Agent", USER_AGENT).build();

		okHttpClient.newCall(request).enqueue(new Callback()
		{
			@Override
			public void onFailure(Call call, IOException e)
			{
				log.debug("Cape Log: could not download the picture of {}", name, e);
				finished(name, null);
			}

			@Override
			public void onResponse(Call call, Response response)
			{
				BufferedImage image = null;

				try (response)
				{
					image = usable(name, response);
				}
				catch (IOException | RuntimeException e)
				{
					log.debug("Cape Log: could not use the picture of {}", name, e);
				}

				finished(name, image);
			}
		});
	}

	private void finished(String name, BufferedImage image)
	{
		SwingUtilities.invokeLater(() ->
		{
			running--;

			if (image != null)
			{
				arrived(name, image);
			}
			else
			{
				asked.put(name, System.currentTimeMillis() + RETRY_MS);
			}

			startNext();
		});
	}

	/** The downloaded picture, shrunk and saved, or null if it isn't one. On OkHttp's thread. */
	private BufferedImage usable(String name, Response response) throws IOException
	{
		ResponseBody body = response.body();

		if (!response.isSuccessful() || body == null || body.contentLength() > MAX_DOWNLOAD_BYTES)
		{
			return null;
		}

		BufferedImage original = ImageIO.read(new ByteArrayInputStream(body.bytes()));

		if (original == null)
		{
			return null;
		}

		BufferedImage image = fit(original, MAX_SIZE, MAX_SIZE);

		if (image == null)
		{
			return null;
		}

		try
		{
			ByteArrayOutputStream png = new ByteArrayOutputStream();
			ImageIO.write(image, "png", png);
			directory.createDirectories();
			fileOf(name).write(png.toByteArray());
		}
		catch (IOException | RuntimeException e)
		{
			// Still shown. It is downloaded again next time.
			log.debug("Cape Log: could not save the picture of {}", name, e);
		}

		return image;
	}

	/** Cuts off the empty edges and shrinks the picture to fit. Never makes it bigger. Null if it is empty. */
	static BufferedImage fit(BufferedImage source, int width, int height)
	{
		BufferedImage current = trimmed(source);

		if (current == null)
		{
			return null;
		}

		double scale = Math.min(1.0, Math.min((double) width / current.getWidth(), (double) height / current.getHeight()));
		int w = Math.max(1, (int) Math.round(current.getWidth() * scale));
		int h = Math.max(1, (int) Math.round(current.getHeight() * scale));

		// Shrinks in halves first, so it stays smooth.
		while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h)
		{
			current = scaled(current, current.getWidth() / 2, current.getHeight() / 2);
		}

		return scaled(current, w, h);
	}

	/** The picture without its empty edges, or null if there is nothing in it. */
	static BufferedImage trimmed(BufferedImage source)
	{
		int left = source.getWidth();
		int top = source.getHeight();
		int right = -1;
		int bottom = -1;

		for (int y = 0; y < source.getHeight(); y++)
		{
			for (int x = 0; x < source.getWidth(); x++)
			{
				if (source.getRGB(x, y) >>> 24 > 8)
				{
					left = Math.min(left, x);
					right = Math.max(right, x);
					top = Math.min(top, y);
					bottom = y;
				}
			}
		}

		return right < 0 ? null : source.getSubimage(left, top, right - left + 1, bottom - top + 1);
	}

	/** A see-through gray copy, for a cape that isn't logged yet. Null for no picture. */
	static BufferedImage grayedOut(BufferedImage source)
	{
		if (source == null)
		{
			return null;
		}

		BufferedImage out = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);

		for (int y = 0; y < source.getHeight(); y++)
		{
			for (int x = 0; x < source.getWidth(); x++)
			{
				int color = source.getRGB(x, y);
				int light = ((color >> 16 & 255) * 30 + (color >> 8 & 255) * 59 + (color & 255) * 11) / 100;
				// Lifted a little, so a black cape still shows on the dark box.
				int gray = 50 + light * 4 / 5;
				int alpha = (color >>> 24) * 45 / 100;
				out.setRGB(x, y, alpha << 24 | gray << 16 | gray << 8 | gray);
			}
		}

		return out;
	}

	private static BufferedImage scaled(BufferedImage source, int w, int h)
	{
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(source, 0, 0, w, h, null);
		g.dispose();
		return out;
	}
}
