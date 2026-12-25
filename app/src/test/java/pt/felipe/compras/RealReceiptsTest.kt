package pt.felipe.compras

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.Receipt
import pt.felipe.compras.logic.ReceiptPiece
import pt.felipe.compras.logic.addsUp
import pt.felipe.compras.logic.parseReceipt
import pt.felipe.compras.logic.receiptRows
import pt.felipe.compras.logic.secondReadingWins
import java.io.File

/**
 * Real receipt photos, kept outside the repository: RECEIPTS_DIR=<folder> gradlew testDebugUnitTest. Without it, skipped.
 * No receipt that was read right may get worse. For each photo the folder has:
 *  - ID.1.tsv and, when the photo needed the second try in high contrast, ID.2.tsv: what the phone's text recognition
 *    found, one piece per row: its 4 corners (x, y from the top left, clockwise), then the text;
 *  - ID.truth.tsv, typed from the paper: "store NAME", "total AMOUNT", "misses N" (lines known to be unreadable in
 *    this photo, usually 0), then one row per product: name, packs, amount. Tabs between the columns.
 */
class RealReceiptsTest {
    private class Truth(val store: String, val total: Double, val misses: Int, val lines: List<Triple<String, Int, Double>>)

    private fun truth(f: File): Truth {
        val rows = f.readLines().filter { it.isNotBlank() }.map { it.split('\t') }
        fun head(k: String) = rows.first { it.size == 2 && it[0] == k }[1]
        return Truth(head("store"), head("total").toDouble(), head("misses").toInt(), rows.filter { it.size == 3 }.map { Triple(it[0], it[1].toInt(), it[2].toDouble()) })
    }

    private fun read(f: File): Receipt = parseReceipt(receiptRows(f.readLines().filter { it.isNotBlank() }.map { row ->
        val c = row.split('\t', limit = 9)
        ReceiptPiece(c[8], c.take(8).map { it.toDouble() })
    }))

    /** The camera gets a letter or two wrong; packs and price must be exact. */
    private fun sameName(a: String, b: String): Boolean {
        val x = nameKey(a).replace(" ", ""); val y = nameKey(b).replace(" ", "")
        var prev = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            val cur = IntArray(y.length + 1); cur[0] = i
            for (j in 1..y.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[y.length] <= maxOf(x.length, y.length) * 0.35
    }

    @Test fun `real receipts are read as well as before`() {
        val dir = System.getenv("RECEIPTS_DIR")?.let(::File)
        assumeTrue("RECEIPTS_DIR not set", dir != null && dir.isDirectory)
        val truths = dir!!.listFiles { f -> f.name.endsWith(".truth.tsv") }!!.sorted()
        assertTrue("no ID.truth.tsv in $dir", truths.isNotEmpty())
        val wrong = mutableListOf<String>()
        for (f in truths) {
            val id = f.name.removeSuffix(".truth.tsv")
            val want = truth(f)
            val first = read(File(dir, "$id.1.tsv"))
            val second = File(dir, "$id.2.tsv").takeIf { it.exists() && (!addsUp(first) || first.doubts > 0) }?.let(::read)
            val got = if (second != null && secondReadingWins(first, second)) second else first
            val left = got.lines.toMutableList()
            val missed = want.lines.filter { (name, packs, price) ->
                val i = left.indexOfFirst { it.qty == packs && kotlin.math.abs(it.price - price) < 0.005 && sameName(it.text, name) }
                if (i >= 0) left.removeAt(i)
                i < 0
            }
            println("$id: ${want.lines.size - missed.size} of ${want.lines.size} lines right, ${left.size} extra, total ${got.total}")
            if (missed.size > want.misses) wrong += "$id: missed ${missed.map { "${it.first} ${it.second}x ${it.third}" }}, read instead ${left.map { "${it.text} ${it.qty}x ${it.price}" }}"
            if (left.size > want.misses) wrong += "$id: ${left.size} lines that are not on the receipt"
            if (got.store != want.store) wrong += "$id: store ${got.store}, not ${want.store}"
            if (got.total == null || kotlin.math.abs(got.total!! - want.total) > 0.005) wrong += "$id: total ${got.total}, not ${want.total}"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }
}
