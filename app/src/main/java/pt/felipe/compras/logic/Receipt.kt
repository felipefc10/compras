package pt.felipe.compras.logic

import pt.felipe.compras.data.Item
import pt.felipe.compras.data.nameKey
import kotlin.math.round

/** One product line on a receipt. [qty] = packs (weighed items count as 1). [price] = line total. */
/** [weighed] = sold by weight: [price] is that bag's price, not a pack price to remember; [perKg] is the printed €/kg. */
data class ReceiptLine(val text: String, val qty: Int, val price: Double, val unitPrice: Double, val weighed: Boolean = false, val perKg: Double? = null)

/**
 * [subtotal] = before card/coupon discounts (what Cartão Continente lists as the purchase value).
 * [deposits] = bottle deposits: paid, but not products. [agree] = rows whose packs x unit price gave the printed
 * total; [doubts] = rows where they disagree, and products left without a price.
 */
data class Receipt(
    val store: String?, val total: Double?, val lines: List<ReceiptLine>, val subtotal: Double? = null,
    val deposits: Double = 0.0, val agree: Int = 0, val doubts: Int = 0,
)

/** The read lines, with the bottle deposits, add up to what the receipt says was due. */
fun addsUp(r: Receipt): Boolean {
    val due = r.subtotal ?: r.total ?: return false
    return r.lines.isNotEmpty() && kotlin.math.abs(r.lines.sumOf { it.price } + r.deposits - due) <= 0.015
}

/**
 * Which of two readings of the same photo to keep: true for [second]. One without products never wins; one that adds
 * up beats one that doesn't; then the one with more products read without a doubt. A tie keeps the first.
 */
fun secondReadingWins(first: Receipt, second: Receipt): Boolean {
    if (first.lines.isEmpty() || second.lines.isEmpty()) return second.lines.isNotEmpty()
    if (addsUp(first) != addsUp(second)) return addsUp(second)
    val sure = compareValues(second.lines.size - second.doubts, first.lines.size - first.doubts)
    return if (sure != 0) sure > 0 else second.doubts < first.doubts
}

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
/** Pingo Doce prints the tax letter first and marks bottles that carry a deposit: "E ºGUARANÁ" (OCR: "E 9GUARANÁ"). */
private val PINGO_CODE = Regex("""^[A-I]\s+(?=[\p{L}\d9ºª°])""")
private val DEPOSIT_MARK = Regex("""^[9ºª°]\s?(?=\p{L}{2})""")
/** Mercadona prints packs, name, unit price (only for two or more packs), total and tax letter: "4 Q. RALADO  1,95  7,80 B". */
private val COUNTED = Regex("""^(\d{1,2})(?:\s(?=[\p{L}\d])|(?=\p{L}))(.*?\p{L}.*?)(?:(?:\s+|(?<=\p{L}{3}))(\d{1,4}[.,]\d{2}))?(?:\s+(\d{1,4}[.,]\d{2})\s*[A-Z]?)$""")
private val COUNTED_START = Regex("""^\d{1,2}\s?(?=\p{L}|\d+\s)""")
/** Mercadona weighed goods, on the row under the name: "0,726 kg  1,15 €/kg  0,83". */
private val WEIGHED_ROW = Regex("""^(\d{1,2}[.,]\d{3})\s*kg\s+(\d{1,4}[.,]\d{2})\s*(?:€|EUR)?\s*/\s*kg(?:\s+(\d{1,4}[.,]\d{2}))?""", RegexOption.IGNORE_CASE)
/** Name, packs x unit price and total on one row: "E AZEITONA VER SC 165G  2 X 1,29  2,58" (Pingo Doce). */
private val NAME_QTY = Regex("""^(.*?\p{L}.*?)(\s+)(\d{1,2}|\d{1,2}[.,]\d{3}(?:\s*kg)?)\s*[xX×]\s*(\d{1,4}[.,]\d{2})(?:\s*(?:€|EUR)?(?:\s*/\s*kg)?\s+(?:(\d{1,4}[.,]\d{2})|[\d.,]{1,6})\s*[A-Z]?)?$""")
/** A discount in brackets: "Poupança Imediata  (0,40)". */
private val BRACKETS = Regex("""\((\d{1,4}[.,]\d{2})\)\s*$""")
/** A price without its comma, with the tax letter if any. Not a size: "ARROZ  500 G". */
private val NO_COMMA = Regex("""\s{2,}(\d{1,2})(\d{2})(\s*[A-FHI])?$""")
/** The card slip's own row, "Compra 70,06 EUR", not a promotion that goes on in words ("Compra 5,00 EUR para ganhar"). OCR reads € as e. */
private val CARD_SLIP = Regex("""^compra\s+(\d{1,4}[.,]\d{2})\s*(?:€|EUR|[e£](?!\p{L}))(?!.*\p{L}{3})""", RegexOption.IGNORE_CASE)
private val DISCOUNT = listOf("desconto", "poupanca", "promocao", "oferta", "desc ")
private val STORES = listOf(
    "continente" to listOf("continente", "modelo continente", "sonae"),
    "pingodoce" to listOf("pingo doce", "pingodoce"),
    "auchan" to listOf("auchan", "uchan", "jumbo"),
    "mercadona" to listOf("mercadona", "irmadona"),
    "intermarche" to listOf("intermarche", "itmp"),
    "wells" to listOf("wells"),
    "lidl" to listOf("lidl"),
    "aldi" to listOf("aldi"),
)

