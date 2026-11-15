package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.Match
import pt.felipe.compras.logic.matchReceipt
import pt.felipe.compras.logic.parseReceipt
import pt.felipe.compras.logic.looksLikeReceipt

class ReceiptTest {
    private val continente = """
        MODELO CONTINENTE HIPERMERCADOS SA
        Continente Bom Dia Lisboa
        NIF 502011475
        (C) LEITE MIMOSA MG 1L          0,89
        2 X 0,89                        1,78
        (A) IOG NAT CONT 4X125G         1,49
        KETCHUP HEINZ TD 550G           3,48
        Desconto Cartao                -0,50
        0,512 kg X 1,99 EUR/kg BANANA   1,02
        SUBTOTAL                        6,77
        TOTAL A PAGAR                   6,77
        MULTIBANCO                      6,77
        IVA 6%    0,38
    """.trimIndent().lines()

    @Test fun `continente receipt lines, quantities, weights and discounts`() {
        val r = parseReceipt(continente)
        assertEquals("continente", r.store)
        assertEquals(6.77, r.total!!, 0.001)
        assertEquals(listOf("LEITE MIMOSA MG 1L", "IOG NAT CONT 4X125G", "KETCHUP HEINZ TD 550G", "BANANA"), r.lines.map { it.text })
        val leite = r.lines[0]
        assertEquals(2, leite.qty); assertEquals(1.78, leite.price, 0.001); assertEquals(0.89, leite.unitPrice, 0.001)
        assertEquals(2.98, r.lines[2].price, 0.001) // 3,48 - 0,50
        assertEquals(1, r.lines[3].qty); assertEquals(1.02, r.lines[3].price, 0.001)
    }

    @Test fun `pingo doce style with vat letter after the price and quantity row first`() {
        val r = parseReceipt("""
            PINGO DOCE - DISTRIBUICAO ALIMENTAR
            3 X 0,65
            AGUA LUSO 1,5L              1,95 B
            PAO FORMA S/CODEA           1,39 A
            TOTAL                       3,34
        """.trimIndent().lines())
        assertEquals("pingodoce", r.store)
        assertEquals(listOf(3, 1), r.lines.map { it.qty })
        assertEquals("AGUA LUSO 1,5L", r.lines[0].text)
        assertEquals(0.65, r.lines[0].unitPrice, 0.001)
    }

    @Test fun `unknown layout without a store still yields lines`() {
        val r = parseReceipt(listOf("Arroz agulha 1kg 1,19", "random text", "Total 1,19"))
        assertNull(r.store)
        assertEquals(1, r.lines.size)
        assertEquals("Arroz agulha 1kg", r.lines[0].text)
    }

    private fun item(name: String, aliases: List<String> = emptyList()) = Item("id-$name", name, nameKey(name), aliases = aliases)

    @Test fun `learned names match exactly, abbreviations are guessed, the rest is unknown`() {
        val items = listOf(item("Leite"), item("Iogurte natural"), item("Ketchup", aliases = listOf(nameKey("KETCHUP HEINZ TD 550G"))), item("Chocolate"))
        val m = matchReceipt(parseReceipt(continente), items)
        assertEquals(Match.GUESS, m[0].how); assertEquals("Leite", m[0].item!!.name)
        assertEquals("Iogurte natural", m[1].item!!.name)
        assertEquals(Match.LEARNED, m[2].how)
        assertEquals(Match.NONE, m[3].how) // banana: nothing similar
    }

    @Test fun `ocr spacing inside prices is tolerated`() {
        val r = parseReceipt(listOf("MODELO CONTINENTE", "(C) LEITE MIMO SA MG 1L  0, 89", "2 X 0, 89  1,78", "TOTAL A PAGAR  1,78"))
        assertEquals(1, r.lines.size)
        assertEquals(2, r.lines[0].qty)
        assertEquals(1.78, r.lines[0].price, 0.001)
    }

    @Test fun `a shop page full of prices is not a receipt, an invoice is`() {
        val shop = listOf("Produtos da semana", "Leite Mimosa 1L", "0,89 €", "Iogurte Grego 4x120g  2,29 €", "Cerveja Super Bock 6x33cl  5,49 €")
        assertEquals(false, looksLikeReceipt(shop, parseReceipt(shop)))
        val invoice = listOf("Fatura simplificada FS 123/456", "NIF 502011475", "LEITE MIMOSA MG 1L  0,89", "TOTAL  0,89", "IVA 6%  0,05")
        assertEquals(true, looksLikeReceipt(invoice, parseReceipt(invoice)))
    }

