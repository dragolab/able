package com.dragolabs.able.feature.tools.focus

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import java.util.Calendar

/** Today's opens and foreground time of one app (FOC-006). */
data class FocusUsage(val opens: Int, val foregroundMs: Long)

/** A resume or pause of an activity, as read from Usage access events. */
data class FocusUsageEvent(val pkg: String, val resumed: Boolean, val timeMs: Long)

object FocusToday {
    private const val SAME_VISIT_GAP_MS = 30_000L

    /**
     * Counts opens (a resume of [packages] after another app was in front) and foreground time
     * from time-ordered [events]; a visit still open at [nowMs] counts up to now.
     */
    fun summarize(events: List<FocusUsageEvent>, packages: Set<String>, nowMs: Long): Map<String, FocusUsage> {
        val opens = HashMap<String, Int>()
        val time = HashMap<String, Long>()
        var front: String? = null
        var since = 0L
        var pausedAt: Long? = null
        fun close(at: Long) {
            val pkg = front ?: return
            if (pkg in packages) time[pkg] = (time[pkg] ?: 0L) + (at - since).coerceAtLeast(0L)
            front = null
            pausedAt = null
        }
        for (e in events) {
            if (e.resumed) {
                val paused = pausedAt
                if (front == e.pkg && (paused == null || e.timeMs - paused <= SAME_VISIT_GAP_MS)) {
                    pausedAt = null // Another screen of the same app: same visit.
                    continue
                }
                close(paused ?: e.timeMs)
                if (e.pkg in packages) opens[e.pkg] = (opens[e.pkg] ?: 0) + 1
                front = e.pkg
                since = e.timeMs
            } else if (front == e.pkg) {
                pausedAt = e.timeMs
            }
        }
        close(pausedAt ?: nowMs)
        return packages.associateWith { FocusUsage(opens[it] ?: 0, time[it] ?: 0L) }
    }

    /** Reads today's events; needs Usage access (empty map without it). */
    fun load(context: Context, packages: Set<String>): Map<String, FocusUsage> = runCatching {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()
        val usage = context.getSystemService(UsageStatsManager::class.java)
        val raw = usage.queryEvents(start, now)
        val list = ArrayList<FocusUsageEvent>()
        val event = UsageEvents.Event()
        while (raw.hasNextEvent()) {
            raw.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> list += FocusUsageEvent(event.packageName, true, event.timeStamp)
                UsageEvents.Event.ACTIVITY_PAUSED -> list += FocusUsageEvent(event.packageName, false, event.timeStamp)
            }
        }
        summarize(list, packages, now)
    }.getOrDefault(emptyMap())
}
