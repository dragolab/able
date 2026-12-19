package com.dragolabs.able.feature.tools.nfctools

import android.nfc.NdefMessage
import androidx.annotation.StringRes
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.fillMaxWidth
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.applock.LauncherAppsSource
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import com.dragolabs.able.feature.tools.buttons.ButtonTargets
import com.dragolabs.able.feature.tools.buttons.targetLabel
import com.dragolabs.able.feature.tools.common.ToolNote
import androidx.compose.ui.platform.LocalContext

internal enum class WriteKind(@StringRes val label: Int, val icon: ImageVector) {
    URL(R.string.nfctools_kind_link, Icons.Rounded.Link),
    TEXT(R.string.nfctools_kind_text, Icons.Rounded.TextFields),
    PHONE(R.string.nfctools_kind_phone, Icons.Rounded.Phone),
    SMS(R.string.nfctools_kind_sms, Icons.Rounded.Sms),
    EMAIL(R.string.nfctools_kind_email, Icons.Rounded.Email),
    GEO(R.string.nfctools_kind_geo, Icons.Rounded.Place),
    WIFI(R.string.nfctools_kind_wifi, Icons.Rounded.Wifi),
    CONTACT(R.string.nfctools_kind_contact, Icons.Rounded.Person),
    APP(R.string.nfctools_kind_app, Icons.Rounded.Apps),
    ABLE(R.string.nfctools_kind_action, Icons.Rounded.Bolt),
}

/** Everything typed in the Write tab, kept across rotation. */
internal data class WriteForm(
    val kind: WriteKind = WriteKind.URL,
    val url: String = "",
    val text: String = "",
    val number: String = "",
    val body: String = "",
    val email: String = "",
    val subject: String = "",
    val lat: String = "",
    val lon: String = "",
    val ssid: String = "",
    val secret: String = "",
    val security: NfcPayloads.WifiSecurity = NfcPayloads.WifiSecurity.WPA_PSK,
    val name: String = "",
    val org: String = "",
    val web: String = "",
    val pkg: String = "",
    val target: String = "able://action/torch",
) {
    /** Field-level problems, by field name; empty when the form can be written. */
    fun errors(): Set<String> = buildSet {
        when (kind) {
            WriteKind.URL -> if (NfcPayloads.normaliseUrl(url) == null) add("url")
            WriteKind.TEXT -> if (text.isBlank()) add("text")
            WriteKind.PHONE -> if (NfcPayloads.phone(number) == null) add("number")
            WriteKind.SMS -> if (NfcPayloads.sms(number, body) == null) add("number")
            WriteKind.EMAIL -> if (NfcPayloads.email(email, subject, body) == null) add("email")
            WriteKind.GEO -> if (NfcPayloads.geo(lat, lon) == null) add("geo")
            WriteKind.WIFI -> {
                if (ssid.isBlank() || ssid.toByteArray().size > 32) add("ssid")
                if (!NfcPayloads.wifiPasswordValid(secret, security)) add("secret")
            }
            WriteKind.CONTACT -> if (name.isBlank()) add("name")
            WriteKind.APP -> if (pkg.isBlank()) add("pkg")
            WriteKind.ABLE -> if (NfcPayloads.parseTarget(target) == null) add("target")
        }
    }

    /** Builds the message only from validated input; any platform rejection becomes null. */
    fun build(): NdefMessage? = if (errors().isNotEmpty()) null else runCatching {
        val record = when (kind) {
            WriteKind.URL -> NfcTagIo.uriRecord(NfcPayloads.normaliseUrl(url)!!)
            WriteKind.TEXT -> NfcTagIo.textRecord(text)
            WriteKind.PHONE -> NfcTagIo.uriRecord(NfcPayloads.phone(number)!!)
            WriteKind.SMS -> NfcTagIo.uriRecord(NfcPayloads.sms(number, body)!!)
            WriteKind.EMAIL -> NfcTagIo.uriRecord(NfcPayloads.email(email, subject, body)!!)
            WriteKind.GEO -> NfcTagIo.uriRecord(NfcPayloads.geo(lat, lon)!!)
            WriteKind.WIFI -> NfcTagIo.mimeRecord(NfcPayloads.WSC_MIME, NfcPayloads.wifi(ssid.trim(), secret, security))
            WriteKind.CONTACT -> NfcTagIo.mimeRecord(
                "text/vcard",
                NfcPayloads.vcard(NfcPayloads.Contact(name, number, email, org, web)).toByteArray(),
            )
            WriteKind.APP -> NfcTagIo.appRecord(pkg)
            WriteKind.ABLE -> NfcTagIo.uriRecord(target)
        }
        NdefMessage(record)
    }.getOrNull()

    companion object {
        val Saver: Saver<WriteForm, Any> = Saver(
            save = { f ->
                arrayListOf(
                    f.kind.name, f.url, f.text, f.number, f.body, f.email, f.subject, f.lat, f.lon, f.ssid, f.secret,
                    f.security.name, f.name, f.org, f.web, f.pkg, f.target,
                )
            },
            restore = { saved ->
                val l = (saved as List<*>).map { it as String }
                WriteForm(
                    WriteKind.valueOf(l[0]), l[1], l[2], l[3], l[4], l[5], l[6], l[7], l[8], l[9], l[10],
                    NfcPayloads.WifiSecurity.valueOf(l[11]), l[12], l[13], l[14], l[15], l[16],
                )
            },
        )
    }
}

