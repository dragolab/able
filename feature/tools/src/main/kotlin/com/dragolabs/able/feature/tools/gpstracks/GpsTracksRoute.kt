package com.dragolabs.able.feature.tools.gpstracks

import android.Manifest
import android.content.Context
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import java.text.DateFormat
import java.util.Date

@Composable
fun GpsTracksRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by GpsTrackManager.state.collectAsStateWithLifecycle()
    var interval by remember { mutableStateOf(5) }
    val saved = remember { mutableStateListOf<GpsTrackManager.SavedTrack>().apply { addAll(GpsTrackManager.load(context)) } }
    var exporting by remember { mutableStateOf<GpsTrackManager.SavedTrack?>(null) }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val importFail = stringResource(R.string.gpstracks_import_failed)
    val gpsOff = stringResource(R.string.gpstracks_gps_off)
    val exported = stringResource(R.string.gpstracks_exported)
    fun refresh() { saved.clear(); saved.addAll(GpsTrackManager.load(context)) }

    fun begin() {
        if (!context.getSystemService(LocationManager::class.java).isProviderEnabled(LocationManager.GPS_PROVIDER)) { message = StatusLevel.WARNING to gpsOff; return }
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
            if (t == null) message = StatusLevel.WARNING to importFail else { refresh(); message = null }
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val t = exporting; exporting = null
        if (uri != null && t != null) {
            runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(GpsTrackManager.toGpx(fmt(t.start), t.points).toByteArray()) } }
                .onSuccess { message = StatusLevel.SUCCESS to exported }.onFailure { message = StatusLevel.WARNING to importFail }
        }
    }

    AbleDetailScaffold(title = stringResource(R.string.tools_gpstracks_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                message?.let { (l, t) -> StatusBanner(level = l, title = t) }
                AbleCard(title = stringResource(if (state.active) R.string.gpstracks_recording else R.string.gpstracks_record), icon = Icons.Rounded.Route) {
                    if (!state.active) {
                        Text(stringResource(R.string.gpstracks_interval), style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            listOf(2 to R.string.gpstracks_hi, 5 to R.string.gpstracks_bal, 15 to R.string.gpstracks_save).forEach { (s, r) ->
                                AbleFilterChip(selected = interval == s, onClick = { interval = s }, label = { Text(stringResource(r)) })
                            }
                        }
                        Text(stringResource(R.string.gpstracks_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        AbleButton(onClick = {
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) begin()
                            else permissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.POST_NOTIFICATIONS))
                        }) { Text(stringResource(R.string.gpstracks_start)) }
                    } else {
                        Stats(state.stats, state.lastSpeed, state.lastAlt)
                        TrackCanvas(state.points)
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            AbleOutlinedButton(onClick = { GpsTrackManager.setPaused(!state.paused) }) { Text(stringResource(if (state.paused) R.string.gpstracks_resume else R.string.gpstracks_pause)) }
                            AbleOutlinedButton(onClick = {
                                state.points.lastOrNull { !it.waypoint }?.let { GpsTrackManager.add(it.copy(t = System.currentTimeMillis(), waypoint = true)) }
                            }) { Text(stringResource(R.string.gpstracks_waypoint)) }
                            AbleButton(onClick = { GpsTrackManager.stop(); context.stopService(android.content.Intent(context, GpsTrackService::class.java)); refresh() }) { Text(stringResource(R.string.gpstracks_stop)) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    AbleOutlinedButton(onClick = { importer.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.gpstracks_import)) }
                    AbleTextButton(onClick = { refresh() }) { Text(stringResource(R.string.netdiag_refresh)) }
                }
                saved.forEach { t ->
                    AbleCard(title = fmt(t.start), subtitle = "%.2f km · %d min · ↑%d m".format(t.stats.distanceM / 1000, t.stats.durationMs / 60000, t.stats.ascentM.toInt()), icon = Icons.Rounded.Route) {
                        TrackCanvas(t.points)
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            AbleOutlinedButton(onClick = { exporting = t; saver.launch("able-track-${t.start}.gpx") }) { Text(stringResource(R.string.gpstracks_export)) }
                            AbleTextButton(onClick = { t.file.delete(); refresh() }) { Text(stringResource(R.string.wallet_delete)) }
                        }
                    }
                }
            }
        }
    }
}

private fun fmt(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t))

@Composable
private fun Stats(s: TrackStats, speed: Float?, alt: Double?) {
    Text("%.2f km · %02d:%02d".format(s.distanceM / 1000, s.durationMs / 3600000, s.durationMs / 60000 % 60), style = MaterialTheme.typography.headlineSmall)
    Text("${stringResource(R.string.gpstracks_speed)}: ${speed?.let { "%.1f km/h".format(it * 3.6) } ?: "–"} · ${stringResource(R.string.gpstracks_avg)}: %.1f km/h".format(s.avgSpeedMs * 3.6))
    Text("${stringResource(R.string.gpstracks_alt)}: ${alt?.let { "%d m".format(it.toInt()) } ?: "–"} · ↑%d m ↓%d m".format(s.ascentM.toInt(), s.descentM.toInt()))
}

/** Local preview of the track on a canvas (no map tiles, nothing downloaded). */
@Composable
private fun TrackCanvas(points: List<TrackPoint>) {
    val pts = points.filter { !it.waypoint }
    if (pts.size < 2) return
    val color = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val minLat = pts.minOf { it.lat }; val maxLat = pts.maxOf { it.lat }
        val minLon = pts.minOf { it.lon }; val maxLon = pts.maxOf { it.lon }
        val cosLat = kotlin.math.cos(Math.toRadians((minLat + maxLat) / 2))
        val w = ((maxLon - minLon) * cosLat).coerceAtLeast(1e-6); val h = (maxLat - minLat).coerceAtLeast(1e-6)
        val scale = minOf((size.width - 16f) / w.toFloat(), (size.height - 16f) / h.toFloat())
        fun pos(p: TrackPoint) = Offset(8f + ((p.lon - minLon) * cosLat * scale).toFloat(), size.height - 8f - ((p.lat - minLat) * scale).toFloat())
        val path = Path().apply { pts.forEachIndexed { i, p -> val o = pos(p); if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
        drawPath(path, color, style = Stroke(width = 4f))
        drawCircle(dot, 7f, pos(pts.last()))
        points.filter { it.waypoint }.forEach { drawCircle(color, 6f, pos(it)) }
    }
}
