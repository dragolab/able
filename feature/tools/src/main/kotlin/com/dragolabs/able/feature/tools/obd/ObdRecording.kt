package com.dragolabs.able.feature.tools.obd

import java.io.File
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** A column of a recording: channel id, name and unit. */
data class RecColumn(val id: String, val name: String, val unit: String)

/** A parsed recording for playback. Missing values are NaN. */
data class Recording(val columns: List<RecColumn>, val timesS: DoubleArray, val values: List<DoubleArray>) {
    val durationS: Double get() = timesS.lastOrNull() ?: 0.0
    override fun equals(other: Any?) = other is Recording && columns == other.columns && timesS.contentEquals(other.timesS)
    override fun hashCode() = columns.hashCode()
}

/**
 * CSV layout: `time_s,timestamp_utc[,latitude,longitude,gps_speed_kmh],<name> [unit] (id)...`.
 * Comma separator and dot decimals, so spreadsheets and scripts read it in any locale.
 */
object RecordingCsv {
    const val GPS_LAT = "gps.lat"
    const val GPS_LON = "gps.lon"
    const val GPS_SPEED = "gps.speed"
    private val HEADER = Regex("^(.*) \\[(.*)] \\((.*)\\)$")

    fun headerLine(columns: List<RecColumn>): String =
        (listOf("time_s", "timestamp_utc") + columns.map { "${clean(it.name)} [${clean(it.unit)}] (${it.id})" }).joinToString(",")

    fun row(timeS: Double, epochMs: Long, values: List<Double?>): String {
        val sb = StringBuilder()
        sb.append(fmt(timeS, 3)).append(',').append(iso(epochMs))
        values.forEach { v -> sb.append(','); if (v != null && !v.isNaN()) sb.append(fmt(v, 6)) }
        return sb.toString()
    }

    fun parse(text: String): Recording? {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return null
        val head = lines[0].split(',')
        if (head.size < 2 || head[0] != "time_s") return null
        val columns = head.drop(2).map { h ->
            HEADER.find(h)?.let { m -> RecColumn(m.groupValues[3], m.groupValues[1], m.groupValues[2]) } ?: RecColumn(h, h, "")
        }
        val times = ArrayList<Double>()
        val data = List(columns.size) { ArrayList<Double>() }
        for (line in lines.drop(1)) {
            val cells = line.split(',')
            val t = cells.getOrNull(0)?.toDoubleOrNull() ?: continue
            times += t
            for (i in columns.indices) data[i] += cells.getOrNull(i + 2)?.toDoubleOrNull() ?: Double.NaN
        }
        return Recording(columns, times.toDoubleArray(), data.map { it.toDoubleArray() })
    }

    private fun clean(s: String) = s.replace(',', ' ').replace('[', '(').replace(']', ')')

    private fun fmt(v: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", v).trimEnd('0').trimEnd('.').ifEmpty { "0" }

    private fun iso(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(ms))
}

/** Writes one recording file row by row (flushes every row so a crash keeps the data). */
class RecordingWriter(val file: File, val columns: List<RecColumn>) {
    private val writer: Writer = file.bufferedWriter()
    private var startMs: Long? = null
    var rows = 0
        private set

    init {
        writer.write(RecordingCsv.headerLine(columns))
        writer.write("\n")
        writer.flush()
    }

    fun write(epochMs: Long, values: Map<String, Double>) {
        val start = startMs ?: epochMs.also { startMs = it }
        writer.write(RecordingCsv.row((epochMs - start) / 1000.0, epochMs, columns.map { values[it.id] }))
        writer.write("\n")
        writer.flush()
        rows++
    }

    fun close() = runCatching { writer.close() }
}
