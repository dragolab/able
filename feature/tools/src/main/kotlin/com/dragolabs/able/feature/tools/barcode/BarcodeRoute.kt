package com.dragolabs.able.feature.tools.barcode

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.wallet.encodeBarcode
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import org.json.JSONArray

/** QR-001/QR-002: offline scanner (camera or image) and generator, with a local history. */
internal enum class ScanKind { URL, WIFI, GEO, EMAIL, PHONE, TEXT }

internal fun classify(text: String): ScanKind = when {
    text.startsWith("http://", true) || text.startsWith("https://", true) -> ScanKind.URL
    text.startsWith("WIFI:", true) -> ScanKind.WIFI
    text.startsWith("geo:", true) -> ScanKind.GEO
    text.startsWith("mailto:", true) -> ScanKind.EMAIL
    text.startsWith("tel:", true) -> ScanKind.PHONE
    else -> ScanKind.TEXT
}

private const val PREFS = "able_barcode"
private fun loadHistory(c: Context): List<String> = runCatching {
    val a = JSONArray(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("h", "[]"))
    (0 until a.length()).map { a.getString(it) }
}.getOrDefault(emptyList())
private fun saveHistory(c: Context, l: List<String>) {
    c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("h", JSONArray(l.take(50)).toString()).apply()
}

private fun decodeBitmap(context: Context, uri: Uri): String? = runCatching {
    val bmp = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
    val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
    MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
        .decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px)))).text
}.getOrNull()

@Composable
fun BarcodeRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var notFound by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<String>().apply { addAll(loadHistory(context)) } }
    var genText by remember { mutableStateOf("") }
    var genFormat by remember { mutableStateOf("QR_CODE") }

    fun onResult(text: String) {
        result = text; notFound = false; scanning = false
        history.remove(text); history.add(0, text); saveHistory(context, history)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> scanning = granted }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) decodeBitmap(context, uri)?.let(::onResult) ?: run { notFound = true }
    }
    fun copy(t: String) = context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Able", t))

    AbleDetailScaffold(title = stringResource(R.string.tools_barcode_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    AbleFilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text(stringResource(R.string.barcode_scan)) })
                    AbleFilterChip(selected = tab == 1, onClick = { tab = 1; scanning = false }, label = { Text(stringResource(R.string.barcode_generate)) })
                }
                if (tab == 0) {
                    AbleCard(title = stringResource(R.string.barcode_scan), icon = Icons.Rounded.QrCodeScanner) {
                        if (scanning) CameraScanner(onResult = ::onResult)
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            AbleButton(onClick = {
                                if (scanning) scanning = false
                                else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
                                else permission.launch(Manifest.permission.CAMERA)
                            }) { Text(stringResource(if (scanning) R.string.barcode_stop else R.string.barcode_camera)) }
                            AbleOutlinedButton(onClick = { picker.launch(arrayOf("image/*")) }) { Text(stringResource(R.string.barcode_image)) }
                        }
                        if (notFound) Text(stringResource(R.string.barcode_none), color = MaterialTheme.colorScheme.error)
                    }
                    result?.let { text ->
                        val kind = classify(text)
                        AbleCard(title = stringResource(R.string.barcode_result), subtitle = kind.name) {
                            Text(text)
                            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                                AbleOutlinedButton(onClick = { copy(text) }) { Text(stringResource(R.string.barcode_copy)) }
                                if (kind == ScanKind.URL || kind == ScanKind.GEO || kind == ScanKind.EMAIL || kind == ScanKind.PHONE) {
                                    AbleOutlinedButton(onClick = {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    }) { Text(stringResource(R.string.barcode_open)) }
                                }
                            }
                            if (kind == ScanKind.URL) Text(stringResource(R.string.barcode_url_warning), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (history.isNotEmpty()) {
                        AbleCard(title = stringResource(R.string.barcode_history)) {
                            history.take(20).forEach { h -> AbleTextButton(onClick = { result = h }) { Text(h, maxLines = 1) } }
                            AbleTextButton(onClick = { history.clear(); saveHistory(context, history) }) { Text(stringResource(R.string.barcode_clear)) }
                        }
                    }
                } else {
                    AbleCard(title = stringResource(R.string.barcode_generate), icon = Icons.Rounded.QrCodeScanner) {
                        OutlinedTextField(genText, { genText = it }, label = { Text(stringResource(R.string.barcode_content)) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            listOf("QR_CODE", "CODE_128", "EAN_13", "PDF_417", "DATA_MATRIX").forEach { f ->
                                AbleFilterChip(selected = genFormat == f, onClick = { genFormat = f }, label = { Text(f.replace('_', ' ')) })
                            }
                        }
                        val m = remember(genText, genFormat) { if (genText.isBlank()) null else encodeBarcode(genText, genFormat) }
                        if (genText.isNotBlank() && m == null) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.wallet_invalid_code))
                        if (m != null) {
                            Canvas(Modifier.fillMaxWidth().aspectRatio(m.width.toFloat() / m.height.coerceAtLeast(1))) {
                                drawRect(Color.White)
                                val cw = size.width / m.width; val ch = size.height / m.height
                                for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) drawRect(Color.Black, Offset(x * cw, y * ch), Size(cw + 0.5f, ch + 0.5f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraScanner(onResult: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { MultiFormatReader() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(280.dp),
        factory = { ctx ->
            PreviewView(ctx).also { view ->
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    val provider = future.get()
                    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(executor) { image ->
                        try {
                            val plane = image.planes[0]
                            val buf = plane.buffer
                            val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                            // Row stride can exceed the width: let ZXing read the padded rows.
                            val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
                            val text = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text }.getOrNull()
                            reader.reset()
                            if (text != null) ContextCompat.getMainExecutor(ctx).execute { onResult(text) }
                        } finally { image.close() }
                    }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                    }
                }, ContextCompat.getMainExecutor(ctx))
            }
        },
        onRelease = { runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() } },
    )
}
