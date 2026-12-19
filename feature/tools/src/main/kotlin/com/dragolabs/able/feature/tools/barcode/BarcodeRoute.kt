package com.dragolabs.able.feature.tools.barcode

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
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
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs
import com.dragolabs.able.feature.tools.common.ToolsSearchField
import java.util.Date
import kotlinx.coroutines.launch

/**
 * Codes and cards (QR-001, QR-002, WALLET-001; ideas from Atharok Barcode Scanner, GPL-3.0, and
 * the light part of OSS Card Wallet, MIT): scan every common 1D/2D format with the camera or from
 * an image, act on what the code contains, keep a searchable history with favourites, create
 * styled codes, and keep loyalty cards to show at the till. Offline; CAMERA is asked only when the
 * camera opens.
 */
@Composable
fun BarcodeRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BarcodeStore(context) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val history = remember { mutableStateListOf<ScanResult>().apply { addAll(store.history()) } }
    val cards = remember { mutableStateListOf<WalletCard>().apply { addAll(store.cards()) } }
    var detail by remember { mutableStateOf<ScanResult?>(null) }
    var cardDraft by remember { mutableStateOf<WalletCard?>(null) }
    var scanForCard by remember { mutableStateOf(false) }
    // "Scan a card": the next scanned code opens the card editor (WALLET-001).
    var pendingCard by remember { mutableStateOf(false) }

    fun record(r: ScanResult): ScanResult {
        val existing = history.firstOrNull { it.text == r.text && it.format == r.format }
        val entry = r.copy(favorite = existing?.favorite == true)
        history.removeAll { it.text == r.text && it.format == r.format }
        history.add(0, entry)
        store.saveHistory(history)
        return entry
    }
    fun update(old: ScanResult, new: ScanResult) {
        val i = history.indexOf(old)
        if (i >= 0) history[i] = new
        store.saveHistory(history)
    }
    fun saveCard(card: WalletCard) {
        val i = cards.indexOfFirst { it.id == card.id }
        if (i >= 0) cards[i] = card else cards.add(card)
        store.saveCards(cards)
        cardDraft = null
        tab = 2
    }
    fun draftFrom(r: ScanResult) = WalletCard(
        System.currentTimeMillis(), "", r.text,
        r.format.takeIf { it in WritableFormats } ?: "CODE_128",
        CardColors[history.size % CardColors.size],
    )
    val callbacks = ResultCallbacks(
        onSaveCard = { cardDraft = draftFrom(it) },
        onToggleFavorite = { r -> update(r, r.copy(favorite = !r.favorite)); if (detail == r) detail = r.copy(favorite = !r.favorite) },
    )

    if (showHistory) {
        BackHandler { showHistory = false }
        HistoryScreen(
            history = history,
            onBack = { showHistory = false },
            onOpen = { detail = it },
            onToggleFavorite = callbacks.onToggleFavorite,
            onClearAll = { history.clear(); store.saveHistory(history) },
            modifier = modifier,
        )
    } else {
        val title = stringResource(R.string.tools_barcode_title)
        AbleDetailScaffold(
            title = title,
            onBack = onBack,
            modifier = modifier,
            actions = {
                IconButton(onClick = { showHistory = true }) {
                    Icon(Icons.Rounded.History, contentDescription = stringResource(R.string.barcode_history_all))
                }
                HelpButton(title = title, text = stringResource(R.string.barcode_help))
            },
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
                        onSelect = { tab = it },
                    )
                    when (tab) {
                        0 -> ScanTab(
                            store = store,
                            history = history,
                            startCamera = scanForCard,
                            onRecord = { r ->
                                val entry = record(r)
                                if (pendingCard) { pendingCard = false; cardDraft = draftFrom(r) }
                                entry
                            },
                            onOpen = { detail = it },
                            onShowHistory = { showHistory = true },
                            callbacks = callbacks,
                            onCameraStarted = { scanForCard = false },
                        )
                        1 -> CreateTab(onSaveToHistory = { record(it) })
                        else -> CardsTab(
                            cards = cards,
                            onScan = { scanForCard = true; pendingCard = true; tab = 0 },
                            onNew = { cardDraft = it },
                            onSave = ::saveCard,
                            onDelete = { c -> cards.removeAll { it.id == c.id }; store.saveCards(cards) },
                            onUsed = { c -> saveCardSilently(cards, store, c.copy(lastUsedMs = System.currentTimeMillis())) },
                        )
                    }
                }
            }
        }
    }
    detail?.let { r ->
        DetailSheet(
            result = history.firstOrNull { it.text == r.text && it.format == r.format } ?: r,
            callbacks = callbacks,
            onDelete = { history.removeAll { it.text == r.text && it.format == r.format }; store.saveHistory(history); detail = null },
            onDismiss = { detail = null },
        )
    }
    cardDraft?.let { CardEditor(it, isNew = cards.none { c -> c.id == it.id }, onSave = ::saveCard, onDelete = null, onDismiss = { cardDraft = null }) }
}

