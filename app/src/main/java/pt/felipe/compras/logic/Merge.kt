package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import kotlin.math.abs
import pt.felipe.compras.data.toMaps

/*
 * One item = one thing at home, whatever the brand or market. "Queijo emmental" can be the Continente brand
 * at Continente and Président at Pingo Doce: both barcodes, both receipts and both counts belong to it.
 */

/** Receipt and label abbreviations, so "QJ EMMENTAL" reads as "queijo emmental". */
private val ABBREV = mapOf(
    "qj" to "queijo", "iog" to "iogurte", "leit" to "leite", "fiamb" to "fiambre", "beb" to "bebida",
    "choc" to "chocolate", "bol" to "bolacha", "detg" to "detergente", "cereal" to "cereais",
    "ral" to "ralado", "fat" to "fatias", "hamb" to "hamburguer", "bov" to "bovino", "fla" to "flamengo",
)

/** Store brands and words that describe the pack, not the thing. */
private val NOISE = setOf(
    "continente", "cnt", "pingo", "doce", "auchan", "polegar", "mercadona", "hacendado", "deliplus", "lidl", "milbona",
    "aldi", "intermarche", "itm", "pd", "selection", "seleccao", "equilibrio", "pack", "emb", "embalagem", "un", "uni", "unid",
    "kg", "g", "gr", "ml", "cl", "l", "lt", "x", "de", "da", "do", "das", "dos", "com", "e", "em", "bio", "pt",
)
private val SIZE = Regex("""^\d+([.,]\d+)?(kg|g|gr|ml|cl|l|lt|un|x\d+)?$""")

private val GLUE = Regex("[./,;:]")
private val LETTER_DIGIT = Regex("""(?<=[a-z])(?=\d)""")
// Every tap redraws the screens, and they compare names against each other: the same texts come back
// thousands of times, so each is worked out once.
private val coreCache = java.util.concurrent.ConcurrentHashMap<Pair<String, String>, List<String>>()

/** The words that say what a product is: abbreviations expanded, sizes, store brands and the [brand] dropped. */
fun coreWords(text: String, brand: String = ""): List<String> {
    coreCache[text to brand]?.let { return it }
    val drop = nameKey(brand).split(" ").filter { it.isNotEmpty() }.toSet()
    // "QJ.RAL.EMME200G" -> "qj ral emme 200g": receipts glue words with dots and sizes to names.
    val spaced = nameKey(text.replace(GLUE, " ")).replace(LETTER_DIGIT, " ")
    val words = spaced.split(" ").asSequence()
        .map { ABBREV[it] ?: it }
        .filter { it.length > 1 && it !in NOISE && it !in drop && !SIZE.matches(it) && it.any(Char::isLetter) }
        .distinct().toList()
    if (coreCache.size > 4000) coreCache.clear()
    coreCache[text to brand] = words
    return words
}

/** A generic item name for a product: "Queijo Emmental Fatias Continente 200g" -> "Queijo emmental fatias". */
fun genericName(productName: String, brand: String = ""): String {
    val w = coreWords(productName, brand).take(3).dropLastWhile { it == "sem" } // "Queijo flamengo sem [lactose]"
    if (w.isEmpty()) return productName.trim()
    return w.joinToString(" ").replaceFirstChar { it.uppercase() }
}

/** How well an item fits a product/receipt name: shared core words; the item's first word must be there. */
fun sameThingScore(item: Item, text: String, brand: String = ""): Double {
    val words = coreWords(text, brand).toSet()
    if (words.isEmpty()) return 0.0
    val own = coreWords(item.name)
    if (own.isEmpty()) return 0.0
    fun has(o: String) = words.any { it == o || (it.length >= 4 && o.startsWith(it)) || (o.length >= 4 && it.startsWith(o)) }
    val textFirst = coreWords(text, brand).first()
    val first = own.first()
    // "Chocolate de leite" is not "Leite com chocolate": two different kinds of thing up front.
    if (textFirst in KINDS && first in KINDS && textFirst != first) return 0.0
    // The kind word ("queijo") may be missing ("Emmental Président"), but then the rest must say what it is.
    val need = if (!has(first) && first in KINDS && own.size > 1) own.drop(1) else own
    if (!has(need.first())) return 0.0
    val s = need.count(::has).toDouble()
    return s / need.size + s * 0.01 // all of the item's words present = 1.0+; more words break ties
}

