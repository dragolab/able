package com.dragolabs.able.feature.tools.gpstracks

import com.dragolabs.able.core.model.GpsPoint
import com.dragolabs.able.feature.tools.gps.GpsFormat
import com.dragolabs.able.feature.tools.gps.GpsViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMathTest {
    // ~11.1 m per 0.0001° of latitude.
    private fun p(t: Long, lat: Double, alt: Double? = null, seg: Int = 0, speed: Float? = null, acc: Float? = 5f) =
        TrackPoint(t = t, lat = lat, lon = 12.0, alt = alt, speed = speed, accuracy = acc, segment = seg)

    @Test fun haversineKnownDistance() {
        // 1° of latitude ≈ 111.2 km.
        assertEquals(111_195.0, TrackMath.haversineM(45.0, 12.0, 46.0, 12.0), 50.0)
    }

    @Test fun statsDistanceDurationAndSpeed() {
        val pts = (0..10).map { p(it * 5_000L, 45.0 + it * 0.0001) }
        val s = TrackMath.computeStats(pts)
        assertEquals(111.2, s.distanceM, 1.0)
        assertEquals(50_000L, s.durationMs)
        assertEquals(50_000L, s.movingMs)
        assertEquals(111.2 / 50, s.avgSpeedMs, 0.05)
        assertEquals(111.2 / 50 / 10 * 10, s.maxSpeedMs, 0.05)
    }

    @Test fun pausesAreNotCountedInDistanceOrTime() {
        val seg0 = listOf(p(0, 45.0), p(10_000, 45.001))
        // Resumed 10 minutes later, 1 km away: the gap must not count.
        val seg1 = listOf(p(610_000, 45.01, seg = 1), p(620_000, 45.011, seg = 1))
        val s = TrackMath.computeStats(seg0 + seg1)
        assertEquals(2 * 111.2, s.distanceM, 2.0)
        assertEquals(20_000L, s.durationMs)
    }

    @Test fun standingStillIsNotMovingTime() {
        val pts = listOf(p(0, 45.0), p(10_000, 45.000001), p(20_000, 45.000002), p(30_000, 45.001))
        val s = TrackMath.computeStats(pts)
        assertEquals(10_000L, s.movingMs)
        assertEquals(30_000L, s.durationMs)
    }

    @Test fun waypointsDoNotAddDistance() {
        val pts = listOf(p(0, 45.0), p(5_000, 45.0001).copy(waypoint = true, lat = 46.0), p(10_000, 45.0001))
        assertEquals(11.1, TrackMath.computeStats(pts).distanceM, 0.5)
    }

    @Test fun climbUsesSmoothingAndHysteresis() {
        // Noisy flat altitude (±2 m) must give no climb.
        val flat = (0..20).map { p(it * 1000L, 45.0 + it * 0.0001, alt = 100.0 + if (it % 2 == 0) 2.0 else -2.0) }
        val sf = TrackMath.computeStats(flat)
        assertEquals(0.0, sf.ascentM, 0.01)
        assertEquals(0.0, sf.descentM, 0.01)
        // Steady climb of 50 m then descent of 20 m.
        val up = (0..10).map { p(it * 1000L, 45.0 + it * 0.0001, alt = 100.0 + it * 5) }
        val down = (1..4).map { p(10_000L + it * 1000L, 45.001 + it * 0.0001, alt = 150.0 - it * 5) }
        val s = TrackMath.computeStats(up + down)
        assertTrue("ascent ${s.ascentM}", s.ascentM in 35.0..50.0)
        assertTrue("descent ${s.descentM}", s.descentM in 5.0..20.0)
        assertEquals(100.0, s.minAltM!!, 0.01)
        assertEquals(150.0, s.maxAltM!!, 0.01)
    }

    @Test fun filterRejectsInaccurateJitterAndJumps() {
        val last = p(0, 45.0)
        assertFalse(TrackMath.accept(last, p(5_000, 45.001, acc = 80f)))
        assertFalse(TrackMath.accept(last, p(5_000, 45.00001)))
        // 1.1 km in 5 s = 222 m/s: a GPS jump.
        assertFalse(TrackMath.accept(last, p(5_000, 45.01)))
        assertTrue(TrackMath.accept(last, p(5_000, 45.0001)))
        assertTrue(TrackMath.accept(null, p(0, 45.0)))
        // A new segment always starts with the first good fix.
        assertTrue(TrackMath.accept(last, p(5_000, 45.00001, seg = 1)))
    }

    @Test fun maxSpeedIgnoresImplausibleReports() {
        val pts = listOf(p(0, 45.0, speed = 3f), p(5_000, 45.0001, speed = 500f), p(10_000, 45.0002, speed = 4f))
        assertEquals(4.0, TrackMath.computeStats(pts).maxSpeedMs, 0.01)
    }

    @Test fun csvReadsOldSixColumnLines() {
        val old = listOf("1700000000000,45.1,12.2,100.5,1.5,T", "1700000005000,45.2,12.3,,,W", "broken")
        val pts = TrackMath.parseCsv(old)
        assertEquals(2, pts.size)
        assertEquals(100.5, pts[0].alt!!, 0.0)
        assertTrue(pts[1].waypoint)
        assertNull(pts[1].alt)
        assertEquals(0, pts[1].segment)
        assertNull(pts[0].accuracy)
    }

    @Test fun csvRoundTripWithNewColumns() {
        val wp = TrackPoint(5, 45.0, 12.0, 10.0, 1f, waypoint = true, accuracy = 4f, segment = 2, name = "Bar, café & più")
        val back = TrackMath.parseCsv(TrackMath.toCsvLine(wp).lines())
        assertEquals(listOf(wp), back)
    }

    @Test fun gpxRoundTripKeepsSegmentsWaypointsAndTimes() {
        val pts = listOf(
            p(1_700_000_000_000, 45.0, alt = 10.0), p(1_700_000_005_000, 45.0001, alt = 11.0),
            TrackPoint(1_700_000_006_000, 45.0001, 12.0, 11.0, null, waypoint = true, name = "Fontana <1>"),
            p(1_700_000_100_000, 45.001, seg = 1), p(1_700_000_105_000, 45.0011, seg = 1),
        )
        val gpx = TrackMath.toGpx("Giro & ritorno", pts)
        val parsed = TrackMath.parseGpx(gpx.byteInputStream())
        assertNotNull(parsed)
        assertEquals("Giro & ritorno", parsed!!.name)
        assertEquals(5, parsed.points.size)
        val wp = parsed.points.single { it.waypoint }
        assertEquals("Fontana <1>", wp.name)
        assertEquals(setOf(0, 1), parsed.points.filter { !it.waypoint }.map { it.segment }.toSet())
        assertEquals(pts.map { it.t }.sorted(), parsed.points.map { it.t })
        assertEquals(TrackMath.computeStats(pts).distanceM, TrackMath.computeStats(parsed.points).distanceM, 0.01)
    }

    @Test fun gpxImportsRoutesAndPointsWithoutTime() {
        val gpx = """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1">
            <rte><name>R</name><rtept lat="45.0" lon="12.0"/><rtept lat="45.001" lon="12.0"/></rte></gpx>"""
        val parsed = TrackMath.parseGpx(gpx.byteInputStream(), now = 1000)
        assertEquals(2, parsed!!.points.size)
        assertEquals(listOf(1000L, 1001L), parsed.points.map { it.t })
    }

    @Test fun gpxWithoutTrackIsRejected() {
        val gpx = """<gpx version="1.1"><wpt lat="1" lon="2"/></gpx>"""
        assertNull(TrackMath.parseGpx(gpx.byteInputStream()))
    }

    @Test fun profilesFollowDistance() {
        val pts = (0..4).map { p(it * 5_000L, 45.0 + it * 0.0001, alt = 100.0 + it) }
        val elev = TrackMath.profile(pts, speed = false)
        assertEquals(5, elev.size)
        assertEquals(0.0, elev.first().distanceM, 0.0)
        assertEquals(44.5, elev.last().distanceM, 0.5)
        val speed = TrackMath.profile(pts, speed = true)
        assertEquals(4, speed.size)
        assertEquals(2.22, speed.first().value, 0.05)
    }

    @Test fun fileNameIsSafe() {
        assertEquals("Giro-al-lago", TrackFormat.fileName("Giro / al: lago", 1))
        assertEquals("able-track-7", TrackFormat.fileName("///", 7))
    }

    @Test fun relocateKeepsIdentityAndClearsAddress() {
        val saved = GpsPoint(id = 9, latitude = 45.0, longitude = 12.0, accuracyMeters = 20f, timestampEpochMs = 1, label = "Auto", notes = "P2", tags = listOf("Parking"), reverseGeocodedAddress = "Via Roma")
        val fix = GpsPoint(latitude = 45.001, longitude = 12.0, altitudeMeters = 30.0, accuracyMeters = 4f, timestampEpochMs = 99, label = "")
        val r = GpsViewModel.relocated(saved, fix)
        assertEquals(9L, r.id)
        assertEquals("Auto", r.label)
        assertEquals("P2", r.notes)
        assertEquals(listOf("Parking"), r.tags)
        assertEquals(45.001, r.latitude, 0.0)
        assertEquals(4f, r.accuracyMeters)
        assertEquals(99L, r.timestampEpochMs)
        assertNull(r.reverseGeocodedAddress)
        assertEquals(111.2, GpsFormat.distanceMeters(saved, fix), 0.5)
    }
}
