package com.dragolabs.able.feature.tools.barcode

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCard
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import java.io.File
import java.util.concurrent.Executors

/**
 * Codes and cards (QR-001, QR-002, WALLET-001; ideas from Atharok Barcode Scanner, GPL-3.0, and
 * the light part of OSS Card Wallet, MIT): scan with the camera or from an image, create codes,
 * and keep loyalty cards to show at the till. Offline; CAMERA is asked only when the camera opens.
 */
@Composable
fun BarcodeRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BarcodeStore(context) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ScanResult?>(null) }
    var notFound by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<ScanResult>().apply { addAll(store.history()) } }
    val cards = remember { mutableStateListOf<WalletCard>().apply { addAll(store.cards()) } }
    var editing by remember { mutableStateOf<WalletCard?>(null) }
    var shown by remember { mutableStateOf<WalletCard?>(null) }
    var deleting by remember { mutableStateOf<WalletCard?>(null) }
    var importFailed by remember { mutableStateOf(false) }

    fun onScanned(r: ScanResult) {
        result = r; notFound = false; scanning = false
        history.removeAll { it.text == r.text }; history.add(0, r); store.saveHistory(history)
    }
    fun saveCard(card: WalletCard) {
        val i = cards.indexOfFirst { it.id == card.id }
        if (i >= 0) cards[i] = card else cards.add(card)
        store.saveCards(cards); editing = null; tab = 2
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { scanning = it }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) decodeImage(context, uri)?.let(::onScanned) ?: run { notFound = true }
    }
    val passPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) parsePkpass(context, uri)?.let { importFailed = false; editing = it } ?: run { importFailed = true }
    }
    fun openCamera() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
        else permission.launch(Manifest.permission.CAMERA)
    }

    val title = stringResource(R.string.tools_barcode_title)
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        actions = { HelpButton(title = title, text = stringResource(R.string.barcode_help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                ToolTabs(
                    tabs = listOf(
                        ToolTab(stringResource(R.string.barcode_tab_scan), Icons.Rounded.QrCodeScanner),
                        ToolTab(stringResource(R.string.barcode_tab_create), Icons.Rounded.QrCode2),
                        ToolTab(stringResource(R.string.barcode_tab_cards), Icons.Rounded.CreditCard),
                    ),
                    selected = tab,
                    onSelect = { tab = it; if (it != 0) scanning = false },
                )
                when (tab) {
                    0 -> ScanTab(
                        scanning = scanning,
                        result = result,
                        notFound = notFound,
                        history = history,
                        onCamera = { if (scanning) scanning = false else openCamera() },
                        onImage = { imagePicker.launch(arrayOf("image/*")) },
                        onScanned = ::onScanned,
                        onSelect = { result = it },
                        onSaveCard = { r -> editing = WalletCard(System.currentTimeMillis(), "", r.text, r.format.takeIf { it in CodeFormats } ?: "CODE_128") },
                        onClearHistory = { history.clear(); store.saveHistory(history) },
                    )
                    1 -> CreateTab()
                    else -> CardsTab(
                        cards = cards,
                        importFailed = importFailed,
                        onAdd = { editing = WalletCard(System.currentTimeMillis(), "", "", "CODE_128") },
                        onScan = { tab = 0; openCamera() },
                        onImport = { passPicker.launch(arrayOf("*/*")) },
                        onShow = { shown = it },
                        onEdit = { editing = it },
                        onDelete = { deleting = it },
                    )
                }
            }
        }
    }
    editing?.let { CardEditor(it, onSave = ::saveCard, onDismiss = { editing = null }) }
    shown?.let { CardDialog(it) { shown = null } }
    deleting?.let { card ->
        ConfirmationDialog(
            title = stringResource(R.string.barcode_card_delete_title),
            message = stringResource(R.string.barcode_card_delete_message, card.name),
            confirmLabel = stringResource(R.string.barcode_delete),
            onConfirm = { cards.remove(card); store.saveCards(cards); deleting = null },
            onDismiss = { deleting = null },
            destructive = true,
            icon = Icons.Rounded.Delete,
        )
    }
}

