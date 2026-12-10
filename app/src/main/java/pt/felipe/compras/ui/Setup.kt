package pt.felipe.compras.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.felipe.compras.data.FirebaseSetup
import pt.felipe.compras.data.Invite

/** Where the setup guide lives: it explains how to make a Firebase project and the invite for this screen. */
const val SETUP_GUIDE = "https://github.com/felipefc10/compras/blob/main/SETUP-FIREBASE.md"

/**
 * First start: this phone has no Firebase project yet. It gets one from an invite, scanned or pasted: from
 * another phone (Definições, "Convidar outro telemóvel") or made by the setup guide for a new project.
 */
@Composable
fun SetupScreen(onReady: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun accept(raw: String) {
        val invite = Invite.find(raw)
        if (invite == null) { error = "Isto não é um convite da Compras. Um convite começa por COMPRAS: e vem inteiro."; return }
        runCatching {
            invite.list?.let { ctx.getSharedPreferences("compras", Context.MODE_PRIVATE).edit().putString("listId", it).commit() }
            FirebaseSetup.use(ctx, invite.firebase)
        }.onSuccess { onReady() }.onFailure { error = "Não foi possível ligar: ${it.message}" }
    }

    Box(Modifier.fillMaxSize().background(p.bg), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).background(p.ink))
            Text("COMPRAS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp, color = p.ink, modifier = Modifier.padding(top = 10.dp))
            Text(
                "Uma lista partilhada entre os vossos telemóveis. A lista fica numa base de dados Firebase gratuita: a tua, ou a de quem te convidar.",
                color = p.muted, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )
            SetupCard("Recebi um convite", "Lê o código QR em Definições no telemóvel de quem já usa a app, ou cola o convite (começa por COMPRAS:).") {
                PrimaryButton("Ler código QR", modifier = Modifier.fillMaxWidth()) { error = null; scanning = true }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it; error = null }, singleLine = true, placeholder = { Text("COMPRAS:…") }, colors = fieldColors(), modifier = Modifier.weight(1f))
                    PrimaryButton("Ligar", small = true, enabled = text.isNotBlank()) { accept(text) }
                }
            }
            SetupCard("Ainda não tenho base de dados", "Cria um projeto Firebase gratuito, só teu. O guia explica tudo, e o Claude pode segui-lo por ti. No fim dá-te um convite para colar aqui.") {
                PrimaryButton("Abrir o guia", modifier = Modifier.fillMaxWidth()) {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SETUP_GUIDE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            error?.let {
                Text(it, color = p.danger, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().background(p.danger.copy(alpha = 0.1f), RoundedCornerShape(10.dp)).padding(12.dp))
            }
        }
        if (scanning) QrScanner(onResult = { scanning = false; accept(it) }, onClose = { scanning = false })
    }
}

@Composable
private fun SetupCard(title: String, hint: String, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.padding(bottom = 14.dp).fillMaxWidth().background(p.surface, RoundedCornerShape(14.dp))
            .border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(16.dp),
    ) {
        SectionLabel(title)
        Text(hint, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp, bottom = 10.dp))
        content()
    }
}

/** A QR code for [text], black on white so any camera reads it, also in dark mode. */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val bitmap = remember(text) {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode(
            text, com.google.zxing.BarcodeFormat.QR_CODE, 0, 0, mapOf(com.google.zxing.EncodeHintType.MARGIN to 2),
        )
        val px = IntArray(m.width * m.height) { i -> if (m.get(i % m.width, i / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        android.graphics.Bitmap.createBitmap(px, m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Image(bitmap, "Código QR do convite", modifier.aspectRatio(1f).background(Color.White), filterQuality = FilterQuality.None)
}

/** "Convidar outro telemóvel": the invite as a QR code to scan, and as text to send. */
@Composable
fun InviteDialog(invite: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Convidar outro telemóvel") },
        text = {
            Column {
                Text("No outro telemóvel, instala a Compras e lê este código, ou envia-lhe o convite. Quem o tiver abre esta lista: envia-o só a quem confias.", fontSize = 14.sp)
                QrCode(invite, Modifier.padding(top = 12.dp).fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(
                    Intent.EXTRA_TEXT,
                    "Convite para a lista de compras. Instala a app Compras ($SETUP_GUIDE) e cola isto quando ela pedir um convite:\n\n$invite",
                )
                ctx.startActivity(Intent.createChooser(send, "Enviar convite").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Enviar convite") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Fechar") } },
    )
}
