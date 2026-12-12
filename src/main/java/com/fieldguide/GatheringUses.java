package com.fieldguide;

import com.fieldguide.GuideData.Gather;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** Reverse lookup for gathering materials and unambiguously named tools. */
final class GatheringUses
{
	private static final int WIDTH = Ui.INNER - 16;
	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;
	private final Map<Integer, List<Gather>> uses = new HashMap<>();

	GatheringUses(GuideData data, Pages.Context context, Consumer<Ref> open)
	{
		this.data = data;
		this.context = context;
		this.open = open;
		// Tool text can name a category, a combination or an alternative. Only use a whole name that
		// exactly matches one item on the page of that name, never a substring or a quest namesake.
		Map<String, Integer> tools = new HashMap<>();
		for (int i = 0; i < data.items.length; i++)
		{
			Item item = data.items[i];
			if (item.iconId() > 0 && item.name.equals(item.page))
			{
				tools.merge(item.name, i, (a, b) -> -1);
			}
		}
		for (Gather method : data.gather)
		{
			int tool = tools.getOrDefault(method.tool, -1);
			if (tool >= 0)
			{
				add(tool, method);
			}
			if (method.materials != null)
			{
				for (double[] part : method.materials)
				{
					add((int) part[0], method);
				}
			}
		}
		uses.values().forEach(rows -> rows.sort(Comparator.comparing(Gather::skill)
			.thenComparingInt(g -> g.level() < 0 ? Integer.MAX_VALUE : g.level())));
	}

	private void add(int item, Gather method)
	{
		List<Gather> rows = uses.computeIfAbsent(item, k -> new ArrayList<>());
		if (!rows.contains(method))
		{
			rows.add(method);
		}
	}

	List<Gather> methods(int item)
	{
		return uses.getOrDefault(item, List.of());
	}

	Section<Gather> panel(int index, Section.Group group)
	{
		List<Gather> methods = methods(index);
		return new Section<>("Gathering uses", group, context.rowsPerPage(), () -> methods, this::row, "")
			.folded().filter(this::keywords, false, "Filter methods").refill();
	}

	private String source(Gather g)
	{
		return g.source == null ? Ui.text(g.sourceName) : data.npcs[g.source].label();
	}

	private String materials(Gather g)
	{
		return g.materials == null ? "" : Arrays.stream(g.materials)
			.map(m -> (m[1] == 1 ? "" : Ui.qty(m[1]) + " × ") + data.items[(int) m[0]].label())
			.collect(Collectors.joining(", "));
	}

	private String keywords(Gather g)
	{
		String products = g.products == null ? "" : Arrays.stream(g.products).mapToObj(i -> data.items[i].label())
			.collect(Collectors.joining(" "));
		return source(g) + " " + products + " " + Ui.text(g.tool) + " " + Ui.text(g.version)
			+ " " + Ui.text(g.dropVersion) + " " + g.skill() + " " + materials(g);
	}

	private Ui.Row row(Gather g)
	{
		JPanel box = Ui.list(2);
		boolean products = g.products != null && g.products.length > 0;
		if (products)
		{
			for (int product : g.products)
			{
				JLabel link = Ui.link(data.items[product].label(), Color.WHITE, false,
					() -> open.accept(new Ref(false, product)));
				box.add(Ui.wrapName(Ui.star(link, Pages.starred(context, g.members)), WIDTH));
			}
		}
		if (!source(g).isEmpty())
		{
			JLabel source = g.source == null ? Ui.label(source(g), Ui.TEXT, true)
				: Ui.link(source(g), Ui.ACCENT, true, () -> open.accept(new Ref(true, g.source)));
			box.add(Ui.wrapName(Ui.star(source, !products && Pages.starred(context, g.members)), WIDTH));
		}
		String method = g.version != null ? g.version : g.dropVersion;
		if (method != null && !method.equalsIgnoreCase(g.tool))
		{
			box.add(Ui.wrapped(Ui.esc(method), Ui.TEXT, WIDTH));
		}
		for (Object[] skill : g.skillRows)
		{
			box.add(Ui.wrapped(Ui.esc(Pages.skillText(skill)), Ui.TEXT, WIDTH));
		}
		String[] shortfall = context.access().levelsShort(g.skillRows);
		if (shortfall != null)
		{
			box.add(Ui.wrapped("Needs " + Ui.esc(shortfall[0]), Ui.ACCENT, WIDTH));
		}
		if (g.tool != null)
		{
			box.add(Ui.wrapped("Tool · " + Ui.esc(g.tool), Ui.DIM, WIDTH));
		}
		if (g.materials != null && g.materials.length > 0)
		{
			// The snapshot doesn't distinguish alternative baits from materials used together.
			String lead = g.materials.length == 1 ? "Material" : "Listed inputs (may be alternatives)";
			box.add(Ui.wrapped(lead + " · " + Ui.esc(materials(g)), Ui.DIM, WIDTH));
		}
		Ui.Row row = Ui.row(null, box, null).fade(g.members == 1 && context.dimMembers()
			&& Boolean.FALSE.equals(context.members()));
		return g.source == null ? row : row.click(() -> open.accept(new Ref(true, g.source)));
	}
}
