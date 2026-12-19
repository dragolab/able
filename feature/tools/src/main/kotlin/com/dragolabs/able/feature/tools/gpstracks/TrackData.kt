package com.dragolabs.able.feature.tools.gpstracks

import java.io.InputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/**
 * GPS-004/GPS-005 pure logic: points, noise filter, statistics, CSV storage and GPX 1.1. No
 * Android types here, so all of it is covered by JVM unit tests.
 */
data class TrackPoint(
    val t: Long,
    val lat: Double,
    val lon: Double,
    val alt: Double?,
    val speed: Float?,
    val waypoint: Boolean = false,
    val accuracy: Float? = null,
    /** Recording segment: a pause ends one, resume starts the next. Distance never spans two. */
    val segment: Int = 0,
    /** Waypoint name (null for track points). */
    val name: String? = null,
)

data class TrackStats(
    val distanceM: Double = 0.0,
    /** Recording time, pauses excluded. */
    val durationMs: Long = 0,
    /** Time spent moving faster than [TrackMath.MOVING_SPEED_MS]. */
    val movingMs: Long = 0,
    val ascentM: Double = 0.0,
    val descentM: Double = 0.0,
    /** Distance over moving time (0 when never moving). */
    val avgSpeedMs: Double = 0.0,
    val maxSpeedMs: Double = 0.0,
    val minAltM: Double? = null,
    val maxAltM: Double? = null,
)

/** One sample of a profile chart: distance from the start (m) and a value. */
data class ProfileSample(val distanceM: Double, val value: Double)

data class ParsedGpx(val name: String?, val points: List<TrackPoint>)

object TrackMath {
    /** Fixes less accurate than this are not recorded. */
    const val MAX_ACCURACY_M = 35f

    /** Below this speed the phone is considered still (GPS drift). */
    const val MOVING_SPEED_MS = 0.5

    /** Steps faster than this (~250 km/h) are GPS jumps, not movement. */
    const val MAX_PLAUSIBLE_SPEED_MS = 70.0

    /** Altitude hysteresis for ascent/descent, after smoothing. */
    const val CLIMB_THRESHOLD_M = 3.0

