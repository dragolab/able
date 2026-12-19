package com.dragolabs.able.feature.tools.nfctools

import android.text.format.DateUtils
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote

@Composable
internal fun NfcReadTab(session: NfcSession, onBind: (TagInfo) -> Unit) {
    val info = session.lastRead
    if (info == null) {
        EmptyState(
            icon = Icons.Rounded.Nfc,
            title = stringResource(R.string.nfctools_read_empty_title),
            message = stringResource(R.string.nfctools_read_empty_message),
        )
    } else {
        AbleCard(title = stringResource(R.string.nfctools_read_title), icon = Icons.Rounded.Nfc, style = AbleCardStyle.Outlined) {
            TagDetails(NfcSession.detailLines(info))
            if (info.archiveParts.isNotEmpty()) ToolNote(stringResource(R.string.nfctools_read_archive_hint))
            session.binding(info.uid)?.let { ToolNote(stringResource(R.string.nfctools_read_bound, it.name)) }
            AbleButtonFlow {
                AbleOutlinedButton(onClick = { onBind(info) }) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null)
                    Text(stringResource(R.string.nfctools_bind_this))
                }
                val message = info.message
                if (message != null && info.records.any { it.kind != RecordKind.EMPTY }) {
                    AbleOutlinedButton(onClick = { session.arm(PendingOp.CopyTarget(message, info.uid)) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Text(stringResource(R.string.nfctools_copy_this))
                    }
                }
            }
        }
    }
    val history = session.history
    if (history.isEmpty()) return
    var expanded by remember { mutableStateOf<Long?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    AbleCard(
        title = stringResource(R.string.nfctools_history_title),
        icon = Icons.Rounded.History,
        style = AbleCardStyle.Outlined,
        trailing = { AbleTextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.nfctools_history_clear)) } },
    ) {
        ListGroup {
            history.forEach { reading ->
                item { shape ->
                    ActionRow(
                        title = reading.title.ifBlank { reading.uid },
                        supportingText = reading.uid + " · " +
                            DateUtils.getRelativeTimeSpanString(reading.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                        icon = Icons.Rounded.Nfc,
                        shape = shape,
                        showChevron = false,
                        onClick = { expanded = if (expanded == reading.time) null else reading.time },
                    )
                }
            }
        }
        history.firstOrNull { it.time == expanded }?.let { TagDetails(it.lines) }
    }
    if (confirmClear) {
        ConfirmationDialog(
            title = stringResource(R.string.nfctools_history_clear_title),
            message = stringResource(R.string.nfctools_history_clear_message),
            confirmLabel = stringResource(R.string.nfctools_history_clear),
            onConfirm = { session.clearHistory(); confirmClear = false },
            onDismiss = { confirmClear = false },
            destructive = true,
        )
    }
}

/** Rows for the language-neutral keys of [NfcSession.detailLines]. */
@Composable
internal fun TagDetails(lines: List<Pair<String, String>>) {
    val yes = stringResource(R.string.nfctools_yes)
    val no = stringResource(R.string.nfctools_no)
    val rows = lines.map { (key, value) ->
        if (key.startsWith("rec:")) {
            val parts = key.split(':', limit = 4)
            val kind = runCatching { RecordKind.valueOf(parts[1]) }.getOrDefault(RecordKind.OTHER)
            val type = parts.getOrNull(3).orEmpty()
            val label = stringResource(R.string.nfctools_record_label, parts[2], stringResource(kind.labelRes())) +
                if (type.isNotEmpty() && type.length > 1) " · $type" else ""
            value.ifEmpty { stringResource(R.string.nfctools_record_empty) } to label
        } else {
            val shown = when (value) {
                "true" -> yes
                "false" -> no
                else -> value
            }
            shown to stringResource(detailLabel(key))
        }
    }
    ListGroup {
        rows.forEach { (value, label) ->
            item { shape -> ActionRow(title = value, supportingText = label, shape = shape, showChevron = false) }
        }
    }
}

private fun detailLabel(key: String): Int = when (key) {
    "uid" -> R.string.nfctools_detail_uid
    "chip" -> R.string.nfctools_detail_chip
    "tech" -> R.string.nfctools_detail_tech
    "nfca" -> R.string.nfctools_detail_nfca
    "ndef" -> R.string.nfctools_detail_ndef
    "size" -> R.string.nfctools_detail_size
    "writable" -> R.string.nfctools_detail_writable
    "lockable" -> R.string.nfctools_detail_lockable
    "blank" -> R.string.nfctools_detail_blank
    else -> R.string.nfctools_detail_other
}

internal fun RecordKind.labelRes(): Int = when (this) {
    RecordKind.URI -> R.string.nfctools_rec_uri
    RecordKind.TEXT -> R.string.nfctools_rec_text
    RecordKind.WIFI -> R.string.nfctools_rec_wifi
    RecordKind.CONTACT -> R.string.nfctools_rec_contact
    RecordKind.MIME -> R.string.nfctools_rec_mime
    RecordKind.APP -> R.string.nfctools_rec_app
    RecordKind.ABLE_ACTION -> R.string.nfctools_rec_able
    RecordKind.ABLE_NOTE -> R.string.nfctools_rec_note
    RecordKind.ABLE_ARCHIVE -> R.string.nfctools_rec_archive
    RecordKind.EXTERNAL -> R.string.nfctools_rec_external
    RecordKind.EMPTY -> R.string.nfctools_rec_empty
    RecordKind.OTHER -> R.string.nfctools_rec_other
}