@Composable
internal fun NfcWriteTab(session: NfcSession, nfcOn: Boolean) {
    var form by rememberSaveable(stateSaver = WriteForm.Saver) { mutableStateOf(WriteForm()) }
    var picker by remember { mutableStateOf<Boolean?>(null) } // true = Able target, false = app
    var confirmLock by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    val errors = form.errors()
    val show = { field: String -> touched && field in errors }

    AbleCard(title = stringResource(R.string.nfctools_write_title), icon = Icons.Rounded.Edit, style = AbleCardStyle.Outlined) {
        AbleButtonFlow {
            WriteKind.entries.forEach { k ->
                FilterChip(
                    selected = form.kind == k,
                    onClick = { form = form.copy(kind = k); touched = false },
                    label = { Text(stringResource(k.label)) },
                    leadingIcon = { Icon(k.icon, contentDescription = null) },
                )
            }
        }
        val full = Modifier.fillMaxWidth()
        when (form.kind) {
            WriteKind.URL -> Field(form.url, { form = form.copy(url = it) }, R.string.nfctools_link_label, show("url"), R.string.nfctools_error_url, KeyboardType.Uri)
            WriteKind.TEXT -> OutlinedTextField(
                form.text, { form = form.copy(text = it) }, label = { Text(stringResource(R.string.nfctools_text_label)) },
                isError = show("text"), minLines = 3, modifier = full,
            )
            WriteKind.PHONE -> Field(form.number, { form = form.copy(number = it) }, R.string.nfctools_phone_label, show("number"), R.string.nfctools_error_phone, KeyboardType.Phone)
            WriteKind.SMS -> {
                Field(form.number, { form = form.copy(number = it) }, R.string.nfctools_phone_label, show("number"), R.string.nfctools_error_phone, KeyboardType.Phone)
                OutlinedTextField(form.body, { form = form.copy(body = it) }, label = { Text(stringResource(R.string.nfctools_message_label)) }, minLines = 2, modifier = full)
            }
            WriteKind.EMAIL -> {
                Field(form.email, { form = form.copy(email = it) }, R.string.nfctools_email_label, show("email"), R.string.nfctools_error_email, KeyboardType.Email)
                Field(form.subject, { form = form.copy(subject = it) }, R.string.nfctools_subject_label, false, 0)
                OutlinedTextField(form.body, { form = form.copy(body = it) }, label = { Text(stringResource(R.string.nfctools_message_label)) }, minLines = 2, modifier = full)
            }
            WriteKind.GEO -> {
                Field(form.lat, { form = form.copy(lat = it) }, R.string.nfctools_lat_label, show("geo"), R.string.nfctools_error_geo, KeyboardType.Decimal)
                Field(form.lon, { form = form.copy(lon = it) }, R.string.nfctools_lon_label, show("geo"), 0, KeyboardType.Decimal)
            }
            WriteKind.WIFI -> {
                Field(form.ssid, { form = form.copy(ssid = it) }, R.string.nfctools_ssid_label, show("ssid"), R.string.nfctools_error_ssid)
                ListGroup {
                    listOf(
                        NfcPayloads.WifiSecurity.WPA_PSK to R.string.nfctools_wifi_wpa,
                        NfcPayloads.WifiSecurity.WPA3_SAE to R.string.nfctools_wifi_wpa3,
                        NfcPayloads.WifiSecurity.WEP to R.string.nfctools_wifi_wep,
                        NfcPayloads.WifiSecurity.OPEN to R.string.nfctools_wifi_open,
                    ).forEach { (sec, label) ->
                        item { shape -> RadioRow(stringResource(label), form.security == sec, { form = form.copy(security = sec) }, shape) }
                    }
                }
                if (form.security != NfcPayloads.WifiSecurity.OPEN) {
                    OutlinedTextField(
                        form.secret, { form = form.copy(secret = it) },
                        label = { Text(stringResource(R.string.nfctools_wifi_password)) },
                        isError = show("secret"),
                        supportingText = if (show("secret")) {
                            { Text(stringResource(if (form.security == NfcPayloads.WifiSecurity.WEP) R.string.nfctools_error_wep else R.string.nfctools_error_wpa)) }
                        } else {
                            null
                        },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = full,
                    )
                }
                ToolNote(stringResource(R.string.nfctools_wifi_note))
            }
            WriteKind.CONTACT -> {
                Field(form.name, { form = form.copy(name = it) }, R.string.nfctools_contact_name, show("name"), R.string.nfctools_error_name)
                Field(form.number, { form = form.copy(number = it) }, R.string.nfctools_phone_label, false, 0, KeyboardType.Phone)
                Field(form.email, { form = form.copy(email = it) }, R.string.nfctools_email_label, false, 0, KeyboardType.Email)
                Field(form.org, { form = form.copy(org = it) }, R.string.nfctools_contact_org, false, 0)
                Field(form.web, { form = form.copy(web = it) }, R.string.nfctools_contact_web, false, 0, KeyboardType.Uri)
            }
            WriteKind.APP -> {
                val context = LocalContext.current
                val label = remember(form.pkg) { form.pkg.takeIf { it.isNotBlank() }?.let { LauncherAppsSource(context).label(it) ?: it } }
                ListGroup {
                    item { shape ->
                        ActionRow(
                            title = label ?: stringResource(R.string.nfctools_app_choose),
                            supportingText = form.pkg.ifBlank { null },
                            icon = Icons.Rounded.Apps,
                            shape = shape,
                            onClick = { picker = false },
                        )
                    }
                }
                ToolNote(stringResource(R.string.nfctools_app_note))
            }
            WriteKind.ABLE -> {
                val target = NfcPayloads.parseTarget(form.target)
                ListGroup {
                    item { shape ->
                        ActionRow(
                            title = target?.let { targetLabel(it) } ?: stringResource(R.string.nfctools_action_change),
                            supportingText = stringResource(R.string.nfctools_action_change),
                            icon = target?.let { ButtonTargets.icon(it) } ?: Icons.Rounded.Bolt,
                            shape = shape,
                            onClick = { picker = true },
                        )
                    }
                }
                ToolNote(stringResource(R.string.nfctools_action_note))
            }
        }
        val message = remember(form) { form.build() }
        message?.let {
            val bytes = it.byteArrayLength
            val fits = NfcArchive.TagSize.entries.firstOrNull { s -> s.ndefBytes >= bytes }
            ToolNote(
                if (fits != null) stringResource(R.string.nfctools_size_fits, bytes, fits.label)
                else stringResource(R.string.nfctools_size_large, bytes),
            )
        }
        AbleButton(
            onClick = {
                touched = true
                val built = form.build()
                if (built != null) {
                    session.arm(PendingOp.Write(built))
                } else if (errors.isEmpty()) {
                    session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_error_build)
                }
            },
            enabled = session.pending == null,
        ) {
            Icon(Icons.Rounded.Edit, contentDescription = null)
            Text(stringResource(R.string.nfctools_write_button))
        }
        if (!nfcOn) ToolNote(stringResource(R.string.nfctools_pending_nfc_off))
    }

    session.readBack?.let { info ->
        AbleCard(title = stringResource(R.string.nfctools_readback_title), icon = Icons.Rounded.Edit, style = AbleCardStyle.Tonal) {
            TagDetails(NfcSession.detailLines(info).filter { it.first.startsWith("rec:") || it.first == "size" || it.first == "uid" })
        }
    }

    AbleCard(title = stringResource(R.string.nfctools_ops_title), icon = Icons.Rounded.CleaningServices, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape ->
                ActionRow(
                    title = stringResource(R.string.nfctools_op_copy), supportingText = stringResource(R.string.nfctools_op_copy_hint),
                    icon = Icons.Rounded.ContentCopy, shape = shape, onClick = { session.arm(PendingOp.CopySource) },
                )
            }
            item { shape ->
                ActionRow(
                    title = stringResource(R.string.nfctools_op_erase), supportingText = stringResource(R.string.nfctools_op_erase_hint),
                    icon = Icons.Rounded.DeleteSweep, shape = shape, onClick = { session.arm(PendingOp.Erase) },
                )
            }
            item { shape ->
                ActionRow(
                    title = stringResource(R.string.nfctools_op_format), supportingText = stringResource(R.string.nfctools_op_format_hint),
                    icon = Icons.Rounded.CleaningServices, shape = shape, onClick = { session.arm(PendingOp.Format) },
                )
            }
            item { shape ->
                ActionRow(
                    title = stringResource(R.string.nfctools_op_lock), supportingText = stringResource(R.string.nfctools_op_lock_hint),
                    icon = Icons.Rounded.Lock, shape = shape, onClick = { confirmLock = true },
                )
            }
        }
    }

    if (confirmLock) {
        ConfirmationDialog(
            title = stringResource(R.string.nfctools_lock_title),
            message = stringResource(R.string.nfctools_lock_message),
            confirmLabel = stringResource(R.string.nfctools_lock_confirm),
            onConfirm = { confirmLock = false; session.arm(PendingOp.Lock) },
            onDismiss = { confirmLock = false },
            destructive = true,
            icon = Icons.Rounded.Lock,
        )
    }
    picker?.let { able ->
        NfcTargetPicker(
            title = stringResource(if (able) R.string.nfctools_kind_action else R.string.nfctools_app_choose),
            appsOnly = !able,
            onPick = { target ->
                form = when {
                    !able && target is ButtonTarget.App -> form.copy(pkg = target.packageName)
                    able -> form.copy(target = NfcPayloads.targetUri(target))
                    else -> form
                }
                picker = null
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun Field(
    value: String,
    onValue: (String) -> Unit,
    @StringRes label: Int,
    error: Boolean,
    @StringRes errorText: Int,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(stringResource(label)) },
        isError = error,
        supportingText = if (error && errorText != 0) { { Text(stringResource(errorText)) } } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        modifier = Modifier.fillMaxWidth(),
    )
}
