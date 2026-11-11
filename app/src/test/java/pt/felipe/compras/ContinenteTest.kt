package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.logic.Movement
import pt.felipe.compras.logic.PdfText
import pt.felipe.compras.logic.confidentPick
import pt.felipe.compras.logic.looksLikeReceipt
import pt.felipe.compras.logic.parseReceipt
import pt.felipe.compras.logic.pickMovement
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/** A real Continente "talão digital" (personal numbers blanked), as its PDF content stream. */
class ContinenteTest {
    private val content = javaClass.classLoader!!.getResource("fixtures/continente-talao-content.txt")!!.readText()

    /** Wraps the content stream in a minimal PDF the way the gateway sends it (Flate-compressed, plus an image). */
    private fun pdf(): ByteArray {
        val d = Deflater().apply { setInput(content.toByteArray(Charsets.ISO_8859_1)); finish() }
        val z = ByteArrayOutputStream().also { o -> val b = ByteArray(4096); while (!d.finished()) o.write(b, 0, d.deflate(b)) }.toByteArray()
        val o = ByteArrayOutputStream()
        fun w(s: String) = o.write(s.toByteArray(Charsets.ISO_8859_1))
        w("%PDF-1.3\n5 0 obj\n<< /Length ${z.size} /Filter [ /FlateDecode ] >>\nstream\r\n"); o.write(z); w("\r\nendstream\nendobj\n")
        w("7 0 obj\n<< /Length 4 /Type /XObject /Subtype /Image /Filter [ /DCTDecode ] >>\nstream\r\nJPEG\r\nendstream\nendobj\n%%EOF")
        return o.toByteArray()
    }

    @Test fun `pdf rows come out in reading order with escapes decoded`() {
        val rows = PdfText.rows(pdf())
        println("ROWS>>" + rows.joinToString("\n"))
        assertEquals("CONTINENTE", rows.first())
        assertTrue(rows.contains("(C) KETCHUP NATURAL CONTINENTE 560G"))
        assertTrue(rows.contains("4 X 1,15  4,60"))
        assertTrue(rows.contains("(A) PAO FORMA 12 CEREAIS/SEMENTES 1,29"))
        assertTrue(rows.any { it.startsWith("COMPRA 16,00€") })
        assertEquals(rows, PdfText.rowsFromContent(content))
    }

    @Test fun `continente receipt lines, quantities, discounts, subtotal and total`() {
        val rows = PdfText.rows(pdf())
        val r = parseReceipt(rows)
        assertEquals("continente", r.store)
        assertEquals(21.00, r.subtotal!!, 0.001)
        assertEquals(16.00, r.total!!, 0.001)
        val byName = r.lines.associateBy { it.text }
        assertEquals(
            listOf(
                "KETCHUP NATURAL CONTINENTE 560G", "BEB ENERG SKAR 25CL", "ACUCAR AMARELO CONTINENTE 1KG", "QJ GOUDA FATIAS CNT 200G",
                "CREME DE QUEIJO DE CABRA CNT 12", "TOMATE CHERRY BIO 250-PT-BIO-03", "PAO FORMA 12 CEREAIS/SEMENTES", "FORMA BRIOCHE 400G",
                "LASANHA BOLONHESA CNT 1KG",
            ),
            r.lines.map { it.text },
        )
        assertEquals(4, byName.getValue("KETCHUP NATURAL CONTINENTE 560G").qty)
        assertEquals(1.15, byName.getValue("KETCHUP NATURAL CONTINENTE 560G").unitPrice, 0.001)
        // "DESCONTO DIRETO 0,20" under a line is for information: the printed prices already add up to the SUBTOTAL.
        assertEquals(2.78, byName.getValue("QJ GOUDA FATIAS CNT 200G").price, 0.001)
        assertEquals(3.99, byName.getValue("LASANHA BOLONHESA CNT 1KG").price, 0.001) // nor is the card discount after SUBTOTAL a line discount
        assertEquals(21.00, r.lines.sumOf { it.price } + 0.20, 0.001) // + the bottle deposit
        assertTrue(looksLikeReceipt(rows, r))
    }

    @Test fun `pingo doce style invoice, quantity row under its product`() {
        val r = parseReceipt(listOf(
            "PINGO DOCE - DISTRIBUICAO ALIMENTAR SA", "FATURA SIMPLIFICADA FS 0000/000", "NIF 500000000",
            "QUEIJO EMMENTAL FATIAS PD 200G  2,19", "LEITE MEIO GORDO PD 1L", "6 X 0,79  4,74",
            "IOG GREGO NATURAL PD 4X115G  1,89", "DESCONTO  -0,30", "PAPEL HIGIENICO 12 ROLOS  3,99",
            "TOTAL A PAGAR  12,51", "MULTIBANCO  12,51", "IVA 6% 0,52",
        ))
        assertEquals("pingodoce", r.store)
        assertEquals(12.51, r.total!!, 0.001)
        assertEquals(listOf("QUEIJO EMMENTAL FATIAS PD 200G", "LEITE MEIO GORDO PD 1L", "IOG GREGO NATURAL PD 4X115G", "PAPEL HIGIENICO 12 ROLOS"), r.lines.map { it.text })
        assertEquals(1, r.lines[0].qty)
        assertEquals(6, r.lines[1].qty)
        assertEquals(0.79, r.lines[1].unitPrice, 0.001)
        assertEquals(1.59, r.lines[2].price, 0.001)
    }

    @Test fun `intermarche fatura digital, one row per pack and Eur before prices`() {
        val r = parseReceipt(listOf(
            "SUPERMERCADOS EXEMPLO LDA", "NIF 000000000", "FATURA SIMPLIFICADA", "ARTIGO(S) Preço IVA",
            "*ITM QJ.RAL.EMME200G Eur1,79 B", "*ITM QJ.RAL.EMME200G Eur1,79 B", "FANTA UVA ZER 1.5L Eur0,99 B",
            "ACRESCE VAL.DEPOSITO Eur0,10 C", "ITM OREGAO 100G Eur2,79 A", "4 Art., COM TOTAL DE Eur6,46", "NUMERARIO Eur6,46",
        ))
        assertEquals("intermarche", r.store)
        assertEquals(6.46, r.total!!, 0.001)
        assertEquals(listOf("ITM QJ.RAL.EMME200G", "FANTA UVA ZER 1.5L", "ITM OREGAO 100G"), r.lines.map { it.text })
        assertEquals(2, r.lines[0].qty)
        assertEquals(3.58, r.lines[0].price, 0.001)
    }

    private val list = listOf(
        Movement(0, "Continente", "2026-11-08", 21.00, true),
        Movement(1, "Continente", "2026-11-08", 4.35, true),
        Movement(2, "Continente", "2026-10-14", 29.99, true),
        Movement(3, "Continente", "2026-11-08", 50.00, false),
    )

    @Test fun `the purchase is picked by day and closest amount`() {
        assertEquals(0, pickMovement(list, "2026-11-08", 20.10)!!.index)
        assertEquals(1, pickMovement(list, "2026-11-08", 4.00)!!.index)
        assertEquals(0, pickMovement(list, "2026-11-08", null)!!.index)
        assertEquals(2, pickMovement(list, "2026-10-14", null)!!.index)
        assertEquals(true, confidentPick(list[0], "2026-11-08", 20.10))
        assertEquals(false, confidentPick(list[0], "2026-11-08", 12.00))
        assertEquals(false, confidentPick(list[2], "2026-11-08", null))
        assertEquals(null, pickMovement(listOf(list[3]), "2026-11-08", null))
    }
}
