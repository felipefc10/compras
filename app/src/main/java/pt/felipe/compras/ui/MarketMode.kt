package pt.felipe.compras.ui

import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.findItems
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.Undo
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Product
import pt.felipe.compras.logic.PutAway
import pt.felipe.compras.logic.cartCount
import pt.felipe.compras.logic.cartTotal
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.findByEan
import pt.felipe.compras.logic.groupItems
import pt.felipe.compras.logic.plannedQty
import pt.felipe.compras.logic.priceAt

/** A code no item is linked to yet, read in the store: what the store says it is, and how many packs. */
private class Unlinked(val ean: String) {
    var product by mutableStateOf<Product?>(null)
    var looking by mutableStateOf(true)
    var packs by mutableStateOf(1)
}

private sealed interface Flash {
    val at: Long
    data class Added(val id: String, val name: String, val undo: () -> Unit, override val at: Long = System.nanoTime()) : Flash
    data class Unknown(val ean: String, override val at: Long = System.nanoTime()) : Flash
}

/** Top edge of a till receipt torn off the printer: the panel under the camera is the running receipt. */
private object TornEdge : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val tooth = with(density) { 10.dp.toPx() }
        val depth = with(density) { 5.dp.toPx() }
        val n = (size.width / tooth).toInt().coerceAtLeast(1)
        val w = size.width / n
        val p = Path().apply {
            moveTo(0f, depth)
            for (i in 0 until n) { lineTo(i * w + w / 2, 0f); lineTo((i + 1) * w, depth) }
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        return Outline.Generic(p)
    }
}

/**
 * "Modo loja": in the store, the camera stays open and every product read goes into the cart, one pack per read,
 * with a beep. Under it the running receipt: what's in the cart and its total, then what's still missing here
 * (tick those by hand: fruit, bread, things without a code). Codes nobody knows wait at the top of the receipt
 * to be named; "Terminar compras" closes the shop as the list does.
 */
