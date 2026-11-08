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

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ComprasTheme {
                val listId by vm.listId.collectAsState()
                val snap by vm.snap.collectAsState()
                when {
                    listId == null -> Onboarding(vm)
                    snap == null -> Box(Modifier.fillMaxSize().background(LocalPalette.current.bg), contentAlignment = Alignment.Center) {
                        Text("COMPRAS", fontFamily = Display, fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, modifier = Modifier.alpha(0.25f))
                    }
                    else -> ListScreen(vm, snap!!)
                }
            }
        }
    }
}
