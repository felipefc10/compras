package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.Match
import pt.felipe.compras.logic.ReceiptPiece
import pt.felipe.compras.logic.addsUp
import pt.felipe.compras.logic.matchReceipt
import pt.felipe.compras.logic.parseReceipt
import pt.felipe.compras.logic.receiptRows

/** Receipt layouts and photos, with made-up products. */
class ReceiptRowsTest {
    private val mercadona = listOf(
        "IRMADONA SUPERMERCADOS, UNIPESSOAL, LDA.", "Descrição  P. Unit  Valor (€)",
        "1 MASSA FRESCA  4,90 D", "4 Q. FATIADO  1,95  7,80 B", "3 SUMO DE PERA  2,10  6,30 B", "3 DEPÓSIT0  0,10  0,30 A",
        "1 24 OV0S FRESC0S  5,75 B", "1 TOMATE", "0,500 kg  2,00 €/kg  1,00 B",
        "PRODUTOS  25,75", "DEPÓSITOS  0,30", "TOTAL  26,05", "CARTÃO REFEIÇÃO  26,05",
    )

    @Test fun `mercadona prints packs, name, unit price and total`() {
        val r = parseReceipt(mercadona)
        assertEquals("mercadona", r.store)
        assertEquals(listOf("MASSA FRESCA", "Q. FATIADO", "SUMO DE PERA", "24 OVOS FRESCOS", "TOMATE"), r.lines.map { it.text })
        assertEquals(listOf(1, 4, 3, 1, 1), r.lines.map { it.qty })
        assertEquals(listOf(4.90, 1.95, 2.10, 5.75, 1.00), r.lines.map { it.unitPrice })
        assertTrue(r.lines.last().weighed)
        assertEquals(0.30, r.deposits, 0.001)
        assertTrue(addsUp(r)); assertEquals(0, r.doubts)
    }

    @Test fun `a price that lost its comma, and a total read only on the card slip`() {
        val r = parseReceipt(listOf("NIF: 514038942", "Descrição  P. Unit  Valor", "1 MASSA FRESCA  490 D", "2 MOLHO  1,35  2,70 D", "TOTAL", "CARTAO  7,f0", "COMPRA 7,60€  2026-01-01 12:00:00"))
        assertEquals(listOf(4.90, 2.70), r.lines.map { it.price })
        assertEquals(7.60, r.total!!, 0.001)
    }

    private val pingo = listOf(
        "Pingo Doce - Distribuição Alimentar, S.A.", "Artigos", "MERCEARIA + PET FOOD", "E GRAO COZIDO 165G  2 X 1,29  2,58",
        "E MOLHO FORTE 50M  3,59", "Poupança Imediata  (0,90)", "BEBIDAS", "E 9REFRIG LARANJA 1,5L  5 X 1,99  9,95", "Poupança Imediata  (2,00)",
        "DEPÓSITO VOLTA", "I 9VALOR DEPÓSITO  5 X 0,10  0,50", "9Total Depósito Volta = 0,50",
        "TOTAL  16,62", "TOTAL POUPANÇA  (2,90)", "TOTAL A PAGAR  13,72", "Multibanco  13,72",
    )

    @Test fun `pingo doce prints packs x price beside the name and discounts in brackets`() {
        val r = parseReceipt(pingo)
        assertEquals(listOf("GRAO COZIDO 165G", "MOLHO FORTE 50M", "REFRIG LARANJA 1,5L"), r.lines.map { it.text })
        assertEquals(listOf(2, 1, 5), r.lines.map { it.qty })
        assertEquals(listOf(2.58, 2.69, 7.95), r.lines.map { it.price })
        assertEquals(13.72, r.total!!, 0.001)
        assertTrue(addsUp(r))
    }

    /** The receipt seen on paper whose right side sits [drop] rows lower and whose middle bows by [bow] rows. */
    private fun photo(rows: List<String>, drop: Double, bow: Double): List<ReceiptPiece> = rows.flatMapIndexed { i, row ->
        val parts = row.split("  ")
        parts.mapIndexed { j, t ->
            val x = if (j == 0) 0.0 else if (j == parts.size - 1) 380.0 else 260.0
            val w = t.length * 10.0
            fun y(at: Double) = i * 21.0 + 21.0 * (drop * at / 420 + 4 * bow * (at / 420) * (1 - at / 420))
            ReceiptPiece(t, listOf(x, y(x), x + w, y(x + w), x + w, y(x + w) + 16, x, y(x) + 16))
        }
    }

    @Test fun `prices find their product on tilted and curled paper`() {
        for (rows in listOf(mercadona, pingo)) for (drop in listOf(-0.9, -0.5, 0.0, 0.5, 0.9)) for (bow in listOf(-0.3, 0.0, 0.3)) {
            val want = parseReceipt(rows).lines
            assertEquals("drop $drop bow $bow", want, parseReceipt(receiptRows(photo(rows, drop, bow))).lines)
        }
    }

    @Test fun `names learned with packs and prices in them still match, and one learned by two items is only suggested`() {
        fun item(name: String, vararg learned: String) = Item(name, name, nameKey(name), aliases = learned.toList())
        val r = parseReceipt(mercadona)
        val m = matchReceipt(r, listOf(item("Sumo", "3 sumo de pera 2 10"), item("Massa", "1 massa fresca"), item("Pizza", "1 massa fresca")))
        assertEquals("Sumo", m[2].item!!.name); assertEquals(Match.LEARNED, m[2].how)
        assertEquals("Massa", m[0].item!!.name); assertEquals(Match.GUESS, m[0].how); assertEquals(false, m[0].tick)
    }
}
