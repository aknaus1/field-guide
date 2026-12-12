package com.fieldguide;

import com.fieldguide.GuideData.Drop;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Recipe;
import com.fieldguide.GuideData.Ref;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.border.CompoundBorder;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import net.runelite.client.ui.FontManager;

/** Session-local shopping quantities and expandable calculators. All player input stays in the panel. */
final class Planning
{
	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;
	final Map<Integer, Long> shopping = new LinkedHashMap<>();
	private Map<Integer, Long> previous;
	Runnable viewList;
	boolean browsingSkills;

	Planning(GuideData data, Pages.Context context, Consumer<Ref> open)
	{
		this.data = data;
		this.context = context;
		this.open = open;
	}

	JComponent addItem(int index)
	{
		return addButton("Add to shopping list", Map.of(index, 1L));
	}

	/** A single undo for a list edit, including checking off several items at a stop. */
	void edit(Consumer<Map<Integer, Long>> change)
	{
		previous = new LinkedHashMap<>(shopping);
		change.accept(shopping);
	}

	boolean canUndo()
	{
		return previous != null;
	}

	void undo()
	{
		if (canUndo())
		{
			shopping.clear();
			shopping.putAll(previous);
			previous = null;
		}
	}

	void checkOff(Map<Integer, Long> amounts)
	{
		edit(list -> amounts.forEach((id, n) -> list.computeIfPresent(id, (k, wanted) -> n >= wanted ? null : wanted - n)));
	}

	/** Keep a quote tied to the exact quantities displayed while client-thread prices are on their way. */
	JComponent basketCost()
	{
		Map<Integer, Long> basket = new LinkedHashMap<>(shopping);
		int[] ids = basket.keySet().stream().map(i -> data.items[i]).filter(Margin::priceable)
			.mapToInt(Item::iconId).distinct().toArray();
		JLabel cost = Ui.label("Checking GE prices…", Ui.DIM, true);
		context.gePrices(ids, prices ->
		{
			BigInteger total = BigInteger.ZERO;
			List<String> missing = new ArrayList<>();
			for (Map.Entry<Integer, Long> entry : basket.entrySet())
			{
				Item item = data.items[entry.getKey()];
				long price = Margin.price(data, entry.getKey(), i -> prices.getOrDefault(data.items[i].iconId(), 0L));
				if (price <= 0)
				{
					missing.add(item.label());
				}
				else
				{
					total = total.add(BigInteger.valueOf(price).multiply(BigInteger.valueOf(entry.getValue())));
				}
			}
			String amount = String.format(Locale.ROOT, "%,d gp", total);
			String text = missing.isEmpty() ? "GE estimate " + amount : missing.size() == basket.size()
				? "No GE prices available" : "GE subtotal " + amount + " · " + missing.size() + " unpriced";
			cost.setText(Ui.wrappedText(text, Ui.INNER - 22));
			cost.setToolTipText(missing.isEmpty() ? "Cost to buy at guide prices, before any shop purchases"
				: Ui.tip("Missing prices for " + String.join(", ", missing)));
		});
		return cost;
	}

	private JComponent addButton(String title, Map<Integer, Long> quantities)
	{
		JPanel box = new JPanel(new BorderLayout(0, 2));
		box.setOpaque(false);
		JLabel status = Ui.label("", Ui.DIM, true);
		JPanel feedback = Ui.line(status, Ui.link("View list", Ui.ACCENT, true, () ->
		{
			if (viewList != null)
			{
				viewList.run();
			}
		}));
		feedback.setVisible(false);
		box.add(new Ui.Flat(title, null, "View the shopping list in Home → Planning tools", () ->
		{
			boolean fits = quantities.entrySet().stream().allMatch(e ->
				e.getValue() <= Integer.MAX_VALUE - shopping.getOrDefault(e.getKey(), 0L));
			if (fits)
			{
				edit(list ->
				{
					// Keep the items just added together on the first page.
					Map<Integer, Long> old = new LinkedHashMap<>(list);
					list.clear();
					list.putAll(quantities);
					old.forEach((item, n) -> list.merge(item, n, Long::sum));
				});
				browsingSkills = false;
				String added = quantities.size() == 1 ? Ui.num(shopping.get(quantities.keySet().iterator().next()))
					+ " on list" : "Added " + quantities.size() + " items";
				status.setText(added);
			}
			else
			{
				status.setText("List limit exceeded");
			}
			feedback.setVisible(true);
			box.revalidate();
		}), BorderLayout.NORTH);
		box.add(feedback, BorderLayout.CENTER);
		return box;
	}

