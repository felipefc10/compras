package pt.felipe.compras.ui

import android.content.Context
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Store
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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

/**
 * Reads the text of a receipt photo on the phone, one printed row per line (description and price joined).
 * The photo is turned the right way up first. When what was read doesn't add up to the receipt's own total,
 * it is read again in high contrast (faded print darkened, logos behind the text whitened) and the better read wins.
 */
suspend fun ocrRows(ctx: Context, uri: Uri): List<String> {
    val Default = kotlinx.coroutines.Dispatchers.Default
    val bmp = kotlinx.coroutines.withContext(Default) { pt.felipe.compras.data.Photos.upright(ctx, uri, 3200) }
        ?: return ocrRows(kotlinx.coroutines.withContext(Default) { InputImage.fromFilePath(ctx, uri) })
    try {
        val first = ocrRows(InputImage.fromBitmap(bmp, 0))
        val r1 = parseReceipt(first)
        if (addsUp(r1)) return first
        val sharp = kotlinx.coroutines.withContext(Default) { pt.felipe.compras.data.Photos.contrast(bmp) }
        val second = try { ocrRows(InputImage.fromBitmap(sharp, 0)) } finally { sharp.recycle() }
        val r2 = parseReceipt(second)
        return when {
            addsUp(r2) -> second
            r2.lines.size > r1.lines.size -> second
            else -> first
        }
    } finally { bmp.recycle() }
}

/** The read lines add up to what the receipt says was due. */
private fun addsUp(r: Receipt): Boolean {
    val due = r.subtotal ?: r.total ?: return false
    return r.lines.isNotEmpty() && kotlin.math.abs(r.lines.sumOf { it.price } - due) <= 0.02
}

suspend fun ocrRows(image: InputImage): List<String> {
    val text = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image).await()
    // Description and price are often separate blocks: regroup ML Kit's lines into printed rows. Rows run along
    // the text's own slant (a photo taken sideways or at an angle), so positions are measured along that slant.
    val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
        val c = l.cornerPoints?.takeIf { it.size == 4 } ?: return@mapNotNull null
        Triple(l, c, l.angle)
    }
    if (lines.isEmpty()) return emptyList()
    val angle = lines.map { it.third }.sorted()[lines.size / 2]
    val rad = Math.toRadians(angle.toDouble())
    val cos = kotlin.math.cos(rad)
    val sin = kotlin.math.sin(rad)
    class Placed(val text: String, val cx: Double, val cy: Double, val x: Double, val y: Double, val h: Double, val sin: Double, val cos: Double)
    val placed = lines.map { (l, c, a) ->
        val cx = c.sumOf { it.x }.toDouble() / 4
        val cy = c.sumOf { it.y }.toDouble() / 4
        // Corner 0 is the line's top-left and 3 its bottom-left, in the text's own direction.
        val h = kotlin.math.hypot((c[3].x - c[0].x).toDouble(), (c[3].y - c[0].y).toDouble())
        val r = Math.toRadians(a.toDouble())
        Placed(l.text, cx, cy, cx * cos + cy * sin, -cx * sin + cy * cos, h, kotlin.math.sin(r), kotlin.math.cos(r))
    }
    val h = placed.map { it.h }.sorted()[placed.size / 2].coerceAtLeast(8.0)
    // A photo in perspective slants differently across the paper, so a price is matched to the row whose first
    // line, followed along its own slant, passes through it. Lines are taken left to right: names start rows.
    val rows = mutableListOf<MutableList<Placed>>()
    for (l in placed.sortedBy { it.x }) {
        val best = rows.minByOrNull { r -> val a = r.first(); kotlin.math.abs(-(l.cx - a.cx) * a.sin + (l.cy - a.cy) * a.cos) }
        val off = best?.first()?.let { a -> kotlin.math.abs(-(l.cx - a.cx) * a.sin + (l.cy - a.cy) * a.cos) }
        if (best != null && off!! < h * 0.5 && best.none { kotlin.math.abs(it.x - l.x) < h }) best += l else rows += mutableListOf(l)
    }
    return rows.sortedBy { it.first().y }.map { r -> r.sortedBy { it.x }.joinToString("  ") { it.text } }}

/**
 * The printed rows of an invoice PDF (Pingo Doce, Intermarché, Continente…): its text when the PDF carries
 * readable text, otherwise each page drawn as an image and read with the on-phone text recognition.
 */