@Composable
private fun ScanTab(
    scanning: Boolean,
    result: ScanResult?,
    notFound: Boolean,
    history: List<ScanResult>,
    onCamera: () -> Unit,
    onImage: () -> Unit,
    onScanned: (ScanResult) -> Unit,
    onSelect: (ScanResult) -> Unit,
    onSaveCard: (ScanResult) -> Unit,
    onClearHistory: () -> Unit,
) {
    val context = LocalContext.current
    AbleCard(title = stringResource(R.string.barcode_scan_title), icon = Icons.Rounded.QrCodeScanner, style = AbleCardStyle.Outlined) {
        if (scanning) CameraScanner(onScanned)
        AbleButtonFlow {
            AbleButton(onClick = onCamera) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null)
                Text(stringResource(if (scanning) R.string.barcode_camera_stop else R.string.barcode_camera), Modifier.padding(start = AbleSpacing.sm))
            }
            AbleOutlinedButton(onClick = onImage) {
                Icon(Icons.Rounded.Image, contentDescription = null)
                Text(stringResource(R.string.barcode_from_image), Modifier.padding(start = AbleSpacing.sm))
            }
        }
        if (notFound) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_not_found))
    }
    result?.let { r ->
        val kind = classify(r.text)
        AbleCard(title = stringResource(R.string.barcode_result), icon = Icons.Rounded.QrCode2, style = AbleCardStyle.Tonal) {
            StatusPill(text = "${formatLabel(r.format)} · ${stringResource(kind.labelRes())}", level = StatusLevel.INFO)
            Text(r.text, style = MaterialTheme.typography.bodyLarge)
            if (kind == ScanKind.URL) ToolNote(stringResource(R.string.barcode_url_warning))
            AbleButtonFlow {
                if (kind != ScanKind.TEXT && kind != ScanKind.WIFI) {
                    AbleButton(onClick = {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.text)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null)
                        Text(stringResource(R.string.barcode_open), Modifier.padding(start = AbleSpacing.sm))
                    }
                }
                AbleOutlinedButton(onClick = { copy(context, r.text) }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    Text(stringResource(R.string.barcode_copy), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = { onSaveCard(r) }) {
                    Icon(Icons.Rounded.AddCard, contentDescription = null)
                    Text(stringResource(R.string.barcode_save_card), Modifier.padding(start = AbleSpacing.sm))
                }
            }
        }
    }
    if (history.isNotEmpty()) {
        AbleCard(
            title = stringResource(R.string.barcode_history),
            icon = Icons.Rounded.History,
            style = AbleCardStyle.Outlined,
            trailing = { AbleTextButton(onClick = onClearHistory) { Text(stringResource(R.string.barcode_clear)) } },
        ) {
            ListGroup {
                history.take(10).forEach { h ->
                    item { shape ->
                        ActionRow(
                            title = h.text.lines().first().take(80),
                            supportingText = "${formatLabel(h.format)} · ${stringResource(classify(h.text).labelRes())}",
                            shape = shape,
                            showChevron = false,
                            onClick = { onSelect(h) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateTab() {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var format by rememberSaveable { mutableStateOf("QR_CODE") }
    val matrix = remember(text, format) { if (text.isBlank()) null else encodeBarcode(text, format) }
    AbleCard(title = stringResource(R.string.barcode_create_title), icon = Icons.Rounded.QrCode2, style = AbleCardStyle.Outlined) {
        OutlinedTextField(text, { text = it }, label = { Text(stringResource(R.string.barcode_content)) }, modifier = Modifier.fillMaxWidth())
        FormatChips(format) { format = it }
        when {
            text.isBlank() -> ToolNote(stringResource(R.string.barcode_create_hint))
            matrix == null -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_invalid))
            else -> {
                CodeImage(matrix)
                AbleButtonFlow {
                    AbleButton(onClick = { share(context, matrix) }) {
                        Icon(Icons.Rounded.Share, contentDescription = null)
                        Text(stringResource(R.string.barcode_share), Modifier.padding(start = AbleSpacing.sm))
                    }
                }
            }
        }
    }
}

@Composable
private fun CardsTab(
    cards: List<WalletCard>,
    importFailed: Boolean,
    onAdd: () -> Unit,
    onScan: () -> Unit,
    onImport: () -> Unit,
    onShow: (WalletCard) -> Unit,
    onEdit: (WalletCard) -> Unit,
    onDelete: (WalletCard) -> Unit,
) {
    AbleButtonFlow {
        AbleButton(onClick = onScan) {
            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
            Text(stringResource(R.string.barcode_card_scan), Modifier.padding(start = AbleSpacing.sm))
        }
        AbleOutlinedButton(onClick = onAdd) { Text(stringResource(R.string.barcode_card_add)) }
        AbleOutlinedButton(onClick = onImport) { Text(stringResource(R.string.barcode_card_import)) }
    }
    if (importFailed) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_import_failed))
    if (cards.isEmpty()) {
        EmptyState(icon = Icons.Rounded.CreditCard, title = stringResource(R.string.barcode_cards_empty_title), message = stringResource(R.string.barcode_cards_empty_message))
        return
    }
    ListGroup {
        cards.forEach { c ->
            item { shape ->
                ActionRow(
                    title = c.name,
                    supportingText = formatLabel(c.format) + " · " + c.code,
                    icon = Icons.Rounded.CreditCard,
                    shape = shape,
                    showChevron = false,
                    trailing = {
                        IconButton(onClick = { onDelete(c) }) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.barcode_delete)) }
                    },
                    onClick = { onShow(c) },
                )
            }
        }
    }
    ToolNote(stringResource(R.string.barcode_cards_note))
}