/** Words that say the kind of thing, not which one. */
private val KINDS = setOf(
    "queijo", "leite", "iogurte", "pao", "fiambre", "presunto", "molho", "sumo", "agua", "cafe", "cha", "bolacha", "massa", "arroz",
    "chocolate", "manteiga", "nata", "cereais", "detergente", "gel", "champo", "bebida", "creme", "farinha", "azeite", "oleo",
)

/** The existing item a product most likely is (another brand of the same thing), when the fit is clear. */
fun likelySameItem(items: List<Item>, text: String, brand: String = ""): Item? =
    items.map { it to sameThingScore(it, text, brand) }.filter { it.second >= 0.99 }
        .maxWithOrNull(compareBy<Pair<Item, Double>> { it.second }.thenBy { it.first.stock != null })?.first

/** Pairs of items you track at home that look like the same thing under two names (to offer merging). */
fun lookAlikes(items: List<Item>): List<Pair<Item, Item>> {
    val tracked = items.filter { it.stock != null }
    val out = mutableListOf<Pair<Item, Item>>()
    for (i in tracked.indices) for (j in i + 1 until tracked.size) {
        val a = tracked[i]; val b = tracked[j]
        val ab = sameThingScore(a, b.name) >= 0.99
        val ba = sameThingScore(b, a.name) >= 0.99
        // Keep the one with the shorter (more generic) name.
        if (ab || ba) out += if (coreWords(a.name).size <= coreWords(b.name).size) a to b else b to a
    }
    return out
}

/** One market's entry after merging: chosen products from both; "the cheapest" is kept if [a] had it. */
private fun mergeEntry(a: MarketEntry?, b: MarketEntry?): MarketEntry? {
    if (a == null) return b
    if (b == null) return a
    if (a.mode == Mode.CHEAPEST) return a
    if (b.mode == Mode.CHEAPEST && a.picks.isEmpty()) return b
    val picks = (a.picks + b.picks).distinctBy { it.id.ifBlank { it.name } }
    val typed = if (a.manual != null) a else b // the price and what it buys go together
    return a.copy(picks = picks, manual = typed.manual, size = typed.size, checkedAt = minOf(a.checkedAt, b.checkedAt))
}

/**
 * The fields of [keep] after taking in [other]: counts add up, the higher minimum stays, and every brand,
 * barcode, receipt name and price point of [other] now belongs to [keep]. [other] is then deleted.
 */
fun mergeFields(keep: Item, other: Item): Map<String, Any?> {
    val stock = if (keep.stock == null && other.stock == null) null else (keep.stock ?: 0) + (other.stock ?: 0)
    val markets = (keep.products.keys + other.products.keys).distinct()
    val products = markets.associateWith { mergeEntry(keep.products[it], other.products[it])!! }
    val aliases = (keep.aliases + other.aliases + other.nameKey).distinct().filter { it != keep.nameKey }.takeLast(30)
    val eans = (keep.eans + other.eans).distinct()
    val boughtRecently = maxOf(keep.lastBought, other.lastBought)
    return mapOf(
        "stock" to stock,
        "minStock" to maxOf(keep.minStock, other.minStock),
        "markets" to (keep.markets + other.markets).distinct(),
        "products" to products.mapValues { it.value.toMap() },
        "eans" to eans,
        "aliases" to aliases,
        "used" to (keep.used + other.used).sorted().takeLast(40),
        "history" to (keep.history + other.history).sortedBy { it.at }.takeLast(60).map { mapOf("m" to it.market, "t" to it.at, "p" to it.price) },
        "onList" to (keep.onList || other.onList),
        "inCart" to (if (keep.onList) keep.inCart else other.inCart),
        "lastBought" to boughtRecently,
        // Packs counted by the latest purchase, so a receipt or put-away later doesn't add them twice.
        "lastBoughtQty" to listOf(keep, other).filter { boughtRecently - it.lastBought < 24 * 3600_000L }.sumOf { it.lastBoughtQty },
        "lastBoughtBy" to (if (keep.lastBought >= other.lastBought) keep else other).lastBoughtBy,
        "bought" to (keep.bought + other.bought).sortedBy { it.at }.takeLast(60).toMaps(),
        "snoozed" to false,
        "note" to listOf(keep.note, other.note).filter { it.isNotBlank() }.distinct().joinToString(" · "),
    )
}

