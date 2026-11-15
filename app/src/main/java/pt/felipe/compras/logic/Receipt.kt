package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.nameKey
import kotlin.math.round

/** One product line on a receipt. [qty] = packs (weighed items count as 1). [price] = line total. */
/** [weighed] = sold by weight: [price] is that bag's price, not a pack price to remember. */
data class ReceiptLine(val text: String, val qty: Int, val price: Double, val unitPrice: Double, val weighed: Boolean = false)

/** [subtotal] = before card/coupon discounts (what Cartão Continente lists as the purchase value). */
data class Receipt(val store: String?, val total: Double?, val lines: List<ReceiptLine>, val subtotal: Double? = null)

/** Tells one receipt from another: the same store, lines and total read again give the same key. */
fun receiptKey(r: Receipt): String = "r:" + (listOf(r.store, r.total) + r.lines.map { "${it.text}|${it.qty}|${it.price}" }).hashCode()

private val PRICE_END = Regex("""(-?\d{1,4}[.,]\d{2})\s*(?:€|EUR)?\s*[A-Z]?\s*%?\s*$""")
private val QTY = Regex("""^\s*(\d+(?:[.,]\d+)?)\s*(un|uni|kg|g)?\s*[xX×*]\s*(\d{1,4}[.,]\d{2})""", RegexOption.IGNORE_CASE)
private val SKIP = listOf(
    "total", "subtotal", "iva", "multibanco", "mb way", "numerario", "troco", "nif", "contribuinte", "atcud", "fatura",
    "factura", "talao", "cartao", "saldo", "acumulado", "pagamento", "visa", "mastercard", "obrigado", "taxa", "base",
    "data", "hora", "operador", "caixa", "loja", "morada", "tel", "www", "processado", "documento", "original",
    "a transportar", "transporte", "artigos", "n.º", "vale", "cupao", "cupoes",
)
/** VAT class printed before a product: "(C) ", "C) ", "NS ". */
private val VAT_MARK = Regex("""^(?:\(?[A-Z]\)|NS)\s+""")
/** Auchan prints each product's tax class first: "I2 KAPUZINER WEISS" (OCR often reads the I as 1 or l). */
private val AUCHAN_CODE = Regex("""^[I1l|][0-9]\s+""")
private val DISCOUNT = listOf("desconto", "poupanca", "promocao", "oferta", "desc ")
private val STORES = listOf(
    "continente" to listOf("continente", "modelo continente", "sonae"),
    "pingodoce" to listOf("pingo doce", "pingodoce"),
    "auchan" to listOf("auchan", "uchan", "jumbo"),
    "mercadona" to listOf("mercadona"),
    "intermarche" to listOf("intermarche", "itmp"),
    "wells" to listOf("wells"),
    "lidl" to listOf("lidl"),
    "aldi" to listOf("aldi"),
)

/** The store's name or company line at the top ("PINGO DOCE - DISTRIBUICAO ALIMENTAR SA"), never a product. */
private fun isHeader(k: String): Boolean =
    STORES.any { (_, keys) -> keys.any { k.contains(it) } } ||
        listOf("distribuicao", "hipermercados", "supermercados", "unipessoal").any { k.contains(it) } ||
        Regex("""\b(sa|lda|s a)$""").containsMatchIn(k)

/** Card payment rows, printed after the total with the same amount. */
private val CARD = listOf("visa", "mastercard", "maestro", "multibanco", "mb way", "cartao bancario", "cartao de credito", "cartao de debito", "tpa")
private val BARE_PRICE = Regex("""^\s*(\d{1,4}[.,]\d{2})\s*(?:€|EUR)?\s*$""")
private val TOTAL_AMOUNT = Regex("""(?<![\p{L}\d)(])(\d{1,4}[.,]\d{2})\s*(?:€|EUR)?\s*$""")

/**
 * "3  2.39  7.17" is "3 X 2,39 = 7,17" with the X lost. Three packs of 2,39 is the reliable part: a misread
 * total ("1.17") is dropped and worked out again.
 */
