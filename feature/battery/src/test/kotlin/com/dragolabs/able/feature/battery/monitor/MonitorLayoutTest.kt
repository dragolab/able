package com.dragolabs.able.feature.battery.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonitorLayoutTest {

    @Test
    fun defaultsKeepPreviousReadingsAndAddDrain() {
        val layout = MonitorLayout.defaults()
        assertEquals(listOf(MonitorItem.LEVEL, MonitorItem.STATE), layout.title)
        assertTrue(layout.tiles.containsAll(listOf(MonitorItem.CURRENT, MonitorItem.LEVEL, MonitorItem.SCREEN_ON_TODAY, MonitorItem.SCREEN_OFF_TODAY, MonitorItem.TIME_TO_FULL)))
        assertTrue(layout.tiles.containsAll(listOf(MonitorItem.ACTIVE_DRAIN, MonitorItem.IDLE_DRAIN)))
        assertTrue(layout.lines.containsAll(listOf(MonitorItem.SCREEN_ON, MonitorItem.SCREEN_OFF, MonitorItem.TEMPERATURE, MonitorItem.CURRENT, MonitorItem.TIME_TO_FULL, MonitorItem.PROFILE)))
        assertTrue(layout.lines.containsAll(listOf(MonitorItem.ACTIVE_DRAIN, MonitorItem.IDLE_DRAIN)))
    }

    @Test
    fun defaultsHonourLegacyShowPowerSwitch() {
        assertFalse(MonitorItem.CURRENT in MonitorLayout.defaults(showPower = false).lines)
    }

    @Test
    fun defaultsOnlyUseAllowedSurfaces() {
        val layout = MonitorLayout.defaults()
        MonitorSurface.entries.forEach { surface ->
            assertTrue(layout.items(surface).all { it.allowedOn(surface) })
        }
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val layout = MonitorLayout(
            tiles = listOf(MonitorItem.DEEP_SLEEP, MonitorItem.LEVEL),
            title = listOf(MonitorItem.LEVEL, MonitorItem.TEMPERATURE, MonitorItem.CURRENT),
            lines = emptyList(),
        )
        assertEquals(layout, MonitorLayout.decode(layout.encode()))
    }

    @Test
    fun decodeDropsUnknownDisallowedAndDuplicateItems() {
        val decoded = MonitorLayout.decode("tiles=LEVEL,NOPE,LEVEL,PROFILE;title=STATE,SCREEN_ON_TODAY;lines=AWAKE")
        assertEquals(listOf(MonitorItem.LEVEL), decoded?.tiles)
        assertEquals(listOf(MonitorItem.STATE), decoded?.title)
        assertEquals(listOf(MonitorItem.AWAKE), decoded?.lines)
    }

    @Test
    fun decodeKeepsDefaultsForMissingSections() {
        val decoded = MonitorLayout.decode("tiles=LEVEL")
        assertEquals(listOf(MonitorItem.LEVEL), decoded?.tiles)
        assertEquals(MonitorLayout.defaults().lines, decoded?.lines)
        assertEquals(MonitorLayout.defaults().title, decoded?.title)
    }

    @Test
    fun nothingStoredResolvesToDefaults() {
        assertNull(MonitorLayout.decode(null))
        assertNull(MonitorLayout.decode(""))
        assertEquals(MonitorLayout.defaults(), MonitorLayoutStore.resolve(null, showPower = true))
        assertEquals(MonitorLayout.defaults(showPower = false), MonitorLayoutStore.resolve("garbage", showPower = false))
    }

    @Test
    fun toggleAppendsAndRemoves() {
        val base = MonitorLayout(tiles = listOf(MonitorItem.LEVEL), title = emptyList(), lines = emptyList())
        val added = base.toggle(MonitorSurface.TILES, MonitorItem.AWAKE)
        assertEquals(listOf(MonitorItem.LEVEL, MonitorItem.AWAKE), added.tiles)
        assertEquals(listOf(MonitorItem.AWAKE), added.toggle(MonitorSurface.TILES, MonitorItem.LEVEL).tiles)
        // Not allowed on that surface: unchanged.
        assertEquals(base, base.toggle(MonitorSurface.TILES, MonitorItem.PROFILE))
    }

    @Test
    fun moveReordersWithinBounds() {
        val base = MonitorLayout(tiles = emptyList(), title = emptyList(), lines = listOf(MonitorItem.LEVEL, MonitorItem.STATE, MonitorItem.PROFILE))
        assertEquals(listOf(MonitorItem.STATE, MonitorItem.LEVEL, MonitorItem.PROFILE), base.move(MonitorSurface.LINES, MonitorItem.STATE, -1).lines)
        assertEquals(listOf(MonitorItem.LEVEL, MonitorItem.PROFILE, MonitorItem.STATE), base.move(MonitorSurface.LINES, MonitorItem.STATE, 1).lines)
        assertEquals(base, base.move(MonitorSurface.LINES, MonitorItem.LEVEL, -1))
        assertEquals(base, base.move(MonitorSurface.LINES, MonitorItem.AWAKE, 1))
    }
}
