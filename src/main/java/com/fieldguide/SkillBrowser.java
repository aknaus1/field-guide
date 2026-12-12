package com.fieldguide;

import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Recipe;
import com.fieldguide.GuideData.Ref;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Browse training methods by one skill. Keep the controls and results page when following an item or NPC link. */
final class SkillBrowser
{
	private static final int WIDTH = Ui.INNER - 25;
	private static final String UP_TO = "Up to level";
	private static final String NEXT = "Next 5 levels";
	private static final String ALL = "All levels";

	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;
	private final BiFunction<Recipe, Integer, JComponent> prices;
	private final Section.View view = new Section.View();
	private final Map<String, List<Method>> skills = new TreeMap<>();
	private String skill = "Cooking";
	private String custom = "";
	private String range;

	SkillBrowser(GuideData data, Pages.Context context, Consumer<Ref> open,
		BiFunction<Recipe, Integer, JComponent> prices)
	{
		this.data = data;
		this.context = context;
		this.open = open;
		this.prices = prices;
	}

	JComponent panel()
	{
		if (skills.isEmpty())
		{
			// Wait until the browser is opened before indexing the Wiki's methods.
			for (Recipe recipe : data.recipes)
			{
				index(recipe, null, recipe.skillRows);
			}
			for (Gather gather : data.gather)
			{
				index(null, gather, gather.skillRows);
			}
			range = context.access().level(skill) == null ? ALL : UP_TO;
		}
		JPanel panel = Ui.list(3);
		JComboBox<String> pick = Ui.combo("Skill", skills.keySet().toArray(new String[0]));
		pick.setSelectedItem(skill);
		JComboBox<String> levels = Ui.combo("Filters only this skill. Other requirements can still apply.",
			UP_TO, NEXT, ALL);
		levels.setSelectedItem(range);
		JTextField level = Planning.input(custom, "Enter a level from 1 to 99 or leave blank to use your real level");
		level.putClientProperty("JTextField.placeholderText", "Custom");
		JLabel account = Ui.label("", Ui.DIM, true);
		panel.add(pick);
		panel.add(Ui.line(account, level));
		panel.add(levels);
		Section<Method> methods = new Section<>("Methods", null, context.rowsPerPage(), this::methods,
			this::row, "No methods").filter(m -> m.name + " " + m.detail + " " + m.requirements,
				true, "Filter methods or tools").keep(view);
		Runnable update = () ->
		{
			Integer real = context.access().level(skill);
			account.setText(real == null ? "Level unknown" : "Your level " + real);
			methods.empty(!ALL.equals(range) && level() == null
				? "Enter a level from 1 to 99" : "No methods in this range");
		};
		pick.addActionListener(e ->
		{
			skill = (String) pick.getSelectedItem();
			level.setText("");
			update.run();
			methods.firstPage();
		});
		levels.addActionListener(e ->
		{
			range = (String) levels.getSelectedItem();
			update.run();
			methods.firstPage();
		});
		level.getDocument().addDocumentListener(Ui.onChange(() ->
		{
			custom = level.getText();
			if (!custom.trim().isEmpty() && ALL.equals(range))
			{
				// A first custom level should narrow the results, including when logged out.
				levels.setSelectedItem(UP_TO);
			}
			else
			{
				update.run();
				methods.firstPage();
			}
		}));
		update.run();
		panel.add(methods.refill());
		return panel;
	}

	private Integer level()
	{
		if (custom.trim().isEmpty())
		{
			return context.access().level(skill);
		}
		int n = Planning.positive(custom);
		return n > 0 && n <= 99 ? n : null;
	}

	private List<Method> methods()
	{
		Integer level = level();
		Comparator<Method> byLevel = Comparator.comparingInt(m -> m.level < 0 ? Integer.MAX_VALUE : m.level);
		return skills.get(skill).stream()
			.filter(m -> ALL.equals(range) || level != null && m.level >= 0
				&& (UP_TO.equals(range) ? m.level <= level : m.level > level && m.level <= level + 5))
			.sorted(UP_TO.equals(range) ? byLevel.reversed() : byLevel).collect(Collectors.toList());
	}

	/** Index multi-skill methods once for each skill, with that skill's level and XP. */
	private void index(Recipe recipe, Gather gather, Object[][] rows)
	{
		if (rows == null)
		{
			return;
		}
		for (Object[] row : rows)
		{
			String name = Access.title((String) row[0]);
			skills.computeIfAbsent(name, k -> new ArrayList<>()).add(new Method(recipe, gather, rows, row));
		}
	}

