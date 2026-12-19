package com.dragolabs.able.feature.tools.obd

import kotlin.coroutines.cancellation.CancellationException
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import com.dragolabs.able.core.designsystem.component.AbleSharedBounds
import com.dragolabs.able.core.designsystem.component.LocalAbleAnimatedVisibilityScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.automirrored.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Garage
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dragolabs.able.core.data.ableViewModelFactory
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilledTonalButton
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ActionTile
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.InlineLoading
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.core.designsystem.theme.LocalAbleReducedMotion
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.MessageEffect
import kotlinx.coroutines.launch

private fun obdSharedKey(section: ObdSection) = "obd/section/${section.name}"

/** True when the UI language is Italian (resource `obd_lang`), used for [Txt] texts. */
val LocalObdItalian = compositionLocalOf { false }

@Composable
fun Txt.text(): String = get(LocalObdItalian.current)

enum class ObdSection(val titleRes: Int, val icon: ImageVector, val needsConnection: Boolean) {
    HOME(R.string.tools_obd_title, Icons.Rounded.DirectionsCar, false),
    CONNECT(R.string.obd_section_connect, Icons.Rounded.Bluetooth, false),
    DTC(R.string.obd_section_dtc, Icons.Rounded.ErrorOutline, true),
    READINESS(R.string.obd_section_readiness, Icons.Rounded.Checklist, true),
    LIVE(R.string.obd_section_live, Icons.AutoMirrored.Rounded.ShowChart, true),
    DASHBOARD(R.string.obd_section_dashboard, Icons.Rounded.Speed, true),
    TRIP(R.string.obd_section_trip, Icons.Rounded.LocalGasStation, true),
    PERFORMANCE(R.string.obd_section_performance, Icons.Rounded.Timer, true),
    RECORD(R.string.obd_section_record, Icons.Rounded.FiberManualRecord, false),
    INFO(R.string.obd_section_info, Icons.Rounded.Info, true),
    ECUS(R.string.obd_section_ecus, Icons.Rounded.Memory, true),
    MODE06(R.string.obd_section_mode06, Icons.Rounded.Science, true),
    CUSTOM(R.string.obd_section_custom, Icons.Rounded.DataObject, false),
    GARAGE(R.string.obd_section_garage, Icons.Rounded.Garage, false),
    TERMINAL(R.string.obd_section_terminal, Icons.Rounded.Terminal, true),
}

