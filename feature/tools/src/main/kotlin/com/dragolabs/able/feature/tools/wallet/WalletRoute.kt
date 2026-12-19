package com.dragolabs.able.feature.tools.wallet

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/** WALLET-001: loyalty cards stored on the device only. Light version: no OCR, no cloud. */
data class WalletCard(val id: Long, val name: String, val code: String, val format: String)

val WalletFormats = listOf("QR_CODE", "CODE_128", "EAN_13", "PDF_417")

private const val PREFS = "able_wallet"

private fun load(context: Context): List<WalletCard> = runCatching {
    val arr = JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cards", "[]"))
    (0 until arr.length()).map {
        val o = arr.getJSONObject(it)
        WalletCard(o.getLong("id"), o.getString("name"), o.getString("code"), o.getString("format"))
    }
}.getOrDefault(emptyList())

private fun save(context: Context, cards: List<WalletCard>) {
    val arr = JSONArray()
    cards.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("code", it.code).put("format", it.format)) }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("cards", arr.toString()).apply()
}

/** Encodes [code] or returns null when the content is invalid for [format] (for example a wrong EAN length). */
internal fun encodeBarcode(code: String, format: String): BitMatrix? = runCatching {
    val f = BarcodeFormat.valueOf(format)
    val w = if (f == BarcodeFormat.QR_CODE) 0 else 400
    MultiFormatWriter().encode(code, f, w, 0)
}.getOrNull()

/** Reads the first barcode of an Apple Wallet `.pkpass` (a ZIP with pass.json); null if none. */
internal fun parsePkpass(context: Context, uri: Uri): WalletCard? = runCatching {
    context.contentResolver.openInputStream(uri)!!.use { raw ->
        ZipInputStream(raw).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: return@use null
                if (e.name != "pass.json") continue
                val o = JSONObject(zip.readBytes().decodeToString())
                val b = o.optJSONObject("barcode") ?: o.optJSONArray("barcodes")?.optJSONObject(0) ?: return@use null
                val fmt = when (b.optString("format")) {
                    "PKBarcodeFormatQR" -> "QR_CODE"
                    "PKBarcodeFormatPDF417" -> "PDF_417"
                    "PKBarcodeFormatCode128" -> "CODE_128"
                    else -> "QR_CODE"
                }
                val name = o.optString("organizationName").ifBlank { o.optString("description", "Pass") }
                return@use WalletCard(System.currentTimeMillis(), name, b.getString("message"), fmt)
            }
            @Suppress("UNREACHABLE_CODE") null
        }
    }
}.getOrNull()

@Composable
fun WalletRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val cards = remember { mutableStateListOf<WalletCard>().apply { addAll(load(context)) } }
    var shown by remember { mutableStateOf<WalletCard?>(null) }
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var format by remember { mutableStateOf(WalletFormats.first()) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(R.string.wallet_invalid_code)
    val importFailed = stringResource(R.string.wallet_import_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val card = parsePkpass(context, uri)
        if (card == null) error = importFailed else { cards.add(card); save(context, cards); error = null }
    }

    AbleDetailScaffold(title = stringResource(R.string.tools_wallet_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.wallet_local_title), message = stringResource(R.string.wallet_local_message))
                AbleCard(title = stringResource(R.string.wallet_add), icon = Icons.Rounded.CreditCard) {
                    OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.wallet_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(code, { code = it }, label = { Text(stringResource(R.string.wallet_code)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                        WalletFormats.forEach { f ->
                            AbleFilterChip(selected = format == f, onClick = { format = f }, label = { Text(f.replace('_', ' ')) })
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                        AbleButton(onClick = {
                            if (name.isBlank() || code.isBlank() || encodeBarcode(code.trim(), format) == null) {
                                error = invalid
                            } else {
                                cards.add(WalletCard(System.currentTimeMillis(), name.trim(), code.trim(), format))
                                save(context, cards); name = ""; code = ""; error = null
                            }
                        }) { Text(stringResource(R.string.wallet_save)) }
                        AbleOutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.wallet_import_pkpass)) }
                    }
                }
                if (cards.isEmpty()) {
                    Text(stringResource(R.string.wallet_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                cards.forEach { c ->
                    AbleCard(title = c.name, subtitle = c.format.replace('_', ' '), icon = Icons.Rounded.CreditCard, onClick = { shown = c }) {
                        Row {
                            AbleTextButton(onClick = { cards.remove(c); save(context, cards) }) { Text(stringResource(R.string.wallet_delete)) }
                        }
                    }
                }
            }
        }
    }
    shown?.let { CardDialog(it) { shown = null } }
}

/** Shows the code on white with the screen at full brightness (restored on close). */
@Composable
private fun CardDialog(card: WalletCard, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val previous = window?.attributes?.screenBrightness
        window?.attributes = window?.attributes?.apply { screenBrightness = 1f }
        onDispose { window?.attributes = window?.attributes?.apply { screenBrightness = previous ?: -1f } }
    }
    val matrix = remember(card) { encodeBarcode(card.code, card.format) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(card.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                if (matrix != null) {
                    Canvas(Modifier.fillMaxWidth().aspectRatio(matrix.width.toFloat() / matrix.height.coerceAtLeast(1)).let {
                        if (card.format == "QR_CODE") it else it
                    }) {
                        drawRect(Color.White)
                        val cw = size.width / matrix.width
                        val ch = size.height / matrix.height
                        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                            if (matrix.get(x, y)) drawRect(Color.Black, Offset(x * cw, y * ch), Size(cw + 0.5f, ch + 0.5f))
                        }
                    }
                }
                Text(card.code, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.wallet_close)) } },
    )
}