	private JComponent row(Method method)
	{
		JPanel content = Ui.list(2);
		JLabel name = Ui.star(Ui.label(method.name, Color.WHITE, false), Pages.starred(context, method.members));
		content.add(Ui.wrapName(name, WIDTH));
		content.add(Ui.wrapName(Ui.label("Level " + (method.level < 0 ? "?" : method.level)
			+ " · " + method.xp, Ui.TEXT, true), WIDTH));
		if (!method.detail.isEmpty())
		{
			content.add(Ui.wrapped(Ui.esc(method.detail), Ui.DIM, WIDTH));
		}
		// A custom level simulates the selected skill alone. Recheck the others when the account changes.
		for (Object[] other : method.otherSkills)
		{
			String nameOfSkill = Access.title((String) other[0]);
			Integer have = context.access().level(nameOfSkill);
			int needed = ((Number) other[1]).intValue();
			boolean missing = have != null && needed > have;
			String requirement = requirement(other) + (missing ? " · You have " + have : "");
			if (missing && ((Number) other[3]).intValue() == 1)
			{
				requirement += " (boostable)";
			}
			content.add(Ui.wrapped(Ui.esc("Requires " + requirement), missing ? Ui.ACCENT : Ui.DIM, WIDTH));
		}
		if (method.recipe != null && context.recipeProfit())
		{
			content.add(prices.apply(method.recipe, WIDTH));
		}
		Ui.Row row = Ui.row(null, content, null)
			.fade(method.members == 1 && context.dimMembers() && Boolean.FALSE.equals(context.members()));
		return method.target == null ? row : row.click(() -> open.accept(method.target));
	}

	private static String requirement(Object[] row)
	{
		int required = ((Number) row[1]).intValue();
		return Access.title((String) row[0]) + " " + (required < 0 ? "?" : required);
	}

	private final class Method
	{
		final Recipe recipe;
		final Ref target;
		final String name;
		final int members;
		final int level;
		final String xp;
		final String detail;
		final List<Object[]> otherSkills;
		final String requirements;

		Method(Recipe recipe, Gather gather, Object[][] rows, Object[] row)
		{
			this.recipe = recipe;
			level = ((Number) row[1]).intValue();
			double amount = ((Number) row[2]).doubleValue();
			String text = amount >= 0 ? Ui.qty(amount)
				: gather != null && row == rows[0] && gather.xpText != null ? gather.xpText : "?";
			xp = text.endsWith("xp") ? text : text + " xp";
			List<String> facts = new ArrayList<>();
			if (recipe != null)
			{
				target = new Ref(false, recipe.outputItem());
				name = (recipe.output[1] == 1 ? "" : Ui.qty(recipe.output[1]) + " × ") + data.items[target.index].label();
				members = recipe.members;
				if (recipe.materials.length > 0)
				{
					facts.add(Arrays.stream(recipe.materials).map(m -> (m[1] == 1 ? "" : Ui.qty(m[1]) + " × ")
						+ data.items[(int) m[0]].label()).collect(Collectors.joining(", ")));
				}
				if (recipe.facility != null)
				{
					facts.add(recipe.facility);
				}
				if (recipe.tools != null && recipe.tools.length > 0)
				{
					facts.add((recipe.tools.length == 1 ? "Tool · " : "Tools · ") + Arrays.stream(recipe.tools)
						.mapToObj(i -> data.items[i].label()).collect(Collectors.joining(", ")));
				}
			}
			else
			{
				members = gather.members;
				boolean products = gather.products != null && gather.products.length > 0;
				target = gather.source != null ? new Ref(true, gather.source)
					: products ? new Ref(false, gather.products[0]) : null;
				String source = gather.source == null ? gather.sourceName : data.npcs[gather.source].label();
				name = source != null ? source : products ? data.items[gather.products[0]].label() : "Gathering";
				if (products && source != null)
				{
					facts.add(Arrays.stream(gather.products).mapToObj(i -> data.items[i].label())
						.collect(Collectors.joining(", ")));
				}
				if (gather.tool != null)
				{
					facts.add(gather.tool);
				}
				if (gather.version != null && !gather.version.equals(gather.tool))
				{
					facts.add(gather.version);
				}
			}
			detail = String.join(" · ", facts);
			otherSkills = rows.length == 1 ? List.of() : Arrays.stream(rows).filter(other -> other != row)
				.collect(Collectors.toList());
			requirements = otherSkills.stream().map(SkillBrowser::requirement).collect(Collectors.joining(" "));
		}
	}
}
