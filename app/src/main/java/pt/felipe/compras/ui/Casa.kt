package pt.felipe.compras.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Search
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Snapshot
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.Restock
import pt.felipe.compras.logic.cartTotal
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.findItems
import pt.felipe.compras.logic.isLow
import pt.felipe.compras.logic.lookAlikes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pt.felipe.compras.logic.shelves
import androidx.compose.runtime.key

/** What's at home: low items first, then by category, each with − count +. */
@Composable
fun CasaPane(
    vm: AppViewModel, snap: Snapshot, modifier: Modifier, onOpen: (String) -> Unit, onNew: (String, Boolean) -> Unit,
    onScan: () -> Unit, onPutAway: () -> Unit, onReceipt: () -> Unit,
) {
    val p = LocalPalette.current
    val shelf = remember(snap.items) { shelves(snap.items) }
    // Where the rows sit: a row that just went below (or back above) its minimum stays put for a moment.
    val placed = settledItems(snap.items, shown = { it.stock != null }, place = ::isLow)
    val rows = remember(placed, snap.items) {
        if (placed === snap.items) shelf else {
            val fresh = snap.items.associateBy { it.id }
            fun now(list: List<Item>) = list.mapNotNull { fresh[it.id] }
            shelves(placed).let { s -> s.copy(low = now(s.low), places = s.places.map { (c, l) -> c to now(l) }) }
        }
    }
    val apart by vm.notSamePairs.collectAsState()
    // Comparing every tracked name with every other is the costly part of this screen: it runs off the main
    // thread and only when a name changes, not on every count.
    val names = remember(snap.items) { snap.items.filter { it.stock != null }.map { it.id to it.name } }
    val pairs by produceState(emptyList<Pair<String, String>>(), names) {
        value = withContext(Dispatchers.Default) { lookAlikes(snap.items).map { (a, b) -> a.id to b.id } }
    }
    val lookAlike = remember(pairs, apart, snap.items) {
        val byId = snap.items.associateBy { it.id }
        pairs.firstOrNull { (a, b) -> listOf(a, b).sorted().joinToString("|") !in apart && a in byId && b in byId }?.let { (a, b) -> byId.getValue(a) to byId.getValue(b) }
    }
    Box(modifier.fillMaxHeight().background(p.bg)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
            item(key = "head") {
                Column(Modifier.statusBarsPadding().padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 6.dp)) {
                    Text("O que há em casa", color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 8.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface)) {
                        Box(Modifier.fillMaxWidth().height(6.dp).background(if (shelf.low.isEmpty()) p.ok else p.warn))
                        Column(Modifier.padding(16.dp)) {
                            Text("CASA", color = p.ink, fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 48.sp, lineHeight = 44.sp)
                            Text(
                                when {
                                    shelf.tracked == 0 -> "Nada controlado ainda"
                                    shelf.low.isEmpty() -> "Tudo acima do mínimo · ${shelf.tracked} controlados"
                                    else -> "${shelf.low.size} a acabar · ${shelf.tracked} controlados"
                                },
                                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp),
                            )
                            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlineAction(Icons.Rounded.QrCodeScanner, "Arrumar compras", onPutAway)
                                OutlineAction(Icons.Rounded.ReceiptLong, "Ler talão", onReceipt)
                            }
                        }
                    }
                }
            }
            if (shelf.tracked == 0) item(key = "empty") {
                Column(Modifier.padding(16.dp).fillMaxWidth().border(2.dp, p.line, RoundedCornerShape(14.dp)).padding(20.dp)) {
                    Text("O QUE QUERES CONTROLAR?", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, color = p.ink)
                    Text(
                        "Escreve em baixo um item (leite, ovos, papel higiénico…) e diz quantos tens e o mínimo que queres ter. " +
                            "Quando ficar abaixo do mínimo, vai para a lista sozinho. Ao terminar compras, o que compraste entra aqui.",
                        color = p.muted, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            // Two names for one thing (two brands added separately): offer to count them as one.
            lookAlike?.let { (keep, other) ->
                item(key = "same-${keep.id}-${other.id}") {
                    Column(
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(p.surface).border(1.5.dp, p.tag, RoundedCornerShape(14.dp)).padding(14.dp),
                    ) {
                        Text("${other.name} e ${keep.name} são a mesma coisa?", color = p.ink, fontWeight = FontWeight.Bold)
                        Text(
                            "Juntos contam como um só: ${(keep.stock ?: 0) + (other.stock ?: 0)} em casa, com as marcas de ambos.",
                            color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Juntar em ${keep.name}", small = true) { vm.merge(keep, other) }
                            GhostButton("São diferentes", Modifier.width(150.dp)) { vm.notSame(keep, other) }
                        }
                    }
                }
            }
            if (rows.low.isNotEmpty()) item(key = "low") {
                StockGroup("A acabar", "já vai na lista", rows.low, warn = true, vm, onOpen)
            }
            for ((place, list) in rows.places) item(key = "place-$place") {
                StockGroup(place, null, list, warn = false, vm, onOpen)
            }
        }
        TrackBar(snap.items, Modifier.align(Alignment.BottomCenter), onScan, onOpen) { text, existing ->
            val known = existing ?: snap.items.firstOrNull { it.nameKey == nameKey(text) }
            if (known != null) vm.trackByName(known.name, known)?.let(onOpen) else if (text.isNotBlank()) onNew(text, true)
        }
    }
}

