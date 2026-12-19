package com.dragolabs.able.feature.tools.nfctools

import android.app.Activity
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.buttons.ButtonTargets
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.ToolNote
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs

/**
 * NFC tags (NFC-001..NFC-003; ideas from TagMacro, GPL-3.0, and NFC Archiver, MIT): read a tag,
 * write a link, text or an Able action, erase it, or keep an encrypted note on it. The reader is
 * on only while this screen is open and the chosen operation has what it needs.
 */
private enum class WriteKind { LINK, TEXT, ACTION, ERASE }

private sealed interface TagResult {
    data class Info(val lines: List<Pair<String, String>>) : TagResult
    data object Written : TagResult
    data object TooBig : TagResult
    data object ReadOnly : TagResult
    data class Note(val text: String) : TagResult
    data object WrongPassword : TagResult
    data object Failed : TagResult
}

internal fun uidHex(id: ByteArray) = id.joinToString(":") { "%02X".format(it) }

@Composable
fun NfcToolsRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as? Activity
    val adapter = remember { NfcAdapter.getDefaultAdapter(context) }
    var nfcOn by remember { mutableStateOf(adapter?.isEnabled == true) }
    LifecycleResumeEffect(adapter) { nfcOn = adapter?.isEnabled == true; onPauseOrDispose { } }

    var tab by rememberSaveable { mutableStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(WriteKind.LINK) }
    var input by rememberSaveable { mutableStateOf("") }
    var actionId by rememberSaveable { mutableStateOf(ButtonTargets.catalogOptions.first().actionId) }
    var noteWrite by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<TagResult?>(null) }
    var pickAction by remember { mutableStateOf(false) }

    val ready = nfcOn && when (tab) {
        0 -> true
        1 -> kind == WriteKind.ACTION || kind == WriteKind.ERASE || input.isNotBlank()
        else -> password.length >= 6 && (!noteWrite || note.isNotBlank())
    }
    val request by rememberUpdatedState(
        when (tab) {
            0 -> null
            1 -> when (kind) {
                WriteKind.LINK -> NdefMessage(NdefRecord.createUri(input.trim()))
                WriteKind.TEXT -> NdefMessage(NdefRecord.createTextRecord(null, input))
                WriteKind.ACTION -> NdefMessage(NdefRecord.createUri("able://action/$actionId"))
                WriteKind.ERASE -> NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))
            }
            else -> if (noteWrite) NOTE_PENDING else null
        },
    )
    val tabNow by rememberUpdatedState(tab)
    val noteNow by rememberUpdatedState(note)
    val passNow by rememberUpdatedState(password)

    DisposableEffect(adapter, activity, ready) {
        if (adapter != null && activity != null && ready) {
            adapter.enableReaderMode(activity, { tag ->
                val out = runCatching {
                    when {
                        tabNow == 0 -> readTag(tag)
                        tabNow == 2 && request === NOTE_PENDING ->
                            writeTag(tag, NdefMessage(NdefRecord.createExternal("dragolabs.com", "able-note", NoteCrypto.encrypt(noteNow, passNow))))
                        tabNow == 2 -> readNote(tag, passNow)
                        else -> writeTag(tag, request!!)
                    }
                }.getOrDefault(TagResult.Failed)
                activity.runOnUiThread { result = out }
            }, READER_FLAGS, null)
        }
        onDispose { if (adapter != null && activity != null) runCatching { adapter.disableReaderMode(activity) } }
    }

    val title = stringResource(R.string.tools_nfctools_title)
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        actions = { HelpButton(title = title, text = stringResource(R.string.nfctools_help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                ToolHero(
                    icon = Icons.Rounded.Contactless,
                    shape = MaterialShapes.Clover4Leaf,
                    title = stringResource(if (ready) R.string.nfctools_hold_tag else R.string.nfctools_hero_idle),
                    status = stringResource(
                        when {
                            adapter == null -> R.string.nfctools_status_missing
                            !nfcOn -> R.string.nfctools_status_off
                            ready -> R.string.nfctools_status_ready
                            else -> R.string.nfctools_status_waiting
                        },
                    ),
                    level = when {
                        adapter == null || !nfcOn -> StatusLevel.WARNING
                        ready -> StatusLevel.SUCCESS
                        else -> StatusLevel.INFO
                    },
                ) {
                    if (adapter != null && !nfcOn) {
                        AbleButton(onClick = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                            Text(stringResource(R.string.nfctools_open_settings))
                        }
                    }
                }
                if (adapter == null) return@Column
                ToolTabs(
                    tabs = listOf(
                        ToolTab(stringResource(R.string.nfctools_tab_read), Icons.Rounded.Nfc),
                        ToolTab(stringResource(R.string.nfctools_tab_write), Icons.Rounded.Link),
                        ToolTab(stringResource(R.string.nfctools_tab_note), Icons.Rounded.EnhancedEncryption),
                    ),
                    selected = tab,
                    onSelect = { tab = it; result = null },
                )
                when (tab) {
                    0 -> ReadTab(result)
                    1 -> WriteTab(kind, { kind = it; result = null }, input, { input = it }, actionId) { pickAction = true }
                    else -> NoteTab(noteWrite, { noteWrite = it; result = null }, note, { note = it }, password) { password = it }
                }
                ResultBanner(result, tab)
            }
        }
    }
    if (pickAction) ActionSheet(onPick = { actionId = it; pickAction = false }, onDismiss = { pickAction = false })
}

