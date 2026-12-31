package com.capelog;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.util.Locale;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/** The overall bar: a sunken box, dark red with green filling in from the left, the percent on the left and the count on the right. */
final class ProgressBar extends JComponent
{
	private static final Color TODO = new Color(120, 32, 28);
	private static final Color DONE = new Color(35, 107, 38);

	private double fraction;
	private String left = "";
	private String right = "";

	void show(int done, int total)
	{
		fraction = total == 0 ? 0 : (double) done / total;
		left = String.format(Locale.US, "%.1f%%", 100 * fraction);
		right = done + " / " + total + " done";
		repaint();
	}

	/** One line of words in the middle instead. */
	void showWords(String words)
	{
		fraction = 0;
		left = words;
		right = "";
		repaint();
	}

	@Override
	public Dimension getPreferredSize()
	{
		return isPreferredSizeSet() ? super.getPreferredSize() : new Dimension(1, 28);
	}

	@Override
	protected void paintComponent(Graphics g)
	{
		int w = getWidth();
		int h = getHeight();
		g.setColor(TODO);
		g.fillRect(0, 0, w, h);
		g.setColor(DONE);
		g.fillRect(0, 0, (int) Math.round(w * fraction), h);
		g.setColor(OsrsStyle.OUTLINE);
		g.drawRect(0, 0, w - 1, h - 1);

		g.setFont(FontManager.getRunescapeBoldFont());
		FontMetrics fm = g.getFontMetrics();
		int y = (h - fm.getHeight()) / 2 + fm.getAscent();
		words(g, left, right.isEmpty() ? (w - fm.stringWidth(left)) / 2 : 9, y);
		words(g, right, w - 8 - fm.stringWidth(right), y);
	}

	private static void words(Graphics g, String text, int x, int y)
	{
		g.setColor(Color.BLACK);
		g.drawString(text, x + 1, y + 1);
		g.setColor(Color.WHITE);
		g.drawString(text, x, y);
	}
}