private fun saveCardSilently(cards: SnapshotStateList<WalletCard>, store: BarcodeStore, card: WalletCard) {
    val i = cards.indexOfFirst { it.id == card.id }
    if (i >= 0) cards[i] = card
    store.saveCards(cards)
}

internal class ResultCallbacks(val onSaveCard: (ScanResult) -> Unit, val onToggleFavorite: (ScanResult) -> Unit)

@Composable
private fun ScanTab(
    store: BarcodeStore,
    history: List<ScanResult>,
    startCamera: Boolean,
    onRecord: (ScanResult) -> ScanResult,
    onOpen: (ScanResult) -> Unit,
    onShowHistory: () -> Unit,
    callbacks: ResultCallbacks,
    onCameraStarted: () -> Unit,
) {
    val context = LocalContext.current
    var prefs by remember { mutableStateOf(store.scannerPrefs()) }
    var scanning by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<ScanResult?>(null) }
    val session = remember { mutableStateListOf<ScanResult>() }
    var notFound by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    val feedback = remember { ScanFeedback(context) }
    DisposableEffect(Unit) { onDispose { feedback.release() } }

    fun onScanned(r: ScanResult) {
        feedback.play(prefs)
        val entry = onRecord(r)
        current = entry
        notFound = false
        if (prefs.continuous && r.source == ScanSource.CAMERA) {
            session.removeAll { it.text == r.text }
            session.add(0, entry)
        } else {
            scanning = false
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scanning = granted
        denied = !granted
    }
    fun openCamera() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanning = true
        else permission.launch(Manifest.permission.CAMERA)
    }
    if (startCamera) {
        DisposableEffect(Unit) { openCamera(); onCameraStarted(); onDispose { } }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) decodeImage(context, uri)?.let(::onScanned) ?: run { notFound = true }
    }

    AbleCard(title = stringResource(R.string.barcode_scan_title), icon = Icons.Rounded.QrCodeScanner, style = AbleCardStyle.Outlined) {
        if (scanning) CameraScanner(continuous = prefs.continuous, onResult = ::onScanned)
        AbleButtonFlow {
            AbleButton(onClick = { if (scanning) scanning = false else openCamera() }) {
                Icon(Icons.Rounded.PhotoCamera, contentDescription = null)
                Text(stringResource(if (scanning) R.string.barcode_camera_stop else R.string.barcode_camera), Modifier.padding(start = AbleSpacing.sm))
            }
            AbleOutlinedButton(onClick = { imagePicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                Icon(Icons.Rounded.Image, contentDescription = null)
                Text(stringResource(R.string.barcode_from_image), Modifier.padding(start = AbleSpacing.sm))
            }
        }
        if (scanning) ToolNote(stringResource(R.string.barcode_camera_hint))
        if (denied) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_camera_denied))
        if (notFound) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.barcode_not_found))
    }
    if (prefs.continuous && session.isNotEmpty()) {
        AbleCard(
            title = stringResource(R.string.barcode_session_title, session.size),
            icon = Icons.Rounded.Repeat,
            style = AbleCardStyle.Outlined,
            trailing = { AbleTextButton(onClick = { session.clear() }) { Text(stringResource(R.string.barcode_clear)) } },
        ) {
            ListGroup {
                session.forEach { r ->
                    item { shape -> HistoryRow(r, shape, onClick = { onOpen(r) }, onToggleFavorite = null) }
                }
            }
        }
    }
    current?.let { ResultCard(it, callbacks) }
    AbleCard(title = stringResource(R.string.barcode_options_title), icon = Icons.Rounded.Tune, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.barcode_opt_continuous),
                    supportingText = stringResource(R.string.barcode_opt_continuous_summary),
                    checked = prefs.continuous,
                    onCheckedChange = { prefs = prefs.copy(continuous = it); store.saveScannerPrefs(prefs) },
                    icon = Icons.Rounded.Repeat,
                    shape = shape,
                )
            }
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.barcode_opt_beep),
                    checked = prefs.beep,
                    onCheckedChange = { prefs = prefs.copy(beep = it); store.saveScannerPrefs(prefs) },
                    icon = Icons.Rounded.VolumeUp,
                    shape = shape,
                )
            }
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.barcode_opt_vibrate),
                    checked = prefs.vibrate,
                    onCheckedChange = { prefs = prefs.copy(vibrate = it); store.saveScannerPrefs(prefs) },
                    icon = Icons.Rounded.Vibration,
                    shape = shape,
                )
            }
        }
    }
    if (history.isNotEmpty()) {
        AbleCard(
            title = stringResource(R.string.barcode_history),
            icon = Icons.Rounded.History,
            style = AbleCardStyle.Outlined,
            trailing = { AbleTextButton(onClick = onShowHistory) { Text(stringResource(R.string.barcode_history_all)) } },
        ) {
            ListGroup {
                history.take(5).forEach { h ->
                    item { shape -> HistoryRow(h, shape, onClick = { onOpen(h) }, onToggleFavorite = callbacks.onToggleFavorite) }
                }
            }
        }
    }
}

