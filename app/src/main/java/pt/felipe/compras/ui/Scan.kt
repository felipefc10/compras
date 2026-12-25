package pt.felipe.compras.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.eur

fun parsePrice(s: String): Double? = s.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 10_000 }

@Composable
fun PriceField(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, focus: FocusRequester? = null) {
    OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(8)) }, singleLine = true,
        label = { Text("Preço €") }, placeholder = { Text("0,00") }, colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
    )
}

@Composable
fun ProductCard(p: Product) {
    val pal = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.bg).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (p.image.isNotBlank()) AsyncImage(p.image, null, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White))
        Column(Modifier.weight(1f)) {
            Text(p.name, fontWeight = FontWeight.Medium, color = pal.ink)
            Text(listOf(p.size, p.ean).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 13.sp, color = pal.muted)
        }
        if (p.price != null) Text(eur(p.price), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = pal.ink)
    }
}

/** Asked when an item without a price at this market goes into the cart. Optionally reads the barcode to save the exact product. */
@Composable
fun PricePrompt(vm: AppViewModel, item: Item, market: Market, onClose: () -> Unit) {
    val pal = LocalPalette.current
    val scope = rememberCoroutineScope()
    var price by remember { mutableStateOf("") }
    var product by remember { mutableStateOf<Product?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    if (!scanning) Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().background(pal.surface, RoundedCornerShape(20.dp)).padding(20.dp).imePadding()) {
            Text("QUANTO CUSTA?", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = pal.ink)
            Text("${item.name} no ${market.name}. Fica guardado para a próxima vez.", color = pal.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            // The price is asked right after ticking: the quantity is here too, so one question doesn't hide the other.
            if (item.onList && item.inCart) LineStepper("Quantos?", "no carrinho", pt.felipe.compras.logic.cartCount(item), { vm.setCartQty(item, it) }, low = 1)
            product?.let { ProductCard(it); Spacer(Modifier.height(10.dp)) }
            if (looking) Text("A procurar o produto…", color = pal.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PriceField(price, { price = it }, Modifier.weight(1f), focus)
                ScanButton("Código") { scanning = true }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Agora não", Modifier.weight(1f)) { onClose() }
                PrimaryButton("Guardar", enabled = parsePrice(price) != null, modifier = Modifier.weight(1f)) {
                    vm.savePriceAt(item.id, market.id, parsePrice(price)!!, product)
                    vm.say("Preço guardado para ${market.name}")
                    // A scanned code is remembered, and the product is looked up at the other stores too.
                    product?.ean?.takeIf { it.isNotBlank() }?.let { ean ->
                        vm.linkEan(item, ean)
                        vm.assignMarkets(item.id, ean, product.takeIf { it?.id != ean }, except = market.id)
                    }
                    onClose()
                }
            }
        }
    }
    if (scanning) BarcodeScanner(onClose = { scanning = false }, onResult = { ean ->
        scanning = false
        looking = true
        scope.launch {
            val found = runCatching { vm.stores.byBarcode(market.id, ean) }.getOrNull()
            product = found ?: Product(id = ean, name = item.name, ean = ean)
            found?.price?.let { if (price.isBlank()) price = String.format(java.util.Locale.forLanguageTag("pt-PT"), "%.2f", it) }
            looking = false
        }
    })
}

@Composable
fun ScanButton(label: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.height(48.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, pal.line, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    ) {
        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = pal.ink, modifier = Modifier.size(20.dp))
        Text(label, color = pal.ink, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** Full-width way into the camera, for when the product is in your hand and typing its name is the slow way. */
@Composable
fun ScanWide(label: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).border(1.5.dp, pal.act, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    ) {
        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = pal.act, modifier = Modifier.size(22.dp))
        Text(label, color = pal.act, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}

/** A barcode the list doesn't know yet: say which item it is (remembered from then on), or add it as a new item. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanLinkSheet(vm: AppViewModel, ean: String, found: Product?, items: List<Item>, market: Market?, onClose: () -> Unit, onNeedsPrice: (String) -> Unit = {}, packs: Int? = null, onLinked: (String) -> Unit = {}) {
    val pal = LocalPalette.current
    var price by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(false) } // one answer per code, however fast the taps
    // No name from the stores: the product takes the item's name.
    fun named(name: String) = found ?: Product(id = ean, name = name, ean = ean)
    val needsPrice = market != null && found?.price == null
    val typedPrice = parsePrice(price)

    // Another brand of something you already have comes first, then what's on the list by shared words; or search them all.
    val same = remember(items, found) { found?.let { pt.felipe.compras.logic.likelySameItem(items, it.name, it.brand) } }
    val words = pt.felipe.compras.logic.coreWords(found?.name ?: "", found?.brand ?: "").toSet()
    val candidates = remember(items, query, words, same) {
        val pool = if (query.isNotBlank()) pt.felipe.compras.logic.findItems(items, query) else items.filter { it.onList && !it.inCart && it.id != same?.id }
        pool.sortedWith(compareByDescending<Item> { pt.felipe.compras.logic.coreWords(it.name).count { w -> w in words } }.thenByDescending { it.onList }).take(8)
    }
    // What a new item would be called: what you typed, else the product's generic name ("Queijo emmental").
    val newName = query.trim().ifEmpty { found?.let { pt.felipe.compras.logic.genericName(it.name, it.brand) } ?: "" }

    fun link(it: Item) {
        if (sent) return
        sent = true
        vm.linkScan(it.id, named(it.name), typedPrice, packs)
        onLinked(it.id)
        onClose()
        // In the store and still no price: ask, as ticking it by hand does.
        if (market != null && typedPrice == null && found?.price == null && pt.felipe.compras.logic.priceAt(it, market.id) == null) onNeedsPrice(it.id)
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = pal.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("QUE ITEM É?", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = pal.ink)
            Text("Fica ligado a este código: da próxima vez basta ler.", color = pal.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
            if (found != null) ProductCard(found)
            else Text("Código $ean: as lojas não o conhecem.", color = pal.muted, fontSize = 14.sp)
            if (needsPrice) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                PriceField(price, { price = it }, Modifier.width(150.dp))
                Text("  no ${market!!.name}", color = pal.muted)
            }
            if (same != null && query.isBlank()) Column(
                Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(pal.ok.copy(alpha = 0.12f))
                    .border(1.5.dp, pal.ok, RoundedCornerShape(14.dp)).clickable(role = Role.Button) { link(same) }.padding(14.dp),
            ) {
                Text("É ${same.name}?", color = pal.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Toca para ligar e pôr no carrinho.", color = pal.muted, fontSize = 14.sp)
            }
            OutlinedTextField(
                query, { query = it }, singleLine = true, label = { Text("Procurar, ou escrever um nome novo") }, colors = fieldColors(),
                keyboardOptions = KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            )
            for (it in candidates) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { link(it) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it.name, color = pal.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (it.onList) Text(if (it.inCart) "no carrinho" else "na lista", color = pal.muted, fontSize = 13.sp)
                }
                HorizontalDivider(color = pal.line)
            }
            if (newName.isNotEmpty() && items.none { it.nameKey == nameKey(newName) }) PrimaryButton(
                "Item novo: $newName", modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            ) {
                if (sent) return@PrimaryButton
                sent = true
                val id = vm.addScanned(newName, named(newName), typedPrice, packs)
                onLinked(id)
                onClose()
                if (needsPrice && typedPrice == null) onNeedsPrice(id)
            }
            TextButton(onClick = onClose, modifier = Modifier.padding(top = 8.dp)) { Text("Cancelar") }
        }
    }
}
