package com.dragolabs.able.feature.tools.gpstracks

import android.content.Context
import com.dragolabs.able.core.data.ableContainer
import com.dragolabs.able.core.database.entity.GpsPointEntity
import com.dragolabs.able.core.model.GpsPoint
import com.dragolabs.able.feature.tools.gps.GpsTags
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/** Live state of the recorder (one recording at a time, process-wide). */
data class RecorderState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val intervalSec: Int = 5,
    val id: Long = 0,
    val name: String = "",
    val points: List<TrackPoint> = emptyList(),
    val stats: TrackStats = TrackStats(),
    val lastSpeed: Float? = null,
    val lastAlt: Double? = null,
    val lastAccuracy: Float? = null,
    /** At least one fix arrived (accepted or not) since start/resume. */
    val hasSignal: Boolean = false,
    val segment: Int = 0,
    /** Wall time when the current segment started (for the notification chronometer). */
    val segmentStartedAt: Long = 0,
    /** Recording time of the finished segments. */
    val closedSegmentsMs: Long = 0,
) {
    val waypointCount: Int get() = points.count { it.waypoint }
}

/**
 * GPS-004/GPS-005: explicit track recording, stored as one CSV file per track in
 * `filesDir/tracks/<startMs>.csv` with an optional `<startMs>.json` (name). GPX 1.1 import/export.
 */
object GpsTrackManager {
    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()
    private var file: File? = null

    /** Bumped when the saved-track list changes (stop, import, rename, delete). */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun dir(context: Context) = File(context.filesDir, "tracks").apply { mkdirs() }

    fun start(context: Context, intervalSec: Int, name: String) {
        val now = System.currentTimeMillis()
        file = File(dir(context), "$now.csv")
        writeMeta(context, now, name)
        _state.value = RecorderState(active = true, intervalSec = intervalSec, id = now, name = name, segmentStartedAt = now)
    }

    fun setPaused(paused: Boolean) = _state.update { s ->
        if (!s.active || s.paused == paused) return@update s
        val now = System.currentTimeMillis()
        if (paused) {
            s.copy(paused = true, closedSegmentsMs = s.closedSegmentsMs + (now - s.segmentStartedAt).coerceAtLeast(0))
        } else {
            s.copy(paused = false, segment = s.segment + 1, segmentStartedAt = now, hasSignal = false)
        }
    }

    /** Elapsed recording time, pauses excluded. */
    fun elapsedMs(s: RecorderState, now: Long = System.currentTimeMillis()): Long =
        s.closedSegmentsMs + if (s.active && !s.paused) (now - s.segmentStartedAt).coerceAtLeast(0) else 0

    /** A fix from the location provider; recorded only if it passes [TrackMath.accept]. */
    fun onFix(t: Long, lat: Double, lon: Double, alt: Double?, speed: Float?, accuracy: Float?) {
        val s = _state.value
        if (!s.active || s.paused) return
        val p = TrackPoint(t, lat, lon, alt, speed, waypoint = false, accuracy = accuracy, segment = s.segment)
        val last = s.points.lastOrNull { !it.waypoint }
        val base = s.copy(hasSignal = true, lastAccuracy = accuracy, lastSpeed = speed ?: s.lastSpeed, lastAlt = alt ?: s.lastAlt)
        if (!TrackMath.accept(last, p, minDistanceM = if (s.intervalSec <= 2) 2.0 else 3.0)) {
            _state.value = base
            return
        }
        append(p)
        val pts = s.points + p
        _state.value = base.copy(points = pts, stats = TrackMath.computeStats(pts))
    }

    /**
     * Marks the last position as a waypoint of the track and also saves it as a point of the GPS
     * catalog, tagged with the track name, so it can be found from Points. Returns false without a
     * position yet.
     */
    suspend fun addWaypoint(context: Context, name: String): Boolean {
        val s = _state.value
        if (!s.active) return false
        val last = s.points.lastOrNull { !it.waypoint } ?: return false
        val wp = last.copy(t = System.currentTimeMillis(), waypoint = true, name = name)
        append(wp)
        _state.update { it.copy(points = it.points + wp) }
        runCatching {
            context.ableContainer.database.gpsDao().insertPoint(
                GpsPointEntity.fromDomain(
                    GpsPoint(
                        latitude = wp.lat,
                        longitude = wp.lon,
                        altitudeMeters = wp.alt,
                        accuracyMeters = wp.accuracy ?: 0f,
                        timestampEpochMs = wp.t,
                        label = name,
                        tags = listOfNotNull(GpsTags.sanitize(s.name)),
                    ),
                ),
            )
        }
        return true
    }

    /** Stops recording; a track with fewer than 2 points is discarded. */
    fun stop(context: Context) {
        val f = file
        if (f != null && _state.value.points.count { !it.waypoint } < 2) {
            f.delete()
            metaFile(context, _state.value.id).delete()
        }
        file = null
        _state.value = RecorderState()
        _revision.update { it + 1 }
    }

    private fun append(p: TrackPoint) {
        runCatching { file?.appendText(TrackMath.toCsvLine(p)) }
    }

    class SavedTrack(val file: File, val id: Long, val name: String, val points: List<TrackPoint>) {
        val stats: TrackStats by lazy { TrackMath.computeStats(points) }
        val waypoints: List<TrackPoint> get() = points.filter { it.waypoint }
    }

    /** Saved tracks, newest first; the track being recorded is left out. Call off the main thread. */
    fun load(context: Context): List<SavedTrack> = dir(context).listFiles { f -> f.extension == "csv" }.orEmpty()
        .filter { it != file }
        .mapNotNull { f ->
            runCatching {
                val id = f.nameWithoutExtension.toLong()
                SavedTrack(f, id, readName(context, id), TrackMath.parseCsv(f.readLines()))
            }.getOrNull()
        }
        .filter { it.points.isNotEmpty() }
        .sortedByDescending { it.id }

    fun rename(context: Context, track: SavedTrack, name: String) {
        writeMeta(context, track.id, name.trim())
        _revision.update { it + 1 }
    }

    fun delete(context: Context, track: SavedTrack) {
        track.file.delete()
        metaFile(context, track.id).delete()
        _revision.update { it + 1 }
    }

    /** Imports a GPX file as a new saved track; null when it has no usable track. */
    fun importGpx(context: Context, input: java.io.InputStream, fallbackName: String): SavedTrack? {
        val parsed = TrackMath.parseGpx(input) ?: return null
        var id = System.currentTimeMillis()
        while (File(dir(context), "$id.csv").exists()) id++
        val f = File(dir(context), "$id.csv")
        f.writeText(parsed.points.joinToString("") { TrackMath.toCsvLine(it) })
        val name = parsed.name?.takeIf { it.isNotBlank() } ?: fallbackName
        writeMeta(context, id, name)
        _revision.update { it + 1 }
        return SavedTrack(f, id, name, parsed.points)
    }

    private fun metaFile(context: Context, id: Long) = File(dir(context), "$id.json")

    private fun writeMeta(context: Context, id: Long, name: String) {
        runCatching { metaFile(context, id).writeText(JSONObject().put("name", name).toString()) }
    }

    /** Name from the sidecar file; tracks from 0.12.0 have none and get "" (the UI shows the date). */
    private fun readName(context: Context, id: Long): String =
        runCatching { JSONObject(metaFile(context, id).readText()).optString("name") }.getOrDefault("")
}
