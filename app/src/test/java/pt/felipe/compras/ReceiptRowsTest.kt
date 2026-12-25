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
import pt.felipe.compras.logic.sizeText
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

    @Test fun `names learned with packs and prices in them still match, and one learned by two items is only suggested`() {
        fun item(name: String, vararg learned: String) = Item(name, name, nameKey(name), aliases = learned.toList())
        val r = parseReceipt(mercadona)
        val m = matchReceipt(r, listOf(item("Sumo", "3 sumo de pera 2 10"), item("Massa", "1 massa fresca"), item("Pizza", "1 massa fresca")))
        assertEquals("Sumo", m[2].item!!.name); assertEquals(Match.LEARNED, m[2].how)
        assertEquals("Massa", m[0].item!!.name); assertEquals(Match.GUESS, m[0].how); assertEquals(false, m[0].tick)
    }

    @Test fun `sizes in a learned name are part of it`() {
        fun item(name: String, vararg learned: String) = Item(name, name, nameKey(name), aliases = learned.toList())
        fun match(row: String, vararg items: Item) = matchReceipt(parseReceipt(listOf("CONTINENTE", "(C) $row  5,00", "TOTAL A PAGAR  5,00")), items.toList())[0]
        val t4 = item("Tamanho quatro", "fraldas marca 4 54"); val t5 = item("Tamanho cinco", "fraldas marca 5 44")
        assertEquals("Tamanho cinco", match("FRALDAS MARCA 5 44", t4, t5).let { assertEquals(Match.LEARNED, it.how); it.item!!.name })
        assertEquals(Match.NONE, match("FRALDAS MARCA 5 44", t4).how)
        assertEquals("the exact name wins over an old one", "Queijo", match("Q FATIADO", item("Manteiga", "4 q fatiado 1 95"), item("Queijo", "q fatiado")).item!!.name)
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

    @Test fun `mercadona unit price glued to the name, and a size in the name of a single pack`() {
        val r = parseReceipt(listOf("MERCADONA", "Descrição  P. Unit  Valor", "4 Q. FATIADO1,95  7,80 B", "1 AZEITE GARRAFA 0,75  13,60 B", "24 0VOS  2,00  48,00 B", "TOTAL  69,40"))
        assertEquals(listOf("Q. FATIADO", "AZEITE GARRAFA 0,75", "OVOS"), r.lines.map { it.text })
        assertEquals(listOf(1.95, 13.60, 2.00), r.lines.map { it.unitPrice }); assertEquals(0, r.doubts)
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
        assertEquals("17,60 €/kg", sizeText(withSize(typed, "17,6"))); assertEquals("", sizeText(withSize(typed, "  ")))
        val e = withSize(typed, "300 g"); assertEquals(e, entryFrom(e.toMap()))
        assertEquals("the €/kg of goods sold by weight is kept", 2.00, parseReceipt(mercadona).lines.last().perKg!!, 0.001)
    }
}