private fun qtyWithoutX(row: String): String {
    val m = Regex("""^(\d{1,2})\s+(\d{1,4}[.,]\d{2})\s+(\d{1,4}[.,]\d{2})$""").find(row) ?: return row
    val (n, unit, line) = m.destructured
    val agrees = kotlin.math.abs(n.toInt() * num(unit) - num(line)) <= 0.011
    return if (agrees) "$n X $unit  $line" else "$n X $unit"
}

private val DATE = Regex("""\d{1,2}[/-]\d{1,2}[/-]\d{2,4}""")

private fun num(s: String) = s.replace(',', '.').toDouble()
private fun r2(d: Double) = round(d * 100) / 100

/**
 * Reads receipt text (one printed row per line, as OCR or a web page gives it) into product lines.
 * Handles "2 X 0,89" quantity rows, weighed items, discounts and skips totals, taxes and payment rows.
 * A discount row takes its amount off the line above, unless the receipt's own total shows the printed prices
 * already had it taken off (Continente prints "POUPANCA 1,00" under a price that is already the reduced one).
 */
fun parseReceipt(rows: List<String>): Receipt {
    val clean = rows.map {
        it.replace('\t', ' ')
            .replace(Regex("""(\d)\s*([.,])\s+(\d{2})(?!\d)"""), "$1$2$3") // OCR reads "0,89" as "0, 89"
            .replace(Regex("""(?i)\bEur\s*(?=-?\d)"""), "") // Intermarché: "FANTA UVA ZER 1.5L Eur0,99 B"
            .replace(Regex("""^\*+\s*"""), "") // "*GULO POLP TOMA" (marked items)
            .replace(Regex("\\s{2,}"), "  ").trim()
            .let(::qtyWithoutX)
    }.filter { it.isNotEmpty() }
    val head = clean.take(8).joinToString(" ").let(::nameKey)
    // The store from the top rows; otherwise anywhere (Intermarché stores print their company name on top,
    // and their own-brand products start with "ITM").
    val all = " " + clean.joinToString(" ").let(::nameKey) + " "
    val store = STORES.firstOrNull { (_, keys) -> keys.any { head.contains(it) } }?.first
        ?: STORES.firstOrNull { (_, keys) -> keys.any { all.contains(" $it ") } }?.first
        ?: if (clean.any { nameKey(it).startsWith("itm ") || it.contains("Art., COM TOTAL DE") }) "intermarche" else null
    var total: Double? = null
    val out = mutableListOf<ReceiptLine>()
    var subtotal: Double? = null
    var ended = false // after SUBTOTAL/TOTAL only payment, card and tax rows follow
    var pendingQty: Pair<Int, Double>? = null // a quantity row printed above its product
    var pendingName: String? = null // a product row whose "N X price total" comes on the next row
    val taken = mutableMapOf<Int, Double>() // line -> what unsigned discount rows took off it
    var totalNext = false // a TOTAL row whose amount the camera put on the row below
    val paid = mutableListOf<Double>() // amounts on TOTAL and card-payment rows: the one that was paid is among them
    val alt = mutableMapOf<Int, Double>() // line -> packs x unit price, when the printed line total disagrees
    var deposits = 0.0 // bottle deposits are charged but are not product lines
    val unpriced = mutableListOf<String>() // Auchan product rows whose price the camera missed

    for (row in clean) {
        val k = nameKey(row)
        val price = PRICE_END.find(row)?.groupValues?.get(1)?.let(::num)
        if (k.startsWith("subtotal")) { if (price != null && subtotal == null) subtotal = price; ended = true; continue }
        if (totalNext) { totalNext = false; if (BARE_PRICE.matches(row)) { paid += num(BARE_PRICE.find(row)!!.groupValues[1]); continue } }
        // "3ToTAL PAGO", "T0TAL": the camera glues stray digits to the word and reads O as zero.
        val kt = k.replace(Regex("^[0-9 ]+"), "").replace('0', 'o')
        if (kt.startsWith("total") || k.contains(" total ") || kt.startsWith("a pagar")) {
            // The amount must stand on its own: ")i0,46" is a misread 10,46, not 0,46.
            val amount = TOTAL_AMOUNT.find(row)?.groupValues?.get(1)?.let(::num)
            if (amount != null) paid += amount else if (!ended) totalNext = true
            ended = true; continue
        }
        // A card payment row ends the products and carries what was paid, even when the TOTAL row is unreadable.
        if (CARD.any { kt.startsWith(it) }) {
            val amount = TOTAL_AMOUNT.find(row)?.groupValues?.get(1)?.let(::num)
            if (amount != null) { paid += amount; ended = true; continue }
        }
        if (ended) continue
        if (price != null && (price < 0 || DISCOUNT.any { k.startsWith(it) })) {
            val last = out.lastOrNull() ?: continue
            if (price > 0) taken[out.lastIndex] = (taken[out.lastIndex] ?: 0.0) + price
            alt.remove(out.lastIndex) // packs x price no longer describes a discounted line
            val p = r2(last.price - kotlin.math.abs(price))
            out[out.lastIndex] = last.copy(price = p, unitPrice = r2(p / last.qty))
            continue
        }
        if (SKIP.any { k.startsWith(it) || k.contains(" $it ") }) continue
        if (k.contains("deposito") && price != null) { deposits += price; continue }

        // A product with its quantity and price on the next row: "(C)  KETCHUP NATURAL CONTINENTE 560G" (Continente),
        // "LEITE MEIO GORDO PD 1L" (Pingo Doce). Only kept if a "N X price" row comes next.
        if (price == null && !row.endsWith(":") && QTY.find(row) == null && !DATE.containsMatchIn(row) &&
            (VAT_MARK.containsMatchIn(row) || !isHeader(k))) {
            pendingName = VAT_MARK.replace(row, "").trim().takeIf { it.count(Char::isLetter) >= 3 }
            // Auchan prints name and price on one row, so a coded row without a price lost it to the camera.
            if (store == "auchan" && AUCHAN_CODE.containsMatchIn(row))
                AUCHAN_CODE.replace(row, "").trim().takeIf { it.count(Char::isLetter) >= 3 }?.let { unpriced += it; pendingName = it }
            continue
        }

        val q = QTY.find(row)
        if (q != null) {
            val unit = q.groupValues[2].lowercase()
            val n = num(q.groupValues[1])
            val weighed = unit == "kg" || unit == "g" || n % 1.0 != 0.0
            val packs = if (weighed) 1 else n.toInt().coerceIn(1, 99)
            val name = row.substring(q.range.last + 1).let { PRICE_END.replace(it, "") }.replace(Regex("""(?i)euro?\s*(/\s*kg)?"""), "").trim()
            // A price at the end only counts as the line total if it comes after "N x unit".
            val endPrice = PRICE_END.find(row)?.takeIf { it.range.first > q.range.last }?.groupValues?.get(1)?.let(::num)
            val computed = r2(n * num(q.groupValues[3]))
            val lineTotal = endPrice ?: computed
            // Printed total and packs x price disagree: one of them was misread. Keep the printed one; the
            // receipt's own total decides below.
            val other = computed.takeIf { endPrice != null && kotlin.math.abs(endPrice - computed) > 0.02 }
            if (name.count(Char::isLetter) >= 3) {
                out += ReceiptLine(name.trim(), packs, lineTotal, r2(lineTotal / packs), weighed); pendingName = null
                other?.let { alt[out.lastIndex] = it }; continue
            }
            val pn = pendingName
            if (pn != null) {
                pendingName = null
                unpriced.remove(pn)
                if (!nameKey(pn).contains("deposito")) { out += ReceiptLine(pn, packs, lineTotal, r2(lineTotal / packs), weighed); other?.let { alt[out.lastIndex] = it } }
                else deposits += lineTotal
                continue
            }
            // Quantity row on its own: belongs to the product above (common), or the one below.
            val last = out.lastOrNull()
            if (last != null && pendingQty == null && (last.qty == 1)) {
                out[out.lastIndex] = last.copy(qty = packs, price = lineTotal, unitPrice = r2(lineTotal / packs), weighed = weighed)
                other?.let { alt[out.lastIndex] = it }
            }
            else pendingQty = packs to lineTotal
            continue
        }
        if (price == null) continue
        var name = PRICE_END.replace(row, "").trim()
        name = VAT_MARK.replace(name, "").replace(Regex("""\s+[A-Z]$"""), "").trim()
        if (store == "auchan") name = AUCHAN_CODE.replace(name, "")
        if (name.count(Char::isLetter) < 3) continue
        val packs = pendingQty?.first ?: 1
        val lineTotal = price
        pendingQty = null
        pendingName = null
        out += ReceiptLine(name, packs, lineTotal, r2(lineTotal / packs))
    }
    // What was paid: the amount printed most often on the TOTAL and card rows (a misread copy loses to the
    // others; the VAT table's smaller TOTAL loses too), preferring one the lines add up to; on a tie, the first.
    val lineSum = out.sumOf { it.price } + deposits
    total = paid.distinct().maxByOrNull { c ->
        paid.count { kotlin.math.abs(it - c) < 0.005 } + (if (kotlin.math.abs(lineSum - c) <= 0.015) 2 else 0) - paid.indexOf(c) * 0.001
    }
    // The receipt checks itself: if the printed prices add up to its total only with the discounts left in,
    // those rows were for information and the printed prices are what was paid.
    val due = subtotal ?: total
    if (due != null && taken.isNotEmpty()) {
        val net = out.sumOf { it.price } + deposits
        if (kotlin.math.abs(net - due) > 0.015 && kotlin.math.abs(net + taken.values.sum() - due) <= 0.015) {
            for ((i, off) in taken) { val l = out[i]; val p = r2(l.price + off); out[i] = l.copy(price = p, unitPrice = r2(p / l.qty)) }
        }
    }
    // A line whose printed total disagreed with packs x price: the reading that makes the receipt add up wins.
    if (due != null && kotlin.math.abs(out.sumOf { it.price } + deposits - due) > 0.015) {
        val fix = alt.entries.firstOrNull { (i, a) -> kotlin.math.abs(out.sumOf { it.price } - out[i].price + a + deposits - due) <= 0.015 }
        fix?.let { (i, a) -> out[i] = out[i].copy(price = a, unitPrice = r2(a / out[i].qty)) }
    }
    // One product lost its price: the receipt's total tells what it was.
    if (unpriced.size == 1 && due != null) {
        val rest = r2(due - out.sumOf { it.price } - deposits)
        if (rest > 0.0 && rest < due) out += ReceiptLine(unpriced[0], 1, rest, rest)
    }
    return Receipt(store, total, mergeRepeats(out), subtotal)
}

