package com.dragolabs.able.feature.tools.barcode

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Content types the generator has a form for (QR-002). */
internal enum class CreateType(val label: Int, val structured: Boolean) {
    TEXT(R.string.barcode_kind_text, false),
    URL(R.string.barcode_kind_url, false),
    WIFI(R.string.barcode_kind_wifi, true),
    CONTACT(R.string.barcode_kind_contact, true),
    EMAIL(R.string.barcode_kind_email, true),
    SMS(R.string.barcode_kind_sms, true),
    PHONE(R.string.barcode_kind_phone, true),
    GEO(R.string.barcode_kind_geo, true),
    EVENT(R.string.barcode_kind_event, true),
}

/** Form state, kept as strings so it survives rotation and is easy to bind. */
private class CreateForm {
    var text by mutableStateOf("")
    var url by mutableStateOf("")
    var ssid by mutableStateOf("")
    var password by mutableStateOf("")
    var security by mutableStateOf(WifiSecurity.WPA)
    var hidden by mutableStateOf(false)
    var name by mutableStateOf("")
    var org by mutableStateOf("")
    var jobTitle by mutableStateOf("")
    var phone by mutableStateOf("")
    var email by mutableStateOf("")
    var address by mutableStateOf("")
    var website by mutableStateOf("")
    var note by mutableStateOf("")
    var subject by mutableStateOf("")
    var body by mutableStateOf("")
    var lat by mutableStateOf("")
    var lon by mutableStateOf("")
    var place by mutableStateOf("")
    var start by mutableStateOf<Long?>(null)
    var end by mutableStateOf<Long?>(null)
    var allDay by mutableStateOf(false)

    fun payload(type: CreateType): String? = when (type) {
        CreateType.TEXT -> text.ifEmpty { null }
        CreateType.URL -> BarcodeContent.url(url).ifEmpty { null }
        CreateType.WIFI -> if (ssid.isBlank() || (security != WifiSecurity.NONE && password.isEmpty())) null else BarcodeContent.wifi(ssid, password, security, hidden)
        CreateType.CONTACT -> if (name.isBlank() && phone.isBlank() && email.isBlank()) null else BarcodeContent.vCard(
            ContactCard(name, org, jobTitle, listOf(phone).filter(String::isNotBlank), listOf(email).filter(String::isNotBlank), address, website, note),
        )
        CreateType.EMAIL -> if ('@' !in email) null else BarcodeContent.email(email, subject, body)
        CreateType.SMS -> if (phone.isBlank()) null else BarcodeContent.sms(phone, body)
        CreateType.PHONE -> if (phone.none(Char::isDigit)) null else BarcodeContent.phone(phone)
        CreateType.GEO -> {
            val la = lat.replace(',', '.').toDoubleOrNull()
            val lo = lon.replace(',', '.').toDoubleOrNull()
            if (la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0) null else BarcodeContent.geo(la, lo, place)
        }
        CreateType.EVENT -> if (subject.isBlank() || start == null) null else BarcodeContent.event(
            CalendarEvent(subject, start, end?.takeIf { e -> e >= start!! }, allDay, place, body),
        )
    }
}

/** Preset colour pairs: foreground on white unless the background is set separately. */
private val Palette = listOf(
    0xFF000000, 0xFF1A237E, 0xFF0D47A1, 0xFF006064, 0xFF1B5E20, 0xFF4A148C, 0xFFB71C1C, 0xFFE65100, 0xFF3E2723, 0xFFFFFFFF,
    0xFFFFF8E1, 0xFFE3F2FD, 0xFFFCE4EC,
).map { it.toInt() }

