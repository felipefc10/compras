package pt.felipe.compras.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import pt.felipe.compras.logic.isLow
import pt.felipe.compras.logic.plannedQty
import pt.felipe.compras.logic.cartCount
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import pt.felipe.compras.logic.cartTotal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Snapshot
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.displayPrice
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.groupItems
import pt.felipe.compras.logic.listTotal
import androidx.compose.runtime.key
import pt.felipe.compras.logic.ShopCompare
import pt.felipe.compras.logic.compareShops

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListScreen(vm: AppViewModel, snap: Snapshot) {
    val p = LocalPalette.current
    val viewId by vm.view.collectAsState()
    val markets = snap.meta.markets
    val market = markets.firstOrNull { it.id == viewId }

    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    // The camera is a layer of the app's window, under any sheet: the item's sheet steps aside while the picker scans.
    var pickerCamera by remember { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var pricePrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    // "Modo loja": the camera stays open in the store; with no store chosen it first asks which one.
    var inStore by rememberSaveable { mutableStateOf(false) }
    var whichStore by rememberSaveable { mutableStateOf(false) }
    val onStore: () -> Unit = { if (market == null) whichStore = true else inStore = true }
    var scanned by remember { mutableStateOf<AppViewModel.ScanResult.Unknown?>(null) }
    // A scan with no store chosen ("Todos") shows the product's price at every store.
    var priceScan by rememberSaveable { mutableStateOf<String?>(null) }
    val tab by vm.tab.collectAsState()
    var newItem by rememberSaveable { mutableStateOf<String?>(null) }
    var newStock by rememberSaveable { mutableStateOf(false) }
    // Scanning at home: one scan -> Gastei/Arrumei/Lista; put-away -> camera stays open; unknown codes -> link sheet(s).
    var homeScanning by rememberSaveable { mutableStateOf(false) }
    var putAway by rememberSaveable { mutableStateOf(false) }
    // Receipts: choose a source, read it, review, apply.
    var receiptSource by rememberSaveable { mutableStateOf(false) }
    var storeWeb by rememberSaveable { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<pt.felipe.compras.logic.Receipt?>(null) }
    // Kept with the receipt so it can be archived (photo + text + corrections) once reviewed.
    var receiptRows by remember { mutableStateOf<List<String>>(emptyList()) }
    var receiptImage by remember { mutableStateOf<android.net.Uri?>(null) }
    var receiptFrom by remember { mutableStateOf("foto") }
    var receiptPdf by remember { mutableStateOf<ByteArray?>(null) }
    val receiptInput = rememberReceiptInput(
        onText = { rows, uri -> receiptRows = rows; receiptImage = uri; receiptPdf = null; receiptFrom = "foto"; receipt = pt.felipe.compras.logic.parseReceipt(rows) },
        onPdf = { rows, bytes ->
            val r = pt.felipe.compras.logic.parseReceipt(rows)
            if (r.lines.isEmpty()) vm.say("A fatura não tem linhas de produtos que se consigam ler.")
            else { receiptRows = rows; receiptImage = null; receiptPdf = bytes; receiptFrom = "pdf"; receipt = r }
        },
        onError = { vm.say(it) },
    )
    // A PDF or photo shared to the app ("Partilhar -> Compras" from Gmail or Files): read it into the review.
    val shared by vm.shared.collectAsState()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(shared) {
        val s = shared ?: return@LaunchedEffect
        // Cleared only at the end: clearing it first would change this effect's key and cancel the reading.
        runCatching {
            if (s.isPdf) {
                val rows = pdfRows(ctx, s.bytes)
                val r = pt.felipe.compras.logic.parseReceipt(rows)
                if (r.lines.isEmpty()) vm.say("A fatura não tem linhas de produtos que se consigam ler.")
                else { vm.dismissToast(); receiptRows = rows; receiptImage = null; receiptPdf = s.bytes; receiptFrom = "pdf"; receipt = r }
            } else {
                val f = java.io.File(ctx.cacheDir, "receipts").apply { mkdirs() }.let { java.io.File(it, "partilhado.jpg") }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { f.writeBytes(s.bytes) }
                val uri = android.net.Uri.fromFile(f)
                val rows = ocrRows(ctx, uri)
                val r = pt.felipe.compras.logic.parseReceipt(rows)
                if (r.lines.isEmpty()) vm.say("Não se leram produtos nesta imagem.")
                else { vm.dismissToast(); receiptRows = rows; receiptImage = uri; receiptPdf = null; receiptFrom = "foto"; receipt = r }
            }
        }.onFailure { if (it !is kotlinx.coroutines.CancellationException) vm.say("Não foi possível ler o ficheiro partilhado.") }
        vm.sharedTaken()
    }
    if (shared != null) ReadingDialog(onCancel = null)
    var linkQueue by remember { mutableStateOf<List<Triple<String, Int, Boolean>>>(emptyList()) } // barcode, packs, from put-away
    val focusMgr = LocalFocusManager.current
    val keyboardCtl = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val onNew: (String, Boolean) -> Unit = { name, stock -> keyboardCtl?.hide(); focusMgr.clearFocus(); newItem = name; newStock = stock }
    fun noKeyboard() { keyboardCtl?.hide(); focusMgr.clearFocus() } // it would cover the sheet or the camera
    val open: (String) -> Unit = { noKeyboard(); editing = it }
    val finished by vm.finished.collectAsState()
    val scope = rememberCoroutineScope()
    val tick: (Item) -> Unit = { vm.toggleCart(it) }
    val lowCount = remember(snap.items) { snap.items.count(::isLow) }
    val ime = WindowInsets.isImeVisible
    val hasUpdate = vm.update.collectAsState().value != null

    BoxWithConstraints(Modifier.fillMaxSize().background(p.bg)) {
        // Inner screen: Lista / Lista + Casa / Casa. Cover screen: Lista / Casa.
        val wide = maxWidth >= 600.dp
        val view = if (!wide && tab == AppViewModel.TAB_BOTH) AppViewModel.TAB_LIST else tab
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (view) {
                    AppViewModel.TAB_BOTH -> Row(Modifier.fillMaxSize()) {
                        ListPane(vm, snap, market, Modifier.weight(1f), tick, onOpen = open, onScan = { noKeyboard(); scanning = true }, onNew = onNew, onStore = onStore, onPrice = { pricePrompt = it })
                        Box(Modifier.fillMaxHeight().width(1.dp).background(p.line))
                        CasaPane(vm, snap, Modifier.weight(1f), onOpen = open, onNew = onNew, onScan = { noKeyboard(); homeScanning = true }, onPutAway = { putAway = true }, onReceipt = { receiptSource = true })
                    }
                    AppViewModel.TAB_CASA -> CasaPane(vm, snap, Modifier.fillMaxSize(), onOpen = open, onNew = onNew, onScan = { noKeyboard(); homeScanning = true }, onPutAway = { putAway = true }, onReceipt = { receiptSource = true })
                    else -> ListPane(vm, snap, market, Modifier.fillMaxSize(), tick, onOpen = open, onScan = { noKeyboard(); scanning = true }, onNew = onNew, onStore = onStore, onPrice = { pricePrompt = it })
                }
                // Keeps scrolled content from showing through the transparent status bar.
                Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(p.bg).align(Alignment.TopCenter))
                val picked by vm.justPicked.collectAsState()
                ToastHost(vm, Modifier.align(Alignment.BottomCenter), lift = if ((picked != null || snap.items.any { it.onList && it.inCart }) && !ime && view != AppViewModel.TAB_CASA) 72.dp else 0.dp)
            }
            // The keyboard takes the bar's place while typing.
            if (!ime) BottomBar(view, wide, lowCount, hasUpdate, onTab = { vm.setTab(it) }, onSettings = { settings = true })
        }
    }
    UpdateAlert(vm)
    CrashAlert(vm)

    editing?.let { id ->
        val item = snap.items.firstOrNull { it.id == id }
        if (item == null) editing = null
        else ItemSheet(vm, item, markets, hidden = picker != null && pickerCamera, onClose = { editing = null }, onPick = { m -> picker = id to m })
    }
    picker?.let { (id, mId) ->
        val item = snap.items.firstOrNull { it.id == id }
        val m = markets.firstOrNull { it.id == mId }
        if (item == null || m == null) { picker = null; pickerCamera = false }
        else ProductPicker(vm, item, m, onCamera = { pickerCamera = it }, onClose = { picker = null; pickerCamera = false })
    }
    // When the picker or the item sheet closes, don't let focus (and the keyboard) jump into the item's name field.
    val focus = LocalFocusManager.current
    LaunchedEffect(picker, editing, newItem) { if (picker == null && editing == null && newItem == null) { delay(250); focus.clearFocus() } }
    if (settings) SettingsSheet(vm, snap, onClose = { settings = false })
    pricePrompt?.let { id ->
        val item = snap.items.firstOrNull { it.id == id }
        // A just-created item reaches the list a moment later: wait for it instead of dropping the question.
        if (market == null) pricePrompt = null
        else if (item != null) PricePrompt(vm, item, market, onClose = { pricePrompt = null })
    }
    if (scanning) BarcodeScanner(title = market?.let { "Pôr no carrinho · ${it.name}" } ?: "Ver preços em cada loja", onClose = { scanning = false }, onResult = { ean ->
        scanning = false
        if (market == null) { priceScan = ean; return@BarcodeScanner }
        vm.say("A procurar o código $ean…")
        scope.launch {
            when (val r = vm.scan(ean)) {
                AppViewModel.ScanResult.Matched -> {} // the bar shows it, with its quantity and price
                is AppViewModel.ScanResult.Unknown -> { vm.dismissToast(); scanned = r }
            }
        }
    })
    if (whichStore) WhichStoreSheet(markets, onClose = { whichStore = false }) { m -> whichStore = false; vm.setView(m.id); inStore = true }
    if (inStore && market != null) MarketMode(vm, snap.items, market, onClose = { inStore = false }, onFinish = { inStore = false; vm.finishShopping() })
    scanned?.let { r -> ScanLinkSheet(vm, r.ean, r.product, snap.items, market, onClose = { scanned = null }) }
    priceScan?.let { ean -> PriceCheckSheet(vm, ean, snap.items, markets, onClose = { priceScan = null }) }
    finished?.let { FinishedSheet(vm, it, market, onReceipt = { vm.closeFinished(offerUndo = false); receiptSource = true }) }
    if (receiptSource) ReceiptSourceSheet(
        onPhoto = { receiptSource = false; receiptInput.takePhoto() },
        onImage = { receiptSource = false; receiptInput.pickImage() },
        onPdf = { receiptSource = false; receiptInput.pickPdf() },
        onContinente = { receiptSource = false; storeWeb = true },
        onClose = { receiptSource = false },
    )
    if (storeWeb) ContinenteFetch(
        amount = vm.lastShop?.takeIf { it.first == java.time.LocalDate.now().toString() }?.second,
        onPdf = { bytes, _ ->
            storeWeb = false
            scope.launch {
                val rows = pdfRows(ctx, bytes) // off the main thread
                val r = pt.felipe.compras.logic.parseReceipt(rows)
                if (r.lines.isEmpty()) vm.say("O talão não tem linhas de produtos que se consigam ler.")
                else { receiptRows = rows; receiptImage = null; receiptPdf = bytes; receiptFrom = "cartao-continente"; receipt = if (r.store == null) r.copy(store = "continente") else r }
            }
        },
        onClose = { storeWeb = false },
    )
    receipt?.let { r ->
        ReceiptReviewSheet(vm, r, snap.items, markets, onRetry = {
            vm.archiveReceipt(receiptImage, receiptFrom, receiptRows, r, emptyList(), receiptPdf)
            receipt = null; receiptSource = true
        }) { applied ->
            vm.archiveReceipt(receiptImage, receiptFrom, receiptRows, r, applied, receiptPdf)
            receipt = null
        }
    }
    if (homeScanning) UseUpScanner(vm, snap.items) { unknown ->
        homeScanning = false
        linkQueue = unknown.map { (ean, n) -> Triple(ean, n, false) }
    }
    if (putAway) PutAwayScanner(vm, snap.items) { unknown ->
        putAway = false
        linkQueue = unknown.map { (ean, n) -> Triple(ean, n, true) }
    }
    linkQueue.firstOrNull()?.let { (ean, n, fromPutAway) ->
        LinkHomeSheet(vm, ean, n, snap.items) { item ->
            linkQueue = linkQueue.drop(1)
            if (item == null) vm.say(if (n == 1) "Código ignorado: não foi contado" else "Código ignorado: $n embalagens não contadas", action = "Voltar") {
                linkQueue = listOf(Triple(ean, n, fromPutAway)) + linkQueue
            } else {
                if (fromPutAway) {
                    val added = vm.putAwayMany(snap.items.firstOrNull { it.id == item.id } ?: item, n)
                    vm.say(if (added > 0) "${item.name}: +$added em casa" else "${item.name}: já contado nas compras")
                } else vm.usedMany(snap.items.firstOrNull { it.id == item.id } ?: item, n)
            }
        }
    }
    newItem?.let { name ->
        NewItemSheet(vm, name, snap.items, markets, market, forStock = newStock) { newItem = null }
    }
}