@Composable
private fun ReadTab(result: TagResult?) {
    val info = result as? TagResult.Info
    if (info == null) {
        EmptyState(
            icon = Icons.Rounded.Nfc,
            title = stringResource(R.string.nfctools_read_empty_title),
            message = stringResource(R.string.nfctools_read_empty_message),
        )
        return
    }
    AbleCard(title = stringResource(R.string.nfctools_read_title), icon = Icons.Rounded.Nfc, style = AbleCardStyle.Outlined) {
        ListGroup {
            info.lines.forEach { (label, value) ->
                item { shape -> ActionRow(title = value, supportingText = label, shape = shape, showChevron = false) }
            }
        }
    }
}

@Composable
private fun WriteTab(
    kind: WriteKind,
    onKind: (WriteKind) -> Unit,
    input: String,
    onInput: (String) -> Unit,
    actionId: String,
    onPickAction: () -> Unit,
) {
    AbleCard(title = stringResource(R.string.nfctools_write_title), icon = Icons.Rounded.Link, style = AbleCardStyle.Outlined) {
        ListGroup {
            listOf(
                WriteKind.LINK to R.string.nfctools_kind_link,
                WriteKind.TEXT to R.string.nfctools_kind_text,
                WriteKind.ACTION to R.string.nfctools_kind_action,
                WriteKind.ERASE to R.string.nfctools_kind_erase,
            ).forEach { (k, label) ->
                item { shape -> RadioRow(title = stringResource(label), selected = kind == k, onSelect = { onKind(k) }, shape = shape) }
            }
        }
        when (kind) {
            WriteKind.LINK, WriteKind.TEXT -> OutlinedTextField(
                value = input,
                onValueChange = onInput,
                label = { Text(stringResource(if (kind == WriteKind.LINK) R.string.nfctools_link_label else R.string.nfctools_text_label)) },
                singleLine = kind == WriteKind.LINK,
                minLines = if (kind == WriteKind.TEXT) 3 else 1,
                modifier = Modifier.fillMaxWidth(),
            )
            WriteKind.ACTION -> {
                val option = ButtonTargets.catalog(actionId)
                ListGroup {
                    item { shape ->
                        ActionRow(
                            title = option?.let { stringResource(it.labelRes) } ?: actionId,
                            supportingText = stringResource(R.string.nfctools_action_change),
                            icon = option?.icon ?: Icons.Rounded.TouchApp,
                            shape = shape,
                            onClick = onPickAction,
                        )
                    }
                }
                ToolNote(stringResource(R.string.nfctools_action_note))
            }
            WriteKind.ERASE -> ToolNote(stringResource(R.string.nfctools_erase_note))
        }
    }
}