	/** A small numeric input, independent of any enclosing row's click action. */
	static JTextField input(String initial, String tip)
	{
		JTextField field = Ui.ownClick(new JTextField(initial));
		field.setFont(FontManager.getRunescapeSmallFont());
		field.setPreferredSize(new Dimension(58, 23));
		field.setToolTipText(tip);
		field.setBackground(Ui.CARD);
		field.setForeground(Color.WHITE);
		field.setCaretColor(Color.WHITE);
		return field;
	}

	static int positive(String text)
	{
		try
		{
			String number = text.trim();
			if (number.contains(",") && !number.matches("[0-9]{1,3}(,[0-9]{3})+"))
			{
				return 0;
			}
			int value = Integer.parseInt(number.replace(",", ""));
			return Math.max(0, value);
		}
		catch (NumberFormatException e)
		{
			return 0;
		}
	}

	static JComponent expand(String title, Section.Input state, Supplier<JComponent> build)
	{
		JPanel box = new JPanel(new BorderLayout(0, 3));
		box.setOpaque(false);
		JPanel content = Ui.list(3);
		content.setVisible(state.expanded);
		if (state.expanded)
		{
			content.add(build.get());
		}
		JLabel link = Ui.link(title, Ui.ACCENT, true, () ->
		{
			if (content.getComponentCount() == 0)
			{
				content.add(build.get());
			}
			state.expanded = !content.isVisible();
			content.setVisible(state.expanded);
			Section.resizeRows(box);
			((JLabel) box.getComponent(0)).setIcon(content.isVisible() ? Ui.OPEN : Ui.CLOSED);
			box.revalidate();
			box.repaint();
		});
		link.setIcon(state.expanded ? Ui.OPEN : Ui.CLOSED);
		box.add(link, BorderLayout.NORTH);
		box.add(content, BorderLayout.CENTER);
		return box;
	}

	/** Roll probabilities are per row. No other rows or past attempts affect the next roll. */
	static JComponent odds(Drop drop, boolean killed, int width, Section.Input state)
	{
		return expand("Calculate", state, () ->
		{
			JPanel body = Ui.list(3);
			String units = killed ? "kills" : "tries";
			JComboBox<String> mode = Ui.ownClick(Ui.combo("Chance of at least one drop at this row's rate",
				killed ? "Kills" : "Tries", "Target %"));
			mode.setSelectedIndex(state.choice);
			JTextField field = input(state.text == null ? "100" : state.text, "Whole attempts or a percentage between 0 and 100");
			JLabel answer = Ui.label("", Ui.TEXT, true);
			Runnable show = () ->
			{
				state.choice = mode.getSelectedIndex();
				state.text = field.getText();
				String prefix = DropOdds.rough(drop) ? "~" : "";
				String text;
				if (mode.getSelectedIndex() == 0)
				{
					int n = positive(field.getText());
					double percent = 100 * DropOdds.chance(drop.rarity, drop.rolls, n);
					String chance = percent < 0.005 ? "<0.01%" : percent >= 99.995 ? ">99.99%"
						: String.format(Locale.ROOT, "%.2f%%", percent);
					text = n == 0 ? "Enter whole " + units : prefix + chance + " for at least one";
				}
				else
				{
					double target;
					try
					{
						target = Double.parseDouble(field.getText().trim());
					}
					catch (NumberFormatException e)
					{
						target = 0;
					}
					text = target > 0 && target < 100
						? prefix + Ui.qty(DropOdds.kills(drop.rarity, drop.rolls, target / 100)) + " " + units
						: "Enter 0 < % < 100";
				}
				answer.setText(Ui.wrappedText(text, width));
			};
			mode.addActionListener(e -> field.setText(mode.getSelectedIndex() == 0 ? "100" : "90"));
			field.getDocument().addDocumentListener(Ui.onChange(show));
			body.add(mode);
			body.add(field);
			body.add(answer);
			show.run();
			return body;
		});
	}

