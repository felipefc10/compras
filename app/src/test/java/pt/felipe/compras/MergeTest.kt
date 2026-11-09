package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.PricePoint
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.genericName
import pt.felipe.compras.logic.likelySameItem
import pt.felipe.compras.logic.lookAlikes
import pt.felipe.compras.logic.mergeFields

class MergeTest {
    private fun item(id: String, name: String, stock: Int? = null, min: Int = 0, products: Map<String, MarketEntry> = emptyMap(), eans: List<String> = emptyList()) =
        Item(id = id, name = name, nameKey = nameKey(name), stock = stock, minStock = min, products = products, eans = eans)

    private val emmental = item("e", "Queijo emmental", stock = 1, min = 2)
    private val leite = item("l", "Leite meio gordo", stock = 4)
    private val items = listOf(emmental, leite, item("f", "Queijo fresco"))

    @Test fun `generic names drop sizes, store brands and the brand`() {
        assertEquals("Queijo emmental fatias", genericName("Queijo Emmental Fatias Continente 200g"))
        assertEquals("Queijo emmental", genericName("QJ EMMENTAL CNT 200G"))
        assertEquals("Queijo emmental ralado", genericName("Queijo Emmental Ralado Président 150 g", "Président"))
    }

    @Test fun `another brand of emmental is the emmental you have`() {
        assertEquals("e", likelySameItem(items, "Queijo Emmental Ralado Président 150 g", "Président")?.id)
        assertEquals("e", likelySameItem(items, "QJ EMMENTAL CNT 200G")?.id)
        assertEquals("e", likelySameItem(items, "Emmental fatias Pingo Doce")?.id)
        assertNull(likelySameItem(items, "Queijo Mozzarella Galbani"))
        assertNull(likelySameItem(items, "Chocolate de leite Milka"))
        assertNull(likelySameItem(listOf(item("lc", "Leite com chocolate")), "Chocolate de leite Milka"))
        assertEquals("lc", likelySameItem(listOf(item("lc", "Leite com chocolate")), "Leite c/ chocolate Mimosa 1L")?.id)
    }

    @Test fun `abbreviated receipt names find the item`() {
        val r = pt.felipe.compras.logic.Receipt("intermarche", 3.58, listOf(
            pt.felipe.compras.logic.ReceiptLine("ITM QJ.RAL.EMME200G", 2, 3.58, 1.79),
            pt.felipe.compras.logic.ReceiptLine("LEIT UHT INTEIRO CNT 1L", 6, 5.94, 0.99),
        ))
        val m = pt.felipe.compras.logic.matchReceipt(r, items + item("li", "Leite inteiro"))
        assertEquals("e", m[0].item?.id)
        assertEquals("li", m[1].item?.id)
    }

    @Test fun `merging adds counts and keeps every brand, barcode and name`() {
        val cnt = Product(id = "c1", name = "Queijo Emmental Continente 200g", ean = "111")
        val pres = Product(id = "p1", name = "Emmental Président 200g", ean = "222")
        val keep = emmental.copy(products = mapOf("continente" to MarketEntry(picks = listOf(cnt))), history = listOf(PricePoint("continente", 1, 2.0)))
        val other = item("x", "Emmental Président", stock = 2, min = 1, products = mapOf("pingodoce" to MarketEntry(picks = listOf(pres))), eans = listOf("333"))
        val f = mergeFields(keep, other)
        assertEquals(3, f["stock"])
        assertEquals(2, f["minStock"])
        assertEquals(listOf("333"), f["eans"])
        assertTrue((f["aliases"] as List<*>).contains("emmental president"))
        assertEquals(setOf("continente", "pingodoce"), (f["products"] as Map<*, *>).keys)
    }

    @Test fun `casa spots two names for the same thing`() {
        val two = items + item("x", "Emmental fatias Président", stock = 2)
        val pairs = lookAlikes(two)
        assertEquals(1, pairs.size)
        assertEquals("e", pairs[0].first.id)
        assertEquals("x", pairs[0].second.id)
        assertTrue(lookAlikes(items).isEmpty())
    }
}
