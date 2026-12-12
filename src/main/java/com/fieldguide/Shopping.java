package com.fieldguide;

import com.fieldguide.GuideData.Item;
import com.fieldguide.GuideData.Shop;
import com.fieldguide.GuideData.Stock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** One stop's coverage of the shopping list at default stock. No conversion between currencies. */
final class Shopping
{
	final Shop shop;
	final List<String> lines = new ArrayList<>();
	final Map<String, Long> costs = new LinkedHashMap<>();
	/** Confirmed quantities only. An unknown requirement must never remove an item from the list. */
	final Map<Integer, Long> available = new LinkedHashMap<>();
	double coverage;
	int covered;
	boolean approximate;
	boolean uncertain;
	boolean unavailable;

	private Shopping(Shop shop)
	{
		this.shop = shop;
	}

	static List<Shopping> stops(GuideData data, Map<Integer, Long> wanted, Access access, Boolean member)
	{
		Map<Integer, Shopping> stops = new LinkedHashMap<>();
		wanted.forEach((item, quantity) ->
		{
			for (int row : data.itemStock[item])
			{
				Stock stock = data.stock[row];
				Shopping stop = stops.computeIfAbsent(stock.shop, s -> new Shopping(data.shops[s]));
				stop.include(data, stock, quantity, access.offer(data, stock), member);
			}
		});
		return new ArrayList<>(stops.values());
	}

	private void include(GuideData data, Stock stock, long wanted, Access.Offer offer, Boolean member)
	{
		Item item = data.items[stock.item];
		String name = item.label();
		if (offer.status == Access.Status.LOCKED || Boolean.FALSE.equals(member) && (shop.members == 1 || item.members == 1))
		{
			lines.add(name + " · Needs " + (offer.status == Access.Status.LOCKED ? offer.reason : "membership"));
			unavailable = true;
			return;
		}
		boolean unknown = offer.status == Access.Status.UNKNOWN;
		uncertain |= unknown || stock.stock == GuideData.UNKNOWN;
		long count = stock.stock == GuideData.INFINITE ? wanted : Math.min(wanted, Math.max(0, stock.stock));
		if (count == wanted && !unknown)
		{
			covered++;
		}
		if (count > 0 && !unknown)
		{
			available.put(stock.item, count);
			coverage += (double) count / wanted;
		}
		String currency = Access.currencyName(data, stock, offer);
		if (currency.isEmpty())
		{
			currency = "unknown currency";
		}
		boolean coins = offer.currency == data.itemForId(995);
		String unit = coins ? "gp" : currency;
		String check = unknown ? " · Check " + offer.reason : "";
		if (count == 0)
		{
			lines.add(name + " · stock unknown · " + Ui.num(offer.price) + " " + unit + " each" + check);
			return;
		}
		long cost = offer.price * count;
		boolean estimate = stock.stock != GuideData.INFINITE && count > 1;
		if (estimate && coins && item.value != null && stock.delta > 0)
		{
			for (int k = 1; k < count; k++)
			{
				cost += Flip.unitPrice(offer.price, item.value, stock.delta, k) - offer.price;
			}
		}
		String amount = " × " + Ui.num(count) + (count < wanted ? " of " + Ui.num(wanted) : "");
		lines.add(name + amount + " · " + (estimate || unknown ? "~" : "") + Ui.num(cost) + " " + unit + check);
		// The subtotal and the check-off action must refer to exactly the same items and quantities.
		if (!unknown)
		{
			approximate |= estimate;
			costs.merge(unit, cost, Long::sum);
		}
	}

	String total()
	{
		return (uncertain || unavailable ? "Confirmed items · " : "") + (approximate ? "~" : "") + costs.entrySet().stream()
			.map(e -> Ui.num(e.getValue()) + " " + e.getKey()).collect(Collectors.joining(" + "));
	}
}
