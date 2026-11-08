package pt.felipe.compras.ui

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Store
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import pt.felipe.compras.data.Item
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.nameKey
import pt.felipe.compras.logic.Match
import pt.felipe.compras.logic.Receipt
import pt.felipe.compras.logic.eur
import pt.felipe.compras.logic.matchReceipt
import pt.felipe.compras.logic.parseReceipt
import java.io.File

/** Reads the text of a receipt photo on the phone, one printed row per line (description and price joined). */
suspend fun ocrRows(ctx: Context, uri: Uri): List<String> {
    val text = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromFilePath(ctx, uri)).await()
    // Description and price are often separate blocks: regroup ML Kit's lines into printed rows by height.
    val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { it to l.text } }
    if (lines.isEmpty()) return emptyList()
    val h = lines.map { it.first.height() }.sorted()[lines.size / 2].coerceAtLeast(8)
    val rows = mutableListOf<MutableList<Pair<android.graphics.Rect, String>>>()
    for (l in lines.sortedBy { it.first.centerY() }) {
        val row = rows.lastOrNull()
        if (row != null && kotlin.math.abs(row.first().first.centerY() - l.first.centerY()) < h * 0.6) row += l else rows += mutableListOf(l)
    }
    return rows.map { r -> r.sortedBy { it.first.left }.joinToString("  ") { it.second } }}

/** Where to read a receipt from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptSourceSheet(onPhoto: () -> Unit, onImage: () -> Unit, onContinente: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("LER TALÃO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text("O que compraste entra em casa, sai da lista, e os preços pagos ficam guardados.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            SourceRow(Icons.Rounded.PhotoCamera, "Fotografar o talão", "Em papel, de qualquer loja") { onPhoto() }
            SourceRow(Icons.Rounded.PhotoLibrary, "Escolher imagem", "Uma foto ou captura de ecrã de um talão") { onImage() }
            SourceRow(Icons.Rounded.Store, "Conta Continente", "Entra no site e abre a fatura da compra") { onContinente() }
        }
    }
}

@Composable
private fun SourceRow(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = p.act)
        Column(Modifier.weight(1f)) {
            Text(title, color = p.ink, fontWeight = FontWeight.Bold)
            Text(sub, color = p.muted, fontSize = 13.sp)
        }
    }
}

/** Launchers for the camera and the image picker, plus the text recognition. Calls [onText] with the receipt rows. */
class ReceiptInput(val takePhoto: () -> Unit, val pickImage: () -> Unit)

@Composable
fun rememberReceiptInput(onText: (List<String>, Uri) -> Unit, onError: (String) -> Unit): ReceiptInput {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val photo = remember { File(ctx.cacheDir, "receipts").apply { mkdirs() }.let { File(it, "talao.jpg") } }
    val photoUri = remember { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", photo) }
    fun read(uri: Uri) = scope.launch {
        runCatching { ocrRows(ctx, uri) }.onSuccess { if (it.isEmpty()) onError("Não se leu texto. Tenta uma foto mais nítida e direita.") else onText(it, uri) }
            .onFailure { onError("Não foi possível ler a imagem.") }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) read(photoUri) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) read(uri) }
    return remember { ReceiptInput({ camera.launch(photoUri) }, { picker.launch("image/*") }) }
}

/** One receipt line under review. */
private class Row(val text: String, itemId: String?, qty: Int, val unitPrice: Double, val price: Double, include: Boolean, val how: Match) {
    var itemId by mutableStateOf(itemId)
    var qty by mutableStateOf(qty)
    var include by mutableStateOf(include)
}

