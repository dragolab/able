package com.dragolabs.able.core.data

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

/**
 * One formula and one unit system for storage and RAM everywhere in Able (UI/UX audit 2026-12,
 * issue 1). Sizes are decimal (1 GB = 1,000,000,000 bytes), like Android's Settings → Storage.
 */
object CapacityMath {
    fun usedBytes(totalBytes: Long, freeBytes: Long): Long =
        (totalBytes - freeBytes).coerceIn(0L, totalBytes.coerceAtLeast(0L))

    /** Rounded percentage of [part] in [total], clamped to 0..100; 0 when [total] is not positive. */
    fun percentOf(part: Long, total: Long): Int {
        if (total <= 0L || part <= 0L) return 0
        return Math.round(part.toDouble() * 100.0 / total.toDouble()).toInt().coerceIn(0, 100)
    }

    fun fractionOf(part: Long, total: Long): Float {
        if (total <= 0L || part <= 0L) return 0f
        return (part.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    private val UNITS = listOf("B", "kB", "MB", "GB", "TB", "PB")
    private const val STEP = 1000.0

    /**
     * Decimal size with at most one fraction digit below 100 units ("3,9 GB", "990 MB",
     * "128 GB"), localized decimal separator. Negative values are formatted as their magnitude.
     */
    fun formatBytes(bytes: Long, locale: Locale = Locale.getDefault()): String {
        var value = abs(bytes.toDouble())
        var unit = 0
        while (value >= STEP && unit < UNITS.lastIndex) {
            value /= STEP
            unit++
        }
        // 999.7 MB would print as "1000 MB": promote it to "1 GB".
        if (unit in 1 until UNITS.lastIndex && value >= 999.5) {
            value /= STEP
            unit++
        }
        val format = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 0
            maximumFractionDigits = if (unit == 0 || value >= 100.0) 0 else 1
            isGroupingUsed = true
        }
        return "${format.format(value)} ${UNITS[unit]}"
    }
}