/** The cart is at the end of the list: how many packs and how much so far, and a tap goes there. */
@Composable
private fun CartPeek(packs: Int, sum: Double, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp).fillMaxWidth().shadow(8.dp, RoundedCornerShape(14.dp)).background(p.surface, RoundedCornerShape(14.dp))
            .border(1.dp, p.line, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.ShoppingCart, null, tint = p.ok, modifier = Modifier.size(20.dp))
        Text("No carrinho: $packs" + if (sum > 0) " · ${eur(sum)}" else "", color = p.ink, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("Ver", color = p.act, fontWeight = FontWeight.Bold)
    }
}

/**
 * What just went into the cart, with its quantity at hand. It stays until the next item, until closed, or until
 * half a minute goes by without touching it, so there is time to put the real number in.
 */
@Composable
private fun PickedBar(item: Item, market: Market?, typing: Boolean, onTyping: (Boolean) -> Unit, onQty: (Int) -> Unit, onPrice: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val n = cartCount(item)
    LaunchedEffect(item.id, item.cartAt, n, typing) { if (!typing) { delay(30_000); onClose() } }
    Row(
        Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp).fillMaxWidth().shadow(10.dp, RoundedCornerShape(14.dp)).background(p.surface, RoundedCornerShape(14.dp))
            .border(1.5.dp, p.ok, RoundedCornerShape(14.dp)).heightIn(min = 64.dp).padding(start = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(item.name, color = p.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val price = displayPrice(item, market?.id)
            // No price here: it can be typed, but nothing interrupts the shopping to ask for it.
            if (price == null && market != null) Text(
                "Sem preço · escrever", color = p.act, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clickable(role = Role.Button, onClick = onPrice).padding(vertical = 8.dp),
            )
            else Text(
                "no carrinho" + (price?.let { " · " + eur(it.price * n) } ?: ""),
                color = p.ok, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        key(item.id) { Stepper(n, onQty, item.name, onTyping = onTyping) }
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Fechar quantidade" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, null, tint = p.muted, modifier = Modifier.size(20.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListPane(
    vm: AppViewModel, snap: Snapshot, market: Market?, modifier: Modifier, tick: (Item) -> Unit,
    onOpen: (String) -> Unit, onScan: () -> Unit, onNew: (String, Boolean) -> Unit, onStore: () -> Unit, onPrice: (String) -> Unit,
) {
    val p = LocalPalette.current
    val markets = snap.meta.markets
    val groups = remember(snap.items, market) { groupItems(snap.items, market?.id) }
    // Where the rows sit: a ticked row stays where it is for a moment before it moves to the cart.
    val placed = settledItems(snap.items, shown = { it.onList }, place = { it.inCart })
    val rows = remember(placed, snap.items, market) {
        if (placed === snap.items) groups else {
            val fresh = snap.items.associateBy { it.id }
            fun now(list: List<Item>) = list.mapNotNull { fresh[it.id] }
            groupItems(placed, market?.id).let { g -> g.copy(sections = g.sections.map { (c, l) -> c to now(l) }, elsewhere = now(g.elsewhere), cart = now(g.cart)) }
        }
    }
    val total = remember(groups, market) { listTotal(groups.sections, market?.id) }
    val compare = remember(snap.items, markets) { compareShops(snap.items.filter { it.onList && !it.inCart }, markets.map { it.id }) }
    val cartTotal = remember(groups, market) { cartTotal(groups.cart, market?.id) }
    val signColor by animateColorAsState(market?.let { Color(it.color) } ?: p.ink, label = "sign")
    val pickedId by vm.justPicked.collectAsState()
    val picked = snap.items.firstOrNull { it.id == pickedId && it.onList && it.inCart }
    var typing by remember { mutableStateOf(false) }
    val grid = androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState()
    val cartInView by remember { androidx.compose.runtime.derivedStateOf { grid.layoutInfo.visibleItemsInfo.any { it.key == "cart" } } }
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxHeight()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val full = StaggeredGridItemSpan.FullLine
            LazyVerticalStaggeredGrid(
                state = grid,
                columns = StaggeredGridCells.Fixed(if (wide) 2 else 1),
                contentPadding = PaddingValues(start = if (wide) 8.dp else 0.dp, end = if (wide) 8.dp else 0.dp, bottom = if (picked != null || groups.cart.isNotEmpty()) 200.dp else 120.dp),
                modifier = Modifier.fillMaxSize().widthIn(max = 1100.dp).align(Alignment.TopCenter),
            ) {
                item(span = full, key = "header") {
                    Header(markets, market, onPick = vm::setView)
                }
                item(span = full, key = "update") { UpdateBanner(vm) }
                item(span = full, key = "sign") {
                    Sign(market?.name ?: "Todos os mercados", signColor, groups.mainCount, total.sum, total.priced, wide, compare, markets, onStore)
                }
                for ((cat, list) in rows.sections) {
                    item(key = "cat-$cat") {
                        Group(cat, list, markets, market?.id, wide, dim = false, onToggle = tick, onOpen = { onOpen(it.id) })
                    }
                }
                if (rows.elsewhere.isNotEmpty()) item(span = full, key = "elsewhere") {
                    Group("Também há aqui, mas preferes outro mercado", rows.elsewhere, markets, market?.id, wide, dim = true, onToggle = tick, onOpen = { onOpen(it.id) })
                }
                if (market != null && groups.hidden > 0) item(span = full, key = "hidden") {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (groups.hidden == 1) "1 item só se compra noutros mercados." else "${groups.hidden} itens só se compram noutros mercados.",
                            color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false),
                        )
                        TextButton(onClick = { vm.setView(null) }) { Text("Ver todos") }
                    }
                }
                if (rows.mainCount == 0 && rows.elsewhere.isEmpty() && rows.cart.isEmpty() && groups.cart.isEmpty()) item(span = full, key = "empty") {
                    Column(
                        Modifier.padding(16.dp).fillMaxWidth()
                            .border(2.dp, p.line, RoundedCornerShape(14.dp)).padding(20.dp),
                    ) {
                        Text("LISTA VAZIA", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
                        Text(
                            "Escreve em baixo o que falta em casa. Os itens que já compraste antes voltam com as marcas e mercados que escolheste.",
                            color = p.muted,
                        )
                    }
                }
                if (groups.cart.isNotEmpty() || rows.cart.isNotEmpty()) item(span = full, key = "cart") {
                    Column(Modifier.padding(top = 14.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = if (wide) 8.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                SectionLabel("No carrinho · ${groups.cart.size}")
                                if (cartTotal.priced > 0) Text(
                                    buildAnnotatedString {
                                        withStyle(SpanStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)) { append(eur(cartTotal.sum)) }
                                        if (cartTotal.missing > 0) append("  + ${cartTotal.missing} sem preço")
                                    },
                                    color = p.muted, fontSize = 13.sp,
                                )
                            }
                            PrimaryButton("Terminar compras", small = true) { vm.finishShopping() }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (rows.cart.isNotEmpty()) Card(wide) {
                            rows.cart.forEachIndexed { i, it ->
                                key(it.id) {
                                    if (i > 0) HorizontalDivider(color = p.line)
                                    ItemRow(it, markets, market?.id, done = it.inCart, onToggle = { tick(it) }, onOpen = { onOpen(it.id) }, onQty = { n -> vm.setCartQty(it, n) })
                                }
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
            val ime = WindowInsets.isImeVisible
            // Typing the quantity opens the keyboard too: the bar must not go away with its own question.
            if (picked != null && (!ime || typing)) PickedBar(picked, market, typing, { typing = it }, onQty = { n -> vm.setCartQty(picked, n) }, onPrice = { onPrice(picked.id) }, onClose = { vm.closePicked() })
            else if (!ime && groups.cart.isNotEmpty() && !cartInView) CartPeek(groups.cart.sumOf { cartCount(it) }, cartTotal.sum) {
                scope.launch { grid.animateScrollToItem((grid.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
            }
            AddBar(snap.items, markets, onScan = onScan, onOpen = onOpen) { text, existing ->
                // Known items come straight back with their brands; a new name opens the new-item sheet.
                val known = existing ?: snap.items.firstOrNull { it.nameKey == nameKey(text) }
                if (known != null) vm.add(text, known) else if (text.isNotBlank()) onNew(text, false)
            }
        }
    }
}

/**
 * The slim bar under every screen: Lista / Lado a lado (inner screen only) / Casa, and Definições.
 * Casa carries the count of things running low; the gear carries a dot when a new version is out.
 */
@Composable
private fun BottomBar(tab: Int, wide: Boolean, low: Int, update: Boolean, onTab: (Int) -> Unit, onSettings: () -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().background(p.surface), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalDivider(color = p.line)
        Row(
            Modifier.navigationBarsPadding().widthIn(max = 560.dp).fillMaxWidth().height(48.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun tab(id: Int, label: String, icon: ImageVector, badge: Int = 0) {
                val on = tab == id
                val fill by animateColorAsState(if (on) p.ink else Color.Transparent, label = "tab")
                val ink = if (on) p.surface else p.muted
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(on, role = Role.Tab) { onTab(id) }
                        .semantics { contentDescription = label + if (badge > 0) ", $badge a acabar" else "" },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 3.dp).height(36.dp).background(fill, CircleShape),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(icon, null, tint = ink, modifier = Modifier.size(19.dp))
                        Text(
                            label.uppercase(), color = ink, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp,
                            letterSpacing = 0.8.sp, maxLines = 1, modifier = Modifier.padding(start = 7.dp),
                        )
                        if (badge > 0) Text(
                            "$badge", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp,
                            modifier = Modifier.padding(start = 7.dp).background(p.warn, CircleShape).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            tab(AppViewModel.TAB_LIST, "Lista", Icons.Rounded.ShoppingCart)
            if (wide) tab(AppViewModel.TAB_BOTH, "Lado a lado", Icons.Rounded.VerticalSplit)
            tab(AppViewModel.TAB_CASA, "Casa", Icons.Rounded.Home, badge = if (tab == AppViewModel.TAB_LIST) low else 0)
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onSettings)
                    .semantics { contentDescription = "Definições" + if (update) ", há uma versão nova" else "" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Settings, null, tint = p.muted, modifier = Modifier.size(22.dp))
                if (update) Box(Modifier.align(Alignment.TopEnd).padding(11.dp).size(9.dp).background(p.act, CircleShape).border(1.5.dp, p.surface, CircleShape))
            }
        }
    }
}

@Composable
private fun Header(markets: List<Market>, market: Market?, onPick: (String?) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.statusBarsPadding().padding(top = 6.dp, bottom = 6.dp)) {
        Text("Onde estás?", color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Chip("Todos", null, market == null) { onPick(null) }
            for (m in markets) Chip(m.name, Color(m.color), market?.id == m.id) { onPick(m.id) }
        }
    }
}

@Composable
private fun Chip(label: String, dot: Color?, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.height(40.dp).clip(CircleShape)
            .background(if (on) p.ink else p.surface)
            .border(1.dp, if (on) p.ink else p.line, CircleShape)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
    ) {
        if (dot != null) Box(Modifier.size(9.dp).background(dot, RoundedCornerShape(3.dp)))
        Text(label, color = if (on) p.bg else p.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Sign(name: String, color: Color, count: Int, sum: Double, priced: Int, wide: Boolean, compare: ShopCompare? = null, markets: List<Market> = emptyList(), onStore: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Column(
        Modifier.padding(horizontal = if (wide) 8.dp else 16.dp, vertical = 6.dp).fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)).background(p.surface)
            .border(width = 0.dp, color = Color.Transparent)
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(color))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)) {
            Text(
                name.uppercase(), color = p.ink, fontFamily = Display, fontWeight = FontWeight.ExtraBold,
                fontSize = if (wide) 64.sp else 48.sp, lineHeight = if (wide) 58.sp else 44.sp,
            )
            Text(
                buildAnnotatedString {
                    append(if (count == 0) "Nada por comprar aqui" else "$count por comprar")
                    if (priced > 0) {
                        append(" · cerca de ")
                        withStyle(SpanStyle(color = p.ink, fontWeight = FontWeight.Bold)) { append(eur(sum)) }
                        if (priced < count) append(" ($priced com preço)")
                    }
                },
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp),
            )
            // The same items priced at each shop, cheapest first.
            if (compare != null) Text(
                buildAnnotatedString {
                    append("Mais barato hoje: ")
                    compare.shops.forEachIndexed { i, (id, cost) ->
                        if (i > 0) append(" · ")
                        val label = (markets.firstOrNull { it.id == id }?.name ?: id) + " " + eur(cost)
                        if (i == 0) withStyle(SpanStyle(color = p.ink, fontWeight = FontWeight.Bold)) { append(label) } else append(label)
                    }
                    append(if (compare.items < compare.of) " (os ${compare.items} itens com preço em todos)" else "")
                },
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
            if (onStore != null) StoreButton(onStore)
        }
    }
}

/** On the store sign: into "Modo loja", where every product read goes into the cart. */
@Composable
private fun StoreButton(onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(p.ink)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = p.tag, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text("MODO LOJA", color = p.bg, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, letterSpacing = 0.8.sp, lineHeight = 22.sp)
            Text("Lê cada produto que pões no carrinho", color = p.bg.copy(alpha = 0.75f), fontSize = 13.sp)
        }
    }
}