/**
 * Review a read receipt. Learned names are ticked; guesses are ticked but marked "parece"; unknown lines ask
 * which item they are (or can be skipped). Nothing changes until "Aplicar".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptReviewSheet(vm: AppViewModel, receipt: Receipt, items: List<Item>, markets: List<Market>, onClose: (applied: List<AppViewModel.ReceiptApply>) -> Unit) {
    val p = LocalPalette.current
    val rows = remember(receipt) {
        matchReceipt(receipt, items).map { m -> Row(m.line.text, m.item?.id, m.line.qty, m.line.unitPrice, m.line.price, m.how != Match.NONE, m.how) }.toMutableStateList()
    }
    var market by remember { mutableStateOf(markets.firstOrNull { it.id == receipt.store }) }
    var choosing by remember { mutableStateOf<Int?>(null) }
    var pickMarket by remember { mutableStateOf(false) }
    val byId = items.associateBy { it.id }
    fun touch() {}

    ModalBottomSheet(onDismissRequest = { onClose(emptyList()) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("TALÃO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Loja: ", color = p.muted, fontSize = 14.sp)
                    Text((market?.name ?: "escolher") + " ▾", color = p.act, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { pickMarket = true }.padding(4.dp))
                    Spacer(Modifier.weight(1f))
                    Text(listOfNotNull("${receipt.lines.size} linhas", receipt.total?.let { eur(it) }).joinToString(" · "), color = p.muted, fontSize = 14.sp)
                }
                val unknown = rows.count { it.itemId == null && it.include }
                Text(
                    if (rows.isEmpty()) "Não se encontraram produtos. Tenta outra foto, com o talão inteiro e direito."
                    else "Confirma os itens. Toca num item para mudar. “Parece” = adivinhado pelo nome." + if (unknown > 0) " $unknown por escolher." else "",
                    color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
            }
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(rows, key = { i, _ -> i }) { i, r ->
                    val item = r.itemId?.let(byId::get)
                    Row(
                        Modifier.fillMaxWidth().background(if (!r.include) p.bg else Color.Transparent).padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.size(48.dp).clickable(role = Role.Checkbox) { r.include = !r.include; touch() }
                                .semantics { contentDescription = (if (r.include) "Ignorar " else "Incluir ") + r.text },
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(24.dp).background(if (r.include) p.ok else Color.Transparent, RoundedCornerShape(6.dp)).border(2.dp, if (r.include) p.ok else p.line, RoundedCornerShape(6.dp)),
                            ) { if (r.include) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                        Column(Modifier.weight(1f).clickable { choosing = i }.padding(vertical = 4.dp)) {
                            Text(r.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(item?.name ?: "Escolher item", color = if (item == null) p.warn else p.ink, fontWeight = FontWeight.Bold)
                                if (item != null && r.how == Match.GUESS) Text("parece", color = p.warn, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.border(1.dp, p.warn, CircleShape).padding(horizontal = 6.dp))
                            }
                        }
                        Text("${r.qty}×", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = p.ink,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { r.qty = if (r.qty >= 9) 1 else r.qty + 1; touch() }.padding(6.dp)
                                .semantics { contentDescription = "Quantidade ${r.qty}, tocar para mudar" })
                        Text(eur(r.price), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = p.ink, modifier = Modifier.width(78.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                    HorizontalDivider(color = p.line)
                }
            }
            val ready = rows.filter { it.include && it.itemId != null }
            PrimaryButton(
                if (ready.isEmpty()) "Nada para aplicar" else "Aplicar ${ready.size} ${if (ready.size == 1) "linha" else "linhas"}",
                enabled = ready.isNotEmpty(), modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                val applied = ready.map { AppViewModel.ReceiptApply(it.text, it.itemId!!, it.qty, it.unitPrice) }
                vm.applyReceipt(market?.id, applied)
                onClose(applied)
            }
        }
    }

    choosing?.let { i ->
        ChooseItemDialog(rows[i].text, items, onCreate = vm::createFromReceipt, onDismiss = { choosing = null }) { picked ->
            when (picked) {
                null -> rows[i].include = false
                else -> { rows[i].itemId = picked; rows[i].include = true }
            }
            choosing = null; touch()
        }
    }
    if (pickMarket) AlertDialog(
        onDismissRequest = { pickMarket = false },
        title = { Text("De que loja é o talão?") },
        text = {
            Column { for (m in markets) Text(m.name, color = p.ink, modifier = Modifier.fillMaxWidth().clickable { market = m; pickMarket = false }.padding(vertical = 12.dp)) }
        },
        confirmButton = { TextButton(onClick = { pickMarket = false }) { Text("Fechar") } },
    )
}

/** Which item is this receipt line? Search, pick, create one, or skip the line (null). */
@Composable
private fun ChooseItemDialog(text: String, items: List<Item>, onCreate: (String) -> String, onDismiss: () -> Unit, onPick: (String?) -> Unit) {
    val p = LocalPalette.current
    var q by remember { mutableStateOf("") }
    val words = nameKey(text).split(" ").filter { it.length >= 3 }
    val list = remember(q, items) {
        val k = nameKey(q)
        if (k.isNotEmpty()) items.filter { k.split(" ").all { w -> it.nameKey.contains(w) } }.take(8)
        else items.sortedByDescending { it.nameKey.split(" ").count { w -> words.any { x -> w.startsWith(x) || x.startsWith(w) } } }.take(8)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text, fontFamily = FontFamily.Monospace, fontSize = 15.sp) },
        text = {
            Column {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Procurar item") }, colors = fieldColors(), modifier = Modifier.fillMaxWidth())
                for (it in list) Text(it.name, color = p.ink, fontWeight = FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().clickable { onPick(it.id) }.padding(vertical = 11.dp).semantics { contentDescription = "Escolher ${it.name}" })
                if (q.isNotBlank()) TextButton(onClick = { onPick(onCreate(q)) }) { Text("Criar item “${q.trim()}”") }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(null) }) { Text("Ignorar linha") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/**
 * The Continente site inside the app. You sign in yourself on Continente's own page (the app never sees the
 * password; the site's session cookie stays in this phone's WebView), open the purchase's invoice, and tap Importar.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
/** [onText] returns a message to show when the page isn't a receipt (null = accepted). */
fun StoreAccountWeb(start: String, title: String, onText: (List<String>) -> String?, onClose: () -> Unit) {
    val p = LocalPalette.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }
    Column(Modifier.fillMaxSize().zIndex(10f).background(p.surface).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = p.ink) }
            Column(Modifier.weight(1f)) {
                Text(title, color = p.ink, fontWeight = FontWeight.Bold)
                Text(problem ?: "Entra na tua conta e abre a fatura da compra", color = if (problem != null) p.warn else p.muted, fontSize = 12.sp, fontWeight = if (problem != null) FontWeight.Bold else FontWeight.Normal)
            }
            PrimaryButton("Importar", small = true) {
                web?.evaluateJavascript("(function(){return document.body.innerText})()") { raw ->
                    val txt = runCatching { kotlinx.serialization.json.Json.decodeFromString<String>(raw) }.getOrDefault("")
                    problem = onText(txt.lines())
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        HorizontalDivider(color = p.line)
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    webViewClient = WebViewClient()
                    loadUrl(start)
                    web = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