suspend fun pdfRows(ctx: Context, pdf: ByteArray): List<String> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    val text = runCatching { pt.felipe.compras.logic.PdfText.rows(pdf) }.getOrDefault(emptyList())
    if (parseReceipt(text).lines.isNotEmpty()) return@withContext text
    // Text hidden behind font encodings (or a scanned PDF): draw the pages and read them.
    val file = File(ctx.cacheDir, "receipts").apply { mkdirs() }.let { File(it, "fatura.pdf") }
    file.writeBytes(pdf)
    val out = mutableListOf<String>()
    android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        android.graphics.pdf.PdfRenderer(fd).use { r ->
            for (i in 0 until minOf(r.pageCount, 6)) r.openPage(i).use { page ->
                val w = 1600
                val h = (w.toFloat() * page.height / page.width).toInt().coerceAtMost(8000)
                val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                out += ocrRows(InputImage.fromBitmap(bmp, 0))
                bmp.recycle()
            }
        }
    }
    file.delete()
    out.ifEmpty { text }
}

/** Where to read a receipt from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptSourceSheet(onPhoto: () -> Unit, onImage: () -> Unit, onPdf: () -> Unit, onContinente: () -> Unit, onClose: () -> Unit) {
    val p = LocalPalette.current
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("LER TALÃO", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)
            Text("O que compraste entra em casa, sai da lista, e os preços pagos ficam guardados.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            SourceRow(Icons.Rounded.PhotoCamera, "Fotografar o talão", "Em papel, de qualquer loja") { onPhoto() }
            SourceRow(Icons.Rounded.PhotoLibrary, "Escolher imagem", "Uma foto ou captura de ecrã de um talão") { onImage() }
            SourceRow(Icons.Rounded.PictureAsPdf, "Fatura em PDF", "A fatura eletrónica do Pingo Doce, Intermarché ou outra loja") { onPdf() }
            SourceRow(Icons.Rounded.Store, "Talão do Cartão Continente", "Vai buscar sozinho o talão digital da última compra") { onContinente() }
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

/** Launchers for the camera, the image picker and the PDF picker, plus the reading. Calls [onText] / [onPdf] with the rows. */
class ReceiptInput(val takePhoto: () -> Unit, val pickImage: () -> Unit, val pickPdf: () -> Unit)

@Composable
fun rememberReceiptInput(onText: (List<String>, Uri) -> Unit, onPdf: (List<String>, ByteArray) -> Unit, onError: (String) -> Unit): ReceiptInput {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val photo = remember { File(ctx.cacheDir, "receipts").apply { mkdirs() }.let { File(it, "talao.jpg") } }
    val photoUri = remember { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", photo) }
    fun read(uri: Uri) = scope.launch {
        runCatching { ocrRows(ctx, uri) }.onSuccess { if (it.isEmpty()) onError("Não se leu texto. Tenta uma foto mais nítida e direita.") else onText(it, uri) }
            .onFailure { if (it !is kotlinx.coroutines.CancellationException) onError("Não foi possível ler a imagem.") }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) read(photoUri) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) read(uri) }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
                require(bytes.size < 15_000_000) { "too big" }
                bytes to pdfRows(ctx, bytes)
            }.onSuccess { (bytes, rows) -> if (rows.isEmpty()) onError("Este PDF não tem texto que se consiga ler.") else onPdf(rows, bytes) }
                .onFailure { onError("Não foi possível abrir o PDF.") }
        }
    }
    return remember { ReceiptInput({ camera.launch(photoUri) }, { picker.launch("image/*") }, { pdfPicker.launch(arrayOf("application/pdf")) }) }
}

/** One receipt line under review. */
private class Row(val text: String, itemId: String?, qty: Int, val price: Double, val weighed: Boolean, include: Boolean, val how: Match) {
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
        val open = pt.felipe.compras.logic.openPurchases(items, System.currentTimeMillis())
        matchReceipt(receipt, items, open).map { m -> Row(m.line.text, m.item?.id, m.line.qty, m.line.price, m.line.weighed, m.tick, m.how) }.toMutableStateList()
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
                    var counting by remember { mutableStateOf(false) }
                    if (counting) NumberDialog("Quantos?", item?.name ?: r.text, r.qty, 1..99, onDismiss = { counting = false }) { counting = false; r.qty = it; touch() }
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
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { counting = true }.padding(horizontal = 6.dp, vertical = 12.dp)
                                .semantics { contentDescription = "Quantidade ${r.qty}, tocar para mudar" })
                        Text(eur(r.price), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = p.ink, modifier = Modifier.width(78.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                    }
                    HorizontalDivider(color = p.line)
                }
            }
            val ready = rows.filter { it.include && it.itemId != null }
            val shop = market
            PrimaryButton(
                when {
                    ready.isEmpty() -> "Nada para aplicar"
                    shop == null -> "Escolhe a loja"
                    else -> "Aplicar ${ready.size} ${if (ready.size == 1) "linha" else "linhas"}"
                },
                enabled = ready.isNotEmpty() && shop != null, modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                // The price per pack changes with the packs: the line total doesn't.
                val applied = ready.map { AppViewModel.ReceiptApply(it.text, it.itemId!!, it.qty, it.price, it.weighed) }
                vm.applyReceipt(shop?.id, applied, pt.felipe.compras.logic.receiptKey(receipt), partial = ready.size < rows.size)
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
