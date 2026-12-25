package pt.felipe.compras.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import pt.felipe.compras.data.ListRepo
import pt.felipe.compras.data.Market
import pt.felipe.compras.data.Snapshot

@Composable
fun Onboarding(vm: AppViewModel) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize().background(p.bg), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp),
        ) {
            Spacer(Modifier.height(32.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).background(p.ink))
            Text("COMPRAS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 64.sp, color = p.ink, modifier = Modifier.padding(top = 10.dp))
            Text("Uma lista partilhada entre os vossos telemóveis, com os mercados e preços de cada item.", color = p.muted, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))

            OnboardCard("Primeiro telemóvel", "Cria a lista. Já vem com itens comuns para começar.") {
                PrimaryButton(if (busy == "create") "A criar…" else "Criar lista", enabled = busy == null, modifier = Modifier.fillMaxWidth()) {
                    busy = "create"; error = null
                    scope.launch {
                        vm.createList().onFailure { error = "Não foi possível criar a lista: ${it.message}"; busy = null }
                    }
                }
            }
            OnboardCard("Já existe uma lista", "No outro telemóvel, abre Definições para ver o código ou o convite.") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // An invite (COMPRAS:…) is case-sensitive; a list code is shown in capitals.
                    val isInvite = pt.felipe.compras.data.Invite.find(code) != null
                    OutlinedTextField(
                        code, { code = if (it.contains("COMPRAS:", ignoreCase = true)) it.trim() else it.uppercase() }, singleLine = true,
                        placeholder = { Text("XXXX-XXXX-XXXX") }, colors = fieldColors(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters), modifier = Modifier.weight(1f),
                    )
                    PrimaryButton(if (busy == "join") "A entrar…" else "Entrar", small = true, enabled = busy == null && (isInvite || ListRepo.parseCode(code).length == 12)) {
                        busy = "join"; error = null
                        scope.launch {
                            vm.joinList(code)
                                .onSuccess { found -> if (!found) { error = "Não existe nenhuma lista com este código."; busy = null } }
                                .onFailure { error = "Não foi possível entrar: ${it.message}"; busy = null }
                        }
                    }
                }
            }
            if (pt.felipe.compras.data.Account.available(LocalContext.current)) OnboardCard("A lista está na tua conta Google", "Se a lista foi partilhada com a tua conta, entra e ela abre sem código.") {
                GoogleButton(vm, enabled = busy == null) { error = it }
            }
            error?.let {
                Text(it, color = p.danger, modifier = Modifier.padding(top = 8.dp).fillMaxWidth().background(p.danger.copy(alpha = 0.1f), RoundedCornerShape(10.dp)).padding(12.dp))
            }
        }
    }
}

/** "Entrar com Google": Google's own account chooser. [onMessage] gets what happened, to show where toasts can't be. */
@Composable
fun GoogleButton(vm: AppViewModel, enabled: Boolean = true, onMessage: (String) -> Unit = { vm.say(it) }) {
    // Inside a sheet or dialog the context is a wrapper around the activity, not the activity itself.
    val activity = LocalContext.current.let { c ->
        generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is android.app.Activity } as? android.app.Activity
    }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    PrimaryButton(if (busy) "A entrar…" else "Entrar com Google", enabled = enabled && !busy && activity != null, modifier = Modifier.fillMaxWidth()) {
        busy = true
        scope.launch {
            vm.signInGoogle(activity!!)
                .onSuccess(onMessage)
                .onFailure { e -> if (e !is androidx.credentials.exceptions.GetCredentialCancellationException) onMessage("Não foi possível entrar com Google: ${e.message}") }
            busy = false
        }
    }
}

/** The list is protected and this phone's account isn't one of its accounts. */
@Composable
fun Locked(vm: AppViewModel) {
    val p = LocalPalette.current
    val account by vm.account.collectAsState()
    var note by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize().background(p.bg), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
            Spacer(Modifier.height(32.dp))
            Text("LISTA PROTEGIDA", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, color = p.ink)
            Text(
                if (account == null) "Esta lista só abre com as contas Google convidadas. Entra com a tua."
                else "A conta $account não está convidada para esta lista. Pede a quem a protegeu que te adicione em Definições.",
                color = p.muted, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
            )
            GoogleButton(vm) { note = it }
            note?.let { Text(it, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp)) }
            TextButton(onClick = { vm.leaveList() }, modifier = Modifier.padding(top = 8.dp)) { Text("Usar outra lista neste telemóvel") }
        }
    }
}

