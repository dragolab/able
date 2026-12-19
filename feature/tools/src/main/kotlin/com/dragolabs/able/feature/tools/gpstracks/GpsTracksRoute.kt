package com.dragolabs.able.feature.tools.gpstracks

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import java.text.DateFormat
import java.util.Date

/**
 * GPS-004/GPS-005: the "Tracks" part of the GPS tool (idea from OpenTracks, Apache-2.0): record a
 * route with a foreground service, see distance, time, speed and climb, keep tracks on the device
 * and import or export them as GPX through the system file picker. No map tiles, no network.
 */
internal fun LazyListScope.trackItems() {
    item(key = "tracks") { TracksPanel() }
}

@Composable
private fun TracksPanel() {
    val context = LocalContext.current
    val state by GpsTrackManager.state.collectAsStateWithLifecycle()
    var interval by rememberSaveable { mutableStateOf(5) }
    val saved = remember { mutableStateListOf<GpsTrackManager.SavedTrack>().apply { addAll(GpsTrackManager.load(context)) } }
    var exporting by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var open by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var deleting by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val fileFailed = stringResource(R.string.gpstracks_import_failed)
    val gpsOff = stringResource(R.string.gpstracks_gps_off)
    val exported = stringResource(R.string.gpstracks_exported)
    fun refresh() { saved.clear(); saved.addAll(GpsTrackManager.load(context)) }

    fun begin() {
        if (context.getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) != true) {
            message = StatusLevel.WARNING to gpsOff
            return
        }
        message = null
        GpsTrackManager.start(context, interval)
        GpsTrackService.start(context)
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r[Manifest.permission.ACCESS_FINE_LOCATION] == true) begin()
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val t = runCatching { context.contentResolver.openInputStream(uri)!!.use { GpsTrackManager.importGpx(context, it) } }.getOrNull()
            if (t == null) message = StatusLevel.WARNING to fileFailed else { refresh(); message = null }
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val t = exporting
        exporting = null
        if (uri != null && t != null) {
            runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(GpsTrackManager.toGpx(fmt(t.start), t.points).toByteArray()) } }
                .onSuccess { message = StatusLevel.SUCCESS to exported }
                .onFailure { message = StatusLevel.WARNING to fileFailed }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
        ToolHero(
            icon = Icons.Rounded.Route,
            shape = MaterialShapes.Arch,
            title = stringResource(if (state.active) R.string.gpstracks_recording else R.string.gpstracks_record),
            status = stringResource(
                when {
                    !state.active -> R.string.gpstracks_status_idle
                    state.paused -> R.string.gpstracks_status_paused
                    else -> R.string.gpstracks_status_on
                },
            ),
            level = if (state.active && !state.paused) StatusLevel.SUCCESS else StatusLevel.INFO,
        ) {
            if (state.active) {
                TrackMetrics(state.stats, state.lastSpeed, state.lastAlt)
                TrackCanvas(state.points)
                AbleButtonFlow {
                    AbleButton(onClick = {
                        GpsTrackManager.stop()
                        context.stopService(Intent(context, GpsTrackService::class.java))
                        refresh()
                    }) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Text(stringResource(R.string.gpstracks_stop), Modifier.padding(start = AbleSpacing.sm))
                    }
                    AbleOutlinedButton(onClick = { GpsTrackManager.setPaused(!state.paused) }) {
                        Icon(if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = null)
                        Text(stringResource(if (state.paused) R.string.gpstracks_resume else R.string.gpstracks_pause), Modifier.padding(start = AbleSpacing.sm))
                    }
                    AbleOutlinedButton(onClick = {
                        state.points.lastOrNull { !it.waypoint }?.let { GpsTrackManager.add(it.copy(t = System.currentTimeMillis(), waypoint = true)) }
                    }) {
                        Icon(Icons.Rounded.Flag, contentDescription = null)
                        Text(stringResource(R.string.gpstracks_waypoint), Modifier.padding(start = AbleSpacing.sm))
                    }
                }
            } else {
                AbleButtonFlow {
                    AbleButton(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) begin()
                        else permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
                    }) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text(stringResource(R.string.gpstracks_start), Modifier.padding(start = AbleSpacing.sm))
                    }
                }
            }
        }
        message?.let { (l, t) -> StatusBanner(level = l, title = t) }
        if (!state.active) {
            AbleCard(title = stringResource(R.string.gpstracks_interval), icon = Icons.Rounded.Tune, style = AbleCardStyle.Outlined) {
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
            AbleOutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null)
                Text(stringResource(R.string.gpstracks_import), Modifier.padding(start = AbleSpacing.sm))
            }
        }
        if (saved.isEmpty()) {
            EmptyState(icon = Icons.Rounded.Route, title = stringResource(R.string.gpstracks_empty_title), message = stringResource(R.string.gpstracks_empty_message))
        } else {
            ListGroup {
                saved.forEach { t ->
                    item { shape ->
                        ActionRow(
                            title = fmt(t.start),
                            supportingText = summary(t.stats),
                            icon = Icons.Rounded.Route,
                            shape = shape,
                            onClick = { open = t },
                        )
                    }
                }
            }
        }
    }

    open?.let { t ->
        AlertDialog(
            onDismissRequest = { open = null },
            icon = { Icon(Icons.Rounded.Route, contentDescription = null) },
            title = { Text(fmt(t.start)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                    TrackCanvas(t.points)
                    TrackMetrics(t.stats, null, null)
                }
            },
            confirmButton = {
                AbleTextButton(onClick = { exporting = t; open = null; saver.launch("able-track-${t.start}.gpx") }) {
                    Icon(Icons.Rounded.FileDownload, contentDescription = null)
                    Text(stringResource(R.string.gpstracks_export), Modifier.padding(start = AbleSpacing.sm))
                }
            },
            dismissButton = {
                AbleTextButton(onClick = { deleting = t; open = null }) {
                    Icon(Icons.Rounded.Delete, contentDescription = null)
                    Text(stringResource(R.string.gpstracks_delete), Modifier.padding(start = AbleSpacing.sm))
                }
            },
        )
    }
    deleting?.let { t ->
        ConfirmationDialog(
            title = stringResource(R.string.gpstracks_delete_title),
            message = stringResource(R.string.gpstracks_delete_message, fmt(t.start)),
            confirmLabel = stringResource(R.string.gpstracks_delete),
            onConfirm = { t.file.delete(); refresh(); deleting = null },
            onDismiss = { deleting = null },
            destructive = true,
            icon = Icons.Rounded.Delete,
        )
    }
}

