package pt.felipe.compras.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.ListRepo
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.MarketEntry
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.Release
import pt.felipe.compras.data.Snapshot
import pt.felipe.compras.data.Updater
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.data.toMap
import com.google.firebase.firestore.FieldValue
import pt.felipe.compras.logic.Restock
import pt.felipe.compras.logic.autoListChanges
import pt.felipe.compras.logic.cartCount
import pt.felipe.compras.logic.isLow
import pt.felipe.compras.logic.plannedQty
import pt.felipe.compras.logic.restock
import pt.felipe.compras.logic.needsRefresh
import pt.felipe.compras.logic.packQty
import pt.felipe.compras.logic.productAt
import pt.felipe.compras.logic.productByNames
import pt.felipe.compras.logic.refreshEntry
import pt.felipe.compras.stores.StoreApi
import pt.felipe.compras.stores.Stores
import pt.felipe.compras.data.toMaps

/** [undo] runs from the button on the message, "Anular" unless [action] names it otherwise. */
data class Toast(val message: String, val undo: (() -> Unit)? = null, val action: String = "Anular", val id: Long = System.nanoTime())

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

    companion object { const val TAB_LIST = 0; const val TAB_CASA = 1; const val TAB_BOTH = 2 }

    private val _tab = MutableStateFlow(prefs.getInt("tab", TAB_LIST))
    /** Which screen shows: the list, home stock, or both side by side (inner screen only). Remembered. */
    val tab: StateFlow<Int> = _tab.asStateFlow()
    fun setTab(t: Int) { _tab.value = t; prefs.edit().putInt("tab", t).apply() }

    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast.asStateFlow()

    private var observeJob: Job? = null
    private val inFlight = mutableSetOf<String>()
    private val refreshPermits = Semaphore(2)

    init {
        _listId.value?.let(::open)
    }

    /* ---------- app updates (GitHub releases) ---------- */

    private val _update = MutableStateFlow<Release?>(null)
    /** A newer build than the one installed, when there is one. */
    val update: StateFlow<Release?> = _update.asStateFlow()
    private val _updateAlert = MutableStateFlow(false)
    /** True while the "new version" alert should show (once per version). */
    val updateAlert: StateFlow<Boolean> = _updateAlert.asStateFlow()
    private val _updateNote = MutableStateFlow<String?>(null)
    /** What "Procurar atualização" found, shown next to the button. */
    val updateNote: StateFlow<String?> = _updateNote.asStateFlow()
    // After the update state above exists (init blocks run in order with the properties).
    init { checkUpdate() }

    /** Looks for a newer build on GitHub (by itself once per app start; [manual] from Definições). */
    fun checkUpdate(manual: Boolean = false) = viewModelScope.launch {
        if (manual) _updateNote.value = "A procurar…"
        runCatching { Updater.check(pt.felipe.compras.BuildConfig.VERSION_CODE.toLong()) }
            .onSuccess { r ->
                _update.value = r
                _updateAlert.value = r != null && (manual || r.code != prefs.getLong("updateSeen", 0))
                if (manual) _updateNote.value = if (r == null) "Tens a versão mais recente." else null
            }
            .onFailure { e -> if (manual) _updateNote.value = "Não foi possível procurar (${e.message ?: e.javaClass.simpleName}). Tenta outra vez com rede." }
    }

    fun dismissUpdateAlert() {
        _updateAlert.value = false
        _update.value?.let { prefs.edit().putLong("updateSeen", it.code).apply() }
    }

    private val _lastCrash = MutableStateFlow(
        runCatching { pt.felipe.compras.ComprasApp.crashFile(app).takeIf { it.exists() }?.readText() }.getOrNull(),
    )
    /** The error from the last time the app closed by itself, until shared or dismissed. */
    val lastCrash: StateFlow<String?> = _lastCrash.asStateFlow()

    fun dismissCrash() {
        runCatching { pt.felipe.compras.ComprasApp.crashFile(getApplication()).delete() }
        _lastCrash.value = null
    }

    fun shareCrash() {
        val text = _lastCrash.value ?: return
        val ctx = getApplication<Application>()
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Erro na Compras").putExtra(android.content.Intent.EXTRA_TEXT, text)
        ctx.startActivity(android.content.Intent.createChooser(send, "Partilhar o erro").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        dismissCrash()
    }

    /** While an update downloads: the percentage done (0 until the size is known); null otherwise. */
    val installing: StateFlow<Int?> = Updater.installing

    /** "Atualizar": downloads the new build (carrying on if you leave the app) and hands it to Android's installer. */
    fun openUpdate() {
        val r = _update.value ?: return
        dismissUpdateAlert()
        Updater.start(getApplication(), r) { say(it) }
    }

    private val _openError = MutableStateFlow<String?>(null)
    /** Why the list isn't showing yet (shown on the opening screen, where toasts can't be). */
    val openError: StateFlow<String?> = _openError.asStateFlow()

    private val _locked = MutableStateFlow(false)
    /** The list is protected and this phone's account isn't one of its accounts. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    private val _account = MutableStateFlow(pt.felipe.compras.data.Account.email)
    /** The Google account this phone is signed in with, if any. */
    val account: StateFlow<String?> = _account.asStateFlow()

    /** Signs in with Google. Without a list open, opens the list that names this account. Returns what to tell the user. */
    suspend fun signInGoogle(activity: android.app.Activity): Result<String> = runCatching {
        val email = pt.felipe.compras.data.Account.signIn(activity)
        _account.value = email
        val current = _listId.value
        if (current != null) { open(current); "Sessão iniciada: $email" }
        else {
            val mine = repo.listsOf(email)
            if (mine.isEmpty()) "Sessão iniciada. Ainda nenhuma lista está partilhada com $email."
            else { useList(mine.first()); "Lista aberta" }
        }
    }

    fun signOutGoogle() = viewModelScope.launch {
        runCatching { pt.felipe.compras.data.Account.signOut(getApplication()) }
        _account.value = pt.felipe.compras.data.Account.email
        _listId.value?.let(::open)
    }

    /** Adds an account to the list. The first one protects it: from then on the code alone doesn't open it. */
    fun addMember(email: String) = viewModelScope.launch {
        val e = email.trim().lowercase()
        runCatching { repo.addMember(id, e) }
            .onSuccess { say("$e pode abrir a lista") }
            .onFailure { say("Não foi possível partilhar com $e") }
    }

    fun removeMember(email: String) = viewModelScope.launch {
        runCatching { repo.removeMember(id, email) }.onFailure { say("Não foi possível remover $email") }
    }

    private fun open(id: String) {
        observeJob?.cancel()
        _snap.value = null
        observeJob = viewModelScope.launch {
            // Sign-in or the listener can fail (first start without internet): say so and keep trying,
            // instead of staying on the opening screen for ever.
            while (true) {
                try {
                    ListRepo.signIn()
                    repo.observe(id).collect { s ->
                        _openError.value = null
                        _locked.value = false
                        _snap.value = s
                        applyStockRule(s.items)
                        scheduleRefresh(s.items)
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The list names the accounts that may open it, and this phone isn't using one of them.
                    if ((e as? com.google.firebase.firestore.FirebaseFirestoreException)?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED) _locked.value = true
                    else if (_snap.value == null) _openError.value = "Sem ligação à lista. A tentar outra vez…"
                }
                delay(5_000)
            }
        }
    }

    fun say(message: String, action: String = "Anular", undo: (() -> Unit)? = null) { _toast.value = Toast(message, undo, action) }
    fun dismissToast() { _toast.value = null }

    fun setView(marketId: String?) {
        _view.value = marketId
        prefs.edit().putString("view", marketId).apply()
    }

    /* ---------- list setup ---------- */

    suspend fun createList(): Result<Unit> = runCatching {
        val id = try { repo.create() } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
            // The rules let only the project owner's Google account start lists (see firestore.rules).
            if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
                error(if (_account.value == null) "só a conta Google dona desta base de dados cria listas. Entra com Google primeiro." else "a conta ${_account.value} não é a dona desta base de dados.")
            throw e
        }
        useList(id)
    }

    /**
     * Joins by list code, or by a whole invite (COMPRAS:…). An invite to another Firebase project moves this
     * phone there, which restarts the app.
     */
    suspend fun joinList(text: String): Result<Boolean> = runCatching {
        val invite = pt.felipe.compras.data.Invite.find(text)
        if (invite != null && invite.firebase.projectId != pt.felipe.compras.data.FirebaseSetup.config?.projectId) {
            pt.felipe.compras.data.FirebaseSetup.switchTo(getApplication(), invite.firebase, invite.list)
        }
        val id = ListRepo.parseCode(invite?.list ?: text)
        if (id.length != 12 || !repo.exists(id)) return@runCatching false
        useList(id)
        true
    }

    /** An invite to this phone's project and list: another phone scans or pastes it and opens the same list. */
    fun invite(): String? = pt.felipe.compras.data.FirebaseSetup.config?.let { pt.felipe.compras.data.Invite(it, _listId.value).encode() }

    /** Back to the setup screen, to use another Firebase project. Restarts the app; the lists stay in their project. */
    fun leaveProject() = pt.felipe.compras.data.FirebaseSetup.switchTo(getApplication(), null, null)

    private fun useList(id: String) {
        prefs.edit().putString("listId", id).apply()
        _listId.value = id
        open(id)
    }

    fun leaveList() {
        observeJob?.cancel()
        dismissToast() // its "Anular" belongs to the list being left
        prefs.edit().remove("listId").apply()
        _listId.value = null
        _snap.value = null
        _locked.value = false
    }

    /* ---------- items ---------- */

    private val id get() = _listId.value ?: error("no list")
    private fun items() = _snap.value?.items.orEmpty()
    fun item(itemId: String) = items().firstOrNull { it.id == itemId }

    fun patch(itemId: String, fields: Map<String, Any?>) = repo.patch(id, itemId, fields)

    private val _justPicked = MutableStateFlow<String?>(null)
    /** The item last put in the cart from the list: its quantity stays at hand until the next one, or until closed. */
    val justPicked: StateFlow<String?> = _justPicked.asStateFlow()
    fun closePicked() { _justPicked.value = null }

    /** Ticks/unticks. Ticking puts the planned number of packs in the cart. Returns true when the item just went into the cart without a price at the current market. */
    fun toggleCart(item: Item): Boolean {
        patch(item.id, mapOf("inCart" to !item.inCart, "cartAt" to System.currentTimeMillis(), "cartQty" to if (item.inCart) 0 else plannedQty(item)))
        if (!item.inCart) _justPicked.value = item.id else if (_justPicked.value == item.id) _justPicked.value = null
        val market = _view.value ?: return false
        return !item.inCart && pt.felipe.compras.logic.priceAt(item, market) == null
    }

    /** The stepper asks for one more or one less than the row shows; fast taps on the same row add up. */
    fun setCartQty(item: Item, n: Int) {
        val shown = cartCount(item)
        val (version, sum) = cartTapped[item.id]?.takeIf { it.first == item.updatedAt } ?: (item.updatedAt to 0)
        val target = shown + sum + (n - shown)
        if (target < 1) {
            toggleCart(item)
            say("${item.name} fora do carrinho") { patch(item.id, mapOf("inCart" to true, "cartAt" to item.cartAt, "cartQty" to shown)) }
            return
        }
        cartTapped[item.id] = version to sum + (n - shown)
        patch(item.id, mapOf("cartQty" to target.coerceAtMost(99)))
    }
    private val cartTapped = mutableMapOf<String, Pair<Long, Int>>() // item id -> (item version tapped on, sum of those taps)

    private val _finished = MutableStateFlow<List<Restock>?>(null)
    /** Summary of the last "Terminar compras", shown until closed. */
    val finished: StateFlow<List<Restock>?> = _finished.asStateFlow()
    fun closeFinished(offerUndo: Boolean = true) {
        val lines = _finished.value ?: return
        _finished.value = null
        if (offerUndo) say("Compras terminadas") { undoFinish(lines) } // the summary may have been swiped away by accident
    }

    private var finishedAt = emptyMap<String, Long>() // item id -> the version of it that was finished

    /** Ticked items leave the list; tracked items get the bought packs added to their stock. */
    fun finishShopping() {
        // A second tap before the list has caught up would count the same packs again: each copy of an item
        // is finished once.
        val cart = items().filter { it.onList && it.inCart && finishedAt[it.id] != it.updatedAt }
        if (cart.isEmpty()) return
        finishedAt = cart.associate { it.id to it.updatedAt }
        closePicked()
        val now = System.currentTimeMillis()
        val market = _view.value
        val lines = restock(cart)
        repo.patchMany(id, lines.map { r ->
            r.item.id to buildMap {
                put("onList", false); put("inCart", false); put("lastBought", now); put("cartQty", 0); put("lastBoughtQty", r.bought); put("lastBoughtBy", "cart")
                put("autoAdded", false); put("snoozed", false)
                // With no market chosen the price paid isn't known (the cheapest elsewhere is not it): the receipt fills it in.
                put("bought", pt.felipe.compras.logic.afterCart(r.item, r.bought, market.orEmpty(), market?.let { pt.felipe.compras.logic.priceAt(r.item, it)?.price }, now).toMaps())
                if (r.item.stock != null) put("stock", FieldValue.increment(r.bought.toLong()))
            }
        })
        trackedAtFinish.clear()
        _finished.value = lines
        val total = pt.felipe.compras.logic.cartTotal(cart, _view.value)
        lastShop = java.time.LocalDate.now().toString() to total.sum.takeIf { total.priced > 0 }
    }

    /** Day and cart total of the last "Terminar compras", to pick the matching receipt. */
    var lastShop: Pair<String, Double?>? = null
        private set

    private val trackedAtFinish = mutableSetOf<String>()

    /** From the "Terminar compras" summary: start counting an item at home, with the packs just bought. */
    fun trackBought(r: Restock) {
        if (r.item.stock != null || !trackedAtFinish.add(r.item.id)) return
        patch(r.item.id, mapOf("stock" to r.bought, "snoozed" to false))
        say("${r.item.name}: ${r.bought} em casa, a controlar")
    }

    fun undoFinish(done: List<Restock>? = _finished.value) {
        val lines = done ?: return
        // Items you chose to count while finishing go back to not being counted.
        lines.filter { it.item.id in trackedAtFinish }.forEach { patch(it.item.id, mapOf("stock" to null, "minStock" to 0, "snoozed" to false)) }
        trackedAtFinish.clear()
        repo.patchMany(id, lines.map { r ->
            r.item.id to buildMap {
                put("onList", true); put("inCart", true); put("cartQty", r.bought); put("autoAdded", r.item.autoAdded)
                // As if it was never bought, so a receipt or put-away later counts these packs.
                put("lastBought", r.item.lastBought); put("lastBoughtQty", r.item.lastBoughtQty); put("lastBoughtBy", r.item.lastBoughtBy); put("bought", r.item.bought.toMaps())
                if (r.item.stock != null) put("stock", FieldValue.increment(-r.bought.toLong()))
            }
        })
        _finished.value = null
    }

    /** Off the list by hand. If it is low, it stays off until its count changes. */
    fun removeFromList(item: Item) {
        patch(item.id, mapOf("onList" to false, "inCart" to false, "cartQty" to 0, "autoAdded" to false, "snoozed" to isLow(item)))
        say("${item.name} fora da lista") {
            patch(item.id, mapOf("onList" to true, "inCart" to item.inCart, "cartQty" to item.cartQty, "autoAdded" to item.autoAdded, "snoozed" to item.snoozed))
        }
    }

    /* ---------- stock at home ---------- */

    private val ruled = mutableMapOf<String, Long>()

    private fun applyStockRule(all: List<Item>) {
        val now = System.currentTimeMillis()
        // Each item changed once per version of it, so two phones or a slow sync can't make it flap.
        val changes = autoListChanges(all, now).filter { (iid, _) ->
            val v = all.first { it.id == iid }.updatedAt
            if (ruled[iid] == v) false else { ruled[iid] = v; true }
        }
        if (changes.isNotEmpty()) repo.patchMany(id, changes)
    }

    private val tapped = mutableMapOf<String, Pair<Long, Int>>() // item id -> (item version tapped on, sum of those taps)

    /** −1 / +1 at home. Counts are increments, so two phones tapping at once both count. */
    fun adjustStock(item: Item, delta: Int, quiet: Boolean = false): Used? {
        // Fast taps arrive before the row has refreshed: count the ones already made on this same copy of
        // the item, so the count can't go below zero and the message shows the right number.
        val (version, sum) = tapped[item.id]?.takeIf { it.first == item.updatedAt } ?: (item.updatedAt to 0)
        val cur = (item.stock ?: 0) + sum
        if (cur + delta < 0) return null
        tapped[item.id] = version to sum + delta
        val fields = mutableMapOf<String, Any?>("stock" to FieldValue.increment(delta.toLong()), "snoozed" to false)
        val stamps = if (delta < 0) newStamps(-delta) else emptyList()
        if (stamps.isNotEmpty()) fields["used"] = addUses(item, stamps)
        patch(item.id, fields)
        val after = cur + delta
        val undo = {
            val back = mutableMapOf<String, Any?>("stock" to FieldValue.increment(-delta.toLong()))
            // The use is taken back too, or "how fast you go through it" would count a pack you didn't use.
            if (stamps.isNotEmpty()) back["used"] = FieldValue.arrayRemove(*stamps.toTypedArray())
            patch(item.id, back)
        }
        val low = item.minStock > 0 && after < item.minStock && !item.onList
        if (!quiet) say("${item.name}: $after em casa" + if (low) " · vai para a lista" else "", undo = undo)
        return Used(after, low, undo)
    }

    /** [n] packs used up at once (a code linked after the "Gastei" scan); one message, one undo for all. */
    fun usedMany(item: Item, n: Int) {
        val all = List(n.coerceAtLeast(1)) { usedOne(item, quiet = true) }
        val last = all.last()
        say("${item.name}: " + (if (n > 1) "−$n · " else "") + "${last.left} em casa" + if (last.toList) " · vai para a lista" else "") {
            all.forEach { it.undo() }
        }
    }

    /** One use recorded: the count left at home, whether that sends it to the list, and how to take it back. */
    data class Used(val left: Int, val toList: Boolean, val undo: () -> Unit)

    private var lastStamp = 0L
    /** Distinct times for uses (an array can't hold the same value twice, and undo removes by value). */
    private fun newStamps(n: Int): List<Long> = List(n) { lastStamp = maxOf(System.currentTimeMillis(), lastStamp + 1); lastStamp }

    /**
     * Adds uses without rewriting the list, so two quick uses from a not-yet-refreshed copy of the item both
     * count. Only when the list is full is it rewritten, to keep the newest 40.
     */
    private fun addUses(item: Item, stamps: List<Long>): Any =
        if (item.used.size + stamps.size > 40) (item.used + stamps).takeLast(40) else FieldValue.arrayUnion(*stamps.toTypedArray())

    /** Typed correction of the count at home (undo restores the old number). */
    fun correctStock(item: Item, n: Int) {
        val before = item.stock ?: 0
        if (n == before) return
        setStock(item, n)
        say("${item.name}: corrigido para $n em casa") { setStock(item, before) }
    }

    fun setStock(item: Item, n: Int) = patch(item.id, mapOf("stock" to n.coerceIn(0, 999), "snoozed" to false))
    fun setMin(item: Item, n: Int) = patch(item.id, mapOf("minStock" to n.coerceIn(0, 99)))

    fun track(item: Item) = patch(item.id, mapOf("stock" to (item.stock ?: 0)))
    fun untrack(item: Item) {
        patch(item.id, mapOf("stock" to null, "minStock" to 0, "snoozed" to false))
        say("${item.name}: já não se conta em casa") { patch(item.id, mapOf("stock" to item.stock, "minStock" to item.minStock, "snoozed" to item.snoozed)) }
    }

    /** Forgets what is bought at [market], with a way back. */
    fun forgetEntry(item: Item, market: Market) {
        val old = item.products[market.id] ?: return
        setEntry(item, market.id, null)
        say("${item.name}: produto do ${market.name} esquecido") { item(item.id)?.let { now -> setEntry(now, market.id, old) } }
    }

    /** Starts tracking an item by name (creating it, off the list, if it doesn't exist). Returns its id. */
    fun trackByName(raw: String, existing: Item? = null): String? {
        val name = raw.trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) return null
        val found = existing ?: items().firstOrNull { it.nameKey == nameKey(name) }
        if (found != null) { if (found.stock == null) track(found); return found.id }
        val newId = "i-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        repo.save(id, Item(id = newId, name = name.replaceFirstChar { it.uppercase() }, nameKey = nameKey(name), stock = 0, addedAt = System.currentTimeMillis()))
        return newId
    }

    /** Adds by name. An existing item comes back with everything it remembers. Returns the id of a new item. */
    fun add(raw: String, existing: Item? = null): String? {
        val name = raw.trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) return null
        val found = existing ?: items().firstOrNull { it.nameKey == nameKey(name) }
        if (found != null) {
            if (found.onList) { say(if (found.inCart) "${found.name} já está no carrinho" else "${found.name} já está na lista"); return null }
            patch(found.id, mapOf("onList" to true, "inCart" to false, "addedAt" to System.currentTimeMillis()))
            // Sold only elsewhere as far as the item knows: it would come back to the list and not show here.
            val here = _snap.value?.meta?.markets?.firstOrNull { it.id == _view.value }
            if (here != null && found.markets.isNotEmpty() && here.id !in found.markets) {
                val where = _snap.value?.meta?.markets.orEmpty().filter { it.id in found.markets }.joinToString(", ") { it.name }
                say("${found.name} na lista, mas só para $where", action = "Também aqui") { setMarket(found, here.id, true) }
                return null
            }
            val remembered = found.products.values.any { it.picks.isNotEmpty() || it.term.isNotBlank() }
            say(if (remembered) "${found.name} de volta, com as marcas que escolheste" else "${found.name} de volta à lista")
            return null
        }
        val newId = "i-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        val item = Item(
            id = newId, name = name.replaceFirstChar { it.uppercase() }, nameKey = nameKey(name),
            onList = true, addedAt = System.currentTimeMillis(),
        )
        repo.save(id, item)
        say("${item.name} adicionado")
        return newId
    }

    /* ---------- scanning at home ---------- */

    /** The item a barcode is linked to (by market product or home link), else what the shops say it is. */
    suspend fun lookupHome(ean: String): Pair<Item?, Product?> {
        val hit = pt.felipe.compras.logic.findByEan(items(), ean, null)?.first
        if (hit != null) return hit to null
        val store = _view.value?.takeIf { it in Stores.BARCODE } ?: "continente"
        return null to runCatching { stores.byBarcode(store, ean) }.getOrNull()
    }

    fun linkEan(item: Item, ean: String) {
        if (ean.isNotBlank() && ean !in item.eans) patch(item.id, mapOf("eans" to FieldValue.arrayUnion(ean)))
    }

    /**
     * After a barcode is linked at home: finds that product at every online market of the list and saves it
     * there with today's price, so the item is ready to buy wherever the brand is sold. [except] is a market
     * already set by hand (a price you typed there isn't replaced).
     */
    fun assignMarkets(itemId: String, ean: String, known: Product?, except: String? = null) = viewModelScope.launch {
        val at = assign(itemId, ean, known, except)
        if (at.isNotEmpty()) say("${item(itemId)?.name.orEmpty()}: à venda em ${at.joinToString(", ") { it.name }}")
    }

    /** [assign], carrying on by itself if the screen that waits for it closes. */
    fun assignAsync(itemId: String, ean: String) = viewModelScope.async { assign(itemId, ean, stores.byBarcode(null, ean)) }

    /** Does the work of [assignMarkets] and returns the markets where the product was found. */
    suspend fun assign(itemId: String, ean: String, known: Product?, except: String? = null): List<Market> {
        val found = findAtStores(ean, known, except)
        // A new item reaches the snapshot a moment after it is saved.
        val item = withTimeoutOrNull(5_000) { _snap.first { s -> s?.items?.any { it.id == itemId } == true } }
            ?.items?.first { it.id == itemId } ?: return emptyList()
        val now = System.currentTimeMillis()
        val products = item.products.toMutableMap()
        val at = mutableListOf<Market>()
        for ((m, p) in found) {
            val cur = products[m.id] ?: MarketEntry()
            if (cur.mode == Mode.CHEAPEST) continue // "the cheapest" already covers every brand there
            products[m.id] = cur.copy(picks = cur.picks.filter { it.id != p.id } + p, checkedAt = now)
            at += m
        }
        if (at.isEmpty()) return at
        patch(item.id, mapOf("products" to products.mapValues { it.value.toMap() }, "markets" to pt.felipe.compras.logic.marketsWith(item, at.map { it.id })))
        return at
    }

    /** The scanned product at every online market of the list, with today's price (markets that don't sell it are left out). */
    suspend fun findAtStores(ean: String, known: Product?, except: String? = null): List<Pair<Market, Product>> {
        val (byCode, byName) = _snap.value?.meta?.markets.orEmpty().filter { it.id in Stores.ONLINE && it.id != except }.partition { it.id in Stores.BARCODE }
        suspend fun look(markets: List<Market>, names: List<Product?>) = kotlinx.coroutines.coroutineScope {
            val all = items()
            markets.map { m -> async { m to runCatching { productByNames(stores, m.id, ean, names, all) }.getOrNull() } }
                .awaitAll().mapNotNull { (m, p) -> p?.let { m to it.copy(qty = packQty(it)) } }
        }
        // Stores that know barcodes first: what they call the product are the names to look for in the others.
        val exact = look(byCode, listOf(known))
        return exact + look(byName, exact.map { it.second } + known)
    }

    /** "Ver preços": what a scanned code is, the item it belongs to (if any) and its price at each store. */
    data class PriceCheck(val ean: String, val item: Item?, val product: Product?, val found: List<Pair<Market, Product>>)

    suspend fun priceCheck(ean: String): PriceCheck {
        val item = pt.felipe.compras.logic.findByEan(items(), ean, null)?.first
        val known = item?.products?.values?.flatMap { it.picks }?.firstOrNull { it.ean.trimStart('0') == ean.trimStart('0') }
        val found = findAtStores(ean, known)
        val product = found.firstOrNull()?.second ?: known ?: runCatching { stores.byBarcode(null, ean) }.getOrNull()
        return PriceCheck(ean, item, product, found)
    }

    /**
     * Puts a price-checked product on the list: into [existing] (it becomes one of its brands) or as a new item
     * named [name]. Every store that sells it gets the product selected, so its prices show at once.
     */
    fun addFromPriceCheck(check: PriceCheck, existing: Item?, name: String) {
        val now = System.currentTimeMillis()
        fun withFound(products: Map<String, MarketEntry>): Map<String, MarketEntry> {
            val out = products.toMutableMap()
            for ((m, p) in check.found) {
                val cur = out[m.id] ?: MarketEntry()
                if (cur.mode == Mode.CHEAPEST) continue // "the cheapest" already covers every brand there
                out[m.id] = cur.copy(mode = Mode.PICK, picks = cur.picks.filter { it.id != p.id } + p, checkedAt = now)
            }
            return out
        }
        val markets = check.found.map { it.first.id }
        if (existing != null) {
            val fields = mutableMapOf<String, Any?>(
                "products" to withFound(existing.products).mapValues { it.value.toMap() },
                "markets" to pt.felipe.compras.logic.marketsWith(existing, markets),
            )
            if (check.ean !in existing.eans && pt.felipe.compras.logic.findByEan(listOf(existing), check.ean, null) == null) fields["eans"] = existing.eans + check.ean
            val already = existing.onList && !existing.inCart
            if (!already) fields += mapOf("onList" to true, "inCart" to false, "cartQty" to 0, "addedAt" to now, "snoozed" to false)
            patch(existing.id, fields)
            say(if (already) "${existing.name} já estava na lista" else "${existing.name} na lista")
            check.found.forEach { (m, p) -> p.price?.let { recordPrice(existing.id, m.id, it) } }
            return
        }
        val clean = name.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
        if (clean.isEmpty()) return
        val newId = "i-${now.toString(36)}-${(1000..9999).random()}"
        repo.save(id, Item(
            id = newId, name = clean, nameKey = nameKey(clean), category = pt.felipe.compras.logic.guessCategory(clean, items()),
            markets = markets, products = withFound(emptyMap()), eans = listOf(check.ean), onList = true, addedAt = now,
            history = check.found.mapNotNull { (m, p) -> p.price?.let { pt.felipe.compras.data.PricePoint(m.id, now, it) } },
        ))
        say("$clean na lista" + if (markets.isNotEmpty()) " · ${check.found.joinToString(", ") { it.first.name }}" else "")
    }

    /** A scan at home means one pack used up. Undo in the toast. An untracked item starts being tracked at 0. */
    fun usedOne(item: Item, quiet: Boolean = false): Used {
        if ((item.stock ?: 0) > 0) adjustStock(item, -1, quiet)?.let { return it }
        // Nothing left to take away (or a quick second scan already took the last one): the use still counts.
        val stamps = newStamps(1)
        val fields = mutableMapOf<String, Any?>("used" to addUses(item, stamps))
        if (item.stock == null) fields["stock"] = 0
        patch(item.id, fields)
        val undo = {
            // An item that wasn't counted at home goes back to not being counted.
            patch(item.id, mapOf("used" to FieldValue.arrayRemove(*stamps.toTypedArray())) + if (item.stock == null) mapOf("stock" to null) else emptyMap())
        }
        val low = item.minStock > 0 && !item.onList
        if (!quiet) say("${item.name}: 0 em casa" + if (low) " · vai para a lista" else "", undo = undo)
        return Used(0, low, undo)
    }

    /**
     * Put-away: the [n]-th pack of this item scanned in this session. Packs the purchase already counted
     * ("Terminar compras" or a receipt today) are only confirmed; extra ones are added. [item] is [PutBack.after] of
     * the pack before, since fast taps arrive before the list has refreshed.
     */
    fun putAway(item: Item, n: Int): PutBack {
        val now = System.currentTimeMillis()
        if (!pt.felipe.compras.logic.putAwayAdds(item, n, now)) return PutBack(false, item, item) {}
        val source = scanSource(item, now)
        val after = item.copy(
            stock = (item.stock ?: 0) + 1, snoozed = false, lastBought = now, lastBoughtQty = n,
            lastBoughtBy = if (source.isEmpty()) item.lastBoughtBy else "scan", bought = pt.felipe.compras.logic.afterScan(item, 1, now),
        )
        patch(item.id, mapOf("stock" to FieldValue.increment(1), "snoozed" to false, "lastBought" to now, "lastBoughtQty" to n, "bought" to after.bought.toMaps()) + source)
        return PutBack(true, item, after) {
            patch(item.id, mapOf(
                // An item that wasn't counted at home goes back to not being counted.
                "stock" to if (item.stock == null) null else FieldValue.increment(-1), "lastBought" to item.lastBought, "lastBoughtQty" to item.lastBoughtQty,
                "lastBoughtBy" to item.lastBoughtBy, "bought" to item.bought.toMaps(), "snoozed" to item.snoozed,
            ))
        }
    }

    /** One pack put away: whether it was added (or already counted by the purchase), the item around it, and how to take it back. */
    class PutBack(val added: Boolean, val before: Item, val after: Item, val undo: () -> Unit)

    /** Several packs of one item at once (an unknown code linked after put-away). Returns how many were added. */
    fun putAwayMany(item: Item, n: Int): Int {
        val now = System.currentTimeMillis()
        val add = n - pt.felipe.compras.logic.alreadyCounted(item, now)
        if (add <= 0) return 0
        patch(item.id, mapOf("stock" to FieldValue.increment(add.toLong()), "snoozed" to false, "lastBought" to now, "lastBoughtQty" to n, "bought" to pt.felipe.compras.logic.afterScan(item, add, now).toMaps()) + scanSource(item, now))
        return add
    }

    /** Put-away on top of a purchase of the last day keeps that purchase's source; on its own it is the source. */
    private fun scanSource(item: Item, now: Long): Map<String, Any?> =
        if (now - item.lastBought < 24 * 3600_000L) emptyMap() else mapOf("lastBoughtBy" to "scan")

    /** Creates an item at home from a scanned product that matched nothing. Returns its id. */
    fun createFromScan(name: String, ean: String): String {
        val now = System.currentTimeMillis()
        val newId = "i-${now.toString(36)}-${(1000..9999).random()}"
        val clean = name.trim().replaceFirstChar { it.uppercase() }
        repo.save(id, Item(
            id = newId, name = clean, nameKey = nameKey(clean), category = pt.felipe.compras.logic.guessCategory(clean, items()),
            stock = 0, eans = listOf(ean), addedAt = now,
        ))
        return newId
    }

    /** A new item named from a receipt line (not on the list). Returns its id. */
    fun createFromReceipt(name: String): String {
        val now = System.currentTimeMillis()
        val newId = "i-${now.toString(36)}-${(1000..9999).random()}"
        val clean = name.trim().replaceFirstChar { it.uppercase() }
        repo.save(id, Item(id = newId, name = clean, nameKey = nameKey(clean), category = pt.felipe.compras.logic.guessCategory(clean, items()), addedAt = now))
        return newId
    }

    /** Creates an item from the new-item sheet, with the product chosen there (nothing is created before). Returns its id. */
    fun createItem(
        name: String, category: String, choice: Choice, at: Market?, results: List<Product>,
        qty: Int, onList: Boolean, stock: Int?, min: Int, ean: String = "",
    ): String {
        val now = System.currentTimeMillis()
        val entry = when (choice) {
            is Choice.Pick -> MarketEntry(Mode.PICK, picks = listOf(choice.product.copy(qty = packQty(choice.product))), checkedAt = 0)
            Choice.Cheapest -> MarketEntry(Mode.CHEAPEST, term = name.trim(), best = pt.felipe.compras.logic.cheapestOf(results, ""), checkedAt = now)
            Choice.NameOnly -> null
        }
        // Same name as an item you have: it's another brand of it, not a second item.
        items().firstOrNull { it.nameKey == nameKey(name.trim()) }?.let { linkEan(it, ean); return addToExisting(it, entry, at, onList, stock, min) }
        val newId = "i-${now.toString(36)}-${(1000..9999).random()}"
        val clean = name.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
        val item = Item(
            id = newId, name = clean, nameKey = nameKey(clean), category = category, qty = if (qty > 1) "$qty" else "",
            // Only a product chosen at a store ties the item to it; a name alone can be bought anywhere, so it shows everywhere.
            markets = if (entry != null) listOfNotNull(_view.value, at?.id).distinct() else emptyList(),
            products = if (entry != null && at != null) mapOf(at.id to entry) else emptyMap(),
            onList = onList, addedAt = now, stock = stock, minStock = min, eans = listOfNotNull(ean.ifBlank { null }),
        )
        repo.save(id, item)
        say(if (onList) "${item.name} adicionado" else "${item.name}: a controlar em casa")
        return newId
    }

    /**
     * Two items that are the same thing (another brand, another market, another name): [other] goes into [keep].
     * Counts add up; brands, barcodes and receipt names all stay. Undo restores both.
     */
    fun merge(keep: Item, other: Item) {
        if (keep.id == other.id) return
        val list = _listId.value ?: return
        viewModelScope.launch {
            val before = repo.merge(list, keep, other, { a, b -> pt.felipe.compras.logic.mergeFields(a, b) })
            val total = if (before.stock == null && other.stock == null) null else (before.stock ?: 0) + (other.stock ?: 0)
            // Undo puts back both items as they were just before the merge.
            say("${other.name} juntado a ${keep.name}" + (total?.let { " · $it em casa" } ?: "")) {
                repo.save(list, before); repo.save(list, other)
            }
        }
    }

    /** A receipt (PDF or photo) shared to the app, waiting to be read and reviewed. */
    class SharedReceipt(val bytes: ByteArray, val isPdf: Boolean)
    private val _shared = MutableStateFlow<SharedReceipt?>(null)
    val shared: StateFlow<SharedReceipt?> = _shared.asStateFlow()
    fun shareReceipt(bytes: ByteArray, isPdf: Boolean) { _shared.value = SharedReceipt(bytes, isPdf) }
    fun sharedTaken() { _shared.value = null }

    private val _notSame = MutableStateFlow(prefs.getStringSet("notSame", emptySet())!!.toSet())
    /** Pairs of items (sorted ids joined by "|") you said are different, so Casa stops asking. Kept on this phone. */
    val notSamePairs: StateFlow<Set<String>> = _notSame.asStateFlow()
    fun notSame(a: Item, b: Item) {
        _notSame.value = _notSame.value + setOf(a.id, b.id).sorted().joinToString("|")
        prefs.edit().putStringSet("notSame", _notSame.value).apply()
    }

    /** Adds the product chosen for a new item to an existing item of the same name (one item, many brands). */
    private fun addToExisting(found: Item, entry: MarketEntry?, at: Market?, onList: Boolean, stock: Int?, min: Int): String {
        val fields = mutableMapOf<String, Any?>()
        if (entry != null && at != null) {
            val cur = found.products[at.id]
            val merged = if (cur == null || cur.mode == Mode.CHEAPEST || entry.mode == Mode.CHEAPEST) entry
                else cur.copy(picks = (cur.picks + entry.picks).distinctBy { it.id })
            fields["products"] = (found.products + (at.id to merged)).mapValues { it.value.toMap() }
            fields["markets"] = pt.felipe.compras.logic.marketsWith(found, listOf(at.id))
        }
        if (onList && !found.onList) fields += mapOf("onList" to true, "inCart" to false, "addedAt" to System.currentTimeMillis())
        // Increment, so a count the other phone changed meanwhile isn't overwritten.
        if (stock != null) { fields["stock"] = FieldValue.increment(stock.toLong()); if (min > found.minStock) fields["minStock"] = min }
        if (fields.isNotEmpty()) patch(found.id, fields)
        say("${found.name}: já existia" + if (entry != null && at != null) " · marca juntada (${at.name})" else "")
        return found.id
    }

    fun forget(item: Item) {
        repo.delete(id, item.id)
        say("${item.name} esquecido") { repo.save(id, item) }
    }

    /** Adds or removes one market. Written as "add this"/"remove this", so two quick taps (or two phones) both count. */
    fun setMarket(item: Item, marketId: String, on: Boolean) {
        val fields = mutableMapOf<String, Any?>("markets" to if (on) FieldValue.arrayUnion(marketId) else FieldValue.arrayRemove(marketId))
        if (!on && item.preferred == marketId) fields["preferred"] = null
        patch(item.id, fields)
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
        patch(item.id, mapOf("products" to products.mapValues { it.value.toMap() }, "markets" to pt.felipe.compras.logic.marketsWith(item, listOf(market.id))))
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
        recordPrice(itemId, marketId, product?.price ?: price)
    }

    /** Adds a price observation to the item's history (only when it changed). */
    fun recordPrice(itemId: String, marketId: String, price: Double) {
        val item = item(itemId) ?: return
        val h = pt.felipe.compras.logic.withPrice(item.history, marketId, price, System.currentTimeMillis())
        if (h !== item.history) patch(itemId, mapOf("history" to h.map { mapOf("m" to it.market, "t" to it.at, "p" to it.price) }))
    }

    /** Keeps the receipt (photo, text, what was read, what you confirmed) on the phone, then uploads it. */
    fun archiveReceipt(image: android.net.Uri?, source: String, rows: List<String>, receipt: pt.felipe.compras.logic.Receipt, applied: List<ReceiptApply>, pdf: ByteArray? = null) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching {
                pt.felipe.compras.data.ReceiptArchive.save(
                    ctx, image, source, rows, receipt.store, pdf = pdf,
                    parsed = receipt.lines.map { mapOf("text" to it.text, "qty" to it.qty, "price" to it.price, "unitPrice" to it.unitPrice) },
                    applied = applied.map { a -> mapOf("text" to a.text, "itemId" to a.itemId, "item" to (item(a.itemId)?.name ?: ""), "qty" to a.qty, "unitPrice" to a.unitPrice) },
                )
            }
        }
    }

    /** Shares all saved receipts as one ZIP (to the Claude app, Drive, e-mail…). */
    fun exportReceipts(done: () -> Unit = {}) {
        val ctx = getApplication<Application>()
        if (pt.felipe.compras.data.ReceiptArchive.count(ctx) == 0) { say("Ainda não há talões guardados"); return }
        viewModelScope.launch {
            try { exportZipAndShare(ctx) } finally { done() }
        }
    }

    private suspend fun exportZipAndShare(ctx: Application) {
        runCatching { pt.felipe.compras.data.ReceiptArchive.exportZip(ctx) }.onSuccess { zip ->
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", zip)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/zip")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            ctx.startActivity(android.content.Intent.createChooser(send, "Exportar talões").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { say("Não foi possível exportar os talões") }
    }

    /** Deletes the receipts already exported; [done] runs afterwards (on the main thread) so the screen can recount. */
    fun deleteExportedReceipts(done: () -> Unit) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching { pt.felipe.compras.data.ReceiptArchive.deleteExported(ctx) }
                .onSuccess { n -> say(if (n == 1) "1 talão apagado" else "$n talões apagados") }
                .onFailure { say("Não foi possível apagar os talões") }
            done()
        }
    }

    /** One receipt line the user confirmed: which item, how many packs, and what the line cost in all. */
    data class ReceiptApply(val text: String, val itemId: String, val qty: Int, val total: Double, val weighed: Boolean = false) {
        val unitPrice get() = total / qty.coerceAtLeast(1)
    }

    /**
     * Applies a reviewed receipt: learns each line's name, adds packs at home, takes bought items off the list,
     * and records the prices paid. [key] tells this receipt from others: the receipt of a "Terminar compras"
     * adds only what that didn't count, another receipt is a new purchase and is added in full.
     * [partial] = some lines were left out, so the counts at home are not lowered.
     */
    fun applyReceipt(marketId: String?, rows: List<ReceiptApply>, key: String, partial: Boolean) {
        val now = System.currentTimeMillis()
        val byItem = rows.groupBy { it.itemId }
        val learned = rows.associate { nameKey(it.text) to it.itemId }
        val patches = byItem.mapNotNull { (iid, rs) ->
            val item = item(iid) ?: return@mapNotNull null
            val qty = rs.sumOf { it.qty }
            // What a pack cost: the lines' totals over their packs (a quantity changed in the review counts too).
            val paid = Math.round(rs.sumOf { it.total } / qty.coerceAtLeast(1) * 100) / 100.0
            val (add, bought) = pt.felipe.compras.logic.receiptAdds(item, qty, key, marketId, paid, now, partial)
            val f = mutableMapOf<String, Any?>(
                "aliases" to (item.aliases + rs.map { nameKey(it.text) }).distinct().takeLast(20),
                "lastBought" to now, "lastBoughtBy" to key, "bought" to bought.toMaps(),
                "lastBoughtQty" to pt.felipe.compras.logic.alreadyCounted(item.copy(bought = bought), now),
            )
            // Only items counted at home (some things, like a spray of olive oil, aren't worth counting).
            if (item.stock != null && add != 0) f["stock"] = FieldValue.increment(add.toLong())
            if (item.onList) { f["onList"] = false; f["inCart"] = false; f["cartQty"] = 0; f["autoAdded"] = false }
            // A pack price only when the lines agree on one: a bag sold by weight, or two products on one item, is not.
            val packPrice = rs.takeIf { l -> l.none { it.weighed } && l.map { Math.round(it.unitPrice * 100) }.distinct().size == 1 }?.let { paid }
            if (marketId != null && packPrice != null) {
                val h = pt.felipe.compras.logic.withPrice(item.history, marketId, packPrice, now)
                f["history"] = h.map { mapOf("m" to it.market, "t" to it.at, "p" to it.price) }
                // Where prices can't be fetched, the receipt is the price.
                if (marketId !in Stores.ONLINE) {
                    val cur = item.products[marketId] ?: MarketEntry()
                    f["products"] = (item.products + (marketId to cur.copy(manual = packPrice))).mapValues { it.value.toMap() }
                    f["markets"] = pt.felipe.compras.logic.marketsWith(item, listOf(marketId))
                }
            }
            iid to f
        }
        // A receipt name now given to another item is forgotten by the item that had learned it, so it isn't matched there again.
        val unlearn = items().filter { it.id !in byItem }.mapNotNull { other ->
            val keep = other.aliases.filter { learned[it] == null }
            if (keep.size == other.aliases.size) null else other.id to mapOf<String, Any?>("aliases" to keep)
        }
        if (patches.isNotEmpty()) repo.patchMany(id, patches + unlearn)
        say(if (rows.size == 1) "1 linha do talão aplicada" else "${rows.size} linhas do talão aplicadas")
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
            // Scanning something already in the cart means one more pack.
            val n = if (item.onList && item.inCart) cartCount(item) + 1 else plannedQty(item)
            patch(item.id, mapOf("onList" to true, "inCart" to true, "cartAt" to System.currentTimeMillis(), "cartQty" to n))
            val needs = market != null && pt.felipe.compras.logic.priceAt(item, market) == null
            dismissToast() // "A procurar…"
            _justPicked.value = item.id
            return ScanResult.Matched(item, needs)
        }
        return ScanResult.Unknown(ean, runCatching { stores.byBarcode(market, ean) }.getOrNull())
    }

    /** What "Modo loja" did with one scan, and how to take it back. */
    data class PickedUp(val item: Item, val packs: Int, val needsPrice: Boolean, val undo: () -> Unit)

    /**
     * "Modo loja": one scan is one pack picked up. The first scan puts 1 in the cart (not the planned number:
     * the row then shows how many are still missing), each scan after that one more.
     */
    fun pickedUp(scanned: Item): PickedUp {
        val item = item(scanned.id) ?: scanned
        val market = _view.value
        val n = if (item.onList && item.inCart) cartCount(item) + 1 else 1
        patch(item.id, mapOf("onList" to true, "inCart" to true, "cartAt" to System.currentTimeMillis(), "cartQty" to n))
        val undo = {
            patch(item.id, mapOf("onList" to item.onList, "inCart" to item.inCart, "cartAt" to item.cartAt, "cartQty" to item.cartQty))
            Unit
        }
        return PickedUp(item, n, market != null && pt.felipe.compras.logic.priceAt(item, market) == null, undo)
    }

    /** "Modo loja", something without a barcode (fruit, bread) that is on no list yet: a new item, already in the cart. Returns its id. */
    fun addByHand(name: String): String {
        val now = System.currentTimeMillis()
        val clean = name.trim().replace(Regex("\\s+"), " ").replaceFirstChar { it.uppercase() }
        val newId = "i-${now.toString(36)}-${(1000..9999).random()}"
        repo.save(id, Item(
            id = newId, name = clean, nameKey = nameKey(clean), category = pt.felipe.compras.logic.guessCategory(clean, items()),
            onList = true, inCart = true, cartAt = now, addedAt = now, cartQty = 1,
        ))
        return newId
    }

    /**
     * The product in your hand, as [market] sells it: by barcode where the store's search takes one, otherwise by
     * what the other stores call it. The second value is what the barcode is when this market doesn't have it.
     */
    suspend fun productFor(ean: String, market: Market): Pair<Product?, Product?> {
        // What the code is, first: a store that doesn't know it may answer with something else entirely.
        val known = stores.byBarcode(null, ean)
        suspend fun at(store: String) = runCatching { pt.felipe.compras.logic.productAt(stores, store, ean, known) }.getOrNull()
        if (market.id in Stores.BARCODE) return at(market.id).let { it to (it ?: known) }
        // Asked at the same time: the product is in your hand and each store can take seconds to answer.
        val names = kotlinx.coroutines.coroutineScope {
            Stores.BARCODE.map { s -> async { at(s) } }.awaitAll().filterNotNull()
        }.ifEmpty { listOfNotNull(known) }
        return runCatching { productByNames(stores, market.id, ean, names, items()) }.getOrNull() to names.firstOrNull()
    }

    /** What the current store says a barcode is (with today's price where the store searches by barcode). */
    suspend fun lookupInStore(ean: String): Product? = runCatching { stores.byBarcode(_view.value, ean) }.getOrNull()

    /** What a store said the scanned code is; null for the stand-in made when no store knew it (named by hand). */
    private fun storeFound(p: Product): Product? = p.takeIf { it.id != it.ean }

    /** Links a scanned product to an existing item at the current market and puts the item in the cart. */
    fun linkScan(itemId: String, product: Product, price: Double?, packs: Int? = null) {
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
        val fields = mutableMapOf<String, Any?>("onList" to true, "inCart" to true, "cartAt" to System.currentTimeMillis())
        // Another brand of something already in the cart is more of it, not instead of it.
        if (item.onList && item.inCart) fields["cartQty"] = (cartCount(item) + (packs ?: 1)).coerceAtMost(99)
        else if (packs != null) fields["cartQty"] = packs
        // Remembered whatever the view, so the next scan of it is known.
        if (product.ean.isNotBlank()) fields["eans"] = FieldValue.arrayUnion(product.ean)
        patch(itemId, fields)
        _justPicked.value = itemId
        // Same as linking at home: the product is found at the other stores too, ready to compare and buy there.
        if (product.ean.isNotBlank()) assignMarkets(itemId, product.ean, storeFound(product), except = market)
    }

    /** Creates a new item from a scanned product (already in the cart). Returns its id. */
    fun addScanned(name: String, product: Product, price: Double?, packs: Int? = null): String {
        val market = _view.value
        val newId = "i-${System.currentTimeMillis().toString(36)}-${(1000..9999).random()}"
        val p = product.copy(price = product.price ?: price, qty = packQty(product))
        val products = if (market != null && (p.price != null || p.url.isNotBlank()))
            mapOf(market to MarketEntry(Mode.PICK, picks = listOf(p), checkedAt = System.currentTimeMillis())) else emptyMap()
        repo.save(id, Item(
            id = newId, name = name.trim().replaceFirstChar { it.uppercase() }, nameKey = nameKey(name), products = products,
            category = pt.felipe.compras.logic.guessCategory(name, items()),
            eans = listOfNotNull(product.ean.ifBlank { null }),
            onList = true, inCart = true, cartAt = System.currentTimeMillis(), addedAt = System.currentTimeMillis(), cartQty = packs ?: 0,
        ))
        _justPicked.value = newId
        if (product.ean.isNotBlank()) assignMarkets(newId, product.ean, storeFound(product), except = market)
        return newId
    }

    /* ---------- background price refresh (items on the list, at most once per ~day) ---------- */

    private fun scheduleRefresh(all: List<Item>) {
        val list = _listId.value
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
                                // Only if nothing changed meanwhile: another product chosen while the page was
                                // loading must not be put back, and another list must not be written to.
                                if (fresh.checkedAt != entry.checkedAt && _listId.value == list) item(it.id)?.takeIf { now -> now.products[m] == entry }?.let { now ->
                                    setEntry(now, m, fresh)
                                    pt.felipe.compras.logic.priceAt(now.copy(products = now.products + (m to fresh)), m)?.let { pr -> recordPrice(it.id, m, pr.price) }
                                }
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
