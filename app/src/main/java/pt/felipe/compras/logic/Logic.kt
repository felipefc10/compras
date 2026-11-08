package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.Seed
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.stores.StoreApi
import java.text.Collator
import java.util.Locale
import kotlin.math.round

const val STALE_MS = 20L * 60 * 60 * 1000

/** A price to show: [market] is the market it comes from when the view is "Todos". */
data class Price(
    val price: Double,
    val unitPrice: Double? = null,
    val unit: String? = null,
    val product: Product? = null,
    val promo: Boolean = false,
    val manual: Boolean = false,
    val market: String? = null,
)

/** Best price for an item at one market. A chosen product wins over a typed price. */
fun priceAt(item: Item, marketId: String): Price? {
    val e = item.products[marketId] ?: return null
    val candidates = when {
        e.mode == Mode.CHEAPEST && e.best != null -> listOf(e.best)
        else -> e.picks.filter { it.price != null && it.available }
    }
    if (candidates.isNotEmpty()) {
        val best = candidates.minBy { it.price!! }
        return Price(best.price!!, best.unitPrice, best.unit, best, best.promo)
    }
    return e.manual?.let { Price(it, manual = true) }
}

/** Cheapest market among the item's markets (or among all priced markets if none set). */
fun bestMarket(item: Item): Pair<String, Price>? {
    val ids = item.markets.ifEmpty { item.products.keys.toList() }
    return ids.mapNotNull { m -> priceAt(item, m)?.let { m to it } }.minByOrNull { it.second.price }
}

/** Row price: the market's price in a market view; otherwise the preferred market's, else the cheapest. */
fun displayPrice(item: Item, marketId: String?): Price? {
    if (marketId != null) return priceAt(item, marketId)
    item.preferred?.let { pref -> priceAt(item, pref)?.let { return it.copy(market = pref) } }
    return bestMarket(item)?.let { (m, p) -> p.copy(market = m) }
}

fun needsRefresh(item: Item, marketId: String, now: Long = System.currentTimeMillis()): Boolean {
    val e = item.products[marketId] ?: return false
    val has = if (e.mode == Mode.CHEAPEST) e.term.isNotBlank() else e.picks.isNotEmpty()
    return has && (e.checkedAt == 0L || now - e.checkedAt > STALE_MS)
}

/** "meio gordo -chocolate": every plain word must appear, every "-word" must not (case/accents ignored). */
fun matchesFilter(p: Product, filter: String): Boolean {
    val terms = filter.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .map { t -> t.startsWith("-") to nameKey(t.trimStart('-')) }
        .filter { it.second.isNotEmpty() }
    if (terms.isEmpty()) return true
    val hay = nameKey("${p.name} ${p.brand} ${p.size}")
    return terms.all { (not, w) -> if (not) !hay.contains(w) else hay.contains(w) }
}

private fun score(p: Product) = p.unitPrice ?: p.price ?: Double.MAX_VALUE

/** Cheapest by €/kg or €/L (falls back to the sticker price) among products matching the filter. */
fun cheapestOf(results: List<Product>, filter: String): Product? =
    results.filter { matchesFilter(it, filter) }.minByOrNull(::score)

fun sortedForCheapest(results: List<Product>, filter: String): List<Product> =
    results.filter { matchesFilter(it, filter) }.sortedBy(::score)

/** Pack size in kg/L/un, used to recompute €/unit when the price changes. */
fun packQty(p: Product): Double? = p.qty ?: if (p.price != null && p.unitPrice != null && p.unitPrice > 0) p.price / p.unitPrice else null

