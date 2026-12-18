package com.dragolabs.able.feature.tools.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ObdMathTest {

    private fun decode(pid: Int, vararg bytes: Int, sub: Int = 0): Double? =
        ObdPids.def(pid)!!.channels[sub].decode(bytes)

    @Test
    fun j1979Formulas() {
        assertEquals(1726.0, decode(0x0C, 0x1A, 0xF8)!!, 0.01)
        assertEquals(50.0, decode(0x0D, 50)!!, 0.0)
        assertEquals(50.0, decode(0x05, 90)!!, 0.0)
        assertEquals(100.0, decode(0x04, 255)!!, 0.01)
        assertEquals(-100.0, decode(0x06, 0)!!, 0.01)
        assertEquals(6.55, decode(0x10, 0x02, 0x8F)!!, 0.001)
        assertEquals(14.1, decode(0x42, 0x37, 0x14)!!, 0.001)
        assertEquals(0.45, decode(0x14, 90, 0xFF)!!, 0.001)
        assertNull(decode(0x14, 90, 0xFF, sub = 1))
        assertEquals(1.0, decode(0x24, 0x80, 0x00, 0, 0)!!, 0.0001)
        assertEquals(12.0, decode(0x5E, 0x00, 0xF0)!!, 0.001)
        assertEquals(12345.6, decode(0xA6, 0x00, 0x01, 0xE2, 0x40)!!, 0.01)
        assertNull(decode(0x66, 0x02, 0, 0, 0, 0)) // sensor A not supported
    }

    @Test
    fun supportedBitmap() {
        val set = ObdPids.supportedFromBitmap(0x00, ElmParser.hexToBytes("BE1FA813"))
        assertTrue(0x01 in set && 0x0C in set && 0x0D in set && 0x20 in set)
        assertFalse(0x02 in set)
    }

    @Test
    fun splitMultiPidAnswer() {
        val msg = ElmParser.hexToBytes("410C1AF80D32055A")
        val out = ObdPids.splitMulti(msg, listOf(0x0C, 0x0D, 0x05))!!
        assertEquals(3, out.size)
        assertEquals(50, out[0x0D]!![0])
        assertNull(ObdPids.splitMulti(ElmParser.hexToBytes("410C1A"), listOf(0x0C)))
    }

    @Test
    fun expressions() {
        val v = intArrayOf(0x1A, 0xF8, 0x80, 0xFF)
        assertEquals(1726.0, ObdExpression.compile("((A*256)+B)/4").evaluate(v), 0.001)
        assertEquals(-1.0, ObdExpression.compile("Signed(D)").evaluate(v), 0.0)
        assertEquals(1.0, ObdExpression.compile("{C:7}").evaluate(v), 0.0)
        assertEquals(8.0, ObdExpression.compile("2^3").evaluate(v), 0.0)
        assertEquals(-5.0, ObdExpression.compile("-(2+3)").evaluate(v), 0.0)
        assertEquals(0x0F.toDouble(), ObdExpression.compile("D & 0x0F").evaluate(v), 0.0)
        assertEquals(26.0, ObdExpression.compile("A >> 0").evaluate(v), 0.0)
        assertEquals(26.0, ObdExpression.compile("max(A, 3)").evaluate(v), 0.0)
        assertEquals(27, ObdExpression.variableIndex("AB"))
        assertEquals(1, ObdExpression.compile("A+B").maxByteIndex)
        listOf("", "A+", "(A", "FOO(A)", "{A:9}", "A $ B", "Q1").forEach {
            try {
                ObdExpression.compile(it)
                fail("should reject '$it'")
            } catch (_: ExprException) {
            }
        }
        try {
            ObdExpression.compile("E").evaluate(v)
            fail("short answer must be rejected")
        } catch (_: ExprException) {
        }
        assertTrue(ObdExpression.compile("A/0").evaluate(v).isNaN())
    }

    @Test
    fun torqueCsv_roundTrip() {
        val text = """
            Name,ShortName,ModeAndPID,Equation,Min Value,Max Value,Units,Header
            Oil temp,Oil,0x221310,A-40,-40,150,°C,7E0
            "Boost, absolute",Boost,22F40B,"((A*256)+B)/100",0,300,kPa,
            Broken,B,ZZ,A,0,1,,
        """.trimIndent()
        var n = 0
        val result = TorqueCsv.import(text) { "id${n++}" }
        assertEquals(2, result.pids.size)
        assertEquals(1, result.skipped)
        assertEquals("221310", result.pids[0].request)
        assertEquals("7E0", result.pids[0].header)
        assertEquals("Boost, absolute", result.pids[1].name)
        val again = TorqueCsv.import(TorqueCsv.export(result.pids)) { "x" }
        assertEquals(result.pids.map { it.copy(id = "x") }, again.pids)
    }

    @Test
    fun customPid_validation() {
        assertNull(CustomPid("1", "A", "A", "015C", "A-40", "°C", -40.0, 210.0).validate())
        assertEquals("request", CustomPid("1", "A", "A", "5C", "A", "", 0.0, 1.0).validate())
        assertEquals("formula", CustomPid("1", "A", "A", "015C", "A+", "", 0.0, 1.0).validate())
        assertEquals("header", CustomPid("1", "A", "A", "015C", "A", "", 0.0, 1.0, header = "XYZ").validate())
        assertEquals("range", CustomPid("1", "A", "A", "015C", "A", "", 1.0, 1.0).validate())
    }

    @Test
    fun fuelEstimates() {
        val car = CarProfile("c", "Car", FuelType.GASOLINE, displacementLiters = 2.0, volumetricEfficiency = 0.85)
        val fromMaf = FuelMath.rate(mapOf(ObdPids.channelId(0x10) to 10.0, ObdPids.channelId(0x0D) to 100.0), car)!!
        assertEquals(FuelSource.MAF, fromMaf.source)
        assertEquals(3.287, fromMaf.litersPerHour, 0.01)
        assertEquals(3.287, fromMaf.litersPer100Km(100.0)!!, 0.01)
        assertNull(fromMaf.litersPer100Km(2.0))
        val fromPid = FuelMath.rate(mapOf(ObdPids.channelId(0x5E) to 6.0), car)!!
        assertEquals(FuelSource.PID_FUEL_RATE, fromPid.source)
        assertNull(FuelMath.rate(mapOf(ObdPids.channelId(0x10) to 10.0), car.copy(fuel = FuelType.DIESEL)))
        val sd = FuelMath.rate(
            mapOf(ObdPids.channelId(0x0B) to 100.0, ObdPids.channelId(0x0F) to 25.0, ObdPids.channelId(0x0C) to 3000.0),
            car,
        )!!
        assertEquals(FuelSource.SPEED_DENSITY, sd.source)
        // 3000 rpm, 2 L, 85 %, 1.168 kg/m3 -> ~49.7 g/s air
        assertEquals(49.7, FuelMath.speedDensityAirGps(3000.0, 100.0, 25.0, 2.0, 0.85), 0.5)
    }

    @Test
    fun tripComputer() {
        val trip = TripComputer()
        trip.add(0, 0.0, 1.0)
        trip.add(1_000, 36.0, 3.6)
        for (i in 2..3601) trip.add(i * 1_000L, 36.0, 3.6)
        assertEquals(36.0, trip.distanceKm, 0.1)
        assertEquals(3.6, trip.fuelLiters, 0.05)
        assertEquals(10.0, trip.litersPer100Km!!, 0.2)
        assertEquals(1.8 * 3.6, trip.cost(1.8)!!, 0.1)
        trip.add(3_700_000, 36.0, 3.6) // 98 s gap: ignored
        assertEquals(36.0, trip.distanceKm, 0.1)
    }

    @Test
    fun performance_zeroTo100() {
        val meter = PerformanceMeter(PerfTest(PerfTestKind.ACCELERATION, 0, 100)) { 0L }
        meter.onSample(0, 0.0)
        assertEquals(PerfState.Armed, meter.state)
        meter.onSample(100, 0.0)
        // 10 km/h per 100 ms -> 100 km/h at t = 1.1 s (start = last zero sample at 0.1 s).
        var t = 200L
        var v = 10.0
        while (meter.state !is PerfState.Done) {
            meter.onSample(t, v)
            t += 100; v += 10
            if (t > 5_000) fail("did not finish")
        }
        val r = (meter.state as PerfState.Done).result
        assertEquals(1.0, r.seconds, 0.01)
        assertTrue(r.distanceM > 10)
    }

    @Test
    fun performance_braking_andAbort() {
        val meter = PerformanceMeter(PerfTest(PerfTestKind.BRAKING, 100, 0)) { 0L }
        meter.onSample(0, 110.0)
        meter.onSample(100, 105.0)
        var t = 200L
        var v = 100.0
        while (meter.state !is PerfState.Done) {
            meter.onSample(t, v)
            t += 100; v = (v - 10).coerceAtLeast(0.0)
            if (t > 5_000) fail("did not finish")
        }
        val r = (meter.state as PerfState.Done).result
        assertTrue(r.distanceM in 10.0..20.0)

        val accel = PerformanceMeter(PerfTest(PerfTestKind.ACCELERATION, 80, 120)) { 0L }
        accel.onSample(0, 70.0)
        accel.onSample(100, 85.0)
        accel.onSample(200, 60.0)
        assertTrue(accel.state is PerfState.Aborted)
    }

    @Test
    fun quarterMile() {
        val meter = PerformanceMeter(PerfTest(PerfTestKind.QUARTER_MILE)) { 0L }
        meter.onSample(0, 0.0)
        var t = 100L
        var v = 0.0
        while (meter.state !is PerfState.Done) {
            v = (v + 2.0).coerceAtMost(180.0)
            meter.onSample(t, v)
            t += 100
            if (t > 60_000) fail("did not finish")
        }
        val r = (meter.state as PerfState.Done).result
        assertEquals(402.336, r.distanceM, 0.01)
        assertTrue(r.seconds in 10.0..20.0)
    }

    @Test
    fun readinessDecoding_diesel() {
        val r = ObdDecoders.readiness(intArrayOf(0x83, 0x0F, 0xE3, 0x41))!!
        assertTrue(r.milOn)
        assertEquals(3, r.dtcCount)
        assertTrue(r.compressionIgnition)
        val pm = r.monitors.first { it.monitor == Monitor.PM_FILTER }
        assertTrue(pm.supported)
        assertFalse(pm.complete)
        assertTrue(r.monitors.first { it.monitor == Monitor.EGR_VVT }.complete)
    }

    @Test
    fun dtcDescriptions() {
        val p0420 = DtcDescriptions.describe("P0420")
        assertTrue(p0420.generic)
        assertNotNull(p0420.description)
        assertEquals(DtcSystem.POWERTRAIN, p0420.system)
        assertEquals("Cylinder 3 misfire detected", DtcDescriptions.describe("P0303").description!!.en)
        assertTrue(DtcDescriptions.describe("P0136").description!!.en.contains("bank 1 sensor 2"))
        val p1234 = DtcDescriptions.describe("P1234")
        assertFalse(p1234.generic)
        assertNull(p1234.description)
        assertTrue(DtcDescriptions.describe("U0100-00").generic)
        assertFalse(DtcDescriptions.describe("B1001").generic)
        assertTrue(DtcDescriptions.isGeneric("P3400"))
        assertFalse(DtcDescriptions.isGeneric("P3000"))
        assertTrue("table should hold a few hundred codes", DtcDescriptions.size > 300)
    }

    @Test
    fun terminalPolicy() {
        assertEquals(TerminalPolicy.Verdict.ALLOW, TerminalPolicy.check("010C", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.ALLOW, TerminalPolicy.check("at rv", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.BLOCK, TerminalPolicy.check("04", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.BLOCK, TerminalPolicy.check("14 FF FF FF", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.BLOCK, TerminalPolicy.check("2E F1 90 00", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.BLOCK, TerminalPolicy.check("ATPP 0C SV 23", safeMode = true))
        assertEquals(TerminalPolicy.Verdict.WARN, TerminalPolicy.check("04", safeMode = false))
        assertEquals(TerminalPolicy.Verdict.WARN, TerminalPolicy.check("3101FF00", safeMode = false))
        assertEquals(TerminalPolicy.Verdict.INVALID, TerminalPolicy.check("01 0C ;rm", safeMode = false))
    }
}