@Composable
private fun StockGroup(title: String, hint: String?, list: List<Item>, warn: Boolean, vm: AppViewModel, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title.uppercase(), fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, letterSpacing = 1.2.sp,
                color = if (warn) p.warn else p.muted, modifier = Modifier.weight(1f),
            )
            if (hint != null) Text(hint, color = p.muted, fontSize = 12.sp)
        }
        Column(Modifier.fillMaxWidth().background(p.surface)) {
            HorizontalDivider(color = p.line)
            list.forEachIndexed { i, it ->
                // Keyed by item: an open count dialog stays with its item when rows above it come and go.
                key(it.id) {
                    if (i > 0) HorizontalDivider(color = p.line)
                    StockRow(it, onMinus = { vm.adjustStock(it, -1) }, onPlus = { vm.adjustStock(it, +1) }, onOpen = { onOpen(it.id) }, onSet = { n -> vm.correctStock(it, n) })
                }
            }
            HorizontalDivider(color = p.line)
        }
    }
}

@Composable
private fun StockRow(item: Item, onMinus: () -> Unit, onPlus: () -> Unit, onOpen: () -> Unit, onSet: (Int) -> Unit) {
    val p = LocalPalette.current
    val n = item.stock ?: 0
    val low = isLow(item)
    var fixing by remember { mutableStateOf(false) }
    if (fixing) CountDialog(item.name, n, onDismiss = { fixing = false }) { onSet(it); fixing = false }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(onClick = onOpen).padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 8.dp)) {
            Text(item.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = p.ink)
            Text(
                when {
                    item.minStock == 0 -> "sem mínimo"
                    low && item.onList -> "mín. ${item.minStock} · na lista"
                    low -> "mín. ${item.minStock} · fora da lista"
                    else -> "mín. ${item.minStock}"
                },
                fontSize = 13.sp, color = if (low) p.warn else p.muted,
            )
            Pips(n, item.minStock, low)
        }
        RoundButton("−", enabled = n > 0, label = "Gastei 1 ${item.name}", onClick = onMinus)
        Text(
            "$n", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, color = if (low) p.warn else p.ink,
            textAlign = TextAlign.Center,
            // Tap the number to type the real count when it's wrong.
            modifier = Modifier.width(48.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { fixing = true }
                .padding(vertical = 6.dp).semantics { contentDescription = "$n em casa, tocar para corrigir" },
        )
        RoundButton("+", enabled = true, label = "Mais 1 ${item.name}", onClick = onPlus)
    }
}

/** "Quantos tens mesmo?" — type the real count. */
@Composable
private fun CountDialog(name: String, current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val p = LocalPalette.current
    // Starts with the old number selected, so typing replaces it.
    var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(current.toString(), androidx.compose.ui.text.TextRange(0, current.toString().length))) }
    val text = field.text
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val value = text.toIntOrNull()?.takeIf { it in 0..999 }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quantos $name tens?") },
        text = {
            Column {
                Text("Corrige o número em casa.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
                androidx.compose.material3.OutlinedTextField(
                    field, { v -> field = v.copy(text = v.text.filter(Char::isDigit).take(3)) }, singleLine = true, colors = fieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { value?.let(onSave) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Quantidade em casa" },
                )
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { value?.let(onSave) }, enabled = value != null) { Text("Guardar") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Count against the minimum at a glance: filled = have, outlined = needed to reach the minimum. */
@Composable
private fun Pips(n: Int, min: Int, low: Boolean) {
    val p = LocalPalette.current
    val total = maxOf(n, min).coerceAtMost(10)
    if (total == 0) return
    Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (i in 0 until total) {
            val filled = i < n
            Box(
                Modifier.width(12.dp).height(5.dp).clip(RoundedCornerShape(2.dp))
                    .background(if (filled) (if (low) p.warn else p.ink) else p.line)
                    .then(if (!filled && i < min) Modifier.border(1.dp, p.warn, RoundedCornerShape(2.dp)) else Modifier),
            )
        }
        if (n > 10) Text("+", fontSize = 10.sp, color = p.muted)
    }
}

@Composable
private fun RoundButton(text: String, enabled: Boolean, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).padding(2.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))
            .background(p.surface).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
    ) { Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = if (enabled) p.ink else p.line) }
}

