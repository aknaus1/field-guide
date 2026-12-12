package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Related forms from exactly the same Wiki page. Only explicit dose labels support a per-dose price. */
final class ItemVersions
{
	private static final Pattern DOSES = Pattern.compile("([1-9][0-9]?) dose");
	private static final int WIDTH = Ui.INNER - 16;
	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;
	private final Map<String, List<Integer>> pages = new HashMap<>();

	ItemVersions(GuideData data, Pages.Context context, Consumer<Ref> open)
	{
		this.data = data;
		this.context = context;
		this.open = open;
		for (int i = 0; i < data.items.length; i++)
		{
			Item item = data.items[i];
			if (item.page != null && item.version != null && item.iconId() > 0)
			{
				pages.computeIfAbsent(item.page, key -> new ArrayList<>()).add(i);
			}
		}
	}

	static int doses(Item item)
	{
		Matcher match = DOSES.matcher(Ui.text(item.version));
		return match.matches() ? Integer.parseInt(match.group(1)) : 0;
	}

	/** Numeric labels (charges, doses, degradation) sort naturally, without assuming they mean the same thing. */
	private int order(int index)
	{
		String version = data.items[index].version;
		int n = doses(data.items[index]);
		if (n > 0)
		{
			return n;
		}
		String number = version.replace("(", "").replace(")", "");
		return number.matches("[0-9]{1,9}") ? Integer.parseInt(number) : Integer.MAX_VALUE;
	}

	List<Integer> others(int index)
	{
		Item item = data.items[index];
		List<Integer> versions = pages.get(item.page);
		if (versions == null || versions.size() < 2 || !versions.contains(index))
		{
			return List.of();
		}
		List<Integer> others = new ArrayList<>(versions);
		others.remove(Integer.valueOf(index));
		others.sort(Comparator.comparingInt(this::order).thenComparing(i -> data.items[i].label()));
		return others;
	}

	Section<Integer> panel(int index, Section.Group group)
	{
		List<Integer> others = others(index);
		Map<Integer, Long> prices = new HashMap<>();
		Section<Integer> list = new Section<Integer>("Other versions", group, context.rowsPerPage(), () -> others,
			i -> row(i, prices), "").folded().filter(i -> data.items[i].label(), false, "Filter versions");
		if (others.isEmpty())
		{
			return list.refill();
		}
		Item current = data.items[index];
		JPanel summary = Ui.list(1);
		summary.add(Ui.wrapName(Ui.label("Current · " + name(current), Color.WHITE, true), WIDTH));
		JLabel cost = Ui.label(price(current, prices), Ui.DIM, true);
		summary.add(cost);
		return list.extra(summary).onOpen(() ->
		{
			int[] ids = Stream.concat(Stream.of(index), others.stream()).map(i -> data.items[i])
				.filter(Margin::priceable).mapToInt(Item::iconId).distinct().toArray();
			if (ids.length > 0)
			{
				context.gePrices(ids, quotes ->
				{
					for (int id : ids)
					{
						prices.put(id, quotes.getOrDefault(id, 0L));
					}
					cost.setText(price(current, prices));
					Ui.wrapName(cost, WIDTH);
					list.refill();
				});
			}
		}).refill();
	}

	private static String name(Item item)
	{
		// Avoid repeating the number on e.g. "Prayer potion(4) (4 dose)".
		int doses = doses(item);
		return doses > 0 && item.name.endsWith("(" + doses + ")") ? item.name : item.label();
	}

	private static String price(Item item, Map<Integer, Long> prices)
	{
		if (!Margin.priceable(item))
		{
			return "Untradeable";
		}
		if (prices.isEmpty())
		{
			return "Checking GE price…";
		}
		long price = prices.getOrDefault(item.iconId(), 0L);
		if (price <= 0)
		{
			return "No GE price";
		}
		int doses = doses(item);
		return "GE " + Ui.num(price) + " gp" + (doses == 0 ? "" : " · " + Ui.qty((double) price / doses) + " gp/dose");
	}

	private Ui.Row row(int index, Map<Integer, Long> prices)
	{
		Item item = data.items[index];
		JPanel box = Ui.list(1);
		JLabel label = Ui.star(Ui.label(name(item), Color.WHITE, false), Pages.starred(context, item.members));
		box.add(Ui.wrapName(label, WIDTH));
		box.add(Ui.wrapName(Ui.label(price(item, prices), Ui.DIM, true), WIDTH));
		return Ui.row(null, box, null).click(() -> open.accept(new Ref(false, index)))
			.fade(item.members == 1 && context.dimMembers() && Boolean.FALSE.equals(context.members()));
	}
}
