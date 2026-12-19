package com.dragolabs.able.feature.tools.gpstracks

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.MetricGrid
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.ToolNote
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * GPS-004/GPS-005: the "Tracks" part of the GPS tool (ideas from OpenTracks, Apache-2.0): record a
 * route with a foreground service, live distance, time, speed and climb, waypoints that are also
 * saved as GPS points, track view with elevation and speed profiles, rename, delete, and GPX
 * import, export and share through the system. No map tiles, no network.
 */
internal fun LazyListScope.trackItems() {
    item(key = "tracks") { TracksPanel() }
}

@Composable
private fun TracksPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by GpsTrackManager.state.collectAsStateWithLifecycle()
    val revision by GpsTrackManager.revision.collectAsStateWithLifecycle()
    var interval by rememberSaveable { mutableStateOf(5) }
    val saved by produceState<List<GpsTrackManager.SavedTrack>?>(null, revision) {
        value = withContext(Dispatchers.IO) { GpsTrackManager.load(context) }
    }
    var openId by rememberSaveable { mutableStateOf<Long?>(null) }
    var exporting by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var renaming by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var deleting by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var naming by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val fileFailed = stringResource(R.string.gpstracks_import_failed)
    val gpsOff = stringResource(R.string.gpstracks_gps_off)
    val exported = stringResource(R.string.gpstracks_exported)
    val imported = stringResource(R.string.gpstracks_imported)
    val permissionDenied = stringResource(R.string.gpstracks_permission_denied)
    val waypointSaved = stringResource(R.string.gpstracks_waypoint_saved)
    val noFixYet = stringResource(R.string.gpstracks_waypoint_no_fix)
    val defaultName = stringResource(R.string.gpstracks_default_name, TrackFormat.date(System.currentTimeMillis()))
    val importedName = stringResource(R.string.gpstracks_imported_name)

    fun begin() {
        if (context.getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) != true) {
            message = StatusLevel.WARNING to gpsOff
            return
        }
        message = null
        GpsTrackManager.start(context, interval, defaultName)
        GpsTrackService.start(context)
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) begin() else message = StatusLevel.WARNING to permissionDenied
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val t = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)!!.use { GpsTrackManager.importGpx(context, it, importedName) } }.getOrNull()
                }
                message = if (t == null) StatusLevel.WARNING to fileFailed else StatusLevel.SUCCESS to imported.format(trackName(context, t))
            }
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val t = exporting
        exporting = null
        if (uri != null && t != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)!!.use { it.write(TrackMath.toGpx(trackName(context, t), t.points).toByteArray()) }
                    }.isSuccess
                }
                message = if (ok) StatusLevel.SUCCESS to exported else StatusLevel.WARNING to fileFailed
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
        RecorderHero(
            state = state,
            onStart = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    begin()
                } else {
                    permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
                }
            },
            onPause = { GpsTrackManager.setPaused(!state.paused) },
            onStop = { GpsTrackManager.stop(context) },
            onWaypoint = {
                if (state.points.none { !it.waypoint }) message = StatusLevel.INFO to noFixYet else naming = true
            },
        )
        message?.let { (l, t) -> StatusBanner(level = l, title = t) }
        if (!state.active) {
            AbleCard(
                title = stringResource(R.string.gpstracks_interval),
                icon = Icons.Rounded.Tune,
                style = AbleCardStyle.Outlined,
                trailing = { HelpButton(title = stringResource(R.string.gpstracks_help_title), text = stringResource(R.string.gpstracks_help_text)) },
            ) {
                ListGroup {
                    listOf(2 to R.string.gpstracks_hi, 5 to R.string.gpstracks_bal, 15 to R.string.gpstracks_save).forEach { (s, r) ->
                        item { shape -> RadioRow(title = stringResource(r), selected = interval == s, onSelect = { interval = s }, shape = shape) }
                    }
                }
                ToolNote(stringResource(R.string.gpstracks_notice))
            }
        }
        SectionHeader(text = stringResource(R.string.gpstracks_saved))
        AbleButtonFlow {
            AbleOutlinedButton(onClick = { importer.launch(arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null)
                Text(stringResource(R.string.gpstracks_import), Modifier.padding(start = AbleSpacing.sm))
            }
        }
        val list = saved
        when {
            list == null -> Row(Modifier.fillMaxWidth().padding(AbleSpacing.lg), horizontalArrangement = Arrangement.Center) { LoadingIndicator() }
            list.isEmpty() -> EmptyState(
                icon = Icons.Rounded.Route,
                title = stringResource(R.string.gpstracks_empty_title),
                message = stringResource(R.string.gpstracks_empty_message),
            )
            else -> ListGroup {
                list.forEach { t ->
                    item { shape ->
                        ActionRow(
                            title = trackName(context, t),
                            supportingText = summary(t),
                            icon = Icons.Rounded.Route,
                            shape = shape,
                            onClick = { openId = t.id },
                        )
                    }
                }
            }
        }
    }

    saved?.firstOrNull { it.id == openId }?.let { t ->
        TrackSheet(
            track = t,
            onDismiss = { openId = null },
            onRename = { renaming = t },
            onExport = { exporting = t; saver.launch(TrackFormat.fileName(trackName(context, t), t.id) + ".gpx") },
            onShare = {
                scope.launch {
                    val ok = shareGpx(context, t)
                    if (!ok) message = StatusLevel.WARNING to fileFailed
                }
            },
            onDelete = { deleting = t },
        )
    }
    if (naming) {
        TextDialog(
            title = stringResource(R.string.gpstracks_waypoint_title),
            label = stringResource(R.string.gpstracks_waypoint_name),
            initial = stringResource(R.string.gpstracks_waypoint_default, state.waypointCount + 1),
            confirm = stringResource(R.string.gpstracks_waypoint_save),
            onConfirm = { name ->
                naming = false
                scope.launch {
                    val ok = GpsTrackManager.addWaypoint(context, name)
                    message = if (ok) StatusLevel.SUCCESS to waypointSaved.format(name) else StatusLevel.INFO to noFixYet
                }
            },
            onDismiss = { naming = false },
        )
    }
    renaming?.let { t ->
        TextDialog(
            title = stringResource(R.string.gpstracks_rename),
            label = stringResource(R.string.gpstracks_name),
            initial = trackName(context, t),
            confirm = stringResource(R.string.gpstracks_rename_save),
            onConfirm = { name ->
                renaming = null
                scope.launch { withContext(Dispatchers.IO) { GpsTrackManager.rename(context, t, name) } }
            },
            onDismiss = { renaming = null },
        )
    }
    deleting?.let { t ->
        ConfirmationDialog(
            title = stringResource(R.string.gpstracks_delete_title),
            message = stringResource(R.string.gpstracks_delete_message, trackName(context, t)),
            confirmLabel = stringResource(R.string.gpstracks_delete),
            onConfirm = {
                deleting = null
                openId = null
                scope.launch { withContext(Dispatchers.IO) { GpsTrackManager.delete(context, t) } }
            },
            onDismiss = { deleting = null },
            destructive = true,
            icon = Icons.Rounded.Delete,
        )
    }
}

