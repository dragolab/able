package com.dragolabs.able.feature.tools.barcode

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import com.dragolabs.able.feature.tools.common.ToolsSearchField

private enum class CardSort { NAME, RECENT, ADDED }

/** Loyalty cards (WALLET-001): list with search and sort, show full screen, edit, delete. */
@Composable
internal fun CardsTab(
    cards: List<WalletCard>,
    onScan: () -> Unit,
    onNew: (WalletCard) -> Unit,
    onSave: (WalletCard) -> Unit,
    onDelete: (WalletCard) -> Unit,
    onUsed: (WalletCard) -> Unit,
) {
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(CardSort.NAME) }
    var shown by remember { mutableStateOf<WalletCard?>(null) }
    var editing by remember { mutableStateOf<WalletCard?>(null) }
    var deleting by remember { mutableStateOf<WalletCard?>(null) }
    var importFailed by remember { mutableStateOf(false) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val card = parsePkpass(context, uri)
            importFailed = card == null
            card?.let(onNew)
        }
    }

    AbleCard(title = stringResource(R.string.barcode_tab_cards), icon = Icons.Rounded.CreditCard, style = AbleCardStyle.Outlined) {
        AbleButtonFlow {
            AbleButton(onClick = onScan) {
                Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                Text(stringResource(R.string.barcode_card_scan), Modifier.padding(start = AbleSpacing.sm))
            }
            AbleOutlinedButton(onClick = { onNew(WalletCard(System.currentTimeMillis(), "", "", "CODE_128", CardColors[cards.size % CardColors.size])) }) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text(stringResource(R.string.barcode_card_add), Modifier.padding(start = AbleSpacing.sm))
            }
            AbleOutlinedButton(onClick = { importer.launch(arrayOf("application/vnd.apple.pkpass", "application/zip", "application/octet-stream")) }) {
                Icon(Icons.Rounded.FileOpen, contentDescription = null)
                Text(stringResource(R.string.barcode_card_import), Modifier.padding(start = AbleSpacing.sm))
            }
        }
        if (importFailed) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_import_failed))
    }

    if (cards.isEmpty()) {
        EmptyState(icon = Icons.Rounded.CreditCard, title = stringResource(R.string.barcode_cards_empty_title), message = stringResource(R.string.barcode_cards_empty_message))
    } else {
        if (cards.size > 3) ToolsSearchField(query = query, onQueryChange = { query = it }, placeholder = stringResource(R.string.barcode_cards_search))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            listOf(CardSort.NAME to R.string.barcode_sort_name, CardSort.RECENT to R.string.barcode_sort_recent, CardSort.ADDED to R.string.barcode_sort_added)
                .forEach { (s, l) -> AbleFilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(stringResource(l)) }) }
        }
        val q = query.trim()
        val list = cards.filter { q.isEmpty() || it.name.contains(q, true) || it.note.contains(q, true) || it.code.contains(q) }.let { l ->
            when (sort) {
                CardSort.NAME -> l.sortedBy { it.name.lowercase() }
                CardSort.RECENT -> l.sortedByDescending { it.lastUsedMs }
                CardSort.ADDED -> l.sortedByDescending { it.id }
            }
        }
        if (list.isEmpty()) {
            EmptyState(icon = Icons.Rounded.CreditCard, title = stringResource(R.string.barcode_cards_no_match))
        } else {
            ListGroup {
                list.forEach { c ->
                    item { shape ->
                        ActionRow(
                            title = c.name,
                            supportingText = listOf(formatLabel(c.format), c.note).filter(String::isNotBlank).joinToString(" · "),
                            shape = shape,
                            showChevron = false,
                            icon = null,
                            trailing = {
                                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                                    CardTile(c)
                                    IconButton(onClick = { editing = c }) { Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.barcode_card_edit)) }
                                }
                            },
                            onClick = { shown = c; onUsed(c) },
                        )
                    }
                }
            }
        }
        ToolNote(stringResource(R.string.barcode_cards_note))
    }

    shown?.let { c -> CardDialog(c, onEdit = { shown = null; editing = c }, onDismiss = { shown = null }) }
    editing?.let { c ->
        CardEditor(c, isNew = false, onSave = { onSave(it); editing = null }, onDelete = { editing = null; deleting = c }, onDismiss = { editing = null })
    }
    deleting?.let { c ->
        ConfirmationDialog(
            title = stringResource(R.string.barcode_card_delete_title),
            message = stringResource(R.string.barcode_card_delete_message, c.name),
            confirmLabel = stringResource(R.string.barcode_delete),
            onConfirm = { onDelete(c); deleting = null },
            onDismiss = { deleting = null },
            destructive = true,
            icon = Icons.Rounded.Delete,
        )
    }
}

