package com.dragolabs.able.feature.battery.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepMathTest {
    private val minute = 60_000L

    @Test
    fun deepSleepIsElapsedMinusUptime() {
        val totals = SleepMath.accumulate(SleepTotals(), elapsedDeltaMs = 60 * minute, uptimeDeltaMs = 6 * minute)
        assertEquals(6 * minute, totals.awakeMs)
        assertEquals(54 * minute, totals.deepSleepMs)
        assertEquals(90, totals.deepSleepPercent)
        assertEquals(10, totals.awakePercent)
        assertFalse(totals.invalid)
    }

    @Test
    fun intervalsAccumulate() {
        var totals = SleepTotals()
        totals = SleepMath.accumulate(totals, 10 * minute, 10 * minute)
        totals = SleepMath.accumulate(totals, 30 * minute, 0)
        assertEquals(10 * minute, totals.awakeMs)
        assertEquals(30 * minute, totals.deepSleepMs)
        assertEquals(40 * minute, totals.totalMs)
    }

    @Test
    fun smallJitterIsTreatedAsFullyAwake() {
        val totals = SleepMath.accumulate(SleepTotals(), elapsedDeltaMs = 5 * minute, uptimeDeltaMs = 5 * minute + 500)
        assertFalse(totals.invalid)
        assertEquals(5 * minute, totals.awakeMs)
        assertEquals(0, totals.deepSleepMs)
    }

    @Test
    fun inconsistentClocksMarkTotalsInvalid() {
        assertTrue(SleepMath.accumulate(SleepTotals(), 5 * minute, 10 * minute).invalid)
        assertTrue(SleepMath.accumulate(SleepTotals(), -1, 0).invalid)
        assertTrue(SleepMath.accumulate(SleepTotals(), 1, -1).invalid)
    }

    @Test
    fun invalidTotalsStayInvalid() {
        val invalid = SleepTotals(awakeMs = minute, deepSleepMs = minute, invalid = true)
        assertEquals(invalid, SleepMath.accumulate(invalid, 10 * minute, minute))
    }

    @Test
    fun displayRequiresEnoughTimeAndConsistency() {
        val totals = SleepTotals(awakeMs = 10 * minute, deepSleepMs = 50 * minute)
        assertTrue(SleepMath.isDisplayable(totals, screenOffMs = 60 * minute))
        // More than the recorded screen-off time: hidden.
        assertFalse(SleepMath.isDisplayable(totals, screenOffMs = 30 * minute))
        // Too short to be meaningful.
        assertFalse(SleepMath.isDisplayable(SleepTotals(awakeMs = 1_000), screenOffMs = 60 * minute))
        assertFalse(SleepMath.isDisplayable(totals.copy(invalid = true), screenOffMs = 60 * minute))
    }

    @Test
    fun nothingMeasuredHasNoShare() {
        assertNull(SleepTotals().deepSleepPercent)
        assertNull(SleepTotals().awakePercent)
    }
}