/** "Modo loja" from "Todos": which store you're in decides the prices and what's missing. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun WhichStoreSheet(markets: List<Market>, onClose: () -> Unit, onPick: (Market) -> Unit) {
    val p = LocalPalette.current
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 20.dp)) {
            Text("EM QUE LOJA ESTÁS?", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text("Os preços e o que falta passam a ser os desta loja.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
            for (m in markets) Row(
                Modifier.padding(bottom = 8.dp).fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Color(m.color).copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { onPick(m) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(14.dp).background(Color(m.color), RoundedCornerShape(4.dp)))
                Text(m.name, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Card(wide: Boolean, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.padding(horizontal = if (wide) 8.dp else 0.dp).fillMaxWidth()
            .then(if (wide) Modifier.clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)) else Modifier)
            .background(p.surface),
    ) {
        if (!wide) HorizontalDivider(color = p.line)
        content()
        if (!wide) HorizontalDivider(color = p.line)
    }
}

@Composable
private fun Group(
    title: String, list: List<Item>, markets: List<Market>, view: String?, wide: Boolean, dim: Boolean,
    onToggle: (Item) -> Unit, onOpen: (Item) -> Unit,
) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 14.dp).alpha(if (dim) 0.62f else 1f)) {
        SectionLabel(title, Modifier.padding(horizontal = if (wide) 8.dp else 16.dp).padding(bottom = 6.dp))
        Card(wide) {
            list.forEachIndexed { i, it ->
                // Keyed by item, so a row's own state never slides onto its neighbour when rows come and go.
                key(it.id) {
                    if (i > 0) HorizontalDivider(color = p.line)
                    // A row just ticked is about to move to the cart: its quantity is set on the bar below, which stays.
                    ItemRow(it, markets, view, done = it.inCart, onToggle = { onToggle(it) }, onOpen = { onOpen(it) })
                }
            }
        }
    }
}

@Composable
fun ItemRow(item: Item, markets: List<Market>, view: String?, done: Boolean, onToggle: () -> Unit, onOpen: () -> Unit, onQty: ((Int) -> Unit)? = null) {
    val p = LocalPalette.current
    val price = displayPrice(item, view)
    // "Todos": the store shown won on €/kg though another store's pack is cheaper on the shelf.
    val perUnitWins = view == null && price != null && pt.felipe.compras.logic.bestChoice(item)?.let { (m, c) -> c.perUnitWins && m == price.market } == true
    val entry = item.products[view ?: price?.market ?: item.preferred]
    val product = price?.product
    val sub = when {
        product != null -> listOfNotNull(
            product.brand.takeIf { it.isNotBlank() && !product.name.contains(it) },
            product.name.takeIf { it != item.name }, product.size.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        entry?.mode == Mode.CHEAPEST -> "O mais barato: ${entry.term}"
        else -> ""
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(56.dp)
                .clickable(role = Role.Checkbox, onClick = onToggle)
                .semantics { contentDescription = (if (done) "Tirar do carrinho: " else "Pôr no carrinho: ") + item.name },
        ) { CheckCircle(done) }
        Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 10.dp, horizontal = 4.dp)) {
            Text(
                buildAnnotatedString {
                    append(item.name)
                    // Planned packs (tracked items) or the typed quantity; in the cart the stepper shows it.
                    val planned = if (item.stock != null && item.minStock > 0) "${plannedQty(item)}".takeIf { plannedQty(item) > 1 } else item.qty.ifBlank { null }
                    if (!done && planned != null) withStyle(SpanStyle(color = p.muted, fontWeight = FontWeight.Normal)) { append(" × $planned") }
                },
                fontSize = 17.sp, fontWeight = FontWeight.Medium, color = if (done) p.muted else p.ink,
                style = TextStyle(textDecoration = if (done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null),
            )
            val line = sub.ifBlank { item.note }
            if (line.isNotBlank()) Text(line, fontSize = 13.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank() && item.note.isNotBlank()) Text(item.note, fontSize = 13.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
            if (item.autoAdded && !done) Text(
                "stock baixo · ${item.stock ?: 0} de ${item.minStock}", color = p.warn, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 3.dp).border(1.dp, p.warn, CircleShape).padding(horizontal = 8.dp, vertical = 1.dp),
            )
            // Under the name, which keeps the width it needs on a narrow screen.
            if (done && onQty != null) Box(Modifier.padding(top = 6.dp)) { Stepper(cartCount(item), onQty, item.name) }
            if (view == null) MarketBadges(item, markets)
            if (perUnitWins) Text(
                "Mais barato ${pt.felipe.compras.logic.perUnitPhrase(price)} · embalagem diferente", color = p.ok, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (price != null) Box(Modifier.padding(vertical = 8.dp)) {
            PriceTag(price, if (view == null) markets.firstOrNull { it.id == price.market } else null, perUnitWins = perUnitWins)
        }
    }
}

@Composable
private fun AddBar(items: List<Item>, markets: List<Market>, onScan: () -> Unit, onOpen: (String) -> Unit, onAdd: (String, Item?) -> Unit) {
    val p = LocalPalette.current
    var text by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    val suggestions = remember(text, items) {
        val k = nameKey(text)
        if (k.isEmpty()) emptyList() else {
            val words = k.split(" ")
            // Items already on the list show too: typing a name is also how you find one in a long list.
            items.filter { words.all { w -> it.nameKey.contains(w) } }
                .sortedWith(compareByDescending<Item> { it.nameKey.startsWith(k) }.thenByDescending { it.lastBought })
                .take(6)
        }
    }
    fun submit() { if (text.isNotBlank()) { onAdd(text, null); text = "" } }

    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to p.bg))
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
            if (focused && suggestions.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 8.dp).shadow(10.dp, RoundedCornerShape(14.dp))
                        .background(p.surface, RoundedCornerShape(14.dp)).padding(6.dp),
                ) {
                    for (s in suggestions) {
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .clickable { if (s.onList) onOpen(s.id) else onAdd(s.name, s); text = "" }.padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Text(s.name, fontWeight = FontWeight.Medium, color = p.ink)
                            if (s.onList) Text(if (s.inCart) "no carrinho: ${cartCount(s)} · toca para abrir" else "já está na lista · toca para abrir", fontSize = 13.sp, color = p.ok)
                            else Text(remembered(s, markets).ifBlank { s.category }, fontSize = 13.sp, color = p.muted)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(52.dp).shadow(6.dp, CircleShape).background(p.surface, CircleShape).border(1.dp, p.line, CircleShape)
                        .clickable(role = Role.Button, onClick = onScan).semantics { contentDescription = "Ler código de barras" },
                ) { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = p.ink) }
                BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = TextStyle(fontFamily = Body, fontSize = 17.sp, color = p.ink),
                    cursorBrush = SolidColor(p.act),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.weight(1f).height(52.dp).shadow(6.dp, CircleShape)
                        .background(p.surface, CircleShape).border(1.dp, if (focused) p.act else p.line, CircleShape)
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "Adicionar item" },
                    decorationBox = { inner ->
                        Row(Modifier.padding(start = 18.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (text.isEmpty()) Text("Adicionar ou procurar…", color = p.muted, fontSize = 17.sp, maxLines = 1)
                                inner()
                            }
                            if (text.isNotEmpty()) Box(
                                Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button) { text = "" }.semantics { contentDescription = "Limpar" },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.Close, contentDescription = null, tint = p.muted, modifier = Modifier.size(20.dp)) }
                        }
                    },
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(52.dp).shadow(if (text.isBlank()) 0.dp else 6.dp, CircleShape)
                        .background(if (text.isBlank()) p.act.copy(alpha = 0.45f).compositeOver(p.bg) else p.act, CircleShape)
                        .clickable(enabled = text.isNotBlank(), role = Role.Button) { submit() }
                        .semantics { contentDescription = "Adicionar" },
                ) { Icon(Icons.Rounded.Add, contentDescription = null, tint = p.actInk) }
            }
        }
    }
}

private fun remembered(it: Item, markets: List<Market>): String = it.products.entries.mapNotNull { (m, e) ->
    val tag = markets.firstOrNull { x -> x.id == m }?.let { " (${it.short})" } ?: ""
    when {
        e.mode == Mode.CHEAPEST -> "o mais barato$tag"
        e.picks.isNotEmpty() -> (e.picks[0].brand.ifBlank { e.picks[0].name }) + tag
        else -> null
    }
}.take(2).joinToString(", ")

@Composable
fun ToastHost(vm: AppViewModel, modifier: Modifier, lift: androidx.compose.ui.unit.Dp = 0.dp) {
    val p = LocalPalette.current
    val toast by vm.toast.collectAsState()
    val t = toast ?: return
    // A message with a button stays longer: time to read it and still reach the button.
    LaunchedEffect(t.id) { delay(if (t.undo != null) 8000 else 4500); vm.dismissToast() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.imePadding().padding(bottom = 84.dp + lift, start = 16.dp, end = 16.dp)
            .widthIn(max = 560.dp).clip(RoundedCornerShape(12.dp)).background(p.ink).padding(start = 16.dp, end = 6.dp)
            .heightIn(min = 48.dp),
    ) {
        Text(t.message, color = p.bg, fontSize = 15.sp, modifier = Modifier.weight(1f, fill = false).padding(vertical = 12.dp))
        if (t.undo != null) TextButton(onClick = { t.undo.invoke(); vm.dismissToast() }) { Text(t.action, color = p.tag) }
        else Spacer(Modifier.size(10.dp))
    }
}

@Composable
fun PrimaryButton(label: String, small: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    // These buttons commit something (finish shopping, apply a receipt, create an item): a second tap that
    // lands before the screen has changed must not commit it twice.
    val lastTap = remember { longArrayOf(0L) }
    val once = {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastTap[0] > 600) { lastTap[0] = now; onClick() }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.height(if (small) 40.dp else 48.dp).clip(RoundedCornerShape(if (small) 10.dp else 12.dp))
            .background(p.act.copy(alpha = if (enabled) 1f else 0.45f))
            .clickable(enabled = enabled, role = Role.Button, onClick = once)
            .padding(horizontal = if (small) 12.dp else 18.dp),
    ) { Text(label, color = p.actInk, fontWeight = FontWeight.Bold, fontSize = if (small) 14.sp else 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** − n + for packs. Big enough to hit with a thumb while pushing a trolley; tap the number to type it (12 yogurts). */
