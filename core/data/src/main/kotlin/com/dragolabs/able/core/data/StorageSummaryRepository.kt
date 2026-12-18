package com.dragolabs.able.core.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Internal storage ("Spazio di archiviazione" / "Storage") as one snapshot. [totalBytes] and
 * [freeBytes] are the values Android shows in Settings → Storage (decimal units).
 */
data class StorageSnapshot(
    val totalBytes: Long,
    val freeBytes: Long,
    /** Wall-clock time of the read, shown as "Updated at …". */
    val updatedAtEpochMs: Long,
) {
    val usedBytes: Long get() = CapacityMath.usedBytes(totalBytes, freeBytes)
    val usedPercent: Int get() = CapacityMath.percentOf(usedBytes, totalBytes)
    val usedFraction: Float get() = CapacityMath.fractionOf(usedBytes, totalBytes)
    val freePercent: Int get() = CapacityMath.percentOf(freeBytes.coerceIn(0L, totalBytes.coerceAtLeast(0L)), totalBytes)
}

/**
 * Single source of storage figures for Home and the Storage tool (UI/UX audit 2026-12, issue 1;
 * STO-001/STO-003). Uses [StorageStatsManager] on [StorageManager.UUID_DEFAULT], the same API
 * Android's Settings uses, so the total is the advertised capacity (e.g. 128 GB) rather than the
 * size of the `/data` partition. Falls back to [StatFs] only when the system service fails.
 * Returns null when Android reports nothing usable.
 */
class StorageSummaryRepository(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext

    suspend fun read(): StorageSnapshot? = withContext(Dispatchers.IO) {
        val fromStats = runCatching {
            val manager = appContext.getSystemService(StorageStatsManager::class.java)
            manager.getTotalBytes(StorageManager.UUID_DEFAULT) to manager.getFreeBytes(StorageManager.UUID_DEFAULT)
        }.getOrNull()
        val (total, free) = fromStats ?: runCatching {
            val stat = StatFs(Environment.getDataDirectory().path)
            stat.totalBytes to stat.availableBytes
        }.getOrNull() ?: return@withContext null
        if (total <= 0L) null else StorageSnapshot(total, free.coerceIn(0L, total), clock())
    }
}
