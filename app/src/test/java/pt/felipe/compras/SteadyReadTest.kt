package pt.felipe.compras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pt.felipe.compras.logic.SteadyRead
import pt.felipe.compras.logic.validBarcode

class SteadyReadTest {
    @Test fun checkDigits() {
        assertTrue(validBarcode("4006381333931"))   // EAN-13
        assertFalse(validBarcode("4006381333981"))  // one digit off
        assertTrue(validBarcode("96385074"))        // EAN-8
        assertTrue(validBarcode("036000291452"))    // UPC-A
        assertFalse(validBarcode("036000291453"))
        assertTrue(validBarcode("01234565", upcE = true))  // UPC-E (= 012345000065)
        assertFalse(validBarcode("01234566", upcE = true))
        assertFalse(validBarcode("12ab567890123"))
    }

    @Test fun oneBlurryReadIsNotEnough() {
        val s = SteadyRead()
        assertNull(s.offer("5601234567891", 0))
        assertNull(s.offer("5601234567890", 100))
        assertNull(s.offer("5601234567890", 200))
        assertEquals("5601234567890", s.offer("5601234567890", 300))
    }

    @Test fun twoCompetingNumbersWaitUntilOneWins() {
        val s = SteadyRead()
        s.offer("5601234567891", 0); s.offer("5601234567891", 50)
        assertNull(s.offer("5601234567890", 100))
        assertNull(s.offer("5601234567890", 200))
        assertNull(s.offer("5601234567890", 300)) // the misread still has 2 votes
        // The misread ages out after a second; the steady number then wins.
        assertEquals("5601234567890", s.offer("5601234567890", 1060))
    }

    @Test fun oldReadsExpire() {
        val s = SteadyRead()
        s.offer("5601234567890", 0); s.offer("5601234567890", 100)
        assertNull(s.offer("5601234567890", 2000))
    }

    @Test fun upcAAndEan13FormsAreOneCode() {
        val s = SteadyRead()
        s.offer("036000291452", 0); s.offer("0036000291452", 100)
        assertEquals("036000291452", s.offer("036000291452", 200))
    }

    @Test fun nextCodeStartsFresh() {
        val s = SteadyRead()
        repeat(3) { s.offer("5601234567890", it * 100L) }
        assertNull(s.offer("4006381333931", 400))
        assertNull(s.offer("4006381333931", 500))
        assertEquals("4006381333931", s.offer("4006381333931", 600))
    }
}