@Composable
private fun FormatChips(selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        CodeFormats.forEach { f -> AbleFilterChip(selected = selected == f, onClick = { onSelect(f) }, label = { Text(formatLabel(f)) }) }
    }
}

/** The code on a white tile (dark modules on light background are what scanners expect). */
@Composable
private fun CodeImage(matrix: BitMatrix, modifier: Modifier = Modifier) {
    Surface(color = Color.White, shape = MaterialTheme.shapes.large, modifier = modifier.fillMaxWidth()) {
        val square = matrix.width == matrix.height
        Canvas(
            Modifier
                .padding(AbleSpacing.lg)
                .then(if (square) Modifier.widthIn(max = 280.dp) else Modifier)
                .fillMaxWidth()
                .aspectRatio(if (square) 1f else (matrix.width.toFloat() / matrix.height).coerceAtLeast(2.5f)),
        ) {
            val cw = size.width / matrix.width
            val ch = size.height / matrix.height
            for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cw, y * ch), Size(cw + 0.5f, ch + 0.5f))
            }
        }
    }
}

@Composable
private fun CardEditor(card: WalletCard, onSave: (WalletCard) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(card.name) }
    var code by remember { mutableStateOf(card.code) }
    var format by remember { mutableStateOf(card.format) }
    val valid = name.isNotBlank() && code.isNotBlank() && encodeBarcode(code.trim(), format) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CreditCard, contentDescription = null) },
        title = { Text(stringResource(R.string.barcode_card_editor)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.barcode_card_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.barcode_card_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FormatChips(format) { format = it }
                if (code.isNotBlank() && encodeBarcode(code.trim(), format) == null) {
                    Text(stringResource(R.string.barcode_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { AbleButton(onClick = { onSave(card.copy(name = name.trim(), code = code.trim(), format = format)) }, enabled = valid) { Text(stringResource(R.string.barcode_card_save)) } },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.barcode_cancel)) } },
    )
}

/** Shows a card's code with the screen at full brightness (restored when closed). */
@Composable
private fun CardDialog(card: WalletCard, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val previous = window?.attributes?.screenBrightness ?: -1f
        window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        onDispose { window?.attributes = window?.attributes?.apply { screenBrightness = previous } }
    }
    val matrix = remember(card) { encodeBarcode(card.code, card.format) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(card.name) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                if (matrix != null) CodeImage(matrix)
                Text(card.code, style = MaterialTheme.typography.titleMedium)
            }
        },
        confirmButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.barcode_close)) } },
    )
}

@Composable
private fun CameraScanner(onResult: (ScanResult) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { MultiFormatReader() }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    DisposableEffect(Unit) { onDispose { provider?.unbindAll(); executor.shutdown() } }
    AndroidView(
        modifier = Modifier.fillMaxWidth().height(260.dp).clip(MaterialTheme.shapes.large),
        factory = { ctx ->
            PreviewView(ctx).also { view ->
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    val p = future.get().also { provider = it }
                    val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                    val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                    analysis.setAnalyzer(executor) { image ->
                        try {
                            val plane = image.planes[0]
                            val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
                            // The row stride can be wider than the image: ZXing reads the padded rows.
                            val source = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
                            val r = runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))) }.getOrNull()
                            reader.reset()
                            if (r != null) ContextCompat.getMainExecutor(ctx).execute { onResult(ScanResult(r.text, r.barcodeFormat.name)) }
                        } finally {
                            image.close()
                        }
                    }
                    runCatching { p.unbindAll(); p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis) }
                }, ContextCompat.getMainExecutor(ctx))
            }
        },
    )
}

private fun ScanKind.labelRes(): Int = when (this) {
    ScanKind.URL -> R.string.barcode_kind_url
    ScanKind.WIFI -> R.string.barcode_kind_wifi
    ScanKind.GEO -> R.string.barcode_kind_geo
    ScanKind.EMAIL -> R.string.barcode_kind_email
    ScanKind.PHONE -> R.string.barcode_kind_phone
    ScanKind.TEXT -> R.string.barcode_kind_text
}

private fun copy(context: Context, text: String) =
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Able", text))

private fun share(context: Context, matrix: BitMatrix) {
    runCatching {
        val dir = File(context.cacheDir, "codes").apply { mkdirs() }
        val file = File(dir, "able-code.png")
        file.outputStream().use { matrix.toBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
