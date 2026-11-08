package pt.felipe.compras.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.ListRepo
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.Snapshot
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import pt.felipe.compras.logic.needsRefresh
import pt.felipe.compras.logic.packQty
import pt.felipe.compras.logic.refreshEntry
import pt.felipe.compras.stores.StoreApi
import pt.felipe.compras.stores.Stores

data class Toast(val message: String, val undo: (() -> Unit)? = null, val id: Long = System.nanoTime())

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("compras", Context.MODE_PRIVATE)
    private val repo = ListRepo()
    val stores: StoreApi = Stores()

    private val _listId = MutableStateFlow(prefs.getString("listId", null))
    val listId: StateFlow<String?> = _listId.asStateFlow()

    private val _snap = MutableStateFlow<Snapshot?>(null)
    val snap: StateFlow<Snapshot?> = _snap.asStateFlow()

    private val _view = MutableStateFlow(prefs.getString("view", null))
    /** Current market id, or null for "Todos". */
    val view: StateFlow<String?> = _view.asStateFlow()

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast.asStateFlow()

    private var observeJob: Job? = null
    private val inFlight = mutableSetOf<String>()
    private val refreshPermits = Semaphore(2)

    init { _listId.value?.let(::open) }

    private fun open(id: String) {
        observeJob?.cancel()
        _snap.value = null
        observeJob = viewModelScope.launch {
            runCatching { ListRepo.signIn() }
            repo.observe(id).collect { s ->
                _snap.value = s
                scheduleRefresh(s.items)
            }
        }
    }

    fun say(message: String, undo: (() -> Unit)? = null) { _toast.value = Toast(message, undo) }
    fun dismissToast() { _toast.value = null }

    fun setView(marketId: String?) {
        _view.value = marketId
        prefs.edit().putString("view", marketId).apply()
    }

    /* ---------- list setup ---------- */

    suspend fun createList(): Result<Unit> = runCatching {
        val id = repo.create()
        useList(id)
    }

    suspend fun joinList(code: String): Result<Boolean> = runCatching {
        val id = ListRepo.parseCode(code)
        if (!repo.exists(id)) return@runCatching false
        useList(id)
        true
    }

    private fun useList(id: String) {
        prefs.edit().putString("listId", id).apply()
        _listId.value = id
        open(id)
    }

    fun leaveList() {
        observeJob?.cancel()
        prefs.edit().remove("listId").apply()
        _listId.value = null
        _snap.value = null
    }

    /* ---------- items ---------- */

    private val id get() = _listId.value ?: error("no list")
    private fun items() = _snap.value?.items.orEmpty()
    fun item(itemId: String) = items().firstOrNull { it.id == itemId }

    fun patch(itemId: String, fields: Map<String, Any?>) = repo.patch(id, itemId, fields)

    /** Ticks/unticks. Returns true when the item just went into the cart without a price at the current market. */
    fun toggleCart(item: Item): Boolean {
        patch(item.id, mapOf("inCart" to !item.inCart, "cartAt" to System.currentTimeMillis()))
        val market = _view.value ?: return false
        return !item.inCart && pt.felipe.compras.logic.priceAt(item, market) == null
    }

    fun finishShopping() {
        val cart = items().filter { it.onList && it.inCart }
        if (cart.isEmpty()) return
        val now = System.currentTimeMillis()
        repo.patchMany(id, cart.map { it.id to mapOf("onList" to false, "inCart" to false, "lastBought" to now) })
        say(if (cart.size == 1) "1 item comprado" else "${cart.size} itens comprados") {
            repo.patchMany(id, cart.map { it.id to mapOf("onList" to true, "inCart" to true) })
        }
    }

    /** Adds by name. An existing item comes back with everything it remembers. Returns the id of a new item. */
    fun add(raw: String, existing: Item? = null): String? {
        val name = raw.trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) return null
        val found = existing ?: items().firstOrNull { it.nameKey == nameKey(name) }
        if (found != null) {
            if (found.onList && !found.inCart) { say("${found.name} já está na lista"); return null }
            patch(found.id, mapOf("onList" to true, "inCart" to false, "addedAt" to System.currentTimeMillis()))
            val remembered = found.products.values.any { it.picks.isNotEmpty() || it.term.isNotBlank() }
            say(if (remembered) "${found.name} de volta, com as marcas que escolheste" else "${found.name} de volta à lista")
            return null
        }
        val newId = "i-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        val item = Item(
            id = newId, name = name.replaceFirstChar { it.uppercase() }, nameKey = nameKey(name),
            markets = listOfNotNull(_view.value), onList = true, addedAt = System.currentTimeMillis(),
        )
        repo.save(id, item)
        say("${item.name} adicionado")
        return newId
    }

    fun forget(item: Item) {
        repo.delete(id, item.id)
        say("${item.name} esquecido") { repo.save(id, item) }
    }

    fun setMarkets(item: Item, markets: List<String>) {
        val preferred = item.preferred?.takeIf { it in markets }
        patch(item.id, mapOf("markets" to markets, "preferred" to preferred))
    }

    fun setPreferred(item: Item, marketId: String) =
        patch(item.id, mapOf("preferred" to if (item.preferred == marketId) null else marketId))

    fun setEntry(item: Item, marketId: String, entry: MarketEntry?) {
        val products = item.products.toMutableMap()
        if (entry == null) products.remove(marketId) else products[marketId] = entry
        patch(item.id, mapOf("products" to products.mapValues { it.value.toMap() }))
    }

    fun setManual(item: Item, marketId: String, value: Double?) {
        val cur = item.products[marketId] ?: MarketEntry()
        setEntry(item, marketId, cur.copy(manual = value))
    }

    fun savePick(item: Item, market: Market, mode: Mode, picks: List<Product>, term: String, filter: String, best: Product?) {
        val cur = item.products[market.id]
        val entry = if (mode == Mode.CHEAPEST)
            MarketEntry(Mode.CHEAPEST, term = term.trim(), filter = filter.trim(), best = best, manual = cur?.manual, checkedAt = System.currentTimeMillis())
        else // checkedAt = 0: refresh right away, which also records each product's barcode
            MarketEntry(Mode.PICK, picks = picks.map { it.copy(qty = packQty(it)) }, manual = cur?.manual, checkedAt = 0)
        val products = item.products + (market.id to entry)
        val markets = if (market.id in item.markets) item.markets else item.markets + market.id
        patch(item.id, mapOf("products" to products.mapValues { it.value.toMap() }, "markets" to markets))
    }

    fun saveMarkets(markets: List<Market>) = repo.saveMarkets(id, markets)

    /* ---------- prices typed in the store, barcodes ---------- */

    /** Saves a price typed at [marketId]; with a scanned [product] it is stored as that exact product. */
    fun savePriceAt(itemId: String, marketId: String, price: Double, product: Product? = null) {
        val item = item(itemId) ?: return
        val cur = item.products[marketId] ?: MarketEntry()
        val entry = if (product == null) cur.copy(manual = price)
        else {
            val p = product.copy(price = product.price ?: price, available = true)
            cur.copy(mode = Mode.PICK, picks = cur.picks.filter { it.id != p.id && (p.ean.isBlank() || it.ean != p.ean) } + p, checkedAt = System.currentTimeMillis())
        }
        setEntry(item, marketId, entry)
    }

    sealed interface ScanResult {
        /** Barcode already linked to an item: it was put in the cart. */
        data class Matched(val item: Item, val needsPrice: Boolean) : ScanResult
        /** Unknown barcode: [product] is what the store or Open Food Facts said it is (null if nobody knows it). */
        data class Unknown(val ean: String, val product: Product?) : ScanResult
    }

    suspend fun scan(ean: String): ScanResult {
        val market = _view.value
        pt.felipe.compras.logic.findByEan(items(), ean, market)?.let { (item, _) ->
            patch(item.id, mapOf("onList" to true, "inCart" to true, "cartAt" to System.currentTimeMillis()))
            val needs = market != null && pt.felipe.compras.logic.priceAt(item, market) == null
            say("${item.name} no carrinho")
            return ScanResult.Matched(item, needs)
        }
        return ScanResult.Unknown(ean, runCatching { stores.byBarcode(market, ean) }.getOrNull())
    }

    /** Links a scanned product to an existing item at the current market and puts the item in the cart. */
    fun linkScan(itemId: String, product: Product, price: Double?) {
        val market = _view.value
        val item = item(itemId) ?: return
        if (market != null) {
            val p = product.copy(qty = packQty(product))
            if (p.price != null || price != null) savePriceAt(itemId, market, price ?: p.price!!, p)
            else {
                val cur = item.products[market] ?: MarketEntry()
                setEntry(item, market, cur.copy(mode = Mode.PICK, picks = cur.picks + p))
            }
        }
        patch(itemId, mapOf("onList" to true, "inCart" to true, "cartAt" to System.currentTimeMillis()))
        say("${item.name} no carrinho")
    }

    /** Creates a new item from a scanned product (already in the cart). */
    fun addScanned(name: String, product: Product, price: Double?) {
        val market = _view.value
        val newId = "i-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        val p = product.copy(price = product.price ?: price, qty = packQty(product))
        val products = if (market != null && (p.price != null || p.url.isNotBlank()))
            mapOf(market to MarketEntry(Mode.PICK, picks = listOf(p), checkedAt = System.currentTimeMillis())) else emptyMap()
        repo.save(id, Item(
            id = newId, name = name.trim().replaceFirstChar { it.uppercase() }, nameKey = nameKey(name), products = products,
            onList = true, inCart = true, cartAt = System.currentTimeMillis(), addedAt = System.currentTimeMillis(),
        ))
        say("${name.trim()} no carrinho")
    }

    /* ---------- background price refresh (items on the list, at most once per ~day) ---------- */

    private fun scheduleRefresh(all: List<Item>) {
        for (it in all) {
            if (!it.onList) continue
            for (m in it.products.keys) {
                val key = "${it.id}:$m"
                if (m in Stores.ONLINE && needsRefresh(it, m) && inFlight.add(key)) {
                    viewModelScope.launch {
                        try {
                            refreshPermits.withPermit {
                                val cur = item(it.id) ?: return@withPermit
                                val entry = cur.products[m] ?: return@withPermit
                                val fresh = refreshEntry(entry, m, stores)
                                if (fresh.checkedAt != entry.checkedAt) item(it.id)?.let { now -> setEntry(now, m, fresh) }
                            }
                        } finally {
                            delay(60_000)
                            inFlight.remove(key)
                        }
                    }
                }
            }
        }
    }
}