/** Car diagnostics tool (OBD-001..OBD-012): ELM327 adapters over Bluetooth, BLE or Wi-Fi. */
@Composable
fun ObdRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: ObdViewModel = viewModel(factory = ableViewModelFactory { container -> ObdViewModel(container.appContext) })
    val italian = stringResource(R.string.obd_lang) == "it"
    var section by rememberSaveable { mutableStateOf(ObdSection.HOME) }
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val conn by viewModel.conn.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    MessageEffect(ui.message, snackbar, viewModel::consumeMessage)

    // Seekable so the section follows the predictive back gesture (shrinks back into its tile as
    // the finger moves) and settles or reverts when the gesture commits or is cancelled.
    val transitionState = remember { SeekableTransitionState(section) }
    val transition = rememberTransition(transitionState, label = "obdSection")
    val scope = rememberCoroutineScope()
    LaunchedEffect(section) {
        if (transitionState.currentState != section || transitionState.targetState != section) transitionState.animateTo(section)
    }
    val playbackOpen = section == ObdSection.RECORD && ui.playback != null
    BackHandler(enabled = playbackOpen) { viewModel.closePlayback() }
    PredictiveBackHandler(enabled = section != ObdSection.HOME && !playbackOpen) { progress ->
        val from = section
        try {
            progress.collect { event -> transitionState.seekTo(event.progress, targetState = ObdSection.HOME) }
            section = ObdSection.HOME
        } catch (e: CancellationException) {
            scope.launch { transitionState.animateTo(from) }
            throw e
        }
    }
    // Leaving a connection-only screen when the link drops brings the user back to the status card.
    LaunchedEffect(conn) {
        // Picking an adapter returns to the status card, which shows the connection steps.
        if ((conn is ObdConnState.Connecting || conn is ObdConnState.Connected) && section == ObdSection.CONNECT) section = ObdSection.HOME
        if (conn !is ObdConnState.Connected && section.needsConnection) section = ObdSection.HOME
    }

    // One saved state (scroll position included) per section, so going back to the start
    // screen returns to where the user left it instead of the top (0.11).
    val stateHolder = rememberSaveableStateHolder()

    CompositionLocalProvider(LocalObdItalian provides italian) {
        transition.AnimatedContent(
            transitionSpec = {
                val back = targetState == ObdSection.HOME
                // Container transform like the quick-action cards: the tile grows into the section
                // (and shrinks back on back); the start screen stays put underneath.
                (EnterTransition.None togetherWith ExitTransition.None)
                    .apply { targetContentZIndex = if (back) -1f else 1f }
            },
            contentKey = { it.name },
            modifier = modifier,
        ) { shown ->
            val contentScope = this
            CompositionLocalProvider(LocalAbleAnimatedVisibilityScope provides contentScope) {
                stateHolder.SaveableStateProvider(shown.name) {
                    AbleSharedBounds(
                        key = if (shown == ObdSection.HOME) null else obdSharedKey(shown),
                        modifier = Modifier.fillMaxSize(),
                        isContainer = true,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        if (shown == ObdSection.DASHBOARD) {
                            DashboardScreen(viewModel = viewModel, onBack = { section = ObdSection.HOME })
                        } else {
                            ObdSectionScaffold(
                                shown = shown,
                                viewModel = viewModel,
                                ui = ui,
                                conn = conn,
                                snackbar = snackbar,
                                onBack = { if (shown == ObdSection.HOME) onBack() else section = ObdSection.HOME },
                                onOpen = { section = it },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ObdSectionScaffold(
    shown: ObdSection,
    viewModel: ObdViewModel,
    ui: ObdUiState,
    conn: ObdConnState,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onOpen: (ObdSection) -> Unit,
) {
    val help = when (shown) {
        ObdSection.HOME, ObdSection.CONNECT -> R.string.obd_help_text
        ObdSection.DTC -> R.string.obd_help_dtc
        ObdSection.READINESS -> R.string.obd_help_readiness
        ObdSection.LIVE, ObdSection.DASHBOARD -> R.string.obd_help_live
        ObdSection.TRIP -> R.string.obd_help_trip
        ObdSection.PERFORMANCE -> R.string.obd_help_performance
        ObdSection.RECORD -> R.string.obd_help_record
        ObdSection.INFO, ObdSection.ECUS -> R.string.obd_help_ecus
        ObdSection.MODE06 -> R.string.obd_help_mode06
        ObdSection.CUSTOM -> R.string.obd_help_custom
        ObdSection.GARAGE -> R.string.obd_help_garage
        ObdSection.TERMINAL -> R.string.obd_help_terminal
    }
    val title = stringResource(shown.titleRes)
    // Saved per section by the SaveableStateProvider around this scaffold.
    val scroll = rememberScrollState()
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        snackbarHostState = snackbar,
        actions = { HelpButton(title = title, text = stringResource(help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                modifier = Modifier
                    .verticalScroll(scroll)
                    .padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                when (shown) {
                    ObdSection.HOME -> HomeScreen(viewModel, conn, onOpen = onOpen)
                    ObdSection.CONNECT -> ConnectScreen(viewModel, ui)
                    ObdSection.DTC -> DtcScreen(viewModel, ui)
                    ObdSection.READINESS -> ReadinessScreen(viewModel, ui)
                    ObdSection.LIVE -> LiveScreen(viewModel)
                    ObdSection.TRIP -> TripScreen(viewModel)
                    ObdSection.PERFORMANCE -> PerformanceScreen(viewModel)
                    ObdSection.RECORD -> RecordScreen(viewModel, ui, conn is ObdConnState.Connected)
                    ObdSection.INFO -> InfoScreen(viewModel, ui, conn)
                    ObdSection.ECUS -> EcuScreen(viewModel, ui)
                    ObdSection.MODE06 -> Mode06Screen(viewModel, ui)
                    ObdSection.CUSTOM -> CustomPidsScreen(viewModel, conn is ObdConnState.Connected)
                    ObdSection.GARAGE -> GarageScreen(viewModel)
                    ObdSection.TERMINAL -> TerminalScreen(viewModel, ui)
                    ObdSection.DASHBOARD -> Unit
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.HomeScreen(viewModel: ObdViewModel, conn: ObdConnState, onOpen: (ObdSection) -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voltage by viewModel.voltage.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    ConnectionCard(viewModel, conn, settings, voltage, onPickAdapter = { onOpen(ObdSection.CONNECT) })
    if (recording.active) {
        StatusBanner(
            level = StatusLevel.INFO,
            title = stringResource(R.string.obd_rec_active_title),
            message = stringResource(R.string.obd_rec_rows, recording.rows),
            actionLabel = stringResource(R.string.obd_rec_stop),
            onAction = viewModel::stopRecording,
        )
    }
    val connected = conn is ObdConnState.Connected
    SectionHeader(stringResource(R.string.obd_home_diagnostics))
    SectionGrid(listOf(ObdSection.DTC, ObdSection.READINESS, ObdSection.INFO, ObdSection.ECUS, ObdSection.MODE06), connected, onOpen)
    SectionHeader(stringResource(R.string.obd_home_data))
    SectionGrid(listOf(ObdSection.LIVE, ObdSection.DASHBOARD, ObdSection.TRIP, ObdSection.PERFORMANCE, ObdSection.RECORD), connected, onOpen)
    SectionHeader(stringResource(R.string.obd_home_advanced))
    SectionGrid(listOf(ObdSection.GARAGE, ObdSection.CUSTOM, ObdSection.TERMINAL), connected, onOpen)
    Text(
        stringResource(R.string.obd_excluded_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SectionGrid(items: List<ObdSection>, connected: Boolean, onOpen: (ObdSection) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        maxItemsInEachRow = 3,
        modifier = Modifier.fillMaxWidth(),
    ) {
        items.forEach { s ->
            val enabled = connected || !s.needsConnection
            AbleSharedBounds(
                key = obdSharedKey(s),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                // ActionTile colors: dimmed tiles open too (the section explains what is missing).
                containerColor = if (enabled) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
            ) {
                ActionTile(
                    icon = s.icon,
                    label = stringResource(s.titleRes),
                    onClick = { onOpen(s) },
                    enabled = enabled,
                    reserveTwoLabelLines = true,
                    modifier = Modifier.fillMaxHeight(),
                )
            }
        }
        repeat((3 - items.size % 3) % 3) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun ConnectionCard(
    viewModel: ObdViewModel,
    conn: ObdConnState,
    settings: ObdSettings,
    voltage: Double?,
    onPickAdapter: () -> Unit,
) {
    val car = settings.car
    val carName = car.name.ifBlank { stringResource(R.string.obd_car_unnamed) }
    AbleCard(
        style = AbleCardStyle.Hero,
        title = stringResource(R.string.obd_conn_title),
        subtitle = carName,
        icon = Icons.Rounded.DirectionsCar,
        status = {
            when (conn) {
                is ObdConnState.Connected -> StatusPill(stringResource(R.string.obd_state_connected), StatusLevel.SUCCESS)
                is ObdConnState.Connecting -> StatusPill(stringResource(R.string.obd_state_connecting), StatusLevel.INFO)
                is ObdConnState.Failed -> StatusPill(stringResource(R.string.obd_state_failed), StatusLevel.CRITICAL)
                ObdConnState.Idle -> StatusPill(stringResource(R.string.obd_state_idle), StatusLevel.INFO)
            }
        },
    ) {
        when (conn) {
            ObdConnState.Idle -> {
                Text(stringResource(R.string.obd_idle_message), style = MaterialTheme.typography.bodyMedium)
                val last = car.adapter
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    if (last != null) {
                        AbleButton(onClick = { viewModel.connect(last) }, haptic = AbleHaptic.Confirm) {
                            Text(stringResource(R.string.obd_connect_last, last.label))
                        }
                    }
                    AbleFilledTonalButton(onClick = onPickAdapter) { Text(stringResource(R.string.obd_choose_adapter)) }
                }
            }
            is ObdConnState.Connecting -> {
                ConnectSteps(conn.step)
                AbleTextButton(onClick = viewModel::disconnect, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_cancel)) }
            }
            is ObdConnState.Connected -> {
                val r = conn.report
                InfoLine(stringResource(R.string.obd_adapter), conn.description)
                InfoLine(stringResource(R.string.obd_adapter_version), r.version ?: "–")
                InfoLine(stringResource(R.string.obd_protocol), r.protocol?.label ?: r.protocolDescription ?: "–")
                InfoLine(stringResource(R.string.obd_battery), voltage?.let { "%.1f V".format(it) } ?: "–")
                if (conn.adapter == AdapterRef.Demo) {
                    StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.obd_demo_title), message = stringResource(R.string.obd_demo_message))
                }
                if (r.cloneHints.isNotEmpty()) {
                    val texts = mapOf(
                        CloneHint.FAKE_VERSION to stringResource(R.string.obd_clone_version),
                        CloneHint.MISSING_COMMANDS to stringResource(R.string.obd_clone_commands),
                        CloneHint.NO_VOLTAGE to stringResource(R.string.obd_clone_voltage),
                    )
                    StatusBanner(
                        level = StatusLevel.WARNING,
                        title = stringResource(R.string.obd_clone_title),
                        message = r.cloneHints.joinToString("\n") { "• " + texts.getValue(it) },
                    )
                }
                voltage?.let { v ->
                    if (v < 11.8) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.obd_low_battery_title), message = stringResource(R.string.obd_low_battery_message))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    AbleOutlinedButton(onClick = viewModel::disconnect, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_disconnect)) }
                }
            }
            is ObdConnState.Failed -> {
                FailureBanner(conn)
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    if (conn.adapter != null) AbleButton(onClick = viewModel::reconnect) { Text(stringResource(R.string.obd_retry)) }
                    AbleFilledTonalButton(onClick = onPickAdapter) { Text(stringResource(R.string.obd_choose_adapter)) }
                }
            }
        }
    }
}

@Composable
fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(140.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ConnectSteps(step: InitStep?) {
    val steps = listOf(
        null to R.string.obd_step_link,
        InitStep.RESET to R.string.obd_step_reset,
        InitStep.CONFIGURE to R.string.obd_step_configure,
        InitStep.ADAPTER_INFO to R.string.obd_step_adapter,
        InitStep.VOLTAGE to R.string.obd_step_voltage,
        InitStep.SEARCH_PROTOCOL to R.string.obd_step_search,
        InitStep.PROTOCOL to R.string.obd_step_protocol,
    )
    val current = steps.indexOfFirst { it.first == step }.coerceAtLeast(0)
    LinearWavyProgressIndicator(progress = { (current + 1f) / (steps.size + 1) }, modifier = Modifier.fillMaxWidth())
    steps.forEachIndexed { i, (_, res) ->
        val level = when {
            i < current -> StatusLevel.SUCCESS
            i == current -> StatusLevel.INFO
            else -> null
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            Text(
                (if (i < current) "✓ " else if (i == current) "› " else "  ") + stringResource(res),
                style = if (level == StatusLevel.INFO) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                color = if (level == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun FailureBanner(conn: ObdConnState.Failed) {
    val (title, message) = when (conn.error) {
        ConnectError.NO_BLUETOOTH -> R.string.obd_err_no_bt_title to R.string.obd_err_no_bt
        ConnectError.BLUETOOTH_OFF -> R.string.obd_err_bt_off_title to R.string.obd_err_bt_off
        ConnectError.PERMISSION_DENIED -> R.string.obd_err_permission_title to R.string.obd_err_permission
        ConnectError.DEVICE_UNREACHABLE -> R.string.obd_err_unreachable_title to R.string.obd_err_unreachable
        ConnectError.BLE_NO_SERIAL_SERVICE -> R.string.obd_err_ble_title to R.string.obd_err_ble
        ConnectError.WIFI_UNREACHABLE -> R.string.obd_err_wifi_title to R.string.obd_err_wifi
        ConnectError.NOT_ELM -> R.string.obd_err_not_elm_title to R.string.obd_err_not_elm
        ConnectError.NO_ECU -> R.string.obd_err_no_ecu_title to R.string.obd_err_no_ecu
        ConnectError.J1939_UNSUPPORTED -> R.string.obd_err_j1939_title to R.string.obd_err_j1939
        ConnectError.LINK_LOST -> R.string.obd_err_lost_title to R.string.obd_err_lost
    }
    val detail = conn.elmError?.let { " (${it.name})" }.orEmpty()
    StatusBanner(level = StatusLevel.CRITICAL, title = stringResource(title), message = stringResource(message) + detail)
}

@Composable
private fun ColumnScope.ConnectScreen(viewModel: ObdViewModel, ui: ObdUiState) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val haptics = rememberAbleHaptics()
    val scope = rememberCoroutineScope()
    var pendingBle by remember { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val btSupported = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) }
    val btEnabled = ObdLinks.bluetoothAdapter(context)?.isEnabled == true

    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        denied = result.values.any { !it }
        viewModel.refreshBonded()
        if (pendingBle && granted(Manifest.permission.BLUETOOTH_SCAN)) viewModel.startScan()
        pendingBle = false
    }
    LaunchedEffect(Unit) { viewModel.refreshBonded() }
    val hasBt = granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN)

    SectionHeader(stringResource(R.string.obd_bt_section))
    when {
        !btSupported -> StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.obd_err_no_bt_title), message = stringResource(R.string.obd_err_no_bt))
        !hasBt -> StatusBanner(
            level = if (denied) StatusLevel.WARNING else StatusLevel.INFO,
            title = stringResource(R.string.obd_bt_permission_title),
            message = stringResource(if (denied) R.string.obd_bt_permission_denied else R.string.obd_bt_permission_rationale),
            actionLabel = stringResource(if (denied) R.string.obd_open_settings else R.string.obd_grant),
            onAction = {
                if (denied) {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null)))
                } else {
                    launcher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN))
                }
            },
        )
        !btEnabled -> StatusBanner(
            level = StatusLevel.WARNING,
            title = stringResource(R.string.obd_err_bt_off_title),
            message = stringResource(R.string.obd_err_bt_off),
            actionLabel = stringResource(R.string.obd_open_bt_settings),
            onAction = { runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) } },
        )
        else -> {
            if (ui.bonded.isEmpty()) {
                Text(stringResource(R.string.obd_no_paired), style = MaterialTheme.typography.bodyMedium)
            } else {
                ListGroup {
                    ui.bonded.forEach { c ->
                        item { shape ->
                            ActionRow(
                                title = c.ref.label,
                                supportingText = stringResource(if (c.ref is AdapterRef.Ble) R.string.obd_kind_ble else R.string.obd_kind_classic) +
                                    if (ObdLinks.looksLikeObd(c.ref.label)) " · " + stringResource(R.string.obd_looks_obd) else "",
                                icon = Icons.Rounded.Bluetooth,
                                shape = shape,
                                onClick = { viewModel.connect(c.ref) },
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                if (ui.scanning) {
                    InlineLoading()
                    AbleTextButton(onClick = viewModel::stopScan) { Text(stringResource(R.string.obd_scan_stop)) }
                } else {
                    AbleFilledTonalButton(onClick = {
                        if (granted(Manifest.permission.BLUETOOTH_SCAN)) viewModel.startScan()
                        else { pendingBle = true; launcher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)) }
                    }) {
                        androidx.compose.material3.Icon(Icons.AutoMirrored.Rounded.BluetoothSearching, contentDescription = null)
                        Text(stringResource(R.string.obd_scan_ble), modifier = Modifier.padding(start = AbleSpacing.xs))
                    }
                }
            }
            if (ui.scanned.isNotEmpty()) {
                ListGroup {
                    ui.scanned.forEach { c ->
                        item { shape ->
                            ActionRow(
                                title = c.ref.label,
                                supportingText = stringResource(R.string.obd_kind_ble) + (c.rssi?.let { " · $it dBm" } ?: ""),
                                icon = Icons.AutoMirrored.Rounded.BluetoothSearching,
                                shape = shape,
                                onClick = { viewModel.connect(c.ref) },
                            )
                        }
                    }
                }
            }
        }
    }

    SectionHeader(stringResource(R.string.obd_wifi_section))
    Text(stringResource(R.string.obd_wifi_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    ListGroup {
        WifiPreset.entries.forEach { p ->
            item { shape ->
                ActionRow(title = "${p.host}:${p.port}", icon = Icons.Rounded.Wifi, shape = shape, onClick = { viewModel.connect(AdapterRef.Wifi(p.host, p.port)) })
            }
        }
    }
    var custom by rememberSaveable { mutableStateOf((settings.car.adapter as? AdapterRef.Wifi)?.label.orEmpty()) }
    val parsed = HostPortParser.parse(custom)
    OutlinedTextField(
        value = custom,
        onValueChange = { custom = it.take(80) },
        label = { Text(stringResource(R.string.obd_wifi_custom)) },
        placeholder = { Text("192.168.0.10:35000") },
        isError = custom.isNotEmpty() && parsed == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    AbleButton(onClick = { parsed?.let { viewModel.connect(AdapterRef.Wifi(it.first, it.second)) } }, enabled = parsed != null) {
        Text(stringResource(R.string.obd_connect))
    }

    SectionHeader(stringResource(R.string.obd_demo_section))
    ListGroup {
        item { shape ->
            ActionRow(
                title = stringResource(R.string.obd_demo_title),
                supportingText = stringResource(R.string.obd_demo_message),
                icon = Icons.Rounded.PlayCircle,
                shape = shape,
                onClick = { haptics.click(); scope.launch { viewModel.connect(AdapterRef.Demo) } },
            )
        }
    }
    Text(stringResource(R.string.obd_connect_profile_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
