package app.necessityq.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.necessityq.domain.BarcodeConsensus
import app.necessityq.domain.Barcodes
import app.necessityq.ui.icons.Icons
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import kotlinx.coroutines.delay

/**
 * The app's own barcode scanner. Like a fingerprint reader, it does not answer on the first glimpse: the camera keeps
 * reading frames and a code is returned only after it was read the same way several times with a valid check digit
 * ([BarcodeConsensus]), so a read taken before the lens focused never comes back as a result. It always ends with an
 * answer: a confirmed code, the code typed by hand, or (no camera permission) Google's scanner instead.
 */
class ScanActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NecessityTheme(bright = true) {
                ScanScreen(
                    onCode = { code -> setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CODE, code)); finish() },
                    onFallback = { setResult(RESULT_FALLBACK); finish() },
                    onClose = { setResult(Activity.RESULT_CANCELED); finish() },
                )
            }
        }
    }

    /** Opens the scanner; the answer is a code, [Outcome.Fallback] (use Google's scanner) or null (closed). */
    class Contract : ActivityResultContract<Unit, Outcome?>() {
        override fun createIntent(context: Context, input: Unit) = Intent(context, ScanActivity::class.java)
        override fun parseResult(resultCode: Int, intent: Intent?): Outcome? = when (resultCode) {
            Activity.RESULT_OK -> intent?.getStringExtra(EXTRA_CODE)?.let { Outcome.Code(it) }
            RESULT_FALLBACK -> Outcome.Fallback
            else -> null
        }
    }

    sealed interface Outcome {
        data class Code(val value: String) : Outcome
        data object Fallback : Outcome
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val RESULT_FALLBACK = Activity.RESULT_FIRST_USER + 1

        /** After this long without a confirmed code, the screen offers to type the code. */
        const val HELP_AFTER_MILLIS = 8_000L

        /** After this long without a confirmed code, the window for typing it opens by itself. */
        const val TYPE_AFTER_MILLIS = 20_000L
    }
}

@Composable
private fun ScanScreen(onCode: (String) -> Unit, onFallback: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // without the camera the system scanner (which needs no permission) still gives an answer
        if (ok) granted = true else onFallback()
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    var progress by remember { mutableIntStateOf(0) }
    var target by remember { mutableIntStateOf(3) }
    var torch by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val finish by rememberUpdatedState<(String) -> Unit> { code ->
        if (!done) {
            done = true
            vibrate(context)
            onCode(code)
        }
    }
    LaunchedEffect(Unit) {
        delay(ScanActivity.HELP_AFTER_MILLIS)
        help = true
        // still nothing confirmed: the code is typed by hand, so the scan always ends with an answer
        delay(ScanActivity.TYPE_AFTER_MILLIS - ScanActivity.HELP_AFTER_MILLIS)
        if (!done) typing = true
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (granted) {
            CameraAnalysis(
                torch = torch,
                onProgress = { p, t -> progress = p; target = t },
                onConfirmed = { finish(it) },
            )
        }
        // the aiming frame
        Box(
            Modifier.align(Alignment.Center).fillMaxWidth(0.8f).height(160.dp)
                .border(3.dp, if (progress > 0) Color(0xFF4CAF50) else Color.White, RoundedCornerShape(16.dp)),
        )
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "סגירה", tint = Color.White) }
                Text("סריקת ברקוד", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { torch = !torch }) { Text(if (torch) "כיבוי פנס" else "פנס", color = Color.White) }
            }
            Column(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    when {
                        progress == 0 -> "מכוונים את הברקוד למסגרת ומחזיקים יציב"
                        else -> "מאמת את הברקוד… $progress/$target"
                    },
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                LinearProgressIndicator(
                    progress = { (progress.toFloat() / target).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (help) {
                    Text(
                        "לא נקרא עדיין? מרחיקים מעט את הטלפון, מדליקים פנס בתאורה חלשה, או מקלידים את המספר שמתחת לברקוד.",
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                }
                Button(onClick = { typing = true }) { Text("הקלדת הברקוד") }
            }
        }
    }

    if (typing) TypeCodeDialog(onDismiss = { typing = false }, onCode = { typing = false; finish(it) })
}

/** The code typed by hand: digits only, and a retail code must have a valid check digit. */
@Composable
private fun TypeCodeDialog(onDismiss: () -> Unit, onCode: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val digits = text.filter { it.isDigit() }
    val valid = Barcodes.normalize(digits) != null && Barcodes.hasValidCheckDigit(digits)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("הקלדת הברקוד") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("המספר שמודפס מתחת לפסים.")
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(14) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = digits.length >= 8 && !valid,
                    supportingText = { if (digits.length >= 8 && !valid) Text("נראה שיש ספרה שגויה. בודקים שוב את המספר.") },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onCode(digits) }, enabled = valid) { Text("חיפוש") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("ביטול") } },
    )
}

/** The camera preview, with every frame read by ML Kit and the reads counted until one code is confirmed. */
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
private fun CameraAnalysis(torch: Boolean, onProgress: (Int, Int) -> Unit, onConfirmed: (String) -> Unit) {
    val context = LocalContext.current
    val owner = context as ComponentActivity
    val progress by rememberUpdatedState(onProgress)
    val confirmed by rememberUpdatedState(onConfirmed)
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(Unit) {
        val consensus = BarcodeConsensus()
        val executor = Executors.newSingleThreadExecutor()
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                    Barcode.FORMAT_CODE_128, Barcode.FORMAT_ITF,
                )
                .build(),
        )
        val main = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        providerFuture.addListener({
            val p = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
            provider = p
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { frame ->
                val image = frame.image
                if (image == null) {
                    frame.close()
                    return@setAnalyzer
                }
                scanner.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                    .addOnSuccessListener(main) { codes ->
                        var code: String? = null
                        codes.mapNotNull { it.rawValue }.forEach { raw -> consensus.offer(raw)?.let { code = it } }
                        progress(consensus.progress, consensus.target)
                        code?.let(confirmed)
                    }
                    .addOnCompleteListener { frame.close() }
            }
            runCatching {
                p.unbindAll()
                camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            }
        }, main)
        onDispose {
            provider?.unbindAll()
            scanner.close()
            executor.shutdown()
        }
    }
    LaunchedEffect(camera, torch) { camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(torch) }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
}

private fun vibrate(context: Context) {
    runCatching {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        vibrator?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
