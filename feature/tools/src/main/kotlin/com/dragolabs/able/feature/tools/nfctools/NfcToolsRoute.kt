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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R

/** NFC-001/NFC-002 (from TagMacro, GPL-3.0): read tag info, write URL/text/Able action, erase. */
private enum class Mode { READ, URL, TEXT, ACTION, ERASE }

/** Catalog action ids that a tag can trigger (the ids are the app module's stable `ActionIds`). */
internal val TagActions = listOf("torch" to R.string.nfctools_act_torch, "screen_lock" to R.string.nfctools_act_lock, "ringer_mode" to R.string.nfctools_act_ringer,
    "auto_brightness" to R.string.nfctools_act_brightness, "private_dns" to R.string.nfctools_act_dns, "gps_save" to R.string.nfctools_act_gps, "open_able" to R.string.nfctools_act_open)

internal fun uidHex(id: ByteArray) = id.joinToString(":") { "%02X".format(it) }

@Composable
fun NfcToolsRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as? Activity
    val adapter = remember { NfcAdapter.getDefaultAdapter(context) }
    var mode by remember { mutableStateOf(Mode.READ) }
    var input by remember { mutableStateOf("") }
    var actionId by remember { mutableStateOf(TagActions.first().first) }
    var out by remember { mutableStateOf<List<String>>(emptyList()) }
    var status by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val modeNow by rememberUpdatedState(mode)
    val inputNow by rememberUpdatedState(input)
    val actionNow by rememberUpdatedState(actionId)
    val okText = stringResource(R.string.nfctools_done)
    val failText = stringResource(R.string.nfctools_failed)
    val bigText = stringResource(R.string.nfctools_too_big)
    val emptyText = stringResource(R.string.nfctools_empty_tag)
    val ready = adapter?.isEnabled == true && (mode == Mode.READ || mode == Mode.ERASE || input.isNotBlank() || mode == Mode.ACTION)

    DisposableEffect(adapter, ready, activity) {
        if (adapter != null && activity != null && ready) {
            adapter.enableReaderMode(activity, { tag ->
                val message = when (modeNow) {
                    Mode.URL -> NdefMessage(NdefRecord.createUri(inputNow.trim()))
                    Mode.TEXT -> NdefMessage(NdefRecord.createTextRecord(null, inputNow))
                    Mode.ACTION -> NdefMessage(NdefRecord.createUri("able://action/$actionNow"))
                    Mode.ERASE -> NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))
                    Mode.READ -> null
                }
                val result = runCatching { if (message == null) readTag(tag, emptyText) else writeTag(tag, message) }
                activity.runOnUiThread {
                    result.onSuccess { r ->
                        when (r) {
                            is TagResult.Info -> { out = r.lines; status = null }
                            TagResult.Written -> { out = emptyList(); status = StatusLevel.SUCCESS to okText }
                            TagResult.TooBig -> status = StatusLevel.WARNING to bigText
                        }
                    }.onFailure { status = StatusLevel.WARNING to failText }
                }
            }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null)
        }
        onDispose { if (adapter != null && activity != null) runCatching { adapter.disableReaderMode(activity) } }
    }

    AbleDetailScaffold(title = stringResource(R.string.tools_nfctools_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                when {
                    adapter == null -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfcnote_unsupported))
                    !adapter.isEnabled -> StatusBanner(
                        level = StatusLevel.WARNING, title = stringResource(R.string.nfcnote_disabled),
                        actionLabel = stringResource(R.string.nfcnote_open_settings),
                        onAction = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    listOf(Mode.READ to R.string.nfctools_read, Mode.URL to R.string.nfctools_url, Mode.TEXT to R.string.nfctools_text, Mode.ACTION to R.string.nfctools_action, Mode.ERASE to R.string.nfctools_erase).forEach { (m, r) ->
                        AbleFilterChip(selected = mode == m, onClick = { mode = m; out = emptyList(); status = null }, label = { Text(stringResource(r)) })
                    }
                }
                AbleCard(title = stringResource(R.string.tools_nfctools_title), icon = Icons.Rounded.Nfc) {
                    when (mode) {
                        Mode.URL, Mode.TEXT -> OutlinedTextField(input, { input = it }, label = { Text(stringResource(if (mode == Mode.URL) R.string.nfctools_url else R.string.nfctools_text)) }, modifier = Modifier.fillMaxWidth())
                        Mode.ACTION -> {
                            Text(stringResource(R.string.nfctools_action_note))
                            TagActions.forEach { (id, label) ->
                                AbleFilterChip(selected = actionId == id, onClick = { actionId = id }, label = { Text(stringResource(label)) })
                            }
                        }
                        Mode.ERASE -> Text(stringResource(R.string.nfctools_erase_note))
                        Mode.READ -> Unit
                    }
                    if (ready) Text(stringResource(R.string.nfcnote_hold_tag))
                    out.forEach { Text(it) }
                }
                status?.let { (l, t) -> StatusBanner(level = l, title = t) }
            }
        }
    }
}

private sealed interface TagResult {
    data class Info(val lines: List<String>) : TagResult
    data object Written : TagResult
    data object TooBig : TagResult
}

private fun readTag(tag: Tag, emptyText: String): TagResult {
    val lines = mutableListOf("UID: ${uidHex(tag.id)}", "Tech: " + tag.techList.joinToString { it.substringAfterLast('.') })
    Ndef.get(tag)?.use { n ->
        n.connect()
        lines += "${n.type} · ${n.cachedNdefMessage?.byteArrayLength ?: 0}/${n.maxSize} B" + if (n.isWritable) "" else " · read-only"
        val records = n.cachedNdefMessage?.records.orEmpty()
        if (records.isEmpty()) lines += emptyText
        records.forEach { r ->
            lines += r.toUri()?.toString() ?: runCatching { String(r.payload, 1 + (r.payload[0].toInt() and 0x3F), r.payload.size - 1 - (r.payload[0].toInt() and 0x3F)) }.getOrDefault("(${r.payload.size} B)")
        }
    }
    return TagResult.Info(lines)
}

private fun writeTag(tag: Tag, message: NdefMessage): TagResult {
    val ndef = Ndef.get(tag)
    if (ndef != null) {
        ndef.use { it.connect(); if (it.maxSize < message.byteArrayLength) return TagResult.TooBig; it.writeNdefMessage(message) }
    } else {
        NdefFormatable.get(tag)!!.use { it.connect(); it.format(message) }
    }
    return TagResult.Written
}
