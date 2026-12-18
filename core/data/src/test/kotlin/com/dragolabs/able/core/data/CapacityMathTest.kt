package com.dragolabs.able.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class CapacityMathTest {
    private val it = Locale.ITALY
    private val en = Locale.US

    @Test
    fun formatsDecimalGigabytesWithOneDigit() {
        assertEquals("3,9 GB", CapacityMath.formatBytes(3_900_000_000L, it))
        assertEquals("3.9 GB", CapacityMath.formatBytes(3_900_000_000L, en))
        assertEquals("6,2 GB", CapacityMath.formatBytes(6_180_000_000L, it))
    }

    @Test
    fun dropsFractionFrom100Units() {
        assertEquals("128 GB", CapacityMath.formatBytes(128_000_000_000L, en))
        assertEquals("990 MB", CapacityMath.formatBytes(990_000_000L, en))
    }

    @Test
    fun usesDecimalNotBinaryUnits() {
        // 8 GiB of RAM is 8.6 GB in decimal units, like Android's Settings.
        assertEquals("8.6 GB", CapacityMath.formatBytes(8L * 1024 * 1024 * 1024, en))
        assertEquals("1 kB", CapacityMath.formatBytes(1_000L, en))
        assertEquals("999 B", CapacityMath.formatBytes(999L, en))
        assertEquals("0 B", CapacityMath.formatBytes(0L, en))
    }

    @Test
    fun promotesValuesThatWouldRoundTo1000() {
        assertEquals("1 GB", CapacityMath.formatBytes(999_700_000L, en))
    }

    @Test
    fun percentIsRoundedAndClamped() {
        assertEquals(37, CapacityMath.percentOf(37_4L, 1_000L))
        assertEquals(38, CapacityMath.percentOf(375L, 1_000L))
        assertEquals(100, CapacityMath.percentOf(2_000L, 1_000L))
        assertEquals(0, CapacityMath.percentOf(-5L, 1_000L))
        assertEquals(0, CapacityMath.percentOf(5L, 0L))
    }

    @Test
    fun usedBytesNeverNegativeOrAboveTotal() {
        assertEquals(0L, CapacityMath.usedBytes(100L, 150L))
        assertEquals(100L, CapacityMath.usedBytes(100L, -10L))
        assertEquals(60L, CapacityMath.usedBytes(100L, 40L))
    }

    @Test
    fun snapshotPercentagesAreConsistent() {
        val s = StorageSnapshot(totalBytes = 8_000_000_000L, freeBytes = 990_000_000L, updatedAtEpochMs = 0L)
        assertEquals(7_010_000_000L, s.usedBytes)
        assertEquals(88, s.usedPercent)
        assertEquals(12, s.freePercent)
        val r = RamSnapshot(totalBytes = 4_000L, availableBytes = 1_000L, thresholdBytes = 0L, lowMemory = false, updatedAtEpochMs = 0L)
        assertEquals(75, r.usedPercent)
    }
}
