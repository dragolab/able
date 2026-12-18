package com.dragolabs.able.feature.tools.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdDiagnosticsTest {

    private fun diag(sim: ElmSimulator): Pair<ObdDiagnostics, SimulatedTransport> {
        val transport = SimulatedTransport(sim)
        val session = Elm327Session(transport)
        val report = runBlocking { session.initialize() }
        return ObdDiagnostics(session, report.protocol ?: sim.protocol) to transport
    }

    @Test
    fun dtcs_can() {
        val (d, _) = diag(ElmSimulator())
        val report = runBlocking { d.dtcs() }
        assertEquals(listOf("P0420", "P0171"), report.stored.map { it.code })
        assertEquals(listOf("P0300"), report.pending.map { it.code })
        assertEquals(listOf("P0420"), report.permanent.map { it.code })
        assertTrue(report.errors.isEmpty())
    }

    @Test
    fun dtcs_iso9141_paddedSlots() {
        val (d, _) = diag(ElmSimulator(protocol = ElmProtocol.ISO_9141_2))
        val report = runBlocking { d.dtcs() }
        assertEquals(listOf("P0420", "P0171"), report.stored.map { it.code })
    }

    @Test
    fun readiness_sinceClearAndThisCycle() {
        val (d, _) = diag(ElmSimulator())
        val r = runBlocking { d.readiness() }!!
        assertTrue(r.milOn)
        assertEquals(2, r.dtcCount)
        assertFalse(r.compressionIgnition)
        assertTrue(r.supported.any { it.monitor == Monitor.CATALYST && !it.complete })
        val cycle = runBlocking { d.readiness(thisCycle = true) }!!
        assertFalse(cycle.milOn)
        assertEquals(null, cycle.dtcCount)
    }

    @Test
    fun vehicleInfo_can() {
        val (d, _) = diag(ElmSimulator())
        val info = runBlocking { d.vehicleInfo() }
        assertEquals("WDB12345678901234", info.vin)
        assertTrue(info.calibrationIds.contains("CAL-ECM"))
        assertTrue("1A2B3C4D" in info.cvns)
        assertTrue("ECM-EngineControl" in info.ecuNames)
        assertNotNull(info.inUse)
        assertEquals(9, info.inUse!!.counters.size)
    }

    @Test
    fun vehicleInfo_iso9141_joinsSequencedMessages() {
        val (d, _) = diag(ElmSimulator(protocol = ElmProtocol.ISO_9141_2, ecus = listOf(ElmSimulator.SimEcu.engine())))
        assertEquals("WDB12345678901234", runBlocking { d.vehicleInfo() }.vin)
    }

    @Test
    fun freezeFrame() {
        val (d, _) = diag(ElmSimulator())
        val ff = runBlocking { d.freezeFrame() }!!
        assertEquals("P0420", ff.dtc)
        assertTrue(ff.values.any { it.first.id == ObdPids.channelId(0x0C) })
    }

    @Test
    fun scanEcus_can11() {
        val (d, transport) = diag(ElmSimulator())
        val ecus = runBlocking { d.scanEcus() }
        assertEquals(listOf("7E8", "7E9"), ecus.map { it.responseId })
        assertEquals("ENGINE ECU", ecus[0].systemName)
        assertEquals("WDB12345678901234", ecus[0].vin)
        assertEquals("TRANSMISSION", ecus[1].displayName)
        // Header restored to functional addressing afterwards.
        assertEquals("ATSH7DF", transport.received.last { it.startsWith("ATSH") })
    }

    @Test
    fun scanEcus_can29() {
        val (d, transport) = diag(ElmSimulator(protocol = ElmProtocol.CAN_29_500))
        val ecus = runBlocking { d.scanEcus() }
        assertEquals(listOf("18DAF110", "18DAF111"), ecus.map { it.responseId })
        assertEquals("DA10F1", ecus[0].requestHeader)
        assertEquals("ATSHDB33F1", transport.received.last { it.startsWith("ATSH") })
    }

    @Test
    fun udsDtcs_andClear() {
        val (d, _) = diag(ElmSimulator())
        val dtcs = (runBlocking { d.udsDtcs("7E8") } as ObdOutcome.Ok).value
        assertEquals(setOf("P0420-00", "P0171-00"), dtcs.map { it.code }.toSet())
        val p0420 = dtcs.first { it.code == "P0420-00" }
        assertTrue(DtcStatusBit.CONFIRMED in DtcStatusBit.of(p0420.status!!))
        val tcm = (runBlocking { d.udsDtcs("7E9") } as ObdOutcome.Ok).value
        assertEquals("U0100-00", tcm.single().code)
        val after = (runBlocking { d.clearUds("7E9") } as ObdOutcome.Ok).value
        assertTrue(after.isEmpty())
    }

    @Test
    fun clearObd_reReadsToVerify() {
        val (d, _) = diag(ElmSimulator())
        val left = (runBlocking { d.clearObd() } as ObdOutcome.Ok).value
        assertTrue(left.isEmpty())
        assertFalse(runBlocking { d.readiness() }!!.milOn)
    }

    @Test
    fun mode06_can() {
        val (d, _) = diag(ElmSimulator())
        val results = runBlocking { d.mode06() }
        val r = results.single()
        assertEquals(0x21, r.mid)
        assertEquals(0x80, r.tid)
        assertTrue(r.scaled)
        assertTrue(r.passed)
    }

    @Test
    fun customPid_withHeader_andStandardRequest() {
        val (d, transport) = diag(ElmSimulator())
        val rpm = CustomPid("1", "RPM", "RPM", "010C", "((A*256)+B)/4", "rpm", 0.0, 8000.0)
        val v = runBlocking { d.readCustom(rpm) }
        assertTrue(v is ObdOutcome.Ok)
        val ecuDid = CustomPid("2", "ECU name length", "LEN", "22F197", "A", "", 0.0, 255.0, header = "7E0")
        val v2 = (runBlocking { d.readCustom(ecuDid) } as ObdOutcome.Ok).value
        assertEquals('E'.code.toDouble(), v2, 0.0)
        assertTrue("ATSH7E0" in transport.received)
        assertEquals("ATSH7DF", transport.received.last { it.startsWith("ATSH") })
    }

    @Test
    fun codeBytes_roundTrip() {
        val (hi, lo) = ObdDiagnostics.codeBytes("U0100")!!
        assertEquals("U0100", ObdDecoders.dtcCode(hi, lo))
        assertEquals("P0420", ObdDecoders.dtcCode(0x04, 0x20))
        assertEquals("C0035", ObdDecoders.dtcCode(0x40, 0x35))
        assertEquals("B1234", ObdDecoders.dtcCode(0x92, 0x34))
    }
}
