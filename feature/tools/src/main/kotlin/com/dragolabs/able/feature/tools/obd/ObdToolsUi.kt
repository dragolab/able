package com.dragolabs.able.feature.tools.obd

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.InsertChart
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleFilledTonalButton
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.AbleIconButton
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleSingleChoiceToggleGroup
import com.dragolabs.able.core.designsystem.component.AbleSlider
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.MetricTile
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// region trip

@Composable
fun ColumnScope.TripScreen(viewModel: ObdViewModel) {
    val trip by viewModel.trip.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val car = settings.car
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        if (trip.running) {
            AbleButton(onClick = viewModel::stopTrip, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_trip_stop)) }
        } else {
            AbleButton(onClick = { viewModel.startTrip(reset = false) }, haptic = AbleHaptic.Confirm) { Text(stringResource(R.string.obd_trip_start)) }
        }
        AbleTextButton(onClick = viewModel::resetTrip) { Text(stringResource(R.string.obd_trip_reset)) }
    }
    val dash = "–"
    val tiles = listOf(
        stringResource(R.string.obd_trip_distance) to "%.2f km".format(trip.distanceKm),
        stringResource(R.string.obd_trip_time) to duration(trip.totalMs),
        stringResource(R.string.obd_trip_avg_speed) to (trip.averageSpeed?.let { "%.0f km/h".format(it) } ?: dash),
        stringResource(R.string.obd_trip_max_speed) to "%.0f km/h".format(trip.maxSpeed),
        stringResource(R.string.obd_trip_idle) to duration(trip.idleMs),
        stringResource(R.string.obd_trip_fuel) to "%.2f L".format(trip.fuelLiters),
        stringResource(R.string.obd_trip_avg_cons) to (trip.litersPer100Km?.let { "%.1f L/100 km".format(it) } ?: dash),
        stringResource(R.string.obd_trip_cost) to (trip.cost?.let { "%.2f".format(it) } ?: dash),
    )
    AbleCard(style = AbleCardStyle.Hero, title = stringResource(R.string.obd_trip_instant)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(trip.instantL100?.let { "%.1f".format(it) } ?: trip.instantLph?.let { "%.1f".format(it) } ?: dash, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
            Text(if (trip.instantL100 != null) " L/100 km" else " L/h", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            when (trip.source) {
                FuelSource.PID_FUEL_RATE -> stringResource(R.string.obd_fuel_source_pid)
                FuelSource.MAF -> stringResource(R.string.obd_fuel_source_maf)
                FuelSource.SPEED_DENSITY -> stringResource(R.string.obd_fuel_source_sd, "%.1f".format(car.displacementLiters), (car.volumetricEfficiency * 100).toInt())
                null -> stringResource(if (car.fuel == FuelType.DIESEL) R.string.obd_fuel_source_none_diesel else R.string.obd_fuel_source_none)
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    tiles.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            row.forEach { (l, v) -> MetricTile(label = l, value = v, modifier = Modifier.weight(1f)) }
        }
    }
    if (car.fuelPrice <= 0) Text(stringResource(R.string.obd_trip_price_hint), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.obd_estimate_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun duration(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60)
}
// endregion

// region performance

@Composable
private fun PerfTest.label(): String = when (kind) {
    PerfTestKind.ACCELERATION -> "$fromKmh–$toKmh km/h"
    PerfTestKind.QUARTER_MILE -> stringResource(R.string.obd_perf_quarter)
    PerfTestKind.EIGHTH_MILE -> stringResource(R.string.obd_perf_eighth)
    PerfTestKind.BRAKING -> stringResource(R.string.obd_perf_braking, fromKmh)
}

@Composable
fun ColumnScope.PerformanceScreen(viewModel: ObdViewModel) {
    val perf by viewModel.perf.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableStateOf(0) }
    StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.obd_perf_safety_title), message = stringResource(R.string.obd_perf_safety))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        PerfTest.PRESETS.forEachIndexed { i, t ->
            AbleFilterChip(selected = i == selected, onClick = { if (perf == null) selected = i }, label = { Text(t.label()) }, enabled = perf == null)
        }
    }
    val current = perf
    if (current == null) {
        AbleButton(onClick = { viewModel.startPerf(PerfTest.PRESETS[selected]) }, haptic = AbleHaptic.Confirm) {
            Icon(Icons.Rounded.Timer, contentDescription = null)
            Text(stringResource(R.string.obd_perf_arm), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
    } else {
        val (test, state) = current
        AbleCard(style = AbleCardStyle.Hero, title = test.label()) {
            val speed = live.values[ObdPids.channelId(0x0D)]
            when (state) {
                PerfState.WaitingForStart -> Text(
                    stringResource(
                        when {
                            test.kind == PerfTestKind.BRAKING -> R.string.obd_perf_wait_braking
                            test.fromKmh == 0 -> R.string.obd_perf_wait_stop
                            else -> R.string.obd_perf_wait_below
                        },
                        if (test.kind == PerfTestKind.BRAKING) test.fromKmh + 3 else test.fromKmh,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                PerfState.Armed -> Text(stringResource(if (test.kind == PerfTestKind.BRAKING) R.string.obd_perf_go_brake else R.string.obd_perf_go), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                is PerfState.Running -> {
                    Text("%.2f s".format(state.elapsedS), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
                    Text("%.0f km/h · %.0f m".format(state.speedKmh, state.distanceM), style = MaterialTheme.typography.titleMedium)
                }
                is PerfState.Done -> PerfResultText(state.result)
                is PerfState.Aborted -> Text(
                    stringResource(
                        when (state.reason) {
                            PerfAbort.SLOWED_DOWN -> R.string.obd_perf_abort_slow
                            PerfAbort.ACCELERATED -> R.string.obd_perf_abort_accel
                            PerfAbort.NO_DATA -> R.string.obd_perf_abort_data
                            PerfAbort.TIMEOUT -> R.string.obd_perf_abort_timeout
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(stringResource(R.string.obd_perf_speed_now, speed?.let { "%.0f".format(it) } ?: "–"), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                if (state is PerfState.Done || state is PerfState.Aborted) {
                    AbleButton(onClick = { viewModel.startPerf(test) }) { Text(stringResource(R.string.obd_perf_again)) }
                }
                AbleTextButton(onClick = viewModel::stopPerf, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_close)) }
            }
        }
    }
    Text(stringResource(R.string.obd_perf_precision), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SectionHeader(stringResource(R.string.obd_perf_history))
    if (settings.perfHistory.isEmpty()) {
        Text(stringResource(R.string.obd_perf_history_empty), style = MaterialTheme.typography.bodyMedium)
    } else {
        val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
        ListGroup {
            settings.perfHistory.forEach { r ->
                item { shape ->
                    ActionRow(
                        title = r.test.label() + " · " + "%.2f s".format(r.seconds),
                        supportingText = fmt.format(Date(r.timestampMs)) + " · %.0f m · %.0f km/h · %d ms".format(r.distanceM, r.endSpeedKmh, r.sampleIntervalMs),
                        icon = Icons.Rounded.Timer,
                        shape = shape,
                        showChevron = false,
                    )
                }
            }
        }
        AbleTextButton(onClick = viewModel::clearPerfHistory, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_clear_history)) }
    }
}

@Composable
private fun PerfResultText(r: PerfResult) {
    Text("%.2f s".format(r.seconds), style = MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Bold)
    Text(
        when (r.test.kind) {
            PerfTestKind.BRAKING -> stringResource(R.string.obd_perf_result_braking, "%.1f".format(r.distanceM))
            PerfTestKind.QUARTER_MILE, PerfTestKind.EIGHTH_MILE -> stringResource(R.string.obd_perf_result_trap, "%.0f".format(r.endSpeedKmh))
            PerfTestKind.ACCELERATION -> stringResource(R.string.obd_perf_result_distance, "%.0f".format(r.distanceM))
        },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(stringResource(R.string.obd_perf_result_interval, r.sampleIntervalMs), style = MaterialTheme.typography.bodySmall)
}
// endregion

// region recording

@Composable
fun ColumnScope.RecordScreen(viewModel: ObdViewModel, ui: ObdUiState, connected: Boolean) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recording by viewModel.recording.collectAsStateWithLifecycle()
    var exportTarget by remember { mutableStateOf<File?>(null) }
    var deleteTarget by remember { mutableStateOf<File?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(recording.active) { viewModel.refreshRecordings() }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val f = exportTarget
        exportTarget = null
        if (uri != null && f != null) viewModel.exportRecording(f, uri)
    }
    fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
    val startWithPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val gps = settings.recordGps && result[Manifest.permission.ACCESS_FINE_LOCATION] != false && granted(Manifest.permission.ACCESS_FINE_LOCATION)
        viewModel.startRecording(settings.liveSelection, gps)
    }

    val playback = ui.playback
    if (playback != null) {
        PlaybackView(ui.playbackName.orEmpty(), playback, onClose = viewModel::closePlayback)
        return
    }

    if (recording.active) {
        AbleCard(style = AbleCardStyle.Hero, title = stringResource(R.string.obd_rec_active_title), icon = Icons.Rounded.FiberManualRecord) {
            Text(stringResource(R.string.obd_rec_rows, recording.rows), style = MaterialTheme.typography.titleMedium)
            recording.file?.let { Text(it.name, style = MaterialTheme.typography.bodySmall) }
            AbleButton(onClick = viewModel::stopRecording, haptic = AbleHaptic.Reject) {
                Icon(Icons.Rounded.Stop, contentDescription = null)
                Text(stringResource(R.string.obd_rec_stop), modifier = Modifier.padding(start = AbleSpacing.xs))
            }
        }
    } else if (connected) {
        AbleCard(title = stringResource(R.string.obd_rec_new), icon = Icons.Rounded.FiberManualRecord) {
            Text(
                stringResource(R.string.obd_rec_channels, settings.liveSelection.size),
                style = MaterialTheme.typography.bodyMedium,
            )
            AbleTextButton(onClick = { picking = true }) { Text(stringResource(R.string.obd_live_choose)) }
            Text(stringResource(R.string.obd_rec_interval), style = MaterialTheme.typography.labelLarge)
            AbleSingleChoiceToggleGroup(options = listOf(200L, 500L, 1_000L, 5_000L), selected = settings.recordIntervalMs, onSelect = { v -> viewModel.updateSettings { it.copy(recordIntervalMs = v) } }) { v ->
                Text(if (v < 1000) "$v ms" else "${v / 1000} s")
            }
            SwitchRow(
                title = stringResource(R.string.obd_rec_gps),
                supportingText = stringResource(R.string.obd_rec_gps_hint),
                checked = settings.recordGps,
                onCheckedChange = { on -> viewModel.updateSettings { it.copy(recordGps = on) } },
                shape = MaterialTheme.shapes.large,
            )
            AbleButton(
                onClick = {
                    val perms = buildList {
                        if (!granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
                        if (settings.recordGps && !granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                            add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    }
                    if (perms.isEmpty()) viewModel.startRecording(settings.liveSelection, settings.recordGps) else startWithPermissions.launch(perms.toTypedArray())
                },
                enabled = settings.liveSelection.isNotEmpty(),
                haptic = AbleHaptic.Confirm,
            ) {
                Icon(Icons.Rounded.FiberManualRecord, contentDescription = null)
                Text(stringResource(R.string.obd_rec_start), modifier = Modifier.padding(start = AbleSpacing.xs))
            }
        }
    } else {
        StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.obd_rec_connect_first))
    }

    SectionHeader(stringResource(R.string.obd_rec_list))
    if (ui.recordings.isEmpty()) {
        EmptyState(title = stringResource(R.string.obd_rec_empty))
    } else {
        val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
        ui.recordings.forEach { r ->
            AbleCard(title = fmt.format(Date(r.modifiedMs)), subtitle = r.file.name + " · " + Formatter.formatShortFileSize(context, r.sizeBytes), icon = Icons.Rounded.InsertChart) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    AbleTextButton(onClick = { viewModel.openPlayback(r.file) }) { Text(stringResource(R.string.obd_rec_view)) }
                    AbleTextButton(onClick = { exportTarget = r.file; exporter.launch(r.file.name) }) { Text(stringResource(R.string.obd_export)) }
                    AbleTextButton(onClick = { shareFile(context, r.file) }) { Text(stringResource(R.string.obd_share)) }
                    AbleTextButton(onClick = { deleteTarget = r.file }, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_delete)) }
                }
            }
        }
    }
    deleteTarget?.let { f ->
        ConfirmationDialog(
            title = stringResource(R.string.obd_rec_delete_title),
            message = stringResource(R.string.obd_rec_delete_message, f.name),
            confirmLabel = stringResource(R.string.obd_delete),
            onConfirm = { deleteTarget = null; viewModel.deleteRecording(f) },
            onDismiss = { deleteTarget = null },
            destructive = true,
        )
    }
    if (picking) {
        ChannelPickerDialog(
            available = ObdManager.availableChannels(),
            selected = settings.liveSelection,
            multi = true,
            onDismiss = { picking = false },
            onConfirm = { ids -> picking = false; viewModel.updateSettings { it.copy(liveSelection = ids) } },
        )
    }
}

/**
 * Shares through the app FileProvider. Uses the `obd_recordings` path when the app declares it,
 * otherwise a copy in the cache path already declared for backups.
 */
private fun shareFile(context: Context, file: File) {
    val authority = context.packageName + ".fileprovider"
    val uri: Uri? = try {
        FileProvider.getUriForFile(context, authority, file)
    } catch (_: IllegalArgumentException) {
        runCatching {
            val dir = File(context.cacheDir, "backups").apply { mkdirs() }
            val copy = File(dir, file.name)
            file.copyTo(copy, overwrite = true)
            FileProvider.getUriForFile(context, authority, copy)
        }.getOrNull()
    }
    if (uri == null) return
    val send = Intent(Intent.ACTION_SEND).setType("text/csv").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(Intent.createChooser(send, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun ColumnScope.PlaybackView(name: String, rec: Recording, onClose: () -> Unit) {
    val colors = seriesColors()
    val italian = LocalObdItalian.current
    val numeric = rec.columns.indices.filter { i -> rec.values[i].any { !it.isNaN() } }
    var shown by rememberSaveable { mutableStateOf(numeric.take(2)) }
    var cursor by remember { mutableFloatStateOf(1f) }
    AbleCard(title = name, subtitle = stringResource(R.string.obd_rec_duration, duration((rec.durationS * 1000).toLong()), rec.timesS.size)) {
        // Downsample to at most 400 points for drawing.
        val n = rec.timesS.size
        val step = maxOf(1, n / 400)
        LineChart(
            series = shown.mapIndexed { k, i ->
                val pts = rec.values[i].filterIndexed { idx, _ -> idx % step == 0 }.map { it.toFloat() }
                ChartSeries(pts, colors[k % colors.size], 0.0, 1.0)
            },
            cursor = cursor,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        )
        AbleSlider(value = cursor, onValueChange = { cursor = it }, modifier = Modifier.fillMaxWidth())
        val idx = ((n - 1) * cursor).toInt().coerceIn(0, maxOf(0, n - 1))
        if (n > 0) {
            Text("t = %.1f s".format(rec.timesS[idx]), style = MaterialTheme.typography.labelLarge)
            shown.forEachIndexed { k, i ->
                val c = rec.columns[i]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(colors[k % colors.size], MaterialTheme.shapes.extraSmall))
                    InfoLine(" " + (ObdManager.channelInfo(c.id)?.name?.get(italian) ?: c.name), formatValue(rec.values[i][idx], 2) + " " + c.unit)
                }
            }
        }
    }
    SectionHeader(stringResource(R.string.obd_rec_series))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        numeric.forEach { i ->
            val c = rec.columns[i]
            AbleFilterChip(
                selected = i in shown,
                onClick = { shown = if (i in shown) shown - i else (shown + i).takeLast(4) },
                label = { Text(ObdManager.channelInfo(c.id)?.name?.get(italian) ?: c.name) },
            )
        }
    }
    AbleOutlinedButton(onClick = onClose) { Text(stringResource(R.string.obd_close)) }
}
// endregion

// region custom PIDs

@Composable
fun ColumnScope.CustomPidsScreen(viewModel: ObdViewModel, connected: Boolean) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CustomPid?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::importCustomPids) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(viewModel::exportCustomPids) }
    Text(stringResource(R.string.obd_custom_intro), style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilledTonalButton(onClick = { editing = CustomPid(viewModel.newId(), "", "", "01", "A", "", 0.0, 100.0) }) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Text(stringResource(R.string.obd_custom_add), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        AbleTextButton(onClick = { importer.launch(arrayOf("text/*", "application/octet-stream", "application/vnd.ms-excel")) }) {
            Icon(Icons.Rounded.FileDownload, contentDescription = null)
            Text(stringResource(R.string.obd_import), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        if (settings.customPids.isNotEmpty()) {
            AbleTextButton(onClick = { exporter.launch("able-pids.csv") }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null)
                Text(stringResource(R.string.obd_export), modifier = Modifier.padding(start = AbleSpacing.xs))
            }
        }
    }
    if (settings.customPids.isEmpty()) {
        EmptyState(title = stringResource(R.string.obd_custom_empty), message = stringResource(R.string.obd_custom_empty_message))
    } else {
        ListGroup {
            settings.customPids.forEach { p ->
                item { shape ->
                    ActionRow(
                        title = p.name,
                        supportingText = (if (p.header.isNotEmpty()) "${p.header} · " else "") + "${p.request} · ${p.formula}" + if (p.unit.isNotEmpty()) " · ${p.unit}" else "",
                        icon = Icons.Rounded.DataObject,
                        shape = shape,
                        onClick = { editing = p },
                    )
                }
            }
        }
    }
    editing?.let { p ->
        CustomPidDialog(
            initial = p,
            isNew = settings.customPids.none { it.id == p.id },
            connected = connected,
            onTest = viewModel::testCustomPid,
            onSave = { viewModel.saveCustomPid(it); editing = null },
            onDelete = { viewModel.deleteCustomPid(p.id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun CustomPidDialog(
    initial: CustomPid,
    isNew: Boolean,
    connected: Boolean,
    onTest: (CustomPid) -> Unit,
    onSave: (CustomPid) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var short by rememberSaveable { mutableStateOf(initial.shortName) }
    var request by rememberSaveable { mutableStateOf(initial.request) }
    var header by rememberSaveable { mutableStateOf(initial.header) }
    var formula by rememberSaveable { mutableStateOf(initial.formula) }
    var unit by rememberSaveable { mutableStateOf(initial.unit) }
    var min by rememberSaveable { mutableStateOf(formatPlain(initial.min)) }
    var max by rememberSaveable { mutableStateOf(formatPlain(initial.max)) }
    val draft = CustomPid(
        initial.id, name.trim(), short.trim().ifEmpty { name.trim().take(8) }, request.trim().uppercase(), formula.trim(), unit.trim(),
        min.replace(',', '.').toDoubleOrNull() ?: Double.NaN, max.replace(',', '.').toDoubleOrNull() ?: Double.NaN, header.trim().uppercase(),
    )
    val error = if (draft.min.isNaN() || draft.max.isNaN()) "range" else draft.validate()
    val formulaError = remember(formula) { runCatching { ObdExpression.compile(formula) }.exceptionOrNull()?.message }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (isNew) R.string.obd_custom_add else R.string.obd_custom_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                Field(name, { name = it }, R.string.obd_custom_name)
                Field(short, { short = it }, R.string.obd_custom_short)
                Field(request, { request = it.filter { c -> c.isLetterOrDigit() } }, R.string.obd_custom_request, "221234", error == "request", caps = true)
                Field(header, { header = it.filter { c -> c.isLetterOrDigit() } }, R.string.obd_custom_header, "7E0", error == "header", caps = true)
                Field(formula, { formula = it }, R.string.obd_custom_formula, "((A*256)+B)/4", formulaError != null)
                formulaError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text(stringResource(R.string.obd_custom_formula_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Field(unit, { unit = it }, R.string.obd_custom_unit)
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    Box(Modifier.weight(1f)) { Field(min, { min = it }, R.string.obd_custom_min, error = error == "range", number = true) }
                    Box(Modifier.weight(1f)) { Field(max, { max = it }, R.string.obd_custom_max, error = error == "range", number = true) }
                }
                if (connected) {
                    AbleTextButton(onClick = { onTest(draft) }, enabled = error == null) { Text(stringResource(R.string.obd_custom_test)) }
                }
                if (!isNew) {
                    AbleTextButton(onClick = onDelete, haptic = AbleHaptic.Reject) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Text(stringResource(R.string.obd_delete), modifier = Modifier.padding(start = AbleSpacing.xs))
                    }
                }
            }
        },
        confirmButton = { AbleTextButton(onClick = { onSave(draft) }, enabled = error == null) { Text(stringResource(R.string.obd_save)) } },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.obd_cancel)) } },
    )
}

