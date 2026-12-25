package pt.felipe.compras.data

/** A supermarket. `online` = prices can be fetched automatically. */
data class Market(
    val id: String,
    val name: String,
    val short: String,
    val color: Long,
    val online: Boolean,
)

/** One product as listed by a store (search result or a chosen product). */
data class Product(
    val id: String,
    val name: String,
    val brand: String = "",
    val size: String = "",
    val price: Double? = null,
    val promo: Boolean = false,
    val unitPrice: Double? = null,
    val unit: String? = null,
    val url: String = "",
    val image: String = "",
    val available: Boolean = true,
    /** Pack size in kg/L/un, derived once so €/unit can be recomputed when the price changes. */
    val qty: Double? = null,
    /** EAN barcode, when known (from the store page or a scan). */
    val ean: String = "",
)

enum class Mode { PICK, CHEAPEST }

/** What the item means at one market: chosen products, or "the cheapest for a term", plus a manual price. */
data class MarketEntry(
    val mode: Mode = Mode.PICK,
    val picks: List<Product> = emptyList(),
    val term: String = "",
    val filter: String = "",
    val best: Product? = null,
    val manual: Double? = null,
    /** What [manual] buys, so it can be compared by kilo: a pack size ("200 g"), or the price per [unit] on the shelf label. */
    val size: String = "",
    val unitPrice: Double? = null,
    val unit: String? = null,
    val checkedAt: Long = 0,
)

data class Item(
    val id: String,
    val name: String,
    val nameKey: String,
    val category: String = "Outros",
    val note: String = "",
    val qty: String = "",
    val markets: List<String> = emptyList(),
    val preferred: String? = null,
    val products: Map<String, MarketEntry> = emptyMap(),
    val onList: Boolean = false,
    val inCart: Boolean = false,
    val cartAt: Long = 0,
    val addedAt: Long = 0,
    val lastBought: Long = 0,
    val updatedAt: Long = 0,
    /** Packs at home; null = not tracked at home. */
    val stock: Int? = null,
    /** Below this the item goes on the list by itself (0 = no minimum). */
    val minStock: Int = 0,
    /** Packs in the cart (0 = the planned quantity). */
    val cartQty: Int = 0,
    /** Put on the list by the stock rule (shows why). */
    val autoAdded: Boolean = false,
    /** Taken off the list by hand while low: don't re-add until the count changes. */
    val snoozed: Boolean = false,
    /** Barcodes linked to this item at home (any brand), besides those of the products chosen per market. */
    val eans: List<String> = emptyList(),
    /** Receipt names learned for this item (nameKey form), so receipts match it next time. */
    val aliases: List<String> = emptyList(),
    /** Packs bought at the last "Terminar compras" (a receipt read later only adds the difference). */
    val lastBoughtQty: Int = 0,
    /** What counted those packs: "cart" (Terminar compras), "scan" (Arrumar compras) or a receipt's key ("r:…"). */
    val lastBoughtBy: String = "",
    /** When a pack was used up (newest last, capped), for suggested minimums. */
    val used: List<Long> = emptyList(),
    /** Prices seen over time, per market (newest last, capped). */
    val history: List<PricePoint> = emptyList(),
    /** Purchases of this item, oldest first (capped): for the item's history, spending per month and receipts. */
    val bought: List<Purchase> = emptyList(),
)

data class PricePoint(val market: String, val at: Long, val price: Double)

/**
 * [market] = "" when not known. [price] = paid per pack, when known.
 * [by] = "cart" (Terminar compras), "scan" (Arrumar compras) or the key of the receipt that confirmed it ("r:…").
 */
data class Purchase(val at: Long, val market: String, val qty: Int, val price: Double?, val by: String)

fun List<Purchase>.toMaps(): List<Map<String, Any?>> = map { mapOf("t" to it.at, "m" to it.market, "q" to it.qty, "p" to it.price, "b" to it.by) }

data class ListMeta(
    val name: String = "Lista de compras",
    val markets: List<Market> = Seed.MARKETS,
    /** Google accounts allowed to open the list (lower-case addresses). Empty = anyone with the code. */
    val members: List<String> = emptyList(),
)

/* ---------- Firestore map conversion (schema shared with the database) ---------- */

private fun Any?.dbl(): Double? = (this as? Number)?.toDouble()
private fun Any?.lng(): Long = (this as? Number)?.toLong() ?: 0L
private fun Any?.str(): String = this as? String ?: ""
private fun Any?.bool(): Boolean = this as? Boolean ?: false

fun Product.toMap(): Map<String, Any?> = mapOf(
    "id" to id, "name" to name, "brand" to brand, "size" to size, "price" to price, "promo" to promo,
    "unitPrice" to unitPrice, "unit" to unit, "url" to url, "image" to image, "available" to available, "qty" to qty, "ean" to ean,
)

fun productFrom(m: Map<*, *>): Product = Product(
    id = m["id"].str(), name = m["name"].str(), brand = m["brand"].str(), size = m["size"].str(),
    price = m["price"].dbl(), promo = m["promo"].bool(), unitPrice = m["unitPrice"].dbl(),
    unit = m["unit"] as? String, url = m["url"].str(), image = m["image"].str(),
    available = (m["available"] as? Boolean) ?: true, qty = m["qty"].dbl(), ean = m["ean"].str(),
)