@Composable
private fun NoteTab(
    write: Boolean,
    onWrite: (Boolean) -> Unit,
    note: String,
    onNote: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
) {
    AbleCard(title = stringResource(R.string.nfctools_note_title), icon = Icons.Rounded.EnhancedEncryption, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape -> RadioRow(title = stringResource(R.string.nfctools_note_write), selected = write, onSelect = { onWrite(true) }, shape = shape) }
            item { shape -> RadioRow(title = stringResource(R.string.nfctools_note_read), selected = !write, onSelect = { onWrite(false) }, shape = shape) }
        }
        if (write) {
            OutlinedTextField(note, onNote, label = { Text(stringResource(R.string.nfctools_note_text)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
        }
        OutlinedTextField(
            value = password,
            onValueChange = onPassword,
            label = { Text(stringResource(R.string.nfctools_note_password)) },
            supportingText = { Text(stringResource(R.string.nfctools_note_password_hint)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        ToolNote(stringResource(R.string.nfctools_note_info))
    }
}

@Composable
private fun ResultBanner(result: TagResult?, tab: Int) {
    when (result) {
        null, is TagResult.Info -> Unit
        TagResult.Written -> StatusBanner(level = StatusLevel.SUCCESS, title = stringResource(if (tab == 2) R.string.nfctools_note_written else R.string.nfctools_written))
        TagResult.TooBig -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfctools_too_big))
        TagResult.ReadOnly -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfctools_read_only))
        TagResult.WrongPassword -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfctools_note_wrong))
        TagResult.Failed -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfctools_failed))
        is TagResult.Note -> AbleCard(title = stringResource(R.string.nfctools_note_decrypted), icon = Icons.Rounded.Notes, style = AbleCardStyle.Tonal) {
            Text(result.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActionSheet(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = AbleSpacing.lg).padding(bottom = AbleSpacing.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(stringResource(R.string.nfctools_kind_action), style = MaterialTheme.typography.titleMedium)
            ListGroup {
                ButtonTargets.catalogOptions.forEach { option ->
                    item { shape ->
                        ActionRow(title = stringResource(option.labelRes), icon = option.icon, shape = shape, showChevron = false, onClick = { onPick(option.actionId) })
                    }
                }
            }
        }
    }
}

private val NOTE_PENDING = NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))

private const val READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

private fun readTag(tag: Tag): TagResult {
    val lines = mutableListOf("UID" to uidHex(tag.id), "Tech" to tag.techList.joinToString { it.substringAfterLast('.') })
    Ndef.get(tag)?.use { n ->
        n.connect()
        val msg = n.ndefMessage ?: n.cachedNdefMessage
        lines += "NDEF" to "${n.type.substringAfterLast('.')} · ${msg?.byteArrayLength ?: 0}/${n.maxSize} B" + if (n.isWritable) "" else " · read-only"
        msg?.records.orEmpty().forEachIndexed { i, r -> lines += "#${i + 1}" to describe(r) }
    }
    return TagResult.Info(lines)
}

private fun describe(r: NdefRecord): String {
    r.toUri()?.let { return it.toString() }
    if (r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) && r.payload.isNotEmpty()) {
        val lang = r.payload[0].toInt() and 0x3F
        return String(r.payload, 1 + lang, r.payload.size - 1 - lang)
    }
    if (r.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(r.type).endsWith("able-note")) return "Able 🔒"
    return "${r.payload.size} B"
}

private fun writeTag(tag: Tag, message: NdefMessage): TagResult {
    val ndef = Ndef.get(tag)
    if (ndef != null) {
        ndef.use {
            it.connect()
            if (!it.isWritable) return TagResult.ReadOnly
            if (it.maxSize < message.byteArrayLength) return TagResult.TooBig
            it.writeNdefMessage(message)
        }
    } else {
        val formatable = NdefFormatable.get(tag) ?: return TagResult.Failed
        formatable.use { it.connect(); it.format(message) }
    }
    return TagResult.Written
}

private fun readNote(tag: Tag, password: String): TagResult {
    val ndef = Ndef.get(tag) ?: return TagResult.Failed
    val msg = ndef.use { it.connect(); it.ndefMessage } ?: return TagResult.WrongPassword
    val rec = msg.records.firstOrNull { String(it.type).endsWith("able-note") } ?: return TagResult.WrongPassword
    return NoteCrypto.decrypt(rec.payload, password)?.let { TagResult.Note(it) } ?: TagResult.WrongPassword
}