@Composable
internal fun HistoryRow(r: ScanResult, shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit, onToggleFavorite: ((ScanResult) -> Unit)?) {
    val content = r.content
    ActionRow(
        title = previewLine(content),
        supportingText = buildString {
            append(stringResource(content.labelRes())).append(" · ").append(formatLabel(r.format))
            if (r.timeMs > 0) append(" · ").append(formatTime(r.timeMs))
            if (r.source == ScanSource.CREATED) append(" · ").append(stringResource(R.string.barcode_source_created))
        },
        icon = content.icon(),
        shape = shape,
        showChevron = false,
        trailing = onToggleFavorite?.let { toggle ->
            {
                IconButton(onClick = { toggle(r) }) {
                    Icon(
                        if (r.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = stringResource(if (r.favorite) R.string.barcode_unfavorite else R.string.barcode_favorite),
                    )
                }
            }
        },
        onClick = onClick,
    )
}

internal fun previewLine(c: ScanContent): String = when (c) {
    is ScanContent.Url -> c.url
    is ScanContent.Wifi -> c.ssid
    is ScanContent.Contact -> c.card.name.ifBlank { c.card.phones.firstOrNull() ?: c.card.emails.firstOrNull() ?: c.raw }
    is ScanContent.Geo -> c.query ?: "%.5f, %.5f".format(c.latitude, c.longitude)
    is ScanContent.Email -> c.to
    is ScanContent.Sms -> c.number
    is ScanContent.Phone -> c.number
    is ScanContent.Event -> c.event.summary
    is ScanContent.Product -> c.code
    is ScanContent.Text -> c.raw
}.lines().first().take(80)

internal fun formatTime(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(Date(ms))

internal fun ScanContent.labelRes(): Int = when (this) {
    is ScanContent.Url -> R.string.barcode_kind_url
    is ScanContent.Wifi -> R.string.barcode_kind_wifi
    is ScanContent.Contact -> R.string.barcode_kind_contact
    is ScanContent.Geo -> R.string.barcode_kind_geo
    is ScanContent.Email -> R.string.barcode_kind_email
    is ScanContent.Sms -> R.string.barcode_kind_sms
    is ScanContent.Phone -> R.string.barcode_kind_phone
    is ScanContent.Event -> R.string.barcode_kind_event
    is ScanContent.Product -> R.string.barcode_kind_product
    is ScanContent.Text -> R.string.barcode_kind_text
}

internal fun ScanContent.icon(): ImageVector = when (this) {
    is ScanContent.Url -> Icons.Rounded.Link
    is ScanContent.Wifi -> Icons.Rounded.Wifi
    is ScanContent.Contact -> Icons.Rounded.Person
    is ScanContent.Geo -> Icons.Rounded.Place
    is ScanContent.Email -> Icons.Rounded.Email
    is ScanContent.Sms -> Icons.Rounded.Sms
    is ScanContent.Phone -> Icons.Rounded.Phone
    is ScanContent.Event -> Icons.Rounded.CalendarMonth
    is ScanContent.Product -> Icons.Rounded.ShoppingCart
    is ScanContent.Text -> Icons.Rounded.TextFields
}

/** What the code contains, with the actions that make sense for it (QR-001). */
@Composable
internal fun ResultCard(r: ScanResult, callbacks: ResultCallbacks, extra: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val content = r.content
    var message by remember(r) { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val noApp = stringResource(R.string.barcode_no_app)
    val copied = stringResource(R.string.barcode_copied)
    val gpsSaved = stringResource(R.string.barcode_geo_saved)
    val gpsFailed = stringResource(R.string.barcode_geo_failed)
    val defaultLabel = stringResource(R.string.barcode_geo_label)
    fun run(ok: Boolean) { message = if (ok) null else StatusLevel.WARNING to noApp }

    AbleCard(title = stringResource(content.labelRes()), icon = content.icon(), style = AbleCardStyle.Outlined) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
            StatusPill(text = formatLabel(r.format), level = StatusLevel.INFO)
            if (r.timeMs > 0) StatusPill(text = formatTime(r.timeMs), level = StatusLevel.INFO)
        }
        val fields = fieldsOf(content)
        ListGroup {
            fields.forEach { (labelRes, value) ->
                item { shape -> ActionRow(title = value, supportingText = stringResource(labelRes), shape = shape, showChevron = false) }
            }
        }
        if (content is ScanContent.Url) {
            ToolNote(stringResource(if (content.url.startsWith("http://", true)) R.string.barcode_url_insecure else R.string.barcode_url_warning))
        }
        AbleButtonFlow {
            when (content) {
                is ScanContent.Url -> ActionButton(Icons.Rounded.OpenInNew, R.string.barcode_open, primary = true) { run(BarcodeActions.openUrl(context, content.url)) }
                is ScanContent.Wifi -> {
                    ActionButton(Icons.Rounded.Wifi, R.string.barcode_wifi_connect, primary = true) { run(BarcodeActions.connectWifi(context, content)) }
                    if (content.password.isNotEmpty()) {
                        ActionButton(Icons.Rounded.ContentCopy, R.string.barcode_wifi_copy) { BarcodeActions.copy(context, content.password); message = StatusLevel.SUCCESS to copied }
                    }
                }
                is ScanContent.Contact -> {
                    ActionButton(Icons.Rounded.PersonAdd, R.string.barcode_contact_add, primary = true) { run(BarcodeActions.addContact(context, content.card)) }
                    content.card.phones.firstOrNull()?.let { p -> ActionButton(Icons.Rounded.Call, R.string.barcode_phone_dial) { run(BarcodeActions.dial(context, p)) } }
                    content.card.emails.firstOrNull()?.let { m ->
                        ActionButton(Icons.Rounded.Email, R.string.barcode_email_write) { run(BarcodeActions.email(context, ScanContent.Email(m, m, "", ""))) }
                    }
                }
                is ScanContent.Geo -> {
                    ActionButton(Icons.Rounded.Map, R.string.barcode_geo_open, primary = true) { run(BarcodeActions.openMap(context, content)) }
                    ActionButton(Icons.Rounded.Place, R.string.barcode_geo_save) {
                        scope.launch {
                            val ok = BarcodeActions.saveGpsPoint(context, content, defaultLabel)
                            message = if (ok) StatusLevel.SUCCESS to gpsSaved else StatusLevel.WARNING to gpsFailed
                        }
                    }
                }
                is ScanContent.Email -> ActionButton(Icons.Rounded.Email, R.string.barcode_email_write, primary = true) { run(BarcodeActions.email(context, content)) }
                is ScanContent.Sms -> ActionButton(Icons.Rounded.Sms, R.string.barcode_sms_write, primary = true) { run(BarcodeActions.sms(context, content)) }
                is ScanContent.Phone -> ActionButton(Icons.Rounded.Call, R.string.barcode_phone_dial, primary = true) { run(BarcodeActions.dial(context, content.number)) }
                is ScanContent.Event -> ActionButton(Icons.Rounded.CalendarMonth, R.string.barcode_event_add, primary = true) { run(BarcodeActions.addEvent(context, content.event)) }
                is ScanContent.Product -> ActionButton(Icons.Rounded.Search, R.string.barcode_search, primary = true) { run(BarcodeActions.webSearch(context, content.code)) }
                is ScanContent.Text -> Unit
            }
            ActionButton(Icons.Rounded.ContentCopy, R.string.barcode_copy) { BarcodeActions.copy(context, r.text); message = StatusLevel.SUCCESS to copied }
            ActionButton(Icons.Rounded.Share, R.string.barcode_share_text) { run(BarcodeActions.shareText(context, r.text)) }
            if (content is ScanContent.Product || content is ScanContent.Text || r.format !in MatrixFormats) {
                ActionButton(Icons.Rounded.CreditCard, R.string.barcode_save_card) { callbacks.onSaveCard(r) }
            }
            ActionButton(if (r.favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (r.favorite) R.string.barcode_unfavorite else R.string.barcode_favorite) {
                callbacks.onToggleFavorite(r)
            }
            extra?.invoke()
        }
        message?.let { (l, t) -> StatusBanner(level = l, title = t) }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: Int, primary: Boolean = false, onClick: () -> Unit) {
    val inner: @Composable () -> Unit = {
        Icon(icon, contentDescription = null)
        Text(stringResource(label), Modifier.padding(start = AbleSpacing.sm))
    }
    if (primary) AbleButton(onClick = onClick) { inner() } else AbleOutlinedButton(onClick = onClick) { inner() }
}

/** Label/value rows shown for each kind of content. */
@Composable
private fun fieldsOf(c: ScanContent): List<Pair<Int, String>> = buildList {
    when (c) {
        is ScanContent.Url -> add(R.string.barcode_field_address to c.url)
        is ScanContent.Wifi -> {
            add(R.string.barcode_field_ssid to c.ssid)
            add(
                R.string.barcode_field_security to stringResource(
                    when (c.security) {
                        WifiSecurity.WPA -> R.string.barcode_sec_wpa
                        WifiSecurity.SAE -> R.string.barcode_sec_wpa3
                        WifiSecurity.WEP -> R.string.barcode_sec_wep
                        WifiSecurity.NONE -> R.string.barcode_sec_none
                    },
                ),
            )
            if (c.password.isNotEmpty()) add(R.string.barcode_field_password to c.password)
            if (c.hidden) add(R.string.barcode_field_hidden to stringResource(R.string.barcode_yes))
        }
        is ScanContent.Contact -> {
            val k = c.card
            if (k.name.isNotBlank()) add(R.string.barcode_field_name to k.name)
            if (k.organization.isNotBlank()) add(R.string.barcode_field_org to k.organization)
            if (k.title.isNotBlank()) add(R.string.barcode_field_title to k.title)
            k.phones.forEach { add(R.string.barcode_field_phone to it) }
            k.emails.forEach { add(R.string.barcode_field_email to it) }
            if (k.address.isNotBlank()) add(R.string.barcode_field_address_postal to k.address)
            if (k.url.isNotBlank()) add(R.string.barcode_field_website to k.url)
            if (k.note.isNotBlank()) add(R.string.barcode_field_note to k.note)
        }
        is ScanContent.Geo -> {
            add(R.string.barcode_field_coords to "%.6f, %.6f".format(c.latitude, c.longitude))
            c.query?.let { add(R.string.barcode_field_place to it) }
        }
        is ScanContent.Email -> {
            add(R.string.barcode_field_to to c.to)
            if (c.subject.isNotBlank()) add(R.string.barcode_field_subject to c.subject)
            if (c.body.isNotBlank()) add(R.string.barcode_field_message to c.body)
        }
        is ScanContent.Sms -> {
            add(R.string.barcode_field_phone to c.number)
            if (c.body.isNotBlank()) add(R.string.barcode_field_message to c.body)
        }
        is ScanContent.Phone -> add(R.string.barcode_field_phone to c.number)
        is ScanContent.Event -> {
            val e = c.event
            if (e.summary.isNotBlank()) add(R.string.barcode_field_event_title to e.summary)
            e.startMs?.let { add(R.string.barcode_field_start to eventTime(it, e.allDay)) }
            e.endMs?.let { add(R.string.barcode_field_end to eventTime(it, e.allDay)) }
            if (e.location.isNotBlank()) add(R.string.barcode_field_place to e.location)
            if (e.description.isNotBlank()) add(R.string.barcode_field_note to e.description)
        }
        is ScanContent.Product -> add(R.string.barcode_field_code to c.code)
        is ScanContent.Text -> add(R.string.barcode_field_text to c.raw)
    }
}

private fun eventTime(ms: Long, allDay: Boolean): String =
    if (allDay) java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(Date(ms)) else formatTime(ms)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSheet(result: ScanResult, callbacks: ResultCallbacks, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = AbleSpacing.lg).padding(bottom = AbleSpacing.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            ResultCard(result, callbacks) {
                AbleOutlinedButton(onClick = { confirm = true }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null)
                    Text(stringResource(R.string.barcode_delete), Modifier.padding(start = AbleSpacing.sm))
                }
            }
            if (result.source == ScanSource.CREATED) ToolNote(stringResource(R.string.barcode_source_created_note))
        }
    }
    if (confirm) {
        ConfirmationDialog(
            title = stringResource(R.string.barcode_history_delete_title),
            message = stringResource(R.string.barcode_history_delete_message),
            confirmLabel = stringResource(R.string.barcode_delete),
            onConfirm = { confirm = false; onDelete() },
            onDismiss = { confirm = false },
            destructive = true,
            icon = Icons.Rounded.Delete,
        )
    }
}

