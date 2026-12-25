package pt.felipe.compras.ui

import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Mode
import pt.felipe.compras.data.Product
import pt.felipe.compras.logic.cheapestOf
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.guessCategory

/** What the new item will be at one market: a chosen product, "the cheapest" for the name, or just the name. */
sealed interface Choice {
    data object NameOnly : Choice
    data object Cheapest : Choice
    data class Pick(val product: Product) : Choice
}

/**
 * One step to add something new: the shop search runs as soon as the sheet opens, so you tap the product
 * (or "any brand") and the item is created with it. Nothing is created until you confirm.
 * [forStock] = opened from Casa: asks how many you have and the minimum instead of how many to buy.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewItemSheet(vm: AppViewModel, initialName: String, items: List<Item>, markets: List<Market>, view: Market?, forStock: Boolean, onDone: (String?) -> Unit) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(initialName.trim().replaceFirstChar { it.uppercase() }) }
    var category by remember { mutableStateOf(guessCategory(initialName, items)) }
    val online = markets.filter { it.online }
    // Search where you are; at a market without online prices (or "Todos"), search your first online market.
    var searchAt by remember { mutableStateOf(view?.takeIf { it.online } ?: online.firstOrNull()) }
    var choice by remember { mutableStateOf<Choice>(Choice.NameOnly) }
    var results by remember { mutableStateOf<List<Product>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var qty by remember { mutableIntStateOf(1) }
    var have by remember { mutableIntStateOf(0) }
    var min by remember { mutableIntStateOf(if (forStock) 1 else 0) }

    // The product is in your hand: its barcode chooses it, and stays linked to the new item.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var hand by remember { mutableStateOf<Product?>(null) }
    var known by remember { mutableStateOf<Product?>(null) }
    var note by remember { mutableStateOf<String?>(null) }

    // Open on the results, not the keyboard: the name is already typed.
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val quiet = quietOpen(scanning)

    // Search after typing stops, and whenever the market changes.
    LaunchedEffect(name, searchAt) {
        val m = searchAt ?: return@LaunchedEffect
        if (name.isBlank()) return@LaunchedEffect
        delay(if (results == null) 0 else 600)
        loading = true; error = null
        val r = runCatching { vm.stores.search(m.id, name.trim()) }
        (r.exceptionOrNull() as? kotlinx.coroutines.CancellationException)?.let { throw it } // typing again is not an error
        r.onSuccess { results = it; if ((choice as? Choice.Pick)?.product.let { c -> c != null && c.id != hand?.id }) choice = Choice.NameOnly }
            .onFailure { error = "Não foi possível pesquisar no ${m.name}." }
        loading = false
    }

    fun look(ean: String) {
        code = ean; hand = null; known = null
        if (choice is Choice.Pick) choice = Choice.NameOnly
        pt.felipe.compras.logic.findByEan(items, ean, null)?.first?.let { have ->
            // Adding goes to that item, which has the code already; a name typed after this is another item, without it.
            code = ""; name = have.name; category = have.category
            note = "Este código já é de ${have.name}."
            return
        }
        note = "A procurar o código $ean…"
        val m = searchAt
        scope.launch {
            val (here, what) = if (m != null) vm.productFor(ean, m) else null to runCatching { vm.stores.byBarcode(null, ean) }.getOrNull()
            if (code != ean) return@launch // another one scanned meanwhile
            known = what
            if (here != null) { hand = here; choice = Choice.Pick(here); note = "É este. Já está escolhido." }
            else note = (what?.let { "É ${it.name}. " } ?: "") + (if (m != null) "O ${m.name} não encontra este código, mas fica" else "O código fica") + " ligado ao item."
        }
    }
    if (scanning) {
        BarcodeScanner(onResult = { scanning = false; look(it) }, onClose = { scanning = false }, title = "Lê o produto que tens na mão")
        return
    }

    fun confirm() {
        if (name.isBlank()) return
        // Another product chosen after the one in your hand: the code isn't its.
        val other = hand != null && (choice as? Choice.Pick)?.product.let { it != null && it.id != hand?.id }
        val ean = if (other) "" else code
        val id = vm.createItem(
            name = name, category = category, choice = choice, at = searchAt, results = results.orEmpty(),
            qty = qty, onList = !forStock, stock = if (forStock) have else null, min = if (forStock) min else 0, ean = ean,
        )
        // As with any code linked: the product is found at the other stores too.
        if (ean.isNotBlank()) vm.assignMarkets(id, ean, known, except = if (choice is Choice.Pick) searchAt?.id else null)
        onDone(id)
    }

    ModalBottomSheet(onDismissRequest = { onDone(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding().imePadding().then(quiet.touch)) {
            Box(Modifier.size(1.dp).focusRequester(quiet.sink).focusable())
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(if (forStock) "CONTROLAR EM CASA" else "NOVO ITEM", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = p.ink)
                OutlinedTextField(
                    name, { name = it }, singleLine = true, label = { Text("Nome") }, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { }),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                Box(Modifier.padding(top = 8.dp)) { ScanWide("Tenho o produto na mão: ler código") { scanning = true } }
                note?.let { Text(it, color = if (hand != null) p.ok else p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp)) }
                // "Emmental Président" when you already have "Queijo emmental": offer to make it another brand of that.
                val same = remember(name, items) {
                    items.firstOrNull { it.nameKey == pt.felipe.compras.data.nameKey(name) }
                        ?: pt.felipe.compras.logic.likelySameItem(items, name)
                }
                if (same != null) Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp)).background(p.ok.copy(alpha = 0.12f))
                        .clickable(role = Role.Button, enabled = same.nameKey != pt.felipe.compras.data.nameKey(name)) { name = same.name; category = same.category }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val exact = same.nameKey == pt.felipe.compras.data.nameKey(name)
                    Text(
                        if (exact) "Já tens ${same.name}: o produto que escolheres junta-se a ele (mesmo stock)."
                        else "Já tens ${same.name}. É outra marca? Toca para juntar (mesmo stock).",
                        color = p.ink, fontSize = 14.sp, modifier = Modifier.weight(1f),
                    )
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Categoria: ", color = p.muted, fontSize = 14.sp)
                    CategoryMenu(category) { category = it }
                }
                if (online.isNotEmpty()) {
                    Text("Que produto?", color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in online) MarketChip(m, m.id == searchAt?.id) { if (searchAt?.id != m.id) { searchAt = m; results = null; choice = Choice.NameOnly; hand = null; if (code.isNotBlank()) look(code) } }
                    }
                }
            }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                item(key = "name-only") {
                    OptionRow("Só o nome", "Escolhes a marca na loja", choice == Choice.NameOnly) { choice = Choice.NameOnly }
                }
                if (searchAt != null) item(key = "cheapest") {
                    val best = results?.let { cheapestOf(it, "") }
                    OptionRow(
                        "Qualquer marca: o mais barato",
                        "No ${searchAt!!.name}, por kg/L" + (best?.let { " — agora ${it.name}, ${eur(it.price)}" } ?: ""),
                        choice == Choice.Cheapest,
                    ) { choice = Choice.Cheapest }
                }
                when {
                    loading && results == null -> item(key = "loading") { Hint("A pesquisar no ${searchAt?.name}…") }
                    error != null -> item(key = "error") { Hint(error!!, p.danger) }
                    results?.isEmpty() == true && hand == null -> item(key = "none") { Hint("Nada encontrado para “$name”. Experimenta outro nome.") }
                }
                items(listOfNotNull(hand) + results.orEmpty().filter { it.id != hand?.id }, key = { "r-" + it.id }) { r ->
                    val sel = (choice as? Choice.Pick)?.product?.id == r.id
                    ProductRow(r, sel) { choice = if (sel) Choice.NameOnly else Choice.Pick(r) }
                }
            }
            HorizontalDivider(color = p.line)
            Column(Modifier.padding(16.dp)) {
                if (forStock) {
                    LineStepper("Tenho", "embalagens em casa", have, { have = it }, max = 999)
                    LineStepper("Mínimo", "abaixo disto vai para a lista", min, { min = it })
                } else LineStepper("Quantos?", "embalagens a comprar", qty, { qty = it }, low = 1)
                Spacer(Modifier.height(10.dp))
                val what = when (val c = choice) {
                    is Choice.Pick -> c.product.name
                    Choice.Cheapest -> "o mais barato"
                    Choice.NameOnly -> null
                }
                PrimaryButton(
                    (if (forStock) "Controlar" else "Adicionar à lista") + (what?.let { " · $it" } ?: ""),
                    enabled = name.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                ) { confirm() }
            }
        }
    }
}

@Composable
fun LineStepper(label: String, hint: String, n: Int, onChange: (Int) -> Unit, low: Int = 0, max: Int = 99) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.ink, fontWeight = FontWeight.Medium)
            Text(hint, color = p.muted, fontSize = 13.sp)
        }
        Stepper(n, onChange, label, min = low, max = max)
    }
}

@Composable
private fun Hint(text: String, color: Color = LocalPalette.current.muted) =
    Text(text, color = color, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))

@Composable
private fun MarketChip(m: Market, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        modifier = Modifier.height(38.dp).clip(CircleShape).background(if (on) p.ink else p.surface)
            .border(1.dp, if (on) p.ink else p.line, CircleShape).clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp),
    ) {
        Box(Modifier.size(9.dp).background(Color(m.color), RoundedCornerShape(3.dp)))
        Text(m.name, color = if (on) p.bg else p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Tick(on: Boolean) {
    val p = LocalPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(26.dp).background(if (on) p.ok else Color.Transparent, CircleShape).border(2.dp, if (on) p.ok else p.line, CircleShape),
    ) { if (on) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
}

@Composable
private fun OptionRow(title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().background(if (on) p.tag.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, color = p.ink)
            Text(sub, fontSize = 13.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Tick(on)
    }
    HorizontalDivider(color = p.line)
}

@Composable
private fun ProductRow(r: Product, sel: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().background(if (sel) p.tag.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics { contentDescription = "Escolher ${r.name}" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AsyncImage(r.image, null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(Color.White))
        Column(Modifier.weight(1f)) {
            Text(r.name, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = p.ink)
            Text(listOfNotNull(r.size.ifBlank { null }, r.unitPrice?.let { "${eur(it)}/${r.unit}" }).joinToString(" · "), fontSize = 13.sp, color = p.muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (r.promo) Text("PROMO", color = Color.White, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 10.sp,
                modifier = Modifier.background(p.danger, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp))
            Text(eur(r.price), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = p.ink)
        }
        Tick(sel)
    }
    HorizontalDivider(color = p.line)
}