@Composable
fun MarketMode(vm: AppViewModel, items: List<Item>, market: Market, onClose: () -> Unit, onFinish: () -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tally = remember { PutAway() } // one pack held in front of the camera is one read
    val unlinked = remember { mutableStateListOf<Unlinked>() }
    var flash by remember { mutableStateOf<Flash?>(null) }
    var linking by remember { mutableStateOf<Unlinked?>(null) }
    var pricing by remember { mutableStateOf<String?>(null) }
    var finding by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) } // a quantity being typed: nothing else may be read meanwhile
    var leaving by remember { mutableStateOf<(() -> Unit)?>(null) } // asked to go with codes still unnamed
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) {
        view.keepScreenOn = true // the phone stays awake between aisles
        onDispose { tone?.release(); view.keepScreenOn = false; vm.closePicked() }
    }
    // What was just picked up stays, with its quantity, until the next one. Only "Código novo" goes away by itself.
    LaunchedEffect(flash?.at) { if (flash is Flash.Unknown) { delay(6000); flash = null } }
    fun leave(go: () -> Unit) { if (unlinked.isEmpty()) go() else leaving = go }
    BackHandler { leave(onClose) }

    val groups = remember(items, market.id) { groupItems(items, market.id) }
    val cart = groups.cart
    val missing = remember(groups) { groups.sections.flatMap { it.second } + groups.elsewhere }
    val total = remember(cart, market.id) { cartTotal(cart, market.id) }
    // The camera rests while a sheet or the price question is open (they may use the camera themselves).
    val paused = linking != null || pricing != null || finding || typing || leaving != null

    fun onCode(ean: String) {
        if (paused || !tally.accept(ean, System.currentTimeMillis())) return
        val hit = findByEan(items, ean, market.id)?.first
        if (hit != null) {
            flash = Flash.Added(hit.id, hit.name, vm.pickedUp(hit))
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
            view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            return
        }
        tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
        flash = Flash.Unknown(ean)
        unlinked.firstOrNull { it.ean == ean }?.let { it.packs++; return }
        val u = Unlinked(ean).also { unlinked.add(0, it) }
        scope.launch { u.product = vm.lookupInStore(ean); u.looking = false }
    }

    /** By hand: from the list the planned packs go in the cart, anything else is one more pack. */
    fun take(item: Item) {
        if (item.onList && !item.inCart) {
            flash = Flash.Added(item.id, item.name, undo = { vm.patch(item.id, mapOf("inCart" to false, "cartQty" to item.cartQty, "cartAt" to item.cartAt)) })
            vm.toggleCart(item)
        } else flash = Flash.Added(item.id, item.name, vm.pickedUp(item))
    }

    Box(Modifier.fillMaxSize().zIndex(10f).background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val cameraHeight = maxHeight * 0.36f
            val camera: @Composable (Modifier) -> Unit = { m ->
                val picked = (flash as? Flash.Added)?.let { f -> cart.firstOrNull { it.id == f.id } }
                CameraArea(
                    market, paused, flash, picked, m, onCode = ::onCode, onClose = { leave(onClose) },
                    onUndo = { (flash as? Flash.Added)?.undo?.invoke(); flash = null },
                    onQty = { n -> picked?.let { vm.setCartQty(it, n) } }, onTyping = { typing = it },
                    onUnknown = { ean -> linking = unlinked.firstOrNull { it.ean == ean } },
                )
            }
            val receipt: @Composable (Modifier) -> Unit = { m ->
                Receipt(
                    m, market, cart, missing, unlinked, total.sum, total.missing, wide,
                    hidden = groups.hidden,
                    // Taken out on its row: the bar over the camera doesn't go on naming it.
                    onQty = { it, n -> vm.setCartQty(it, n); if (n < 1 && (flash as? Flash.Added)?.id == it.id) flash = null }, onTyping = { typing = it },
                    onTick = { take(it) },
                    onPrice = { pricing = it.id },
                    onLink = { linking = it },
                    onDrop = { unlinked.remove(it) },
                    onFind = { finding = true },
                    onFinish = { leave(onFinish) },
                )
            }
            // Inner screen of the Fold: camera beside the receipt. Cover screen and phones: camera above it.
            if (wide) Row(Modifier.fillMaxSize()) {
                camera(Modifier.weight(1f).fillMaxHeight())
                receipt(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.fillMaxSize()) {
                camera(Modifier.fillMaxWidth().height(cameraHeight))
                receipt(Modifier.fillMaxWidth().weight(1f))
            }
        }
        ToastHost(vm, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) // the list's own is behind this screen
    }

    // A code linked to an item (or added as a new one) no longer waits on the receipt.
    LaunchedEffect(items) { unlinked.removeAll { findByEan(items, it.ean, market.id) != null } }
    linking?.let { u ->
        ScanLinkSheet(vm, u.ean, u.product, items, market, packs = u.packs, looking = u.looking, onClose = { linking = null }, onLinked = { id ->
            // Undoing takes it out of the cart (and off the list, if it wasn't there); the code stays linked.
            val before = items.firstOrNull { it.id == id }
            flash = Flash.Added(id, before?.name.orEmpty(), undo = {
                vm.patch(id, mapOf("onList" to (before?.onList == true), "inCart" to (before?.inCart == true), "cartQty" to (before?.cartQty ?: 0)))
            })
            unlinked.remove(u)
        })
    }
    pricing?.let { id ->
        val item = items.firstOrNull { it.id == id }
        if (item != null) PricePrompt(vm, item, market, onClose = { pricing = null })
    }
    if (finding) FindSheet(items, missing, onClose = { finding = false }, onPick = { finding = false; take(it) }, onNew = { name ->
        finding = false
        val id = vm.addByHand(name)
        flash = Flash.Added(id, name, undo = { vm.patch(id, mapOf("onList" to false, "inCart" to false, "cartQty" to 0)) })
    })
    leaving?.let { go ->
        val n = unlinked.size
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text(if (n == 1) "Falta dizer o que é 1 código" else "Falta dizer o que são $n códigos") },
            text = { Text("Se saíres sem o dizer, estes produtos não entram no carrinho.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { leaving = null; linking = unlinked.lastOrNull() }) { Text("Dizer o que é") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { leaving = null; unlinked.clear(); go() }) { Text("Sair sem eles") } },
        )
    }
}

