package com.dragolabs.able.core.data

import android.app.ActivityManager
import android.content.Context

/** Device memory (RAM) as reported by [ActivityManager.MemoryInfo]. */
data class RamSnapshot(
    val totalBytes: Long,
    val availableBytes: Long,
    /** Android starts killing background processes when available memory drops below this. */
    val thresholdBytes: Long,
    val lowMemory: Boolean,
    val updatedAtEpochMs: Long,
) {
    val usedBytes: Long get() = CapacityMath.usedBytes(totalBytes, availableBytes)
    val usedPercent: Int get() = CapacityMath.percentOf(usedBytes, totalBytes)
    val usedFraction: Float get() = CapacityMath.fractionOf(usedBytes, totalBytes)
}

/**
 * Single source of RAM figures ("RAM", never "Memoria" alone; UI/UX audit 2026-12, issue 1).
 * Every screen that shows device RAM reads it here, with the same formula and units as storage.
 */
class RamSummaryRepository(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val activityManager = context.applicationContext.getSystemService(ActivityManager::class.java)

    fun read(): RamSnapshot? {
        val am = activityManager ?: return null
        val info = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(info) }.getOrElse { return null }
        if (info.totalMem <= 0L) return null
        return RamSnapshot(
            totalBytes = info.totalMem,
            availableBytes = info.availMem.coerceIn(0L, info.totalMem),
            thresholdBytes = info.threshold,
            lowMemory = info.lowMemory,
            updatedAtEpochMs = clock(),
        )
    }
}
