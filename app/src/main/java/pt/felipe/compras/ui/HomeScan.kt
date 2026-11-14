package pt.felipe.compras.ui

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

/**
 * "Arrumar compras": the camera stays open and every scan is +1 at home, with a beep and a buzz.
 * Unknown barcodes are collected and linked once, at the end ([onFinish] gets them with their counts).
 */
@Composable
fun PutAwayScanner(vm: AppViewModel, items: List<Item>, onFinish: (Map<String, Int>) -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val tally = remember { PutAway() }
    var version by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(flash) { if (flash != null) { delay(1600); flash = null } }
    val byId = items.associateBy { it.id }

    BarcodeScanner(
        title = "Arrumar compras",
        continuous = true,
        onClose = { onFinish(tally.unknown.toMap()) },
        onResult = { ean ->
            if (tally.accept(ean, System.currentTimeMillis())) {
                val hit = pt.felipe.compras.logic.findByEan(items, ean, null)?.first
                if (hit != null) {
                    val n = tally.stored(hit.id)
                    val now = items.firstOrNull { it.id == hit.id } ?: hit
                    flash = if (vm.putAway(now, n)) { tally.markAdded(hit.id); "+1 ${hit.name}" to true }
                    else "✓ ${hit.name} · já contado nas compras" to true
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                } else {
                    tally.unknownScan(ean)
                    flash = "Código novo · liga no fim" to false
                    tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
                    view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                }
                version++
            }
        },
    ) {
        @Suppress("UNUSED_EXPRESSION") version // recompose on each scan
        flash?.let { (msg, ok) ->
            Text(
                msg, color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (ok) p.ok else p.warn).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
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
 * The last one can be taken back. Unknown barcodes are collected and linked once, at the end ([onFinish]).
 */
@Composable
fun UseUpScanner(vm: AppViewModel, items: List<Item>, onFinish: (Map<String, Int>) -> Unit) {
    val p = LocalPalette.current
    val view = LocalView.current
    val tally = remember { PutAway() } // same camera-bounce rule: one pack in view is one scan
    val used = remember { linkedMapOf<String, Int>() } // item id -> packs used in this session
    var version by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var last by remember { mutableStateOf<Pair<String, AppViewModel.Used>?>(null) } // item id + how to undo it
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    LaunchedEffect(flash) { if (flash != null) { delay(2500); flash = null; last = null } }
    val byId = items.associateBy { it.id }
    val total = used.values.sum() + tally.unknown.values.sum()

    BarcodeScanner(
        title = "Gastei",
        continuous = true,
        onClose = { onFinish(tally.unknown.toMap()) },
        onResult = { ean ->
            if (tally.accept(ean, System.currentTimeMillis())) {
                val hit = pt.felipe.compras.logic.findByEan(items, ean, null)?.first
                if (hit != null) {
                    val now = items.firstOrNull { it.id == hit.id } ?: hit
                    val u = vm.usedOne(now, quiet = true)
                    used[hit.id] = (used[hit.id] ?: 0) + 1
                    last = hit.id to u
                    flash = "−1 ${hit.name} · ${u.left} em casa" + (if (u.toList) " · vai para a lista" else "") to true
                    tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                } else {
                    tally.unknownScan(ean)
                    last = null
                    flash = "Código novo · liga no fim" to false
                    tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
                    view.performHapticFeedback(HapticFeedbackConstants.REJECT)
                }
                version++
            }
        },
    ) {
        @Suppress("UNUSED_EXPRESSION") version // recompose on each scan
        flash?.let { (msg, ok) ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (ok) p.ok else p.warn).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                last?.let { (id, u) ->
                    Text(
                        "Desfazer", color = Color.White, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) {
                            u.undo()
                            used[id]?.let { n -> if (n > 1) used[id] = n - 1 else used.remove(id) }
                            last = null; flash = null; version++
                        }.padding(horizontal = 14.dp, vertical = 13.dp),
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("GASTOS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Color.White, modifier = Modifier.weight(1f))
                Text("$total lidos", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
            }
            if (total == 0) Text("Lê cada produto que acabou ou abriste. Cada leitura conta −1 em casa.", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            for ((id, n) in used.entries.toList().takeLast(4)) Row(Modifier.padding(top = 4.dp)) {
                Text(byId[id]?.name ?: "?", color = Color.White, modifier = Modifier.weight(1f))
                Text("−$n", color = p.warn, fontWeight = FontWeight.Bold)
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
