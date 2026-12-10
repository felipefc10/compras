package pt.felipe.compras.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import android.util.Size
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import pt.felipe.compras.logic.SteadyRead
import pt.felipe.compras.logic.validBarcode
import java.util.concurrent.Executors

/** Full-screen camera that returns the first product barcode it reads (EAN-13/8, UPC). The number can also be typed. */
@Composable
fun BarcodeScanner(
    onResult: (String) -> Unit, onClose: () -> Unit,
    title: String = "Aponta ao código de barras",
    /** Keep the camera open and report every new code (put-away mode). */
    continuous: Boolean = false,
    /** Shown above the manual-entry field (e.g. the put-away tally). */
    extra: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {},
) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; denied = !ok }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val done by rememberUpdatedState(onResult)
    var typed by remember { mutableStateOf("") }

    // Drawn as a full-screen layer in the app window (a camera preview stays black inside a separate dialog window).
    BackHandler(onBack = onClose)
    run {
        Box(Modifier.fillMaxSize().zIndex(10f).background(Color.Black).pointerInput(Unit) { detectTapGestures { } }.imePadding()) {
            if (granted) CameraPreview(continuous) { code -> done(code) }
            else Text(
                if (denied) "Sem acesso à câmara. Permite a câmara nas definições do Android, ou escreve o número em baixo." else "A pedir acesso à câmara…",
                color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
            // Aim frame
            if (granted) Box(
                Modifier.align(Alignment.Center).fillMaxWidth(0.8f).height(170.dp)
                    .border(3.dp, Color(0xFFFFD43B), RoundedCornerShape(16.dp)),
            )
            Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = Color.White) }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.6f))
                    .navigationBarsPadding().padding(16.dp),
            ) {
                extra()
                Text("Ou escreve o número do código", color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        typed, { typed = it.filter(Char::isDigit).take(14) }, singleLine = true, placeholder = { Text("5601234567890") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { if (typed.length >= 8) { done(typed); if (continuous) typed = "" } }),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedBorderColor = Color(0xFFFFD43B), unfocusedBorderColor = Color.White.copy(alpha = 0.5f), cursorColor = Color.White),
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryButton("Usar", small = true, enabled = typed.length >= 8) { done(typed); if (continuous) typed = "" }
                }
            }
        }
    }
}

@Composable
fun CameraPreview(continuous: Boolean, qr: Boolean = false, onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(onCode)
    val previewView = remember { PreviewView(ctx).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE // TextureView: SurfaceView stays black inside a dialog
    } }
    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            if (qr) BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
            else BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E).build(),
        )
        var reported = false
        val steady = SteadyRead() // only a number read the same way several frames running counts (no blurry misreads)
        var disposed = false // closed before the camera was ready: don't switch it on afterwards
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        providerFuture.addListener({
            if (disposed) return@addListener
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            // The default 640x480 leaves a bar one or two pixels wide: a little blur then reads as a believable wrong digit.
            val sharp = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
            ).build()
            val analysis = ImageAnalysis.Builder().setResolutionSelector(sharp)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null || reported) { proxy.close(); return@setAnalyzer }
                val turned = proxy.imageInfo.rotationDegrees % 180 != 0
                val w = if (turned) proxy.height else proxy.width
                val h = if (turned) proxy.width else proxy.height
                scanner.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                    .addOnSuccessListener { codes ->
                        // A QR code checks itself: the first one read is the answer.
                        if (qr) {
                            val v = codes.firstNotNullOfOrNull { it.rawValue } ?: return@addOnSuccessListener
                            if (!reported && !disposed) { reported = true; ContextCompat.getMainExecutor(ctx).execute { latest(v) } }
                            return@addOnSuccessListener
                        }
                        val code = codes.firstNotNullOfOrNull { b ->
                            val v = b.rawValue ?: return@firstNotNullOfOrNull null
                            // A code cut by the frame's edge can decode as a shorter valid one: skip it.
                            val box = b.boundingBox
                            val cut = box != null && (box.left <= 2 || box.top <= 2 || box.right >= w - 2 || box.bottom >= h - 2)
                            v.takeIf { it.length >= 8 && !cut && validBarcode(it, b.format == Barcode.FORMAT_UPC_E) }
                        } ?: return@addOnSuccessListener
                        val settled = steady.offer(code, System.currentTimeMillis())
                        if (settled != null && !reported && !disposed) {
                            if (!continuous) reported = true
                            ContextCompat.getMainExecutor(ctx).execute { latest(settled) }
                        }
                    }
                    .addOnCompleteListener { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                val camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                // Phone cameras can't focus closer than ~10 cm; a 2x zoom lets the code fill the frame from further away.
                val max = camera.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f
                camera.cameraControl.setZoomRatio(minOf(2f, max))
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            disposed = true
            if (providerFuture.isDone) runCatching { providerFuture.get().unbindAll() }
            scanner.close()
            executor.shutdown()
        }
    }
    AndroidView({ previewView }, Modifier.fillMaxSize())
}

/** Full-screen camera that returns the text of the first QR code it reads (a Compras invite). */
@Composable
fun QrScanner(onResult: (String) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; denied = !ok }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    val done by rememberUpdatedState(onResult)
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().zIndex(10f).background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        if (granted) CameraPreview(continuous = false, qr = true) { done(it) }
        else Text(
            if (denied) "Sem acesso à câmara. Permite a câmara nas definições do Android, ou cola o convite." else "A pedir acesso à câmara…",
            color = Color.White, modifier = Modifier.align(Alignment.Center).padding(32.dp),
        )
        if (granted) Box(Modifier.align(Alignment.Center).fillMaxWidth(0.7f).aspectRatio(1f).border(3.dp, Color(0xFFFFD43B), RoundedCornerShape(16.dp)))
        Row(Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Aponta ao código QR do convite", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
            IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Fechar", tint = Color.White) }
        }
    }
}
