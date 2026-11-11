package pt.felipe.compras

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.Seed
import pt.felipe.compras.data.entryFrom
import pt.felipe.compras.data.itemFrom
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import pt.felipe.compras.logic.STALE_MS
import pt.felipe.compras.logic.bestMarket
import pt.felipe.compras.logic.cheapestOf
import pt.felipe.compras.logic.displayPrice
import pt.felipe.compras.logic.groupItems
import pt.felipe.compras.logic.listTotal
import pt.felipe.compras.logic.matchesFilter
import pt.felipe.compras.logic.needsRefresh
import pt.felipe.compras.logic.priceAt
import pt.felipe.compras.logic.qtyNumber
import pt.felipe.compras.logic.refreshEntry
import pt.felipe.compras.stores.PriceResult
import pt.felipe.compras.stores.StoreApi

class LogicTest {
    private var n = 0
    private fun item(
        name: String = "Item ${++n}", category: String = "Mercearia", markets: List<String> = emptyList(),
        preferred: String? = null, products: Map<String, MarketEntry> = emptyMap(), onList: Boolean = true,
        inCart: Boolean = false, qty: String = "",
    ) = Item("t${++n}", name, nameKey(name), category, "", qty, markets, preferred, products, onList, inCart)

    private fun pick(price: Double, available: Boolean = true) =
        MarketEntry(Mode.PICK, listOf(Product("p", "X", price = price, available = available)), checkedAt = System.currentTimeMillis())

    private fun names(g: pt.felipe.compras.logic.Groups) = g.sections.flatMap { it.second.map(Item::name) }

    private val anywhere = item("Anywhere")
    private val onlyCnt = item("Only CNT", markets = listOf("continente"))
    private val both = item("Both, prefers PD", markets = listOf("continente", "pingodoce"), preferred = "pingodoce")
    private val bought = item("Bought", onList = false)
    private val inCart = item("In cart", markets = listOf("pingodoce"), inCart = true)
    private val all = listOf(anywhere, onlyCnt, both, bought, inCart)

    @Test fun `Todos shows every open item`() {
        val g = groupItems(all, null)
        assertEquals(listOf("Anywhere", "Both, prefers PD", "Only CNT"), names(g).sorted())
        assertEquals(0, g.hidden)
        assertEquals(listOf("In cart"), g.cart.map(Item::name))
    }

    @Test fun `a market shows its items and unassigned ones, and moves items preferred elsewhere down`() {
        val g = groupItems(all, "continente")
        assertEquals(listOf("Anywhere", "Only CNT"), names(g).sorted())
        assertEquals(listOf("Both, prefers PD"), g.elsewhere.map(Item::name))
    }

    @Test fun `the preferred market shows the item normally, other markets hide it`() {
        assertTrue("Both, prefers PD" in names(groupItems(all, "pingodoce")))
        val g = groupItems(all, "mercadona")
        assertEquals(listOf("Anywhere"), names(g))
        assertEquals(2, g.hidden)
    }

    @Test fun `a preferred market that was later unticked is ignored`() {
        val stale = item("Stale", markets = listOf("continente"), preferred = "pingodoce")
        assertEquals(listOf("Stale"), names(groupItems(listOf(stale), "continente")))
    }

    @Test fun `cart items never appear in the main list`() {
        assertFalse("In cart" in names(groupItems(all, "pingodoce")))
    }

    @Test fun `unknown categories go to Outros and sections follow the aisle order`() {
        val g = groupItems(listOf(item(category = "Weird"), item(category = "Bebidas"), item(category = "Padaria")), null)
        assertEquals(listOf("Padaria", "Bebidas", "Outros"), g.sections.map { it.first })
    }

    @Test fun `cheapest available pick wins and sold-out picks are skipped`() {
        val e = MarketEntry(picks = listOf(
            Product("a", "A", price = 1.5), Product("b", "B", price = 0.9, available = false), Product("c", "C", price = 1.2),
        ))
        assertEquals(1.2, priceAt(item(products = mapOf("continente" to e)), "continente")!!.price, 0.0)
    }

    @Test fun `typed price is a fallback and a chosen product wins over it`() {
        val manual = priceAt(item(products = mapOf("mercadona" to MarketEntry(manual = 1.29))), "mercadona")!!
        assertEquals(1.29, manual.price, 0.0); assertTrue(manual.manual)
        assertEquals(2.0, priceAt(item(products = mapOf("continente" to pick(2.0).copy(manual = 9.0))), "continente")!!.price, 0.0)
        assertNull(priceAt(item(), "continente"))
    }

    @Test fun `row price - market view, else preferred, else cheapest`() {
        val it = item(markets = listOf("continente", "pingodoce"), products = mapOf("continente" to pick(3.0), "pingodoce" to pick(2.0)))
        assertEquals(3.0, displayPrice(it, "continente")!!.price, 0.0)
        assertNull(displayPrice(it, "continente")!!.market)
        assertEquals("pingodoce", displayPrice(it, null)!!.market)
        assertEquals("continente", displayPrice(it.copy(preferred = "continente"), null)!!.market)
        assertEquals("pingodoce", bestMarket(it)!!.first)
    }

