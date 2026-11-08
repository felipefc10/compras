package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.PricePoint
import pt.felipe.compras.logic.daysLeft
import pt.felipe.compras.logic.expiring
import pt.felipe.compras.logic.expiryLabel
import pt.felipe.compras.logic.suggestStock
import pt.felipe.compras.logic.usePerWeek
import pt.felipe.compras.logic.withPrice

class LaterTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    @Test fun `price history keeps only changes per market`() {
        var h = emptyList<PricePoint>()
        h = withPrice(h, "continente", 0.89, now)
        h = withPrice(h, "continente", 0.89, now + day)
        h = withPrice(h, "mercadona", 0.85, now + day)
        h = withPrice(h, "continente", 0.95, now + 2 * day)
        assertEquals(listOf(0.89, 0.85, 0.95), h.map { it.price })
    }

    @Test fun `use rate and suggested minimum`() {
        assertNull(usePerWeek(listOf(now - day, now), now))
        val fourPerWeek = (0 until 8).map { now - it * day * 7 / 4 } // 8 uses over two weeks
        assertEquals(4.0, usePerWeek(fourPerWeek, now)!!, 0.6)
        val (min, to) = suggestStock(Item("i", "Leite", "leite", used = fourPerWeek), now)!!
        assertEquals(2, min); assertEquals(6, to)
    }

    @Test fun `expiry days and the expiring list`() {
        assertEquals(0, daysLeft(now, now)); assertEquals(1, daysLeft(now + day, now)); assertEquals(-2, daysLeft(now - 2 * day, now))
        assertNull(daysLeft(0, now))
        val items = listOf(
            Item("a", "Iogurte", "iogurte", stock = 2, expiry = now + day),
            Item("b", "Fiambre", "fiambre", stock = 1, expiry = now - day),
            Item("c", "Arroz", "arroz", stock = 3, expiry = now + 30 * day),
            Item("d", "Natas", "natas", stock = 0, expiry = now),
        )
        assertEquals(listOf("Fiambre", "Iogurte"), expiring(items, now).map { it.name })
        assertEquals("expira amanhã", expiryLabel(1)); assertEquals("expirou", expiryLabel(-1))
    }
}
