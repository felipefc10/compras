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
        ?: items.firstOrNull { ean in it.eans }?.let { it to (marketId ?: "") }
}

data class CartTotal(val sum: Double, val priced: Int, val missing: Int)

/** Total of what's in the cart, at the current market (or each item's shown price in "Todos"), times quantity. */
fun cartTotal(cart: List<Item>, marketId: String?): CartTotal {
    var sum = 0.0
    var priced = 0
    for (it in cart) {
        val p = displayPrice(it, marketId) ?: continue
        sum += p.price * (if (it.cartQty > 0 || it.stock != null) cartCount(it).toDouble() else qtyNumber(it.qty))
        priced++
    }
    return CartTotal(round(sum * 100) / 100, priced, cart.size - priced)
}

fun eur(n: Double?): String = if (n == null) "" else String.format(Locale.forLanguageTag("pt-PT"), "%.2f €", n)

/* ---------------- stock at home ---------------- */

val PLACES = listOf("Frigorífico", "Congelador", "Despensa", "Limpeza")

fun placeOf(item: Item): String = item.place.ifBlank {
    when (item.category) {
        "Laticínios e ovos", "Talho" -> "Frigorífico"
        "Congelados" -> "Congelador"
        "Limpeza", "Higiene", "Casa e bricolage" -> "Limpeza"
        else -> "Despensa"
    }
}

fun stockTarget(item: Item): Int = maxOf(item.buyTo, item.minStock)

fun isLow(item: Item): Boolean = item.stock != null && item.minStock > 0 && item.stock < item.minStock

/** How many packs to buy: enough to reach the target for tracked items, else the typed quantity. */
fun plannedQty(item: Item): Int {
    val s = item.stock
    if (s != null && item.minStock > 0 && s < stockTarget(item)) return stockTarget(item) - s
    return qtyNumber(item.qty).let { kotlin.math.ceil(it).toInt() }.coerceAtLeast(1)
}

/** Packs in the cart: what was set with the stepper, else the plan. */
fun cartCount(item: Item): Int = if (item.cartQty > 0) item.cartQty else plannedQty(item)

/**
 * The stock rule. Low items not on the list (and not snoozed) go on it; items the rule added that are no longer low
 * (and not yet in the cart) come off it. Returns the field changes per item id.
 */
fun autoListChanges(items: List<Item>, now: Long): List<Pair<String, Map<String, Any?>>> = items.mapNotNull {
    when {
        isLow(it) && !it.onList && !it.snoozed ->
            it.id to mapOf("onList" to true, "inCart" to false, "autoAdded" to true, "addedAt" to now, "cartQty" to 0)
        !isLow(it) && it.onList && it.autoAdded && !it.inCart ->
            it.id to mapOf("onList" to false, "autoAdded" to false)
        else -> null
    }
}

data class Shelf(val low: List<Item>, val places: List<Pair<String, List<Item>>>, val tracked: Int)

/** Tracked items for the Casa screen: low ones first, then by place, alphabetically. */
fun shelves(items: List<Item>): Shelf {
    val byName = Comparator<Item> { a, b -> collator.compare(a.name, b.name) }
    val tracked = items.filter { it.stock != null }.sortedWith(byName)
    val low = tracked.filter(::isLow)
    val rest = tracked.filterNot(::isLow).groupBy(::placeOf)
    val order = PLACES + rest.keys.filter { it !in PLACES }.sorted()
    return Shelf(low, order.filter { it in rest }.map { it to rest.getValue(it) }, tracked.size)
}

/** One line of the "compras terminadas" summary. */
data class Restock(val item: Item, val bought: Int, val before: Int?, val after: Int?)

fun restock(cart: List<Item>): List<Restock> = cart.map {
    val n = cartCount(it)
    Restock(it, n, it.stock, it.stock?.plus(n))
}

/* ---------------- new items ---------------- */

private val CATEGORY_WORDS = listOf(
    "Laticínios e ovos" to listOf("leite", "iogurte", "queijo", "manteiga", "nata", "ovo", "kefir", "requeijao"),
    "Talho" to listOf("carne", "frango", "peru", "porco", "bife", "vaca", "fiambre", "chourico", "presunto", "salsicha", "hamburguer"),
    "Padaria" to listOf("pao", "broa", "tosta", "croissant", "bolo"),
    "Frutas e legumes" to listOf("maca", "banana", "laranja", "pera", "tomate", "alface", "batata", "cebola", "alho", "cenoura", "fruta", "legume", "limao", "abacate", "morango", "uva", "brocolo", "courgete", "pimento", "cogumelo"),
    "Massas" to listOf("massa", "esparguete", "arroz", "lasanha", "noodles"),
    "Molhos e temperos" to listOf("molho", "ketchup", "maionese", "mostarda", "sal", "pimenta", "oregao", "azeite", "vinagre", "oleo", "caldo"),
    "Doces e snacks" to listOf("bolacha", "biscoito", "chocolate", "gomas", "batatas fritas", "cereais", "compota", "mel"),
    "Bebidas" to listOf("agua", "sumo", "cerveja", "vinho", "refrigerante", "cafe", "cha", "coca", "guarana"),
    "Congelados" to listOf("congelad", "gelado", "pizza", "douradinhos"),
    "Limpeza" to listOf("detergente", "lixivia", "esfregao", "limpa", "amaciador", "sacos do lixo", "rolo de cozinha"),
    "Higiene" to listOf("champo", "gel de banho", "pasta de dentes", "escova", "desodorizante", "papel higienico", "sabonete", "pensos"),
    "Animais" to listOf("racao", "areia", "gato", "cao"),
)

