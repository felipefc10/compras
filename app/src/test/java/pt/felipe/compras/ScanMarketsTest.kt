package pt.felipe.compras

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.findItems
import pt.felipe.compras.logic.packSize
import pt.felipe.compras.logic.productAt
import pt.felipe.compras.logic.sameProduct
import pt.felipe.compras.stores.PriceResult
import pt.felipe.compras.stores.StoreApi

/** A barcode scanned at home is found at every market that sells that brand. */
class ScanMarketsTest {
    private val ean = "3228021170039"
    private val president = Product(id = "c1", name = "Queijo Emmental Ralado Président", brand = "Président", size = "200 g", price = 2.49)

    private class Fake(val byQuery: Map<String, List<Product>>) : StoreApi {
        val asked = mutableListOf<String>()
        override suspend fun search(store: String, query: String): List<Product> {
            asked += "$store:$query"
            return byQuery["$store:$query"] ?: byQuery[store] ?: emptyList()
        }
        override suspend fun price(url: String) = PriceResult("", 0.0, true)
    }

    @Test fun `pack sizes read the same in any unit`() {
        assertEquals(200.0 to "g", packSize("200 g"))
        assertEquals(200.0 to "g", packSize("Queijo 0,2kg"))
        assertEquals(6000.0 to "ml", packSize("Leite 6x1L"))
        assertEquals(330.0 to "ml", packSize("33cl"))
        assertNull(packSize("Queijo emmental"))
    }

    @Test fun `the same brand, thing and size is the same product`() {
        val results = listOf(
            Product(id = "a", name = "Queijo Emmental Ralado Pingo Doce 200 g", brand = "Pingo Doce", price = 1.79),
            Product(id = "b", name = "Queijo Emmental Ralado PRÉSIDENT", brand = "PRÉSIDENT", size = "0.2 kg", price = 2.59),
            Product(id = "c", name = "Queijo Emmental Ralado Président", brand = "Président", size = "150 g", price = 1.99),
            Product(id = "d", name = "Manteiga Président com sal", brand = "Président", size = "200 g", price = 2.99),
        )
        assertEquals("b", sameProduct(president, results)?.id)
        // Same brand and size, another variety.
        val lactose = Product(id = "l", name = "Leite UHT Meio Gordo sem Lactose Mimosa", brand = "Mimosa", size = "1 lt")
        assertNull(sameProduct(lactose, listOf(Product(id = "m", name = "Leite UHT Meio Gordo Bem Especial Cálcio Mimosa", brand = "Mimosa", size = "1 L"))))
        // One describing word of difference is another product.
        val oats = Product(id = "o", name = "Massa Esparguete Integral com Aveia Milaneza", brand = "Milaneza", size = "500 gr")
        assertNull(sameProduct(oats, listOf(Product(id = "p", name = "Massa Esparguete Integral Milaneza", brand = "Milaneza", size = "0.5 Kg"))))
        // Only the store's own brand there: nothing to assign.
        assertNull(sameProduct(president, results.take(1)))
        // A store-brand product never matches elsewhere.
        assertNull(sameProduct(Product(id = "x", name = "Queijo Emmental Continente", brand = "Continente"), results))
    }

    @Test fun `stores that search by barcode are asked for the barcode, the others by name`() = runTest {
        val api = Fake(mapOf(
            "auchan:$ean" to listOf(Product(id = "au1", name = "Queijo Président Emmental Ralado 200g", brand = "Président", price = 2.55)),
            "pingodoce" to listOf(Product(id = "pd1", name = "Queijo Emmental Ralado Président", brand = "Président", size = "200 g", price = 2.59)),
        ))
        assertEquals("au1", productAt(api, "auchan", ean, president)?.id)
        assertEquals(ean, productAt(api, "auchan", ean, president)?.ean)
        assertEquals("pd1", productAt(api, "pingodoce", ean, president)?.id)
        assertEquals("pingodoce:queijo emmental ralado Président", api.asked.last())
        // An 8-digit code the store keeps with leading zeros.
        val short = Fake(mapOf("continente:0000080177173" to listOf(Product(id = "n", name = "Creme para Barrar Nutella", brand = "Nutella", price = 4.49))))
        assertEquals("n", productAt(short, "continente", "80177173", null)?.id)
        // Not sold there.
        assertNull(productAt(api, "continente", ean, president))
        // Unknown everywhere: a name search needs to know what the product is.
        assertNull(productAt(api, "pingodoce", ean, null))
    }

