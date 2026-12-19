package com.dragolabs.able.feature.tools.gpstracks

import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Locale-aware labels for track values (metric units). */
internal object TrackFormat {
    private val locale: Locale get() = Locale.getDefault()

    fun distance(m: Double): String =
        if (m < 1000) String.format(locale, "%.0f m", m) else String.format(locale, "%.2f km", m / 1000)

    fun speed(ms: Double): String = String.format(locale, "%.1f km/h", ms * 3.6)

    fun altitude(m: Double): String = String.format(locale, "%.0f m", m)

    fun duration(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(locale, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(locale, "%d:%02d", s / 60, s % 60)
    }

    fun date(t: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(t))

    /** Safe file name for exports: letters, digits, dash and underscore. */
    fun fileName(name: String, id: Long): String =
        name.replace(Regex("[^\\p{L}\\p{N}_-]+"), "-").trim('-').take(60).ifEmpty { "able-track-$id" }
}
