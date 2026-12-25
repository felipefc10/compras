package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.Seed
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.stores.BARCODE_SEARCH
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
    /** Pack size of a typed or receipt price ("200 g"), when known. */
    val size: String = "",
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
    return e.manual?.let { Price(it, manual = true, size = e.size) }
}

/** A price per kg, L or unit ([unit] is "kg", "L" or "un"), so different pack sizes can be compared. */
data class PerUnit(val value: Double, val unit: String)

/**
 * Price per kg/L/un: the store's own €/unit (normalised: €/lt is €/L, €/dz is 12 units), else the pack price
 * divided by the size in the product's size or name ("500 g", "6x1L"). Null when neither is known (a typed price).
 */
fun perUnit(price: Double, unitPrice: Double?, unit: String?, size: String = "", name: String = ""): PerUnit? {
    if (unitPrice != null && unitPrice > 0 && unit != null) {
        when (unit.lowercase().trim('.')) {
            "kg" -> return PerUnit(unitPrice, "kg")
            "g", "gr" -> return PerUnit(unitPrice * 1000, "kg")
            "l", "lt", "litro" -> return PerUnit(unitPrice, "L")
            "ml" -> return PerUnit(unitPrice * 1000, "L")
            "un", "unid", "uni", "unidade" -> return PerUnit(unitPrice, "un")
            "dz", "duzia" -> return PerUnit(unitPrice / 12, "un")
        }
    }
    val (n, u) = packSize(size) ?: packSize(name) ?: return null
    if (n <= 0) return null
    return when (u) {
        "g" -> PerUnit(price / (n / 1000), "kg")
        "ml" -> PerUnit(price / (n / 1000), "L")
        else -> PerUnit(price / n, "un")
    }
}

fun perUnit(p: Price): PerUnit? = perUnit(p.price, p.unitPrice, p.unit, p.product?.size ?: p.size, p.product?.name.orEmpty())

private const val LOOSE = " (a peso)"

/** A new price for a pack: the weight of the last loose bag says nothing about it. */
fun packPriced(e: MarketEntry, price: Double?): MarketEntry = e.copy(manual = price, size = if (e.size.endsWith(LOOSE)) "" else e.size)

/** A loose bag that cost [price] at [perKg]: its weight keeps the price per kilo. */
fun loosePriced(e: MarketEntry, price: Double, perKg: Double): MarketEntry =
    e.copy(manual = price, size = amount(price / perKg * 1000) + " g" + LOOSE)

/** What a typed price buys: "200 g" is the pack's size, "17,60" the price per kilo on the label, which tells the size. */
fun withSize(e: MarketEntry, typed: String): MarketEntry {
    val label = Regex("""(?i)^€?\s*(\d+(?:[.,]\d+)?)\s*€?\s*(?:/\s*(kg|l|un))?$""").find(typed.trim())
    val per = label?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }
    val size = when {
        per != null && e.manual != null -> {
            val n = e.manual / per
            when (label.groupValues[2].lowercase()) { "un" -> amount(n) + " un"; "l" -> amount(n * 1000) + " ml"; else -> amount(n * 1000) + " g" }
        }
        packSize(typed)?.let { it.first > 0 } == true -> typed.trim()
        else -> ""
    }
    return e.copy(size = size)
}

private fun amount(n: Double) = (round(n * 10) / 10).toString().removeSuffix(".0").replace('.', ',')

fun perUnit(p: Product): PerUnit? = p.price?.let { perUnit(it, p.unitPrice, p.unit, p.size, p.name) }

/** [index] = the cheapest option; [perUnitWins] = it was picked by €/kg (or L, un) and is not the lowest shelf price. */
data class Cheapest(val index: Int, val byUnit: Boolean, val perUnitWins: Boolean)

/**
 * The cheapest of several prices for the same thing. When every option has a price per kg (or per L, or per
 * unit, all the same), that decides: a 1 kg pack at 1,80 € beats 500 g at 1,00 €. Otherwise the shelf price.
 * Prices per unit within 1% of each other are a tie (stores round them), and the shelf price breaks it.
 */
fun cheapest(options: List<Pair<Double, PerUnit?>>): Cheapest? {
    if (options.isEmpty()) return null
    val bySticker = options.indices.minBy { options[it].first }
    val units = options.map { it.second }
    val comparable = options.size > 1 && units.all { it != null && it.value > 0 } && units.map { it!!.unit }.distinct().size == 1
    if (!comparable) return Cheapest(bySticker, byUnit = false, perUnitWins = false)
    val low = units.minOf { it!!.value }
    val best = options.indices.filter { units[it]!!.value <= low * 1.01 }.minBy { options[it].first }
    return Cheapest(best, byUnit = true, perUnitWins = best != bySticker && options[best].first > options[bySticker].first)
}

