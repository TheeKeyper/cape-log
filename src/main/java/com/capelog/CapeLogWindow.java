package com.capelog;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import net.runelite.client.ui.FontManager;
import net.runelite.client.util.AsyncBufferedImage;

/**
 * The big Cape Log window, opened from the wide button in the side panel. It looks like the game's collection log: tabs
 * across the top with a search box, the types of cape down the left, and on the right a scrolling grid of boxes, 4 across.
 * A logged cape's box shows its picture and a green check; the others show it grayed out. Right-click a box to change it.
 */
final class CapeLogWindow extends JDialog
{
	static final Color DONE = new Color(110, 220, 120);
	private static final Color SOME = OsrsStyle.YELLOW;
	private static final Color DATE = new Color(255, 200, 60);
	private static final String ALL = "All capes";

	/** The tabs across the top, in order. */
	private enum Tab
	{
		BY_TYPE("By type", "Every cape, type by type"),
		A_TO_Z("A to Z", "Every cape in alphabetical order"),
		DONE("Done", "Only the capes you have logged"),
		TODO("To do", "Only the capes you haven't logged yet"),
		RECENT("Most recent", "The capes you logged last, newest first");

		final String label;
		final String tip;

		Tab(String label, String tip)
		{
			this.label = label;
			this.tip = tip;
		}

		boolean shows(CapeBook.Row row)
		{
			return this == DONE ? row.done : this == TODO ? !row.done : this != RECENT || row.when > 0;
		}
	}

	/** A line on the left: a type of cape with its count, or the small heading over Bonus. */
	private static final class TypeLine
	{
		final String type;
		final int done;
		final int total;
		// Nothing in it on the current tab.
		final boolean dim;

		TypeLine(String type, int done, int total, boolean dim)
		{
			this.type = type;
			this.done = done;
			this.total = total;
			this.dim = dim;
		}

		boolean heading()
		{
			return type == null;
		}
	}

	private final CapeLogPanel panel;
	private final CapeLogPlugin plugin;

	private final DefaultListModel<TypeLine> typeModel = new DefaultListModel<>();
	private final JList<TypeLine> types = new JList<>(typeModel);
	private final List<TabButton> tabButtons = new ArrayList<>();
	private Tab tab = Tab.BY_TYPE;
	private String type = ALL;

	private final Heading heading = new Heading();
	private final Grid grid = new Grid();
	private final JScrollPane gridScroll;
	private final ProgressBar totalBar = new ProgressBar();
	private final LastLogged lastLogged = new LastLogged();
	private final JTextField search = new SearchField();

	private List<CapeBook.Row> rows = new ArrayList<>();
	private boolean loggedIn = false;
	private boolean updating = false;
	// What the grid showed last time, so it only jumps back to the top when something else is shown.
	private String shownKey = "";

	CapeLogWindow(Window owner, CapeLogPanel panel, CapeLogPlugin plugin)
	{
		super(owner, "Cape Log", ModalityType.MODELESS);
		this.panel = panel;
		this.plugin = plugin;
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);

		JPanel content = new OsrsStyle.StonePanel(new BorderLayout(0, 10));
		content.setBorder(BorderFactory.createEmptyBorder(10, 16, 12, 14));