/** "Procurar ou controlar…": find something at home and open it, or type a new one to start counting it. */
@Composable
private fun TrackBar(items: List<Item>, modifier: Modifier, onScan: () -> Unit, onOpen: (String) -> Unit, onTrack: (String, Item?) -> Unit) {
    val p = LocalPalette.current
    var text by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    // One field finds what you have (by name, brand or receipt name) and starts tracking something new.
    val suggestions = remember(text, items) {
        val k = nameKey(text)
        if (k.isEmpty()) emptyList() else findItems(items, text)
            .sortedWith(compareByDescending<Item> { it.stock != null }.thenByDescending { it.nameKey.startsWith(k) }.thenByDescending { it.lastBought }).take(6)
    }
    fun submit() { if (text.isNotBlank()) { onTrack(text, null); text = "" } }
    Column(
        modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to p.bg))
            .imePadding().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
            if (focused && suggestions.isNotEmpty()) Column(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).shadow(10.dp, RoundedCornerShape(14.dp))
                    .background(p.surface, RoundedCornerShape(14.dp)).padding(6.dp)
                    .heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
            ) {
                for (s in suggestions) Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { if (s.stock != null) onOpen(s.id) else onTrack(s.name, s); text = "" }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Medium, color = p.ink)
                        Text(s.category, fontSize = 13.sp, color = p.muted)
                    }
                    if (s.stock != null) Text("em casa: ${s.stock}", color = if (isLow(s)) p.warn else p.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    else Text("controlar", color = p.act, fontSize = 14.sp)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(52.dp).shadow(6.dp, CircleShape).background(p.surface, CircleShape).border(1.dp, p.line, CircleShape)
                        .clickable(role = Role.Button, onClick = onScan).semantics { contentDescription = "Ler código em casa" },
                ) { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, tint = p.ink) }
                BasicTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    textStyle = TextStyle(fontFamily = Body, fontSize = 17.sp, color = p.ink), cursorBrush = SolidColor(p.act),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.weight(1f).height(52.dp).shadow(6.dp, CircleShape).background(p.surface, CircleShape)
                        .border(1.dp, if (focused) p.act else p.line, CircleShape).onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "Procurar em casa ou controlar item novo" },
                    decorationBox = { inner ->
                        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = p.muted, modifier = Modifier.size(20.dp))
                            Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
                                if (text.isEmpty()) Text("Procurar ou controlar…", color = p.muted, fontSize = 17.sp, maxLines = 1)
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
                    modifier = Modifier.size(52.dp).background(if (text.isBlank()) p.act.copy(alpha = 0.45f).compositeOver(p.bg) else p.act, CircleShape)
                        .clickable(enabled = text.isNotBlank(), role = Role.Button) { submit() }.semantics { contentDescription = "Controlar" },
                ) { Icon(Icons.Rounded.Add, contentDescription = null, tint = p.actInk) }
            }
        }
    }
}

/** After "Terminar compras": what left the list and how the counts at home changed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinishedSheet(vm: AppViewModel, lines: List<Restock>, market: Market?, onReceipt: () -> Unit) {
    val p = LocalPalette.current
    val total = remember(lines) { cartTotal(lines.map { it.item }, market?.id) }
    val tracked = lines.filter { it.after != null }
    val others = lines.size - tracked.size
    ModalBottomSheet(onDismissRequest = vm::closeFinished, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("COMPRAS TERMINADAS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text(
                listOfNotNull(
                    if (lines.size == 1) "1 item" else "${lines.size} itens",
                    total.sum.takeIf { total.priced > 0 }?.let { eur(it) },
                    market?.name,
                ).joinToString(" · "),
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            if (tracked.isNotEmpty()) {
                SectionLabel("Em casa agora", Modifier.padding(bottom = 4.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))) {
                    tracked.take(8).forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = p.line)
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.item.name, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text("${r.before} → ${r.after}", color = p.ok, fontWeight = FontWeight.Bold, fontFamily = Display, fontSize = 18.sp)
                        }
                    }
                    if (tracked.size > 8) Text("+ ${tracked.size - 8} outros", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                }
            }
            if (others > 0) {
                // Items not counted at home: ask once, here, whether to start counting them (with what was just bought).
                val untracked = lines.filter { it.after == null }
                var chosen by remember(lines) { mutableStateOf(emptySet<String>()) }
                SectionLabel("Controlar em casa?", Modifier.padding(top = 14.dp, bottom = 2.dp))
                Text(
                    if (others == 1) "Este item não é contado em casa. Controlar começa com o que compraste." else "Estes itens não são contados em casa. Controlar começa com o que compraste.",
                    color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp),
                )
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))) {
                    untracked.forEachIndexed { i, r ->
                        if (i > 0) HorizontalDivider(color = p.line)
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.item.name, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            if (r.item.id in chosen) Text("${r.bought} em casa ✓", color = p.ok, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 6.dp))
                            else androidx.compose.material3.TextButton(onClick = { chosen = chosen + r.item.id; vm.trackBought(r) }) { Text("Controlar") }
                        }
                    }
                }
            }
            androidx.compose.material3.TextButton(onClick = onReceipt, modifier = Modifier.padding(top = 4.dp)) {
                Text("Ler o talão para confirmar quantidades e preços")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("Desfazer", Modifier.weight(1f)) { vm.undoFinish() }
                PrimaryButton("Feito", modifier = Modifier.weight(1f)) { vm.closeFinished() }
            }
        }
    }
}

@Composable
private fun OutlineAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).border(1.5.dp, p.act, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = p.act, modifier = Modifier.size(20.dp))
        Text(label, color = p.act, fontWeight = FontWeight.Bold)
    }
}
