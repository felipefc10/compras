package pt.felipe.compras

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.cartTotal
import pt.felipe.compras.logic.findByEan
import pt.felipe.compras.logic.refreshEntry
import pt.felipe.compras.stores.PriceResult
import pt.felipe.compras.stores.StoreApi
import pt.felipe.compras.stores.Stores

class BarcodeAndCartTest {
    private fun item(name: String, products: Map<String, MarketEntry> = emptyMap(), qty: String = "", inCart: Boolean = true) =
        Item("id-$name", name, nameKey(name), products = products, qty = qty, onList = true, inCart = inCart)

    private fun entry(price: Double?, ean: String = "", url: String = "") =
        MarketEntry(picks = listOf(Product(ean.ifBlank { "p" }, "P", price = price, ean = ean, url = url)))

    @Test fun `a scanned barcode finds its item, preferring the current market`() {
        val ketchup = item("Ketchup", mapOf("continente" to entry(2.99, "8715700423852"), "mercadona" to entry(1.5, "8715700423852")))
        val leite = item("Leite", mapOf("continente" to entry(0.85, "5601312000001")))
        val all = listOf(ketchup, leite)
        assertEquals("Ketchup" to "mercadona", findByEan(all, "8715700423852", "mercadona")!!.let { it.first.name to it.second })
        assertEquals("continente", findByEan(all, "8715700423852", null)!!.second)
        assertEquals("Leite", findByEan(all, "5601312000001", "auchan")!!.first.name)
        assertNull(findByEan(all, "0000000000000", "continente"))
        assertNull(findByEan(all, "", "continente"))
    }

    @Test fun `cart total uses the current market price times quantity and counts items without price`() {
        val cart = listOf(
            item("A", mapOf("mercadona" to MarketEntry(manual = 1.29)), qty = "2"),
            item("B", mapOf("mercadona" to entry(3.10))),
            item("C"),
        )
        val t = cartTotal(cart, "mercadona")
        assertEquals(5.68, t.sum, 0.0001)
        assertEquals(2, t.priced)
        assertEquals(1, t.missing)
        assertEquals(0, cartTotal(emptyList(), "mercadona").priced)
    }

    @Test fun `typed prices for scanned products survive the daily refresh`() = runTest {
        val api = object : StoreApi {
            override suspend fun search(store: String, query: String) = emptyList<Product>()
            override suspend fun price(url: String): PriceResult = throw AssertionError("must not fetch a product without a page")
        }
        val out = refreshEntry(entry(1.79, "5601234567890"), "mercadona", api)
        assertEquals(1.79, out.picks[0].price!!, 0.0)
    }

    @Test fun `refresh records the barcode found on the product page`() = runTest {
        val api = object : StoreApi {
            override suspend fun search(store: String, query: String) = emptyList<Product>()
            override suspend fun price(url: String) = PriceResult("continente", 2.99, true, "8715700423852")
        }
        val out = refreshEntry(entry(2.99, url = "https://www.continente.pt/produto/x.html"), "continente", api)
        assertEquals("8715700423852", out.picks[0].ean)
    }

    @Test fun `product pages report their barcode`() = runTest {
        val s = Stores { "<script type=\"application/ld+json\">{\"@type\":\"Product\",\"gtin13\":\"8715700423852\",\"offers\":{\"price\":\"3.48\"}}</script>" }
        assertEquals("8715700423852", s.price("https://www.continente.pt/produto/x-1.html").ean)
    }

    @Test fun `barcode lookup uses the store search for Continente and Auchan`() = runTest {
        val fixture = javaClass.classLoader!!.getResource("fixtures/continente-search.html")!!.readText()
        var asked = ""
        val p = Stores { url -> asked = url; fixture }.byBarcode("continente", "8715700423852")!!
        assertTrue(asked.endsWith("q=8715700423852"))
        assertEquals("8715700423852", p.ean)
        assertTrue((p.price ?: 0.0) > 0)
    }

    @Test fun `barcode lookup falls back to Open Food Facts elsewhere`() = runTest {
        val off = """{"code":"8715700423852","product":{"brands":"H.J. Heinz B.V.","product_name":"Tomato ketchup","quantity":"550 g","image_front_small_url":"https://img/x.jpg"},"status":1}"""
        var asked = ""
        val p = Stores { url -> asked = url; off }.byBarcode("mercadona", "8715700423852")!!
        assertTrue(asked.contains("openfoodfacts.org/api/v2/product/8715700423852"))
        assertEquals("Tomato ketchup H.J. Heinz B.V.", p.name)
        assertEquals("550 g", p.size)
        assertNull(p.price)
        assertNull(Stores { """{"status":0}""" }.byBarcode("mercadona", "5601234567890"))
        assertNull(Stores { "x" }.byBarcode("mercadona", "123"))
    }
}
