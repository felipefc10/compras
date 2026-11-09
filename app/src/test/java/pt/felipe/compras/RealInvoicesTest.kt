package pt.felipe.compras

import org.junit.Assume.assumeTrue
import org.junit.Test
import pt.felipe.compras.logic.PdfText
import pt.felipe.compras.logic.parseReceipt
import java.io.File

/**
 * Developer check on real invoice PDFs kept outside the repo (they hold personal data):
 * INVOICES_DIR=<folder> ./gradlew testDebugUnitTest --tests '*RealInvoicesTest*'
 * Writes, next to each PDF, the text rows read (.rows.txt) and what the parser made of them (.parsed.txt).
 */
class RealInvoicesTest {
    @Test fun `read every invoice in INVOICES_DIR`() {
        val dir = System.getenv("INVOICES_DIR")?.let(::File)
        assumeTrue(dir != null && dir.isDirectory)
        for (f in dir!!.listFiles { x -> x.name.endsWith(".pdf") }!!.sorted()) {
            val rows = PdfText.rows(f.readBytes())
            val r = parseReceipt(rows)
            File(f.path + ".rows.txt").writeText(rows.joinToString("\n"))
            File(f.path + ".parsed.txt").writeText(
                "store=${r.store} total=${r.total} subtotal=${r.subtotal} lines=${r.lines.size} sum=${"%.2f".format(r.lines.sumOf { it.price })}\n" +
                    r.lines.joinToString("\n") { "${it.qty} x ${it.unitPrice} = ${it.price} | ${it.text}" },
            )
        }
    }
}
