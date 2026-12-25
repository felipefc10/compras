package pt.felipe.compras.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.logic.cheapestOf
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.sortedForCheapest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProductPicker(vm: AppViewModel, item: Item, market: Market, onCamera: (Boolean) -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    val entry = item.products[market.id]
    var mode by remember { mutableStateOf(entry?.mode ?: Mode.PICK) }
    var q by remember { mutableStateOf(entry?.term?.ifBlank { null } ?: item.name) }
    var filter by remember { mutableStateOf(entry?.filter ?: "") }
    var results by remember { mutableStateOf<List<Product>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val picked = remember { mutableStateMapOf<String, Product>().apply { entry?.picks?.forEach { put(it.id, it) } } }
    val scope = rememberCoroutineScope()
    var seq by remember { mutableIntStateOf(0) }

    /** Searches [term]; when it finds nothing, [shorter] (a store may leave out words another one uses). */
    fun run(term: String, shorter: String = "") {
        if (term.isBlank()) return
        val n = ++seq
        loading = true; error = null
        scope.launch {
            val r = runCatching { vm.stores.search(market.id, term.trim()) }
            if (n != seq) return@launch
            if (r.getOrNull()?.isEmpty() == true && shorter.isNotBlank() && shorter != term) { q = shorter; run(shorter); return@launch }
            r.onSuccess { results = it }.onFailure { error = "Não foi possível pesquisar no ${market.name}. Verifica a ligação e tenta outra vez." }
            loading = false
        }
    }
    LaunchedEffect(Unit) { run(q) }

    // The product is in your hand: its barcode chooses it, without typing or looking for it in the results.
    var scanning by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var hand by remember { mutableStateOf<Product?>(null) }
    var known by remember { mutableStateOf<Product?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    fun camera(on: Boolean) { scanning = on; onCamera(on) }
    fun scanned(ean: String) {
        camera(false)
        // The one scanned before is let go, unless it was already a saved choice.
        hand?.let { h -> if (entry?.picks.orEmpty().none { it.id == h.id }) picked.remove(h.id) }
        code = ""; hand = null; known = null
        val owner = pt.felipe.compras.logic.findByEan(vm.snap.value?.items.orEmpty(), ean, null)?.first
        if (owner != null && owner.id != item.id) { note = "Este código já é de ${owner.name}. Se são a mesma coisa, junta os dois itens na ficha do item."; return }
        code = ean
        note = "A procurar o código $ean…"
        scope.launch {
            val (here, what) = vm.productFor(ean, market)
            if (code != ean) return@launch // another one scanned meanwhile
            known = what
            if (here != null) {
                mode = Mode.PICK; hand = here; picked[here.id] = here
                note = "É este. Já está escolhido."
            } else {
                note = (if (what != null) "${what.name}: " else "") + "o ${market.name} não encontra este código. Escolhe o produto na lista, e o código fica ligado a ${item.name}."
                if (what != null) {
                    mode = Mode.PICK
                    val name = pt.felipe.compras.logic.genericName(what.name, what.brand)
                    q = (name + " " + what.brand).trim()
                    run(q, shorter = (name.substringBefore(' ') + " " + what.brand).trim())
                }
            }
        }
    }
    if (scanning) {
        BarcodeScanner(onResult = ::scanned, onClose = { camera(false) }, title = "Lê o produto que tens na mão")
        return
    }

    val best = if (mode == Mode.CHEAPEST) results?.let { cheapestOf(it, filter) } else null
    val shown = when {
        mode == Mode.CHEAPEST -> results?.let { sortedForCheapest(it, filter) }.orEmpty()
        else -> listOfNotNull(hand) + results.orEmpty().filter { it.id != hand?.id }
    }
    val canSave = if (mode == Mode.CHEAPEST) q.isNotBlank() else picked.isNotEmpty()

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Text(
                "${item.name} no ${market.name}".uppercase(), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp,
                color = p.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 16.dp),
            )
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.bg).padding(4.dp)) {
                    Segment("Marca certa", mode == Mode.PICK, Modifier.weight(1f)) { mode = Mode.PICK }
                    Segment("O mais barato", mode == Mode.CHEAPEST, Modifier.weight(1f)) { mode = Mode.CHEAPEST }
                }
                Text(
                    if (mode == Mode.PICK) "Escolhe o produto que compras. Podes escolher mais do que um: mostra-se o mais barato do dia."
                    else "Todos os dias procura este termo e escolhe o mais barato por kg ou litro.",
                    color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp),
                )
                ScanWide("Tenho o produto na mão: ler código") { camera(true) }
                note?.let { Text(it, color = if (hand != null) p.ok else p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp)) }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        q, { q = it }, singleLine = true, placeholder = { Text("Pesquisar no ${market.name}") }, colors = fieldColors(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { run(q) }),
                        modifier = Modifier.weight(1f),
                    )
                    SmallButton("Pesquisar") { run(q) }
                }
                if (mode == Mode.CHEAPEST) OutlinedTextField(
                    filter, { filter = it }, singleLine = true, label = { Text("Só produtos com estas palavras") },
                    placeholder = { Text("Ex.: meio gordo 1l  (-chocolate exclui)") }, colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                when {
                    loading -> Text("A pesquisar…", color = p.muted, modifier = Modifier.padding(top = 10.dp))
                    error != null -> Text(error!!, color = p.danger, modifier = Modifier.padding(top = 10.dp))
                    results?.isEmpty() == true -> Text("Nada encontrado para “$q”. Tenta outra palavra.", color = p.muted, modifier = Modifier.padding(top = 10.dp))
                    results != null && shown.isEmpty() -> Text("Nenhum resultado tem as palavras “$filter”.", color = p.muted, modifier = Modifier.padding(top = 10.dp))
                }
            }
            // Re-sorting (mode/filter/new results) jumps back to the top so the best match is visible.
            val listState = rememberLazyListState()
            LaunchedEffect(mode, filter, results, hand) { listState.scrollToItem(0) }
            LazyColumn(Modifier.weight(1f), state = listState) {
                items(shown, key = { it.id }) { r ->
                    val sel = if (mode == Mode.PICK) picked.containsKey(r.id) else best?.id == r.id
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (sel) p.tag.copy(alpha = 0.22f) else Color.Transparent)
                            .clickable(enabled = mode == Mode.PICK, role = Role.Checkbox) { if (picked.containsKey(r.id)) picked.remove(r.id) else picked[r.id] = r }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AsyncImage(r.image, null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(Color.White))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = p.ink)
                            Text(listOfNotNull(r.size.ifBlank { null }, r.unitPrice?.let { "${eur(it)}/${r.unit}" }).joinToString(" · "), fontSize = 13.sp, color = p.muted)
                            if (mode == Mode.CHEAPEST && sel) Text("Mais barato agora", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.ok)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            if (r.promo) Text("PROMO", color = Color.White, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp,
                                modifier = Modifier.background(p.danger, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
                            Text(eur(r.price), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = p.ink)
                        }
                        if (mode == Mode.PICK) Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(26.dp).background(if (sel) p.ok else Color.Transparent, CircleShape).border(2.dp, if (sel) p.ok else p.line, CircleShape),
                        ) { if (sel) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                    }
                    HorizontalDivider(color = p.line)
                }
            }
            PrimaryButton(
                when { mode == Mode.CHEAPEST -> "Usar o mais barato"; picked.size > 1 -> "Guardar ${picked.size} produtos"; else -> "Guardar produto" },
                enabled = canSave, modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                vm.item(item.id)?.let { now -> vm.savePick(now, market, mode, picked.values.toList(), q, filter, best)
                    // The code read is known from now on, in the store and at home, and the other stores get the product too.
                    if (code.isNotBlank() && mode == Mode.PICK && hand.let { it == null || it.id in picked }) { vm.linkEan(now, code); vm.assignMarkets(item.id, code, known, except = market.id) }
                }
                onClose()
            }
        }
    }
}

@Composable
private fun Segment(label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.height(40.dp).clip(RoundedCornerShape(9.dp)).background(if (on) p.surface else Color.Transparent)
            .clickable(role = Role.Tab, onClick = onClick),
    ) { Text(label, fontWeight = FontWeight.Medium, color = if (on) p.ink else p.muted) }
}
