package pt.felipe.compras.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.PutAway

/** A barcode nothing is linked to yet: say which item it is (or make a new one). Remembered from then on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkHomeSheet(vm: AppViewModel, ean: String, count: Int, items: List<Item>, onLinked: (Item?) -> Unit) {
    val p = LocalPalette.current
    var product by remember { mutableStateOf<Product?>(null) }
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(ean) { product = vm.lookupHome(ean).second; looked = true }
    var query by remember { mutableStateOf("") }
    // A new item gets the generic name ("Queijo emmental"), so the next brand of it joins the same item.
    var newName by remember(product) { mutableStateOf(product?.let { pt.felipe.compras.logic.genericName(it.name, it.brand) } ?: "") }
    val same = remember(items, product) { product?.let { pt.felipe.compras.logic.likelySameItem(items, it.name, it.brand) } }
    val words = pt.felipe.compras.logic.coreWords(product?.name ?: "", product?.brand ?: "").toSet()
    val candidates = remember(items, query, words, same) {
        val k = nameKey(query)
        val pool = if (k.isNotEmpty()) items.filter { k.split(" ").all { w -> it.nameKey.contains(w) } } else items.filter { it.stock != null || it.onList }
        pool.filter { it.id != same?.id }
            .sortedWith(compareByDescending<Item> { pt.felipe.compras.logic.coreWords(it.name).count { w -> w in words } }.thenByDescending { it.stock != null }).take(8)
    }
    var sent by remember { mutableStateOf(false) } // one answer per code, however fast the taps
    fun link(item: Item) { if (sent) return; sent = true; vm.linkEan(item, ean); vm.assignMarkets(item.id, ean, product); onLinked(item) }

    ModalBottomSheet(onDismissRequest = { onLinked(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("CÓDIGO NOVO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text(if (count > 1) "Lido $count vezes. É qual item?" else "É qual item? Da próxima vez basta ler.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
            when {
                product != null -> ProductCard(product!!)
                !looked -> Text("A procurar o produto…", color = p.muted, fontSize = 14.sp)
                else -> Text("Código $ean — as lojas não o conhecem.", color = p.muted, fontSize = 14.sp)
            }
            same?.let { s ->
                // Another brand of something you already have: one tap, and it counts in the same stock.
                Column(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(p.ok.copy(alpha = 0.12f))
                        .border(1.5.dp, p.ok, RoundedCornerShape(14.dp)).clickable(role = Role.Button) { link(s) }.padding(14.dp)
                        .semantics { contentDescription = "É ${s.name}, outra marca. Ligar." },
                ) {
                    Text("É ${s.name}?", color = p.ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        "Outra marca, a mesma coisa: conta no mesmo stock" + (s.stock?.let { " (tens $it)" } ?: "") + ". Toca para ligar.",
                        color = p.muted, fontSize = 14.sp,
                    )
                }
            }
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(if (same != null) "Ou outro dos teus itens" else "Procurar nos teus itens") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
            for (it in candidates) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).clickable { link(it) }.padding(horizontal = 8.dp)
                        .semantics { contentDescription = "Ligar a ${it.name}" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(it.name, color = p.ink, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(if (it.stock != null) "em casa: ${it.stock}" else if (it.onList) "na lista" else "", color = p.muted, fontSize = 13.sp)
                }
                HorizontalDivider(color = p.line)
            }
            if (candidates.isEmpty()) Text("Nenhum item parecido.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
            androidx.compose.material3.TextButton(onClick = { onLinked(null) }) { Text("Ignorar este código") }
            SectionLabel("Ou é um item novo", Modifier.padding(top = 18.dp, bottom = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it }, singleLine = true, label = { Text("Nome do item") }, colors = fieldColors(), modifier = Modifier.weight(1f))
                PrimaryButton("Criar", small = true, enabled = newName.isNotBlank()) {
                    if (sent) return@PrimaryButton
                    sent = true
                    val id = vm.createFromScan(newName, ean)
                    vm.assignMarkets(id, ean, product)
                    onLinked(Item(id = id, name = newName.trim(), nameKey = nameKey(newName), stock = 0, eans = listOf(ean)))
                }
            }
        }
    }
}

/** The last thing read at home and what it did. [itemId] = null for a code nobody knows yet. */
private data class LastRead(val itemId: String?, val text: String)