    @Test fun `total counts the packs the row plans for things tracked at home`() {
        val low = item(products = mapOf("continente" to pick(1.0))).copy(stock = 0, minStock = 6)
        val t = listTotal(groupItems(listOf(low), "continente").sections, "continente")
        assertEquals(6.0, t.sum, 0.0001)
    }

    @Test fun `total multiplies by quantity and counts only priced items`() {
        val a = item(qty = "2", products = mapOf("continente" to pick(1.29)))
        val b = item(qty = "1,5 kg", products = mapOf("continente" to pick(2.0)))
        val t = listTotal(groupItems(listOf(a, b, item()), "continente").sections, "continente")
        assertEquals(5.58, t.sum, 0.0001); assertEquals(2, t.priced)
        assertEquals(1.0, qtyNumber(""), 0.0); assertEquals(1.0, qtyNumber("abc"), 0.0); assertEquals(1.0, qtyNumber("500"), 0.0)
    }

    @Test fun `o mais barato compares price per kg and honours word filters`() {
        val r = listOf(
            Product("1", "Leite Meio Gordo 6x1L", "Mimosa", "6 x 1 lt", 6.0, unitPrice = 1.0),
            Product("2", "Leite Meio Gordo 1L", "Continente", "1 lt", 0.85, unitPrice = 0.85),
            Product("3", "Leite Chocolate 1L", "Agros", "1 lt", 0.7, unitPrice = 0.7),
        )
        assertEquals("3", cheapestOf(r, "")!!.id)
        assertEquals("2", cheapestOf(r, "meio gordo")!!.id)
        assertEquals("2", cheapestOf(r, "-chocolate")!!.id)
        assertEquals("1", cheapestOf(r, "mimosa")!!.id)
        assertNull(cheapestOf(r, "inexistente"))
        assertTrue(matchesFilter(r[0], "GORDO"))
    }

    @Test fun `only stale entries with something to check are refreshed`() {
        val now = System.currentTimeMillis()
        assertFalse(needsRefresh(item(products = mapOf("continente" to pick(1.0).copy(checkedAt = now))), "continente", now))
        assertTrue(needsRefresh(item(products = mapOf("continente" to pick(1.0).copy(checkedAt = now - STALE_MS - 1))), "continente", now))
        assertFalse(needsRefresh(item(products = mapOf("mercadona" to MarketEntry(manual = 1.0))), "mercadona", now))
    }

    private fun api(price: (String) -> PriceResult) = object : StoreApi {
        override suspend fun search(store: String, query: String) = emptyList<Product>()
        override suspend fun price(url: String) = price(url)
    }

    @Test fun `refresh updates the price and recomputes price per kg from the pack size`() = runTest {
        val entry = MarketEntry(picks = listOf(Product("a", "A", url = "u", price = 2.99, unitPrice = 6.5)))
        val out = refreshEntry(entry, "continente", api { PriceResult("continente", 3.25, true) })
        assertEquals(3.25, out.picks[0].price!!, 0.0)
        assertEquals(7.07, out.picks[0].unitPrice!!, 0.0)
        assertTrue(out.checkedAt > 0)
        val again = refreshEntry(out.copy(picks = listOf(out.picks[0].copy(price = 2.99))), "continente", api { PriceResult("continente", 3.25, true) })
        assertEquals(7.07, again.picks[0].unitPrice!!, 0.0) // no drift
    }

    @Test fun `refresh keeps the old price when the store is unreachable`() = runTest {
        val out = refreshEntry(MarketEntry(picks = listOf(Product("a", "A", url = "u", price = 2.0))), "continente", api { throw RuntimeException("offline") })
        assertEquals(2.0, out.picks[0].price!!, 0.0)
    }

    @Test fun `items survive the trip to the database and back`() {
        val original = item("Ketchup", markets = listOf("continente", "pingodoce"), preferred = "continente", qty = "2",
            products = mapOf(
                "continente" to MarketEntry(picks = listOf(Product("4117681", "Ketchup Heinz", "Heinz", "550 g", 2.99, true, 6.5, "kg", "https://www.continente.pt/produto/x.html", "https://img", true, 0.46)), checkedAt = 5),
                "pingodoce" to MarketEntry(Mode.CHEAPEST, term = "ketchup", filter = "heinz -picante", best = Product("1", "B", price = 2.09), manual = 1.5),
            ))
        val back = itemFrom(original.id, original.toMap())
        assertEquals(original, back)
        assertEquals(Mode.CHEAPEST, entryFrom(original.products.getValue("pingodoce").toMap()).mode)
    }

    @Test fun `seed has no duplicates, valid categories and the 11 open Keep items`() {
        val items = Seed.items()
        assertEquals(items.size, items.map { it.nameKey }.toSet().size)
        for (i in items) {
            assertTrue(i.category in Seed.CATEGORIES)
            i.preferred?.let { assertTrue(it in i.markets) }
        }
        assertEquals(11, items.count { it.onList })
        assertEquals(nameKey("acucar"), nameKey("  Açúcar "))
    }
}
