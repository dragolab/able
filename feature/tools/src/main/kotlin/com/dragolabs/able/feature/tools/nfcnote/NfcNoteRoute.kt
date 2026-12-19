package com.dragolabs.able.feature.tools.nfcnote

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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** NFC-003 (partial, from NFC Archiver): one text note encrypted with AES-256-GCM on a single tag. */
internal object NoteCrypto {
    private val magic = "ABLE1".toByteArray()
    const val RECORD_TYPE = "dragolabs.com:able-note"
    private const val ITERATIONS = 210_000

    private fun key(password: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    }

    /** magic | salt(16) | iv(12) | ciphertext+tag. */
    fun encrypt(text: String, password: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv)) }
        return magic + salt + iv + c.doFinal(text.toByteArray())
    }

    /** Plain text, or null when the password is wrong or the payload is not an Able note. */
    fun decrypt(data: ByteArray, password: String): String? = runCatching {
        if (data.size < magic.size + 28 || !data.copyOfRange(0, magic.size).contentEquals(magic)) return null
        val salt = data.copyOfRange(magic.size, magic.size + 16)
        val iv = data.copyOfRange(magic.size + 16, magic.size + 28)
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(password.toCharArray(), salt), GCMParameterSpec(128, iv)) }
        c.doFinal(data, magic.size + 28, data.size - magic.size - 28).decodeToString()
    }.getOrNull()
}

private enum class NoteMode { WRITE, READ }

@Composable
fun NfcNoteRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as? Activity
    val adapter = remember { NfcAdapter.getDefaultAdapter(context) }
    var mode by remember { mutableStateOf(NoteMode.WRITE) }
    var text by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    var plain by remember { mutableStateOf<String?>(null) }
    val modeNow by rememberUpdatedState(mode)
    val textNow by rememberUpdatedState(text)
    val passNow by rememberUpdatedState(password)
    val tooBig = stringResource(R.string.nfcnote_too_big)
    val written = stringResource(R.string.nfcnote_written)
    val writeFail = stringResource(R.string.nfcnote_write_failed)
    val wrong = stringResource(R.string.nfcnote_wrong)

    // Reader mode only while this screen is open and a password was entered: a tag is never
    // touched without an explicit choice of mode (write/read) and password.
    val ready = adapter?.isEnabled == true && password.length >= 6 && (mode == NoteMode.READ || text.isNotBlank())
    DisposableEffect(adapter, ready, activity) {
        if (adapter != null && activity != null && ready) {
            adapter.enableReaderMode(activity, { tag ->
                val out = handleTag(tag, modeNow, textNow, passNow)
                activity.runOnUiThread {
                    when (out) {
                        is TagOutcome.Written -> { result = StatusLevel.SUCCESS to written; plain = null }
                        is TagOutcome.TooBig -> result = StatusLevel.WARNING to tooBig
                        is TagOutcome.Read -> { plain = out.text; result = null }
                        TagOutcome.WrongPassword -> { plain = null; result = StatusLevel.WARNING to wrong }
                        TagOutcome.Failed -> result = StatusLevel.WARNING to writeFail
                    }
                }
            }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null)
        }
        onDispose { if (adapter != null && activity != null) runCatching { adapter.disableReaderMode(activity) } }
    }

    AbleDetailScaffold(title = stringResource(R.string.tools_nfcnote_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                when {
                    adapter == null -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfcnote_unsupported))
                    !adapter.isEnabled -> StatusBanner(
                        level = StatusLevel.WARNING,
                        title = stringResource(R.string.nfcnote_disabled),
                        actionLabel = stringResource(R.string.nfcnote_open_settings),
                        onAction = { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                    )
                    else -> StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.nfcnote_info_title), message = stringResource(R.string.nfcnote_info_message))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    AbleFilterChip(selected = mode == NoteMode.WRITE, onClick = { mode = NoteMode.WRITE }, label = { Text(stringResource(R.string.nfcnote_write)) })
                    AbleFilterChip(selected = mode == NoteMode.READ, onClick = { mode = NoteMode.READ }, label = { Text(stringResource(R.string.nfcnote_read)) })
                }
                AbleCard(title = stringResource(if (mode == NoteMode.WRITE) R.string.nfcnote_write else R.string.nfcnote_read), icon = Icons.Rounded.Nfc) {
                    if (mode == NoteMode.WRITE) {
                        OutlinedTextField(text, { text = it }, label = { Text(stringResource(R.string.nfcnote_text)) }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    }
                    OutlinedTextField(
                        password, { password = it }, label = { Text(stringResource(R.string.nfcnote_password)) },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(stringResource(R.string.nfcnote_password_hint)) },
                    )
                    if (ready) Text(stringResource(R.string.nfcnote_hold_tag))
                }
                result?.let { (level, msg) -> StatusBanner(level = level, title = msg) }
                plain?.let { AbleCard(title = stringResource(R.string.nfcnote_decrypted)) { Text(it) } }
            }
        }
    }
}

private sealed interface TagOutcome {
    data object Written : TagOutcome
    data object TooBig : TagOutcome
    data class Read(val text: String) : TagOutcome
    data object WrongPassword : TagOutcome
    data object Failed : TagOutcome
}

private fun handleTag(tag: Tag, mode: NoteMode, text: String, password: String): TagOutcome = runCatching {
    if (mode == NoteMode.WRITE) {
        val message = NdefMessage(NdefRecord.createExternal("dragolabs.com", "able-note", NoteCrypto.encrypt(text, password)))
        val size = message.toByteArray().size
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.use { it.connect(); if (it.maxSize < size) return TagOutcome.TooBig; it.writeNdefMessage(message) }
        } else {
            NdefFormatable.get(tag)?.use { it.connect(); it.format(message) } ?: return TagOutcome.Failed
        }
        TagOutcome.Written
    } else {
        val ndef = Ndef.get(tag) ?: return TagOutcome.Failed
        val msg = ndef.use { it.connect(); it.ndefMessage } ?: return TagOutcome.Failed
        val rec = msg.records.firstOrNull { String(it.type) == "able-note" } ?: return TagOutcome.WrongPassword
        NoteCrypto.decrypt(rec.payload, password)?.let { TagOutcome.Read(it) } ?: TagOutcome.WrongPassword
    }
}.getOrDefault(TagOutcome.Failed)
