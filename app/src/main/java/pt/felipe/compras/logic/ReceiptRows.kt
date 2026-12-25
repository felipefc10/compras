package pt.felipe.compras.logic

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A piece of text found in a receipt photo. [corners] = x, y of its top-left, top-right, bottom-right and
 * bottom-left corner, in the text's own direction.
 */
class ReceiptPiece(val text: String, val corners: List<Double>)

private val LONE_PRICE = Regex("""^\(?-?\d{1,4}[.,]\d{2}\)?\s*[A-Z€]?$""")

/**
 * Joins the pieces of a receipt photo into its printed rows. Name, unit price and total are read as separate
 * pieces, and paper that curls or is seen at an angle shifts the prices up or down against the names, by a whole
 * row or more. So several bends of the paper are tried, each gives a set of rows, and the receipt itself picks:
 * packs x unit price must give the printed totals, products must have a price, titles must not, and all must
 * add up. Between readings that check out equally well, the one whose pieces line up best with least bending wins.
 */
fun receiptRows(pieces: List<ReceiptPiece>): List<String> {
    if (pieces.isEmpty()) return emptyList()
    fun angle(c: List<Double>) = atan2(c[3] - c[1], c[2] - c[0])
    // Short pieces have an unsteady angle: the middle one of the longer half is the photo's.
    val long = pieces.sortedByDescending { hypot(it.corners[2] - it.corners[0], it.corners[3] - it.corners[1]) }
        .take((pieces.size + 1) / 2).map { angle(it.corners) }.sorted()
    val a = long[long.size / 2]
    val c = cos(a)
    val s = sin(a)
    class Placed(val text: String, val left: Double, val x: Double, val y: Double, val h: Double) { val price = LONE_PRICE.matches(text.trim()) }
    val placed = pieces.map { p ->
        val q = p.corners
        val cx = (q[0] + q[2] + q[4] + q[6]) / 4
        val cy = (q[1] + q[3] + q[5] + q[7]) / 4
        Placed(p.text, q[0] * c + q[1] * s, cx * c + cy * s, -cx * s + cy * c, hypot(q[6] - q[0], q[7] - q[1]))
    }.sortedBy { it.left }
    val h = placed.map { it.h }.sorted()[placed.size / 2].coerceAtLeast(4.0)
    val x0 = placed.minOf { it.x }
    val w = (placed.maxOf { it.x } - x0).coerceAtLeast(1.0)
    val y0 = placed.minOf { it.y }
    val tall = (placed.maxOf { it.y } - y0).coerceAtLeast(1.0)

    class Rows(val of: IntArray, val y: List<Double>, val cost: Double)
    /** Rows when the right edge sits [tilt] text heights lower than the left, [twist] more at the foot than at the head, and the middle [bow] lower. */
    fun rows(tilt: Double, twist: Double, bow: Double): Rows {
        val of = IntArray(placed.size)
        val ys = mutableListOf<Double>()
        val right = mutableListOf<Double>() // where each row's last piece starts: two pieces can't share a place
        var cost = (abs(tilt) + abs(twist) + abs(bow)) * 0.02 * placed.size
        for ((i, p) in placed.withIndex()) {
            val t = (p.x - x0) / w
            val y = p.y - h * (t * (tilt + twist * ((p.y - y0) / tall - 0.5)) + 4 * t * (1 - t) * bow)
            var best = -1
            for (r in ys.indices) if ((best < 0 || abs(ys[r] - y) < abs(ys[best] - y)) && p.left - right[r] >= h) best = r
            if (best >= 0 && abs(ys[best] - y) < h * 0.6) {
                val d = (ys[best] - y) / h
                cost += d * d
                of[i] = best; right[best] = p.left
            } else {
                if (p.price) cost += 0.5
                of[i] = ys.size; ys += y; right += p.left
            }
        }
        return Rows(of, ys, cost)
    }
    fun text(r: Rows): List<String> = r.y.indices.sortedBy { r.y[it] }.map { row ->
        placed.indices.filter { r.of[it] == row }.joinToString("  ") { placed[it].text }
    }
    val steps = { n: Int, by: Double -> (-n..n).map { it * by } }
    val tries = steps(8, 0.25).flatMap { t -> steps(3, 0.4).flatMap { v -> steps(3, 0.3).map { b -> rows(t, v, b) } } }
        .sortedBy { it.cost }.distinctBy { it.of.toList() }.take(40)
    return tries.map { r ->
        val rows = text(r)
        val read = parseReceipt(rows)
        rows to (if (addsUp(read)) 6.0 else 0.0) + read.agree - 2.0 * read.doubts - r.cost * 0.5
    }.maxByOrNull { it.second }!!.first
}