private fun formatPlain(v: Double) = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: Int,
    placeholder: String? = null,
    error: Boolean = false,
    caps: Boolean = false,
    number: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(120)) },
        label = { Text(stringResource(label)) },
        placeholder = placeholder?.let { { Text(it) } },
        isError = error,
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
// endregion

// region garage

@Composable
fun ColumnScope.GarageScreen(viewModel: ObdViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CarProfile?>(null) }
    Text(stringResource(R.string.obd_garage_intro), style = MaterialTheme.typography.bodyMedium)
    ListGroup {
        settings.cars.forEach { c ->
            item { shape ->
                RadioRow(
                    title = c.name.ifBlank { stringResource(R.string.obd_car_unnamed) },
                    supportingText = "${c.fuel.label.text()} · %.1f L · ${if (c.protocol == ElmProtocol.AUTO) stringResource(R.string.obd_protocol_auto) else c.protocol.label}".format(c.displacementLiters) +
                        (c.adapter?.let { " · ${it.label}" } ?: ""),
                    selected = c.id == settings.selectedCarId,
                    onSelect = { viewModel.selectCar(c.id) },
                    shape = shape,
                )
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilledTonalButton(onClick = { editing = settings.car }) { Text(stringResource(R.string.obd_garage_edit)) }
        AbleTextButton(onClick = { editing = CarProfile(viewModel.newId(), "") }) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Text(stringResource(R.string.obd_garage_add), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
    }
    Text(stringResource(R.string.obd_garage_reconnect_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    editing?.let { c ->
        CarDialog(
            initial = c,
            canDelete = settings.cars.size > 1 && settings.cars.any { it.id == c.id },
            onSave = { viewModel.saveCar(it); editing = null },
            onDelete = { viewModel.deleteCar(c.id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@Composable
private fun CarDialog(initial: CarProfile, canDelete: Boolean, onSave: (CarProfile) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var car by remember { mutableStateOf(initial) }
    var disp by rememberSaveable { mutableStateOf("%.1f".format(Locale.US, initial.displacementLiters)) }
    var ve by rememberSaveable { mutableStateOf((initial.volumetricEfficiency * 100).toInt().toString()) }
    var price by rememberSaveable { mutableStateOf(if (initial.fuelPrice > 0) formatPlain(initial.fuelPrice) else "") }
    val dispV = disp.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.05..20.0 }
    val veV = ve.toIntOrNull()?.takeIf { it in 40..130 }
    val priceV = if (price.isBlank()) 0.0 else price.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
        title = { Text(stringResource(R.string.obd_garage_car)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                Field(car.name, { car = car.copy(name = it) }, R.string.obd_garage_name)
                Text(stringResource(R.string.obd_garage_fuel), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    FuelType.entries.forEach { f -> AbleFilterChip(selected = car.fuel == f, onClick = { car = car.copy(fuel = f) }, label = { Text(f.label.text()) }) }
                }
                Field(disp, { disp = it }, R.string.obd_garage_displacement, error = dispV == null, number = true)
                Field(ve, { ve = it.filter(Char::isDigit) }, R.string.obd_garage_ve, error = veV == null, number = true)
                Field(price, { price = it }, R.string.obd_garage_price, error = priceV == null, number = true)
                SectionHeader(stringResource(R.string.obd_garage_connection))
                Text(stringResource(R.string.obd_protocol), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    ElmProtocol.entries.filter { it != ElmProtocol.J1939 }.forEach { p ->
                        AbleFilterChip(
                            selected = car.protocol == p,
                            onClick = { car = car.copy(protocol = p) },
                            label = { Text(if (p == ElmProtocol.AUTO) stringResource(R.string.obd_protocol_auto) else "${p.code}: ${p.label}") },
                        )
                    }
                }
                Text(stringResource(R.string.obd_garage_timing), style = MaterialTheme.typography.labelLarge)
                AbleSingleChoiceToggleGroup(options = listOf(0, 1, 2), selected = car.adaptiveTiming, onSelect = { car = car.copy(adaptiveTiming = it) }) { v ->
                    Text(stringResource(listOf(R.string.obd_timing_off, R.string.obd_timing_normal, R.string.obd_timing_fast)[v]))
                }
                Text(stringResource(R.string.obd_garage_timeout), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    listOf<Int?>(null, 0x19, 0x32, 0x64, 0xC8).forEach { t ->
                        AbleFilterChip(
                            selected = car.timeoutHex == t,
                            onClick = { car = car.copy(timeoutHex = t) },
                            label = { Text(t?.let { "${it * 4} ms" } ?: stringResource(R.string.obd_default)) },
                        )
                    }
                }
                Text(stringResource(R.string.obd_garage_iso_baud), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    listOf<Int?>(null, 10400, 9600).forEach { b ->
                        AbleFilterChip(selected = car.isoBaud == b, onClick = { car = car.copy(isoBaud = b) }, label = { Text(b?.toString() ?: stringResource(R.string.obd_default)) })
                    }
                }
                SwitchRow(
                    title = stringResource(R.string.obd_garage_multi),
                    supportingText = stringResource(R.string.obd_garage_multi_hint),
                    checked = car.multiPid,
                    onCheckedChange = { car = car.copy(multiPid = it) },
                    shape = MaterialTheme.shapes.large,
                )
                SwitchRow(
                    title = stringResource(R.string.obd_garage_long),
                    supportingText = stringResource(R.string.obd_garage_long_hint),
                    checked = car.allowLongMessages,
                    onCheckedChange = { car = car.copy(allowLongMessages = it) },
                    shape = MaterialTheme.shapes.large,
                )
                if (canDelete) {
                    AbleTextButton(onClick = onDelete, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_delete)) }
                }
            }
        },
        confirmButton = {
            AbleTextButton(
                onClick = { onSave(car.copy(displacementLiters = dispV!!, volumetricEfficiency = veV!! / 100.0, fuelPrice = priceV!!)) },
                enabled = dispV != null && veV != null && priceV != null,
            ) { Text(stringResource(R.string.obd_save)) }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.obd_cancel)) } },
    )
}
// endregion

// region terminal

@Composable
fun ColumnScope.TerminalScreen(viewModel: ObdViewModel, ui: ObdUiState) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val logVersion by viewModel.logVersion.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    var showLog by rememberSaveable { mutableStateOf(false) }
    // The terminal shares the link with live polling: pause polling while the console is open.
    DisposableEffect(Unit) {
        viewModel.setPaused(true)
        onDispose { viewModel.leaveTerminal() }
    }

    SwitchRow(
        title = stringResource(R.string.obd_term_safe),
        supportingText = stringResource(R.string.obd_term_safe_hint),
        checked = settings.terminalSafeMode,
        onCheckedChange = viewModel::setSafeMode,
        shape = MaterialTheme.shapes.large,
    )
    if (!settings.terminalSafeMode) {
        StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.obd_term_unsafe_title), message = stringResource(R.string.obd_term_unsafe))
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        listOf("ATI", "AT@1", "ATRV", "ATDP", "0100", "010C", "03", "0902").forEach { c ->
            AbleFilterChip(selected = false, onClick = { viewModel.sendTerminal(c) }, label = { Text(c, fontFamily = FontFamily.Monospace) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(64) },
            label = { Text(stringResource(R.string.obd_term_command)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (input.isNotBlank()) { viewModel.sendTerminal(input); input = "" } }),
            modifier = Modifier.weight(1f),
        )
        AbleIconButton(onClick = { if (input.isNotBlank()) { viewModel.sendTerminal(input); input = "" } }) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = stringResource(R.string.obd_term_send))
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(AbleSpacing.md).heightIn(min = 120.dp)) {
            if (ui.terminal.isEmpty()) Text(stringResource(R.string.obd_term_empty), style = MaterialTheme.typography.bodySmall)
            ui.terminal.takeLast(80).forEach { l ->
                Text(
                    (if (l.fromUser) "> " else "") + l.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (l.fromUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
    AbleTextButton(onClick = viewModel::clearTerminal) { Text(stringResource(R.string.obd_term_clear)) }

    SectionHeader(stringResource(R.string.obd_log_title))
    Text(stringResource(R.string.obd_log_hint), style = MaterialTheme.typography.bodySmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilledTonalButton(onClick = { showLog = !showLog }) { Text(stringResource(if (showLog) R.string.obd_log_hide else R.string.obd_log_show)) }
        AbleTextButton(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ObdManager.logText()).putExtra(Intent.EXTRA_SUBJECT, "Able OBD log")
            runCatching { context.startActivity(Intent.createChooser(send, null)) }
        }) {
            Icon(Icons.Rounded.Share, contentDescription = null)
            Text(stringResource(R.string.obd_share), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        AbleTextButton(onClick = { ObdManager.clearLog() }) { Text(stringResource(R.string.obd_term_clear)) }
    }
    if (showLog) {
        val text = remember(logVersion) { ObdManager.logText().lines().takeLast(200).joinToString("\n") }
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
            Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(AbleSpacing.md))
        }
    }
    ui.pendingRiskyCommand?.let { cmd ->
        ConfirmationDialog(
            title = stringResource(R.string.obd_term_risky_title),
            message = stringResource(R.string.obd_term_risky, cmd),
            confirmLabel = stringResource(R.string.obd_term_send),
            onConfirm = { viewModel.sendTerminal(cmd, confirmed = true) },
            onDismiss = viewModel::dismissRisky,
            destructive = true,
        )
    }
}
// endregion
