package pt.felipe.compras

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import pt.felipe.compras.stores.StoreException
import pt.felipe.compras.stores.Stores
import pt.felipe.compras.stores.decode
import pt.felipe.compras.stores.parseUnit
import java.net.URI

class StoresTest {
    private fun fx(name: String): String =
        javaClass.classLoader!!.getResource("fixtures/$name")!!.readText()

    @Test fun `each store parser reads id, name, price, link, image and price per unit`() {
        for (store in listOf("continente", "pingodoce", "auchan")) {
            val products = Stores.parse(store, fx("$store-search.html"))
            assertEquals("$store result count", 3, products.size)
            for (p in products) {
                assertTrue("$store id ${p.id}", p.id.matches(Regex("\\d+")))
                assertTrue("$store name", p.name.length > 3)
                assertTrue("$store entities decoded: ${p.name}", !p.name.contains(Regex("&[a-z]+;")))
                assertTrue("$store price", (p.price ?: 0.0) > 0)
                assertEquals("$store link host", Stores.HOSTS[store], URI(p.url).host)
                assertTrue("$store image", p.image.startsWith("https://"))
                assertTrue("$store unit price", (p.unitPrice ?: 0.0) > 0)
                assertTrue("$store unit ${p.unit}", p.unit in setOf("kg", "l", "lt", "un", "dz", "ml"))
            }
        }
    }

    @Test fun `continente reads brand and pack size`() {
        val p = Stores.parse("continente", fx("continente-search.html")).first()
        assertTrue(p.brand.isNotEmpty())
        assertTrue(p.size.any { it.isDigit() })
    }

    @Test fun `auchan names are no longer all caps`() {
        for (p in Stores.parse("auchan", fx("auchan-search.html"))) assertNotEquals(p.name.uppercase(), p.name)
    }

    @Test fun `price per unit in the three store formats`() {
        assertEquals(6.33 to "kg", parseUnit("6,33€/kg"))
        assertEquals(1.75 to "kg", parseUnit("1.75 &euro;/Kg"))
        assertEquals(10.41 to "kg", parseUnit("0.46 Kg | 10,41 €/Kg"))
        assertEquals(null to null, parseUnit("sem preço"))
    }

    @Test fun `html entities are decoded`() {
        assertEquals("Redução & \"Sal\" é", decode("Redu&ccedil;&atilde;o &amp; &quot;Sal&quot; &#233;"))
    }

    @Test fun `product page price from JSON-LD`() = runTest {
        val s = Stores { "<script type=\"application/ld+json\">{\"@type\":\"Product\",\"offers\":{\"price\":\"3.48\"}}</script>" }
        val r = s.price("https://www.continente.pt/produto/x-1.html")
        assertEquals("continente", r.store)
        assertEquals(3.48, r.price, 0.0001)
    }

    @Test fun `product page price from the price element (Pingo Doce)`() = runTest {
        val s = Stores { fx("pingodoce-product.html") }
        assertTrue(s.price("https://www.pingodoce.pt/home/produtos/x-483968.html").price > 0)
    }

    @Test fun `only supported store hosts are fetched`() = runTest {
        val s = Stores { fail("must not fetch"); "" }
        try { s.price("https://example.com/x"); fail() } catch (e: StoreException) { assertTrue(e.message!!.contains("not allowed")) }
        try { s.search("lidl", "leite"); fail() } catch (e: StoreException) { assertTrue(e.message!!.contains("Unknown store")) }
    }

    @Test fun `search uses the store's search page and filters incomplete results`() = runTest {
        var asked = ""
        val s = Stores { url -> asked = url; fx("auchan-search.html") }
        val r = s.search("auchan", "leite meio gordo")
        assertEquals("https://www.auchan.pt/pt/pesquisa?q=leite+meio+gordo", asked)
        assertEquals(3, r.size)
    }

    @Test fun `a product shown twice on the page comes back once`() = kotlinx.coroutines.test.runTest {
        val page = fx("continente-search.html")
        val twice = Stores { page + page }.search("continente", "ketchup")
        val once = Stores { page }.search("continente", "ketchup")
        org.junit.Assert.assertEquals(once.map { it.id }, twice.map { it.id })
        org.junit.Assert.assertEquals(twice.size, twice.map { it.id }.distinct().size)
    }
}
