package com.dragolabs.able.feature.tools.netdiag

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Record types offered by the DNS lookup (NET-002). Codes from RFC 1035 / RFC 3596. */
internal enum class DnsType(val code: Int) { A(1), AAAA(28), MX(15), TXT(16), CNAME(5), NS(2) }

internal data class DnsRecord(val type: String, val name: String, val value: String, val ttl: Long)

/** A parsed answer: response code (0 = NOERROR) and the answer-section records. */
internal data class DnsResult(val rcode: Int, val records: List<DnsRecord>, val truncated: Boolean = false)

/**
 * Minimal DNS message codec (RFC 1035): builds a single-question query and parses the answer
 * section with name compression. Pure Kotlin so it is unit-tested on the JVM.
 */
internal object DnsCodec {

    fun buildQuery(id: Int, name: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.writeShort(id and 0xFFFF)
        d.writeShort(0x0100) // standard query, recursion desired
        d.writeShort(1) // QDCOUNT
        d.writeShort(0)
        d.writeShort(0)
        d.writeShort(0)
        name.trim().trimEnd('.').split('.').filter { it.isNotEmpty() }.forEach { label ->
            val bytes = label.toByteArray(Charsets.US_ASCII)
            require(bytes.size in 1..63) { "label too long" }
            d.writeByte(bytes.size)
            d.write(bytes)
        }
        d.writeByte(0)
        d.writeShort(type)
        d.writeShort(1) // IN
        return out.toByteArray()
    }

    fun responseId(bytes: ByteArray): Int = if (bytes.size < 2) -1 else ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)

    fun parse(bytes: ByteArray): DnsResult {
        require(bytes.size >= 12) { "short DNS message" }
        val flags = u16(bytes, 2)
        val rcode = flags and 0x0F
        val truncated = flags and 0x0200 != 0
        val qd = u16(bytes, 4)
        val an = u16(bytes, 6)
        var pos = 12
        repeat(qd) {
            pos = readName(bytes, pos).second
            pos += 4
        }
        val records = mutableListOf<DnsRecord>()
        repeat(an) {
            val (name, afterName) = readName(bytes, pos)
            pos = afterName
            require(pos + 10 <= bytes.size) { "truncated record" }
            val type = u16(bytes, pos)
            val ttl = ((u16(bytes, pos + 4).toLong()) shl 16) or u16(bytes, pos + 6).toLong()
            val len = u16(bytes, pos + 8)
            val start = pos + 10
            require(start + len <= bytes.size) { "truncated rdata" }
            records += DnsRecord(typeName(type), name, rdata(bytes, type, start, len), ttl)
            pos = start + len
        }
        return DnsResult(rcode, records, truncated)
    }

    fun typeName(code: Int): String = DnsType.entries.firstOrNull { it.code == code }?.name ?: when (code) {
        6 -> "SOA"
        12 -> "PTR"
        33 -> "SRV"
        else -> "TYPE$code"
    }

    fun rcodeName(rcode: Int): String = when (rcode) {
        0 -> "NOERROR"
        1 -> "FORMERR"
        2 -> "SERVFAIL"
        3 -> "NXDOMAIN"
        4 -> "NOTIMP"
        5 -> "REFUSED"
        else -> "RCODE $rcode"
    }

    private fun rdata(b: ByteArray, type: Int, start: Int, len: Int): String = when (type) {
        1, 28 -> if (len == 4 || len == 16) InetAddress.getByAddress(b.copyOfRange(start, start + len)).hostAddress.orEmpty() else hex(b, start, len)
        2, 5, 12 -> readName(b, start).first
        15 -> "${u16(b, start)} ${readName(b, start + 2).first}"
        16 -> {
            val parts = mutableListOf<String>()
            var p = start
            while (p < start + len) {
                val l = b[p].toInt() and 0xFF
                parts += String(b, p + 1, minOf(l, start + len - p - 1), Charsets.UTF_8)
                p += 1 + l
            }
            parts.joinToString("") { it }
        }
        6 -> {
            val (mname, p1) = readName(b, start)
            val (rname, _) = readName(b, p1)
            "$mname $rname"
        }
        33 -> "${u16(b, start)} ${u16(b, start + 2)} ${u16(b, start + 4)} ${readName(b, start + 6).first}"
        else -> hex(b, start, len)
    }

    /** Returns the dotted name and the position right after it in the message (not after a pointer target). */
    fun readName(b: ByteArray, offset: Int): Pair<String, Int> {
        val labels = mutableListOf<String>()
        var pos = offset
        var end = -1
        var jumps = 0
        while (true) {
            require(pos < b.size) { "name out of bounds" }
            val len = b[pos].toInt() and 0xFF
            when {
                len == 0 -> {
                    if (end < 0) end = pos + 1
                    break
                }
                len and 0xC0 == 0xC0 -> {
                    require(pos + 1 < b.size) { "pointer out of bounds" }
                    if (end < 0) end = pos + 2
                    pos = ((len and 0x3F) shl 8) or (b[pos + 1].toInt() and 0xFF)
                    require(++jumps < 64) { "name pointer loop" }
                }
                else -> {
                    require(pos + 1 + len <= b.size) { "label out of bounds" }
                    labels += String(b, pos + 1, len, Charsets.US_ASCII)
                    pos += 1 + len
                }
            }
        }
        return (if (labels.isEmpty()) "." else labels.joinToString(".")) to end
    }

    private fun u16(b: ByteArray, p: Int) = ((b[p].toInt() and 0xFF) shl 8) or (b[p + 1].toInt() and 0xFF)

    private fun hex(b: ByteArray, start: Int, len: Int) = (start until start + len).joinToString("") { "%02x".format(b[it]) }

    /** Plain DNS to [server]:53 over UDP, retrying over TCP when the answer is truncated. */
    fun queryServer(server: String, name: String, type: Int, timeoutMs: Int = 3000): DnsResult {
        val id = (Math.random() * 0xFFFF).toInt()
        val query = buildQuery(id, name, type)
        val udp = DatagramSocket().use { s ->
            s.soTimeout = timeoutMs
            val addr = InetAddress.getByName(server)
            s.send(DatagramPacket(query, query.size, addr, 53))
            val buf = ByteArray(4096)
            var answer: ByteArray
            do {
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                answer = buf.copyOf(p.length)
            } while (responseId(answer) != id)
            parse(answer)
        }
        if (!udp.truncated) return udp
        Socket().use { s ->
            s.connect(InetSocketAddress(server, 53), timeoutMs)
            s.soTimeout = timeoutMs
            val o = DataOutputStream(s.getOutputStream())
            o.writeShort(query.size)
            o.write(query)
            o.flush()
            val i = DataInputStream(s.getInputStream())
            val len = i.readUnsignedShort()
            val data = ByteArray(len)
            i.readFully(data)
            return parse(data)
        }
    }
}