@Composable
fun Stepper(n: Int, onChange: (Int) -> Unit, label: String, min: Int = 0, max: Int = 99, onTyping: ((Boolean) -> Unit)? = null) {
    val p = LocalPalette.current
    var typing by remember { mutableStateOf(false) }
    // [onTyping] says when the number is being typed, so what is around it (camera, timers) can wait.
    if (typing && onTyping != null) androidx.compose.runtime.DisposableEffect(Unit) { onTyping(true); onDispose { onTyping(false) } }
    if (typing) NumberDialog("Quantos?", label, n, min..max, onDismiss = { typing = false }) { typing = false; onChange(it) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(48.dp).clip(RoundedCornerShape(10.dp)).background(p.surface).border(1.5.dp, p.act, RoundedCornerShape(10.dp)),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp, 48.dp).clickable(enabled = n > min, role = Role.Button) { onChange(n - 1) }
                .semantics { contentDescription = "Menos $label" },
        ) { Text("−", color = if (n > min) p.act else p.line, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        Text(
            "$n", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = p.ink,
            modifier = Modifier.clickable(role = Role.Button) { typing = true }.width(34.dp).padding(vertical = 10.dp)
                .semantics { contentDescription = "$n, tocar para escrever a quantidade" }, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(44.dp, 48.dp).clickable(enabled = n < max, role = Role.Button) { onChange(n + 1) }
                .semantics { contentDescription = "Mais $label" },
        ) { Text("+", color = p.act, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
    }
}

/** "Nova versão" card: one tap downloads the new build and opens Android's installer. */
@Composable
fun UpdateBanner(vm: AppViewModel) {
    val p = LocalPalette.current
    val rel by vm.update.collectAsState()
    val r = rel ?: return
    val installing by vm.installing.collectAsState()
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.act)
            .clickable(role = Role.Button) { vm.openUpdate() }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Nova versão: ${r.name}", color = p.actInk, fontWeight = FontWeight.Bold)
            Text(
                if (installing != null) "A descarregar… depois o Android pede para instalar." else "Toca para atualizar. A lista e os dados ficam.",
                color = p.actInk.copy(alpha = 0.85f), fontSize = 13.sp,
            )
        }
        Text(installing?.let { "$it%" } ?: "ATUALIZAR", color = p.actInk, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
    }
}

