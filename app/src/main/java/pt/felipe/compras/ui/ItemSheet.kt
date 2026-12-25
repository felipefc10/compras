package pt.felipe.compras.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Seed
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.priceAt

/** Saves [value] shortly after typing stops, and once more when it leaves the screen, so nothing typed is lost. */
@Composable
fun AutoSave(value: String, save: (String) -> Unit) {
    val latest by rememberUpdatedState(value)
    val saver by rememberUpdatedState(save)
    val saved = remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value == saved.value) return@LaunchedEffect
        delay(500)
        saved.value = value
        saver(value)
    }
    DisposableEffect(Unit) {
        onDispose { if (latest != saved.value) { saved.value = latest; saver(latest) } }
    }
}

@Composable
fun fieldColors() = LocalPalette.current.let { p ->
    OutlinedTextFieldDefaults.colors(
        focusedBorderColor = p.act, unfocusedBorderColor = p.line, focusedContainerColor = p.bg, unfocusedContainerColor = p.bg,
        focusedTextColor = p.ink, unfocusedTextColor = p.ink, focusedLabelColor = p.act, unfocusedLabelColor = p.muted, cursorColor = p.act,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemSheet(vm: AppViewModel, item: Item, markets: List<Market>, hidden: Boolean, onClose: () -> Unit, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val scroll = rememberScrollState() // kept while the camera is open in the sheet's place
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var scanning by remember(item.id) { mutableStateOf(false) }
    var codeNote by remember(item.id) { mutableStateOf<String?>(null) }
    var name by remember(item.id) { mutableStateOf(item.name) }
    var qty by remember(item.id) { mutableStateOf(item.qty) }
    val freeQty = remember(item.id) { item.qty.isNotBlank() && item.qty.trim().toIntOrNull()?.takeIf { it in 1..99 } == null }
    var note by remember(item.id) { mutableStateOf(item.note) }
    var removed by remember { mutableStateOf(false) }
    var merging by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(item)
    if (merging) MergeDialog(item, vm.snap.collectAsState().value?.items.orEmpty(), onDismiss = { merging = false }) { other ->
        if (merging) { merging = false; vm.merge(item, other) } // a second tap finds the dialog already closed
    }
    // Open on the details, not the keyboard (focus would otherwise follow from the field that opened the sheet).
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focusMgr = androidx.compose.ui.platform.LocalFocusManager.current
    val quiet = quietOpen(item.id to (scanning || hidden)) // again after the camera

    AutoSave(name) { v -> val n = v.trim(); if (!removed && n.isNotEmpty() && n != current.name) vm.patch(item.id, mapOf("name" to n, "nameKey" to nameKey(n))) }
    AutoSave(qty) { v -> if (!removed) vm.patch(item.id, mapOf("qty" to v.trim())) }
    AutoSave(note) { v -> if (!removed) vm.patch(item.id, mapOf("note" to v.trim())) }

    fun scanned(ean: String) {
        scanning = false
        val owner = pt.felipe.compras.logic.findByEan(vm.snap.value?.items.orEmpty(), ean, null)?.first
        if (owner != null && owner.id != item.id) { codeNote = "Este código já é de ${owner.name}. Se são a mesma coisa, junta os dois itens em baixo."; return }
        vm.linkEan(current, ean)
        codeNote = "Código ligado. A procurar nas lojas…"
        scope.launch {
            val at = vm.assignAsync(item.id, ean).await() // goes on if the sheet closes meanwhile
            codeNote = if (at.isEmpty()) "Código ligado: da próxima vez basta ler. As lojas online não o encontram."
            else "Código ligado, com o preço de hoje: ${at.joinToString(", ") { it.name }}."
        }
    }
    if (scanning) BarcodeScanner(onResult = ::scanned, onClose = { scanning = false }, title = "Lê o produto que tens na mão")
    if (scanning || hidden) return

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Box {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().then(quiet.touch)) {
            Box(Modifier.size(1.dp).focusRequester(quiet.sink).focusable())
            Text(
                item.name.uppercase(), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink,
                modifier = Modifier.padding(horizontal = 16.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll).padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, colors = fieldColors(), modifier = Modifier.weight(1f))
                    // A quantity in words ("500 g") keeps its field; a plain number has the stepper below.
                    if (freeQty)
                        OutlinedTextField(qty, { qty = it }, label = { Text("Quant.") }, singleLine = true, colors = fieldColors(), modifier = Modifier.width(96.dp), placeholder = { Text("1") })
                }
                Spacer(Modifier.height(8.dp))
                if (item.onList && item.inCart) LineStepper("No carrinho", "embalagens", pt.felipe.compras.logic.cartCount(item), { vm.setCartQty(item, it) }, low = 1)
                else if (pt.felipe.compras.logic.isLow(item)) Text(
                    "Vais comprar ${pt.felipe.compras.logic.plannedQty(item)}: é o mínimo que queres ter em casa.",
                    color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp),
                )
                else if (!freeQty)
                    LineStepper("Quantos comprar", "embalagens", qty.trim().toIntOrNull()?.coerceAtLeast(1) ?: 1, { qty = if (it > 1) "$it" else "" }, low = 1)
                Spacer(Modifier.height(10.dp))
                CategoryPicker(item.category) { vm.patch(item.id, mapOf("category" to it)) }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(note, { note = it }, label = { Text("Nota") }, placeholder = { Text("Ex.: só se estiver em promoção") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())

                StockSection(vm, item)
                PriceHistory(item, markets)
                Purchases(item, markets)

                SectionLabel("Onde se compra", Modifier.padding(top = 18.dp, bottom = 2.dp))
                Text(
                    when {
                        item.markets.isEmpty() -> "Sem mercado escolhido: aparece em todos."
                        item.markets.size > 1 -> "Toca na estrela para escolher o preferido."
                        else -> "Só aparece neste mercado."
                    },
                    color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp),
                )
                // One barcode fills in every online store at once.
                ScanWide { scanning = true }
                codeNote?.let { Text(it, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp)) }
                Spacer(Modifier.height(10.dp))
                val best = pt.felipe.compras.logic.bestChoice(item)
                for (m in markets) MarketRow(vm, item, m, onPick, best?.takeIf { it.first == m.id }?.second)

                SectionLabel("É a mesma coisa que outro item?", Modifier.padding(top = 18.dp, bottom = 2.dp))
                Text(
                    "Junta-os num só: as quantidades em casa somam e todas as marcas, códigos e talões passam a contar aqui.",
                    color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp),
                )
                GhostButton("Juntar com outro item", Modifier.fillMaxWidth()) { merging = true }
            }
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.onList) GhostButton("Tirar da lista", Modifier.weight(1f)) { vm.removeFromList(item); onClose() }
                else PrimaryButton("Pôr na lista", modifier = Modifier.weight(1f)) { vm.patch(item.id, mapOf("onList" to true, "inCart" to false, "addedAt" to System.currentTimeMillis())); onClose() }
                GhostButton("Esquecer item", Modifier.weight(1f), danger = true) { removed = true; vm.forget(item); onClose() }
            }
        }
        ToastHost(vm, Modifier.align(Alignment.BottomCenter)) // the undo of what is done in here would be behind this sheet
        }
    }
}

