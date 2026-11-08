package pt.felipe.compras

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import pt.felipe.compras.stores.Stores

/**
 * Hits the real store websites. Skipped in normal builds; the daily "Store check" GitHub workflow runs it
 * with LIVE_STORES=1 so you get an email if a supermarket changes its site.
 */
class LiveStoresTest {
    @Test fun `each store still returns products with prices`() = runBlocking {
        assumeTrue(System.getenv("LIVE_STORES") == "1")
        val stores = Stores()
        val failures = mutableListOf<String>()
        for (store in Stores.ONLINE) {
            runCatching {
                val results = stores.search(store, "leite meio gordo")
                check(results.size >= 3) { "only ${results.size} results" }
                check(results.all { (it.price ?: 0.0) > 0 && it.url.isNotBlank() }) { "results without price/link" }
                val live = stores.price(results.first().url)
                check(live.price > 0) { "product page has no price" }
                println("ok  $store: ${results.size} results, \"${results.first().name}\" ${live.price} €")
            }.onFailure { failures += "$store: ${it.message}" }
        }
        assertTrue("Store check failed: $failures", failures.isEmpty())
    }
}