    fun haversineM(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(bLat - aLat)
        val dLon = Math.toRadians(bLon - aLon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    fun haversineM(a: TrackPoint, b: TrackPoint): Double = haversineM(a.lat, a.lon, b.lat, b.lon)

    /**
     * Noise filter for a new fix against the last accepted track point of the same segment:
     * rejects inaccurate fixes, jitter smaller than the larger of [minDistanceM] and half the
     * accuracy, and implausible jumps.
     */
    fun accept(previous: TrackPoint?, candidate: TrackPoint, minDistanceM: Double = 3.0): Boolean {
        val acc = candidate.accuracy
        if (acc != null && acc > MAX_ACCURACY_M) return false
        if (previous == null || previous.segment != candidate.segment) return true
        val d = haversineM(previous, candidate)
        if (d < maxOf(minDistanceM, (acc ?: 0f) / 2.0)) return false
        val dt = (candidate.t - previous.t) / 1000.0
        return dt <= 0 || d / dt <= MAX_PLAUSIBLE_SPEED_MS
    }

    /** Moving average over [window] samples (odd), used before the climb hysteresis. */
    fun smooth(values: List<Double>, window: Int = 5): List<Double> {
        if (values.size < 3) return values
        val half = window / 2
        return values.indices.map { i ->
            val from = maxOf(0, i - half)
            val to = minOf(values.lastIndex, i + half)
            values.subList(from, to + 1).average()
        }
    }

    fun computeStats(points: List<TrackPoint>): TrackStats {
        val track = points.filter { !it.waypoint }
        if (track.isEmpty()) return TrackStats()
        var dist = 0.0
        var duration = 0L
        var moving = 0L
        var maxSpeed = 0.0
        for (i in 1 until track.size) {
            val a = track[i - 1]
            val b = track[i]
            if (a.segment != b.segment) continue
            val d = haversineM(a, b)
            val dt = b.t - a.t
            dist += d
            duration += dt.coerceAtLeast(0)
            val stepSpeed = if (dt > 0) d / (dt / 1000.0) else 0.0
            if (stepSpeed >= MOVING_SPEED_MS && stepSpeed <= MAX_PLAUSIBLE_SPEED_MS) moving += dt
            val reported = b.speed?.toDouble()
            val speed = reported ?: stepSpeed
            if (speed <= MAX_PLAUSIBLE_SPEED_MS) maxSpeed = maxOf(maxSpeed, speed)
        }
        var up = 0.0
        var down = 0.0
        track.groupBy { it.segment }.values.forEach { seg ->
            val alts = smooth(seg.mapNotNull { it.alt })
            var ref = alts.firstOrNull()
            for (a in alts) {
                val r = ref ?: break
                if (abs(a - r) >= CLIMB_THRESHOLD_M) {
                    if (a > r) up += a - r else down += r - a
                    ref = a
                }
            }
        }
        val alts = track.mapNotNull { it.alt }
        return TrackStats(
            distanceM = dist,
            durationMs = duration,
            movingMs = moving,
            ascentM = up,
            descentM = down,
            avgSpeedMs = if (moving > 0) dist / (moving / 1000.0) else 0.0,
            maxSpeedMs = maxSpeed,
            minAltM = alts.minOrNull(),
            maxAltM = alts.maxOrNull(),
        )
    }

    /** Elevation (smoothed) or speed against distance, for the profile charts. */
    fun profile(points: List<TrackPoint>, speed: Boolean): List<ProfileSample> {
        val track = points.filter { !it.waypoint }
        val out = mutableListOf<ProfileSample>()
        var dist = 0.0
        for (i in track.indices) {
            val p = track[i]
            var stepSpeed: Double? = null
            if (i > 0 && track[i - 1].segment == p.segment) {
                val d = haversineM(track[i - 1], p)
                dist += d
                val dt = (p.t - track[i - 1].t) / 1000.0
                if (dt > 0) stepSpeed = d / dt
            }
            val value = if (speed) p.speed?.toDouble() ?: stepSpeed else p.alt
            if (value != null && (!speed || value <= MAX_PLAUSIBLE_SPEED_MS)) out += ProfileSample(dist, value)
        }
        if (!speed && out.size >= 3) {
            val sm = smooth(out.map { it.value })
            return out.mapIndexed { i, s -> s.copy(value = sm[i]) }
        }
        return out
    }

    // region CSV storage: one line per point. Columns 0..5 are the 0.12.0 format, still read as is.

    fun toCsvLine(p: TrackPoint): String =
        "${p.t},${p.lat},${p.lon},${p.alt ?: ""},${p.speed ?: ""},${if (p.waypoint) "W" else "T"}," +
            "${p.accuracy ?: ""},${p.segment},${p.name?.let { URLEncoder.encode(it, "UTF-8") } ?: ""}\n"

    fun parseCsv(lines: List<String>): List<TrackPoint> = lines.mapNotNull { l ->
        val c = l.trim().split(',')
        if (c.size < 6) return@mapNotNull null
        runCatching {
            TrackPoint(
                t = c[0].toLong(),
                lat = c[1].toDouble(),
                lon = c[2].toDouble(),
                alt = c[3].toDoubleOrNull(),
                speed = c[4].toFloatOrNull(),
                waypoint = c[5] == "W",
                accuracy = c.getOrNull(6)?.toFloatOrNull(),
                segment = c.getOrNull(7)?.toIntOrNull() ?: 0,
                name = c.getOrNull(8)?.takeIf { it.isNotEmpty() }?.let { URLDecoder.decode(it, "UTF-8") },
            )
        }.getOrNull()
    }

    // endregion

    // region GPX 1.1

    private fun iso(t: Long): String = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(t))

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun toGpx(name: String, points: List<TrackPoint>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"Able\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("  <metadata><name>${esc(name)}</name>")
        points.firstOrNull()?.let { append("<time>${iso(it.t)}</time>") }
        append("</metadata>\n")
        var wp = 0
        points.filter { it.waypoint }.forEach { p ->
            wp++
            append("  <wpt lat=\"${p.lat}\" lon=\"${p.lon}\">")
            p.alt?.let { append("<ele>$it</ele>") }
            append("<time>${iso(p.t)}</time><name>${esc(p.name ?: "WP $wp")}</name></wpt>\n")
        }
        append("  <trk><name>${esc(name)}</name>\n")
        points.filter { !it.waypoint }.groupBy { it.segment }.toSortedMap().values.forEach { seg ->
            append("    <trkseg>\n")
            seg.forEach { p ->
                append("      <trkpt lat=\"${p.lat}\" lon=\"${p.lon}\">")
                p.alt?.let { append("<ele>$it</ele>") }
                append("<time>${iso(p.t)}</time></trkpt>\n")
            }
            append("    </trkseg>\n")
        }
        append("  </trk>\n</gpx>\n")
    }

    fun parseTime(s: String): Long? = runCatching { Instant.parse(s).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()

    /**
     * Reads tracks (each `trkseg` becomes a segment), routes (`rtept`) and waypoints. Points
     * without a time get increasing synthetic times so order is kept. Returns null when the
     * file has fewer than two track or route points.
     */
    fun parseGpx(input: InputStream, now: Long = System.currentTimeMillis()): ParsedGpx? {
        val points = mutableListOf<TrackPoint>()
        var trackName: String? = null
        var metaName: String? = null
        val handler = object : DefaultHandler() {
            val text = StringBuilder()
            var segment = -1
            var inPoint = false
            var isWpt = false
            var lat = 0.0
            var lon = 0.0
            var ele: Double? = null
            var time: Long? = null
            var name: String? = null
            val path = ArrayDeque<String>()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).substringAfter(':')
                path.addLast(tag)
                text.setLength(0)
                when (tag) {
                    "trkseg", "rte" -> segment++
                    "trkpt", "rtept", "wpt" -> {
                        inPoint = true
                        isWpt = tag == "wpt"
                        lat = attributes.getValue("lat")?.toDoubleOrNull() ?: Double.NaN
                        lon = attributes.getValue("lon")?.toDoubleOrNull() ?: Double.NaN
                        ele = null; time = null; name = null
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                text.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = (localName?.takeIf { it.isNotEmpty() } ?: qName.orEmpty()).substringAfter(':')
                val value = text.toString().trim()
                val parent = path.elementAtOrNull(path.size - 2)
                when {
                    inPoint && tag == "ele" -> ele = value.toDoubleOrNull()
                    inPoint && tag == "time" -> time = parseTime(value)
                    inPoint && tag == "name" -> name = value
                    !inPoint && tag == "name" && parent == "trk" && trackName == null -> trackName = value
                    !inPoint && tag == "name" && parent == "metadata" -> metaName = value
                    tag == "trkpt" || tag == "rtept" || tag == "wpt" -> {
                        if (!lat.isNaN() && !lon.isNaN()) {
                            points += TrackPoint(
                                t = time ?: (now + points.size),
                                lat = lat,
                                lon = lon,
                                alt = ele,
                                speed = null,
                                waypoint = isWpt,
                                segment = segment.coerceAtLeast(0),
                                name = if (isWpt) name else null,
                            )
                        }
                        inPoint = false
                    }
                }
                path.removeLastOrNull()
                text.setLength(0)
            }
        }
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        factory.newSAXParser().parse(input, handler)
        if (points.count { !it.waypoint } < 2) return null
        return ParsedGpx(trackName ?: metaName, points.sortedBy { it.t })
    }

    // endregion
}