		JLabel title = new JLabel("Cape Log")
		{
			@Override
			protected void paintComponent(Graphics g)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setFont(getFont());
				int y = g2.getFontMetrics().getAscent();
				g2.setColor(Color.BLACK);
				g2.drawString(getText(), 7, y + 2);
				g2.setColor(OsrsStyle.ORANGE);
				g2.drawString(getText(), 5, y);
				g2.dispose();
			}
		};
		title.setFont(FontManager.getRunescapeBoldFont().deriveFont(32f));
		CloseButton close = new CloseButton();
		close.addActionListener(e -> dispose());
		JPanel closeHolder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		closeHolder.setOpaque(false);
		closeHolder.add(close);
		title.setPreferredSize(new Dimension(200, 32));
		JPanel titleRow = new JPanel(new BorderLayout());
		titleRow.setOpaque(false);
		titleRow.add(title, BorderLayout.CENTER);
		titleRow.add(closeHolder, BorderLayout.EAST);

		// The tabs, with the search box on the right.
		JPanel tabRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
		tabRow.setOpaque(false);

		for (Tab t : Tab.values())
		{
			TabButton button = new TabButton(t);
			tabButtons.add(button);
			tabRow.add(button);
		}

		search.setToolTipText("Find a cape by name");
		search.setPreferredSize(new Dimension(240, 32));
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				refresh();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				refresh();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				refresh();
			}
		});

		JPanel controls = new JPanel(new BorderLayout(10, 0));
		controls.setOpaque(false);
		controls.add(tabRow, BorderLayout.CENTER);
		controls.add(search, BorderLayout.EAST);

		JPanel top = new JPanel(new BorderLayout(0, 7));
		top.setOpaque(false);
		top.add(titleRow, BorderLayout.NORTH);
		top.add(controls, BorderLayout.SOUTH);
		content.add(top, BorderLayout.NORTH);

		// The types down the left.
		types.setCellRenderer(new TypeRenderer());
		types.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		types.setBackground(OsrsStyle.WELL);
		types.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				int index = types.locationToIndex(e.getPoint());

				if (index >= 0 && types.getCellBounds(index, index).contains(e.getPoint()))
				{
					typePicked(typeModel.get(index));
				}
			}
		});
		// The up and down keys.
		types.addListSelectionListener(e ->
		{
			if (!e.getValueIsAdjusting() && !updating && types.getSelectedIndex() >= 0)
			{
				typePicked(typeModel.get(types.getSelectedIndex()));
			}
		});
		JScrollPane typeScroll = new JScrollPane(types,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		typeScroll.setBorder(OsrsStyle.sunken());
		typeScroll.setBackground(OsrsStyle.WELL);
		typeScroll.getViewport().setBackground(OsrsStyle.WELL);
		typeScroll.setPreferredSize(new Dimension(230, 100));

		// On the right: the heading stays put while the grid under it scrolls.
		gridScroll = new JScrollPane(grid,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		gridScroll.setBorder(BorderFactory.createEmptyBorder());
		gridScroll.setOpaque(false);
		gridScroll.getViewport().setOpaque(false);

		JPanel page = new JPanel(new BorderLayout());
		page.setBackground(OsrsStyle.WELL);
		page.setBorder(OsrsStyle.sunken());
		page.add(heading, BorderLayout.NORTH);
		page.add(gridScroll, BorderLayout.CENTER);

		JPanel middle = new JPanel(new BorderLayout(12, 0));
		middle.setOpaque(false);
		middle.add(typeScroll, BorderLayout.WEST);
		middle.add(page, BorderLayout.CENTER);
		content.add(middle, BorderLayout.CENTER);

		// Along the bottom: the overall bar, the last cape logged, Import capes and More...
		totalBar.setPreferredSize(new Dimension(460, 26));
		lastLogged.setPreferredSize(new Dimension(315, 26));
		JPanel numbers = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
		numbers.setOpaque(false);
		numbers.add(totalBar);
		numbers.add(javax.swing.Box.createHorizontalStrut(16));
		numbers.add(lastLogged);

		JButton importButton = new JButton("Import capes");
		importButton.setToolTipText("Fill in your log with capes you already have");
		importButton.addActionListener(e -> panel.showImport(this));
		JButton moreButton = new JButton("More...");
		moreButton.setToolTipText("Add a cape, refresh the list, or save a backup");
		panel.opensMenu(moreButton, this, true);
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 9, 0));
		buttons.setOpaque(false);

		for (JButton button : new JButton[]{importButton, moreButton})
		{
			buttons.add(button);
			button.setFont(FontManager.getRunescapeFont());
		}

		OsrsStyle.styleButtons(buttons, null, 4, 0);
		importButton.setPreferredSize(new Dimension(120, 27));
		moreButton.setPreferredSize(new Dimension(96, 27));

		JPanel bottom = new JPanel(new BorderLayout());
		bottom.setOpaque(false);
		bottom.add(numbers, BorderLayout.CENTER);
		bottom.add(buttons, BorderLayout.EAST);
		content.add(bottom, BorderLayout.SOUTH);
		setContentPane(content);

		Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
		setSize(Math.min(1250, screen.width - 40), Math.min(920, screen.height - 60));
		setMinimumSize(new Dimension(Math.min(1060, screen.width - 40), Math.min(520, screen.height - 60)));
	}

	/** Every time the window is opened it starts on every cape, by type. */
	@Override
	public void setVisible(boolean visible)
	{
		if (visible && !isVisible())
		{
			tab = Tab.BY_TYPE;
			type = ALL;
			search.setText("");
			settingsChanged();
			refresh();
			types.ensureIndexIsVisible(0);
		}

		super.setVisible(visible);
	}

	void setData(List<CapeBook.Row> rows, boolean loggedIn)
	{
		this.rows = rows;
		this.loggedIn = loggedIn;
		refresh();
	}

	/** Shows the pictures and the boxes the way the settings say. */
	void settingsChanged()
	{
		CapeLogConfig config = plugin.config();
		heading.toggle.setSource(config.pictures());
		heading.requirements.setSelected(config.boxRequirements());
		heading.date.setSelected(config.boxDate());
		grid.revalidate();
		grid.repaint();
	}

	/** A picture has arrived. */
	void repaintGrid()
	{
		grid.repaint();
	}

	private void typePicked(TypeLine line)
	{
		if (line.heading())
		{
			refresh();
			return;
		}

		type = line.type;

		if (tab == Tab.RECENT)
		{
			tab = Tab.BY_TYPE;
		}

		if (!searchText().isEmpty())
		{
			// Clearing the box refreshes by itself.
			search.setText("");
			return;
		}

		refresh();
	}

	private void tabPicked(Tab picked)
	{
		tab = picked;
		refresh();
	}

	private String searchText()
	{
		return search.getText().trim().toLowerCase(Locale.ROOT);
	}

	private boolean isIn(CapeBook.Row row, String type)
	{
		return ALL.equals(type) ? row.counts() : row.group.equals(type);
	}

	private void refresh()
	{
		if (heading == null || grid == null)
		{
			return;
		}

		List<CapeBook.Row> all = loggedIn ? rows : new ArrayList<>();
		int done = 0;
		int total = 0;

		for (CapeBook.Row row : all)
		{
			total += row.counts() ? 1 : 0;
			done += row.counts() && row.done ? 1 : 0;
		}

		if (loggedIn)
		{
			totalBar.show(done, total);
		}
		else
		{
			totalBar.showWords("Log in to use your Cape Log");
		}

		lastLogged.show(all, loggedIn);

		for (TabButton button : tabButtons)
		{
			button.repaint();
		}

		String text = searchText();
		boolean byType = tab != Tab.RECENT && text.isEmpty();
		showTypes(all, byType);
		List<CapeBook.Row> boxes = new ArrayList<>();
		String key;

		if (!loggedIn)
		{
			heading.show("Log in", null, "");
			grid.setBoxes(boxes, "Log in to use your Cape Log");
			key = "login";
		}
		else if (!text.isEmpty())
		{
			for (CapeBook.Row row : all)
			{
				if (tab.shows(row) && row.name.toLowerCase(Locale.ROOT).contains(text))
				{
					boxes.add(row);
				}
			}

			heading.show("Search: " + search.getText().trim(), null,
				boxes.size() + " found" + (tab == Tab.BY_TYPE || tab == Tab.A_TO_Z ? "" : " in " + tab.label));
			grid.setBoxes(boxes, "Nothing found");
			key = tab + "|" + text;
		}
		else if (tab == Tab.RECENT)
		{
			for (CapeBook.Row row : all)
			{
				if (tab.shows(row))
				{
					boxes.add(row);
				}
			}

			boxes.sort((a, b) -> a.when != b.when ? Long.compare(b.when, a.when) : a.name.compareToIgnoreCase(b.name));
			heading.show(tab.label, null, tab.tip);
			grid.setBoxes(boxes, "Nothing here yet");
			key = tab.label;
		}
		else
		{
			int typeDone = 0;
			int typeTotal = 0;

			for (CapeBook.Row row : all)
			{
				if (isIn(row, type))
				{
					typeTotal++;
					typeDone += row.done ? 1 : 0;

					if (tab.shows(row))
					{
						boxes.add(row);
					}
				}
			}

			if (tab == Tab.A_TO_Z)
			{
				boxes.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
			}

			heading.show(type, new int[]{typeDone, typeTotal}, CapeList.BONUS.equals(type)
				? "These don't count toward the total" : "");
			grid.setBoxes(boxes, tab == Tab.TODO && typeTotal > 0 ? "All done!" : "Nothing here yet");
			key = tab + "|" + type;
		}

		if (!key.equals(shownKey))
		{
			shownKey = key;
			gridScroll.getViewport().setViewPosition(new Point(0, 0));
		}
	}

	/** The list on the left. Its counts are always for everything; a type is dim when the current tab has nothing in it. */
	private void showTypes(List<CapeBook.Row> all, boolean byType)
	{
		List<String> names = new ArrayList<>();
		names.add(ALL);
		names.addAll(plugin.groups());
		boolean bonus = plugin.config().showBonus();

		if (!bonus)
		{
			names.remove(CapeList.BONUS);
		}

		if (!names.contains(type))
		{
			type = ALL;
		}

		updating = true;
		typeModel.clear();
		int selected = -1;

		for (String name : names)
		{
			int done = 0;
			int total = 0;
			int shown = 0;

			for (CapeBook.Row row : all)
			{
				if (isIn(row, name))
				{
					total++;
					done += row.done ? 1 : 0;
					shown += tab.shows(row) ? 1 : 0;
				}
			}

			if (CapeList.BONUS.equals(name))
			{
				typeModel.addElement(new TypeLine(null, 0, 0, false));
			}

			if (byType && name.equals(type))
			{
				selected = typeModel.size();
			}

			typeModel.addElement(new TypeLine(name, done, total, shown == 0));
		}

		if (selected >= 0)
		{
			types.setSelectedIndex(selected);
		}
		else
		{
			types.clearSelection();
		}

		updating = false;
	}

	/** The color for a done count, like the collection log: white for none, yellow for some, green for all. */
	static Color progressColor(int done, int total)
	{
		return total > 0 && done >= total ? DONE : done > 0 ? SOME : OsrsStyle.WHITE;
	}

	/** Text with the game's black shadow under it. */
	static void shadowed(Graphics2D g, String text, int x, int y, Color color)
	{
		g.setColor(Color.BLACK);
		g.drawString(text, x + 1, y + 1);
		g.setColor(color);
		g.drawString(text, x, y);
	}

	/** Shortens text with "..." when it doesn't fit. */
	static String fit(String text, FontMetrics fm, int width)
	{
		if (fm.stringWidth(text) <= width)
		{
			return text;
		}

		for (int end = text.length() - 1; end > 0; end--)
		{
			String shorter = text.substring(0, end).trim() + "...";

			if (fm.stringWidth(shorter) <= width)
			{
				return shorter;
			}
		}

		return "...";
	}

	/** Splits text into at most two lines that fit the width; the second ends in "..." if it is still too long. */
	static List<String> wrap(String text, FontMetrics fm, int width)
	{
		List<String> lines = new ArrayList<>();

		if (fm.stringWidth(text) <= width)
		{
			lines.add(text);
			return lines;
		}

		int cut = -1;

		for (int space = text.indexOf(' '); space > 0; space = text.indexOf(' ', space + 1))
		{
			if (cut < 0 || fm.stringWidth(text.substring(0, space)) <= width)
			{
				cut = space;
			}
		}

		if (cut < 0)
		{
			lines.add(fit(text, fm, width));
			return lines;
		}

		lines.add(fit(text.substring(0, cut), fm, width));
		lines.add(fit(text.substring(cut + 1), fm, width));
		return lines;
	}

	/** The least room some text needs to fit on two lines. */
	static int needs(String text, FontMetrics fm)
	{
		int best = fm.stringWidth(text);

		for (int space = text.indexOf(' '); space > 0; space = text.indexOf(' ', space + 1))
		{
			best = Math.min(best, Math.max(fm.stringWidth(text.substring(0, space)), fm.stringWidth(text.substring(space + 1))));
		}

		return best;
	}

	/** A search box with a light "Search Name Here" while it is empty and not clicked into. */
	static final class SearchField extends JTextField
	{
		private boolean focused = false;

		SearchField()
		{
			setFont(FontManager.getRunescapeFont());
			OsrsStyle.styleField(this);
			addFocusListener(new FocusAdapter()
			{
				@Override
				public void focusGained(FocusEvent e)
				{
					focused = true;
					repaint();
				}

				@Override
				public void focusLost(FocusEvent e)
				{
					focused = false;
					repaint();
				}
			});
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			super.paintComponent(g);

			if (getText().isEmpty() && !focused)
			{
				g.setColor(OsrsStyle.TEXT);
				g.setFont(getFont());
				FontMetrics fm = g.getFontMetrics();
				g.drawString("Search Name Here", getInsets().left + 3, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
			}
		}
	}

	/**
	 * The heading over the grid: the type's name, and under it "Logged: 7/24  Still to get: 17" and a note, or a line of
	 * words. On the right are the Wiki / Game picture switch and the "Show in boxes" ticks.
	 */
	private final class Heading extends JComponent
	{
		private String title = "";
		private int[] numbers;
		private String line = "";
		private final JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
		final PictureToggle toggle = new PictureToggle();
		final JCheckBox requirements = tick("Requirements", "Show how to get each cape in its box", "boxRequirements");
		final JCheckBox date = tick("Date", "Show when you logged each cape in its box", "boxDate");

		Heading()
		{
			setLayout(null);
			controls.setOpaque(false);
			controls.add(label("Pictures:", 13));
			controls.add(toggle);
			controls.add(label("Show in boxes:", 12, 17));
			controls.add(requirements);
			controls.add(date);
			add(controls);
		}

		private JLabel label(String text, int right)
		{
			return label(text, right, 0);
		}

		private JLabel label(String text, int right, int left)
		{
			JLabel label = new JLabel(text);
			label.setForeground(OsrsStyle.TEXT);
			label.setFont(FontManager.getRunescapeFont());
			label.setBorder(BorderFactory.createEmptyBorder(4, left, 4, right));
			return label;
		}

		private JCheckBox tick(String name, String tip, String setting)
		{
			JCheckBox box = new JCheckBox(name);
			box.setToolTipText(tip);
			box.setOpaque(false);
			box.setFocusPainted(false);
			box.setForeground(OsrsStyle.TEXT);
			box.setFont(FontManager.getRunescapeFont());
			box.setIcon(new TickIcon(false));
			box.setSelectedIcon(new TickIcon(true));
			box.setIconTextGap(7);
			box.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 18));
			box.addActionListener(e -> plugin.setSetting(setting, box.isSelected()));
			return box;
		}

		@Override
		public void doLayout()
		{
			Dimension d = controls.getPreferredSize();
			controls.setBounds(getWidth() - d.width, 29, d.width, d.height);
		}

		void show(String title, int[] numbers, String line)
		{
			this.title = title;
			this.numbers = numbers;
			this.line = line;
			repaint();
		}

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(100, 67);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			Font plain = FontManager.getRunescapeFont();
			Font bold = FontManager.getRunescapeBoldFont();
			int x = 14;
			g2.setFont(bold);
			shadowed(g2, title, x, 23, OsrsStyle.ORANGE);
			int y = 49;

			if (numbers != null)
			{
				String left = "" + (numbers[1] - numbers[0]);
				x = part(g2, x, y, "Logged: ", numbers[0] + "/" + numbers[1], progressColor(numbers[0], numbers[1]), plain, bold) + 24;
				int room = g2.getFontMetrics(plain).stringWidth("Still to get: ") + g2.getFontMetrics(bold).stringWidth(left);

				// Left out when a narrow window has no room for it. The note after it too.
				if (x + room < controls.getX())
				{
					x = part(g2, x, y, "Still to get: ", left, OsrsStyle.WHITE, plain, bold) + 24;
				}
			}

			g2.setFont(plain);

			if (x + g2.getFontMetrics().stringWidth(line) < controls.getX() - 8)
			{
				shadowed(g2, line, x, y, numbers == null ? OsrsStyle.TEXT : DATE);
			}

			g2.setColor(OsrsStyle.LIGHT);
			g2.fillRect(0, getHeight() - 1, getWidth(), 1);
			g2.dispose();
		}

		/** "Name: value", the name in plain text and the value in its color. Returns where the next part can start. */
		private int part(Graphics2D g, int x, int y, String name, String value, Color color, Font plain, Font bold)
		{
			g.setFont(plain);
			shadowed(g, name, x, y, OsrsStyle.TEXT);
			x += g.getFontMetrics().stringWidth(name);
			g.setFont(bold);
			shadowed(g, value, x, y, color);
			return x + g.getFontMetrics().stringWidth(value);
		}
	}

	/** The switch between the wiki's pictures and the game's: two halves, the picked one lighter. */
	private final class PictureToggle extends JComponent
	{
		private static final int HALF = 52;
		private PictureSource source = PictureSource.WIKI;

		PictureToggle()
		{
			setPreferredSize(new Dimension(HALF * 2 - 1, 24));
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			setToolTipText("Pictures from the OSRS Wiki, or the game's own item pictures");
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					if (SwingUtilities.isLeftMouseButton(e))
					{
						PictureSource picked = e.getX() < HALF ? PictureSource.WIKI : PictureSource.GAME;

						if (picked != source)
						{
							setSource(picked);
							plugin.setSetting("pictures", picked);
							grid.repaint();
						}
					}
				}
			});
		}

		void setSource(PictureSource source)
		{
			this.source = source;
			repaint();
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setFont(FontManager.getRunescapeFont());
			FontMetrics fm = g2.getFontMetrics();

			for (PictureSource s : PictureSource.values())
			{
				int x = s == PictureSource.WIKI ? 0 : HALF - 1;
				boolean picked = s == source;
				g2.setColor(picked ? OsrsStyle.BUTTON_HOVER : OsrsStyle.DARK);
				g2.fillRect(x, 0, HALF, getHeight());

				if (picked)
				{
					OsrsStyle.bevel(g2, x, 0, HALF, getHeight(), 1, false);
				}
				else
				{
					g2.setColor(OsrsStyle.OUTLINE);
					g2.drawRect(x, 0, HALF - 1, getHeight() - 1);
				}

				shadowed(g2, s.toString(), x + (HALF - fm.stringWidth(s.toString())) / 2,
					(getHeight() - fm.getHeight()) / 2 + fm.getAscent(), picked ? OsrsStyle.WHITE : OsrsStyle.ORANGE);
			}

			g2.dispose();
		}
	}

	/**
	 * The grid of boxes, 4 across, as tall as it needs to be (the scroll pane around it scrolls). A logged cape has a white
	 * name, its date, its picture and a green check; one not logged yet is dark, with a faded name and a grayed out picture.
	 */
	private final class Grid extends JComponent implements Scrollable
	{
		static final int COLUMNS = 4;
		static final int GAP = 12;
		static final int SIDE_GAP = 8;
		static final int EDGE = 10;
		private static final int LINE = 16;
		private static final int SCROLL_STEP = 40;
		// The most room a picture gets, how far its middle is from the box's right edge, and the furthest right it goes.
		private static final int PICTURE_ROOM = 76;
		private static final int PICTURE_MIDDLE = 65;
		private static final int PICTURE_EDGE = 18;
		private static final int SMALL_PICTURE = 46;

		private List<CapeBook.Row> boxes = new ArrayList<>();
		private String emptyText = "";
		// Wiki pictures shrunk to fit a box: name -> {the picture, its room, the result, the result grayed out}.
		private final Map<String, Object[]> fitted = new HashMap<>();
		// The game's pictures, asked for once.
		private final Map<Integer, BufferedImage> gamePictures = new HashMap<>();

		Grid()
		{
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					menu(e);
				}

				@Override
				public void mouseReleased(MouseEvent e)
				{
					menu(e);
				}
			});
			// Turns on the hover text (the full name and requirement).
			setToolTipText("");
		}

		@Override
		public String getToolTipText(MouseEvent e)
		{
			int index = boxAt(e.getX(), e.getY());

			if (index < 0)
			{
				return null;
			}

			CapeBook.Row row = boxes.get(index);
			return row.requirement.isEmpty() ? row.name : row.name + ": " + row.requirement;
		}

		void setBoxes(List<CapeBook.Row> boxes, String emptyText)
		{
			this.boxes = boxes;
			this.emptyText = emptyText;
			revalidate();
			repaint();
		}

		private void menu(MouseEvent e)
		{
			int index = e.isPopupTrigger() ? boxAt(e.getX(), e.getY()) : -1;

			if (index >= 0)
			{
				panel.showRowMenu(this, e.getX(), e.getY(), boxes.get(index).key, CapeLogWindow.this);
			}
		}

		private int boxHeight()
		{
			return heading.requirements.isSelected() && heading.date.isSelected() ? 95 : 76;
		}

		private int boxWidth()
		{
			return Math.max(60, (getWidth() - EDGE * 2 - SIDE_GAP * (COLUMNS - 1)) / COLUMNS);
		}

		private Rectangle boxRect(int index)
		{
			int w = boxWidth();
			int h = boxHeight();
			return new Rectangle(EDGE + index % COLUMNS * (w + SIDE_GAP), EDGE + index / COLUMNS * (h + GAP), w, h);
		}

		private int boxAt(int x, int y)
		{
			for (int i = 0; i < boxes.size(); i++)
			{
				if (boxRect(i).contains(x, y))
				{
					return i;
				}
			}

			return -1;
		}

		@Override
		public Dimension getPreferredSize()
		{
			int lines = (boxes.size() + COLUMNS - 1) / COLUMNS;
			return new Dimension(400, EDGE * 2 + Math.max(1, lines) * (boxHeight() + GAP) - GAP);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
		{
			return SCROLL_STEP;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
		{
			return Math.max(boxHeight(), visible.height - boxHeight());
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return false;
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();

			if (boxes.isEmpty())
			{
				g2.setFont(FontManager.getRunescapeFont());
				shadowed(g2, emptyText, (getWidth() - g2.getFontMetrics().stringWidth(emptyText)) / 2, 40, OsrsStyle.TEXT);
			}

			Rectangle clip = g2.getClipBounds();

			for (int i = 0; i < boxes.size(); i++)
			{
				Rectangle r = boxRect(i);

				if (clip == null || clip.intersects(r))
				{
					paintBox(g2, boxes.get(i), r);
				}
			}

			g2.dispose();
		}

		private void paintBox(Graphics2D g, CapeBook.Row row, Rectangle r)
		{
			g.setColor(row.done ? OsrsStyle.STONE : OsrsStyle.DARK);
			g.fillRect(r.x, r.y, r.width, r.height);
			g.setColor(OsrsStyle.OUTLINE);
			g.drawRect(r.x, r.y, r.width - 1, r.height - 1);

			int left = r.x + 10;

			if (row.done)
			{
				paintCheck(g, r.x + r.width - 23, r.y + 11);
			}

			// The words come first: the picture moves over, or gets smaller, so a long name or requirement fits on two
			// lines. A requirement never makes it smaller than SMALL_PICTURE.
			String date = row.done ? Dates.full(row.when) : "Not yet";
			FontMetrics plain = g.getFontMetrics(FontManager.getRunescapeFont());
			int words = Math.max(needs(row.name, g.getFontMetrics(FontManager.getRunescapeBoldFont())),
				plain.stringWidth(date));

			if (heading.requirements.isSelected())
			{
				words = Math.max(words, Math.min(needs(row.requirement, plain),
					r.width - 10 - 5 - SMALL_PICTURE - PICTURE_EDGE));
			}

			int right = paintPicture(g, row, r, left + words + 5) - 5;
			g.setFont(FontManager.getRunescapeBoldFont());
			List<String> name = wrap(row.name, g.getFontMetrics(), Math.max(20, right - left));
			int y = r.y + 16;

			for (String line : name)
			{
				shadowed(g, line, left, y, row.done ? OsrsStyle.WHITE : OsrsStyle.TEXT_OFF);
				y += 14;
			}

			// From the bottom up: the date, then the requirement.
			g.setFont(FontManager.getRunescapeFont());
			FontMetrics fm = g.getFontMetrics();
			y = r.y + r.height - 12;

			if (heading.date.isSelected())
			{
				shadowed(g, fit(date, fm, right - left), left, y, row.done ? DATE : OsrsStyle.TEXT_OFF);
				y -= LINE;
			}

			if (heading.requirements.isSelected() && !row.requirement.isEmpty())
			{
				List<String> lines = wrap(row.requirement, fm, Math.max(20, right - left));

				for (int i = lines.size() - 1; i >= 0; i--)
				{
					shadowed(g, lines.get(i), left, y, row.done ? OsrsStyle.TEXT : OsrsStyle.TEXT_OFF);
					y -= LINE;
				}
			}
		}

		private void paintCheck(Graphics2D g, int x, int y)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g2.setStroke(new BasicStroke(2f));
			g2.setColor(DONE);
			g2.drawPolyline(new int[]{x, x + 5, x + 16}, new int[]{y + 7, y + 12, y}, 3);
			g2.dispose();
		}

		/**
		 * Draws the cape's picture on the right of its box, right of from; grayed out if it isn't logged. Returns where the
		 * picture starts.
		 */
		private int paintPicture(Graphics2D g, CapeBook.Row row, Rectangle r, int from)
		{
			int edge = r.x + r.width - PICTURE_EDGE;
			int room = Math.max(24, Math.min(edge - from, Math.min(PICTURE_ROOM, r.width / 3)));
			int height = r.height - 14;
			boolean wiki = heading.toggle.source == PictureSource.WIKI;
			BufferedImage picture = wiki ? wikiPicture(row.picture, room, height, !row.done) : null;
			int scale = 1;

			if (picture == null)
			{
				picture = gamePicture(row.image, !row.done);
				scale = picture == null || picture.getHeight() * 2 > height || picture.getWidth() * 2 > room ? 1 : 2;
			}

			if (picture == null)
			{
				return r.x + r.width - 30;
			}

			int w = picture.getWidth() * scale;
			int h = picture.getHeight() * scale;
			int x = Math.max(r.x + r.width - PICTURE_MIDDLE - w / 2, Math.min(from, edge - w));
			g.drawImage(picture, x, r.y + (r.height - h) / 2 + 1, w, h, null);
			return x;
		}

		private BufferedImage wikiPicture(String name, int width, int height, boolean gray)
		{
			BufferedImage source = plugin.wikiPicture(name);

			if (source == null)
			{
				return null;
			}

			int size = width * 10000 + height;
			Object[] kept = fitted.get(name);

			if (kept == null || kept[0] != source || !Objects.equals(kept[1], size))
			{
				kept = new Object[]{source, size, CapePictures.fit(source, width, height), null};
				fitted.put(name, kept);
			}

			if (gray && kept[3] == null)
			{
				kept[3] = CapePictures.grayedOut((BufferedImage) kept[2]);
			}

			return (BufferedImage) kept[gray ? 3 : 2];
		}

		/** The game's picture without its empty edges, or null while it is loading. */
		private BufferedImage gamePicture(int item, boolean gray)
		{
			BufferedImage image = gamePictures.computeIfAbsent(item, i ->
			{
				BufferedImage asked = plugin.gamePicture(i);

				if (asked instanceof AsyncBufferedImage)
				{
					((AsyncBufferedImage) asked).onLoaded(() -> SwingUtilities.invokeLater(this::repaint));
				}

				return asked;
			});
			BufferedImage trimmed = image == null ? null : CapePictures.trimmed(image);
			return gray ? CapePictures.grayedOut(trimmed) : trimmed;
		}
	}

	/** A tab across the top: stone, brighter when picked, with orange words. */
	private final class TabButton extends JComponent
	{
		final Tab tab;

		TabButton(Tab tab)
		{
			this.tab = tab;
			setFont(FontManager.getRunescapeBoldFont());
			setToolTipText(tab.tip);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
			addMouseListener(new MouseAdapter()
			{
				@Override
				public void mousePressed(MouseEvent e)
				{
					if (SwingUtilities.isLeftMouseButton(e))
					{
						tabPicked(TabButton.this.tab);
					}
				}
			});
		}

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(getFontMetrics(getFont()).stringWidth(tab.label) + 27, 32);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			boolean picked = CapeLogWindow.this.tab == tab;
			g2.setColor(picked ? OsrsStyle.BUTTON_HOVER : OsrsStyle.BUTTON_OFF);
			g2.fillRect(0, 0, getWidth(), getHeight());
			OsrsStyle.bevel(g2, 0, 0, getWidth(), getHeight(), 2, false);
			g2.setFont(getFont());
			FontMetrics fm = g2.getFontMetrics();
			int x = (getWidth() - fm.stringWidth(tab.label)) / 2;
			int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
			shadowed(g2, tab.label, x, y, picked ? OsrsStyle.WHITE : OsrsStyle.ORANGE);
			g2.dispose();
		}
	}

	/** A tick box: a sunken square, with a green tick when it is on. */
	static final class TickIcon implements Icon
	{
		private final boolean ticked;

		TickIcon(boolean ticked)
		{
			this.ticked = ticked;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setColor(OsrsStyle.WELL);
			g2.fillRect(x, y, 18, 18);
			OsrsStyle.bevel(g2, x, y, 18, 18, 1, true);

			if (ticked)
			{
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.setColor(DONE);
				g2.drawPolyline(new int[]{x + 4, x + 8, x + 14}, new int[]{y + 9, y + 13, y + 5}, 3);
			}

			g2.dispose();
		}

		@Override
		public int getIconWidth()
		{
			return 18;
		}

		@Override
		public int getIconHeight()
		{
			return 18;
		}
	}

	/** The X in the top right corner that closes the window, like the game's. */
	static final class CloseButton extends JButton
	{
		CloseButton()
		{
			setToolTipText("Close");
			setContentAreaFilled(false);
			setBorderPainted(false);
			setFocusPainted(false);
			setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
		}

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(30, 30);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int s = Math.min(getWidth(), getHeight());
			int x = (getWidth() - s) / 2;
			int y = (getHeight() - s) / 2;
			boolean over = getModel().isRollover();
			g2.setColor(over ? OsrsStyle.BUTTON_HOVER : OsrsStyle.BUTTON);
			g2.fillRect(x, y, s, s);
			OsrsStyle.bevel(g2, x, y, s, s, 2, getModel().isPressed());
			int pad = 9;
			g2.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g2.setColor(Color.BLACK);
			g2.drawLine(x + pad + 1, y + pad + 1, x + s - pad + 1, y + s - pad + 1);
			g2.drawLine(x + s - pad + 1, y + pad + 1, x + pad + 1, y + s - pad + 1);
			g2.setStroke(new BasicStroke(2.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			g2.setColor(over ? OsrsStyle.YELLOW : OsrsStyle.ORANGE);
			g2.drawLine(x + pad, y + pad, x + s - pad, y + s - pad);
			g2.drawLine(x + s - pad, y + pad, x + pad, y + s - pad);
			g2.dispose();
		}
	}

	/** A type on the left with its done/total, white for none, yellow for some, green for all; or the line over Bonus. */
	private static final class TypeRenderer extends JPanel implements ListCellRenderer<TypeLine>
	{
		private final JLabel nameLabel = new JLabel();
		private final JLabel countLabel = new JLabel();
		private TypeLine line;

		TypeRenderer()
		{
			super(new BorderLayout());
			setOpaque(true);
			nameLabel.setFont(FontManager.getRunescapeFont());
			countLabel.setFont(FontManager.getRunescapeFont());
			add(nameLabel, BorderLayout.WEST);
			add(countLabel, BorderLayout.EAST);
		}

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(10, line != null && line.heading() ? 38 : 32);
		}

		@Override
		public Component getListCellRendererComponent(JList<? extends TypeLine> list, TypeLine line, int index,
			boolean selected, boolean focus)
		{
			this.line = line;

			if (line.heading())
			{
				setBackground(OsrsStyle.WELL);
				setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(10, 0, 0, 0, OsrsStyle.WELL),
					BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, OsrsStyle.LIGHT),
						BorderFactory.createEmptyBorder(6, 12, 0, 12))));
				nameLabel.setText("Extra, not in the total");
				nameLabel.setForeground(OsrsStyle.TEXT);
				countLabel.setText("");
				return this;
			}

			setBackground(selected ? OsrsStyle.BUTTON_HOVER : OsrsStyle.WELL);
			setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, OsrsStyle.OUTLINE),
				BorderFactory.createEmptyBorder(2, 12, 2, 10)));
			Color color = line.dim ? OsrsStyle.TEXT_OFF : progressColor(line.done, line.total);
			nameLabel.setText(line.type);
			nameLabel.setForeground(color);
			countLabel.setText(line.total == 0 ? "" : line.done + "/" + line.total);
			countLabel.setForeground(color);
			return this;
		}
	}
}
