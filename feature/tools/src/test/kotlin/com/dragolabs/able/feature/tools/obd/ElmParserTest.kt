package com.dragolabs.able.feature.tools.obd

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElmParserTest {

    private fun reply(cmd: String, raw: String) = ElmReply(cmd, ElmParser.cleanLines(raw, cmd), raw)

    @Test
    fun cleanLines_removesEchoSearchingAndBusInit() {
        val lines = ElmParser.cleanLines("0100\r\rSEARCHING...\r41 00 BE 3E B8 11\r\r", "0100")
        assertEquals(listOf("41 00 BE 3E B8 11"), lines)
        val legacy = ElmParser.cleanLines("BUS INIT: ...OK\r41 0C 1A F8\r", "010C")
        assertEquals(listOf("41 0C 1A F8"), legacy)
        val inline = ElmParser.cleanLines("BUS INIT: ...OK41 0C 1A F8\r", "010C")
        assertEquals(listOf("41 0C 1A F8"), inline)
    }

    @Test
    fun errors_areRecognised() {
        assertEquals(ElmError.NO_DATA, ElmParser.errorOf("NO DATA"))
        assertEquals(ElmError.UNABLE_TO_CONNECT, ElmParser.errorOf("UNABLE TO CONNECT"))
        assertEquals(ElmError.BUS_INIT_ERROR, ElmParser.errorOf("BUS INIT: ...ERROR"))
        assertEquals(ElmError.STOPPED, ElmParser.errorOf("STOPPED"))
        assertEquals(ElmError.CAN_ERROR, ElmParser.errorOf("CAN ERROR"))
        assertEquals(ElmError.UNKNOWN_COMMAND, ElmParser.errorOf("?"))
        assertEquals(ElmError.INTERNAL_ERROR, ElmParser.errorOf("ERR94"))
        assertEquals(ElmError.DATA_ERROR, ElmParser.errorOf("<DATA ERROR"))
        assertNull(ElmParser.errorOf("410C1AF8"))
    }

    @Test
    fun singleFrame_andMultipleEcus() {
        val r = reply("0100", "4100BE3EB811\r4100 98 18 80 01\r")
        val msgs = (ElmParser.responsesFor(r, 1, 0) as ObdOutcome.Ok).value
        assertEquals(2, msgs.size)
        val merged = Elm327Session.mergeBitmaps(msgs)!!
        assertArrayEquals(ElmParser.hexToBytes("BE3EB811").also { for (i in 0..3) it[i] = (it[i].toInt() or ElmParser.hexToBytes("98188001")[i].toInt()).toByte() }, merged)
    }

    @Test
    fun isoTpMultiFrame_headersOff() {
        val raw = "014\r0: 49 02 01 31 47 31\r1: 4A 43 35 34 34 34 52\r2: 37 32 35 32 33 36 37\r"
        val msgs = ElmParser.messages(ElmParser.cleanLines(raw, "0902"))
        assertEquals(1, msgs.size)
        assertEquals(20, msgs[0].size)
        assertEquals("1G1JC5444R7252367", ObdDecoders.vin(msgs, isCan = true))
    }

    @Test
    fun negativeResponse_isReported() {
        val out = ElmParser.responsesFor(reply("0902", "7F 09 12\r"), 9, 2)
        assertEquals(ElmError.NEGATIVE_RESPONSE, (out as ObdOutcome.Fail).error)
        val uds = ElmParser.responsesForPrefix(reply("22F190", "7F2278\r62F19057444231\r"), 0x22, byteArrayOf(0xF1.toByte(), 0x90.toByte()))
        assertTrue(uds is ObdOutcome.Ok)
        val nrc = ElmParser.responsesForPrefix(reply("22F190", "7F2231\r"), 0x22, byteArrayOf(0xF1.toByte(), 0x90.toByte()))
        assertEquals("31", (nrc as ObdOutcome.Fail).raw)
    }

    @Test
    fun noData_isAFailure() {
        val out = ElmParser.responsesFor(reply("010C", "NO DATA\r"), 1, 0x0C)
        assertEquals(ElmError.NO_DATA, (out as ObdOutcome.Fail).error)
    }

    @Test
    fun headerFrames_11and29bit() {
        val f11 = ElmParser.headerFrames(listOf("7E8064100BE3EB811", "7E9064100 80000001", "7E81014490201314731", "7E8214A4335343434"), extended = false)
        assertEquals(listOf("7E8", "7E9", "7E8"), f11.map { it.first })
        assertEquals(0x41, f11[0].second.u(0))
        val f29 = ElmParser.headerFrames(listOf("18DAF110064100BE3EB811"), extended = true)
        assertEquals("18DAF110", f29.single().first)
        assertEquals(6, f29.single().second.size)
    }

    @Test
    fun voltageAndProtocol() {
        assertEquals(12.6, ElmParser.parseVoltage("12.6V")!!, 0.001)
        assertEquals(14.1, ElmParser.parseVoltage("14,1 V")!!, 0.001)
        assertNull(ElmParser.parseVoltage("?"))
        assertEquals(ElmProtocol.CAN_11_500, ElmProtocol.fromDpn("A6"))
        assertEquals(ElmProtocol.ISO_9141_2, ElmProtocol.fromDpn("3"))
        assertNull(ElmProtocol.fromDpn("B6"))
    }
}