/** After the app closed by itself: offers to share what went wrong. */
@Composable
fun CrashAlert(vm: AppViewModel) {
    val crash by vm.lastCrash.collectAsState()
    if (crash == null) return
    AlertDialog(
        onDismissRequest = { vm.dismissCrash() },
        title = { Text("A Compras fechou com um erro") },
        text = { Text("Da última vez a app fechou sozinha. Partilha o erro para ser corrigido: vai só o texto técnico do erro, sem a tua lista.") },
        confirmButton = { TextButton(onClick = { vm.shareCrash() }) { Text("Partilhar erro") } },
        dismissButton = { TextButton(onClick = { vm.dismissCrash() }) { Text("Ignorar") } },
    )
}

/** The alert when a newer version is out. "Depois" keeps quiet until the next version; the card stays. */
@Composable
fun UpdateAlert(vm: AppViewModel) {
    val show by vm.updateAlert.collectAsState()
    val rel by vm.update.collectAsState()
    val r = rel?.takeIf { show } ?: return
    AlertDialog(
        onDismissRequest = { vm.dismissUpdateAlert() },
        title = { Text("Há uma versão nova") },
        text = { Text("Compras ${r.name} está pronta a instalar. A lista e os dados ficam como estão.") },
        confirmButton = { TextButton(onClick = { vm.openUpdate() }) { Text("Atualizar") } },
        dismissButton = { TextButton(onClick = { vm.dismissUpdateAlert() }) { Text("Depois") } },
    )
}