/** Pack size in g, ml or units from "200 g", "0,2kg", "6x1L" (null when the text has none). */
fun packSize(text: String): Pair<Double, String>? {
    val m = Regex("""(?:(\d+)\s?x\s?)?(\d+(?:[.,]\d+)?)\s?(kg|gr|g|ml|cl|lt|l|un)\b""", RegexOption.IGNORE_CASE).find(text) ?: return null
    val n = (m.groupValues[1].toIntOrNull() ?: 1) * m.groupValues[2].replace(',', '.').toDouble()
    return when (m.groupValues[3].lowercase()) {
        "kg" -> n * 1000 to "g"
        "g", "gr" -> n to "g"
        "l", "lt" -> n * 1000 to "ml"
        "cl" -> n * 10 to "ml"
        "ml" -> n to "ml"
        else -> n to "un"
    }
}

/**
 * [known] among another store's search [results]: the same brand, the same describing words and, when both
 * say it, the same pack size. Store-brand products therefore only match in their own store. Strict on purpose:
 * a product left unassigned costs a tap, a wrong one shows the wrong price.
 */
fun sameProduct(known: Product, results: List<Product>): Product? {
    val brand = nameKey(known.brand)
    val words = coreWords(known.name, known.brand).toSet()
    if (brand.isEmpty() || words.isEmpty()) return null
    val size = packSize(known.size) ?: packSize(known.name)
    return results.mapNotNull { r ->
        if (nameKey(r.brand) != brand && !" ${nameKey(r.name)} ".contains(" $brand ")) return@mapNotNull null
        val other = coreWords(r.name, known.brand).toSet()
        val overlap = words.intersect(other).size.toDouble() / words.union(other).size
        val rs = packSize(r.size) ?: packSize(r.name)
        val sized = size != null && rs != null
        if (sized && (size!!.second != rs!!.second || abs(size.first - rs.first) > size.first * 0.02)) return@mapNotNull null
        // One describing word of difference ("com aveia") is another product, even at the same size.
        if (overlap >= 0.8 || (sized && shorterName(known.name, words, other))) r to overlap else null
    }.maxByOrNull { it.second }?.first
}

/** Words whose absence makes another product: the variety, the diet version or the flavour. */
private val VARIANT = setOf(
    "light", "zero", "magro", "magra", "meio", "gordo", "gorda", "integral", "lactose", "acucar", "sal", "descafeinado",
    "diet", "proteina", "proteico", "vegan", "vegetal", "mini", "maxi", "extra", "duplo", "picante", "fumado", "kids", "bebe",
    "morango", "chocolate", "baunilha", "limao", "laranja", "ananas", "banana", "frutos", "coco", "mel", "canela", "caramelo",
    "cafe", "menta", "framboesa", "pessego", "maca", "manga", "frango", "atum", "tomate", "alho", "cebola", "queijo", "fiambre",
)

/**
 * The other store's name is the same name with one plain word left out: "Tapioca Hidratada" for "Tapioca
 * Hidratada Branca" (same brand and size, checked by the caller). Not when the word is a variety or flavour, or
 * comes after "com"/"sem": "Esparguete Integral" is not "Esparguete Integral com Aveia".
 */
private fun shorterName(name: String, words: Set<String>, other: Set<String>): Boolean {
    if (other.size < 2 || !words.containsAll(other)) return false
    val missing = (words - other).singleOrNull() ?: return false
    if (missing in VARIANT) return false
    val tokens = nameKey(name.replace(GLUE, " ")).split(" ").map { ABBREV[it] ?: it }
    val at = tokens.indexOf(missing)
    return at <= 0 || tokens[at - 1] !in setOf("com", "sem", "c", "s")
}