/**
 * The last read, over the camera controls. It stays until the next one, and its − n + sets how many packs it
 * stands for: six cartons of milk are one read and five taps, and a wrong read is taken back with −.
 */
@Composable
private fun LastReadBar(last: LastRead, name: String, n: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
            .background(if (last.itemId != null) p.ok else p.warn).heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(last.text, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        if (last.itemId != null) TapStepper(n, name, onMinus, onPlus)
    }
}

/** − n + where each tap is one pack, recorded one at a time. */
@Composable
private fun TapStepper(n: Int, label: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.height(48.dp).clip(RoundedCornerShape(10.dp)).background(p.surface), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun tap(sign: String, what: String, onClick: () -> Unit) = Box(
            Modifier.size(44.dp, 48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "$what $label" },
            contentAlignment = Alignment.Center,
        ) { Text(sign, color = p.act, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        tap("−", "Menos", onMinus)
        Text("$n", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = p.ink, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(32.dp))
        tap("+", "Mais", onPlus)
    }
}

/**
 * "Arrumar compras": the camera stays open and every scan is +1 at home, with a beep and a buzz.
 * Unknown barcodes are collected and linked once, at the end ([onFinish] gets them with their counts).
 */
@Composable
fun PutAwayScanner(vm: AppViewModel, items: List<Item>, onFinish: (Map<String, Int>) -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val tally = remember { PutAway() }
    val undos = remember { mutableMapOf<String, ArrayDeque<AppViewModel.PutBack>>() } // item id -> how to take back each pack
    var version by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<LastRead?>(null) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    val byId = items.associateBy { it.id }

    fun store(itemId: String) {
        val now = vm.item(itemId) ?: return
        val put = vm.putAway(now, tally.stored(itemId))
        if (put.added) tally.markAdded(itemId)
        undos.getOrPut(itemId) { ArrayDeque() }.addLast(put)
        last = LastRead(itemId, now.name + if (put.added) "" else " · já contado nas compras")
        version++
    }
    fun takeBack(itemId: String) {
        val put = undos[itemId]?.removeLastOrNull() ?: return
        put.undo()
        tally.takeBack(itemId, put.added)
        last = if ((tally.known[itemId] ?: 0) > 0) LastRead(itemId, byId[itemId]?.name.orEmpty()) else null
        version++
    }

    BarcodeScanner(
        title = "Arrumar compras",
        continuous = true,
        onClose = { onFinish(tally.unknown.toMap()) },
        onResult = { ean ->
            if (tally.accept(ean, System.currentTimeMillis())) {
                val hit = pt.felipe.compras.logic.findByEan(items, ean, null)?.first
                if (hit != null) {
                    store(hit.id)
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                } else {
                    tally.unknownScan(ean)
                    last = LastRead(null, "Código novo · dizes o que é no fim")
                    tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
                    view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                    version++
                }
            }
        },
    ) {
        @Suppress("UNUSED_EXPRESSION") version // recompose on each scan
        last?.let { l -> LastReadBar(l, byId[l.itemId]?.name.orEmpty(), tally.known[l.itemId] ?: 0, onMinus = { l.itemId?.let(::takeBack) }, onPlus = { l.itemId?.let(::store) }) }
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("ARRUMADOS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Color.White, modifier = Modifier.weight(1f))
                Text("${tally.total} lidos", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            }
            if (tally.total == 0) Text("Lê cada produto ao arrumar. Cada leitura conta +1 em casa.", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            for ((id, n) in tally.known.entries.toList().takeLast(4)) Row(Modifier.padding(top = 4.dp)) {
                Text(byId[id]?.name ?: "?", color = Color.White, modifier = Modifier.weight(1f))
                val add = tally.added[id] ?: 0
                Text(listOfNotNull("+$add".takeIf { add > 0 }, "✓${n - add}".takeIf { n > add }).joinToString(" · "), color = p.ok, fontWeight = FontWeight.Bold)
            }
            if (tally.unknown.isNotEmpty()) Text(
                "${tally.unknown.values.sum()} por ligar no fim", color = p.tag, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Box(Modifier.padding(top = 10.dp)) {
                PrimaryButton(if (tally.total == 0) "Fechar" else "Terminar · ${tally.total} lidos", modifier = Modifier.fillMaxWidth()) { onFinish(tally.unknown.toMap()) }
            }
        }
    }
}

/**
 * "Gastei": the camera stays open and every scan is one pack used up (−1 at home), with a beep and a buzz.
 * The last one stays with its count, to change or take back. Unknown barcodes are linked once, at the end ([onFinish]).
 */
@Composable
fun UseUpScanner(vm: AppViewModel, items: List<Item>, onFinish: (Map<String, Int>) -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val tally = remember { PutAway() } // same camera-bounce rule: one pack in view is one scan
    val used = remember { linkedMapOf<String, ArrayDeque<AppViewModel.Used>>() } // item id -> each pack used in this session
    var version by remember { mutableIntStateOf(0) }
    var last by remember { mutableStateOf<LastRead?>(null) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    val byId = items.associateBy { it.id }

    fun use(itemId: String) {
        val now = vm.item(itemId) ?: return
        val u = vm.usedOne(now, quiet = true)
        used.getOrPut(itemId) { ArrayDeque() }.addLast(u)
        last = LastRead(itemId, "${now.name} · ${u.left} em casa" + if (u.toList) " · vai para a lista" else "")
        version++
    }
    fun takeBack(itemId: String) {
        val all = used[itemId] ?: return
        val u = all.removeLastOrNull() ?: return
        u.undo()
        if (all.isEmpty()) used.remove(itemId)
        last = all.lastOrNull()?.let { LastRead(itemId, "${byId[itemId]?.name.orEmpty()} · ${it.left} em casa") }
        version++
    }

    BarcodeScanner(
        title = "Gastei · tira de casa",
        continuous = true,
        onClose = { onFinish(tally.unknown.toMap()) },
        onResult = { ean ->
            if (tally.accept(ean, System.currentTimeMillis())) {
                val hit = pt.felipe.compras.logic.findByEan(items, ean, null)?.first
                if (hit != null) {
                    use(hit.id)
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                } else {
                    tally.unknownScan(ean)
                    last = LastRead(null, "Código novo · dizes o que é no fim")
                    tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
                    view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                    version++
                }
            }
        },
    ) {
        @Suppress("UNUSED_EXPRESSION") version // recompose on each scan
        val total = used.values.sumOf { it.size } + tally.unknown.values.sum()
        last?.let { l -> LastReadBar(l, byId[l.itemId]?.name.orEmpty(), used[l.itemId]?.size ?: 0, onMinus = { l.itemId?.let(::takeBack) }, onPlus = { l.itemId?.let(::use) }) }
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GASTOS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Color.White, modifier = Modifier.weight(1f))
                Text("$total lidos", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            }
            if (total == 0) Text("Lê cada produto que acabou ou abriste. Cada leitura conta −1 em casa.", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            for ((id, all) in used.entries.toList().takeLast(4)) Row(Modifier.padding(top = 4.dp)) {
                Text(byId[id]?.name ?: "?", color = Color.White, modifier = Modifier.weight(1f))
                Text("−${all.size}", color = p.warn, fontWeight = FontWeight.Bold)
            }
            if (tally.unknown.isNotEmpty()) Text(
                "${tally.unknown.values.sum()} por ligar no fim", color = p.tag, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Box(Modifier.padding(top = 10.dp)) {
                PrimaryButton(if (total == 0) "Fechar" else "Terminar · $total lidos", modifier = Modifier.fillMaxWidth()) { onFinish(tally.unknown.toMap()) }
            }
        }
    }
}