/** Who may open the list: sign in, protect it with your account, invite and remove accounts. */
@Composable
private fun Access(vm: AppViewModel, members: List<String>) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val account by vm.account.collectAsState()
    var invite by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<String?>(null) }
    removing?.let { m ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remover $m?") },
            text = { Text("Esta conta deixa de abrir a lista. Podes convidá-la outra vez.") },
            confirmButton = { TextButton(onClick = { removing = null; vm.removeMember(m) }) { Text("Remover", color = p.danger) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } },
        )
    }
    if (!pt.felipe.compras.data.Account.available(ctx) && account == null) return
    SectionLabel("Quem pode abrir a lista", Modifier.padding(top = 18.dp, bottom = 4.dp))
    val me = account
    if (me == null) {
        Text(
            if (members.isEmpty()) "Hoje, quem souber o código abre a lista. Entra com Google para a proteger: passa a abrir só com as contas que convidares."
            else "Lista protegida. Entra com a tua conta Google.",
            color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp),
        )
        GoogleButton(vm)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sessão: $me", color = p.ink, modifier = Modifier.weight(1f))
        TextButton(onClick = { vm.signOutGoogle() }) { Text("Sair") }
    }
    if (members.isEmpty()) {
        Text("Quem souber o código abre a lista. Ao proteger, só as contas convidadas a abrem: o outro telemóvel tem de entrar com uma conta que convides aqui.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 8.dp))
        PrimaryButton("Proteger com a minha conta", modifier = Modifier.fillMaxWidth()) { vm.addMember(me) }
        return
    }
    for (m in members) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (m == me) "$m (tu)" else m, color = p.ink, modifier = Modifier.weight(1f))
        if (m != me) TextButton(onClick = { removing = m }) { Text("Remover", color = p.danger) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
        OutlinedTextField(invite, { invite = it }, singleLine = true, placeholder = { Text("conta@gmail.com") }, colors = fieldColors(), modifier = Modifier.weight(1f))
        val ok = Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$""").matches(invite.trim())
        PrimaryButton("Convidar", small = true, enabled = ok) { vm.addMember(invite); invite = "" }
    }
    Text("Envia também o convite (“Convidar outro telemóvel”): a app pede-o ao abrir. Depois a pessoa toca em “Entrar com Google”.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun OnboardCard(title: String, hint: String, content: @Composable () -> Unit) {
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

private val PALETTE = listOf(0xFFE3262F, 0xFF2E9E44, 0xFF0F7A5A, 0xFF1F5FD1, 0xFFE07A10, 0xFF6B4BA8, 0xFFB8327A, 0xFF3A4A5C)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(vm: AppViewModel, snap: Snapshot, onClose: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val listId by vm.listId.collectAsState()
    var newMarket by remember { mutableStateOf("") }
    var confirmLeave by remember { mutableStateOf(false) }
    var confirmProject by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Market?>(null) }
    val markets = snap.meta.markets

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.surface) {
        Box {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("DEFINIÇÕES", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = p.ink)

            Access(vm, snap.meta.members)

            SectionLabel(if (snap.meta.members.isEmpty()) "Partilhar" else "Código da lista", Modifier.padding(top = 18.dp))
            Text(
                if (snap.meta.members.isEmpty()) "Noutro telemóvel ligado a esta base de dados, escreve este código em “Já existe uma lista”. Um telemóvel novo precisa do convite."
                else "Com a lista protegida, o código sozinho já não a abre.",
                color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 6.dp),
            )
            Row(
                Modifier.fillMaxWidth().background(p.bg, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ListRepo.formatCode(listId ?: ""), fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, letterSpacing = 2.sp, color = p.ink, modifier = Modifier.weight(1f))
                PrimaryButton("Copiar", small = true) {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Código da lista", ListRepo.formatCode(listId ?: "")))
                    vm.say("Código copiado")
                }
            }
            Text(
                if (snap.pendingWrites) "A guardar alterações… (sincroniza quando houver rede)" else if (snap.fromCache) "Sem rede: a usar a cópia guardada neste telemóvel." else "Sincronizado.",
                color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
            )
            PrimaryButton("Convidar outro telemóvel", modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { showInvite = true }
            TextButton(onClick = { confirmLeave = true }) { Text("Usar outra lista neste telemóvel") }

            SectionLabel("Mercados", Modifier.padding(top = 14.dp, bottom = 4.dp))
            for (m in markets) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(10.dp).background(Color(m.color), RoundedCornerShape(3.dp)))
                    Text(m.name + if (m.online) "  ·  preços automáticos" else "", color = p.ink, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        if (snap.items.any { m.id in it.markets }) confirmRemove = m else vm.saveMarkets(markets - m)
                    }) { Text("Remover", color = p.danger) }
                }
                HorizontalDivider(color = p.line)
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newMarket, { newMarket = it }, singleLine = true, placeholder = { Text("Novo mercado (ex.: Minipreço)") }, colors = fieldColors(), modifier = Modifier.weight(1f))
                PrimaryButton("Adicionar", small = true, enabled = newMarket.isNotBlank()) {
                    val name = newMarket.trim()
                    val base = pt.felipe.compras.data.nameKey(name).replace(" ", "")
                    val short = name.split(" ").filter { it.isNotBlank() }.joinToString("") { it.take(1) }.uppercase().let { if (it.length < 2) name.take(3).uppercase() else it.take(3) }
                    vm.saveMarkets(markets + Market("$base-${System.currentTimeMillis() % 100000}", name, short, PALETTE[markets.size % PALETTE.size], online = false))
                    newMarket = ""
                }
            }
            Text("Preços automáticos: Continente, Pingo Doce e Auchan. Nos outros, escreve o preço no item.", color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 10.dp))

            SectionLabel("Base de dados", Modifier.padding(top = 18.dp, bottom = 4.dp))
            Text("Projeto Firebase: ${pt.felipe.compras.data.FirebaseSetup.config?.projectId ?: "?"}", color = p.ink)
            Text("As listas ficam neste projeto, com a sua quota gratuita e as suas regras.", color = p.muted, fontSize = 13.sp)
            TextButton(onClick = { confirmProject = true }) { Text("Ligar a outra base de dados") }

            SectionLabel("Aplicação", Modifier.padding(top = 18.dp, bottom = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Versão ${pt.felipe.compras.BuildConfig.VERSION_NAME}", color = p.ink, modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.checkUpdate(manual = true) }) { Text("Procurar atualização") }
            }
            val updateNote by vm.updateNote.collectAsState()
            updateNote?.let { Text(it, color = p.muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 6.dp)) }
            UpdateBanner(vm)

            SectionLabel("Gastos por mês", Modifier.padding(top = 18.dp, bottom = 4.dp))
            Spending(snap.items, markets)

            SectionLabel("Talões", Modifier.padding(top = 18.dp, bottom = 4.dp))
            var recount by remember { mutableStateOf(0) }
            val saved = remember(recount) { pt.felipe.compras.data.ReceiptArchive.count(ctx) }
            val exported = remember(recount) { pt.felipe.compras.data.ReceiptArchive.exportedCount(ctx) }
            var confirmDelete by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (saved == 1) "1 talão guardado neste telemóvel" else "$saved talões guardados neste telemóvel",
                    color = p.ink, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { vm.exportReceipts { recount++ } }, enabled = saved > 0) { Text("Exportar") }
            }
            Text("Fotos, texto lido e as tuas correções, num ZIP para partilhar e melhorar a leitura.", color = p.muted, fontSize = 13.sp)
            if (exported > 0) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(if (exported == 1) "1 já exportado" else "$exported já exportados", color = p.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }) { Text("Apagar exportados", color = p.danger) }
            }
            if (confirmDelete) AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text(if (exported == 1) "Apagar 1 talão?" else "Apagar $exported talões?") },
                text = { Text("As fotos e o texto lido dos talões já exportados saem deste telemóvel, sem volta. Os preços e as compras que já registaste na lista ficam.") },
                confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteExportedReceipts { recount++ } }) { Text("Apagar", color = p.danger) } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
            )
        }
        ToastHost(vm, Modifier.align(Alignment.BottomCenter)) // messages behind this sheet would not be seen
        }
    }

    if (showInvite) vm.invite()?.let { InviteDialog(it) { showInvite = false } }
    if (confirmProject) AlertDialog(
        onDismissRequest = { confirmProject = false },
        title = { Text("Ligar a outra base de dados?") },
        text = { Text("A app reinicia e pede um convite. As listas desta base de dados ficam lá, para os outros telemóveis.") },
        confirmButton = { TextButton(onClick = { confirmProject = false; vm.leaveProject() }) { Text("Ligar a outra") } },
        dismissButton = { TextButton(onClick = { confirmProject = false }) { Text("Cancelar") } },
    )
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Usar outra lista?") },
        text = { Text("Este telemóvel deixa de mostrar esta lista. A lista continua guardada para os outros.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; onClose(); vm.leaveList() }) { Text("Usar outra lista") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") } },
    )
    confirmRemove?.let { m ->
        val used = snap.items.count { m.id in it.markets }
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remover ${m.name}?") },
            text = { Text("$used itens usam o ${m.name}.") },
            confirmButton = { TextButton(onClick = { vm.saveMarkets(markets - m); confirmRemove = null }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Cancelar") } },
        )
    }
}
