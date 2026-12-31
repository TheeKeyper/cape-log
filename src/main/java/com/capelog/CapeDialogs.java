package com.capelog;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import net.runelite.client.ui.FontManager;

/** The pop-up for adding or editing a cape. */
final class CapeDialogs
{
	/** What was typed about a cape. */
	static final class Typed
	{
		final String name;
		final String group;
		final String requirement;

		Typed(String name, String group, String requirement)
		{
			this.name = name;
			this.group = group;
			this.requirement = requirement;
		}
	}

	private CapeDialogs()
	{
	}

	/** Asks for a cape's name, type and requirement. Null if it was cancelled or left without a name. */
	static Typed form(Component parent, String title, String words, String yes, List<String> groups, Typed start)
	{
		JTextField name = field(start.name);
		JTextField requirement = field(start.requirement);
		JComboBox<String> group = new JComboBox<>(groups.toArray(new String[0]));
		OsrsStyle.styleCombo(group);
		group.setFont(FontManager.getRunescapeFont());
		group.setSelectedItem(start.group);

		JPanel labels = new JPanel(new GridLayout(0, 1, 0, 8));
		labels.add(label("Name"));
		labels.add(label("Type"));
		labels.add(label("Requirement"));
		JPanel fields = new JPanel(new GridLayout(0, 1, 0, 8));
		fields.add(name);
		fields.add(group);
		fields.add(requirement);

		JPanel body = new JPanel(new BorderLayout(12, 10));

		if (words != null)
		{
			body.add(label("<html><body style='width: 300px'>" + words + "</body></html>"), BorderLayout.NORTH);
		}

		body.add(labels, BorderLayout.WEST);
		body.add(fields, BorderLayout.CENTER);

		if (!OsrsStyle.confirm(parent, title, body, yes, "Cancel") || name.getText().trim().isEmpty())
		{
			return null;
		}

		return new Typed(name.getText().trim(), (String) group.getSelectedItem(), requirement.getText().trim());
	}

	private static JTextField field(String text)
	{
		JTextField field = new JTextField(text, 26);
		OsrsStyle.styleField(field);
		field.setFont(FontManager.getRunescapeFont());
		return field;
	}

	private static JLabel label(String text)
	{
		JLabel label = new JLabel(text);
		label.setForeground(OsrsStyle.WHITE);
		label.setFont(FontManager.getRunescapeFont());
		return label;
	}
}