	JComponent batch(Recipe recipe, int width, Section.Input state)
	{
		return expand("Plan batch", state, () ->
		{
			JPanel body = Ui.list(3);
			List<String> goals = new ArrayList<>();
			List<Double> yields = new ArrayList<>();
			goals.add("Output quantity");
			yields.add(recipe.output[1]);
			if (recipe.skillRows != null)
			{
				for (Object[] skill : recipe.skillRows)
				{
					double xp = ((Number) skill[2]).doubleValue();
					if (xp > 0)
					{
						goals.add(Access.title((String) skill[0]) + " XP to gain");
						yields.add(xp);
					}
				}
			}
			JComboBox<String> goal = Ui.ownClick(Ui.combo("Plan by items or by XP gained in one skill",
				goals.toArray(new String[0])));
			goal.setSelectedIndex(state.choice);
			JTextField field = input(state.text == null ? "1" : state.text, "Whole items or XP to gain");
			JPanel result = Ui.list(2);
			Runnable calculate = () ->
			{
				state.choice = goal.getSelectedIndex();
				result.removeAll();
				int wanted = positive(field.getText());
				int makes = makes(yields.get(goal.getSelectedIndex()), wanted);
				if (makes == 0)
				{
					result.add(Ui.wrapped("Enter a positive whole number within range.", Ui.ACCENT, width));
				}
				else
				{
					result.add(totals(recipe, makes, goal.getSelectedIndex() == 0 ? wanted : 0, width, true));
				}
				result.revalidate();
				result.repaint();
				Section.resizeRows(result);
			};
			field.addActionListener(e -> calculate.run());
			goal.addActionListener(e -> calculate.run());
			field.getDocument().addDocumentListener(Ui.onChange(() ->
			{
				// Never offer to add a previous target's ingredients while editing the new quantity.
				state.text = field.getText();
				result.removeAll();
				result.revalidate();
				result.repaint();
				Section.resizeRows(result);
			}));
			body.add(goals.size() > 1 ? goal : Ui.label("Output quantity", Ui.DIM, true));
			body.add(Ui.line(field, new Ui.Flat("Calculate", null, "Round up to whole makes", calculate)));
			body.add(result);
			calculate.run();
			return body;
		});
	}

	static int makes(Recipe recipe, int wanted)
	{
		return makes(recipe.output[1], wanted);
	}

	/** Avoid rounding a decimal XP or output target just over an exact number of makes. */
	static int makes(double perMake, int wanted)
	{
		if (wanted <= 0 || perMake <= 0)
		{
			return 0;
		}
		BigDecimal count = BigDecimal.valueOf(wanted).divide(BigDecimal.valueOf(perMake), 0, RoundingMode.CEILING);
		return count.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0 ? 0 : count.intValue();
	}

	static Map<Integer, Long> materials(Recipe recipe, int makes)
	{
		Map<Integer, Double> totals = new LinkedHashMap<>();
		for (double[] part : recipe.materials)
		{
			totals.merge((int) part[0], part[1] * makes, Double::sum);
		}
		Map<Integer, Long> result = new LinkedHashMap<>();
		totals.forEach((item, count) -> result.put(item, (long) Math.ceil(count - 1e-8)));
		return result;
	}