/** The same product scanned several times (Intermarché prints one row per pack) becomes one line with its count. */
private fun mergeRepeats(lines: List<ReceiptLine>): List<ReceiptLine> {
    val out = mutableListOf<ReceiptLine>()
    for (l in lines) {
        val i = out.indexOfFirst { it.text == l.text && kotlin.math.abs(it.unitPrice - l.unitPrice) < 0.005 }
        if (i < 0) out += l
        else out[i] = out[i].copy(qty = out[i].qty + l.qty, price = r2(out[i].price + l.price))
    }
    return out
}

/** True when page text looks like an invoice/receipt (a total plus invoice markers), not a shop page full of prices. */
fun looksLikeReceipt(rows: List<String>, r: Receipt): Boolean {
    if (r.total == null || r.lines.isEmpty() || r.lines.size > 80) return false
    val k = nameKey(rows.joinToString(" "))
    return listOf("fatura", "factura", "nif", "atcud", "iva", "talao").count { k.contains(it) } >= 2
}

/** How a receipt line was matched to an item. */
enum class Match { LEARNED, GUESS, NONE }

/** [tick] = applied unless you untick it; a guess outside the cart you just bought is only suggested. */
data class Matched(val line: ReceiptLine, val item: Item?, val how: Match, val tick: Boolean = how != Match.NONE)

