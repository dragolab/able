package com.dragolabs.able.feature.battery.domain

/** Awake and deep-sleep time measured by the monitor while the screen is off on battery. */
data class SleepTotals(
    val awakeMs: Long = 0,
    val deepSleepMs: Long = 0,
    /** True once a reading was inconsistent (for example, a clock moved backwards); the totals are then hidden. */
    val invalid: Boolean = false,
) {
    val totalMs: Long get() = awakeMs + deepSleepMs

    /** Share of the measured screen-off time spent in deep sleep, 0..100; null when nothing was measured. */
    val deepSleepPercent: Int? get() = if (totalMs <= 0) null else ((deepSleepMs * 100.0) / totalMs).toInt().coerceIn(0, 100)

    val awakePercent: Int? get() = deepSleepPercent?.let { 100 - it }
}

/**
 * Deep sleep without root: between two samples, `SystemClock.elapsedRealtime()` advances during
 * deep sleep while `SystemClock.uptimeMillis()` does not. So, for one interval,
 * awake = Δuptime and deep sleep = Δelapsed − Δuptime.
 */
object SleepMath {
    /** Tolerance for scheduling jitter between the two clock reads. */
    const val TOLERANCE_MS = 2_000L

    /** Below this, the reading is too short to be worth showing. */
    const val MIN_DISPLAY_MS = 60_000L

    /** Adds one measured interval to [totals]. Inconsistent deltas mark the totals invalid. */
    fun accumulate(totals: SleepTotals, elapsedDeltaMs: Long, uptimeDeltaMs: Long): SleepTotals {
        if (totals.invalid) return totals
        if (elapsedDeltaMs < 0 || uptimeDeltaMs < 0 || uptimeDeltaMs > elapsedDeltaMs + TOLERANCE_MS) {
            return totals.copy(invalid = true)
        }
        val awake = minOf(uptimeDeltaMs, elapsedDeltaMs)
        return totals.copy(
            awakeMs = totals.awakeMs + awake,
            deepSleepMs = totals.deepSleepMs + (elapsedDeltaMs - awake),
        )
    }

    /**
     * True when the totals can be shown: no inconsistent reading, enough time measured, and not
     * more than the screen-off time the monitor recorded in the same period.
     */
    fun isDisplayable(totals: SleepTotals, screenOffMs: Long): Boolean =
        !totals.invalid &&
            totals.totalMs >= MIN_DISPLAY_MS &&
            totals.totalMs <= screenOffMs + TOLERANCE_MS
}