private enum class HistoryFilter { ALL, FAVORITES, SCANNED, CREATED }

/** Full history (QR-001): search, favourites, filters, delete all. */
@Composable
private fun HistoryScreen(
    history: List<ScanResult>,
    onBack: () -> Unit,
    onOpen: (ScanResult) -> Unit,
    onToggleFavorite: (ScanResult) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var confirm by remember { mutableStateOf(false) }
    val q = query.trim()
    val filtered = history.filter { r ->
        when (filter) {
            HistoryFilter.ALL -> true
            HistoryFilter.FAVORITES -> r.favorite
            HistoryFilter.SCANNED -> r.source != ScanSource.CREATED
            HistoryFilter.CREATED -> r.source == ScanSource.CREATED
        } && (q.isEmpty() || r.text.contains(q, ignoreCase = true) || formatLabel(r.format).contains(q, ignoreCase = true))
    }.sortedByDescending { it.favorite }
    AbleDetailScaffold(
        title = stringResource(R.string.barcode_history),
        onBack = onBack,
        modifier = modifier,
        actions = {
            if (history.isNotEmpty()) {
                IconButton(onClick = { confirm = true }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = stringResource(R.string.barcode_history_clear))
                }
            }
        },
    ) { padding ->
        ReadableWidth {
            LazyColumn(contentPadding = screenContentPadding(padding), verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                item {
                    ToolsSearchField(query = query, onQueryChange = { query = it }, placeholder = stringResource(R.string.barcode_history_search))
                }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                        listOf(
                            HistoryFilter.ALL to R.string.barcode_filter_all,
                            HistoryFilter.FAVORITES to R.string.barcode_filter_favorites,
                            HistoryFilter.SCANNED to R.string.barcode_filter_scanned,
                            HistoryFilter.CREATED to R.string.barcode_filter_created,
                        ).forEach { (f, label) -> AbleFilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(stringResource(label)) }) }
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        EmptyState(
                            icon = Icons.Rounded.History,
                            title = stringResource(if (history.isEmpty()) R.string.barcode_history_empty else R.string.barcode_history_no_match),
                            message = if (history.isEmpty()) stringResource(R.string.barcode_history_empty_message) else null,
                        )
                    }
                } else {
                    item {
                        ListGroup {
                            filtered.forEach { r -> item { shape -> HistoryRow(r, shape, onClick = { onOpen(r) }, onToggleFavorite = onToggleFavorite) } }
                        }
                    }
                    item { ToolNote(stringResource(R.string.barcode_history_note)) }
                }
            }
        }
    }
    if (confirm) {
        ConfirmationDialog(
            title = stringResource(R.string.barcode_history_clear_title),
            message = stringResource(R.string.barcode_history_clear_message, history.size),
            confirmLabel = stringResource(R.string.barcode_history_clear),
            onConfirm = { confirm = false; onClearAll() },
            onDismiss = { confirm = false },
            destructive = true,
            icon = Icons.Rounded.DeleteSweep,
        )
    }
}
