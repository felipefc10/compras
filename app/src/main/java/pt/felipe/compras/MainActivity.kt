package pt.felipe.compras

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import pt.felipe.compras.ui.AppViewModel
import pt.felipe.compras.ui.ComprasTheme
import pt.felipe.compras.ui.Display
import pt.felipe.compras.ui.ListScreen
import pt.felipe.compras.ui.LocalPalette
import pt.felipe.compras.ui.Onboarding
import pt.felipe.compras.ui.Locked
import pt.felipe.compras.ui.SetupScreen
import pt.felipe.compras.data.FirebaseSetup
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && FirebaseSetup.ready) takeShared(intent)
        setContent {
            ComprasTheme {
                // No Firebase project on this phone yet: only the setup screen, and nothing touches Firebase.
                var ready by remember { mutableStateOf(FirebaseSetup.ready) }
                if (!ready) { SetupScreen(onReady = { ready = true }); return@ComprasTheme }
                val listId by vm.listId.collectAsState()
                val snap by vm.snap.collectAsState()
                val locked by vm.locked.collectAsState()
                when {
                    listId == null -> Onboarding(vm)
                    locked -> Locked(vm)
                    snap == null -> Box(Modifier.fillMaxSize().background(LocalPalette.current.bg), contentAlignment = Alignment.Center) {
                        Text("COMPRAS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, modifier = Modifier.alpha(0.25f))
                        val openError by vm.openError.collectAsState()
                        openError?.let { Text(it, color = LocalPalette.current.muted, fontSize = 15.sp, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(24.dp)) }
                    }
                    else -> ListScreen(vm, snap!!)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (FirebaseSetup.ready) takeShared(intent)
    }

    /** A receipt shared to the app (PDF or photo): read it now, while the app may still open it. */
    private fun takeShared(intent: android.content.Intent?) {
        intent ?: return
        val uri: android.net.Uri = when (intent.action) {
            android.content.Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)
            android.content.Intent.ACTION_VIEW -> intent.data
            else -> null
        } ?: return
        val type = intent.type ?: contentResolver.getType(uri) ?: ""
        setIntent(android.content.Intent(intent).setAction(android.content.Intent.ACTION_MAIN)) // not again on rotation
        // Read off the main thread: a large PDF from another app can take a moment.
        lifecycleScope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() }
            if (bytes == null || bytes.size > 15_000_000) { vm.say("Não foi possível abrir o ficheiro partilhado."); return@launch }
            vm.shareReceipt(bytes, isPdf = type.contains("pdf") || bytes.take(4).toByteArray().decodeToString() == "%PDF")
        }
    }
}
