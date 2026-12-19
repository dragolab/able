package com.dragolabs.able.feature.tools.netdiag

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetDiagLogicTest {

    // --- ping output ---

    @Test
    fun ping_parsesReplyHeaderAndSummary() {
        assertEquals(PingLine.Header("example.com", "93.184.216.34"), PingParser.parse("PING example.com (93.184.216.34) 56(84) bytes of data."))
        val r = PingParser.parse("64 bytes from 1.1.1.1: icmp_seq=3 ttl=57 time=12.4 ms") as PingLine.Reply
        assertEquals("1.1.1.1", r.from)
        assertEquals(3, r.seq)
        assertEquals(57, r.ttl)
        assertEquals(12.4, r.timeMs!!, 0.001)
        val named = PingParser.parse("64 bytes from one.one.one.one (1.1.1.1): icmp_seq=1 ttl=57 time=9 ms") as PingLine.Reply
        assertEquals("1.1.1.1", named.from)
        val v6 = PingParser.parse("64 bytes from 2606:4700::1111: icmp_seq=2 ttl=58 time=10.1 ms") as PingLine.Reply
        assertEquals("2606:4700::1111", v6.from)
        assertEquals(PingLine.Summary(4, 3), PingParser.parse("4 packets transmitted, 3 received, 25% packet loss, time 3004ms"))
    }

    @Test
    fun ping_parsesTtlExceededAndUnreachable() {
        assertEquals(PingLine.TtlExceeded("192.168.1.1"), PingParser.parse("From 192.168.1.1 icmp_seq=1 Time to live exceeded"))
        assertEquals(PingLine.TtlExceeded("10.0.0.1"), PingParser.parse("From _gateway (10.0.0.1) icmp_seq=1 Time to live exceeded"))
        val u = PingParser.parse("From 192.168.1.5 icmp_seq=2 Destination Host Unreachable") as PingLine.Unreachable
        assertEquals("192.168.1.5", u.from)
        assertNull(PingParser.parse("--- 1.1.1.1 ping statistics ---"))
        assertTrue(PingParser.isIcmpDenied("ping: socket: Operation not permitted"))
        assertTrue(PingParser.isUnknownHost("ping: unknown host nope.invalid"))
    }

    @Test
    fun pingStats_minAvgMaxLossJitter() {
        val s = PingStats.of(listOf(10.0, null, 20.0, 30.0))
        assertEquals(4, s.sent)
        assertEquals(3, s.received)
        assertEquals(25, s.lossPercent)
        assertEquals(10.0, s.minMs!!, 0.0)
        assertEquals(20.0, s.avgMs!!, 0.0)
        assertEquals(30.0, s.maxMs!!, 0.0)
        assertEquals(10.0, s.jitterMs!!, 0.0)
        assertNull(PingStats.of(listOf(null)).avgMs)
    }

    // --- DNS ---

    private fun answer(type: Int, rdata: ByteArray, ttl: Int = 300): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        val q = DnsCodec.buildQuery(0x1234, "example.com", type)
        d.write(q.copyOfRange(0, 2))
        d.writeShort(0x8180)
        d.writeShort(1)
        d.writeShort(1)
        d.writeShort(0)
        d.writeShort(0)
        d.write(q.copyOfRange(12, q.size))
        d.writeShort(0xC00C) // pointer to the question name
        d.writeShort(type)
        d.writeShort(1)
        d.writeInt(ttl)
        d.writeShort(rdata.size)
        d.write(rdata)
        return out.toByteArray()
    }

    @Test
    fun dns_buildQuery() {
        val q = DnsCodec.buildQuery(0x1234, "example.com.", 28)
        assertEquals(0x1234, DnsCodec.responseId(q))
        val expectedName = byteArrayOf(7) + "example".toByteArray() + byteArrayOf(3) + "com".toByteArray() + byteArrayOf(0)
        assertArrayEquals(expectedName, q.copyOfRange(12, 12 + expectedName.size))
        assertEquals(12 + expectedName.size + 4, q.size)
        assertEquals(28, q[q.size - 3].toInt())
    }

    @Test
    fun dns_parsesARecordWithCompression() {
        val r = DnsCodec.parse(answer(1, byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)))
        assertEquals(0, r.rcode)
        assertEquals(listOf(DnsRecord("A", "example.com", "93.184.216.34", 300)), r.records)
    }

    @Test
    fun dns_parsesAaaaMxTxtAndCname() {
        val v6 = ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[15] = 1 }
        assertEquals("2001:0:0:0:0:0:0:1", DnsCodec.parse(answer(28, v6)).records.single().value)
        // MX 10 pointing back at example.com (pointer to offset 12).
        val mx = byteArrayOf(0, 10, 4) + "mail".toByteArray() + byteArrayOf(0xC0.toByte(), 12)
        assertEquals("10 mail.example.com", DnsCodec.parse(answer(15, mx)).records.single().value)
        val txt = byteArrayOf(5) + "hello".toByteArray() + byteArrayOf(6) + " world".toByteArray()
        assertEquals("hello world", DnsCodec.parse(answer(16, txt)).records.single().value)
        val cname = byteArrayOf(3) + "www".toByteArray() + byteArrayOf(0xC0.toByte(), 12)
        val rec = DnsCodec.parse(answer(5, cname)).records.single()
        assertEquals("CNAME", rec.type)
        assertEquals("www.example.com", rec.value)
    }

    @Test
    fun dns_nxdomainAndRcodeNames() {
        val bytes = answer(1, byteArrayOf(1, 2, 3, 4))
        bytes[3] = 0x83.toByte()
        bytes[7] = 0 // no answers
        val r = DnsCodec.parse(bytes)
        assertEquals(3, r.rcode)
        assertTrue(r.records.isEmpty())
        assertEquals("NXDOMAIN", DnsCodec.rcodeName(3))
    }

    @Test(expected = IllegalArgumentException::class)
    fun dns_rejectsPointerLoop() {
        DnsCodec.readName(byteArrayOf(0xC0.toByte(), 0), 0)
    }

    // --- subnet math, Wi-Fi bands ---

    @Test
    fun subnet_maskNetworkBroadcastHosts() {
        assertEquals("255.255.255.0", Subnet.mask(24))
        assertEquals("255.255.252.0", Subnet.mask(22))
        assertEquals("0.0.0.0", Subnet.mask(0))
        assertEquals("192.168.1.0/24", Subnet.network("192.168.1.42", 24))
        assertEquals("192.168.1.255", broadcastOf("192.168.1.42", 24))
        assertEquals("10.0.3.255", broadcastOf("10.0.1.7", 22))
        val hosts = subnetHosts("192.168.1.42", 24)
        assertEquals(253, hosts.size)
        assertTrue("192.168.1.42" !in hosts && "192.168.1.1" in hosts && "192.168.1.254" in hosts)
        assertEquals(1021, subnetHosts("10.0.0.5", 16).size) // clamped to /22
        assertNull(Subnet.toInt("300.1.1.1"))
    }

    @Test
    fun wifi_bandAndChannel() {
        assertEquals("2.4 GHz", WifiBands.band(2437))
        assertEquals(6, WifiBands.channel(2437))
        assertEquals(14, WifiBands.channel(2484))
        assertEquals("5 GHz", WifiBands.band(5180))
        assertEquals(36, WifiBands.channel(5180))
        assertEquals("6 GHz", WifiBands.band(5955))
        assertEquals(1, WifiBands.channel(5955))
    }

    // --- Wake-on-LAN ---

    @Test
    fun wol_macNormalizationAndMagicPacket() {
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aa-bb-cc-dd-ee-ff"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aabb.ccdd.eeff"))
        assertNull(normalizeMac("aa:bb:cc:dd:ee"))
        assertNull(normalizeMac("zz:bb:cc:dd:ee:ff"))
        val p = magicPacket("01:02:03:04:05:06")!!
        assertEquals(102, p.size)
        assertTrue(p.take(6).all { it == 0xFF.toByte() })
        assertEquals(6.toByte(), p[101])
        val secure = magicPacket("01:02:03:04:05:06", "a1:b2:c3:d4:e5:f6")!!
        assertEquals(108, secure.size)
        assertEquals(0xF6.toByte(), secure[107])
        assertNull(magicPacket("01:02:03:04:05:06", "bad"))
    }
}
