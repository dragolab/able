package com.dragolabs.able.feature.tools.netdiag

import kotlin.math.abs

/** One line of `ping` output that Able understands. */
internal sealed interface PingLine {
    /** "64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=12.3 ms" */
    data class Reply(val from: String, val seq: Int?, val ttl: Int?, val timeMs: Double?) : PingLine

    /** "From 192.168.1.1: icmp_seq=1 Time to live exceeded" (traceroute hop). */
    data class TtlExceeded(val from: String) : PingLine

    /** "PING example.com (93.184.216.34) 56(84) bytes of data." */
    data class Header(val host: String, val ip: String) : PingLine

    /** "4 packets transmitted, 3 received, 25% packet loss, time 3004ms" */
    data class Summary(val sent: Int, val received: Int) : PingLine

    /** "From x icmp_seq=2 Destination Host Unreachable" and similar errors. */
    data class Unreachable(val from: String, val reason: String) : PingLine
}

/** Parser for the output of the system `ping` (iputils and toybox formats). Pure, JVM-tested. */
internal object PingParser {
    private val reply = Regex("""bytes from ([^\s(]+?)(?: \(([^)]+)\))?:\s""")
    private val from = Regex("""^From ([^\s(]+?)(?: \(([^)]+)\))?:?\s+(?:icmp_seq=\d+\s+)?(.*)$""")
    private val header = Regex("""^PING ([^\s(]+) \(([^)]+)\)""")
    private val summary = Regex("""(\d+) packets transmitted, (\d+) (?:packets )?received""")

    fun parse(line: String): PingLine? {
        val l = line.trim()
        summary.find(l)?.let { return PingLine.Summary(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        header.find(l)?.let { return PingLine.Header(it.groupValues[1], it.groupValues[2]) }
        if (l.contains("bytes from ")) {
            val m = reply.find(l) ?: return null
            val ip = m.groupValues[2].ifEmpty { m.groupValues[1] }
            return PingLine.Reply(
                from = ip,
                seq = Regex("""icmp_seq=(\d+)""").find(l)?.groupValues?.get(1)?.toIntOrNull(),
                ttl = Regex("""ttl=(\d+)""").find(l)?.groupValues?.get(1)?.toIntOrNull(),
                timeMs = Regex("""time[=<]([\d.]+)""").find(l)?.groupValues?.get(1)?.toDoubleOrNull(),
            )
        }
        from.find(l)?.let { m ->
            val ip = m.groupValues[2].ifEmpty { m.groupValues[1] }
            val reason = m.groupValues[3].trim()
            return if (reason.contains("Time to live exceeded", ignoreCase = true) || reason.contains("Time exceeded", ignoreCase = true)) {
                PingLine.TtlExceeded(ip)
            } else {
                PingLine.Unreachable(ip, reason)
            }
        }
        return null
    }

    /** True when the output says the app may not open ICMP sockets (fall back to TCP). */
    fun isIcmpDenied(output: String): Boolean = listOf("Operation not permitted", "Permission denied", "socket: ", "icmp open socket")
        .any { output.contains(it, ignoreCase = true) }

    fun isUnknownHost(output: String): Boolean = listOf("unknown host", "Name or service not known", "No address associated", "bad address")
        .any { output.contains(it, ignoreCase = true) }
}

/** Ping statistics: [times] holds one entry per probe, null for a lost one. */
internal data class PingStats(val sent: Int, val received: Int, val minMs: Double?, val avgMs: Double?, val maxMs: Double?, val jitterMs: Double?) {
    val lossPercent: Int get() = if (sent == 0) 0 else ((sent - received) * 100 + sent / 2) / sent

    companion object {
        fun of(times: List<Double?>): PingStats {
            val ok = times.filterNotNull()
            val jitter = if (ok.size < 2) null else ok.zipWithNext { a, b -> abs(b - a) }.average()
            return PingStats(times.size, ok.size, ok.minOrNull(), ok.takeIf { it.isNotEmpty() }?.average(), ok.maxOrNull(), jitter)
        }
    }
}

/** IPv4 subnet helpers (NET-001/NET-003). Pure, JVM-tested. */
internal object Subnet {
    fun mask(prefix: Int): String {
        val p = prefix.coerceIn(0, 32)
        val m = if (p == 0) 0 else (-1 shl (32 - p))
        return "${m ushr 24 and 255}.${m ushr 16 and 255}.${m ushr 8 and 255}.${m and 255}"
    }

    fun toInt(ip: String): Int? {
        val p = ip.split('.').map { it.toIntOrNull() ?: return null }
        if (p.size != 4 || p.any { it !in 0..255 }) return null
        return (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
    }

    fun fromInt(v: Int) = "${v ushr 24 and 255}.${v ushr 16 and 255}.${v ushr 8 and 255}.${v and 255}"

    fun network(ip: String, prefix: Int): String? {
        val v = toInt(ip) ?: return null
        val bits = prefix.coerceIn(0, 32)
        val m = if (bits == 0) 0 else (-1 shl (32 - bits))
        return "${fromInt(v and m)}/$bits"
    }
}

/** Wi-Fi channel and band from the centre frequency in MHz. */
internal object WifiBands {
    fun band(mhz: Int): String? = when (mhz) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5899 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        in 58000..71000 -> "60 GHz"
        else -> null
    }

    fun channel(mhz: Int): Int? = when (mhz) {
        2484 -> 14
        in 2412..2472 -> (mhz - 2407) / 5
        in 4900..5899 -> (mhz - 5000) / 5
        in 5925..7125 -> (mhz - 5950) / 5
        else -> null
    }
}

/** Default port list for the per-host port scan ("top 100" of common TCP services). */
internal val TopPorts = listOf(
    7, 9, 13, 21, 22, 23, 25, 26, 37, 53, 79, 80, 81, 88, 106, 110, 111, 113, 119, 135, 139, 143, 144, 179, 199,
    389, 427, 443, 444, 445, 465, 513, 514, 515, 543, 544, 548, 554, 587, 631, 646, 873, 990, 993, 995, 1025, 1026,
    1027, 1028, 1029, 1110, 1433, 1720, 1723, 1755, 1883, 1900, 2000, 2001, 2049, 2121, 2717, 3000, 3128, 3306, 3389,
    3986, 4899, 5000, 5009, 5051, 5060, 5101, 5190, 5357, 5432, 5631, 5666, 5800, 5900, 6000, 6001, 6646, 7070, 8000,
    8008, 8009, 8080, 8081, 8443, 8888, 9100, 9999, 10000, 32768, 49152, 49153, 49154, 62078,
)

/** Short service names for well-known ports, shown next to open ports. */
internal fun portService(port: Int): String? = when (port) {
    21 -> "FTP"; 22 -> "SSH"; 23 -> "Telnet"; 25 -> "SMTP"; 53 -> "DNS"; 80, 8000, 8008, 8080, 8081 -> "HTTP"
    110 -> "POP3"; 139 -> "NetBIOS"; 143 -> "IMAP"; 443, 8443 -> "HTTPS"; 445 -> "SMB"; 548 -> "AFP"; 554 -> "RTSP"
    631 -> "IPP"; 1883 -> "MQTT"; 1900 -> "UPnP"; 3306 -> "MySQL"; 3389 -> "RDP"; 5000 -> "UPnP/NAS"; 5060 -> "SIP"
    5432 -> "PostgreSQL"; 5900 -> "VNC"; 8009 -> "Cast"; 9100 -> "Printer"; 62078 -> "iPhone sync"
    else -> null
}
