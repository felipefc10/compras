package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.itemFrom
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import pt.felipe.compras.logic.autoListChanges
import pt.felipe.compras.logic.cartCount
import pt.felipe.compras.logic.cartTotal
import pt.felipe.compras.logic.isLow
import pt.felipe.compras.logic.guessCategory
import pt.felipe.compras.logic.plannedQty
import pt.felipe.compras.logic.restock
import pt.felipe.compras.logic.shelves

class StockTest {
    private fun item(name: String, stock: Int? = null, min: Int = 0, onList: Boolean = false, inCart: Boolean = false,
                     auto: Boolean = false, snoozed: Boolean = false, qty: String = "", cartQty: Int = 0, category: String = "Mercearia") =
        Item("id-$name", name, nameKey(name), category = category, qty = qty, stock = stock, minStock = min,
            onList = onList, inCart = inCart, autoAdded = auto, snoozed = snoozed, cartQty = cartQty)

    @Test fun `stock fields survive the database round trip, and old items stay untracked`() {
        val i = item("Leite", stock = 2, min = 3, auto = true).copy(cartQty = 4)
        assertEquals(i, itemFrom(i.id, i.toMap()))
        assertEquals(null, itemFrom("x", mapOf("name" to "Sal")).stock)
    }

    @Test fun `low means below the minimum, only for tracked items`() {
        assertTrue(isLow(item("A", stock = 2, min = 3)))
        assertFalse(isLow(item("B", stock = 3, min = 3)))
        assertFalse(isLow(item("C", stock = 0, min = 0)))
        assertFalse(isLow(item("D", stock = null, min = 3)))
    }

    @Test fun `planned quantity is the minimum when low, else the typed quantity`() {
        assertEquals(3, plannedQty(item("Leite", stock = 1, min = 3)))
        assertEquals(1, plannedQty(item("Ovos", stock = 0, min = 1)))
        assertEquals(1, plannedQty(item("Arroz", stock = 5, min = 3)))
        assertEquals(2, plannedQty(item("Água", qty = "2")))
        assertEquals(1, plannedQty(item("Sal")))
        assertEquals(6, cartCount(item("Leite", stock = 1, min = 3, cartQty = 6)))
    }

    @Test fun `the rule puts low items on the list and takes them off when restocked`() {
        val changes = autoListChanges(listOf(
            item("low", stock = 1, min = 2),                                  // -> on the list
            item("snoozed", stock = 1, min = 2, snoozed = true),               // stays off
            item("already", stock = 0, min = 1, onList = true),                // nothing to do
            item("refilled", stock = 3, min = 2, onList = true, auto = true),  // -> off the list
            item("in cart", stock = 3, min = 2, onList = true, inCart = true, auto = true), // keep: being bought
            item("manual", stock = 5, min = 2, onList = true),                 // added by hand: keep
        ), now = 1L).toMap()
        assertEquals(setOf("id-low", "id-refilled"), changes.keys)
        assertEquals(true, changes["id-low"]!!["autoAdded"])
        assertEquals(false, changes["id-refilled"]!!["onList"])
    }

    @Test fun `cart total counts packs from the stepper`() {
        val e = mapOf("mercadona" to MarketEntry(manual = 1.0))
        val cart = listOf(
            item("Leite", stock = 1, min = 2, inCart = true, onList = true).copy(products = e),           // plan 2
            item("Iogurte", inCart = true, onList = true, cartQty = 3).copy(products = e),                // stepper 3
            item("Fruta", qty = "1,5 kg", inCart = true, onList = true).copy(products = e),              // weight kept: 1.5
        )
        assertEquals(6.5, cartTotal(cart, "mercadona").sum, 0.0001)
    }

    @Test fun `finishing shopping adds the bought packs to tracked items only`() {
        val r = restock(listOf(item("Leite", stock = 1, min = 3), item("Carne")))
        assertEquals(1, r[0].before); assertEquals(4, r[0].after); assertEquals(3, r[0].bought)
        assertEquals(null, r[1].after)
    }

    @Test fun `casa groups low items first, then by category`() {
        val s = shelves(listOf(
            item("Leite", stock = 1, min = 2, category = "Laticínios e ovos"),
            item("Iogurte", stock = 6, min = 4, category = "Laticínios e ovos"),
            item("Lixívia", stock = 1, category = "Limpeza"),
            item("Arroz", stock = 2, category = "Coisa estranha"),
            item("Sal"),
        ))
        assertEquals(listOf("Leite"), s.low.map { it.name })
        assertEquals(listOf("Laticínios e ovos", "Limpeza", "Outros"), s.places.map { it.first })
        assertEquals(4, s.tracked)
    }

    @Test fun `new items get a sensible category`() {
        val mine = listOf(item("Queijo fatiado", category = "Laticínios e ovos"))
        assertEquals("Laticínios e ovos", guessCategory("queijo ralado", mine))
        assertEquals("Laticínios e ovos", guessCategory("Leite meio-gordo", emptyList()))
        assertEquals("Bebidas", guessCategory("Água das Pedras", emptyList()))
        assertEquals("Higiene", guessCategory("Papel higiénico", emptyList()))
        assertEquals("Outros", guessCategory("Pilhas AA", emptyList()))
    }

    @Test fun `put-away confirms packs the purchase already counted and adds the rest`() {
        val now = 1_800_000_000_000L
        val bought = item("Leite", stock = 4, min = 3).copy(lastBought = now - 3600_000, lastBoughtQty = 2)
        assertEquals(false, pt.felipe.compras.logic.putAwayAdds(bought, 1, now))
        assertEquals(false, pt.felipe.compras.logic.putAwayAdds(bought, 2, now))
        assertEquals(true, pt.felipe.compras.logic.putAwayAdds(bought, 3, now))
        val old = bought.copy(lastBought = now - 3 * 86_400_000L)
        assertEquals(true, pt.felipe.compras.logic.putAwayAdds(old, 1, now))
        val tally = pt.felipe.compras.logic.PutAway()
        assertEquals(1, tally.stored("a")); assertEquals(2, tally.stored("a"))
    }

    @Test fun `a pack taken back leaves the put-away tally as if never read`() {
        val tally = pt.felipe.compras.logic.PutAway()
        tally.stored("a") // already counted by the purchase: only confirmed
        tally.stored("a"); tally.markAdded("a")
        tally.takeBack("a", wasAdded = true)
        assertEquals(1, tally.known["a"]); assertEquals(null, tally.added["a"]); assertEquals(1, tally.total)
        tally.takeBack("a", wasAdded = false)
        assertEquals(0, tally.total)
        assertEquals(1, tally.stored("a")) // the next read is the first again
    }
}
