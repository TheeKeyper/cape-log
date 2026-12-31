package com.capelog;

import com.google.gson.JsonParseException;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.swing.AbstractListModel;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.ui.FontManager;
import net.runelite.client.ui.PluginPanel;
import net.runelite.client.util.Filepath;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.LinkBrowser;

/** The side panel: the progress, the button to the big window, and the whole list. The menus and pop-ups are here too. */
class CapeLogPanel extends PluginPanel
{
	private static final Color DONE_COLOR = new Color(120, 220, 120);
	private static final Color TODO_COLOR = new Color(220, 100, 100);
	// The thin bars under the types: the game's health bar red and green.
	private static final Color BAR_DONE = new Color(30, 180, 50);
	private static final Color BAR_TODO = new Color(200, 30, 30);

	private static final String FILTER_ALL = "All";
	private static final String FILTER_DONE = "Done";
	private static final String FILTER_TODO = "To do";
	private static final String SORT_TYPE = "Sort: By type";
	private static final String SORT_AZ = "Sort: A to Z";
	private static final String SORT_RECENT = "Sort: Recent";

	// Where players can tell the developer about a problem.
	private static final String ISSUES_PAGE = "https://github.com/TheeKeyper/cape-log/issues";
	private static final String WIKI = "https://oldschool.runescape.wiki/w/";

	private final CapeLogPlugin plugin;

	// Every type starts closed. A new search starts with everything open.
	private final Set<String> open = new HashSet<>();
	private final Set<String> searchClosed = new HashSet<>();
	private String lastSearch = "";
	private boolean allOpen = false;

