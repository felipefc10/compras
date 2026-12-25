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
import pt.felipe.compras.logic.marketsWith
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

    @Test fun `a shorter name for the same brand and size is the same product, unless the word left out matters`() {
        val tapioca = Product(id = "au", name = "TAPIOCA DA TERRINHA HIDRATADA BRANCA 500G", brand = "DA TERRINHA")
        val pd = Product(id = "pd", name = "Tapioca Hidratada", brand = "Da Terrinha", size = "0.5 Kg", price = 2.6)
        assertEquals("pd", sameProduct(tapioca, listOf(pd))?.id)
        // Another size, or no size to compare: not sure enough.
        assertNull(sameProduct(tapioca, listOf(pd.copy(size = "1 Kg"))))
        assertNull(sameProduct(tapioca.copy(name = "Tapioca Da Terrinha Hidratada Branca"), listOf(pd.copy(size = ""))))
        // A flavour or a "com ..." left out is another product.
        val strawberry = Product(id = "y", name = "Iogurte Grego Morango Oikos", brand = "Oikos", size = "4x110g")
        assertNull(sameProduct(strawberry, listOf(Product(id = "g", name = "Iogurte Grego Oikos", brand = "Oikos", size = "4x110 g"))))
        val oats = Product(id = "o", name = "Massa Esparguete Integral com Aveia Milaneza", brand = "Milaneza", size = "500 gr")
        assertNull(sameProduct(oats, listOf(Product(id = "p", name = "Massa Esparguete Integral Milaneza", brand = "Milaneza", size = "0.5 Kg"))))
        // Only one word left in the shorter name says too little.
        assertNull(sameProduct(Product(id = "t", name = "Tapioca Hidratada 500g", brand = "Da Terrinha"), listOf(pd.copy(name = "Tapioca"))))
    }

    @Test fun `a product already linked to the barcode is used without searching by name`() = runTest {
        val api = Fake(emptyMap())
        val saved = Product(id = "pd9", name = "Tapioca Hidratada", brand = "Da Terrinha", size = "0.5 Kg", url = "https://www.pingodoce.pt/x.html", ean = "7898994081623")
        val item = Item(id = "i", name = "Tapioca", nameKey = "tapioca", products = mapOf("pingodoce" to MarketEntry(picks = listOf(saved))))
        val known = Product(id = "au", name = "Tapioca Hidratada Branca", brand = "Da Terrinha", size = "500 g")
        val linked = pt.felipe.compras.logic.savedAt(listOf(item), "pingodoce", "7898994081623", known)
        assertEquals("pd9", productAt(api, "pingodoce", "7898994081623", known, linked)?.id)
        assertEquals(emptyList<String>(), api.asked)
        // Chosen by hand (no barcode saved): the item with the barcode, the one product of that brand and size there.
        val byHand = item.copy(eans = listOf("7898994081623"), products = mapOf("pingodoce" to MarketEntry(picks = listOf(saved.copy(ean = "")))))
        assertEquals("pd9", pt.felipe.compras.logic.savedAt(listOf(byHand), "pingodoce", "7898994081623", known)?.id)
        // Another brand chosen there is not it.
        val other = byHand.copy(products = mapOf("pingodoce" to MarketEntry(picks = listOf(saved.copy(ean = "", brand = "Yoki")))))
        assertNull(pt.felipe.compras.logic.savedAt(listOf(other), "pingodoce", "7898994081623", known))
        assertNull(pt.felipe.compras.logic.savedAt(listOf(item), "pingodoce", "5601234567890", known))
    }

    @Test fun `each store's name for the product gets its turn`() = runTest {
        val pd = Product(id = "pd", name = "Tapioca Hidratada", brand = "Da Terrinha", size = "0.5 Kg", price = 2.6)
        val api = Fake(mapOf("pingodoce" to listOf(pd)))
        val continente = Product(id = "c", name = "Tapioca Hidratada sem Glúten Da Terrinha", brand = "Da Terrinha", size = "emb. 500 gr")
        val auchan = Product(id = "a", name = "TAPIOCA DA TERRINHA HIDRATADA BRANCA 500G", brand = "DA TERRINHA")
        assertNull(productAt(api, "pingodoce", "7898994081623", continente))
        assertEquals("pd", pt.felipe.compras.logic.productByNames(api, "pingodoce", "7898994081623", listOf(continente, auchan, null), emptyList())?.id)
    }

    @Test fun `a barcode search that answers with something else is not kept`() = runTest {
        val api = Fake(mapOf("continente" to listOf(Product(id = "z", name = "Detergente Loiça Fairy", brand = "Fairy", price = 3.0))))
        assertNull(productAt(api, "continente", ean, president))
    }

    @Test fun `a barcode known by a foreign name is still the product of the same brand`() = runTest {
        val api = Fake(mapOf("continente" to listOf(Product(id = "m", name = "Maionese Top Down", brand = "Heinz", price = 2.5))))
        assertEquals("m", productAt(api, "continente", "87157932", Product(id = "87157932", name = "Heinz mayonesa", brand = "Heinz"))?.id)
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

    @Test fun `the item called just that comes before longer names on the list`() {
        fun item(name: String, onList: Boolean) = Item(id = name, name = name, nameKey = nameKey(name), onList = onList)
        val items = listOf(item("Arroz de leite", true), item("Leite de coco", true), item("Leite", false))
        assertEquals(listOf("Leite", "Leite de coco", "Arroz de leite"), findItems(items, "leite").map { it.name })
    }

    @Test fun `an item for every store stays in every store when a product is found at one`() {
        val item = Item(id = "a", name = "Arroz", nameKey = "arroz")
        assertEquals(emptyList<String>(), marketsWith(item, listOf("auchan")))
        assertEquals(listOf("lidl", "auchan"), marketsWith(item.copy(markets = listOf("lidl")), listOf("auchan", "lidl")))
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
        fun milk(vararg bought: pt.felipe.compras.data.Purchase) = Item(id = "m", name = "Leite", nameKey = "leite", stock = 6, bought = bought.toList())
        fun cart(qty: Int, market: String = "continente", at: Long = now - hour) = pt.felipe.compras.data.Purchase(at, market, qty, 0.89, "cart")
        fun adds(i: Item, qty: Int, key: String, market: String? = "continente") = pt.felipe.compras.logic.receiptAdds(i, qty, key, market, 0.99, now)
        // "Terminar compras" counted 6, then its receipt: nothing more, and the purchase now has the receipt's price.
        adds(milk(cart(6)), 6, "r:1").let { (add, bought) -> assertEquals(0, add); assertEquals(listOf(6 to 0.99), bought.map { it.qty to it.price }) }
        // The receipt says 5: one comes off.
        assertEquals(-1, adds(milk(cart(6)), 5, "r:1").first)
        // Unless some receipt lines were left out: the missing pack may just be a line not given to this item.
        assertEquals(0, pt.felipe.compras.logic.receiptAdds(milk(cart(6)), 5, "r:1", "continente", 0.99, now, partial = true).first)
        // A second receipt the same day is a new purchase, added in full; put-away then knows about all 8.
        adds(milk(cart(6)), 6, "r:1").second.let { confirmed ->
            val (add, bought) = adds(milk(*confirmed.toTypedArray()), 2, "r:2")
            assertEquals(2, add)
            assertEquals(8, pt.felipe.compras.logic.alreadyCounted(milk(*bought.toTypedArray()), now))
            // The same receipt read twice adds nothing.
            assertEquals(0, adds(milk(*bought.toTypedArray()), 2, "r:2").first)
        }
        // Two shops the same day, each finished in the app: each receipt confirms its own.
        val two = milk(cart(2, "continente", now - 3 * hour), cart(3, "intermarche"))
        assertEquals(0, adds(two, 2, "r:c", "continente").first)
        assertEquals(0, adds(two, 3, "r:i", "intermarche").first)
        // A receipt from a shop nothing was finished at is a purchase of its own.
        assertEquals(4, adds(milk(cart(2, "continente")), 4, "r:i", "intermarche").first)
        // Packs scanned in "Arrumar compras" on top of a finished cart belong to that purchase.
        val extra = milk(*pt.felipe.compras.logic.afterScan(milk(cart(2)), 1, now).toTypedArray())
        assertEquals(0, adds(extra, 3, "r:1").first)
        // The same receipt read again days later still adds nothing.
        adds(milk(cart(6)), 6, "r:1").second.let { b -> assertEquals(0, pt.felipe.compras.logic.receiptAdds(milk(*b.toTypedArray()), 6, "r:1", "continente", 0.99, now + 72 * hour).first) }
        // Yesterday's purchase has nothing to do with today's receipt.
        assertEquals(4, adds(milk(cart(6, at = now - 30 * hour)), 4, "r:1").first)
        // Bought with an older version of the app: only the "last bought" fields are there.
        val old = Item(id = "m", name = "Leite", nameKey = "leite", stock = 6, lastBought = now - hour, lastBoughtQty = 6, lastBoughtBy = "cart")
        assertEquals(0, adds(old, 6, "r:1").first)
        // Two receipts with different lines have different keys.
        val a = pt.felipe.compras.logic.parseReceipt(listOf("CONTINENTE", "LEITE MEIO GORDO 1L   5,40", "TOTAL   5,40"))
        val b = pt.felipe.compras.logic.parseReceipt(listOf("CONTINENTE", "LEITE MEIO GORDO 1L   0,90", "TOTAL   0,90"))
        assertEquals(pt.felipe.compras.logic.receiptKey(a), pt.felipe.compras.logic.receiptKey(a.copy()))
        assertEquals(false, pt.felipe.compras.logic.receiptKey(a) == pt.felipe.compras.logic.receiptKey(b))
    }

    @Test fun `the same items are compared across shops`() {
        fun item(id: String, qty: String = "", vararg prices: Pair<String, Double>) = Item(
            id = id, name = id, nameKey = id, onList = true, qty = qty,
            products = prices.associate { (m, v) -> m to MarketEntry(manual = v) },
        )
        val list = listOf(
            item("leite", "6", "continente" to 0.89, "pingodoce" to 0.85, "auchan" to 0.95),
            item("pao", "", "continente" to 1.29, "pingodoce" to 1.35),
            item("queijo", "", "continente" to 2.49, "pingodoce" to 2.59, "auchan" to 2.19),
            item("sal", "", "continente" to 0.50),
            item("vela"),
        )
        val c = pt.felipe.compras.logic.compareShops(list, listOf("continente", "pingodoce", "auchan", "wells"))!!
        // Only the leite and the queijo have a price at all three; wells has none.
        assertEquals(listOf("pingodoce" to 7.69, "continente" to 7.83, "auchan" to 7.89), c.shops)
        assertEquals(2 to 5, c.items to c.of)
        // With one more item on the list, Auchan prices too few of them and is left out.
        val longer = list + item("arroz", "", "continente" to 1.00, "pingodoce" to 1.10) + item("massa", "", "continente" to 1.00, "pingodoce" to 0.80)
        assertEquals(listOf("pingodoce", "continente"), pt.felipe.compras.logic.compareShops(longer, listOf("continente", "pingodoce", "auchan"))!!.shops.map { it.first })
        assertNull(pt.felipe.compras.logic.compareShops(list.takeLast(2), listOf("continente", "pingodoce")))
    }

    @Test fun `spending adds up per month and market`() {
        val zone = java.time.ZoneId.of("UTC")
        fun at(day: String) = java.time.LocalDate.parse(day).atStartOfDay(zone).toInstant().toEpochMilli()
        fun p(day: String, market: String, qty: Int, price: Double?) = pt.felipe.compras.data.Purchase(at(day), market, qty, price, "r:x")
        val items = listOf(
            Item(id = "a", name = "a", nameKey = "a", bought = listOf(p("2026-10-03", "continente", 2, 1.50), p("2026-11-02", "continente", 1, 1.60))),
            Item(id = "b", name = "b", nameKey = "b", bought = listOf(p("2026-11-05", "intermarche", 3, 2.00), p("2026-11-09", "", 1, null))),
        )
        val s = pt.felipe.compras.logic.spending(items, zone)
        assertEquals(listOf("2026-11", "2026-10"), s.map { it.month })
        assertEquals(7.60, s[0].total, 0.001)
        assertEquals(listOf("intermarche" to 6.0, "continente" to 1.6), s[0].byMarket)
        assertEquals(1, s[0].unpriced)
        assertEquals(3.0, s[1].total, 0.001)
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