/**
 * Which item each receipt line is. [open] = items just bought and not yet confirmed by a receipt (item id to packs):
 * what you ticked or scanned in the shop is surer than a name read off the receipt, so those come first.
 * Then learned receipt names (exact), then the item sharing the most words; otherwise unknown.
 */
fun matchReceipt(r: Receipt, items: List<Item>, open: Map<String, Int> = emptyMap()): List<Matched> {
    // Each item's own words are worked out once, not once per receipt line.
    val known = items.map { item ->
        val own = (item.nameKey.split(" ") + item.products.values.flatMap { e -> e.picks.flatMap { nameKey(it.name).split(" ") } })
            .filter { it.length >= 3 }.toSet()
        Triple(item, own, item.nameKey.split(" ").first())
    }
    val keys = r.lines.map { nameKey(it.text) }
    val words = r.lines.map { line -> coreWords(line.text).filter { it.length >= 3 }.toSet() }
    val out = arrayOfNulls<Matched>(r.lines.size)
    val left = open.toMutableMap() // packs of each cart item not yet given to a line
    fun give(i: Int, item: Item, how: Match) {
        val n = left[item.id] ?: 0
        out[i] = Matched(r.lines[i], item, how, tick = n > 0)
        left[item.id] = n - r.lines[i].qty
    }
    // 1. A learned name of something in the cart.
    for (i in r.lines.indices) items.firstOrNull { it.id in open && keys[i] in it.aliases }?.let { out[i] = Matched(r.lines[i], it, Match.LEARNED); left[it.id] = (left[it.id] ?: 0) - r.lines[i].qty }
    // 2. The cart item sharing the most words, surest pairs first. Being in the cart stands in for the first-word
    //    check ("BOL PEQ CER LEIT" is the "Biscoito cereais e leite" you scanned); past its packs it is only suggested.
    val inCart = known.filter { it.first.id in open }
    val pairs = r.lines.indices.filter { out[it] == null }.flatMap { i -> inCart.map { (item, own, _) -> Triple(i, item, rawScore(own, words[i])) } }
        .filter { it.third >= 1.0 }.sortedByDescending { it.third }
    for ((i, item, _) in pairs) if (out[i] == null && (left[item.id] ?: 0) > 0) give(i, item, Match.GUESS)
    for ((i, item, _) in pairs) if (out[i] == null) give(i, item, Match.GUESS)
    // 3. Learned names, then the best guess, among everything; a guess is only ticked when no cart is waiting for its receipt.
    return r.lines.indices.map { i ->
        out[i] ?: items.firstOrNull { keys[i] in it.aliases }?.let { Matched(r.lines[i], it, Match.LEARNED) }
        ?: known.map { (item, own, first) -> item to score(own, first, words[i]) }.filter { it.second > 0 }.maxByOrNull { it.second }
            ?.takeIf { it.second >= 1.0 }?.let { Matched(r.lines[i], it.first, Match.GUESS, tick = open.isEmpty()) }
        ?: Matched(r.lines[i], null, Match.NONE)
    }
}

/** Words of the line found among the item's own (receipts abbreviate: "IOG" ~ "iogurte", "LEIT" ~ "leite"). */
private fun rawScore(own: Set<String>, words: Set<String>): Double {
    var s = 0.0
    for (w in words) for (o in own) {
        if (w == o) { s += 1.0; break }
        if (w.length >= 3 && o.startsWith(w)) { s += 0.75; break }
    }
    return s
}

private fun score(own: Set<String>, first: String, words: Set<String>): Double {
    val s = rawScore(own, words)
    // The item's own first word must be there, or the guess is too loose ("leite" in "chocolate de leite").
    return if (words.any { it == first || (it.length >= 3 && first.startsWith(it)) }) s else s * 0.4
}