@Composable
internal fun CreateTab(onSaveToHistory: (ScanResult) -> Unit) {
    val context = LocalContext.current
    val form = remember { CreateForm() }
    var type by rememberSaveable { mutableStateOf(CreateType.TEXT) }
    var format by rememberSaveable { mutableStateOf("QR_CODE") }
    var fg by rememberSaveable { mutableStateOf(0xFF000000.toInt()) }
    var bg by rememberSaveable { mutableStateOf(0xFFFFFFFF.toInt()) }
    var ec by rememberSaveable { mutableStateOf(ErrorCorrectionLevel.M) }
    var margin by rememberSaveable { mutableStateOf(4) }
    var sizePx by rememberSaveable { mutableStateOf(1024) }
    var modules by rememberSaveable { mutableStateOf(ModuleStyle.SQUARE) }
    var finder by rememberSaveable { mutableStateOf(FinderStyle.SQUARE) }
    var logo by rememberSaveable { mutableStateOf(false) }
    var humanReadable by rememberSaveable { mutableStateOf(true) }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }

    val payload = form.payload(type)
    val style = CodeStyle(fg, bg, ec, margin, modules, finder, logo, humanReadable)
    val preview by produceState<Bitmap?>(null, payload, format, style) {
        value = payload?.let { p -> withContext(Dispatchers.Default) { renderCode(p, format, 720, style) } }
    }
    val full: () -> Bitmap? = { payload?.let { renderCode(it, format, sizePx, style) } }
    val savedMsg = stringResource(R.string.barcode_png_saved)
    val failedMsg = stringResource(R.string.barcode_png_failed)
    val copiedMsg = stringResource(R.string.barcode_copied)
    val historyMsg = stringResource(R.string.barcode_saved_history)
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) {
            val ok = full()?.let { BarcodeActions.savePng(context, uri, it) } == true
            message = if (ok) StatusLevel.SUCCESS to savedMsg else StatusLevel.WARNING to failedMsg
        }
    }

    // 1. What to encode.
    AbleCard(title = stringResource(R.string.barcode_create_content), icon = Icons.Rounded.TextFields, style = AbleCardStyle.Outlined) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
            CreateType.entries.forEach { t ->
                AbleFilterChip(
                    selected = type == t,
                    onClick = {
                        type = t
                        if (t.structured && format !in MatrixFormats) format = "QR_CODE"
                    },
                    label = { Text(stringResource(t.label)) },
                )
            }
        }
        CreateFields(type, form)
    }

    // 2. Format and preview.
    AbleCard(title = stringResource(R.string.barcode_create_title), icon = Icons.Rounded.QrCode2, style = AbleCardStyle.Outlined) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
            WritableFormats.filter { !type.structured || it in MatrixFormats }.forEach { f ->
                AbleFilterChip(selected = format == f, onClick = { format = f }, label = { Text(formatLabel(f)) })
            }
        }
        formatRule(format)?.let { ToolNote(stringResource(ruleText(it))) }
        when {
            payload == null -> ToolNote(stringResource(R.string.barcode_create_hint))
            preview == null -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_invalid))
            else -> preview?.let { bmp ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = stringResource(R.string.barcode_preview),
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                    )
                }
            }
        }
        val ratio = contrastRatio(fg, bg)
        if (ratio < 3.0) {
            StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_contrast_low), message = stringResource(R.string.barcode_contrast_low_message, ratio))
        } else if (isLight(fg) && !isLight(bg)) {
            StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.barcode_inverted), message = stringResource(R.string.barcode_inverted_message))
        }
        if (payload != null && preview != null) {
            AbleButtonFlow {
                AbleButton(onClick = { full()?.let { BarcodeActions.shareImage(context, it) } }) {
                    Icon(Icons.Rounded.Share, contentDescription = null)
                    Text(stringResource(R.string.barcode_share), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = { saver.launch("able-code.png") }) {
                    Icon(Icons.Rounded.Save, contentDescription = null)
                    Text(stringResource(R.string.barcode_save_png), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = { BarcodeActions.copy(context, payload); message = StatusLevel.SUCCESS to copiedMsg }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                    Text(stringResource(R.string.barcode_copy), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = { onSaveToHistory(ScanResult(payload, format, source = ScanSource.CREATED)); message = StatusLevel.SUCCESS to historyMsg }) {
                    Icon(Icons.Rounded.History, contentDescription = null)
                    Text(stringResource(R.string.barcode_save_history), Modifier.padding(start = AbleSpacing.sm))
                }
            }
        }
        message?.let { (l, t) -> StatusBanner(level = l, title = t) }
    }

    // 3. Appearance.
    AbleCard(title = stringResource(R.string.barcode_style_title), icon = Icons.Rounded.Palette, style = AbleCardStyle.Outlined) {
        Label(R.string.barcode_style_foreground)
        ColorPicker(fg) { fg = it }
        Label(R.string.barcode_style_background)
        ColorPicker(bg) { bg = it }
        AbleOutlinedButton(onClick = { val t = fg; fg = bg; bg = t }) {
            Icon(Icons.Rounded.SwapVert, contentDescription = null)
            Text(stringResource(R.string.barcode_style_swap), Modifier.padding(start = AbleSpacing.sm))
        }
        if (format == "QR_CODE") {
            Label(R.string.barcode_style_modules)
            ChipRow(
                ModuleStyle.entries, modules, { modules = it },
                mapOf(ModuleStyle.SQUARE to R.string.barcode_style_square, ModuleStyle.ROUNDED to R.string.barcode_style_rounded, ModuleStyle.DOTS to R.string.barcode_style_dots),
            )
            Label(R.string.barcode_style_finder)
            ChipRow(
                FinderStyle.entries, finder, { finder = it },
                mapOf(FinderStyle.SQUARE to R.string.barcode_style_square, FinderStyle.ROUNDED to R.string.barcode_style_rounded, FinderStyle.CIRCLE to R.string.barcode_style_circle),
            )
            Label(R.string.barcode_style_ec)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                listOf(
                    ErrorCorrectionLevel.L to "L · 7%", ErrorCorrectionLevel.M to "M · 15%",
                    ErrorCorrectionLevel.Q to "Q · 25%", ErrorCorrectionLevel.H to "H · 30%",
                ).forEach { (lvl, txt) ->
                    AbleFilterChip(selected = (if (logo) ErrorCorrectionLevel.H else ec) == lvl, enabled = !logo, onClick = { ec = lvl }, label = { Text(txt) })
                }
            }
            ListGroup {
                item { shape ->
                    SwitchRow(
                        title = stringResource(R.string.barcode_style_logo),
                        supportingText = stringResource(R.string.barcode_style_logo_summary),
                        checked = logo,
                        onCheckedChange = { logo = it },
                        shape = shape,
                    )
                }
            }
        }
        if (format !in MatrixFormats) {
            ListGroup {
                item { shape ->
                    SwitchRow(title = stringResource(R.string.barcode_style_text), checked = humanReadable, onCheckedChange = { humanReadable = it }, shape = shape)
                }
            }
        }
        Label(R.string.barcode_style_margin, margin)
        Slider(value = margin.toFloat(), onValueChange = { margin = it.toInt() }, valueRange = 0f..10f, steps = 9)
        Label(R.string.barcode_style_size, sizePx)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            listOf(512, 1024, 2048).forEach { s -> AbleFilterChip(selected = sizePx == s, onClick = { sizePx = s }, label = { Text("$s px") }) }
        }
        if (margin < 2 && format == "QR_CODE") ToolNote(stringResource(R.string.barcode_style_margin_note))
    }
}