/** A sensible category for a new item: from a similar item you already have, else from common words. */
fun guessCategory(name: String, items: List<Item>): String {
    val k = nameKey(name)
    if (k.isEmpty()) return "Outros"
    val first = k.split(" ").first()
    items.firstOrNull { it.category != "Outros" && it.nameKey.split(" ").first() == first }?.let { return it.category }
    val tokens = k.split(" ")
    fun hit(w: String) = if (" " in w) k.contains(w) else tokens.any { t -> t == w || t == w + "s" || t == w + "es" || (w.length >= 6 && t.startsWith(w)) }
    for ((cat, words) in CATEGORY_WORDS) if (words.any(::hit)) return cat
    return "Outros"
}

/* ---------------- scanning at home ---------------- */

enum class HomeAction { USED, STORED, TO_LIST }

/** What a scan at home most likely means: used one up, unless there's none left to use. */
fun defaultHomeAction(item: Item): HomeAction = if ((item.stock ?: 0) > 0) HomeAction.USED else HomeAction.STORED

/** Count after the action (null = the action doesn't change the count). */
fun countAfter(item: Item, action: HomeAction): Int? = when (action) {
    HomeAction.USED -> ((item.stock ?: 0) - 1).coerceAtLeast(0)
    HomeAction.STORED -> (item.stock ?: 0) + 1
    HomeAction.TO_LIST -> null
}

/** Tally for "Arrumar compras": scans of the same barcode within [gapMs] are one physical scan (camera bounce). */
class PutAway(private val gapMs: Long = 1500) {
    private var last = ""
    private var lastAt = 0L
    val known = linkedMapOf<String, Int>()     // item id -> packs stored
    val unknown = linkedMapOf<String, Int>()   // barcode -> packs
    fun accept(ean: String, now: Long): Boolean {
        if (ean == last && now - lastAt < gapMs) return false
        last = ean; lastAt = now
        return true
    }
    fun stored(itemId: String) { known[itemId] = (known[itemId] ?: 0) + 1 }
    fun unknownScan(ean: String) { unknown[ean] = (unknown[ean] ?: 0) + 1 }
    val total get() = known.values.sum() + unknown.values.sum()
}

/* ---------------- history, suggestions, expiry ---------------- */

private const val DAY = 86_400_000L

/** Price history with a new observation: kept only when the price changed for that market; last 60 points. */
fun withPrice(history: List<pt.felipe.compras.data.PricePoint>, market: String, price: Double, now: Long): List<pt.felipe.compras.data.PricePoint> {
    val last = history.lastOrNull { it.market == market }
    if (last != null && kotlin.math.abs(last.price - price) < 0.005) return history
    return (history + pt.felipe.compras.data.PricePoint(market, now, price)).takeLast(60)
}

/** Packs used per week from the use log, once there's at least a week of data and 3 uses. */
fun usePerWeek(used: List<Long>, now: Long): Double? {
    val recent = used.filter { now - it <= 56 * DAY }
    if (recent.size < 3) return null
    val span = (now - recent.min()).coerceAtLeast(7 * DAY)
    return (recent.size - 1) * 7.0 * DAY / span // uses between the first and the last
}

/** Suggested (minimum, top-up): enough for about half a week, topping up to about a week and a half. */
fun suggestStock(item: Item, now: Long): Pair<Int, Int>? {
    val w = usePerWeek(item.used, now) ?: return null
    val min = kotlin.math.ceil(w / 2).toInt().coerceAtLeast(1)
    val to = kotlin.math.ceil(w * 1.5).toInt().coerceAtLeast(min + 1)
    return min to to
}

/** Whole days until [expiry] (0 = today, negative = past), or null when there's no date. */
fun daysLeft(expiry: Long, now: Long): Int? {
    if (expiry <= 0) return null
    val tz = java.util.TimeZone.getDefault()
    fun day(t: Long) = Math.floorDiv(t + tz.getOffset(t), DAY)
    return (day(expiry) - day(now)).toInt()
}

/** Tracked items with packs at home expiring within [within] days (or already past), soonest first. */
fun expiring(items: List<Item>, now: Long, within: Int = 3): List<Item> =
    items.filter { (it.stock ?: 0) > 0 && (daysLeft(it.expiry, now) ?: Int.MAX_VALUE) <= within }.sortedBy { it.expiry }

fun expiryLabel(days: Int): String = when {
    days < 0 -> "expirou"
    days == 0 -> "expira hoje"
    days == 1 -> "expira amanhã"
    else -> "expira em $days dias"
}
