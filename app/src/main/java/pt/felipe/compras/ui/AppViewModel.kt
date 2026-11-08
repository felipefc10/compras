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

    fun toggleCart(item: Item) = patch(item.id, mapOf("inCart" to !item.inCart, "cartAt" to System.currentTimeMillis()))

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
        else
            MarketEntry(Mode.PICK, picks = picks.map { it.copy(qty = packQty(it)) }, manual = cur?.manual, checkedAt = System.currentTimeMillis())
        val products = item.products + (market.id to entry)
        val markets = if (market.id in item.markets) item.markets else item.markets + market.id
        patch(item.id, mapOf("products" to products.mapValues { it.value.toMap() }, "markets" to markets))
    }

    fun saveMarkets(markets: List<Market>) = repo.saveMarkets(id, markets)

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
