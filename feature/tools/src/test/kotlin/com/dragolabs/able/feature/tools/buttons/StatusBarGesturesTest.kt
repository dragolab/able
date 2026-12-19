package com.dragolabs.able.feature.tools.buttons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatusBarGesturesTest {
    @Test
    fun zones_followCountAndSplit() {
        assertEquals(1, barZoneAt(10f, 1000, 1, 34))
        assertEquals(0, barZoneAt(400f, 1000, 2, 50))
        assertEquals(2, barZoneAt(600f, 1000, 2, 50))
        assertEquals(0, barZoneAt(320f, 1000, 3, 34))
        assertEquals(1, barZoneAt(340f, 1000, 3, 34))
        assertEquals(2, barZoneAt(680f, 1000, 3, 34))
        assertEquals(listOf(0, 2), barZonesFor(2))
    }

    @Test
    fun singleTapOnly_firesImmediately() {
        val m = BarTapMachine(300) { 1 }
        assertEquals(listOf(1 to 1), m.onTap(1, 0).fire)
    }

    @Test
    fun doubleAssigned_waitsThenFiresDouble() {
        val m = BarTapMachine(300) { 2 }
        val first = m.onTap(0, 0)
        assertEquals(emptyList<Pair<Int, Int>>(), first.fire)
        assertEquals(300L, first.waitUntil)
        assertEquals(listOf(0 to 2), m.onTap(0, 200).fire)
        assertNull(m.onTimeout(600))
    }

    @Test
    fun tripleAssigned_singleTapTimesOutAsOne() {
        val m = BarTapMachine(300) { 3 }
        m.onTap(2, 0)
        assertNull(m.onTimeout(100))
        assertEquals(2 to 1, m.onTimeout(300))
    }

    @Test
    fun tripleAssigned_threeTapsFire() {
        val m = BarTapMachine(300) { 3 }
        m.onTap(1, 0)
        m.onTap(1, 150)
        assertEquals(listOf(1 to 3), m.onTap(1, 300).fire)
    }

    @Test
    fun otherZone_endsPendingSequence() {
        val m = BarTapMachine(300) { 2 }
        m.onTap(0, 0)
        val r = m.onTap(2, 100)
        assertEquals(listOf(0 to 1), r.fire)
        assertEquals(listOf(2 to 2), m.onTap(2, 200).fire)
    }

    @Test
    fun zoneWithoutTaps_ignored() {
        val m = BarTapMachine(300) { if (it == 0) 0 else 2 }
        assertEquals(emptyList<Pair<Int, Int>>(), m.onTap(0, 0).fire)
        assertNull(m.onTimeout(1000))
    }

    @Test
    fun barGestureLookup() {
        assertEquals(ButtonGesture.BAR_RIGHT_TRIPLE, ButtonGesture.bar(2, 3))
        assertEquals(ButtonGesture.BAR_LEFT_LONG, ButtonGesture.bar(0, 0))
        assertNull(ButtonGesture.bar(1, 4))
    }

    @Test
    fun barMappings_respectZonesAndSingleTapOptIn() {
        val c = ButtonMapperConfig(
            enabled = true,
            mappings = mapOf(
                ButtonGesture.BAR_LEFT_TAP to ButtonTarget.Camera,
                ButtonGesture.BAR_CENTER_DOUBLE to ButtonTarget.Camera,
                ButtonGesture.BAR_RIGHT_LONG to ButtonTarget.Camera,
            ),
            barZoneCount = 2,
        )
        assertEquals(setOf(ButtonGesture.BAR_RIGHT_LONG), c.barMappings.keys)
        assertEquals(setOf(ButtonGesture.BAR_LEFT_TAP, ButtonGesture.BAR_RIGHT_LONG), c.copy(barSingleTap = true).barMappings.keys)
    }
}