internal fun ruleText(r: FormatRule) = when (r) {
    FormatRule.EAN13 -> R.string.barcode_rule_ean13
    FormatRule.EAN8 -> R.string.barcode_rule_ean8
    FormatRule.UPCA -> R.string.barcode_rule_upca
    FormatRule.UPCE -> R.string.barcode_rule_upce
    FormatRule.ITF -> R.string.barcode_rule_itf
    FormatRule.CODABAR -> R.string.barcode_rule_codabar
    FormatRule.CODE39 -> R.string.barcode_rule_code39
    FormatRule.ASCII -> R.string.barcode_rule_ascii
}

@Composable
private fun Label(res: Int, vararg args: Any) =
    Text(stringResource(res, *args), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun <T> ChipRow(values: List<T>, selected: T, onSelect: (T) -> Unit, labels: Map<T, Int>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        values.forEach { v -> AbleFilterChip(selected = v == selected, onClick = { onSelect(v) }, label = { Text(stringResource(labels.getValue(v))) }) }
    }
}

/** Swatches plus a hex field (QR-002 custom colours). */
@Composable
internal fun ColorPicker(color: Int, swatches: List<Int> = Palette, onColor: (Int) -> Unit) {
    var hex by remember(color) { mutableStateOf(hexOf(color)) }
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            swatches.forEach { c ->
                val selected = c == color
                Box(
                    Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                        .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable(onClickLabel = hexOf(c)) { onColor(c) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = if (isLight(c)) Color.Black else Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
        OutlinedTextField(
            value = hex,
            onValueChange = { v -> hex = v.take(9); parseHexColor(v)?.let { onColor(it or (0xFF shl 24)) } },
            label = { Text(stringResource(R.string.barcode_style_hex)) },
            isError = parseHexColor(hex) == null,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, keyboard: KeyboardType = KeyboardType.Text, singleLine: Boolean = true, password: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CreateFields(type: CreateType, f: CreateForm) {
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        when (type) {
            CreateType.TEXT -> Field(f.text, { f.text = it }, R.string.barcode_content, singleLine = false)
            CreateType.URL -> Field(f.url, { f.url = it }, R.string.barcode_field_address, KeyboardType.Uri)
            CreateType.WIFI -> {
                Field(f.ssid, { f.ssid = it }, R.string.barcode_field_ssid)
                ChipRow(
                    listOf(WifiSecurity.WPA, WifiSecurity.SAE, WifiSecurity.WEP, WifiSecurity.NONE), f.security, { f.security = it },
                    mapOf(WifiSecurity.WPA to R.string.barcode_sec_wpa, WifiSecurity.SAE to R.string.barcode_sec_wpa3, WifiSecurity.WEP to R.string.barcode_sec_wep, WifiSecurity.NONE to R.string.barcode_sec_none),
                )
                if (f.security != WifiSecurity.NONE) Field(f.password, { f.password = it }, R.string.barcode_field_password, KeyboardType.Password)
                ListGroup { item { shape -> SwitchRow(title = stringResource(R.string.barcode_field_hidden), checked = f.hidden, onCheckedChange = { f.hidden = it }, shape = shape) } }
                ToolNote(stringResource(R.string.barcode_wifi_create_note))
            }
            CreateType.CONTACT -> {
                Field(f.name, { f.name = it }, R.string.barcode_field_name)
                Field(f.phone, { f.phone = it }, R.string.barcode_field_phone, KeyboardType.Phone)
                Field(f.email, { f.email = it }, R.string.barcode_field_email, KeyboardType.Email)
                Field(f.org, { f.org = it }, R.string.barcode_field_org)
                Field(f.jobTitle, { f.jobTitle = it }, R.string.barcode_field_title)
                Field(f.address, { f.address = it }, R.string.barcode_field_address_postal)
                Field(f.website, { f.website = it }, R.string.barcode_field_website, KeyboardType.Uri)
                Field(f.note, { f.note = it }, R.string.barcode_field_note, singleLine = false)
            }
            CreateType.EMAIL -> {
                Field(f.email, { f.email = it }, R.string.barcode_field_to, KeyboardType.Email)
                Field(f.subject, { f.subject = it }, R.string.barcode_field_subject)
                Field(f.body, { f.body = it }, R.string.barcode_field_message, singleLine = false)
            }
            CreateType.SMS -> {
                Field(f.phone, { f.phone = it }, R.string.barcode_field_phone, KeyboardType.Phone)
                Field(f.body, { f.body = it }, R.string.barcode_field_message, singleLine = false)
            }
            CreateType.PHONE -> Field(f.phone, { f.phone = it }, R.string.barcode_field_phone, KeyboardType.Phone)
            CreateType.GEO -> {
                Field(f.lat, { f.lat = it }, R.string.barcode_field_lat, KeyboardType.Decimal)
                Field(f.lon, { f.lon = it }, R.string.barcode_field_lon, KeyboardType.Decimal)
                Field(f.place, { f.place = it }, R.string.barcode_field_place)
            }
            CreateType.EVENT -> {
                Field(f.subject, { f.subject = it }, R.string.barcode_field_event_title)
                ListGroup { item { shape -> SwitchRow(title = stringResource(R.string.barcode_field_all_day), checked = f.allDay, onCheckedChange = { f.allDay = it }, shape = shape) } }
                DateTimeButton(R.string.barcode_field_start, f.start, f.allDay) { f.start = it; if (f.end == null || f.end!! < it) f.end = it + 3_600_000 }
                DateTimeButton(R.string.barcode_field_end, f.end, f.allDay) { f.end = it }
                Field(f.place, { f.place = it }, R.string.barcode_field_place)
                Field(f.body, { f.body = it }, R.string.barcode_field_note, singleLine = false)
            }
        }
    }
}

/** System date (and time) pickers; the chosen moment is kept in epoch ms. */
@Composable
private fun DateTimeButton(label: Int, value: Long?, dateOnly: Boolean, onPick: (Long) -> Unit) {
    val context = LocalContext.current
    AbleOutlinedButton(
        onClick = {
            val cal = Calendar.getInstance().apply { value?.let { timeInMillis = it } }
            DatePickerDialog(context, { _, y, m, d ->
                cal.set(y, m, d)
                if (dateOnly) {
                    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    onPick(cal.timeInMillis)
                } else {
                    TimePickerDialog(context, { _, h, min ->
                        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, min); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                        onPick(cal.timeInMillis)
                    }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(context)).show()
                }
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(label) + ": " + (
                value?.let {
                    if (dateOnly) java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it)) else formatTime(it)
                } ?: stringResource(R.string.barcode_pick)
                ),
        )
    }
}