/** The companies' tax numbers, for a photo that starts below the name or a logo the camera can't read. */
private val COMPANY_NIF = mapOf("514038942" to "mercadona", "500829993" to "pingodoce", "502011475" to "continente")

/** The store's name or company line at the top ("PINGO DOCE - DISTRIBUICAO ALIMENTAR SA"), never a product. */
private fun isHeader(k: String): Boolean =
    STORES.any { (_, keys) -> keys.any { k.contains(it) } } ||
        listOf("distribuicao", "hipermercados", "supermercados", "unipessoal").any { k.contains(it) } ||
        Regex("""\b(sa|lda|s a)$""").containsMatchIn(k)

/** Card payment rows, printed after the total with the same amount. */
private val CARD = listOf("visa", "mastercard", "maestro", "multibanco", "mb way", "cartao bancario", "cartao de credito", "cartao de debito", "tpa")
private val BARE_PRICE = Regex("""^\s*(\d{1,4}[.,]\d{2})\s*(?:€|EUR)?\s*$""")
private val TOTAL_AMOUNT = Regex("""(?<![\p{L}\d)(])(\d{1,4}[.,]\d{2})\s*(?:€|EUR|[eE£])?\s*$""")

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

/** Zeros the camera read for the letter O inside a word: "FRANG0", "OV0S". Sizes ("500G", "10OML") stay as they are. */
private fun lettersO(name: String): String =
    name.replace(Regex("""(?<=\p{L})0(?=\p{L})|(?<=\p{L}{3})0(?![\d.,\p{L}])|(?<![\p{L}\d.,])0(?=\p{L}{3})"""), "O")

/**
 * Reads receipt text (one printed row per line, as OCR or a web page gives it) into product lines.
 * Handles "2 X 0,89" quantity rows, weighed items, discounts and skips totals, taxes and payment rows.
 * A discount row takes its amount off the line above, unless the receipt's own total shows the printed prices
 * already had it taken off (Continente prints "POUPANCA 1,00" under a price that is already the reduced one).
 */
fun parseReceipt(rows: List<String>): Receipt {
    // Prices that lost their comma are put right only if the receipt then adds up; otherwise they may be sizes.
    val (repaired, repairs) = readRows(rows, repair = true)
    if (repairs == 0 || addsUp(repaired)) return repaired
    return readRows(rows, repair = false).first.takeIf(::addsUp) ?: repaired.copy(doubts = repaired.doubts + repairs)
}

