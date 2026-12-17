package com.dragolabs.able.lock

/**
 * Pure timing rule for the home-screen double tap (LOCK-003, ADR-053 rev. 2026-12-17), identical
 * to the reference app "Double Tap Screen Off" (jamworks v1.22, `d30.onTouch` and the recovered
 * `PixelService.onAccessibilityEvent`):
 *
 * - every touch-down anywhere on screen arrives as one `ACTION_OUTSIDE` (event time = uptime);
 * - a touch-down is a double tap when the gap since the **previous touch-down** is more than
 *   [MIN_GAP_MS] and **less than** the window (default 200 ms, no extra allowance), the last
 *   double tap is more than [REARM_MS] old, and the gesture is not "busy";
 * - "busy" ([markBusy]) is set for a short time after any click or scroll in any app and after
 *   returning to the home screen, so taps that open icons/widgets or follow a swipe never count;
 * - the previous touch-down is always the latest one (also after a rejected pair), as in the
 *   reference app.
 */
class HomeTapClassifier {
    sealed interface Result {
        /** First touch of a possible pair (or a bounce). */
        data object None : Result

        /** Second touch within the window: a double tap. */
        data class DoubleTap(val gapMs: Long) : Result

        /** Second touch within the window while busy (a click, scroll or home arrival just happened). */
        data class Busy(val gapMs: Long) : Result

        /** Second touch that came too late, reported so the user can pick a higher sensitivity. */
        data class TooSlow(val gapMs: Long) : Result
    }

    private var lastDownMs = 0L
    private var lastTriggerMs = 0L
    private var busyUntilMs = 0L

    /** Ignore pairs completed before [untilMs] (uptime). */
    @Synchronized
    fun markBusy(untilMs: Long) {
        if (untilMs > busyUntilMs) busyUntilMs = untilMs
    }

    @Synchronized
    fun onTouchDown(timeMs: Long, windowMs: Int): Result {
        val previous = lastDownMs
        lastDownMs = timeMs
        if (previous == 0L) return Result.None
        val gap = timeMs - previous
        return when {
            timeMs - lastTriggerMs <= REARM_MS -> Result.None
            gap > MIN_GAP_MS && gap < windowMs -> {
                if (timeMs < busyUntilMs) {
                    Result.Busy(gap)
                } else {
                    lastTriggerMs = timeMs
                    Result.DoubleTap(gap)
                }
            }
            gap >= windowMs && gap < windowMs + SLOW_REPORT_MS -> Result.TooSlow(gap)
            else -> Result.None
        }
    }

    /** Forgets the double tap that was not acted on (e.g. not on the home pages). */
    @Synchronized
    fun cancelTrigger() {
        lastTriggerMs = 0L
    }

    @Synchronized
    fun reset() {
        lastDownMs = 0L
    }

    companion object {
        /** Same as the reference app: closer touch-downs are a bounce or two fingers. */
        const val MIN_GAP_MS = 80L

        /** Same as the reference app: ignore pairs within this time after a double tap. */
        const val REARM_MS = 200L

        /** A second touch up to this much later than the window is reported as "too slow". */
        const val SLOW_REPORT_MS = 300L
    }
}

