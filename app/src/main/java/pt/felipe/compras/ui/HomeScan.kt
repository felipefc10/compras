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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Product
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.HomeAction
import pt.felipe.compras.logic.PutAway
import pt.felipe.compras.logic.countAfter
import pt.felipe.compras.logic.defaultHomeAction

/**
 * A scan at home: one sheet, three outcomes, the likely one preselected. If you don't touch it,
 * it confirms itself after 3 s, so finishing a bottle is scan-and-walk-away. Undo stays in the toast.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScanSheet(vm: AppViewModel, item: Item, product: Product?, onClose: () -> Unit) {
    val p = LocalPalette.current
    var action by remember { mutableStateOf(defaultHomeAction(item)) }
    var touched by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    fun confirm() { vm.homeAction(item, action); onClose() }
    LaunchedEffect(touched) {
        if (touched) return@LaunchedEffect
        val steps = 30
        for (i in 1..steps) { delay(100); progress = i / steps.toFloat() }
        confirm()
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text(item.name.uppercase(), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text(
                listOfNotNull(product?.name?.takeIf { it != item.name }, if (item.stock == null) "ainda não controlado em casa" else "em casa: ${item.stock}").joinToString(" · "),
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in HomeAction.entries) {
                    val on = a == action
                    val enabled = a != HomeAction.USED || (item.stock ?: 0) > 0
                    val sub = when (a) {
                        HomeAction.TO_LIST -> if (item.onList) "já está" else "comprar"
                        else -> "fica ${countAfter(item, a)}"
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f).heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (on) p.act else Color.Transparent).border(1.5.dp, if (on) p.act else p.line, RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled, role = Role.RadioButton) { action = a; touched = true }
                            .padding(vertical = 10.dp, horizontal = 4.dp)
                            .semantics { contentDescription = label(a) },
                    ) {
                        Text(label(a), fontWeight = FontWeight.Bold, color = if (on) p.actInk else if (enabled) p.ink else p.line, textAlign = TextAlign.Center)
                        Text(sub, fontSize = 12.sp, color = if (on) p.actInk.copy(alpha = 0.85f) else p.muted)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (!touched) {
                LinearProgressIndicator(progress = { progress }, color = p.act, trackColor = p.line, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)))
                Text("Confirma sozinho. Toca numa opção para escolher outra.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            }
            PrimaryButton("Confirmar · ${label(action)}", modifier = Modifier.fillMaxWidth()) { confirm() }
        }
    }
}

private fun label(a: HomeAction) = when (a) {
    HomeAction.USED -> "Gastei"
    HomeAction.STORED -> "Arrumei"
    HomeAction.TO_LIST -> "Lista"
}

/** A barcode nothing is linked to yet: say which item it is (or make a new one). Remembered from then on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkHomeSheet(vm: AppViewModel, ean: String, count: Int, items: List<Item>, onLinked: (Item?) -> Unit) {
    val p = LocalPalette.current
    var product by remember { mutableStateOf<Product?>(null) }
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(ean) { product = vm.lookupHome(ean).second; looked = true }
    var query by remember { mutableStateOf("") }
    var newName by remember(product) { mutableStateOf(product?.name ?: "") }
    val words = nameKey(product?.name ?: "").split(" ").filter { it.length > 2 }.toSet()
    val candidates = remember(items, query, words) {
        val k = nameKey(query)
        val pool = if (k.isNotEmpty()) items.filter { k.split(" ").all { w -> it.nameKey.contains(w) } } else items.filter { it.stock != null || it.onList }
        pool.sortedWith(compareByDescending<Item> { it.nameKey.split(" ").count { w -> w in words } }.thenByDescending { it.stock != null }).take(8)
    }
    fun link(item: Item) { vm.linkEan(item, ean); onLinked(item) }

    ModalBottomSheet(onDismissRequest = { onLinked(null) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("CÓDIGO NOVO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text(if (count > 1) "Lido $count vezes. É qual item?" else "É qual item? Da próxima vez basta ler.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 10.dp))
            when {
                product != null -> ProductCard(product!!)
                !looked -> Text("A procurar o produto…", color = p.muted, fontSize = 14.sp)
                else -> Text("Código $ean — as lojas não o conhecem.", color = p.muted, fontSize = 14.sp)
            }
            OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Procurar nos teus itens") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp))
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
                    val id = vm.createFromScan(newName, ean)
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
                    vm.storeQuietly(hit.id)
                    tally.stored(hit.id)
                    flash = "+1 ${hit.name} · agora ${(hit.stock ?: 0) + tally.known.getValue(hit.id)}" to true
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
                Text("+$n", color = p.ok, fontWeight = FontWeight.Bold)
            }
            if (tally.unknown.isNotEmpty()) Text(
                "${tally.unknown.values.sum()} por ligar no fim", color = p.tag, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Box(Modifier.padding(top = 10.dp)) {
                PrimaryButton(if (tally.total == 0) "Fechar" else "Terminar · ${tally.total} arrumados", modifier = Modifier.fillMaxWidth()) { onFinish(tally.unknown.toMap()) }
            }
        }
    }
}
