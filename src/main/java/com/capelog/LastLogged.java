package com.capelog;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.List;
import javax.swing.JComponent;
import net.runelite.client.ui.FontManager;

/** A sunken box with "Last logged" on the left and the newest cape on the right. */
final class LastLogged extends JComponent
{
	private static final String CAPTION = "Last logged";
	private String name = "";

	/** Shows the newest cape with a date. */
	void show(List<CapeBook.Row> rows, boolean loggedIn)
	{
		CapeBook.Row newest = null;

		for (CapeBook.Row row : rows)
		{
			if (row.when > 0 && (newest == null || row.when > newest.when))
			{
				newest = row;
			}
		}

		name = !loggedIn ? "" : newest == null ? "Nothing yet" : newest.name;
		setToolTipText(newest == null ? null : newest.name);
		repaint();
	}

	@Override
	public Dimension getPreferredSize()
	{
		return isPreferredSizeSet() ? super.getPreferredSize() : new Dimension(1, 26);
	}

	@Override
	protected void paintComponent(Graphics g)
	{
		int w = getWidth();
		int h = getHeight();
		g.setColor(OsrsStyle.WELL);
		g.fillRect(0, 0, w, h);
		g.setColor(OsrsStyle.OUTLINE);
		g.drawRect(0, 0, w - 1, h - 1);

		Graphics2D g2 = (Graphics2D) g.create();
		Font plain = FontManager.getRunescapeFont();
		Font bold = FontManager.getRunescapeBoldFont();
		g2.setFont(plain);
		FontMetrics fm = g2.getFontMetrics();
		int y = (h - fm.getHeight()) / 2 + fm.getAscent();
		CapeLogWindow.shadowed(g2, CAPTION, 9, y, OsrsStyle.TEXT);
		int room = w - 9 - fm.stringWidth(CAPTION) - 12 - 8;
		g2.setFont(bold);
		fm = g2.getFontMetrics();
		String shown = CapeLogWindow.fit(name, fm, room);
		CapeLogWindow.shadowed(g2, shown, w - 8 - fm.stringWidth(shown), y, OsrsStyle.ORANGE);
		g2.dispose();
	}
}
