package com.dragolabs.able.feature.tools.nfctools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** NFC-003: an encrypted text or small file split across several tags, read back in any order. */
@Composable
internal fun NfcArchiveTab(session: NfcSession, nfcOn: Boolean) {
    var create by rememberSaveable { mutableStateOf(true) }
    AbleCard(title = stringResource(R.string.nfctools_archive_title), icon = Icons.Rounded.EnhancedEncryption, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape -> RadioRow(stringResource(R.string.nfctools_archive_create), create, { create = true }, shape) }
            item { shape -> RadioRow(stringResource(R.string.nfctools_archive_open), !create, { create = false }, shape) }
        }
        ToolNote(stringResource(R.string.nfctools_archive_info))
    }
    if (create) CreateArchive(session, nfcOn) else OpenArchives(session)
}

@Composable
private fun CreateArchive(session: NfcSession, nfcOn: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isFile by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var file by remember { mutableStateOf<NfcArchive.Content?>(null) }
    var encrypt by rememberSaveable { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var size by rememberSaveable { mutableStateOf(NfcArchive.TagSize.NTAG215) }
    var preparing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val loaded = readSmallFile(context, uri)
            if (loaded == null) session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_archive_file_too_big, (MAX_FILE / 1024).toString())
            file = loaded
        }
    }
    val content = if (isFile) file else text.takeIf { it.isNotBlank() }?.let { NfcArchive.Content(NfcArchive.Kind.TEXT, "", "text/plain", it.toByteArray()) }
    val passwordOk = !encrypt || password.length >= MIN_PASSWORD
    val sealed = remember(content, encrypt) { content?.let { runCatching { NfcArchive.sealedSize(it, encrypt) }.getOrNull() } }

    AbleCard(title = stringResource(R.string.nfctools_archive_create), icon = Icons.Rounded.Inventory2, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape -> RadioRow(stringResource(R.string.nfctools_archive_text), !isFile, { isFile = false }, shape) }
            item { shape -> RadioRow(stringResource(R.string.nfctools_archive_file), isFile, { isFile = true }, shape) }
        }
        if (isFile) {
            ListGroup {
                item { shape ->
                    ActionRow(
                        title = file?.name ?: stringResource(R.string.nfctools_archive_pick),
                        supportingText = file?.let { "${it.mime} · ${it.data.size} B" } ?: stringResource(R.string.nfctools_archive_pick_hint, MAX_FILE / 1024),
                        icon = Icons.Rounded.AttachFile,
                        shape = shape,
                        onClick = { picker.launch(arrayOf("*/*")) },
                    )
                }
            }
        } else {
            OutlinedTextField(text, { text = it }, label = { Text(stringResource(R.string.nfctools_note_text)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
        }
        ListGroup {
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.nfctools_archive_encrypt),
                    supportingText = stringResource(R.string.nfctools_archive_encrypt_hint),
                    checked = encrypt,
                    onCheckedChange = { encrypt = it },
                    shape = shape,
                )
            }
        }
        if (encrypt) PasswordField(password) { password = it }
        Text(stringResource(R.string.nfctools_archive_tag_size), style = MaterialTheme.typography.titleSmall)
        ListGroup {
            NfcArchive.TagSize.entries.forEach { s ->
                item { shape ->
                    val parts = sealed?.let { NfcArchive.partsFor(it, s.ndefBytes) }
                    RadioRow(
                        title = s.label,
                        supportingText = when {
                            parts == null -> stringResource(R.string.nfctools_archive_size_hint, s.ndefBytes)
                            parts == 0 -> stringResource(R.string.nfctools_archive_too_many, NfcArchive.MAX_PARTS)
                            else -> stringResource(R.string.nfctools_archive_parts, parts)
                        },
                        selected = size == s,
                        onSelect = { size = s },
                        shape = shape,
                    )
                }
            }
        }
        val parts = sealed?.let { NfcArchive.partsFor(it, size.ndefBytes) } ?: 0
        AbleButton(
            enabled = content != null && passwordOk && parts > 0 && !preparing && session.pending == null,
            onClick = {
                val c = content ?: return@AbleButton
                preparing = true
                scope.launch {
                    val split = withContext(Dispatchers.Default) {
                        runCatching { NfcArchive.split(c, if (encrypt) password else null, size.ndefBytes) }.getOrNull()
                    }
                    preparing = false
                    if (split == null) {
                        session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_archive_too_many, NfcArchive.MAX_PARTS.toString())
                    } else {
                        session.arm(PendingOp.ArchiveWrite(split, 0, emptyList()))
                    }
                }
            },
        ) {
            Icon(Icons.Rounded.EnhancedEncryption, contentDescription = null)
            Text(stringResource(if (preparing) R.string.nfctools_archive_preparing else R.string.nfctools_archive_write))
        }
        if (encrypt && !passwordOk) ToolNote(stringResource(R.string.nfctools_note_password_hint))
        if (!nfcOn) ToolNote(stringResource(R.string.nfctools_pending_nfc_off))
    }
}

@Composable
private fun OpenArchives(session: NfcSession) {
    if (session.archives.isEmpty() && session.notes.isEmpty()) {
        EmptyState(
            icon = Icons.Rounded.Inventory2,
            title = stringResource(R.string.nfctools_archive_empty_title),
            message = stringResource(R.string.nfctools_archive_empty_message),
        )
        return
    }
    session.archives.entries.sortedBy { it.key }.forEach { (id, parts) -> ArchiveCard(session, id, parts) }
    session.notes.forEachIndexed { index, note -> LegacyNoteCard(session, index, note) }
}