    /** An Auchan photo (rows as the phone read them, store details left out): the camera missed the beer's price. */
    @Test fun auchanProductThatLostItsPriceGetsWhatTheTotalLeaves() {
        val rows = listOf(
            "AUCHAN UISEU", "FAT URA SIPLIFICADA  SQ:391087", "ORIGIHAL", "Ro. Cont.: CONSUMIOOR FINAL",
            "IVA ARTIG0/4T/LT  PRECO  UALOR", "Charcutaria LS", "12 PEPPERONI 2X75G PORM  7.17", "3  X2,39",
            "CervejaS", "I2 KAPUZINER WETSS", "4 volunes  Dib 20 264001", "TOTAL PAGO  10,46", "Visa  0,00", "TROC0",
            "RESUMO DO IVA  &ASE  VALOR", "TAXA", "IVA Liquidado", "23,008 (12) 8,50  1.96", "TOTAL  8,50",
        )
        val r = parseReceipt(rows)
        assertEquals("auchan", r.store)
        assertEquals(10.46, r.total!!, 0.001)
        assertEquals(listOf("PEPPERONI 2X75G PORM", "KAPUZINER WETSS"), r.lines.map { it.text })
        assertEquals(3, r.lines[0].qty); assertEquals(2.39, r.lines[0].unitPrice, 0.001)
        assertEquals(1, r.lines[1].qty); assertEquals(3.29, r.lines[1].price, 0.001)
    }

    /** Two products without a price: the total can't say which costs what, so neither is guessed. */
    @Test fun twoUnpricedProductsAreNotGuessed() {
        val rows = listOf("AUCHAN", "I2 PEPPERONI 2X75G  2,39", "I2 CERVEJA A", "I1 PAO B", "TOTAL PAGO  6,00")
        assertEquals(listOf("PEPPERONI 2X75G"), parseReceipt(rows).lines.map { it.text })
    }

    /** Camera slips seen on photographed receipts, whatever the store. */
    @Test fun ocrSlipsAroundTheTotal() {
        // A stray digit glued to TOTAL.
        val glued = parseReceipt(listOf("PINGO DOCE", "LEITE MG 1L  0,89", "3ToTAL A PAGAR  0,89"))
        assertEquals(0.89, glued.total!!, 0.001)
        assertEquals(listOf("LEITE MG 1L"), glued.lines.map { it.text })
        // The amount misread with junk in front: the bare amount on the next row is the real one.
        val junk = parseReceipt(listOf("CONTINENTE", "(C) PAO  1,20", "(A) OVOS  2,10", "TOTAL  )i3,30", "3,30", "MULTIBANCO  3,30"))
        assertEquals(3.30, junk.total!!, 0.001)
        assertEquals(2, junk.lines.size)
        // A normal total is unaffected, with or without a euro sign or colon.
        assertEquals(4.5, parseReceipt(listOf("MERCADONA", "PAN  4,50", "TOTAL: 4,50 €")).total!!, 0.001)
    }

    @Test fun quantityRowWithTheXLost() {
        // The printed line total agrees: kept.
        val ok = parseReceipt(listOf("PINGO DOCE", "IOGURTE NATURAL", "4  0,35  1,40", "TOTAL  1,40"))
        assertEquals(4, ok.lines.single().qty); assertEquals(1.40, ok.lines.single().price, 0.001)
        // The line total misread (7,17 as 1,17): packs x unit price is used instead.
        val misread = parseReceipt(listOf("AUCHAN", "I2 PEPPERONI 2X75G", "3  2.39  1.17", "TOTAL PAGO  7,17"))
        assertEquals(3, misread.lines.single().qty); assertEquals(7.17, misread.lines.single().price, 0.001)
        // A row with a date or other numbers is not taken for a quantity row.
        assertEquals(0, parseReceipt(listOf("CONTINENTE", "13 11 2026  21:08")).lines.size)
    }

    @Test fun storeNameWithItsFirstLetterMisread() {
        assertEquals("auchan", parseReceipt(listOf("HUCHAN UISEU", "I2 PAO  1,00", "TOTAL PAGO  1,00")).store)
    }

    /** The paid amount is printed twice (TOTAL and the card row); the VAT table's TOTAL is a different, smaller one. */
    @Test fun paidTotalWinsOverTheVatTablesTotal() {
        val rows = listOf("AUCHAN", "I2 PAO  1,00", "I2 LEITE  2,00", "TOTAL PAG0  )3,00", "Visa  3,00", "TROCO  0,00",
            "RESUMO DO IVA", "6,00% (I1)  2,83  0,17", "TOTAL  2,83  0,17")
        assertEquals(3.00, parseReceipt(rows).total!!, 0.001)
        // With the TOTAL row unreadable, the card row still tells what was paid.
        val noTotal = listOf("CONTINENTE", "(C) PAO  1,00", "(A) LEITE  2,00", "T0TAL A PAGAR", "MULTIBANCO  3,00", "IVA 6%  0,17")
        assertEquals(3.00, parseReceipt(noTotal).total!!, 0.001)
    }

