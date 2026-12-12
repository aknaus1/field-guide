package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Ref;
import com.fieldguide.GuideData.Shop;
import com.fieldguide.GuideData.Stock;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Items sold for a non-coin currency, with each price and requirement evaluated for the current account. */
final class CurrencyShops
{
	private final GuideData data;
	private final Pages.Context context;
	private final Consumer<Ref> open;
	private final Map<Integer, List<Stock>> byCurrency = new HashMap<>();

	CurrencyShops(GuideData data, Pages.Context context, Consumer<Ref> open)
	{
		this.data = data;
		this.context = context;
		this.open = open;
		int coins = data.itemForId(995);
		for (Stock stock : data.stock)
		{
			index(stock, stock.currency, coins);
			for (int[] alternative : stock.offers)
			{
				index(stock, alternative[1], coins);
			}
		}
	}

	private void index(Stock stock, int currency, int coins)
	{
		if (currency >= 0 && currency != coins)
		{
			List<Stock> rows = byCurrency.computeIfAbsent(currency, key -> new ArrayList<>());
			// A discount in the same currency is another price for this row.
			if (rows.isEmpty() || rows.get(rows.size() - 1) != stock)
			{
				rows.add(stock);
			}
		}
	}

	List<Stock> stock(int index)
	{
		return byCurrency.getOrDefault(index, List.of());
	}

	static final class Reward
	{
		final Stock stock;
		final Access.Offer offer;
		final int members;

		Reward(Stock stock, Access.Offer offer, int members)
		{
			this.stock = stock;
			this.offer = offer;
			this.members = members;
		}
	}

	List<Reward> rewards(int index)
	{
		List<Reward> rewards = new ArrayList<>();
		for (Stock row : stock(index))
		{
			Access.Offer offer = context.access().offer(data, row);
			if (offer.currency == index)
			{
				rewards.add(new Reward(row, offer, data.items[index].members | data.items[row.item].members
					| data.shops[row.shop].members));
			}
		}
		rewards.sort(Comparator.comparingInt((Reward r) -> r.offer.status == Access.Status.OPEN ? 0 : 1)
			.thenComparingInt(r -> r.offer.price).thenComparing(r -> data.items[r.stock.item].label()));
		return rewards;
	}

	/** A blank budget includes locked and uncertain offers for reference. A number requires confirmed access. */
	List<Reward> within(List<Reward> all, String budget)
	{
		if (budget.trim().isEmpty())
		{
			return all;
		}
		int max = Planning.positive(budget);
		if (max == 0 && !"0".equals(budget.trim()))
		{
			return List.of();
		}
		return all.stream().filter(r -> r.offer.status == Access.Status.OPEN && r.offer.price <= max
			&& (r.members == 0 || !Boolean.FALSE.equals(context.members()))).collect(Collectors.toList());
	}

	Section<Reward> panel(int index, Section.Group group)
	{
		List<Reward> all = rewards(index);
		if (all.isEmpty())
		{
			return new Section<Reward>("Spend currency", group, 1, () -> all, this::row, "").folded().refill();
		}
		JTextField budget = Planning.input("", "Enter your balance or clear it to see all offers");
		Section.Input state = group.input("budget", index);
		String none = "No open offers within budget";
		Section<Reward> list = new Section<>("Spend currency", group, context.rowsPerPage(),
			() -> within(all, budget.getText()), this::row, none);
		// Establish visibility and the text filter before restoring a budget that may exclude every row.
		list.folded().extra(Ui.line(Ui.label("Budget", Ui.TEXT, true), budget))
			.extra(Ui.wrapped("Enter a budget to show open offers for one at default stock.", Ui.DIM, Ui.INNER - 6))
			.filter(r -> data.items[r.stock.item].label() + " " + data.shops[r.stock.shop].name,
				false, "Filter items or shops").refill();
		Runnable validate = () ->
		{
			state.text = budget.getText();
			String value = state.text.trim();
			list.empty(!value.isEmpty() && !"0".equals(value) && Planning.positive(value) == 0
				? "Enter a whole number from 0 to 2,147,483,647" : none);
		};
		if (state.text != null && !state.text.isEmpty())
		{
			budget.setText(state.text);
			validate.run();
			list.refill();
		}
		budget.getDocument().addDocumentListener(Ui.onChange(() ->
		{
			validate.run();
			list.firstPage();
		}));
		return list;
	}

	private Ui.Row row(Reward reward)
	{
		Shop shop = data.shops[reward.stock.shop];
		Item item = data.items[reward.stock.item];
		Access.Offer offer = reward.offer;
		JPanel text = Ui.list(2);
		int width = Ui.INNER - 16;
		JLabel name = Ui.star(Ui.label(item.label(), Color.WHITE, false), Pages.starred(context, reward.members));
		text.add(Ui.wrapName(name, width));
		text.add(Ui.wrapName(Ui.label(Ui.num(offer.price) + " " + data.items[offer.currency].name, Ui.TEXT, true), width));
		JLabel seller = shop.owner == null ? Ui.label(shop.name, Ui.DIM, true)
			: Ui.link(shop.name, Ui.ACCENT, true, () -> open.accept(new Ref(true, shop.owner)));
		text.add(Ui.wrapName(seller, width));
		if (offer.reason != null)
		{
			String prefix = offer.status == Access.Status.LOCKED ? "Needs " :
				offer.status == Access.Status.UNKNOWN ? "Unverified · " : "Discount · ";
			text.add(Ui.wrapped(Ui.esc(prefix + offer.reason), offer.status == Access.Status.LOCKED ? Ui.ACCENT : Ui.DIM, width));
		}
		return Ui.row(null, text, null).click(() -> open.accept(new Ref(false, reward.stock.item)))
			.fade(reward.members == 1 && context.dimMembers() && Boolean.FALSE.equals(context.members()));
	}
}