/** Card colour tile used as leading badge and on the full-screen view. */
@Composable
private fun CardTile(c: WalletCard, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(c.color)), contentAlignment = Alignment.Center) {
        Text(
            c.name.take(1).uppercase(),
            color = if (isLight(c.color)) Color.Black else Color.White,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
internal fun CardEditor(card: WalletCard, isNew: Boolean, onSave: (WalletCard) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(card.name) }
    var code by remember { mutableStateOf(card.code) }
    var format by remember { mutableStateOf(card.format) }
    var color by remember { mutableStateOf(card.color) }
    var note by remember { mutableStateOf(card.note) }
    val valid = name.isNotBlank() && encodeBarcode(code.trim(), format) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.barcode_card_editor else R.string.barcode_card_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.barcode_card_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    code, { code = it }, label = { Text(stringResource(R.string.barcode_card_code)) }, singleLine = true,
                    isError = code.isNotBlank() && encodeBarcode(code.trim(), format) == null,
                    supportingText = formatRule(format)?.let { r -> { Text(stringResource(ruleText(r))) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.barcode_card_format), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    CodeFormats.forEach { f -> AbleFilterChip(selected = format == f, onClick = { format = f }, label = { Text(formatLabel(f)) }) }
                }
                Text(stringResource(R.string.barcode_card_color), style = MaterialTheme.typography.labelLarge)
                ColorPicker(color, CardColors) { color = it }
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.barcode_card_note)) }, modifier = Modifier.fillMaxWidth())
                if (onDelete != null) {
                    AbleTextButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Text(stringResource(R.string.barcode_delete), Modifier.padding(start = AbleSpacing.sm))
                    }
                }
            }
        },
        confirmButton = {
            AbleTextButton(enabled = valid, onClick = { onSave(card.copy(name = name.trim(), code = code.trim(), format = format, color = color, note = note.trim())) }) {
                Text(stringResource(R.string.barcode_card_save))
            }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.barcode_cancel)) } },
    )
}


private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Full-screen card for the till: maximum brightness while open, code on white, large. */
@Composable
private fun CardDialog(card: WalletCard, onEdit: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = context.activity()?.window
        val old = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window?.attributes?.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = old }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    val bmp = remember(card) { renderCode(card.code, card.format, 1200, CodeStyle(marginModules = 2)) }
    val onTile = if (isLight(card.color)) Color.Black else Color.White
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth().padding(AbleSpacing.lg).clip(MaterialTheme.shapes.extraLarge).background(Color(card.color)).padding(AbleSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(card.name, style = MaterialTheme.typography.headlineSmall, color = onTile, textAlign = TextAlign.Center)
            Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Color.White).padding(AbleSpacing.lg), contentAlignment = Alignment.Center) {
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), contentDescription = stringResource(R.string.barcode_card_code_desc, card.name), modifier = Modifier.fillMaxWidth())
                } else {
                    Text(stringResource(R.string.barcode_invalid), color = Color.Black)
                }
            }
            Text(card.code, fontFamily = FontFamily.Monospace, color = onTile, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            if (card.note.isNotBlank()) Text(card.note, color = onTile, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Text(stringResource(R.string.barcode_card_brightness), color = onTile.copy(alpha = 0.85f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            AbleButtonFlow {
                AbleOutlinedButton(onClick = onEdit) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, tint = onTile)
                    Text(stringResource(R.string.barcode_card_edit), color = onTile, modifier = Modifier.padding(start = AbleSpacing.sm))
                }
                AbleButton(onClick = onDismiss) { Text(stringResource(R.string.barcode_close)) }
            }
        }
    }
}