/** One reading of the rows, and how many prices got their comma back ([repair]). */
private fun readRows(rows: List<String>, repair: Boolean): Pair<Receipt, Int> {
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
        ?: clean.firstNotNullOfOrNull { row -> COMPANY_NIF.entries.firstOrNull { it.key in row.replace(" ", "") }?.value }
        ?: if (clean.any { nameKey(it).startsWith("itm ") || it.contains("Art., COM TOTAL DE") }) "intermarche"
        // Mercadona's column titles, over rows that start with their packs and end with the tax letter.
        else if (clean.any { val k = nameKey(it); k.contains("descricao") && k.contains("p unit") && !k.contains("qtd") && !k.contains("quant") } &&
            clean.count { COUNTED.containsMatchIn(it) && it.last().isUpperCase() } >= 2) "mercadona" else null
    // How this store starts a product row: one without a price lost it to the camera.
    val coded = when (store) { "auchan" -> AUCHAN_CODE; "pingodoce" -> PINGO_CODE; "mercadona" -> COUNTED_START; else -> null }
    fun plain(name: String): String = when (store) {
        "auchan" -> AUCHAN_CODE.replace(name, "")
        "pingodoce" -> DEPOSIT_MARK.replace(PINGO_CODE.replace(name, ""), "")
        else -> name
    }.trim()
    var total: Double? = null
    val out = mutableListOf<ReceiptLine>()
    var subtotal: Double? = null
    var ended = false // after SUBTOTAL/TOTAL only payment, card and tax rows follow
    var pendingQty: Pair<Int, Double>? = null // a quantity row printed above its product
    var pendingName: String? = null // a product row whose "N X price total" comes on the next row
    val taken = mutableMapOf<Int, Double>() // line -> what unsigned discount rows took off it
    var totalNext = false // a TOTAL row whose amount the camera put on the row below
    var toPay: Double? = null // the amount of the "TOTAL A PAGAR" / "TOTAL PAGO" row, after every discount
    val paid = mutableListOf<Double>() // amounts on TOTAL and card-payment rows: the one that was paid is among them
    val alt = mutableMapOf<Int, Double>() // line -> packs x unit price, when the printed line total disagrees
    var deposits = 0.0 // bottle deposits are charged but are not product lines
    val unpriced = mutableListOf<String>() // product rows whose price the camera missed
    var agree = 0
    var doubts = 0
    var repairs = 0
    var codedRows = 0 // priced rows that start the way this store prints them, and those that don't
    var uncodedRows = 0
    var listed = store != "mercadona" // Mercadona's products start after its "Descrição  P. Unit  Valor" row
    if (store == "mercadona" && clean.none { nameKey(it).contains("p unit") || nameKey(it).startsWith("descri") }) listed = true
    /** One product line whose packs and unit price were both printed. */
    fun counted(name: String, n: Double, weighed: Boolean, unit: Double, printed: Double?) {
        val computed = r2(n * unit)
        val price = printed ?: computed
        val packs = if (weighed) 1 else n.toInt().coerceIn(1, 99)
        out += ReceiptLine(name, packs, price, r2(price / packs), weighed, unit.takeIf { weighed })
        if (printed != null) { if (kotlin.math.abs(printed - computed) > 0.02) { alt[out.lastIndex] = computed; doubts++ } else agree++ }
        pendingName = null; pendingQty = null
    }

    for (printed in clean) {
        // A product's price that lost its comma to the camera: "1 QUEIJO PADANO  352 B" is 3,52.
        val row = if (repair && coded != null && !ended && coded.containsMatchIn(printed)) NO_COMMA.replace(printed, "  $1,$2$3") else printed
        if (row != printed) repairs++
        val k = nameKey(lettersO(row))
        val discount = DISCOUNT.any { k.startsWith(it) }
        val off = BRACKETS.find(row)?.takeIf { discount || store == "pingodoce" && !PINGO_CODE.containsMatchIn(row) }?.groupValues?.get(1)?.let(::num)
        val price = off?.let { -it } ?: PRICE_END.find(row)?.groupValues?.get(1)?.let(::num)
        if (!listed) { if (k.contains("p unit") || k.startsWith("descri")) listed = true; continue }
        CARD_SLIP.find(row)?.let { paid += num(it.groupValues[1]); ended = true }
        // Summaries that are not what was paid: "ºTotal Depósito Volta = 0,50", "TOTAL POUPANÇA (5,51)",
        // Mercadona's "PRODUTOS 70,26" and "DEPÓSITOS 0,20".
        if (k.contains("total deposito") || k.contains("total poupanca") ||
            store == "mercadona" && (k.startsWith("produtos ") || k.startsWith("depositos"))) { ended = true; totalNext = false; continue }
        if (k.startsWith("subtotal")) { if (price != null && subtotal == null) subtotal = price; ended = true; continue }
        if (totalNext) { totalNext = false; if (BARE_PRICE.matches(row)) { paid += num(BARE_PRICE.find(row)!!.groupValues[1]); continue } }
        // "3ToTAL PAGO", "T0TAL": the camera glues stray digits to the word and reads O as zero.
        val kt = k.replace(Regex("^[0-9 ]+"), "").replace('0', 'o')
        if (kt.startsWith("total") || k.contains(" total ") || kt.startsWith("a pagar")) {
            // The amount must stand on its own: ")i0,46" is a misread 10,46, not 0,46.
            val amount = TOTAL_AMOUNT.find(row)?.groupValues?.get(1)?.let(::num)
            if (amount != null) { paid += amount; if (toPay == null && (kt.contains("pagar") || kt.contains("pago"))) toPay = amount } else if (!ended) totalNext = true
            ended = true; continue
        }
        // A card payment row ends the products and carries what was paid, even when the TOTAL row is unreadable.
        if (CARD.any { kt.startsWith(it) }) {
            val amount = TOTAL_AMOUNT.find(row)?.groupValues?.get(1)?.let(::num)
            if (amount != null) { paid += amount; ended = true; continue }
        }
        if (ended) continue
        if (price != null && (price < 0 || discount)) {
            val last = out.lastOrNull() ?: continue
            if (price > 0 || off != null) taken[out.lastIndex] = (taken[out.lastIndex] ?: 0.0) + kotlin.math.abs(price)
            alt.remove(out.lastIndex) // packs x price no longer describes a discounted line
            val p = r2(last.price - kotlin.math.abs(price))
            out[out.lastIndex] = last.copy(price = p, unitPrice = r2(p / last.qty))
            continue
        }
        if (store == "mercadona") {
            val c = COUNTED.find(row)
            if (c != null) {
                val n = c.groupValues[1].toInt()
                val name = c.groupValues[2].trim()
                val unit = c.groupValues[3].takeIf { it.isNotEmpty() }?.let(::num)
                val last = num(c.groupValues[4])
                if (k.contains("deposito")) deposits += last
                else if (n > 0 && name.count(Char::isLetter) >= 3) {
                    // Only one amount for several packs: the unit price or the total was lost. The tax letter follows the total.
                    // One pack has no unit price: a number before the total is a size in the name.
                    if (unit != null && n == 1 && unit != last) { out += ReceiptLine(lettersO(PRICE_END.replace(row, "").replace(COUNTED_START, "").trim()), 1, last, last); pendingName = null }
                    else if (unit != null) counted(lettersO(name), n.toDouble(), false, unit, last)
                    else {
                        val bare = n > 1 && !Regex("""[A-Z]$""").containsMatchIn(row)
                        if (n > 1) doubts++
                        val line = if (bare) r2(n * last) else last
                        out += ReceiptLine(lettersO(name), n, line, r2(line / n)); pendingName = null
                    }
                }
                continue
            }
            val w = WEIGHED_ROW.find(row)
            val pn = pendingName
            if (w != null && pn != null) {
                unpriced.remove(pn)
                counted(COUNTED_START.replace(pn, ""), num(w.groupValues[1]), true, num(w.groupValues[2]), w.groupValues[3].takeIf { it.isNotEmpty() }?.let(::num))
                continue
            }
        }
        if (SKIP.any { k.startsWith(it) || k.contains(" $it ") }) continue
        val nq = NAME_QTY.find(row)
        if (nq != null && QTY.find(row) == null) {
            val (before, gap, count, each, end) = nq.destructured
            val weighed = !count.all(Char::isDigit)
            val n = num(count.replace(Regex("(?i)\\s*kg"), ""))
            val unit = num(each)
            val printed = end.takeIf { it.isNotEmpty() }?.let(::num)
            val fits = printed != null && kotlin.math.abs(r2(n * unit) - printed) <= 0.02
            // "AGUA 6 X 1,50  2,99" could be a pack size in the name: the sum or a column gap tells it apart.
            if (n > 0 && (fits || gap.length > 1)) {
                val name = plain(VAT_MARK.replace(before.trim(), ""))
                if (k.contains("deposito")) deposits += printed ?: r2(n * unit)
                else if (name.count(Char::isLetter) >= 3) counted(lettersO(name), n, weighed, unit, printed)
                continue
            }
        }
        if (k.contains("deposito") && price != null) { deposits += price; continue }

        // A product with its quantity and price on the next row: "(C)  KETCHUP NATURAL CONTINENTE 560G" (Continente),
        // "LEITE MEIO GORDO PD 1L" (Pingo Doce). Only kept if a "N X price" row comes next.
        if (price == null && !row.endsWith(":") && QTY.find(row) == null && !DATE.containsMatchIn(row) &&
            (VAT_MARK.containsMatchIn(row) || !isHeader(k))) {
            pendingName = VAT_MARK.replace(row, "").trim().takeIf { it.count(Char::isLetter) >= 3 }
            // These stores print name and price on one row, so a coded row without a price lost it to the camera.
            if (coded != null && coded.containsMatchIn(row) && !k.contains("deposito"))
                (if (store == "mercadona") row else plain(row)).trim().takeIf { it.count(Char::isLetter) >= 3 }?.let { unpriced += it; pendingName = it }
            continue
        }

        val q = QTY.find(row)
        if (q != null) {
            val unit = q.groupValues[2].lowercase()
            val n = num(q.groupValues[1])
            val weighed = unit == "kg" || unit == "g" || n % 1.0 != 0.0
            val packs = if (weighed) 1 else n.toInt().coerceIn(1, 99)
            val perKg = num(q.groupValues[3]).takeIf { weighed && unit != "g" }
            val name = row.substring(q.range.last + 1).let { PRICE_END.replace(it, "") }.replace(Regex("""(?i)euro?\s*(/\s*kg)?"""), "").trim()
            // A price at the end only counts as the line total if it comes after "N x unit".
            val endPrice = PRICE_END.find(row)?.takeIf { it.range.first > q.range.last }?.groupValues?.get(1)?.let(::num)
            val computed = r2(n * num(q.groupValues[3]))
            val lineTotal = endPrice ?: computed
            // Printed total and packs x price disagree: one of them was misread. Keep the printed one; the
            // receipt's own total decides below.
            val other = computed.takeIf { endPrice != null && kotlin.math.abs(endPrice - computed) > 0.02 }
            if (name.count(Char::isLetter) >= 3) {
                out += ReceiptLine(name.trim(), packs, lineTotal, r2(lineTotal / packs), weighed, perKg); pendingName = null
                other?.let { alt[out.lastIndex] = it }; continue
            }
            val pn = pendingName
            if (pn != null) {
                pendingName = null
                unpriced.remove(pn)
                if (!nameKey(pn).contains("deposito")) { out += ReceiptLine(pn, packs, lineTotal, r2(lineTotal / packs), weighed, perKg); other?.let { alt[out.lastIndex] = it } }
                else deposits += lineTotal
                continue
            }
            // Quantity row on its own: belongs to the product above (common), or the one below.
            val last = out.lastOrNull()
            if (last != null && pendingQty == null && (last.qty == 1)) {
                out[out.lastIndex] = last.copy(qty = packs, price = lineTotal, unitPrice = r2(lineTotal / packs), weighed = weighed, perKg = perKg)
                other?.let { alt[out.lastIndex] = it }
            }
            else pendingQty = packs to lineTotal
            continue
        }
        if (price == null) continue
        var name = PRICE_END.replace(row, "").trim()
        name = VAT_MARK.replace(name, "").replace(Regex("""\s+[A-Z]$"""), "").trim()
        name = lettersO(plain(name))
        if (name.count(Char::isLetter) < 3) continue
        if (coded != null) { if (coded.containsMatchIn(row)) codedRows++ else uncodedRows++ }
        val packs = pendingQty?.first ?: 1
        val lineTotal = price
        pendingQty = null
        pendingName = null
        out += ReceiptLine(name, packs, lineTotal, r2(lineTotal / packs))
    }
    // What was paid: the amount printed most often on the TOTAL and card rows (a misread copy loses to the
    // others; the VAT table's smaller TOTAL loses too), preferring one the lines add up to; on a tie, the one
    // "a pagar" (Pingo Doce prints a TOTAL before its discounts too), then the first.
    val lineSum = out.sumOf { it.price } + deposits
    total = paid.distinct().maxByOrNull { c ->
        paid.count { kotlin.math.abs(it - c) < 0.005 } + (if (kotlin.math.abs(lineSum - c) <= 0.015) 2 else 0) + (if (c == toPay) 0.5 else 0.0) - paid.indexOf(c) * 0.001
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
        if (rest > 0.0 && rest < due) {
            val n = if (store == "mercadona") unpriced[0].takeWhile(Char::isDigit).toIntOrNull()?.coerceIn(1, 99) ?: 1 else 1
            val name = if (store == "mercadona") COUNTED_START.replace(unpriced[0], "") else unpriced[0]
            out += ReceiptLine(lettersO(name), n, rest, r2(rest / n))
        }
    }
    // A section title or an address with a price beside it: the camera paired them wrongly. Not on the layouts
    // of the same store that print no code at all.
    if (codedRows > uncodedRows) doubts += uncodedRows
    return Receipt(store, total, mergeRepeats(out), subtotal, r2(deposits), agree, doubts + unpriced.size) to repairs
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
 * A learned receipt name without what older versions read into it: the packs and unit price ("4 q ralado fundir 1 95"
 * is "q ralado fundir"), or the tax letter ("e azeitona ver sc 165g 2 x 1 29" is "azeitona ver sc 165g").
 * Names without those at the start stay whole: the numbers in "fraldas dodot 4 54" or "vinho tinto 0 75" are sizes.
 */
internal fun receiptName(alias: String): String {
    val packs = Regex("""^(\d{1,2}) ?(?=[a-z])""").find(alias)
    val letter = Regex("""^[a-i] (?=9?[a-z\d]{2})""").find(alias)
    val name = when {
        // One pack has no unit price on the receipt, so a number at its end is part of the name.
        packs != null -> alias.substring(packs.range.last + 1).let { if (packs.groupValues[1].toInt() > 1) it.replace(Regex("""\s\d{1,3} \d{2}$"""), "") else it }
        letter != null -> alias.substring(letter.range.last + 1).replace(Regex("""\s\d{1,2} x \d{1,3} \d{2}$"""), "").replace(Regex("""^9(?=[a-z]{2})"""), "")
        else -> alias
    }
    return name.replace(Regex("""(?<=[a-z]{3})0\b"""), "o").trim()
}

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
    // The items that learned each line's receipt name. Two items with the same one means it was once confirmed on
    // the wrong item: then the one that shares more words is suggested, and nothing is ticked.
    val names = items.map { item -> item.aliases.map(::receiptName).toSet() }
    val learners = keys.map { k -> items.indices.filter { k in items[it].aliases }.ifEmpty { items.indices.filter { k in names[it] } } }
    val out = arrayOfNulls<Matched>(r.lines.size)
    val left = open.toMutableMap() // packs of each cart item not yet given to a line
    fun give(i: Int, item: Item, how: Match) {
        val n = left[item.id] ?: 0
        out[i] = Matched(r.lines[i], item, how, tick = n > 0)
        left[item.id] = n - r.lines[i].qty
    }
    // 1. A learned name of something in the cart.
    for (i in r.lines.indices) learners[i].map { items[it] }.filter { it.id in open }.singleOrNull()?.let {
        out[i] = Matched(r.lines[i], it, Match.LEARNED); left[it.id] = (left[it.id] ?: 0) - r.lines[i].qty
    }
    // 2. The cart item sharing the most words, surest pairs first. Being in the cart stands in for the first-word
    //    check ("BOL PEQ CER LEIT" is the "Biscoito cereais e leite" you scanned); past its packs it is only suggested.
    val inCart = known.filter { it.first.id in open }
    val pairs = r.lines.indices.filter { out[it] == null }.flatMap { i -> inCart.map { (item, own, _) -> Triple(i, item, rawScore(own, words[i])) } }
        .filter { it.third >= 1.0 }.sortedByDescending { it.third }
    for ((i, item, _) in pairs) if (out[i] == null && (left[item.id] ?: 0) > 0) give(i, item, Match.GUESS)
    for ((i, item, _) in pairs) if (out[i] == null) give(i, item, Match.GUESS)
    // 3. Learned names, then the best guess, among everything; a guess is only ticked when no cart is waiting for its receipt.
    return r.lines.indices.map { i ->
        out[i] ?: learners[i].singleOrNull()?.let { Matched(r.lines[i], items[it], Match.LEARNED) }
        ?: learners[i].maxByOrNull { rawScore(known[it].second, words[i]) }?.let { Matched(r.lines[i], items[it], Match.GUESS, tick = false) }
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
