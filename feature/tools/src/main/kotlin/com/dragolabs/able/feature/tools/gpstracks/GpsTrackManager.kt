package com.dragolabs.able.feature.tools.gpstracks

import android.content.Context
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** GPS-004/GPS-005: explicit track recording, stored as one CSV file per track, GPX 1.1 import/export. */
data class TrackPoint(val t: Long, val lat: Double, val lon: Double, val alt: Double?, val speed: Float?, val waypoint: Boolean = false)

data class TrackStats(val distanceM: Double = 0.0, val durationMs: Long = 0, val ascentM: Double = 0.0, val descentM: Double = 0.0, val avgSpeedMs: Double = 0.0)

data class RecorderState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val intervalSec: Int = 5,
    val points: List<TrackPoint> = emptyList(),
    val stats: TrackStats = TrackStats(),
    val lastSpeed: Float? = null,
    val lastAlt: Double? = null,
)

fun haversineM(a: TrackPoint, b: TrackPoint): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(b.lat - a.lat); val dLon = Math.toRadians(b.lon - a.lon)
    val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}

/** Distance, ascent/descent (3 m hysteresis against GPS altitude noise) and average speed. */
fun computeStats(points: List<TrackPoint>): TrackStats {
    val track = points.filter { !it.waypoint }
    if (track.size < 2) return TrackStats()
    var dist = 0.0; var up = 0.0; var down = 0.0
    var ref: Double? = track.first().alt
    for (i in 1 until track.size) {
        dist += haversineM(track[i - 1], track[i])
        val a = track[i].alt
        if (a != null && ref != null && abs(a - ref) >= 3.0) { if (a > ref) up += a - ref else down += ref - a; ref = a }
        else if (ref == null) ref = a
    }
    val dur = track.last().t - track.first().t
    return TrackStats(dist, dur, up, down, if (dur > 0) dist / (dur / 1000.0) else 0.0)
}

object GpsTrackManager {
    private val _state = MutableStateFlow(RecorderState())
    val state: StateFlow<RecorderState> = _state.asStateFlow()
    private var file: File? = null

    fun dir(context: Context) = File(context.filesDir, "tracks").apply { mkdirs() }

    fun start(context: Context, intervalSec: Int) {
        val f = File(dir(context), "${System.currentTimeMillis()}.csv")
        file = f
        _state.value = RecorderState(active = true, intervalSec = intervalSec)
    }

    fun setPaused(p: Boolean) { _state.value = _state.value.copy(paused = p) }

    fun add(p: TrackPoint) {
        val s = _state.value
        if (!s.active || (s.paused && !p.waypoint)) return
        file?.appendText("${p.t},${p.lat},${p.lon},${p.alt ?: ""},${p.speed ?: ""},${if (p.waypoint) "W" else "T"}\n")
        val pts = s.points + p
        _state.value = s.copy(points = pts, stats = computeStats(pts), lastSpeed = p.speed ?: s.lastSpeed, lastAlt = p.alt ?: s.lastAlt)
    }

    /** Stops recording; a track with fewer than 2 points is discarded. */
    fun stop() {
        val f = file
        if (f != null && _state.value.points.count { !it.waypoint } < 2) f.delete()
        file = null
        _state.value = RecorderState()
    }

    class SavedTrack(val file: File, val start: Long, val points: List<TrackPoint>) { val stats by lazy { computeStats(points) } }

    fun load(context: Context): List<SavedTrack> = dir(context).listFiles { f -> f.extension == "csv" }.orEmpty()
        .filter { it != file }
        .mapNotNull { f -> runCatching { SavedTrack(f, f.nameWithoutExtension.toLong(), parseCsv(f.readLines())) }.getOrNull() }
        .sortedByDescending { it.start }

    private fun parseCsv(lines: List<String>) = lines.mapNotNull { l ->
        val c = l.split(',')
        if (c.size < 6) null else TrackPoint(c[0].toLong(), c[1].toDouble(), c[2].toDouble(), c[3].toDoubleOrNull(), c[4].toFloatOrNull(), c[5] == "W")
    }

    fun toGpx(name: String, points: List<TrackPoint>): String = buildString {
        fun iso(t: Long) = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(t))
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Able\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        points.filter { it.waypoint }.forEachIndexed { i, p ->
            append("<wpt lat=\"${p.lat}\" lon=\"${p.lon}\">${p.alt?.let { "<ele>$it</ele>" } ?: ""}<time>${iso(p.t)}</time><name>${esc("WP ${i + 1}")}</name></wpt>\n")
        }
        append("<trk><name>${esc(name)}</name><trkseg>\n")
        points.filter { !it.waypoint }.forEach { p ->
            append("<trkpt lat=\"${p.lat}\" lon=\"${p.lon}\">${p.alt?.let { "<ele>$it</ele>" } ?: ""}<time>${iso(p.t)}</time></trkpt>\n")
        }
        append("</trkseg></trk>\n</gpx>\n")
    }

    /** Imports the first track segment(s) and waypoints of a GPX file as a new saved track; returns null if empty. */
    fun importGpx(context: Context, xml: java.io.InputStream): SavedTrack? {
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply { setInput(xml, null) }
        val pts = mutableListOf<TrackPoint>()
        var lat = 0.0; var lon = 0.0; var ele: Double? = null; var time = 0L; var inPoint = false; var wpt = false; var tag = ""
        val fmt = listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        fun parseTime(s: String): Long = fmt.firstNotNullOfOrNull { f ->
            runCatching { java.text.SimpleDateFormat(f, java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(s)!!.time }.getOrNull()
        } ?: 0L
        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "trkpt" || tag == "wpt") {
                        inPoint = true; wpt = tag == "wpt"; ele = null; time = 0
                        lat = parser.getAttributeValue(null, "lat").toDouble(); lon = parser.getAttributeValue(null, "lon").toDouble()
                    }
                }
                XmlPullParser.TEXT -> if (inPoint) { if (tag == "ele") ele = parser.text.trim().toDoubleOrNull() else if (tag == "time") time = parseTime(parser.text.trim()) }
                XmlPullParser.END_TAG -> if (parser.name == "trkpt" || parser.name == "wpt") {
                    pts += TrackPoint(if (time > 0) time else System.currentTimeMillis() + pts.size, lat, lon, ele, null, wpt); inPoint = false
                }
            }
            ev = parser.next()
        }
        if (pts.count { !it.waypoint } < 2) return null
        pts.sortBy { it.t }
        val id = System.currentTimeMillis()
        val f = File(dir(context), "$id.csv")
        f.writeText(pts.joinToString("") { "${it.t},${it.lat},${it.lon},${it.alt ?: ""},,${if (it.waypoint) "W" else "T"}\n" })
        return SavedTrack(f, id, pts)
    }
}
