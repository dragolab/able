package com.dragolabs.able.feature.tools.obd

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmSessionTest {

    private fun connect(sim: ElmSimulator, options: ElmOptions = ElmOptions()): Triple<Elm327Session, ElmInitReport, SimulatedTransport> {
        val transport = SimulatedTransport(sim)
        val session = Elm327Session(transport)
        val report = runBlocking { session.initialize(options) }
        return Triple(session, report, transport)
    }

    @Test
    fun init_can11_multiEcu() {
        val (session, report, transport) = connect(ElmSimulator())
        assertTrue(report.ecuConnected)
        assertEquals(ElmProtocol.CAN_11_500, report.protocol)
        assertEquals("ELM327 v2.1", report.version)
        assertEquals(12.6, report.voltage!!, 0.01)
        assertTrue(report.cloneHints.isEmpty())
        assertTrue(session.singleResponseSuffix)
        assertTrue(transport.received.containsAll(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0", "0100", "ATDPN")))
        val pids = ObdPids.supportedFromBitmap(0, report.pids0100!!)
        assertTrue(0x0C in pids && 0x0D in pids && 0x20 in pids)
    }

    @Test
    fun init_iso9141_slowInit() {
        val sim = ElmSimulator(protocol = ElmProtocol.ISO_9141_2)
        val (_, report, _) = connect(sim)
        assertTrue(report.ecuConnected)
        assertEquals(ElmProtocol.ISO_9141_2, report.protocol)
    }

    @Test
    fun init_cloneQuirks_areDetectedButNotFatal() {
        val sim = ElmSimulator(quirks = ElmSimulator.Quirks(version = "ELM327 v1.5", rejected = setOf("ATAT1", "ATDPN"), voltage = null))
        val (session, report, _) = connect(sim)
        assertTrue(report.ecuConnected)
        assertTrue(CloneHint.FAKE_VERSION in report.cloneHints)
        assertTrue(CloneHint.MISSING_COMMANDS in report.cloneHints)
        assertTrue(CloneHint.NO_VOLTAGE in report.cloneHints)
        assertNull(report.protocol)
        assertFalse(session.singleResponseSuffix)
    }

    @Test
    fun init_ignitionOff_reportsUnableToConnect() {
        val (_, report, _) = connect(ElmSimulator(ignitionOn = false))
        assertFalse(report.ecuConnected)
        assertEquals(ElmError.UNABLE_TO_CONNECT, report.error)
    }

    @Test
    fun init_manualProtocol_sendsAtsp() {
        val (_, report, transport) = connect(ElmSimulator(), ElmOptions(protocol = ElmProtocol.CAN_11_500, adaptiveTiming = 2, timeoutHex = 0x40))
        assertTrue("ATSP6" in transport.received)
        assertTrue("ATAT2" in transport.received)
        assertTrue("ATST40" in transport.received)
        assertTrue(report.ecuConnected)
    }

    @Test(expected = NotAnElmException::class)
    fun init_silentDevice_isNotAnElm() {
        val silent = object : ObdTransport {
            override val description = "silent"
            override suspend fun write(data: ByteArray) = Unit
            override suspend fun read(timeoutMs: Long): ByteArray? = null
            override fun drain() = Unit
            override fun close() = Unit
        }
        runBlocking { Elm327Session(silent).initialize() }
    }

    @Test(expected = ObdLinkException::class)
    fun linkLoss_throwsLinkException() {
        val transport = SimulatedTransport(ElmSimulator())
        val session = Elm327Session(transport)
        transport.close()
        runBlocking { session.exchange("ATI") }
    }

    @Test
    fun timeout_withoutPrompt() {
        val partial = object : ObdTransport {
            var sent = false
            override val description = "partial"
            override suspend fun write(data: ByteArray) { sent = true }
            override suspend fun read(timeoutMs: Long): ByteArray? = if (sent) { sent = false; "41 0C".toByteArray() } else null
            override fun drain() = Unit
            override fun close() = Unit
        }
        val out = runBlocking { Elm327Session(partial).exchange("010C", 100) }
        assertEquals(ElmError.TIMEOUT, (out as ObdOutcome.Fail).error)
    }

    @Test
    fun readPids_multiPid_andCloneFallback() {
        val (session, report, _) = connect(ElmSimulator())
        val diag = ObdDiagnostics(session, report.protocol)
        val (values, multiOk) = runBlocking { diag.readPids(listOf(0x0C, 0x0D, 0x05, 0x10), multi = true) }
        assertTrue(multiOk)
        assertEquals(setOf(0x0C, 0x0D, 0x05, 0x10), values.keys)

        val (s2, r2, _) = connect(ElmSimulator(quirks = ElmSimulator.Quirks(multiPidBroken = true)))
        val (values2, multiOk2) = runBlocking { ObdDiagnostics(s2, r2.protocol).readPids(listOf(0x0C, 0x0D, 0x05), multi = true) }
        assertFalse(multiOk2)
        assertEquals(setOf(0x0C, 0x0D, 0x05), values2.keys)
    }

    @Test
    fun supportedPids_followsChain() {
        val (session, report, _) = connect(ElmSimulator())
        val pids = runBlocking { ObdDiagnostics(session, report.protocol).supportedPids(report.pids0100) }
        assertTrue(0x5C in pids)
        assertTrue(0x42 in pids)
        assertFalse(0x20 in pids)
    }

    @Test
    fun tcpTransport_againstSimulatorServer() {
        val sim = ElmSimulator()
        val server = java.net.ServerSocket(0)
        val thread = Thread {
            server.accept().use { socket ->
                val input = socket.getInputStream()
                val output = socket.getOutputStream()
                val line = StringBuilder()
                try {
                    while (true) {
                        val c = input.read()
                        if (c < 0) break
                        if (c == '\r'.code) {
                            val cmd = line.toString()
                            line.clear()
                            output.write((if (cmd.isBlank()) ">" else sim.respond(cmd)).toByteArray())
                            output.flush()
                        } else {
                            line.append(c.toChar())
                        }
                    }
                } catch (_: IOException) {
                }
            }
        }.apply { isDaemon = true; start() }
        val transport = runBlocking { TcpTransportFactory.connect("127.0.0.1", server.localPort) }
        val session = Elm327Session(transport)
        val report = runBlocking { session.initialize() }
        assertTrue(report.ecuConnected)
        val rpm = runBlocking { session.request(0x01, 0x0C) }
        assertNotNull(rpm.valueOrNull())
        transport.close()
        server.close()
        thread.join(1000)
    }

    @Test
    fun hostPort_parsing() {
        assertEquals("192.168.0.10" to 35000, HostPortParser.parse("192.168.0.10:35000"))
        assertEquals("10.0.2.2" to 35000, HostPortParser.parse("10.0.2.2"))
        assertNull(HostPortParser.parse("host:99999"))
        assertNull(HostPortParser.parse("bad host:1"))
    }
}
