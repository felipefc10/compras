package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.entryFrom
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import pt.felipe.compras.logic.Match
import pt.felipe.compras.logic.ReceiptPiece
import pt.felipe.compras.logic.addsUp
import pt.felipe.compras.logic.bestMarket
import pt.felipe.compras.logic.matchReceipt
import pt.felipe.compras.logic.parseReceipt
import pt.felipe.compras.logic.receiptRows
import pt.felipe.compras.logic.secondReadingWins
import pt.felipe.compras.logic.loosePriced
import pt.felipe.compras.logic.packPriced
import pt.felipe.compras.logic.Price
import pt.felipe.compras.logic.perUnit
import pt.felipe.compras.logic.withSize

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

    @Test fun `a name learned by two items is only suggested`() {
        fun item(name: String, vararg learned: String) = Item(name, name, nameKey(name), aliases = learned.toList())
        val r = parseReceipt(mercadona)
        val m = matchReceipt(r, listOf(item("Sumo", "sumo de pera"), item("Massa", "massa fresca"), item("Pizza", "massa fresca")))
        assertEquals("Sumo", m[2].item!!.name); assertEquals(Match.LEARNED, m[2].how)
        assertEquals("Massa", m[0].item!!.name); assertEquals(Match.GUESS, m[0].how); assertEquals(false, m[0].tick)
    }

    @Test fun `another store with the same column titles is not mercadona`() {
        val r = parseReceipt(listOf("LOJA NOVA VISEU", "Descricao  Qtd  P. Unit  Valor", "7 UP LIMAO  1,50", "LEITE MEIO GORDO 1L  0,89", "TOTAL  2,39"))
        assertEquals(null, r.store)
        assertEquals(listOf(1.50, 0.89), r.lines.map { it.price })
    }

    @Test fun `a size is not a price that lost its comma`() {
        val r = parseReceipt(listOf("AUCHAN", "I2 PAO DE FORMA  1,00", "I2 ARROZ AGULHA  500", "TOTAL PAGO  2,20"))
        assertEquals(listOf(1.00, 1.20), r.lines.map { it.price })
        assertTrue("the worked out price is flagged", r.doubts > 0)
    }

    @Test fun `a repaired price stands when another row was missed`() {
        val r = parseReceipt(listOf("AUCHAN", "I2 PAO DE FORMA  1,00", "I2 QUEIJO  352", "I2 LEITE  0,89", "TOTAL PAGO  9,41"))
        assertEquals(listOf(1.00, 3.52, 0.89), r.lines.map { it.price }); assertEquals("QUEIJO", r.lines[1].text)
        assertTrue(r.doubts > 0)
    }

    @Test fun `a discount under a product without its price is not taken off another`() {
        val r = parseReceipt(listOf("PINGO DOCE", "E ATUM  3,00", "E CAFE MOIDO", "Poupança Imediata  (0,90)", "TOTAL A PAGAR  5,09"))
        assertEquals(listOf(3.00, 2.09), r.lines.map { it.price }); assertTrue(r.doubts > 0)
    }

    @Test fun `packs that disagree with the printed total raise a doubt`() {
        fun doubts(n: Int) = parseReceipt(listOf("CONTINENTE", "(C) ARROZ", "$n X 1,29  2,58", "TOTAL A PAGAR  2,58")).doubts
        assertEquals(0, doubts(2)); assertTrue(doubts(3) > 0)
    }

    @Test fun `packs the camera missed or misread raise a doubt`() {
        fun doubts(vararg rows: String, total: String) = parseReceipt(listOf("MERCADONA", "Descrição  P. Unit  Valor", "1 MASSA FRESCA  4,90 B", "1 OVOS  2,00 B", *rows, "TOTAL  $total")).doubts
        assertEquals(0, doubts("4 Q. FATIADO  1,95  7,80 B", total = "14,70"))
        assertTrue("1 for 4", doubts("1 Q. FATIADO  1,95  7,80 B", total = "14,70") > 0)
        assertTrue("no packs", doubts("Q. FATIADO  1,95  7,80 B", total = "14,70") > 0)
        assertTrue("a section title", doubts("PEIXARIA  3,00", total = "9,90") > 0)
        assertTrue("pingo doce", parseReceipt(listOf("PINGO DOCE", "E GRAO 165G  2 X 1,29  2,58", "E ATUM 100G  2 X 1,00  2,00", "MERCEARIA  3,00", "TOTAL  7,58")).doubts > 0)
    }

    @Test fun `a price per kilo that disagrees with the line is not kept`() {
        fun perKg(each: String) = parseReceipt(listOf("PINGO DOCE", "E BANANA IMPORTADA", "0,726 X $each  0,83", "TOTAL  0,83")).lines.single().perKg
        assertEquals(1.15, perKg("1,15")!!, 0.001); assertEquals(null, perKg("7,15"))
    }

    @Test fun `a discount in brackets that was only for information is put back`() {
        val r = parseReceipt(listOf("CONTINENTE", "(C) CAFE MOIDO  3,00", "Poupanca  (1,00)", "(C) ARROZ  1,00", "TOTAL A PAGAR  4,00"))
        assertEquals(listOf(3.00, 1.00), r.lines.map { it.price })
        val s = parseReceipt(listOf("CONTINENTE", "(C) CAFE MOIDO  3,00", "(C) MACA GALA (1,99)", "(C) ARROZ  1,00", "TOTAL A PAGAR  4,00"))
        assertEquals(3.00, s.lines[0].price, 0.001)
    }

    @Test fun `pingo doce invoices without tax letters raise no doubt`() {
        val r = parseReceipt(listOf("PINGO DOCE", "QUEIJO FATIAS 200G  2,19", "LEITE MEIO GORDO 1L", "6 X 0,86  5,16", "TOTAL  7,35"))
        assertTrue(addsUp(r)); assertEquals(0, r.doubts)
    }

    @Test fun `a promotion about a purchase does not end the receipt`() {
        val r = parseReceipt(listOf("CONTINENTE", "(C) SACO COMPRA  0,10", "Compra 5,00 EUR para ganhar", "(C) ARROZ  1,00", "TOTAL A PAGAR  1,10"))
        assertEquals(2, r.lines.size); assertEquals(1.10, r.total!!, 0.001)
    }

    @Test fun `the total to pay wins over the total before discounts, and a damaged line total is worked out`() {
        val r = parseReceipt(listOf("PINGO DOCE", "E BOLACHA PD 500G  2,49", "E AZEITONA PD 165G  2 X 1,29  58", "E SUMO PD 1L  5,00", "Poupanca Imediata  (1,00)", "TOTAL  10,07", "TOTAL A PAGAR  9,07", "COMPRA 9,07e"))
        assertEquals(9.07, r.total!!, 0.001)
        assertEquals(listOf(2.49, 2.58, 4.00), r.lines.map { it.price }); assertEquals(2, r.lines[1].qty)
        assertTrue(addsUp(r))
        val noPrice = parseReceipt(listOf("PINGO DOCE", "E BOLACHA PD 500G", "E AZEITONA PD 165G  2 X 1,29  2,58", "E SUMO PD 1L  4,00", "TOTAL  10,07", "TOTAL A PAGAR  9,07"))
        assertEquals("the price the camera missed comes from what was paid", 2.49, noPrice.lines.last().price, 0.001)
    }

    @Test fun `mercadona unit price glued to the name`() {
        val r = parseReceipt(listOf("MERCADONA", "Descrição  P. Unit  Valor", "4 Q. FATIADO1,95  7,80 B", "24 0VOS  2,00  48,00 B", "TOTAL  55,80"))
        assertEquals(listOf("Q. FATIADO", "OVOS"), r.lines.map { it.text })
        assertEquals(listOf(1.95, 2.00), r.lines.map { it.unitPrice }); assertEquals(0, r.doubts)
    }

    @Test fun `a second reading only wins when it is better`() {
        val good = parseReceipt(mercadona); val none = parseReceipt(emptyList())
        val some = parseReceipt(mercadona.take(5)) // no total: doesn't add up
        assertEquals(false, secondReadingWins(some, none)); assertEquals(true, secondReadingWins(none, some))
        assertEquals(true, secondReadingWins(some, good)); assertEquals(false, secondReadingWins(good, some))
        assertEquals(false, secondReadingWins(good, good))
        assertEquals("more products, one doubtful, beat a few sure ones", false, secondReadingWins(some.copy(doubts = 1), parseReceipt(mercadona.take(3))))
    }

    @Test fun `a typed price with its weight is compared by kilo`() {
        fun pick(price: Double, perKg: Double) = MarketEntry(picks = listOf(Product("p", "Queijo", price = price, unitPrice = perKg, unit = "kg")))
        fun item(e: MarketEntry) = Item("i", "Queijo", "queijo", markets = listOf("mercadona", "auchan"), products = mapOf("mercadona" to e, "auchan" to pick(3.19, 15.95)))
        val typed = MarketEntry(manual = 4.05)
        assertEquals("no weight: the shelf price decides", "auchan", bestMarket(item(typed))!!.first)
        assertEquals("mercadona", bestMarket(item(withSize(typed, "300 g")))!!.first)
        assertEquals("mercadona", bestMarket(item(withSize(typed, "13,50 €/kg")))!!.first)
        assertEquals("auchan", bestMarket(item(withSize(typed, "17,60")))!!.first)
        assertEquals("the price per kilo tells the size", "250 g", withSize(typed, "16,20").size)
        for (t in listOf("€ 16,20", "16,20€", "16,20 €/kg", "16.2/kg")) assertEquals(t, "250 g", withSize(typed, t).size)
        assertEquals("1500 ml", withSize(MarketEntry(manual = 1.80), "1,20 €/L").size); assertEquals("6 un", withSize(MarketEntry(manual = 1.20), "0,20 €/un").size)
        assertEquals("", withSize(typed, "  ").size); assertEquals("", withSize(typed, "grande").size)
        assertEquals("a new price for the same pack", 24.20, perUnit(Price(6.05, size = withSize(typed, "16,20").size))!!.value, 0.001)
        val loose = loosePriced(typed, 3.24, 16.20)
        assertEquals("a loose bag", 16.20, perUnit(Price(loose.manual!!, size = loose.size))!!.value, 0.001)
        assertEquals("", packPriced(loose, 1.50).size); assertEquals("300 g", packPriced(withSize(typed, "300 g"), 1.50).size)
        val e = withSize(typed, "300 g"); assertEquals(e, entryFrom(e.toMap()))
        assertEquals("the €/kg of goods sold by weight is kept", 2.00, parseReceipt(mercadona).lines.last().perKg!!, 0.001)
    }
}