	private JComponent totals(Recipe recipe, int makes, int wanted, int width, boolean expand)
	{
		JPanel box = Ui.list(2);
		double output = makes * recipe.output[1];
		boolean estimate = recipe.output[1] != Math.rint(recipe.output[1])
			|| Arrays.stream(recipe.materials).anyMatch(m -> m[1] != Math.rint(m[1]));
		box.add(Ui.wrapped(Ui.num(makes) + (makes == 1 ? " make → " : " makes → ") + Ui.qty(output)
			+ (wanted > 0 && output > wanted ? " (" + Ui.qty(output - wanted) + " extra)" : ""), Ui.TEXT, width));
		if (estimate)
		{
			box.add(Ui.wrapped("Estimated yields. Shopping quantities rounded up.", Ui.DIM, width));
		}
		if (recipe.facility != null)
		{
			box.add(Ui.wrapped(Ui.esc(recipe.facility), Ui.DIM, width));
		}
		if (recipe.skillRows != null)
		{
			for (Object[] skill : recipe.skillRows)
			{
				double xp = ((Number) skill[2]).doubleValue();
				box.add(Ui.wrapped(Ui.esc(Access.title((String) skill[0])) + " "
					+ (((Number) skill[1]).intValue() < 0 ? "?" : ((Number) skill[1]).intValue())
					+ " · " + (xp < 0 ? "?" : Ui.qty(xp * makes)) + " xp", Ui.TEXT, width));
			}
		}
		Map<Integer, Long> parts = materials(recipe, makes);
		parts.forEach((item, count) ->
		{
			box.add(itemLink(item, Ui.num(count) + " × ", width));
			if (expand && data.itemMadeBy[item].length > 0 && count <= Integer.MAX_VALUE)
			{
				box.add(expand("How to make", new Section.Input(), () -> methods(item, count.intValue(), width)));
			}
		});
		if (recipe.tools != null)
		{
			for (int tool : recipe.tools)
			{
				box.add(itemLink(tool, "Tool · ", width));
			}
		}
		if (context.recipeProfit())
		{
			JPanel prices = Ui.list(2);
			prices.add(Ui.label("Checking GE…", Ui.DIM, true));
			box.add(prices);
			int[] ids = IntStream.concat(parts.keySet().stream().mapToInt(i -> i), IntStream.of(recipe.outputItem()))
				.mapToObj(i -> data.items[i]).filter(Margin::priceable).mapToInt(Item::iconId).distinct().toArray();
			context.gePrices(ids, values ->
			{
				Margin margin = Margin.of(data, recipe, i -> values.getOrDefault(data.items[i].iconId(), 0L),
					context.profit(), makes);
				prices.removeAll();
				if (margin.value >= 0 && margin.cost >= 0)
				{
					prices.add(Ui.wrapped("GE proceeds " + Ui.num(margin.value) + " gp", Ui.DIM, width));
				}
				margin.facts().forEach((fact, color) ->
					prices.add(Ui.wrapped(Ui.esc(fact), color == null ? Ui.DIM : color, width)));
				prices.revalidate();
				prices.repaint();
			});
		}
		if (!parts.isEmpty())
		{
			box.add(addButton("Add materials to list", parts));
		}
		return box;
	}

	private JComponent methods(int item, int count, int width)
	{
		int[] rows = data.itemMadeBy[item];
		JPanel panel = Ui.list(3);
		panel.setBorder(new CompoundBorder(new MatteBorder(0, 2, 0, 0, Ui.CARD_OUTLINE),
			new EmptyBorder(1, 5, 3, 0)));
		String[] choices = IntStream.range(0, rows.length).mapToObj(i ->
		{
			Recipe recipe = data.recipes[rows[i]];
			return (i + 1) + ". " + (recipe.facility != null ? recipe.facility : recipe.materials.length > 0
				? data.items[(int) recipe.materials[0][0]].name : "Recipe");
		}).toArray(String[]::new);
		JComboBox<String> pick = Ui.ownClick(Ui.combo("Compare ways to make this ingredient", choices));
		JPanel result = Ui.list(2);
		Runnable refill = () ->
		{
			Recipe recipe = data.recipes[rows[pick.getSelectedIndex()]];
			result.removeAll();
			int makes = makes(recipe, count);
			result.add(makes == 0 ? Ui.label("Quantity too large", Ui.ACCENT, true)
				: totals(recipe, makes, count, width - 8, false));
			result.revalidate();
			result.repaint();
		};
		pick.addActionListener(e -> refill.run());
		if (rows.length > 1)
		{
			panel.add(pick);
		}
		panel.add(result);
		refill.run();
		return panel;
	}

	JLabel itemLink(int index, String prefix, int width)
	{
		return Ui.wrapName(Ui.link(prefix + data.items[index].label(), Ui.TEXT, true,
			() -> open.accept(new Ref(false, index))), width);
	}
}