@Composable
private fun CategoryPicker(value: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.bg).border(1.dp, p.line, RoundedCornerShape(10.dp))
                .clickable(role = Role.DropdownList) { open = true }.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text("Categoria", fontSize = 12.sp, color = p.muted)
            Text(value, color = p.ink, fontSize = 16.sp)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (c in Seed.CATEGORIES) DropdownMenuItem(text = { Text(c) }, onClick = { open = false; onChange(c) })
        }
    }
}

@Composable
private fun MarketRow(vm: AppViewModel, item: Item, m: Market, onPick: (String) -> Unit, best: pt.felipe.compras.logic.Cheapest? = null) {
    val p = LocalPalette.current
    val c = Color(m.color)
    val on = m.id in item.markets
    val e = item.products[m.id]
    val price = priceAt(item, m.id)
    val picks = if (e?.mode == Mode.CHEAPEST) emptyList() else e?.picks.orEmpty()
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(shape)
            .border(1.dp, if (on) c.copy(alpha = 0.6f) else p.line, shape)
            .background(if (on) c.copy(alpha = 0.05f) else Color.Transparent),
    ) {
        Row(Modifier.heightIn(min = 54.dp).padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(role = Role.Switch) {
                    vm.setMarket(item, m.id, !on)
                }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(24.dp).background(if (on) c else Color.Transparent, RoundedCornerShape(6.dp))
                        .border(2.dp, if (on) c else p.muted, RoundedCornerShape(6.dp)),
                ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                Column {
                    Text(m.name, fontWeight = FontWeight.Medium, color = p.ink)
                    // The cheapest market for this item: by €/kg when every market has one, so pack sizes don't fool it.
                    if (best != null) BestStamp(if (best.perUnitWins) "Mais barato ${pt.felipe.compras.logic.perUnitPhrase(price)}" else "Mais barato")
                }
            }
            if (on && item.markets.size > 1) {
                val pref = item.preferred == m.id
                IconButton(onClick = { vm.setPreferred(item, m.id) }) {
                    Icon(if (pref) Icons.Rounded.Star else Icons.Rounded.StarBorder, contentDescription = "Preferir ${m.name}", tint = if (pref) Color(0xFFE3A008) else p.muted)
                }
            }
            if (price != null) Column(horizontalAlignment = Alignment.End) {
                PriceTag(price, small = true)
                pt.felipe.compras.logic.perUnit(price)?.let { u ->
                    Text(
                        pt.felipe.compras.logic.perUnitText(u), fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp),
                        color = if (best?.byUnit == true) p.ok else p.muted, fontWeight = if (best?.byUnit == true) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
        // An item for every store has none ticked: a product can still be chosen at each one without tying the item to it.
        if (on || (item.markets.isEmpty() && (e != null || m.online))) Column(Modifier.padding(start = 46.dp, end = 12.dp, bottom = 12.dp)) {
            if (e?.mode == Mode.CHEAPEST) {
                Text(
                    "O mais barato por kg/L para “${e.term}”" + (if (e.filter.isNotBlank()) " (${e.filter})" else "") + (e.best?.let { " — agora: ${it.name}" } ?: ""),
                    fontSize = 14.sp, color = p.ink, modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            for (pk in picks) Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pk.image.isNotBlank()) AsyncImage(pk.image, null, Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(Color.White))
                Text(
                    pk.name + (if (pk.size.isNotBlank()) " · ${pk.size}" else "") + " · ${eur(pk.price)}" + (if (!pk.available) " · esgotado" else ""),
                    fontSize = 14.sp, color = if (pk.available) p.ink else p.danger,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (m.online) {
                    SmallButton(if (picks.isNotEmpty() || e?.mode == Mode.CHEAPEST) "Mudar produto" else "Escolher produto") { onPick(m.id) }
                }
                if (picks.isEmpty() && e?.mode != Mode.CHEAPEST) ManualPrice(e?.manual) { vm.item(item.id)?.let { now -> vm.setManual(now, m.id, it) } }
                if (picks.isNotEmpty() || e?.mode == Mode.CHEAPEST) TextButton(onClick = { vm.forgetEntry(item, m) }) { Text("Esquecer produto") }
            }
            // Without it a bigger pack looks dearer than a smaller one.
            if (picks.isEmpty() && e?.mode == Mode.PICK && e.manual != null)
                ManualSize(e.size) { vm.item(item.id)?.let { now -> vm.setManualSize(now, m.id, it) } }
            if (e != null && e.checkedAt > 0) Text("Preço verificado ${ago(e.checkedAt)}", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun ManualPrice(initial: Double?, onSave: (Double?) -> Unit) {
    var v by remember { mutableStateOf(initial?.let { String.format(java.util.Locale.forLanguageTag("pt-PT"), "%.2f", it) } ?: "") }
    AutoSave(v) { s -> onSave(s.trim().replace(',', '.').toDoubleOrNull()) }
    OutlinedTextField(
        v, { v = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' } }, singleLine = true,
        placeholder = { Text("Preço €") }, colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(120.dp),
    )
}

/** What the typed price buys: the pack's weight, or the price per kilo on the label. */
@Composable
private fun ManualSize(stored: String, onSave: (String) -> Unit) {
    var v by remember { mutableStateOf(stored) }
    AutoSave(v, onSave)
    OutlinedTextField(
        v, { v = it.take(16) }, singleLine = true, placeholder = { Text("200 g ou €/kg") }, colors = fieldColors(), modifier = Modifier.padding(top = 8.dp).width(150.dp),
        supportingText = if (v.isBlank() || stored.isNotBlank()) null else { { Text("Ex.: 200 g ou 16,20 €/kg") } },
    )
}

@Composable
fun SmallButton(label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(p.act)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = p.actInk, modifier = Modifier.size(18.dp))
        Text(label, color = p.actInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
fun GhostButton(label: String, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 6.dp),
    ) { Text(label, color = if (danger) p.danger else p.ink, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}

fun ago(t: Long): String {
    val min = ((System.currentTimeMillis() - t) / 60000).toInt()
    return when {
        min < 2 -> "agora mesmo"
        min < 60 -> "há $min min"
        min < 60 * 24 -> "há ${(min + 30) / 60} h"
        else -> "há ${(min + 720) / 1440} dias"
    }
}

/** Count at home and the minimum that puts it on the list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StockSection(vm: AppViewModel, item: Item) {
    val p = LocalPalette.current
    SectionLabel("Em casa", Modifier.padding(top = 18.dp, bottom = 4.dp))
    val stock = item.stock
    if (stock == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Não é controlado em casa.", color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            GhostButton("Controlar em casa") { vm.track(item) }
        }
        return
    }
    @Composable
    fun line(label: String, hint: String, n: Int, onChange: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = p.ink, fontWeight = FontWeight.Medium)
                Text(hint, color = p.muted, fontSize = 13.sp)
            }
            Stepper(n, onChange, label, max = if (label == "Tenho") 999 else 99)
        }
    }
    // Every brand chosen for this item, in any market, counts in this one number.
    val brands = item.products.values.flatMap { e -> e.picks.map { it.brand.ifBlank { it.name.split(" ").take(3).joinToString(" ") } } }
        .filter { it.isNotBlank() }.distinct()
    val countedBy = listOfNotNull(
        brands.takeIf { it.isNotEmpty() }?.joinToString(", "),
        "${item.eans.size} código${if (item.eans.size == 1) "" else "s"} lido${if (item.eans.size == 1) "" else "s"} em casa".takeIf { item.eans.isNotEmpty() },
    )
    line("Tenho", if (countedBy.isEmpty()) "embalagens em casa" else "embalagens em casa, de qualquer marca", stock) { vm.setStock(item, it) }
    if (countedBy.isNotEmpty()) Text("Conta: " + countedBy.joinToString(" · "), color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
    line("Mínimo", if (item.minStock == 0) "sem mínimo: nunca entra sozinho na lista" else "abaixo disto vai para a lista e compras ${item.minStock}", item.minStock) { vm.setMin(item, it) }
    StockSuggestion(vm, item)
    TextButton(onClick = { vm.untrack(item) }, modifier = Modifier.padding(top = 4.dp)) { Text("Deixar de controlar", color = p.muted) }
}

/** Category as a tappable word with a menu, for the new-item sheet. */
@Composable
fun CategoryMenu(value: String, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "$value ▾", color = p.act, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.DropdownList) { open = true }.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (c in Seed.CATEGORIES) DropdownMenuItem(text = { Text(c) }, onClick = { open = false; onChange(c) })
        }
    }
}

/** Pick the item that is the same thing as [item]; the likeliest ones come first. */
@Composable
private fun MergeDialog(item: Item, items: List<Item>, onDismiss: () -> Unit, onPick: (Item) -> Unit) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    val list = remember(q, items) {
        val others = items.filter { it.id != item.id }
        val k = nameKey(q)
        if (k.isNotEmpty()) others.filter { k.split(" ").all { w -> it.nameKey.contains(w) } }.take(8)
        else others.map { it to maxOf(pt.felipe.compras.logic.sameThingScore(it, item.name), pt.felipe.compras.logic.sameThingScore(item, it.name)) }
            .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(8)
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Juntar ${item.name} com…") },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Procurar item") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                if (list.isEmpty()) Text(if (q.isBlank()) "Nenhum item parecido. Procura pelo nome." else "Nenhum item com esse nome.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))
                for (o in list) Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button) { onPick(o) }
                        .semantics { contentDescription = "Juntar com ${o.name}" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(o.name, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(o.stock?.let { "em casa: $it" } ?: if (o.onList) "na lista" else "", color = p.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