/** The item's prices per market (its markets, or every priced market if none set). */
fun pricesByMarket(item: Item): List<Pair<String, Price>> =
    item.markets.ifEmpty { item.products.keys.toList() }.mapNotNull { m -> priceAt(item, m)?.let { m to it } }

/** Cheapest market among the item's markets, by €/kg when every market has one (see [cheapest]). */
fun bestMarket(item: Item): Pair<String, Price>? {
    val priced = pricesByMarket(item)
    val c = cheapest(priced.map { it.second.price to perUnit(it.second) }) ?: return null
    return priced[c.index]
}

/** How the item's cheapest market was chosen (null when fewer than two markets have a price). */
fun bestChoice(item: Item): Pair<String, Cheapest>? {
    val priced = pricesByMarket(item)
    if (priced.size < 2) return null
    val c = cheapest(priced.map { it.second.price to perUnit(it.second) }) ?: return null
    return priced[c.index].first to c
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

private fun score(p: Product) = perUnit(p)?.value ?: p.price ?: Double.MAX_VALUE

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
        val found = runCatching { api.search(marketId, entry.term) }.getOrElse { return entry }
        // No results at all is a page that didn't read (or a changed site), not "nothing is sold": keep the price.
        if (found.isEmpty()) return entry
        val best = cheapestOf(found, entry.filter)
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

private val LEADING_NUMBER = Regex("^\\d+(\\.\\d+)?")

/** "2" -> 2, "1,5 kg" -> 1.5; empty, text or sizes like "500" count as 1. */
fun qtyNumber(qty: String): Double {
    val n = qty.trim().replace(',', '.').let { LEADING_NUMBER.find(it)?.value?.toDoubleOrNull() }
    return if (n != null && n > 0 && n < 100) n else 1.0
}

data class Total(val sum: Double, val priced: Int)

fun listTotal(sections: List<Pair<String, List<Item>>>, marketId: String?): Total {
    var sum = 0.0
    var priced = 0
    for ((_, list) in sections) for (it in list) {
        val p = displayPrice(it, marketId) ?: continue
        sum += p.price * listQty(it) // the same number of packs the row shows
        priced++
    }
    return Total(round(sum * 100) / 100, priced)
}

/** The item (and market) a scanned barcode belongs to, if it was linked before. Prefers the current market. */
fun findByEan(items: List<Item>, ean: String, marketId: String?): Pair<Item, String>? {
    // Stores pad short codes with zeros ("0000080177173"), scanners don't ("80177173"; UPC-A lacks EAN-13's first 0).
    val code = ean.trimStart('0')
    if (code.isBlank()) return null
    fun same(other: String?) = other != null && other.trimStart('0') == code
    val hits = items.flatMap { it.products.mapNotNull { (m, e) -> if (e.picks.any { p -> same(p.ean) } || same(e.best?.ean)) it to m else null } }
    return hits.firstOrNull { it.second == marketId } ?: hits.firstOrNull()
        ?: items.firstOrNull { it.eans.any(::same) }?.let { it to (marketId ?: "") }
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

fun isLow(item: Item): Boolean = item.stock != null && item.minStock > 0 && item.stock < item.minStock

/** How many packs to buy: the minimum's worth when it's running low (below 3? buy 3), else the typed quantity. */
fun plannedQty(item: Item): Int {
    val s = item.stock
    if (s != null && item.minStock > 0 && s < item.minStock) return item.minStock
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

/** Tracked items for the Casa screen: low ones first, then by the same categories as the list, alphabetically. */
fun shelves(items: List<Item>): Shelf {
    val byName = Comparator<Item> { a, b -> collator.compare(a.name, b.name) }
    val tracked = items.filter { it.stock != null }.sortedWith(byName)
    val low = tracked.filter(::isLow)
    val rest = tracked.filterNot(::isLow).groupBy { if (it.category in Seed.CATEGORIES) it.category else "Outros" }
    return Shelf(low, Seed.CATEGORIES.filter { it in rest }.map { it to rest.getValue(it) }, tracked.size)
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

/**
 * True when the last digit is the right GS1 check digit (EAN-13, EAN-8, UPC-A, or an 8-digit UPC-E, whose check
 * digit belongs to its long UPC-A form).
 */
fun validBarcode(code: String, upcE: Boolean = false): Boolean {
    if (code.isEmpty() || !code.all(Char::isDigit)) return false
    val full = if (upcE) expandUpcE(code) ?: return false else code
    if (full.length !in setOf(8, 12, 13, 14)) return false
    val body = full.dropLast(1)
    val sum = body.reversed().withIndex().sumOf { (i, c) -> (c - '0') * if (i % 2 == 0) 3 else 1 }
    return (10 - sum % 10) % 10 == full.last() - '0'
}

private fun expandUpcE(e: String): String? {
    if (e.length != 8 || e[0] !in "01") return null
    val d = e.substring(1, 7)
    val mid = when (d[5]) {
        '0', '1', '2' -> d.substring(0, 2) + d[5] + "0000" + d.substring(2, 5)
        '3' -> d.substring(0, 3) + "00000" + d.substring(3, 5)
        '4' -> d.substring(0, 4) + "00000" + d[4]
        else -> d.substring(0, 5) + "0000" + d[5]
    }
    return e[0] + mid + e[7]
}

/**
 * Takes a barcode only once the camera has read the same number [need] times within [windowMs], and no other number
 * is competing: a frame still out of focus can decode one or two digits wrong and still pass the check digit.
 * 12- and 13-digit forms of one code (UPC-A / EAN-13) count as the same.
 */
class SteadyRead(private val need: Int = 3, private val windowMs: Long = 1000) {
    private val seen = ArrayDeque<Pair<String, Long>>()
    /** Feeds one read; returns the code when it's settled, else null. */
    fun offer(code: String, now: Long): String? {
        while (seen.isNotEmpty() && now - seen.first().second > windowMs) seen.removeFirst()
        val key = code.trimStart('0')
        seen.addLast(key to now)
        val votes = seen.groupingBy { it.first }.eachCount()
        val rival = votes.any { (k, n) -> k != key && n >= 2 }
        if ((votes[key] ?: 0) < need || rival) return null
        seen.clear() // the next code starts from zero
        return code
    }
}

/** Tally for "Arrumar compras": scans of the same barcode within [gapMs] are one physical scan (camera bounce). */
class PutAway(private val gapMs: Long = 1500) {
    private var last = ""
    private var lastAt = 0L
    val known = linkedMapOf<String, Int>()     // item id -> packs scanned
    val added = linkedMapOf<String, Int>()     // item id -> packs added (the rest were already counted)
    fun markAdded(itemId: String) { added[itemId] = (added[itemId] ?: 0) + 1 }
    val unknown = linkedMapOf<String, Int>()   // barcode -> packs
    fun accept(ean: String, now: Long): Boolean {
        // The same pack still in view is one scan, however long it stays there: the window restarts on every sighting.
        if (ean == last && now - lastAt < gapMs) { lastAt = now; return false }
        last = ean; lastAt = now
        return true
    }
    /** Packs scanned so far for this item in this session (1 for the first scan). */
    fun stored(itemId: String): Int { val n = (known[itemId] ?: 0) + 1; known[itemId] = n; return n }
    /** One pack less of this item: it was read by mistake. [wasAdded] = that pack had been added, not just confirmed. */
    fun takeBack(itemId: String, wasAdded: Boolean) {
        fun less(m: MutableMap<String, Int>) { val n = (m[itemId] ?: 0) - 1; if (n > 0) m[itemId] = n else m.remove(itemId) }
        less(known)
        if (wasAdded) less(added)
    }
    fun unknownScan(ean: String) { unknown[ean] = (unknown[ean] ?: 0) + 1 }
    val total get() = known.values.sum() + unknown.values.sum()
}

/* ---------------- price history and suggested minimums ---------------- */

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

/** Suggested minimum: about a week's use (buying the minimum then lasts about a week). */
fun suggestStock(item: Item, now: Long): Int? {
    val w = usePerWeek(item.used, now) ?: return null
    return kotlin.math.ceil(w - 0.05).toInt().coerceAtLeast(1)
}

/**
 * The product with barcode [ean] as [store] sells it: found by barcode where the store's search takes one,
 * otherwise the same brand and thing as [known] (what another store or Open Food Facts said the barcode is).
 */
suspend fun productAt(api: StoreApi, store: String, ean: String, known: Product?, saved: Product? = null): Product? {
    // Already linked to this barcode on the list: that product, with today's price (no name guessing).
    if (saved != null && store !in BARCODE_SEARCH) {
        val fresh = refreshEntry(MarketEntry(mode = Mode.PICK, picks = listOf(saved)), store, api).picks.first()
        return fresh.copy(ean = ean)
    }
    if (store in BARCODE_SEARCH) {
        // Short barcodes (EAN-8) are kept with or without leading zeros, depending on the store.
        val codes = listOf(ean, ean.padStart(13, '0'), ean.trimStart('0')).distinct()
        val hit = codes.firstNotNullOfOrNull { api.search(store, it).firstOrNull() } ?: return null
        // A search that doesn't know the code may answer with something else entirely.
        // The brand is enough: the name may be in another language ("Heinz mayonesa" for "Maionese Heinz").
        val fits = known == null || coreWords(hit.name, hit.brand).any { it in coreWords(known.name, known.brand) } ||
            nameKey(hit.brand).split(" ").any { it.length > 2 && it in nameKey(known.brand).split(" ") }
        return if (fits) hit.copy(ean = ean) else null
    }
    known ?: return null
    val query = (coreWords(known.name, known.brand).take(3) + known.brand).joinToString(" ")
    return sameProduct(known, api.search(store, query))?.copy(ean = ean)
}

/**
 * The product with barcode [ean] at [store], given what other stores call it ([names]): the one already linked on
 * the list, else the first name that finds it. Stores name things differently ("Tapioca Hidratada sem Glúten" at
 * one, "Tapioca Hidratada Branca" at another), so each name gets its turn.
 */
suspend fun productByNames(api: StoreApi, store: String, ean: String, names: List<Product?>, items: List<Item>): Product? {
    val likes = names.filterNotNull().distinctBy { nameKey(it.name + " " + it.brand) }
    likes.firstNotNullOfOrNull { savedAt(items, store, ean, it) }?.let { return productAt(api, store, ean, likes.first(), it) }
    if (likes.isEmpty() || store in BARCODE_SEARCH) return productAt(api, store, ean, likes.firstOrNull())
    return likes.firstNotNullOfOrNull { productAt(api, store, ean, it) }
}

/**
 * The product already on the list at [store] for barcode [ean]: one saved with that barcode, else the one product
 * of the same brand and size chosen there for the item that has the barcode (picked by hand from the store's
 * search, which doesn't show barcodes). Stores without barcode search have no other way to know it for sure.
 */
fun savedAt(items: List<Item>, store: String, ean: String, known: Product?): Product? {
    val code = ean.trimStart('0')
    if (code.isBlank()) return null
    items.forEach { i -> i.products[store]?.picks?.firstOrNull { it.ean.isNotBlank() && it.ean.trimStart('0') == code }?.let { return it } }
    known ?: return null
    val item = findByEan(items, ean, null)?.first ?: return null
    val size = packSize(known.size) ?: packSize(known.name)
    val same = item.products[store]?.picks.orEmpty().filter { p ->
        val ps = packSize(p.size) ?: packSize(p.name)
        nameKey(p.brand) == nameKey(known.brand) && nameKey(known.brand).isNotEmpty() && (size == null || ps == null || ps == size)
    }
    return same.singleOrNull()
}

/** The item's markets once it is also sold at [ids]. None chosen means it shows in every store, and it stays so. */
fun marketsWith(item: Item, ids: List<String>): List<String> =
    if (item.markets.isEmpty()) emptyList() else (item.markets + ids).distinct()

/**
 * Items whose name, learned receipt names or chosen products (name or brand) have every word of [query]: the item
 * called just that first, then names starting with it, then what's on the list and what was bought last.
 */
fun findItems(items: List<Item>, query: String): List<Item> {
    val key = nameKey(query)
    val words = key.split(" ").filter { it.isNotEmpty() }
    if (words.isEmpty()) return items
    return items.filter { item ->
        val text = (listOf(item.nameKey) + item.aliases + item.products.values.flatMap { e -> e.picks.map { nameKey(it.name + " " + it.brand) } }).joinToString(" ")
        words.all { it in text }
    }.sortedWith(
        compareByDescending<Item> { it.nameKey == key }.thenByDescending { it.nameKey.startsWith(key) }
            .thenByDescending { it.onList }.thenByDescending { it.lastBought },
    )
}

/** "1,80 €/kg" */
fun perUnitText(u: PerUnit): String = eur(u.value) + "/" + u.unit

/** "ao kg", "ao litro" or "à unidade", for "Mais barato ao kg". */
fun perUnitPhrase(p: Price?): String = perUnitPhrase(p?.let(::perUnit))
fun perUnitPhrase(u: PerUnit?): String = when (u?.unit) { "L" -> "ao litro"; "un" -> "à unidade"; else -> "ao kg" }
