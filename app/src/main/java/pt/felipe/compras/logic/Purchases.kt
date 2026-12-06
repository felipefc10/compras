package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Purchase
import kotlin.math.abs
import kotlin.math.round

private const val DAY = 86_400_000L
private const val KEEP = 60

private fun List<Purchase>.recent(now: Long) = filter { now - it.at < DAY }

/** Counted by "Terminar compras" or put-away, and not yet confirmed by its receipt. */
private fun Purchase.open() = by == "cart" || by == "scan"

/** Items bought in the last day that no receipt has confirmed yet (item id to packs): what a receipt should be matched to first. */
fun openPurchases(items: List<Item>, now: Long): Map<String, Int> =
    items.mapNotNull { i -> i.bought.recent(now).filter { it.open() }.sumOf { it.qty }.takeIf { it > 0 }?.let { i.id to it } }.toMap()

/** Packs of this item already counted at home by the purchases of the last day. */
fun alreadyCounted(item: Item, now: Long): Int {
    val recent = item.bought.recent(now)
    // Items last bought with an older version of the app only have the two "last bought" fields.
    return if (recent.isNotEmpty()) recent.sumOf { it.qty } else if (now - item.lastBought < DAY) item.lastBoughtQty else 0
}

/** In "Arrumar compras", the [n]-th scan of an item adds a pack only beyond what the purchases already counted. */
fun putAwayAdds(item: Item, n: Int, now: Long): Boolean = n > alreadyCounted(item, now)

/** The item's purchases after "Terminar compras" counted [qty] packs at [market] ("" = no market chosen). */
fun afterCart(item: Item, qty: Int, market: String, price: Double?, now: Long): List<Purchase> =
    (item.bought + Purchase(now, market, qty, price, "cart")).takeLast(KEEP)

/** The item's purchases after put-away added [add] packs: more of the purchase being put away, or one of its own. */
fun afterScan(item: Item, add: Int, now: Long): List<Purchase> {
    val i = item.bought.indexOfLast { now - it.at < DAY && it.open() }
    return if (i >= 0) item.bought.mapIndexed { j, p -> if (j == i) p.copy(qty = p.qty + add) else p }
    else (item.bought + Purchase(now, "", add, null, "scan")).takeLast(KEEP)
}

/**
 * What a receipt with [qty] packs of [item] adds at home, and the item's purchases afterwards.
 * A receipt confirms the "Terminar compras" or put-away it belongs to (same market, closest count): only the
 * difference is added. Any other receipt is another purchase, added in full. The same receipt read twice adds nothing.
 * [partial] = some lines of the receipt were left out, so fewer packs here may just be a line not given to this item:
 * then the count at home is never lowered.
 */
fun receiptAdds(item: Item, qty: Int, key: String, market: String?, price: Double?, now: Long, partial: Boolean = false): Pair<Int, List<Purchase>> {
    val recent = item.bought.recent(now)
    if (item.bought.any { it.by == key }) return 0 to item.bought
    val mine = Purchase(now, market.orEmpty(), qty, price, key)
    val confirms = item.bought.withIndex()
        .filter { (_, p) -> now - p.at < DAY && p.open() && (market == null || p.market.isEmpty() || p.market == market) }
        .minByOrNull { (_, p) -> abs(p.qty - qty) }
    if (confirms != null) {
        val diff = qty - confirms.value.qty
        return (if (partial) diff.coerceAtLeast(0) else diff) to item.bought.mapIndexed { j, p -> if (j == confirms.index) mine.copy(at = p.at) else p }
    }
    val added = (item.bought + mine).takeLast(KEEP)
    if (recent.isEmpty() && now - item.lastBought < DAY) { // bought with an older version of the app
        if (item.lastBoughtBy == key) return 0 to item.bought
        return (if (item.lastBoughtBy.startsWith("r:")) qty else qty - item.lastBoughtQty) to added
    }
    return qty to added
}

/* ---------------- what the list costs at each shop ---------------- */

/** [shops] = market id to the cost of the same [items] list items there, cheapest first; [of] = items on the list. */
data class ShopCompare(val shops: List<Pair<String, Double>>, val items: Int, val of: Int)

/** Packs the list row stands for: the plan for things tracked at home, else the typed quantity. */
fun listQty(item: Item): Double = if (item.stock != null && item.minStock > 0) plannedQty(item).toDouble() else qtyNumber(item.qty)

/**
 * The same items priced at each shop, so the totals can be compared. Shops are added while at least half of the
 * best-covered shop's items (and two) are priced at all of them; null when fewer than two shops qualify.
 */
fun compareShops(list: List<Item>, marketIds: List<String>): ShopCompare? {
    val priced = marketIds.associateWith { m -> list.filter { priceAt(it, m) != null }.map { it.id }.toSet() }
        .filter { it.value.size >= 2 }.entries.sortedByDescending { it.value.size }
    val first = priced.firstOrNull() ?: return null
    val need = maxOf(2, (first.value.size + 1) / 2)
    var common = first.value
    val chosen = mutableListOf(first.key)
    for ((m, ids) in priced.drop(1)) {
        val both = common intersect ids
        if (both.size >= need) { common = both; chosen += m }
    }
    if (chosen.size < 2) return null
    val items = list.filter { it.id in common }
    val shops = chosen.map { m -> m to round(items.sumOf { sameAmountCost(it, m, chosen) * listQty(it) } * 100) / 100 }.sortedBy { it.second }
    return ShopCompare(shops, common.size, list.size)
}

/**
 * What the item costs at [m] for the same amount at every shop in [shops]: when all of them have a price per kg
 * (or L, or unit), the amount is the pack bought where it's cheapest per kg, priced at [m]'s €/kg. A 1 kg pack
 * against 500 g is then compared as 1 kg against 1 kg. Otherwise each shop's pack price.
 */
fun sameAmountCost(item: Item, m: String, shops: List<String>): Double {
    val here = priceAt(item, m)!!
    val all = shops.mapNotNull { s -> priceAt(item, s)?.let { it to perUnit(it) } }
    val c = cheapest(all.map { it.first.price to it.second })
    if (c == null || !c.byUnit) return here.price
    val (bestPrice, bestUnit) = all[c.index]
    val amount = bestPrice.price / bestUnit!!.value
    return perUnit(here)!!.value * amount
}

/* ---------------- spending per month ---------------- */

/** [month] = "2026-11". [unpriced] = purchases that month whose price isn't known (not in the total). */
data class MonthSpend(val month: String, val total: Double, val byMarket: List<Pair<String, Double>>, val unpriced: Int)

/** What was spent each month, newest first, from the purchases recorded on the items. */
fun spending(items: List<Item>, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<MonthSpend> =
    items.flatMap { it.bought }
        .groupBy { java.time.Instant.ofEpochMilli(it.at).atZone(zone).let { d -> "%04d-%02d".format(d.year, d.monthValue) } }
        .map { (month, ps) ->
            val paid = ps.filter { it.price != null }
            val byMarket = paid.groupBy { it.market }.map { (m, l) -> m to round(l.sumOf { it.price!! * it.qty } * 100) / 100 }.sortedByDescending { it.second }
            MonthSpend(month, round(byMarket.sumOf { it.second } * 100) / 100, byMarket, ps.size - paid.size)
        }
        .sortedByDescending { it.month }