fun MarketEntry.toMap(): Map<String, Any?> = mapOf(
    "mode" to if (mode == Mode.CHEAPEST) "cheapest" else "pick",
    "picks" to picks.map { it.toMap() }, "term" to term, "filter" to filter,
    "best" to best?.toMap(), "manual" to manual, "size" to size, "unitPrice" to unitPrice, "unit" to unit, "checkedAt" to checkedAt,
)

fun entryFrom(m: Map<*, *>): MarketEntry = MarketEntry(
    mode = if (m["mode"] == "cheapest") Mode.CHEAPEST else Mode.PICK,
    picks = (m["picks"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(::productFrom) } ?: emptyList(),
    term = m["term"].str(), filter = m["filter"].str(),
    best = (m["best"] as? Map<*, *>)?.let(::productFrom),
    manual = m["manual"].dbl(), size = m["size"].str(), unitPrice = m["unitPrice"].dbl(), unit = m["unit"] as? String, checkedAt = m["checkedAt"].lng(),
)

fun Item.toMap(): Map<String, Any?> = mapOf(
    "name" to name, "nameKey" to nameKey, "category" to category, "note" to note, "qty" to qty,
    "markets" to markets, "preferred" to preferred,
    "products" to products.mapValues { it.value.toMap() },
    "onList" to onList, "inCart" to inCart, "cartAt" to cartAt, "addedAt" to addedAt,
    "lastBought" to lastBought, "updatedAt" to updatedAt,
    "stock" to stock, "minStock" to minStock, "cartQty" to cartQty,
    "autoAdded" to autoAdded, "snoozed" to snoozed, "eans" to eans,
    "aliases" to aliases, "lastBoughtQty" to lastBoughtQty, "lastBoughtBy" to lastBoughtBy, "used" to used,
    "history" to history.map { mapOf("m" to it.market, "t" to it.at, "p" to it.price) },
    "bought" to bought.toMaps(),
)

fun itemFrom(id: String, m: Map<String, Any?>): Item = Item(
    id = id, name = m["name"].str(), nameKey = m["nameKey"].str().ifEmpty { nameKey(m["name"].str()) },
    category = m["category"].str().ifEmpty { "Outros" }, note = m["note"].str(), qty = m["qty"].str(),
    markets = (m["markets"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
    preferred = m["preferred"] as? String,
    products = (m["products"] as? Map<*, *>)?.entries
        ?.mapNotNull { (k, v) -> if (k is String && v is Map<*, *>) k to entryFrom(v) else null }?.toMap() ?: emptyMap(),
    onList = m["onList"].bool(), inCart = m["inCart"].bool(), cartAt = m["cartAt"].lng(),
    addedAt = m["addedAt"].lng(), lastBought = m["lastBought"].lng(), updatedAt = m["updatedAt"].lng(),
    stock = (m["stock"] as? Number)?.toInt()?.coerceAtLeast(0), minStock = m["minStock"].lng().toInt(),
    cartQty = m["cartQty"].lng().toInt(), autoAdded = m["autoAdded"].bool(), snoozed = m["snoozed"].bool(),
    eans = (m["eans"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
    aliases = (m["aliases"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
    lastBoughtQty = m["lastBoughtQty"].lng().toInt(),
    lastBoughtBy = m["lastBoughtBy"] as? String ?: "",
    used = (m["used"] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() } ?: emptyList(),
    history = (m["history"] as? List<*>)?.mapNotNull { h ->
        (h as? Map<*, *>)?.let { x -> val p = x["p"].dbl() ?: return@let null; PricePoint(x["m"].str(), x["t"].lng(), p) }
    } ?: emptyList(),
    bought = (m["bought"] as? List<*>)?.mapNotNull { b ->
        (b as? Map<*, *>)?.let { x -> Purchase(x["t"].lng(), x["m"].str(), x["q"].lng().toInt(), x["p"].dbl(), x["b"].str()) }
    } ?: emptyList(),
)

fun Market.toMap(): Map<String, Any?> =
    mapOf("id" to id, "name" to name, "short" to short, "color" to String.format("#%06X", color and 0xFFFFFF), "online" to online)

fun marketFrom(m: Map<*, *>): Market? {
    val id = m["id"] as? String ?: return null
    val hex = (m["color"] as? String)?.removePrefix("#")?.toLongOrNull(16) ?: 0x3A4A5C
    return Market(id, m["name"].str(), m["short"].str(), 0xFF000000 or hex, m["online"].bool())
}

fun metaFrom(m: Map<String, Any?>?): ListMeta {
    if (m == null) return ListMeta()
    val markets = (m["markets"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(::marketFrom) }
    return ListMeta(
        name = m["name"].str().ifEmpty { "Lista de compras" }, markets = markets ?: Seed.MARKETS,
        members = (m["members"] as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
    )
}

private val MARKS = Regex("\\p{Mn}+")
private val NOT_WORD = Regex("[^a-z0-9]+")

/** Lower-case, accents removed, punctuation to spaces: "  Açúcar " == "acucar". */
fun nameKey(name: String): String =
    java.text.Normalizer.normalize(name, java.text.Normalizer.Form.NFD)
        .replace(MARKS, "")
        .lowercase()
        .replace(NOT_WORD, " ")
        .trim()