    @Test fun misreadLineTotalIsSettledByTheReceiptTotal() {
        // "3 X 2,39 1,17": the printed 7,17 misread. The receipt's total says packs x price was right.
        val r = parseReceipt(listOf("PINGO DOCE", "PEPPERONI 2X75G", "3 X 2,39  1,17", "LEITE  0,89", "TOTAL A PAGAR  8,06"))
        assertEquals(listOf(7.17, 0.89), r.lines.map { it.price })
        // When the printed line total is the one that adds up, it stays.
        val ok = parseReceipt(listOf("PINGO DOCE", "QUEIJO 0,250 kg X 9,99  2,50", "TOTAL A PAGAR  2,50"))
        assertEquals(2.50, ok.lines.single().price, 0.001)
    }

    /** The TOTAL row unreadable: the card row still says what was paid, and the VAT table's TOTAL doesn't win. */
    @Test fun cardRowCarriesTheTotalWhenTotalIsGarbled() {
        val rows = listOf("AUCHAN", "I2 PEPPERONI 2X75G", "3  X2,39  7.17", "I2 CERVEJA WEISS", "ora PDID 20 20400",
            "Visa  10,46", "TROCO  0,00", "RESUMO DO IVA", "23,00% (I2)  8,50", "1.96", "TOTAL  8,50")
        val r = parseReceipt(rows)
        assertEquals(10.46, r.total!!, 0.001)
        assertEquals(listOf(7.17, 3.29), r.lines.map { it.price })
    }

    @Test fun `what was scanned in the shop beats a name read off the receipt`() {
        val hour = 3600_000L
        val now = 100 * hour
        val cart = pt.felipe.compras.data.Purchase(now - hour, "", 4, null, "cart")
        val biscoito = Item("b", "Biscoito Cereais e Leite Continente", nameKey("Biscoito Cereais e Leite Continente"), stock = 5, bought = listOf(cart))
        val cereais = Item("c", "Cereais Recheados Recheados de Leite Pingo Doce", nameKey("Cereais Recheados Recheados de Leite Pingo Doce"))
        val r = parseReceipt(listOf("MODELO CONTINENTE", "(A) BOL PEQ CER LEIT CNT SAQ 6 50G", "4 X 1,99   7,96", "TOTAL A PAGAR 7,96"))
        val items = listOf(cereais, biscoito)
        // Without a cart waiting, the receipt name alone points at the cereais, and that guess is ticked.
        matchReceipt(r, items).single().let { assertEquals("c", it.item!!.id); assertEquals(true, it.tick) }
        // With the biscoitos just bought, they are the line.
        val open = pt.felipe.compras.logic.openPurchases(items, now)
        assertEquals(mapOf("b" to 4), open)
        matchReceipt(r, items, open).single().let { assertEquals("b", it.item!!.id); assertEquals(true, it.tick) }
        // Even when the cereais had wrongly learned that receipt name before.
        val learnedWrong = listOf(cereais.copy(aliases = listOf(nameKey(r.lines[0].text))), biscoito)
        matchReceipt(r, learnedWrong, open).single().let { assertEquals("b", it.item!!.id) }
    }

    @Test fun `a guess outside the cart is suggested, not ticked, and a cart item takes no more lines than its packs`() {
        val milk = Item("m", "Leite meio gordo", nameKey("Leite meio gordo"))
        val choc = Item("x", "Chocolate", nameKey("Chocolate"))
        val r = parseReceipt(listOf("MODELO CONTINENTE", "(C) LEITE MG CNT 1L   0,89", "(C) LEITE MG MIMOSA 1L   0,89", "(A) CHOCOLATE NEGRO CNT   1,29", "TOTAL A PAGAR 3,07"))
        val m = matchReceipt(r, listOf(milk, choc), mapOf("m" to 1))
        assertEquals(listOf("m", "m", "x"), m.map { it.item?.id })
        // One pack of milk was in the cart: the second milk line is only suggested; the chocolate wasn't in the cart.
        assertEquals(listOf(true, false, false), m.map { it.tick })
    }

    @Test fun `weighed lines are flagged`() {
        val r = parseReceipt(listOf("MODELO CONTINENTE", "(C) BANANA IMPORTADA", "1,234 kg X 1,19   1,47", "(C) LEITE MG CNT 1L   0,89", "TOTAL A PAGAR 2,36"))
        assertEquals(listOf(true, false), r.lines.map { it.weighed })
    }
}