@Composable
private fun ArchiveCard(session: NfcSession, id: Int, parts: Map<Int, NfcArchive.Part>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val total = parts.values.first().total
    val encrypted = parts.values.first().encrypted
    val complete = parts.size == total
    var password by remember { mutableStateOf("") }
    var opened by remember { mutableStateOf<NfcArchive.Content?>(null) }
    var working by remember { mutableStateOf(false) }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val c = opened
        if (uri != null && c != null) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(c.data) } != null }.getOrDefault(false)
            session.outcome = OutcomeMessage(if (ok) StatusLevel.SUCCESS else StatusLevel.WARNING, if (ok) R.string.nfctools_archive_saved else R.string.nfctools_failed)
        }
    }
    AbleCard(
        title = stringResource(R.string.nfctools_archive_card, "%08X".format(id)),
        subtitle = stringResource(R.string.nfctools_archive_progress, parts.size, total),
        icon = Icons.Rounded.Inventory2,
        style = AbleCardStyle.Outlined,
    ) {
        AbleButtonFlow {
            (0 until total).forEach { i ->
                val read = i in parts
                AssistChip(
                    onClick = {},
                    label = { Text("${i + 1}") },
                    leadingIcon = { Icon(if (read) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, contentDescription = null) },
                )
            }
        }
        if (!complete) ToolNote(stringResource(R.string.nfctools_archive_missing))
        if (complete && opened == null) {
            if (encrypted) PasswordField(password) { password = it }
            AbleButton(
                enabled = !working && (!encrypted || password.isNotEmpty()),
                onClick = {
                    working = true
                    scope.launch {
                        val result = withContext(Dispatchers.Default) { NfcArchive.open(parts.values, password.ifEmpty { null }) }
                        working = false
                        when (result) {
                            is NfcArchive.Opened.Ok -> opened = result.content
                            NfcArchive.Opened.WrongPassword -> session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_note_wrong)
                            NfcArchive.Opened.Incomplete -> session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_archive_missing)
                            NfcArchive.Opened.Corrupt -> session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_archive_corrupt)
                        }
                    }
                },
            ) {
                Icon(Icons.Rounded.LockOpen, contentDescription = null)
                Text(stringResource(R.string.nfctools_archive_unlock))
            }
        }
        opened?.let { c ->
            if (c.kind == NfcArchive.Kind.TEXT) {
                Text(c.text, style = MaterialTheme.typography.bodyLarge)
            } else {
                Text("${c.name} · ${c.mime} · ${c.data.size} B", style = MaterialTheme.typography.bodyMedium)
            }
        }
        AbleButtonFlow {
            opened?.let { c ->
                if (c.kind == NfcArchive.Kind.TEXT) {
                    AbleOutlinedButton(onClick = { copyText(context, c.text); session.outcome = OutcomeMessage(StatusLevel.SUCCESS, R.string.nfctools_copied_clipboard) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Text(stringResource(R.string.nfctools_copy_text))
                    }
                } else {
                    AbleOutlinedButton(onClick = { saver.launch(c.name.ifBlank { "archive.bin" }) }) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Text(stringResource(R.string.nfctools_archive_save))
                    }
                }
            }
            AbleOutlinedButton(onClick = { session.forgetArchive(id) }) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
                Text(stringResource(R.string.nfctools_archive_forget))
            }
        }
    }
}

/** Single-tag encrypted notes written by Able 0.12.0 stay readable. */
@Composable
private fun LegacyNoteCard(session: NfcSession, index: Int, note: ByteArray) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var text by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableIntStateOf(0) }
    AbleCard(title = stringResource(R.string.nfctools_note_title), icon = Icons.Rounded.EnhancedEncryption, style = AbleCardStyle.Outlined) {
        val shown = text
        if (shown != null) {
            Text(shown, style = MaterialTheme.typography.bodyLarge)
        } else {
            PasswordField(password) { password = it }
            AbleButton(enabled = working == 0 && password.isNotEmpty(), onClick = {
                working = 1
                scope.launch {
                    val out = withContext(Dispatchers.Default) { NoteCrypto.decrypt(note, password) }
                    working = 0
                    if (out == null) session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_note_wrong) else text = out
                }
            }) {
                Icon(Icons.Rounded.LockOpen, contentDescription = null)
                Text(stringResource(R.string.nfctools_archive_unlock))
            }
        }
        AbleOutlinedButton(onClick = { session.notes.removeAt(index) }) {
            Icon(Icons.Rounded.Delete, contentDescription = null)
            Text(stringResource(R.string.nfctools_archive_forget))
        }
    }
}

@Composable
private fun PasswordField(value: String, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(stringResource(R.string.nfctools_note_password)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun readSmallFile(context: Context, uri: Uri): NfcArchive.Content? = runCatching {
    val resolver = context.contentResolver
    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: "file"
    val data = resolver.openInputStream(uri)?.use { input ->
        val buffer = input.readNBytesCompat(MAX_FILE + 1)
        if (buffer.size > MAX_FILE) return null
        buffer
    } ?: return null
    NfcArchive.Content(NfcArchive.Kind.FILE, name.take(100), resolver.getType(uri) ?: "application/octet-stream", data)
}.getOrNull()

private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

private fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("NFC", text))
}

private const val MAX_FILE = 32 * 1024
private const val MIN_PASSWORD = 6