private fun fmt(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t))

private fun duration(ms: Long) = "%d:%02d".format(ms / 3_600_000, ms / 60_000 % 60)

private fun summary(s: TrackStats) = "%.2f km · %s · ↑%d m".format(s.distanceM / 1000, duration(s.durationMs), s.ascentM.toInt())

@Composable
private fun TrackMetrics(s: TrackStats, speed: Float?, alt: Double?) {
    MetricGrid(
        metrics = buildList {
            add(stringResource(R.string.gpstracks_distance) to "%.2f km".format(s.distanceM / 1000))
            add(stringResource(R.string.gpstracks_time) to duration(s.durationMs))
            if (speed != null) add(stringResource(R.string.gpstracks_speed) to "%.1f km/h".format(speed * 3.6))
            add(stringResource(R.string.gpstracks_avg) to "%.1f km/h".format(s.avgSpeedMs * 3.6))
            if (alt != null) add(stringResource(R.string.gpstracks_alt) to "%d m".format(alt.toInt()))
            add(stringResource(R.string.gpstracks_climb) to "↑%d ↓%d m".format(s.ascentM.toInt(), s.descentM.toInt()))
        },
    )
}

/** Local preview of the track (no map tiles, nothing downloaded). */
@Composable
private fun TrackCanvas(points: List<TrackPoint>) {
    val pts = points.filter { !it.waypoint }
    if (pts.size < 2) return
    val color = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.tertiary
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Canvas(Modifier.fillMaxWidth().height(160.dp).padding(AbleSpacing.md)) {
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
            val path = Path().apply { pts.forEachIndexed { i, p -> val o = pos(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
            drawPath(path, color, style = Stroke(width = 5f))
            drawCircle(dot, 8f, pos(pts.last()))
            points.filter { it.waypoint }.forEach { drawCircle(color, 7f, pos(it)) }
        }
    }
}