    @Test fun `a barcode search that answers with something else is not kept`() = runTest {
        val api = Fake(mapOf("continente" to listOf(Product(id = "z", name = "Detergente Loiça Fairy", brand = "Fairy", price = 3.0))))
        assertNull(productAt(api, "continente", ean, president))
    }

    @Test fun `a short barcode is the same with or without leading zeros`() {
        val nutella = Item(id = "n", name = "Nutella", nameKey = "nutella", products = mapOf("continente" to MarketEntry(picks = listOf(Product(id = "p", name = "Nutella", ean = "0000080177173")))))
        val cola = Item(id = "c", name = "Cola", nameKey = "cola", eans = listOf("049000050103"))
        assertEquals("n", pt.felipe.compras.logic.findByEan(listOf(nutella, cola), "80177173", null)?.first?.id)
        assertEquals("c", pt.felipe.compras.logic.findByEan(listOf(nutella, cola), "0049000050103", null)?.first?.id)
        assertNull(pt.felipe.compras.logic.findByEan(listOf(nutella, cola), "000", null))
    }

    @Test fun `stock search looks at names, receipt names and brands`() {
        fun item(name: String, aliases: List<String> = emptyList(), pick: Product? = null) = Item(
            id = name, name = name, nameKey = nameKey(name), stock = 1, aliases = aliases,
            products = pick?.let { mapOf("continente" to MarketEntry(picks = listOf(it))) } ?: emptyMap(),
        )
        val items = listOf(item("Queijo emmental", pick = president), item("Leite meio gordo", aliases = listOf("leit uht mg")), item("Açúcar"))
        assertEquals(listOf("Queijo emmental"), findItems(items, "presid").map { it.name })
        assertEquals(listOf("Leite meio gordo"), findItems(items, "uht").map { it.name })
        assertEquals(listOf("Açúcar"), findItems(items, "ACUCAR").map { it.name })
        assertEquals(3, findItems(items, "  ").size)
    }

    @Test fun `a pack that stays in view is one scan`() {
        val tally = pt.felipe.compras.logic.PutAway(gapMs = 1500)
        assertEquals(true, tally.accept("111", 0))
        // Seen again every 300 ms for 3 seconds: still the same pack.
        for (t in 300..3000 step 300) assertEquals(false, tally.accept("111", t.toLong()))
        // Out of view for a moment, then the next pack of the same thing.
        assertEquals(true, tally.accept("111", 3000 + 1600))
        assertEquals(true, tally.accept("222", 4700))
    }

    @Test fun `a search that reads nothing keeps the cheapest price it had`() = runTest {
        val had = MarketEntry(mode = pt.felipe.compras.data.Mode.CHEAPEST, term = "leite", best = Product(id = "b", name = "Leite", price = 0.89), checkedAt = 5)
        assertEquals(had, pt.felipe.compras.logic.refreshEntry(had, "continente", Fake(emptyMap()), now = 99))
    }

