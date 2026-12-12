package com.fieldguide;

import com.fieldguide.GuideData.Equipment;
import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import java.awt.Color;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import net.runelite.client.ui.components.IconTextField;

/** Compares two static item records. No equipped gear, player levels or combat state are involved. */
final class EquipmentCompare
{
	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;

	EquipmentCompare(GuideData data, Pages.Context context, Consumer<Ref> open)
	{
		this.data = data;
		this.context = context;
		this.open = open;
	}

	JComponent panel(int index, Section.Input state)
	{
		return Planning.expand("Compare gear", state, () -> new Picker(index, state).panel());
	}

	/** Apply the slot filter before limiting matches so gear isn't crowded out by unrelated search results. */
	List<Ref> matches(int index, String query, int limit)
	{
		String slot = ItemUses.slotKey(data.items[index].equipment);
		return data.search(query, data.items.length, GuideData.Scope.ITEMS).stream().filter(r -> r.index != index)
			.filter(r -> data.items[r.index].equipment != null
				&& slot.equals(ItemUses.slotKey(data.items[r.index].equipment)))
			.limit(limit).collect(Collectors.toList());
	}

	private final class Picker
	{
		private final int index;
		private final Section.Input state;
		private final JPanel results = Ui.list(2);
		private final IconTextField search;
		private List<Ref> hits = List.of();

		Picker(int index, Section.Input state)
		{
			this.index = index;
			this.state = state;
			search = Ui.search("Search same slot", 24, this::update);
			Ref previous = state.selected;
			if (state.text != null)
			{
				search.setText(state.text);
			}
			if (previous != null)
			{
				select(previous);
			}
			search.addActionListener(e ->
			{
				if (!hits.isEmpty())
				{
					select(hits.get(0));
				}
			});
		}

		JPanel panel()
		{
			JPanel box = Ui.list(3);
			box.add(search);
			box.add(results);
			return box;
		}

		private void update()
		{
			state.text = search.getText();
			state.selected = null;
			results.removeAll();
			String query = search.getText().trim();
			int rows = context.rowsPerPage();
			hits = query.isEmpty() ? List.of() : matches(index, query, rows + 1);
			if (hits.isEmpty() && !query.isEmpty())
			{
				results.add(Ui.label("No match for this slot", Ui.DIM, true));
			}
			for (int i = 0; i < Math.min(hits.size(), rows); i++)
			{
				Ref hit = hits.get(i);
				Item item = data.items[hit.index];
				JLabel label = Ui.star(Ui.label(item.label(), Color.WHITE, true), Pages.starred(context, item.members));
				Ui.Row choice = Ui.row(null, Ui.wrapName(label, Ui.INNER - 16), null).click(() -> select(hit));
				choice.select(i == 0);
				results.add(choice.fade(item.members == 1 && context.dimMembers() && Boolean.FALSE.equals(context.members())));
			}
			if (hits.size() > rows)
			{
				results.add(Ui.label("More matches · type to narrow", Ui.DIM, true));
			}
			refresh();
		}

		private void select(Ref hit)
		{
			state.selected = hit;
			results.removeAll();
			Item item = data.items[hit.index];
			JLabel link = Ui.link(item.label(), Ui.ACCENT, false, () -> open.accept(hit));
			results.add(Ui.wrapName(Ui.star(link, Pages.starred(context, item.members)), Ui.INNER - 6));
			results.add(changes(data.items[index], item));
			results.add(Ui.link("Choose another", Ui.TEXT, true, this::update));
			hits = List.of();
			refresh();
		}

		private void refresh()
		{
			Section.resizeRows(results);
			results.revalidate();
			results.repaint();
		}
	}

	/** Show only changed bonuses. Speed and range aren't bonuses, and either may be unknown. */
	static JPanel changes(Item from, Item to)
	{
		JPanel box = Ui.list(2);
		box.add(Ui.wrapped("Compared with " + Ui.esc(from.label()), Ui.DIM, Ui.INNER - 6));
		Equipment a = from.equipment;
		Equipment b = to.equipment;
		double[] before = ItemUses.bonuses(a);
		double[] after = ItemUses.bonuses(b);
		boolean changed = false;
		for (int i = 0; i < before.length; i++)
		{
			double delta = after[i] - before[i];
			if (delta != 0)
			{
				if (!changed)
				{
					box.add(Ui.tableRow(Ui.DIM, "Bonus", "New", "Change"));
					changed = true;
				}
				String name = ItemUses.bonusName(i);
				String unit = "magic damage".equals(name) ? "%" : "";
				box.add(Ui.tableRow(Ui.TEXT, Character.toUpperCase(name.charAt(0)) + name.substring(1),
					Ui.qty(after[i]) + unit, (delta > 0 ? "+" : "") + Ui.qty(delta) + unit));
			}
		}
		if (!changed)
		{
			box.add(Ui.label("Same equipment bonuses", Ui.DIM, true));
		}
		if (a.speed != null || b.speed != null)
		{
			box.add(Ui.label("Speed (ticks)  " + (a.speed == null ? "?" : a.speed) + " → "
				+ (b.speed == null ? "?" : b.speed), Ui.TEXT, true));
		}
		if (a.range != null || b.range != null)
		{
			box.add(Ui.wrapped("Range  " + (a.range == null ? "?" : Ui.esc(a.range)) + " → "
				+ (b.range == null ? "?" : Ui.esc(b.range)), Ui.TEXT, Ui.INNER - 6));
		}
		if ("2h".equals(a.slot) != "2h".equals(b.slot))
		{
			box.add(Ui.wrapped(("2h".equals(b.slot) ? "New" : "Original")
				+ " item uses both hands. Off-hand bonuses excluded.", Ui.ACCENT, Ui.INNER - 6));
		}
		return box;
	}
}