/** Something without a barcode, or that won't read: find it by name, or put a new one in the cart. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun FindSheet(items: List<Item>, missing: List<Item>, onClose: () -> Unit, onPick: (Item) -> Unit, onNew: (String) -> Unit) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { delay(300); runCatching { focus.requestFocus() } }
    val shown = remember(q, items, missing) {
        if (q.isBlank()) missing.take(20)
        else findItems(items, q).take(12)
    }
    val exact = items.any { it.nameKey == nameKey(q) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose, containerColor = p.surface,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f).navigationBarsPadding().imePadding().padding(horizontal = 16.dp)) {
            Text("PÔR NO CARRINHO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            androidx.compose.material3.OutlinedTextField(
                q, { q = it }, singleLine = true, label = { Text("Nome do produto") }, placeholder = { Text("Ex.: bananas") }, colors = fieldColors(),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focus),
            )
            LazyColumn(Modifier.weight(1f)) {
                for (it in shown) item(key = it.id) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button) { onPick(it) }.padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(it.name, color = p.ink, fontWeight = FontWeight.Medium, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(if (it.inCart && it.onList) "no carrinho: ${cartCount(it)}" else if (it.onList) "na lista" else "", color = p.muted, fontSize = 13.sp)
                    }
                    HorizontalDivider(color = p.line)
                }
            }
            if (q.isNotBlank() && !exact) PrimaryButton("Item novo: ${q.trim()}", modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) { onNew(q) }
        }
    }
}

@Composable
private fun CameraArea(
    market: Market, paused: Boolean, flash: Flash?, picked: Item?, modifier: Modifier,
    onCode: (String) -> Unit, onClose: () -> Unit, onUndo: () -> Unit, onQty: (Int) -> Unit, onTyping: (Boolean) -> Unit, onUnknown: (String) -> Unit,
) {
    val p = LocalPalette.current
    var typing by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    if (typing) TypeCodeDialog(onClose = { typing = false }) { typing = false; onCode(it) }
    Box(modifier.background(Color.Black)) {
        if (!paused && !typing) CameraAccess("ou usa o teclado em cima") {
            CameraPreview(continuous = true, torch = torch, onCode = onCode)
            Box(
                Modifier.align(Alignment.Center).fillMaxWidth(0.78f).height(110.dp)
                    .border(3.dp, p.tag, RoundedCornerShape(14.dp)),
            )
        }
        else Text("Câmara em pausa", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center))
        // Where you are, in the store's colour, and the way out.
        Row(Modifier.statusBarsPadding().padding(start = 12.dp, end = 4.dp, top = 6.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Row(
                Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(12.dp).background(Color(market.color), RoundedCornerShape(3.dp)))
                Text(
                    market.name.uppercase(), color = Color.White,
                    style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, letterSpacing = 0.8.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            } }
            Spacer(Modifier.width(8.dp))
            TorchButton(torch, Modifier.padding(end = 8.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape)) { torch = it }
            // A worn or curved label the camera won't read: type the number under the bars.
            IconButton(onClick = { typing = true }, modifier = Modifier.padding(end = 8.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape)) {
                Icon(Icons.Rounded.Keyboard, contentDescription = "Escrever o número do código", tint = Color.White)
            }
            IconButton(onClick = onClose, modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape)) {
                Icon(Icons.Rounded.Close, contentDescription = "Sair do modo loja", tint = Color.White)
            }
        }
        // What the last read did, over the bottom of the picture.
        AnimatedVisibility(
            flash != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp).padding(bottom = 10.dp),
        ) {
            val f = flash ?: return@AnimatedVisibility
            val ok = f is Flash.Added
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (ok) p.ok else p.warn)
                    .then(if (f is Flash.Unknown) Modifier.clickable(role = Role.Button) { onUnknown(f.ean) } else Modifier)
                    .heightIn(min = 60.dp).padding(start = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (f) {
                        is Flash.Added -> buildString {
                            append(picked?.name ?: f.name)
                            picked?.let { priceAt(it, market.id) }?.let { append(" · ").append(eur(it.price)) }
                        }
                        is Flash.Unknown -> "Código novo · toca para dizer o que é"
                    },
                    color = p.actInk, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, // dark on the light green of dark mode
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                )
                if (f is Flash.Added) {
                    // The quantity is set right here, on what was just picked up. Taking it out altogether is "Desfazer".
                    if (picked != null) androidx.compose.runtime.key(picked.id) { Stepper(cartCount(picked), onQty, picked.name, min = 1, onTyping = onTyping) }
                    IconButton(onClick = onUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Desfazer", tint = p.actInk) }
                } else Spacer(Modifier.width(14.dp))
            }
        }
    }
}

@Composable
private fun Receipt(
    modifier: Modifier, market: Market, cart: List<Item>, missing: List<Item>, unlinked: List<Unlinked>,
    total: Double, unpriced: Int, wide: Boolean, hidden: Int,
    onQty: (Item, Int) -> Unit, onTyping: (Boolean) -> Unit, onTick: (Item) -> Unit, onPrice: (Item) -> Unit, onLink: (Unlinked) -> Unit,
    onDrop: (Unlinked) -> Unit, onFind: () -> Unit, onFinish: () -> Unit,
) {
    val p = LocalPalette.current
    Box(modifier.background(Color.Black)) {
        Column(Modifier.fillMaxSize().background(p.surface, if (wide) androidx.compose.ui.graphics.RectangleShape else TornEdge)) {
            // Head of the receipt: the store, and the total so far on a shelf-label tag.
            Row(Modifier.fillMaxWidth().then(if (wide) Modifier.statusBarsPadding() else Modifier).padding(start = 16.dp, end = 12.dp, top = if (wide) 14.dp else 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "NO CARRINHO", color = p.muted,
                        style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 1.2.sp),
                    )
                    val packs = cart.sumOf { cartCount(it) }
                    Text(
                        if (cart.isEmpty()) "Lê o código de cada produto, ou toca no que falta em baixo."
                        else "${cart.size} ${if (cart.size == 1) "item" else "itens"} · $packs ${if (packs == 1) "embalagem" else "embalagens"}" + if (unpriced > 0) " · $unpriced sem preço" else "",
                        color = p.muted, fontSize = 13.sp,
                    )
                }
                Total(total)
            }
            // What was just read goes in at the top, where a list keeps its place and would leave it out of sight.
            val list = androidx.compose.foundation.lazy.rememberLazyListState()
            LaunchedEffect(cart.firstOrNull()?.id, unlinked.size) { if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(bottom = 12.dp)) {
                if (unlinked.isNotEmpty()) {
                    item(key = "unlinked-h") { Label("Por identificar · ${unlinked.size}", p.warn) }
                    for (u in unlinked) item(key = "u-${u.ean}") { UnlinkedRow(u, onDrop = { onDrop(u) }) { onLink(u) } }
                }
                for (it in cart) item(key = "c-${it.id}") {
                    CartRow(it, market, onTyping) { n -> onQty(it, n) }
                    if (priceAt(it, market.id) == null) Text(
                        "Sem preço aqui · toca para escrever", color = p.act, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 16.dp, bottom = 8.dp).heightIn(min = 32.dp).clickable(role = Role.Button) { onPrice(it) }.padding(vertical = 6.dp),
                    )
                    HorizontalDivider(color = p.line, modifier = Modifier.padding(horizontal = 16.dp))
                }
                if (missing.isNotEmpty()) {
                    item(key = "missing-h") { Label("Falta · ${missing.size}", p.muted, top = 18.dp) }
                    for (it in missing) item(key = "m-${it.id}") {
                        MissingRow(it, market) { onTick(it) }
                    }
                } else if (cart.isNotEmpty()) item(key = "done") {
                    Text("Tens tudo o que estava na lista para aqui.", color = p.ok, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp))
                }
                // Not silently left out: something may be tied to another store by mistake.
                if (hidden > 0) item(key = "hidden") {
                    Text(
                        if (hidden == 1) "Mais 1 item da lista só está marcado para outros mercados." else "Mais $hidden itens da lista só estão marcados para outros mercados.",
                        color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp),
                    )
                }
            }
            // Things without a code (fruit, bread) by name, and the way out of the shop.
            Row(
                Modifier.fillMaxWidth().background(p.surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).border(1.5.dp, p.act, RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button, onClick = onFind).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, tint = p.act, modifier = Modifier.size(20.dp))
                    Text("Sem código", color = p.act, fontWeight = FontWeight.Bold)
                }
                PrimaryButton("Terminar compras", enabled = cart.isNotEmpty(), modifier = Modifier.weight(1f), onClick = onFinish)
            }
        }
    }
}

@Composable
private fun Total(sum: Double) {
    val p = LocalPalette.current
    val (int, dec) = String.format(java.util.Locale.forLanguageTag("pt-PT"), "%.2f", sum).split(",").let { it[0] to it.getOrElse(1) { "00" } }
    Row(
        Modifier.background(p.tag, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 2.dp)
            .semantics { contentDescription = "Total no carrinho: ${eur(sum)}" },
        verticalAlignment = Alignment.Top,
    ) {
        Text(int, style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 42.sp, color = p.tagInk))
        Text(",$dec", style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = p.tagInk), modifier = Modifier.padding(top = 3.dp))
        Text("€", style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = p.tagInk), modifier = Modifier.padding(start = 2.dp, top = 5.dp))
    }
}

@Composable
private fun Label(text: String, color: Color, top: androidx.compose.ui.unit.Dp = 6.dp) {
    Text(
        text.uppercase(), color = color,
        style = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 1.2.sp),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = top, bottom = 4.dp),
    )
}

/** One line of the receipt: packs × name, how many are still missing, the line's price. */
@Composable
private fun CartRow(item: Item, market: Market, onTyping: (Boolean) -> Unit, onQty: (Int) -> Unit) {
    val p = LocalPalette.current
    val n = cartCount(item)
    val planned = plannedQty(item)
    val price = priceAt(item, market.id)
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(item.name, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    price?.let { append("${eur(it.price)} cada") }
                    // Planned more than is in the cart: say how many are still on the shelf.
                    if (n < planned) {
                        if (price != null) append(" · ")
                        withStyle(SpanStyle(color = p.warn, fontWeight = FontWeight.Bold)) { append("faltam ${planned - n}") }
                    }
                },
                color = p.muted, fontSize = 13.sp,
            )
        }
        Stepper(n, onQty, item.name, onTyping = onTyping)
        Text(
            price?.let { eur(it.price * n) } ?: "", textAlign = androidx.compose.ui.text.style.TextAlign.End,
            style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = p.ink),
            modifier = Modifier.width(70.dp),
        )
    }
}