    @Test fun `another receipt is another purchase, the receipt of a finished cart is not`() {
        val hour = 3600_000L
        val now = 100 * hour
        fun milk(qty: Int, by: String, at: Long) = Item(id = "m", name = "Leite", nameKey = "leite", stock = 6, lastBought = at, lastBoughtQty = qty, lastBoughtBy = by)
        fun adds(i: Item, qty: Int, key: String, at: Long) = pt.felipe.compras.logic.receiptAdds(i, qty, key, at)
        // "Terminar compras" counted 6, then its receipt: nothing more. The receipt says 5: one comes off.
        assertEquals(0 to 6, adds(milk(6, "cart", now - hour), 6, "r:1", now))
        assertEquals(-1 to 5, adds(milk(6, "cart", now - hour), 5, "r:1", now))
        // A second receipt the same day is a new purchase, added in full; put-away then knows about all 8.
        assertEquals(2 to 8, adds(milk(6, "r:1", now - hour), 2, "r:2", now))
        // The same receipt read twice adds nothing.
        assertEquals(0 to 6, adds(milk(6, "r:1", now - hour), 6, "r:1", now))
        // Packs scanned in "Arrumar compras", then the receipt of that purchase.
        assertEquals(1 to 3, adds(milk(2, "scan", now - hour), 3, "r:1", now))
        // Yesterday's purchase has nothing to do with today's receipt.
        assertEquals(4 to 4, adds(milk(6, "cart", now - 30 * hour), 4, "r:1", now))
        // Two receipts with different lines have different keys.
        val a = pt.felipe.compras.logic.parseReceipt(listOf("CONTINENTE", "LEITE MEIO GORDO 1L   5,40", "TOTAL   5,40"))
        val b = pt.felipe.compras.logic.parseReceipt(listOf("CONTINENTE", "LEITE MEIO GORDO 1L   0,90", "TOTAL   0,90"))
        assertEquals(pt.felipe.compras.logic.receiptKey(a), pt.felipe.compras.logic.receiptKey(a.copy()))
        assertEquals(false, pt.felipe.compras.logic.receiptKey(a) == pt.felipe.compras.logic.receiptKey(b))
    }

    @Test fun `savings printed under a price that is already reduced are not taken off again`() {
        val r = pt.felipe.compras.logic.parseReceipt(listOf(
            "CONTINENTE", "(C) REF C/GAS GUARANA 1,5LT", "2 X 0,99  1,98", "POUPANCA  1,00", "NS VALOR DE DEPOSITO UN", "2 X 0,10  0,20",
            "(C) VINAGRE DE LIMPEZA 0,95", "SUBTOTAL  3,13", "Desconto Cartao Utilizado  3,00", "TOTAL A PAGAR  0,13",
        ))
        assertEquals(listOf(1.98, 0.95), r.lines.map { it.price })
        assertEquals(0.99, r.lines.first().unitPrice, 0.001)
    }

    @Test fun `an intermarche receipt with a weighed item and no own-brand product`() {
        val r = pt.felipe.compras.logic.parseReceipt(listOf(
            "SUPERLOJA SUPERMERCADOS LDA", "FATURA SIMPLIFICADA", "ARTIGO(S) Preço IVA", "*JARDINEIRA NOVILHO.",
            "0,832 kg X 11,99EURO/ kg Eur9,98 A", "*FOFINHO DOCEDIA REDO Eur1,30 B", "*FOFINHO DOCEDIA REDO Eur1,30 B",
            "3 Art., COM TOTAL DE Eur12,58", "MULTIBANCO Eur12,58",
        ))
        assertEquals("intermarche", r.store)
        assertEquals(listOf("JARDINEIRA NOVILHO." to 9.98, "FOFINHO DOCEDIA REDO" to 2.60), r.lines.map { it.text to it.price })
        assertEquals(listOf(1, 2), r.lines.map { it.qty })
    }

    @Test fun `a discount row written as DESC takes off the line above`() {
        val r = pt.felipe.compras.logic.parseReceipt(listOf("CONTINENTE", "LEITE MEIO GORDO 1L   5,40", "DESC. IMEDIATO   0,50", "DESCAFEINADO 250G   2,99", "TOTAL   7,89"))
        assertEquals(listOf(4.90, 2.99), r.lines.map { it.price })
    }
}
