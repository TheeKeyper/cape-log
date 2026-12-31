package com.capelog;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import net.runelite.client.ui.FontManager;

/**
 * The Import capes pop-up. It doesn't block the game, so the bank or the collection log can be opened while it is up: its
 * lines turn to Ready by themselves.
 */
final class ImportDialog extends JDialog
{
	private static final Color READY = CapeLogWindow.DONE;

	private final CapeLogPlugin plugin;
	private final Place carried = new Place("Worn and inventory");
	private final Place bank = new Place("Bank");
	private final Place collectionLog = new Place("The game's collection log");
	private final JButton importButton = new JButton("Import");
	private final Timer timer = new Timer(400, e -> look());

	ImportDialog(Window owner, CapeLogPlugin plugin)
	{
		super(owner, "Import capes", ModalityType.MODELESS);
		this.plugin = plugin;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		setResizable(false);

		OsrsStyle.StonePanel root = new OsrsStyle.StonePanel(new BorderLayout(0, 14));
		root.setBorder(BorderFactory.createEmptyBorder(14, 18, 18, 18));

		OsrsStyle.WellPanel heading = new OsrsStyle.WellPanel(new BorderLayout());
		heading.setPreferredSize(new Dimension(424, 30));
		JLabel title = new JLabel("Import capes", SwingConstants.CENTER);
		title.setForeground(OsrsStyle.ORANGE);
		title.setFont(FontManager.getRunescapeBoldFont());
		heading.add(title, BorderLayout.CENTER);
		root.add(heading, BorderLayout.NORTH);

		JPanel places = new JPanel(new GridLayout(0, 1, 0, 6));
		places.setOpaque(false);
		places.add(carried);
		places.add(bank);
		places.add(collectionLog);

		JPanel body = new JPanel(new BorderLayout(0, 12));
		body.setOpaque(false);
		body.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));
		body.add(words(OsrsStyle.WHITE, "Fill in your log with capes you already have.", "It looks in these places:"),
			BorderLayout.NORTH);
		body.add(places, BorderLayout.CENTER);
		body.add(words(OsrsStyle.TEXT, "Imported capes say \"Already owned\". You can add the", "real date later with Edit date.",
			"", "Skip this if you want to start with every cape red."), BorderLayout.SOUTH);
		root.add(body, BorderLayout.CENTER);

		importButton.addActionListener(e -> runImport());
		JButton notNow = new JButton("Not now");
		notNow.addActionListener(e -> dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 20, 0));
		buttons.setOpaque(false);

		for (JButton button : new JButton[]{importButton, notNow})
		{
			button.setFont(FontManager.getRunescapeFont());
			buttons.add(button);
		}

		OsrsStyle.styleButtons(buttons, null, 6, 4);
		importButton.setPreferredSize(new Dimension(100, 32));
		notNow.setPreferredSize(new Dimension(100, 32));
		root.add(buttons, BorderLayout.SOUTH);

		setContentPane(root);
		getRootPane().registerKeyboardAction(e -> dispose(), KeyStroke.getKeyStroke("ESCAPE"),
			JComponent.WHEN_IN_FOCUSED_WINDOW);
		look();
		pack();
		setLocationRelativeTo(owner);
		timer.start();
	}

	@Override
	public void dispose()
	{
		timer.stop();
		super.dispose();
	}

	private static JPanel words(Color color, String... lines)
	{
		JPanel panel = new JPanel();
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		panel.setOpaque(false);

		for (String line : lines)
		{
			if (line.isEmpty())
			{
				panel.add(Box.createVerticalStrut(6));
				continue;
			}

			JLabel label = new JLabel(line);
			label.setForeground(color);
			label.setFont(FontManager.getRunescapeFont());
			label.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
			panel.add(label);
		}

		return panel;
	}

	/** Shows which places can be read now. */
	private void look()
	{
		carried.show(true, "Ready");
		bank.show(plugin.bankReady(), plugin.bankReady() ? "Ready" : "Open your bank first");
		collectionLog.show(plugin.collectionLogReady(), plugin.collectionLogReady() ? "Ready"
			: plugin.collectionLogOpen() ? "Now click its Search button" : "Open it in game first");
	}

	private void runImport()
	{
		importButton.setEnabled(false);
		plugin.importCapes(count ->
		{
			Window owner = getOwner();
			dispose();
			OsrsStyle.info(owner, "Import capes", count == 0 ? "No new capes found. Your log already has everything in those places."
				: count == 1 ? "1 cape was added to your log." : count + " capes were added to your log.");
		});
	}

	/** One of the places it looks: a check or an exclamation mark, its name, and whether it can be read. */
	private static final class Place extends JComponent
	{
		private final String name;
		private boolean ready;
		private String words = "";

		Place(String name)
		{
			this.name = name;
			setPreferredSize(new Dimension(412, 32));
		}

		void show(boolean ready, String words)
		{
			this.ready = ready;
			this.words = words;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			int w = getWidth();
			int h = getHeight();
			g2.setColor(OsrsStyle.WELL);
			g2.fillRect(0, 0, w, h);
			g2.setColor(OsrsStyle.OUTLINE);
			g2.drawRect(0, 0, w - 1, h - 1);

			if (ready)
			{
				Graphics2D check = (Graphics2D) g2.create();
				check.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				check.setStroke(new BasicStroke(2f));
				check.setColor(READY);
				check.drawPolyline(new int[]{12, 17, 28}, new int[]{16, 21, 9}, 3);
				check.dispose();
			}
			else
			{
				g2.setColor(OsrsStyle.YELLOW);
				g2.fillRect(19, 8, 2, 10);
				g2.fillRect(19, 21, 2, 2);
			}

			g2.setFont(FontManager.getRunescapeFont());
			FontMetrics fm = g2.getFontMetrics();
			int y = (h - fm.getHeight()) / 2 + fm.getAscent();
			CapeLogWindow.shadowed(g2, name, 40, y, OsrsStyle.WHITE);
			CapeLogWindow.shadowed(g2, words, w - 12 - fm.stringWidth(words), y, ready ? READY : OsrsStyle.YELLOW);
			g2.dispose();
		}
	}
}