@Composable
private fun MissingRow(item: Item, market: Market, onTick: () -> Unit) {
    val p = LocalPalette.current
    val price = priceAt(item, market.id)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Checkbox, onClick = onTick)
            .semantics { contentDescription = "Pôr no carrinho: ${item.name}" }.padding(start = 14.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CheckCircle(false)
        // Which one to take: brand, size and note, as in the list. The quantity never gives way to a long name.
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(item.name, color = p.ink, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val what = price?.product?.let { r -> listOf(r.name.takeIf { it != item.name }.orEmpty(), r.size).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty()
            if (what.isNotBlank()) Text(what, color = p.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.note.isNotBlank()) Text(item.note, color = p.warn, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        plannedQty(item).let { if (it > 1) Text("× $it", color = p.ink, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        if (price != null) Text(eur(price.price), color = p.muted, fontSize = 14.sp)
    }
}

@Composable
private fun UnlinkedRow(u: Unlinked, onDrop: () -> Unit, onLink: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .border(1.5.dp, p.warn, RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onLink).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.QrCodeScanner, null, tint = p.warn, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(
                (if (u.packs > 1) "${u.packs}× " else "") + (u.product?.name ?: if (u.looking) "A procurar ${u.ean}…" else "Código ${u.ean}"),
                color = p.ink, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text("Toca para dizer que item é", color = p.muted, fontSize = 13.sp)
        }
        u.product?.price?.let { Text(eur(it), style = TextStyle(fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = p.ink)) }
        // Read by mistake, or not worth naming.
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onDrop).semantics { contentDescription = "Tirar este código" },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, null, tint = p.muted, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun TypeCodeDialog(onClose: () -> Unit, onCode: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Número do código") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                code, { code = it.filter(Char::isDigit).take(14) }, singleLine = true, placeholder = { Text("5601234567890") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                colors = fieldColors(),
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onCode(code) }, enabled = code.length >= 8) { Text("Pôr no carrinho") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text("Cancelar") } },
    )
}