@Composable
private fun RecorderHero(
    state: RecorderState,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onWaypoint: () -> Unit,
) {
    // Ticks once a second so the time keeps running between fixes.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.active, state.paused) {
        while (state.active && !state.paused) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    ToolHero(
        icon = Icons.Rounded.Route,
        shape = MaterialShapes.Arch,
        title = if (state.active) state.name else stringResource(R.string.gpstracks_record),
        status = stringResource(
            when {
                !state.active -> R.string.gpstracks_status_idle
                state.paused -> R.string.gpstracks_status_paused
                !state.hasSignal -> R.string.gpstracks_status_waiting
                else -> R.string.gpstracks_status_on
            },
        ),
        level = when {
            !state.active || state.paused -> StatusLevel.INFO
            !state.hasSignal -> StatusLevel.WARNING
            else -> StatusLevel.SUCCESS
        },
    ) {
        if (state.active) {
            val s = state.stats
            MetricGrid(
                metrics = buildList {
                    add(stringResource(R.string.gpstracks_distance) to TrackFormat.distance(s.distanceM))
                    add(stringResource(R.string.gpstracks_time) to TrackFormat.duration(GpsTrackManager.elapsedMs(state, now)))
                    add(stringResource(R.string.gpstracks_speed) to (state.lastSpeed?.let { TrackFormat.speed(it.toDouble()) } ?: "–"))
                    add(stringResource(R.string.gpstracks_avg) to TrackFormat.speed(s.avgSpeedMs))
                    add(stringResource(R.string.gpstracks_max) to TrackFormat.speed(s.maxSpeedMs))
                    add(stringResource(R.string.gpstracks_moving) to TrackFormat.duration(s.movingMs))
                    add(stringResource(R.string.gpstracks_alt) to (state.lastAlt?.let { TrackFormat.altitude(it) } ?: "–"))
                    add(stringResource(R.string.gpstracks_climb) to "↑%d ↓%d m".format(s.ascentM.toInt(), s.descentM.toInt()))
                },
            )
            state.lastAccuracy?.let { ToolNote(stringResource(R.string.gpstracks_accuracy, it.toInt())) }
            TrackCanvas(state.points)
            AbleButtonFlow {
                AbleButton(onClick = onStop) {
                    Icon(Icons.Rounded.Stop, contentDescription = null)
                    Text(stringResource(R.string.gpstracks_stop), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = onPause) {
                    Icon(if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = null)
                    Text(stringResource(if (state.paused) R.string.gpstracks_resume else R.string.gpstracks_pause), Modifier.padding(start = AbleSpacing.sm))
                }
                AbleOutlinedButton(onClick = onWaypoint) {
                    Icon(Icons.Rounded.Flag, contentDescription = null)
                    Text(stringResource(R.string.gpstracks_waypoint), Modifier.padding(start = AbleSpacing.sm))
                }
            }
        } else {
            Text(stringResource(R.string.gpstracks_hero_idle), style = MaterialTheme.typography.bodyMedium)
            AbleButtonFlow {
                AbleButton(onClick = onStart) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Text(stringResource(R.string.gpstracks_start), Modifier.padding(start = AbleSpacing.sm))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackSheet(
    track: GpsTrackManager.SavedTrack,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    val elevation = remember(track) { TrackMath.profile(track.points, speed = false) }
    val speed = remember(track) { TrackMath.profile(track.points, speed = true) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .navigationBarsPadding()
                .padding(bottom = AbleSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(trackName(LocalContext.current, track), style = MaterialTheme.typography.headlineSmall)
            Text(TrackFormat.date(track.points.first().t), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TrackCanvas(track.points)
            TrackMetrics(track.stats)
            if (elevation.size >= 2) ProfileChart(stringResource(R.string.gpstracks_elevation_profile), elevation) { TrackFormat.altitude(it) }
            if (speed.size >= 2) ProfileChart(stringResource(R.string.gpstracks_speed_profile), speed) { TrackFormat.speed(it) }
            if (track.waypoints.isNotEmpty()) {
                SectionHeader(text = stringResource(R.string.gpstracks_waypoints))
                ListGroup {
                    track.waypoints.forEachIndexed { i, w ->
                        item { shape ->
                            ActionRow(
                                title = w.name ?: stringResource(R.string.gpstracks_waypoint_default, i + 1),
                                supportingText = "%.6f, %.6f".format(java.util.Locale.ROOT, w.lat, w.lon),
                                icon = Icons.Rounded.Place,
                                shape = shape,
                                showChevron = false,
                            )
                        }
                    }
                }
            }
            ListGroup {
                item { shape -> ActionRow(title = stringResource(R.string.gpstracks_rename), icon = Icons.Rounded.DriveFileRenameOutline, shape = shape, onClick = onRename) }
                item { shape -> ActionRow(title = stringResource(R.string.gpstracks_export), supportingText = stringResource(R.string.gpstracks_export_hint), icon = Icons.Rounded.FileDownload, shape = shape, onClick = onExport) }
                item { shape -> ActionRow(title = stringResource(R.string.gpstracks_share), icon = Icons.Rounded.Share, shape = shape, onClick = onShare) }
                item { shape -> ActionRow(title = stringResource(R.string.gpstracks_delete), icon = Icons.Rounded.Delete, shape = shape, onClick = onDelete) }
            }
        }
    }
}

@Composable
private fun TrackMetrics(s: TrackStats) {
    MetricGrid(
        metrics = buildList {
            add(stringResource(R.string.gpstracks_distance) to TrackFormat.distance(s.distanceM))
            add(stringResource(R.string.gpstracks_time) to TrackFormat.duration(s.durationMs))
            add(stringResource(R.string.gpstracks_moving) to TrackFormat.duration(s.movingMs))
            add(stringResource(R.string.gpstracks_avg) to TrackFormat.speed(s.avgSpeedMs))
            add(stringResource(R.string.gpstracks_max) to TrackFormat.speed(s.maxSpeedMs))
            add(stringResource(R.string.gpstracks_climb) to "↑%d ↓%d m".format(s.ascentM.toInt(), s.descentM.toInt()))
            if (s.minAltM != null && s.maxAltM != null) {
                add(stringResource(R.string.gpstracks_alt_range) to "%s – %s".format(TrackFormat.altitude(s.minAltM), TrackFormat.altitude(s.maxAltM)))
            }
        },
    )
}

@Composable
private fun TextDialog(title: String, label: String, initial: String, confirm: String, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(80) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { AbleButton(onClick = { onConfirm(text.trim()) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.gpstracks_cancel)) } },
    )
}

/** The track's name, or "Track <date>" for tracks recorded before names existed. */
private fun trackName(context: Context, t: GpsTrackManager.SavedTrack): String =
    t.name.ifBlank { context.getString(R.string.gpstracks_default_name, TrackFormat.date(t.id)) }

@Composable
private fun summary(t: GpsTrackManager.SavedTrack): String {
    val s = t.stats
    val base = "%s · %s · ↑%d m".format(TrackFormat.distance(s.distanceM), TrackFormat.duration(s.durationMs), s.ascentM.toInt())
    return if (t.name.isBlank()) base else TrackFormat.date(t.id) + " · " + base
}

/** Writes the GPX to the cache and opens the share sheet (FileProvider, read grant only). */
private suspend fun shareGpx(context: Context, t: GpsTrackManager.SavedTrack): Boolean {
    val name = trackName(context, t)
    val file = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "gpx").apply { mkdirs() }
            File(dir, TrackFormat.fileName(name, t.id) + ".gpx").apply { writeText(TrackMath.toGpx(name, t.points)) }
        }.getOrNull()
    } ?: return false
    return runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).setType("application/gpx+xml").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

/** Local preview of the track (no map tiles, nothing downloaded). Start, end and waypoints marked. */
@Composable
private fun TrackCanvas(points: List<TrackPoint>) {
    val pts = points.filter { !it.waypoint }
    if (pts.size < 2) return
    val color = MaterialTheme.colorScheme.primary
    val start = MaterialTheme.colorScheme.secondary
    val end = MaterialTheme.colorScheme.tertiary
    val wpColor = MaterialTheme.colorScheme.onSurface
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(180.dp).padding(AbleSpacing.md)) {
            val minLat = pts.minOf { it.lat }
            val maxLat = pts.maxOf { it.lat }
            val minLon = pts.minOf { it.lon }
            val maxLon = pts.maxOf { it.lon }
            val cosLat = kotlin.math.cos(Math.toRadians((minLat + maxLat) / 2))
            val w = ((maxLon - minLon) * cosLat).coerceAtLeast(1e-6)
            val h = (maxLat - minLat).coerceAtLeast(1e-6)
            val scale = minOf(size.width / w.toFloat(), size.height / h.toFloat())
            val dx = (size.width - (w * scale).toFloat()) / 2
            val dy = (size.height - (h * scale).toFloat()) / 2
            fun pos(p: TrackPoint) = Offset(dx + ((p.lon - minLon) * cosLat * scale).toFloat(), size.height - dy - ((p.lat - minLat) * scale).toFloat())
            pts.groupBy { it.segment }.values.forEach { seg ->
                val path = Path().apply { seg.forEachIndexed { i, p -> val o = pos(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                drawPath(path, color, style = Stroke(width = 5f))
            }
            drawCircle(start, 9f, pos(pts.first()))
            drawCircle(end, 9f, pos(pts.last()))
            points.filter { it.waypoint }.forEach {
                drawCircle(wpColor, 8f, pos(it))
                drawCircle(color, 5f, pos(it))
            }
        }
    }
}

/** Area chart of a profile against distance, with its range written above. */
@Composable
private fun ProfileChart(title: String, samples: List<ProfileSample>, format: (Double) -> String) {
    val line = MaterialTheme.colorScheme.primary
    val fill = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
    val min = samples.minOf { it.value }
    val max = samples.maxOf { it.value }
    val total = samples.last().distanceM.coerceAtLeast(1.0)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(AbleSpacing.md), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text("%s – %s".format(format(min), format(max)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            }
            Canvas(Modifier.fillMaxWidth().height(96.dp)) {
                val range = (max - min).coerceAtLeast(1e-6)
                fun x(s: ProfileSample) = (s.distanceM / total * size.width).toFloat()
                fun y(s: ProfileSample) = (size.height - (s.value - min) / range * size.height * 0.92f - size.height * 0.04f).toFloat()
                val stroke = Path().apply { samples.forEachIndexed { i, s -> if (i == 0) moveTo(x(s), y(s)) else lineTo(x(s), y(s)) } }
                val area = Path().apply {
                    addPath(stroke)
                    lineTo(x(samples.last()), size.height)
                    lineTo(x(samples.first()), size.height)
                    close()
                }
                drawPath(area, fill)
                drawPath(stroke, line, style = Stroke(width = 4f))
            }
            Row {
                Text("0", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text(TrackFormat.distance(total), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