	private final EntryListModel model = new EntryListModel();
	// The list always matches the panel's width, so long names are cut short with "...".
	private final JList<Entry> list = new JList<Entry>(model)
	{
		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}
	};
	private final ProgressBar progress = new ProgressBar();
	private final LastLogged lastLogged = new LastLogged();
	private final JTextField search = new CapeLogWindow.SearchField();
	private final JComboBox<String> filter = new JComboBox<>(new String[]{FILTER_ALL, FILTER_DONE, FILTER_TODO});
	private final JComboBox<String> sort = new JComboBox<>(new String[]{SORT_TYPE, SORT_AZ, SORT_RECENT});
	private final JButton expandButton = new JButton("Expand all");

	private List<CapeBook.Row> rows = new ArrayList<>();
	private boolean loggedIn = false;
	private boolean refreshing = false;

	private CapeLogWindow logWindow;
	private SettingsWindow settingsWindow;
	private ImportDialog importDialog;

	CapeLogPanel(CapeLogPlugin plugin)
	{
		super(false);
		this.plugin = plugin;
		setLayout(new BorderLayout());
		setBackground(ColorScheme.DARK_GRAY_COLOR);

		JPanel numbers = new JPanel(new BorderLayout(0, 5));
		numbers.add(progress, BorderLayout.NORTH);
		numbers.add(lastLogged, BorderLayout.SOUTH);
		numbers.setBorder(BorderFactory.createEmptyBorder(0, 0, 5, 0));
		JPanel top = new JPanel(new BorderLayout());
		top.add(new Title(), BorderLayout.NORTH);
		top.add(numbers, BorderLayout.CENTER);

		// The wide button that opens the big window.
		JButton logButton = new JButton("Cape Log");
		logButton.setToolTipText("Open the big Cape Log window");
		logButton.putClientProperty(OsrsStyle.SMALL_LINE, "Click to view log");
		logButton.putClientProperty(OsrsStyle.TEXT_COLOR, OsrsStyle.TEXT);
		logButton.setPreferredSize(new Dimension(0, 50));
		logButton.setFont(FontManager.getRunescapeFont().deriveFont(32f));
		logButton.addActionListener(e -> showLogWindow());

		// The small buttons under it: an icon over a short name, three across.
		JButton settingsButton = new JButton("Settings");
		JButton moreButton = new JButton("More...");
		JPanel small = new JPanel(new GridLayout(1, 3, 4, 0));
		smallButton(small, expandButton, "expand", "Open or close every type in the list");
		smallButton(small, settingsButton, "gear", "Every Cape Log setting in one window");
		smallButton(small, moreButton, "more", "Add a cape, refresh the list, or save a backup");
		expandButton.addActionListener(e -> openAll(!allOpen));
		settingsButton.addActionListener(e -> showSettings());
		opensMenu(moreButton, this, false);

		JPanel buttons = new JPanel(new BorderLayout(0, 5));
		buttons.add(logButton, BorderLayout.NORTH);
		buttons.add(small, BorderLayout.CENTER);

		search.setToolTipText("Find a cape by name");
		search.getDocument().addDocumentListener(new DocumentListener()
		{
			@Override
			public void insertUpdate(DocumentEvent e)
			{
				fill();
			}

			@Override
			public void removeUpdate(DocumentEvent e)
			{
				fill();
			}

			@Override
			public void changedUpdate(DocumentEvent e)
			{
				fill();
			}
		});
		filter.setToolTipText("Show all, only done, or only to do");
		filter.addActionListener(e -> fill());
		sort.setToolTipText("By type, one list from A to Z, or the capes you logged last");
		sort.addActionListener(e ->
		{
			expandButton.setEnabled(SORT_TYPE.equals(sort.getSelectedItem()));
			fill();
		});

		JPanel choices = new JPanel(new GridLayout(1, 2, 6, 0));
		choices.add(filter);
		choices.add(sort);
		JPanel filters = new JPanel(new BorderLayout(0, 6));
		filters.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
		filters.add(search, BorderLayout.NORTH);
		filters.add(choices, BorderLayout.SOUTH);

		JPanel header = new JPanel(new BorderLayout(0, 5));
		header.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
		header.add(top, BorderLayout.NORTH);
		header.add(buttons, BorderLayout.CENTER);
		header.add(filters, BorderLayout.SOUTH);

		list.setCellRenderer(new EntryRenderer());
		list.setFixedCellHeight(26);
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setBackground(OsrsStyle.WELL);
		list.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				clicked(e, true);
			}

			@Override
			public void mouseReleased(MouseEvent e)
			{
				clicked(e, false);
			}
		});

		JScrollPane scroll = new JScrollPane(list,
			ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(OsrsStyle.sunken());
		scroll.setBackground(OsrsStyle.WELL);
		scroll.getViewport().setBackground(OsrsStyle.WELL);

		JPanel columns = new JPanel(new BorderLayout());
		columns.setBackground(OsrsStyle.DARK);
		columns.setBorder(BorderFactory.createEmptyBorder(5, 10, 5, 8));
		JLabel nameHeading = new JLabel("Name");
		nameHeading.setForeground(OsrsStyle.TEXT);
		nameHeading.setFont(FontManager.getRunescapeFont());
		columns.add(nameHeading, BorderLayout.WEST);

		scroll.setColumnHeaderView(columns);
		JPanel center = new JPanel(new BorderLayout());
		center.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
		center.add(scroll, BorderLayout.CENTER);

		// The stone look: see-through panels over a stone background, stone buttons, fields and menus.
		OsrsStyle.onStone(header);
		center.setOpaque(false);
		OsrsStyle.styleButtons(header, null, 6, 1);

		for (JComboBox<?> box : new JComboBox<?>[]{filter, sort})
		{
			OsrsStyle.styleCombo(box);
			box.setFont(FontManager.getRunescapeFont());
		}

		// On a short RuneLite window the whole panel scrolls, so the list always keeps room for at least 5 rows.
		list.setVisibleRowCount(5);
		Body body = new Body();
		body.add(header, BorderLayout.NORTH);
		body.add(center, BorderLayout.CENTER);
		JScrollPane whole = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
			ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		whole.setBorder(BorderFactory.createEmptyBorder());
		whole.setOpaque(false);
		whole.getViewport().setOpaque(false);
		// Redraw while scrolling, so the stone behind stays still.
		whole.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
		add(whole, BorderLayout.CENTER);
		fill();
	}

	private static void smallButton(JPanel into, JButton button, String icon, String tip)
	{
		button.setIcon(new ButtonIcon(icon));
		button.setVerticalTextPosition(SwingConstants.BOTTOM);
		button.setHorizontalTextPosition(SwingConstants.CENTER);
		button.setIconTextGap(4);
		button.setMargin(new Insets(7, 1, 7, 1));
		button.setFont(FontManager.getRunescapeFont());
		button.setPreferredSize(new Dimension(10, 50));
		button.setToolTipText(tip);
		// The names are in the plain text color, under the pixel-art icons.
		button.putClientProperty(OsrsStyle.TEXT_COLOR, OsrsStyle.TEXT);
		into.add(button);
	}

	@Override
	protected void paintComponent(Graphics g)
	{
		Graphics2D g2 = (Graphics2D) g.create();
		OsrsStyle.paintStone(g2, getWidth(), getHeight());
		g2.dispose();
	}

	// ---- The list ----

	void setData(List<CapeBook.Row> rows, boolean loggedIn)
	{
		this.rows = rows;
		this.loggedIn = loggedIn;
		fill();

		if (logWindow != null)
		{
			logWindow.setData(rows, loggedIn);
		}
	}

	private void fill()
	{
		if (!loggedIn)
		{
			progress.showWords("Log in to use your Cape Log");
			lastLogged.show(new ArrayList<>(), false);
			model.setItems(new ArrayList<>());
			return;
		}

		int done = 0;
		int total = 0;

		for (CapeBook.Row row : rows)
		{
			total += row.counts() ? 1 : 0;
			done += row.counts() && row.done ? 1 : 0;
		}

		progress.show(done, total);
		lastLogged.show(rows, true);

		String text = search.getText().trim().toLowerCase(Locale.ROOT);

		if (!text.equals(lastSearch))
		{
			searchClosed.clear();
			lastSearch = text;
		}

		List<CapeBook.Row> shown = new ArrayList<>();
		Object status = filter.getSelectedItem();

		for (CapeBook.Row row : rows)
		{
			if ((FILTER_ALL.equals(status) || row.done == FILTER_DONE.equals(status))
				&& row.name.toLowerCase(Locale.ROOT).contains(text))
			{
				shown.add(row);
			}
		}

		List<Entry> entries = new ArrayList<>();
		Object order = sort.getSelectedItem();

		if (SORT_TYPE.equals(order))
		{
			boolean everyOpen = true;

			for (String group : plugin.groups())
			{
				List<Entry> inGroup = new ArrayList<>();
				int groupDone = 0;

				for (CapeBook.Row row : shown)
				{
					if (row.group.equals(group))
					{
						inGroup.add(new Entry(row));
						groupDone += row.done ? 1 : 0;
					}
				}

				if (inGroup.isEmpty())
				{
					continue;
				}

				boolean isOpen = isOpen(group);
				everyOpen &= isOpen;
				entries.add(new Entry(group, groupDone, inGroup.size(), isOpen));

				if (isOpen)
				{
					entries.addAll(inGroup);
				}
			}

			allOpen = everyOpen && !entries.isEmpty();
			expandButton.setText(allOpen ? "Collapse all" : "Expand all");
		}
		else
		{
			if (SORT_RECENT.equals(order))
			{
				shown.removeIf(row -> row.when <= 0);
				shown.sort((a, b) -> a.when != b.when ? Long.compare(b.when, a.when) : a.name.compareToIgnoreCase(b.name));
			}
			else
			{
				shown.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
			}

			shown.forEach(row -> entries.add(new Entry(row)));
		}

		model.setItems(entries);
	}

	private boolean isOpen(String group)
	{
		return lastSearch.isEmpty() ? open.contains(group) : !searchClosed.contains(group);
	}

	private void setOpen(String group, boolean isOpen)
	{
		Set<String> kept = lastSearch.isEmpty() ? open : searchClosed;

		if (isOpen == lastSearch.isEmpty())
		{
			kept.add(group);
		}
		else
		{
			kept.remove(group);
		}
	}

	private void openAll(boolean isOpen)
	{
		plugin.groups().forEach(group -> setOpen(group, isOpen));
		fill();
	}

	private void clicked(MouseEvent e, boolean pressed)
	{
		int index = list.locationToIndex(e.getPoint());

		if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint()))
		{
			return;
		}

		Entry entry = model.getElementAt(index);

		if (entry.row != null)
		{
			if (e.isPopupTrigger())
			{
				showRowMenu(list, e.getX(), e.getY(), entry.row.key, this);
			}
		}
		else if (pressed && SwingUtilities.isLeftMouseButton(e))
		{
			setOpen(entry.group, !entry.open);
			fill();
		}
	}

	private CapeBook.Row rowOf(int key)
	{
		for (CapeBook.Row row : rows)
		{
			if (row.key == key)
			{
				return row;
			}
		}

		return null;
	}

	// ---- The right-click menu ----

	/** The right-click menu of a cape, in the side panel and in the big window. Pop-ups open over parent. */
	void showRowMenu(Component invoker, int x, int y, int key, Component parent)
	{
		CapeBook.Row row = rowOf(key);

		if (row == null)
		{
			return;
		}

		JPopupMenu menu = new JPopupMenu();
		item(menu, row.done ? "Mark as not done" : "Mark as done", null, () -> toggle(row, parent));
		item(menu, "Edit date...", null, () -> promptDate(row, parent)).setEnabled(row.done);
		item(menu, "Open wiki page", null, () -> LinkBrowser.browse(WIKI + (row.added ? "Special:Search?search=" : "")
			+ URLEncoder.encode(row.added ? row.name : row.page.replace(' ', '_'), StandardCharsets.UTF_8)));
		menu.add(new Line());
		item(menu, "Edit cape...", null, () -> promptEdit(row, parent));
		item(menu, "Remove from list", null, () -> promptRemove(row, parent));
		OsrsStyle.styleMenu(menu);
		menu.show(invoker, x, y);
	}

	private static JMenuItem item(JPopupMenu menu, String name, String tip, Runnable action)
	{
		JMenuItem item = new JMenuItem(name);
		item.setFont(FontManager.getRunescapeFont());
		item.setToolTipText(tip);
		item.addActionListener(e -> action.run());
		menu.add(item);
		return item;
	}

	private void toggle(CapeBook.Row row, Component parent)
	{
		if (!row.done)
		{
			plugin.mark(row.key);
		}
		else if (OsrsStyle.confirm(parent, "Mark as not done", "Mark " + row.name + " as not done? Its date is erased. "
			+ "It turns green again the next time it comes into your inventory.", "Mark as not done", "Cancel"))
		{
			plugin.unmark(row.key);
		}
	}

	private void promptDate(CapeBook.Row row, Component parent)
	{
		String typed = OsrsStyle.input(parent, "Edit date", "When did you get your " + row.name
			+ "? Type it like Dec 28, 2026 or 12/28/2026. Leave it empty for \"" + Dates.OWNED + "\".",
			row.when > 0 ? Dates.full(row.when) : "");

		if (typed == null)
		{
			return;
		}

		if (typed.trim().isEmpty() || typed.trim().equalsIgnoreCase(Dates.OWNED))
		{
			plugin.setDate(row.key, CapeBook.ALREADY_OWNED);
			return;
		}

		long when = Dates.read(typed);

		if (when < 0)
		{
			OsrsStyle.warn(parent, "Edit date", "That isn't a date this can use. Type it like Dec 28, 2026 or 12/28/2026, "
				+ "from 2013 up to today.");
			return;
		}

		// Unchanged: keeps the time of day, so Most recent stays in the right order.
		if (row.when <= 0 || !Dates.full(when).equals(Dates.full(row.when)))
		{
			plugin.setDate(row.key, when);
		}
	}

	private void promptEdit(CapeBook.Row row, Component parent)
	{
		CapeDialogs.Typed typed = CapeDialogs.form(parent, "Edit cape", null, "Save", plugin.groups(),
			new CapeDialogs.Typed(row.name, row.group, row.requirement));

		if (typed == null)
		{
			return;
		}

		if (plugin.nameTaken(typed.name, row.key))
		{
			OsrsStyle.warn(parent, "Edit cape", "There is already a cape called " + typed.name + " on your list.");
			return;
		}

		plugin.edit(row.key, typed.name, typed.group, typed.requirement);
	}

	private void promptRemove(CapeBook.Row row, Component parent)
	{
		if (OsrsStyle.confirm(parent, "Remove from list", "Remove " + row.name + " from the list? Its date is erased too, and "
			+ "Refresh list won't add it back. Use Add cape with the same name to bring it back.", "Remove", "Cancel"))
		{
			plugin.remove(row.key);
		}
	}

	// ---- The More... menu ----

	/** Makes a button open the More... menu under (or over) it. A second click closes the menu again. */
	void opensMenu(JButton button, Component parent, boolean above)
	{
		// The click that closes the menu reaches the button too. It must not open the menu again.
		long[] closedAt = {0};
		boolean[] closedByClick = {false};
		button.addMouseListener(new MouseAdapter()
		{
			@Override
			public void mousePressed(MouseEvent e)
			{
				closedByClick[0] = System.currentTimeMillis() - closedAt[0] < 100;
			}
		});
		button.addActionListener(e ->
		{
			if (closedByClick[0])
			{
				closedByClick[0] = false;
				return;
			}

			JPopupMenu menu = moreMenu(parent);
			menu.addPopupMenuListener(new PopupMenuListener()
			{
				@Override
				public void popupMenuWillBecomeVisible(PopupMenuEvent event)
				{
				}

				@Override
				public void popupMenuWillBecomeInvisible(PopupMenuEvent event)
				{
					closedAt[0] = System.currentTimeMillis();
				}

				@Override
				public void popupMenuCanceled(PopupMenuEvent event)
				{
				}
			});
			Dimension size = menu.getPreferredSize();
			int width = Math.max(size.width, 170);
			menu.setPopupSize(width, size.height);
			menu.show(button, button.getWidth() - width, above ? -size.height : button.getHeight());
		});
	}

	private JPopupMenu moreMenu(Component parent)
	{
		JPopupMenu menu = new JPopupMenu();
		List<JMenuItem> needLogin = new ArrayList<>();
		needLogin.add(item(menu, "Add cape...", "Add a cape that isn't on the list", () -> promptAdd(parent)));
		JMenuItem refresh = item(menu, refreshing ? "Refreshing..." : "Refresh list",
			"Look for new capes in the game that aren't on the list", () -> refreshList(parent));
		menu.add(new Line());
		needLogin.add(item(menu, "Save a backup...", "Save a copy of your log to a file", () -> saveBackup(parent)));
		needLogin.add(item(menu, "Load a backup...", "Add a saved copy to your log. Nothing is removed.",
			() -> loadBackup(parent)));
		item(menu, "Report a problem", "Opens Cape Log's page on GitHub in your web browser", () -> LinkBrowser.browse(ISSUES_PAGE));
		needLogin.forEach(item -> item.setEnabled(loggedIn));
		refresh.setEnabled(loggedIn && !refreshing);
		OsrsStyle.styleMenu(menu);
		return menu;
	}

	private void promptAdd(Component parent)
	{
		CapeDialogs.Typed typed = CapeDialogs.form(parent, "Add cape",
			"Type the name exactly as it is in the game, so the cape can turn green by itself.", "Add", plugin.groups(),
			new CapeDialogs.Typed("", CapeList.OTHER, ""));

		if (typed == null)
		{
			return;
		}

		if (plugin.nameTaken(typed.name, Integer.MIN_VALUE))
		{
			OsrsStyle.info(parent, "Add cape", typed.name + " is already on your list.");
			return;
		}

		plugin.add(typed.name, typed.group, typed.requirement, words -> OsrsStyle.info(parent, "Add cape", words));
	}

	private void refreshList(Component parent)
	{
		refreshing = true;
		plugin.refreshList(names ->
		{
			refreshing = false;
			OsrsStyle.info(parent, "Refresh list", names.isEmpty() ? "No new capes found. Your list has everything."
				: "Added to " + CapeList.OTHER + ": " + String.join(", ", names) + ".");
		});
	}

	private void saveBackup(Component parent)
	{
		List<Filepath> chosen = new Filepath.Chooser()
			.setIsSave()
			.setAcceptsFiles()
			.setDialogTitle("Save a backup")
			.addExtensionFilter("Cape Log backup (*.json)", "json")
			.setDefaultExtension("json")
			.setFileName("cape-log-backup.json")
			.showDialog(parent);

		if (chosen == null || chosen.isEmpty())
		{
			return;
		}

		Filepath file = chosen.get(0);

		if (file.exists() && !OsrsStyle.confirm(parent, "Save a backup", file.getFileName() + " already exists. Replace it?",
			"Replace", "Cancel"))
		{
			return;
		}

		try
		{
			plugin.saveBackup(file);
			OsrsStyle.info(parent, "Save a backup", "Your log was saved.");
		}
		catch (IOException ex)
		{
			OsrsStyle.error(parent, "Save a backup", "Couldn't write that file: " + ex.getMessage());
		}
	}

	private void loadBackup(Component parent)
	{
		List<Filepath> chosen = new Filepath.Chooser()
			.setIsOpen()
			.setAcceptsFiles()
			.setDialogTitle("Load a backup")
			.addExtensionFilter("Cape Log backup (*.json)", "json")
			.showDialog(parent);

		if (chosen == null || chosen.isEmpty() || !OsrsStyle.confirm(parent, "Load a backup",
			"Add everything in this backup to your log? Nothing in your log is removed.", "Load", "Cancel"))
		{
			return;
		}

		try
		{
			plugin.loadBackup(chosen.get(0));
			OsrsStyle.info(parent, "Load a backup", "The backup was added to your log.");
		}
		catch (IOException | JsonParseException ex)
		{
			OsrsStyle.error(parent, "Load a backup", "Couldn't read that file as a Cape Log backup.");
		}
	}

	// ---- The windows ----

	private void showLogWindow()
	{
		Window owner = SwingUtilities.getWindowAncestor(this);

		if (logWindow == null || !logWindow.isDisplayable())
		{
			logWindow = new CapeLogWindow(owner, this, plugin);
		}

		logWindow.setData(rows, loggedIn);

		if (!logWindow.isVisible())
		{
			logWindow.setLocationRelativeTo(owner);
		}

		logWindow.setVisible(true);
		logWindow.toFront();
	}

	/** Opens Import capes over the big window. */
	void showImport(Window owner)
	{
		if (!loggedIn)
		{
			OsrsStyle.info(owner, "Import capes", "Log in to the game first.");
			return;
		}

		if (importDialog == null || !importDialog.isDisplayable())
		{
			importDialog = new ImportDialog(owner, plugin);
		}

		importDialog.setVisible(true);
		importDialog.toFront();
	}

	private void showSettings()
	{
		Window owner = SwingUtilities.getWindowAncestor(this);

		if (settingsWindow == null || !settingsWindow.isDisplayable())
		{
			settingsWindow = new SettingsWindow(owner, plugin);
			settingsWindow.placeOnScreen(owner);
		}

		settingsWindow.reload();
		settingsWindow.setVisible(true);
		settingsWindow.toFront();
	}

	/** A setting changed, here or on RuneLite's own settings page. */
	void settingsChanged()
	{
		if (settingsWindow != null)
		{
			settingsWindow.reload();
		}

		if (logWindow != null)
		{
			logWindow.settingsChanged();
		}
	}

	/** A wiki picture has arrived. */
	void repaintLog()
	{
		if (logWindow != null)
		{
			logWindow.repaintGrid();
		}
	}

	void closeWindows()
	{
		for (Window window : new Window[]{importDialog, settingsWindow, logWindow})
		{
			if (window != null)
			{
				window.dispose();
			}
		}
	}

	// ---- Drawing ----

	/** The logo with the plugin's name beside it. */
	private static final class Title extends JComponent
	{
		private final BufferedImage logo = ImageUtil.loadImageResource(CapeLogPanel.class, "capelog_logo.png");

		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(10, 78);
		}

		@Override
		protected void paintComponent(Graphics graphics)
		{
			Graphics2D g = (Graphics2D) graphics.create();
			g.setFont(FontManager.getRunescapeFont().deriveFont(32f));
			int words = g.getFontMetrics().stringWidth("Cape Log");
			int left = (getWidth() - logo.getWidth() - 9 - words) / 2;
			g.drawImage(logo, left, 2, null);
			int y = 2 + logo.getHeight() / 2 + g.getFontMetrics().getAscent() / 2 - 2;
			g.setColor(Color.BLACK);
			g.drawString("Cape Log", left + logo.getWidth() + 11, y + 2);
			g.setColor(OsrsStyle.ORANGE);
			g.drawString("Cape Log", left + logo.getWidth() + 9, y);
			g.dispose();
		}
	}

	/** The top part and the list. Fills the panel when both fit, and scrolls when the panel is too short. */
	private static final class Body extends JPanel implements Scrollable
	{
		Body()
		{
			super(new BorderLayout());
			setOpaque(false);
		}

		@Override
		public Dimension getPreferredScrollableViewportSize()
		{
			return getPreferredSize();
		}

		@Override
		public int getScrollableUnitIncrement(Rectangle visible, int orientation, int direction)
		{
			return 16;
		}

		@Override
		public int getScrollableBlockIncrement(Rectangle visible, int orientation, int direction)
		{
			return Math.max(16, visible.height - 32);
		}

		@Override
		public boolean getScrollableTracksViewportWidth()
		{
			return true;
		}

		@Override
		public boolean getScrollableTracksViewportHeight()
		{
			return getParent() instanceof JViewport && getParent().getHeight() >= getPreferredSize().height;
		}
	}

	/** A thin line between menu entries. */
	private static final class Line extends JPopupMenu.Separator
	{
		@Override
		public Dimension getPreferredSize()
		{
			return new Dimension(1, 9);
		}

		@Override
		public void paint(Graphics g)
		{
			g.setColor(OsrsStyle.BUTTON);
			g.fillRect(0, 0, getWidth(), getHeight());
			g.setColor(OsrsStyle.DARK);
			g.drawLine(7, 4, getWidth() - 8, 4);
		}
	}

	/** One line of the list: a cape, or a type that opens and closes. */
	private static final class Entry
	{
		final CapeBook.Row row;
		final String group;
		final int done;
		final int total;
		final boolean open;

		Entry(CapeBook.Row row)
		{
			this.row = row;
			this.group = row.group;
			this.done = 0;
			this.total = 0;
			this.open = false;
		}

		Entry(String group, int done, int total, boolean open)
		{
			this.row = null;
			this.group = group;
			this.done = done;
			this.total = total;
			this.open = open;
		}
	}

	private static final class EntryListModel extends AbstractListModel<Entry>
	{
		private List<Entry> items = new ArrayList<>();

		void setItems(List<Entry> newItems)
		{
			int range = Math.max(items.size(), newItems.size());
			items = newItems;

			if (range > 0)
			{
				fireContentsChanged(this, 0, range - 1);
			}
		}

		@Override
		public int getSize()
		{
			return items.size();
		}

		@Override
		public Entry getElementAt(int index)
		{
			return items.get(index);
		}
	}

	/** One reused component paints every visible line. */
	private static final class EntryRenderer extends JPanel implements ListCellRenderer<Entry>
	{
		private final JLabel nameLabel = new JLabel();
		private final JLabel countLabel = new JLabel();
		private Entry entry;

		EntryRenderer()
		{
			super(new BorderLayout(6, 0));
			setOpaque(true);
			nameLabel.setFont(FontManager.getRunescapeFont());
			countLabel.setFont(FontManager.getRunescapeFont());
			countLabel.setForeground(OsrsStyle.TEXT);
			add(nameLabel, BorderLayout.CENTER);
			add(countLabel, BorderLayout.EAST);
		}

		// A type gets a thin bar along the bottom: red, filling with green as the type fills up.
		@Override
		public void paint(Graphics g)
		{
			super.paint(g);

			if (entry == null || entry.row != null)
			{
				return;
			}

			g.setColor(OsrsStyle.LIGHT);
			g.drawLine(0, 0, getWidth() - 1, 0);
			g.setColor(BAR_TODO);
			g.fillRect(0, getHeight() - 3, getWidth(), 3);
			g.setColor(BAR_DONE);
			g.fillRect(0, getHeight() - 3, entry.total == 0 ? 0 : getWidth() * entry.done / entry.total, 3);
		}

		@Override
		public Component getListCellRendererComponent(JList<? extends Entry> list, Entry entry, int index, boolean selected,
			boolean focus)
		{
			this.entry = entry;

			if (entry.row == null)
			{
				setBackground(OsrsStyle.BUTTON);
				setBorder(BorderFactory.createEmptyBorder(1, 8, 4, 8));
				nameLabel.setIcon(new ArrowIcon(entry.open));
				nameLabel.setText(CapeList.BONUS.equals(entry.group) ? "Bonus (extra)" : entry.group);
				nameLabel.setForeground(OsrsStyle.ORANGE);
				countLabel.setText(entry.done + " / " + entry.total);
				return this;
			}

			CapeBook.Row row = entry.row;
			setBackground(OsrsStyle.WELL);
			setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 8));
			nameLabel.setIcon(new CheckIcon(row.done));
			nameLabel.setText(row.name);
			nameLabel.setForeground(row.done ? DONE_COLOR : TODO_COLOR);
			countLabel.setText("");
			setToolTipText(row.requirement.isEmpty() ? row.name : row.name + ": " + row.requirement);
			return this;
		}
	}

	/** A small check mark, or the same room left empty so the names line up. */
	private static final class CheckIcon implements Icon
	{
		private final boolean visible;

		CheckIcon(boolean visible)
		{
			this.visible = visible;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			if (visible)
			{
				Graphics2D g2 = (Graphics2D) g.create();
				g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(DONE_COLOR);
				g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
				g2.drawLine(x + 1, y + 6, x + 4, y + 9);
				g2.drawLine(x + 4, y + 9, x + 10, y + 2);
				g2.dispose();
			}
		}

		@Override
		public int getIconWidth()
		{
			return 16;
		}

		@Override
		public int getIconHeight()
		{
			return 12;
		}
	}

	/** A small triangle: points down when open, right when closed. */
	private static final class ArrowIcon implements Icon
	{
		private static final Color GREY = new Color(190, 190, 190);
		private final boolean open;

		ArrowIcon(boolean open)
		{
			this.open = open;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			g.setColor(GREY);
			g.fillPolygon(open ? new int[]{x, x + 11, x + 5} : new int[]{x + 2, x + 2, x + 9},
				open ? new int[]{y + 1, y + 1, y + 9} : new int[]{y - 1, y + 10, y + 4}, 3);
		}

		@Override
		public int getIconWidth()
		{
			return 13;
		}

		@Override
		public int getIconHeight()
		{
			return 10;
		}
	}

	/** The small buttons' pixel-art icons; faded grey when the button is off. */
	private static final class ButtonIcon implements Icon
	{
		private static final int SIZE = 24;
		private final BufferedImage image;
		private final BufferedImage offImage;

		ButtonIcon(String kind)
		{
			image = ImageUtil.loadImageResource(CapeLogPanel.class, "capelog_btn_" + kind + ".png");
			offImage = ImageUtil.alphaOffset(ImageUtil.grayscaleImage(image), 0.5f);
		}

		@Override
		public int getIconWidth()
		{
			return SIZE;
		}

		@Override
		public int getIconHeight()
		{
			return SIZE;
		}

		@Override
		public void paintIcon(Component c, Graphics g, int x, int y)
		{
			g.drawImage(c.isEnabled() ? image : offImage, x, y, null);
		}
	}
}
