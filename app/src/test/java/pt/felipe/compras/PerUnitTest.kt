package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.PerUnit
import pt.felipe.compras.logic.bestChoice
import pt.felipe.compras.logic.bestMarket
import pt.felipe.compras.logic.cheapest
import pt.felipe.compras.logic.compareShops
import pt.felipe.compras.logic.perUnit

class PerUnitTest {
    private fun prod(price: Double, size: String = "", unitPrice: Double? = null, unit: String? = null) =
        Product(id = "p$price$size", name = "Arroz Agulha", brand = "X", size = size, price = price, unitPrice = unitPrice, unit = unit)

    private fun item(vararg at: Pair<String, Product?>, manual: Map<String, Double> = emptyMap(), qty: String = "") = Item(
        id = "i", name = "Arroz", nameKey = nameKey("Arroz"), qty = qty, onList = true,
        markets = at.map { it.first } + manual.keys,
        products = at.associate { (m, p) -> m to MarketEntry(Mode.PICK, picks = listOfNotNull(p)) } +
            manual.mapValues { MarketEntry(manual = it.value) },
    )

    @Test fun storeUnitsAreNormalised() {
        assertEquals(PerUnit(1.8, "kg"), perUnit(1.8, 1.8, "kg"))
        assertEquals(PerUnit(1.2, "L"), perUnit(1.2, 1.2, "lt"))
        assertEquals("un", perUnit(3.0, 3.0, "dz")!!.unit)
        assertEquals(0.25, perUnit(3.0, 3.0, "dz")!!.value, 1e-9)
    }

    @Test fun perUnitFromPackSizeWhenTheStoreGivesNone() {
        assertEquals(2.0, perUnit(1.0, null, null, "500 g")!!.value, 1e-9)
        assertEquals("kg", perUnit(1.0, null, null, "500 g")!!.unit)
        assertEquals(0.5, perUnit(3.0, null, null, "", "Leite Meio Gordo 6x1L")!!.value, 1e-9)
        assertNull(perUnit(1.0, null, null, "", "Pão"))
    }

    @Test fun biggerPackCheaperPerKiloWins() {
        // 1 kg at 1,80 € (1,80 €/kg) beats 500 g at 1,00 € (2,00 €/kg).
        val it = item("continente" to prod(1.0, "500 g"), "auchan" to prod(1.8, "1 kg"))
        assertEquals("auchan", bestMarket(it)!!.first)
        val (m, c) = bestChoice(it)!!
        assertEquals("auchan", m)
        assertTrue(c.byUnit)
        assertTrue(c.perUnitWins)
    }

    @Test fun samePackSizeIsStillTheShelfPrice() {
        val it = item("continente" to prod(1.99, "1 kg", 1.99, "kg"), "auchan" to prod(1.89, "1 kg", 1.89, "kg"))
        assertEquals("auchan", bestMarket(it)!!.first)
        assertFalse(bestChoice(it)!!.second.perUnitWins)
    }

    @Test fun roundedUnitPricesTieAndTheShelfPriceDecides() {
        // Store rounding: 1,00 €/kg vs 1,01 €/kg for what is really the same price per kg.
        val c = cheapest(listOf(2.02 to PerUnit(1.01, "kg"), 1.00 to PerUnit(1.00, "kg")))!!
        assertEquals(1, c.index)
        val d = cheapest(listOf(1.00 to PerUnit(1.00, "kg"), 2.02 to PerUnit(1.005, "kg")))!!
        assertEquals(0, d.index)
    }

    @Test fun aTypedPriceWithoutSizeFallsBackToTheShelfPrice() {
        val it = item("continente" to prod(1.8, "1 kg"), manual = mapOf("mercearia" to 1.0))
        assertEquals("mercearia", bestMarket(it)!!.first)
        assertFalse(bestChoice(it)!!.second.byUnit)
    }

    @Test fun differentUnitsAreNotCompared() {
        val c = cheapest(listOf(2.0 to PerUnit(1.0, "kg"), 1.0 to PerUnit(2.0, "un")))!!
        assertEquals(1, c.index)
        assertFalse(c.byUnit)
    }

    @Test fun shopTotalsCompareTheSameAmount() {
        // Rice: 500 g at Continente vs 1 kg at Auchan. Oil: same 1 L bottle at both.
        val rice = item("continente" to prod(1.0, "500 g"), "auchan" to prod(1.8, "1 kg"))
        val oil = Item(
            id = "o", name = "Óleo", nameKey = "oleo", onList = true, markets = listOf("continente", "auchan"),
            products = mapOf(
                "continente" to MarketEntry(Mode.PICK, picks = listOf(Product("a", "Óleo", size = "1 L", price = 2.0))),
                "auchan" to MarketEntry(Mode.PICK, picks = listOf(Product("b", "Óleo", size = "1 L", price = 2.1))),
            ),
        )
        val c = compareShops(listOf(rice, oil), listOf("continente", "auchan"))!!
        // Per pack Continente would win (3,00 € vs 3,90 €); for the same 1 kg of rice Auchan does (3,90 € vs 4,00 €).
        assertEquals(listOf("auchan" to 3.9, "continente" to 4.0), c.shops)
    }
}