/** Re-checks prices for one market entry. Unreachable stores keep the previous price. */
suspend fun refreshEntry(entry: MarketEntry, marketId: String, api: StoreApi, now: Long = System.currentTimeMillis()): MarketEntry {
    if (entry.mode == Mode.CHEAPEST) {
        val best = runCatching { cheapestOf(api.search(marketId, entry.term), entry.filter) }.getOrElse { return entry }
        return entry.copy(best = best, checkedAt = now)
    }
    val picks = entry.picks.map { p ->
        if (p.url.isBlank()) return@map p // scanned in a store without online prices: price was typed in
        runCatching {
            val r = api.price(p.url)
            val qty = packQty(p)
            p.copy(
                qty = qty, price = r.price, available = r.available, ean = p.ean.ifBlank { r.ean },
                unitPrice = if (qty != null && qty > 0) round(r.price / qty * 100) / 100 else p.unitPrice,
                promo = if (p.price != null && r.price < p.price) true else p.promo && p.price != null && r.price <= p.price,
            )
        }.getOrElse { p }
    }
    return entry.copy(picks = picks, checkedAt = now)
}

/* ---------------- list grouping ---------------- */

data class Groups(
    val sections: List<Pair<String, List<Item>>>,
    val elsewhere: List<Item>,
    val hidden: Int,
    val cart: List<Item>,
) {
    val mainCount get() = sections.sumOf { it.second.size }
}

private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("pt-PT")).apply { strength = Collator.PRIMARY }

/** Which open items show for a market view (marketId = null means "Todos"). */
fun groupItems(items: List<Item>, marketId: String?): Groups {
    val main = mutableListOf<Item>()
    val elsewhere = mutableListOf<Item>()
    var hidden = 0
    for (it in items.filter { it.onList && !it.inCart }) {
        val ms = it.markets
        when {
            marketId == null || ms.isEmpty() -> main += it
            marketId !in ms -> hidden++
            it.preferred != null && it.preferred != marketId && it.preferred in ms -> elsewhere += it
            else -> main += it
        }
    }
    val byName = Comparator<Item> { a, b -> collator.compare(a.name, b.name) }
    val cats = main.sortedWith(byName).groupBy { if (it.category in Seed.CATEGORIES) it.category else "Outros" }
    val sections = Seed.CATEGORIES.filter { it in cats }.map { it to cats.getValue(it) }
    val cart = items.filter { it.onList && it.inCart }.sortedByDescending { it.cartAt }
    return Groups(sections, elsewhere.sortedWith(byName), hidden, cart)
}

/** "2" -> 2, "1,5 kg" -> 1.5; empty, text or sizes like "500" count as 1. */
fun qtyNumber(qty: String): Double {
    val n = qty.trim().replace(',', '.').let { Regex("^\\d+(\\.\\d+)?").find(it)?.value?.toDoubleOrNull() }
    return if (n != null && n > 0 && n < 100) n else 1.0
}

data class Total(val sum: Double, val priced: Int)

fun listTotal(sections: List<Pair<String, List<Item>>>, marketId: String?): Total {
    var sum = 0.0
    var priced = 0
    for ((_, list) in sections) for (it in list) {
        val p = displayPrice(it, marketId) ?: continue
        sum += p.price * qtyNumber(it.qty)
        priced++
    }
    return Total(round(sum * 100) / 100, priced)
}

/** The item (and market) a scanned barcode belongs to, if it was linked before. Prefers the current market. */
fun findByEan(items: List<Item>, ean: String, marketId: String?): Pair<Item, String>? {
    if (ean.isBlank()) return null
    val hits = items.flatMap { it.products.mapNotNull { (m, e) -> if (e.picks.any { p -> p.ean == ean } || e.best?.ean == ean) it to m else null } }
    return hits.firstOrNull { it.second == marketId } ?: hits.firstOrNull()
}

data class CartTotal(val sum: Double, val priced: Int, val missing: Int)

/** Total of what's in the cart, at the current market (or each item's shown price in "Todos"), times quantity. */
fun cartTotal(cart: List<Item>, marketId: String?): CartTotal {
    var sum = 0.0
    var priced = 0
    for (it in cart) {
        val p = displayPrice(it, marketId) ?: continue
        sum += p.price * qtyNumber(it.qty)
        priced++
    }
    return CartTotal(round(sum * 100) / 100, priced, cart.size - priced)
}

fun eur(n: Double?): String = if (n == null) "" else String.format(Locale.forLanguageTag("pt-PT"), "%.2f €", n)
