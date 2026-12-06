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

/** A barcode the list doesn't know yet: say which item it is (remembered from then on), or add it as a new item. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanLinkSheet(vm: AppViewModel, ean: String, found: Product?, items: List<Item>, market: Market?, onClose: () -> Unit, onNeedsPrice: (String) -> Unit = {}, packs: Int? = null) {
    val pal = LocalPalette.current
    var name by remember { mutableStateOf(found?.name ?: "") }
    var price by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val product = (found ?: Product(id = ean, name = name, ean = ean)).let { if (found == null) it.copy(name = name.ifBlank { "Produto $ean" }) else it }
    val needsPrice = market != null && found?.price == null
    val typedPrice = parsePrice(price)

    // Items on the list first, ranked by words shared with the product name; or search the whole catalogue.
    val words = nameKey(found?.name ?: name).split(" ").filter { it.length > 2 }.toSet()
    val candidates = remember(items, query, words) {
        val k = nameKey(query)
        val pool = if (k.isNotEmpty()) items.filter { k.split(" ").all { w -> it.nameKey.contains(w) } }
        else items.filter { it.onList && !it.inCart }
        pool.sortedByDescending { it.nameKey.split(" ").count { w -> w in words } }.take(8)
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = pal.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("PRODUTO LIDO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = pal.ink)
            Spacer(Modifier.height(8.dp))
            if (found != null) ProductCard(found)
            else {
                Text("Código $ean — não se encontrou o nome. Escreve o que é:", color = pal.muted, fontSize = 14.sp)
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Nome") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
            }
            if (needsPrice) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                PriceField(price, { price = it }, Modifier.width(150.dp))
                Text("  no ${market!!.name}", color = pal.muted)
            }

            SectionLabel("É qual item?", Modifier.padding(top = 18.dp, bottom = 4.dp))
            Text("Fica ligado a este código: da próxima vez basta ler.", color = pal.muted, fontSize = 14.sp)
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Procurar no catálogo") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            for (it in candidates) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                        .clickable {
                            // No name from the stores: the product takes the item's name, not "Produto 123…".
                            vm.linkScan(it.id, if (found == null && name.isBlank()) product.copy(name = it.name) else product, typedPrice, packs)
                            onClose()
                            // In the store and still no price: ask, as ticking it by hand does.
                            if (market != null && typedPrice == null && found?.price == null && pt.felipe.compras.logic.priceAt(it, market.id) == null) onNeedsPrice(it.id)
                        }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it.name, color = pal.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (it.onList) Text("na lista", color = pal.muted, fontSize = 13.sp)
                }
                HorizontalDivider(color = pal.line)
            }
            if (candidates.isEmpty()) Text("Nenhum item parecido.", color = pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))

            SectionLabel("Ou é um item novo", Modifier.padding(top = 18.dp, bottom = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                var newName by remember(found) { mutableStateOf(found?.name ?: "") }
                OutlinedTextField(newName, { newName = it }, singleLine = true, label = { Text("Nome do item") }, colors = fieldColors(), modifier = Modifier.weight(1f))
                PrimaryButton("Adicionar", small = true, enabled = (newName.ifBlank { name }).isNotBlank()) {
                    val id = vm.addScanned(newName.ifBlank { name }, product, typedPrice, packs); onClose()
                    if (needsPrice && typedPrice == null) onNeedsPrice(id)
                }
            }
            TextButton(onClick = onClose, modifier = Modifier.padding(top = 8.dp)) { Text("Cancelar") }
        }
    }
}
