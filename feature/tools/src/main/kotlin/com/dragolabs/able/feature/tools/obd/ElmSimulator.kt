package com.dragolabs.able.feature.tools.obd

import java.io.IOException
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Behaviour model of an ELM327 connected to a car, written from the ELM327 datasheet and the
 * SAE J1979 / ISO 15765 / ISO 14229 public message formats. Used by the "Demo car" adapter and
 * by unit tests. It covers what Able uses: AT configuration, CAN 11/29 bit with ISO-TP output
 * (headers on/off), ISO 9141 slow init with `BUS INIT`, multi-ECU answers, Mode 01-0A, UDS 0x22,
 * 0x19 and 0x14, header switching and some clone quirks.
 */
class ElmSimulator(
    val protocol: ElmProtocol = ElmProtocol.CAN_11_500,
    val ecus: List<SimEcu> = listOf(SimEcu.engine(), SimEcu.transmission()),
    val quirks: Quirks = Quirks(),
    /** Ignition off: the ECUs do not answer (`UNABLE TO CONNECT` on the first request). */
    var ignitionOn: Boolean = true,
) {
    data class Quirks(
        val version: String = "ELM327 v2.1",
        /** AT commands answered with `?` (cheap clones). */
        val rejected: Set<String> = emptySet(),
        val voltage: String? = "12.6V",
        /** Multi-PID requests answered only for the first PID (broken clones). */
        val multiPidBroken: Boolean = false,
    )

    private var echo = true
    private var spaces = true
    private var headers = false
    private var linefeeds = true
    private var searched = false
    private var busInitDone = false
    private var header: String? = null
    private var receiveFilter: String? = null
    var tick = 0
        private set

    val extended: Boolean get() = protocol == ElmProtocol.CAN_29_500 || protocol == ElmProtocol.CAN_29_250
    val isCan: Boolean get() = protocol.isCan

    /** Full answer to one command line, ending with the `>` prompt. */
    fun respond(rawCommand: String): String {
        val cmd = rawCommand.trim().uppercase().replace(" ", "")
        val body = handle(cmd)
        val eol = if (linefeeds) "\r\n" else "\r"
        val sb = StringBuilder()
        if (echo) sb.append(rawCommand.trim()).append(eol)
        body.forEach { sb.append(it).append(eol) }
        sb.append(eol).append('>')
        return sb.toString()
    }

    private fun handle(cmd: String): List<String> {
        if (cmd.isEmpty()) return emptyList()
        if (cmd.startsWith("AT")) return handleAt(cmd)
        if (!cmd.all { it in "0123456789ABCDEF" }) return listOf("?")
        tick++
        if (!ignitionOn) return listOf(if (searchingNeeded()) "SEARCHING..." else "", "UNABLE TO CONNECT").filter { it.isNotEmpty() }
        val pre = mutableListOf<String>()
        if (searchingNeeded()) {
            searched = true
            pre += "SEARCHING..."
        }
        if (!isCan && !busInitDone) {
            busInitDone = true
            pre += "BUS INIT: ...OK"
        }
        var hex = cmd
        if (hex.length % 2 == 1) hex = hex.dropLast(1) // "010C1": expected-responses digit
        if (hex.length < 2) return listOf("?")
        val request = ElmParser.hexToBytes(hex)
        val targets = targetEcus()
        val answers = targets.mapNotNull { ecu -> ecu.answer(request, this)?.let { ecu to it } }
        if (answers.isEmpty()) return pre + "NO DATA"
        return pre + answers.flatMap { (ecu, payload) -> format(ecu, payload) }
    }

    private fun searchingNeeded() = !searched && protocolSetting == '0'

    private var protocolSetting = '0'

    private fun targetEcus(): List<SimEcu> {
        val h = header
        val functional = h == null || h == "7DF" || h == "DB33F1" || h == "18DB33F1"
        var list = if (functional) ecus else ecus.filter { it.requestId(extended) == h || "18$h" == it.requestId(extended) }
        receiveFilter?.let { f -> list = list.filter { it.responseId(extended) == f } }
        return list
    }

    private fun handleAt(cmd: String): List<String> {
        val at = cmd.removePrefix("AT")
        if (cmd in quirks.rejected) return listOf("?")
        return when {
            at == "Z" -> {
                echo = true; spaces = true; headers = false; linefeeds = true; searched = false; busInitDone = false
                header = null; receiveFilter = null; protocolSetting = '0'
                listOf("", quirks.version)
            }
            at == "WS" -> listOf(quirks.version)
            at == "I" -> listOf(quirks.version)
            at == "@1" -> listOf("OBDII to RS232 Interpreter")
            at == "RV" -> listOf(quirks.voltage ?: "?")
            at == "E0" -> { echo = false; listOf("OK") }
            at == "E1" -> { echo = true; listOf("OK") }
            at == "L0" -> { linefeeds = false; listOf("OK") }
            at == "L1" -> { linefeeds = true; listOf("OK") }
            at == "S0" -> { spaces = false; listOf("OK") }
            at == "S1" -> { spaces = true; listOf("OK") }
            at == "H0" -> { headers = false; listOf("OK") }
            at == "H1" -> { headers = true; listOf("OK") }
            at.startsWith("AT") && at.length == 3 -> listOf("OK")
            at.startsWith("ST") || at == "AL" || at.startsWith("IB") || at.startsWith("CP") -> listOf("OK")
            at.startsWith("SP") || at.startsWith("TP") -> {
                protocolSetting = at.last().let { if (at.length == 4 && at[2] == 'A') at[3] else it }
                searched = false
                busInitDone = false
                listOf("OK")
            }
            at == "DPN" -> listOf((if (protocolSetting == '0') "A" else "") + protocol.code)
            at == "DP" -> listOf((if (protocolSetting == '0') "AUTO, " else "") + protocol.label)
            at.startsWith("SH") -> {
                header = at.removePrefix("SH")
                listOf("OK")
            }
            at.startsWith("CRA") -> {
                receiveFilter = at.removePrefix("CRA").ifEmpty { null }
                listOf("OK")
            }
            at == "AR" -> { receiveFilter = null; listOf("OK") }
            at.startsWith("FC") -> listOf("OK")
            at == "D" -> { headers = false; spaces = true; echo = true; listOf("OK") }
            at == "PC" -> listOf("OK")
            else -> listOf("?")
        }
    }

    private fun hex(bytes: List<Int>): String = bytes.joinToString(if (spaces) " " else "") { "%02X".format(it) }

    /** Formats one ECU answer the way the ELM327 prints it. */
    private fun format(ecu: SimEcu, payload: List<Int>): List<String> {
        if (!isCan) {
            // ISO 9141 / KWP: one message per line, at most 7 data bytes; headers on adds 48 6B addr ... checksum.
            val chunks = if (payload.size <= 7) listOf(payload) else legacyChunks(payload)
            return chunks.map { c ->
                if (headers) hex(listOf(0x48, 0x6B, ecu.legacyAddress) + c + ((0x48 + 0x6B + ecu.legacyAddress + c.sum()) and 0xFF)) else hex(c)
            }
        }
        val id = ecu.responseId(extended)
        val idText = if (extended && spaces) id.chunked(2).joinToString(" ") else id
        if (payload.size <= 7) {
            return listOf(if (headers) idText + (if (spaces) " " else "") + hex(listOf(payload.size) + payload) else hex(payload))
        }
        val lines = mutableListOf<String>()
        if (!headers) {
            lines += "%03X".format(payload.size)
            lines += "0:" + (if (spaces) " " else "") + hex(payload.take(6))
            payload.drop(6).chunked(7).forEachIndexed { i, c -> lines += "%X:".format((i + 1) % 16) + (if (spaces) " " else "") + hex(c) }
        } else {
            val sep = if (spaces) " " else ""
            lines += idText + sep + hex(listOf(0x10 or (payload.size shr 8), payload.size and 0xFF) + payload.take(6))
            payload.drop(6).chunked(7).forEachIndexed { i, c -> lines += idText + sep + hex(listOf(0x20 or ((i + 1) % 16)) + c) }
        }
        return lines
    }

    /** Legacy multi-message answers (Mode 09): `49 PID seq` + 4 data bytes per line. */
    private fun legacyChunks(payload: List<Int>): List<List<Int>> {
        val sid = payload[0]
        val pid = payload[1]
        val data = payload.drop(3) // drop NODI
        val padded = List((4 - data.size % 4) % 4) { 0 } + data
        return padded.chunked(4).mapIndexed { i, c -> listOf(sid, pid, i + 1) + c }
    }

    /** One simulated ECU. */
    class SimEcu(
        val name: String,
        /** 11-bit request id offset: 0 -> 7E0/7E8, 1 -> 7E1/7E9 ... ; 29-bit address = 0x10 + offset. */
        val index: Int,
        val pids: Map<Int, (Int) -> List<Int>>,
        val stored: MutableList<Int> = mutableListOf(),
        val pending: MutableList<Int> = mutableListOf(),
        val permanent: MutableList<Int> = mutableListOf(),
        /** UDS DTCs: 3-byte code to status. */
        val udsDtcs: MutableMap<Int, Int> = mutableMapOf(),
        val dids: Map<Int, String> = emptyMap(),
        val vin: String? = null,
        val ecuName: String? = null,
        val mode06: Map<Int, List<Int>> = emptyMap(),
        val legacyAddress: Int = 0x10 + index,
    ) {
        var milOn = stored.isNotEmpty()

        fun requestId(extended: Boolean) = if (extended) "18DA%02XF1".format(0x10 + index) else "%03X".format(0x7E0 + index)
        fun responseId(extended: Boolean) = if (extended) "18DAF1%02X".format(0x10 + index) else "%03X".format(0x7E8 + index)

        fun answer(req: ByteArray, sim: ElmSimulator): List<Int>? {
            val sid = req.u(0)
            val t = sim.tick
            return when (sid) {
                0x01 -> {
                    val list = (1 until req.size).map { req.u(it) }
                    if (list.isEmpty() || list.size > 6) return null
                    val out = mutableListOf(0x41)
                    for ((i, pid) in list.withIndex()) {
                        if (i > 0 && (sim.quirks.multiPidBroken || !sim.isCan)) break
                        val data = pidData(pid, t) ?: continue
                        out += pid
                        out += data
                    }
                    if (out.size == 1) null else out
                }
                0x02 -> {
                    if (req.size < 3) return null
                    val pid = req.u(1)
                    val frame = req.u(2)
                    if (frame != 0 || stored.isEmpty()) return null
                    when (pid) {
                        0x00 -> listOf(0x42, 0x00, 0x00) + bitmap(0x00, (pids.keys + 0x02).filter { it in 0x01..0x20 })
                        0x02 -> listOf(0x42, 0x02, 0x00, stored[0] shr 8, stored[0] and 0xFF)
                        else -> pids[pid]?.invoke(7)?.let { listOf(0x42, pid, 0x00) + it }
                    }
                }
                0x03 -> dtcAnswer(0x43, stored, sim.isCan)
                0x07 -> dtcAnswer(0x47, pending, sim.isCan)
                0x0A -> dtcAnswer(0x4A, permanent, sim.isCan)
                0x04 -> {
                    stored.clear(); pending.clear(); milOn = false
                    listOf(0x44)
                }
                0x06 -> {
                    if (req.size < 2 || mode06.isEmpty()) return null
                    val mid = req.u(1)
                    if (mid % 0x20 == 0) {
                        val keys = mode06.keys.filter { it in mid + 1..mid + 0x20 } + listOfNotNull((mid + 0x20).takeIf { n -> mode06.keys.any { it > n } })
                        return if (keys.isEmpty() && mid != 0) null else listOf(0x46, mid) + bitmap(mid, keys)
                    }
                    mode06[mid]?.let { listOf(0x46, mid) + it }
                }
                0x09 -> {
                    if (req.size < 2) return null
                    when (req.u(1)) {
                        0x00 -> listOf(0x49, 0x00) + bitmap(0x00, listOfNotNull(0x02.takeIf { vin != null }, 0x04, 0x06, 0x08, 0x0A.takeIf { ecuName != null }))
                        0x02 -> vin?.let { listOf(0x49, 0x02, 0x01) + it.map { c -> c.code } }
                        0x04 -> listOf(0x49, 0x04, 0x01) + "CAL-$name".padEnd(16, '\u0000').take(16).map { it.code }
                        0x06 -> listOf(0x49, 0x06, 0x01, 0x1A, 0x2B, 0x3C, 0x4D)
                        0x08 -> listOf(0x49, 0x08, 0x14) + List(40) { i -> listOf(0, 120, 0, 140)[i % 4] }
                        0x0A -> ecuName?.let { listOf(0x49, 0x0A, 0x01) + it.padEnd(20, '\u0000').take(20).map { c -> c.code } }
                        else -> null
                    }
                }
                0x22 -> {
                    if (req.size < 3) return null
                    val did = req.u(1) * 256 + req.u(2)
                    dids[did]?.let { listOf(0x62, req.u(1), req.u(2)) + it.map { c -> c.code } } ?: listOf(0x7F, 0x22, 0x31)
                }
                0x19 -> {
                    if (req.size < 3 || req.u(1) != 0x02) return listOf(0x7F, 0x19, 0x12)
                    val mask = req.u(2)
                    val out = mutableListOf(0x59, 0x02, 0xFF)
                    udsDtcs.filter { it.value and mask != 0 }.forEach { (code, status) ->
                        out += listOf(code shr 16, (code shr 8) and 0xFF, code and 0xFF, status)
                    }
                    out
                }
                0x14 -> {
                    udsDtcs.clear(); stored.clear(); pending.clear(); milOn = false
                    listOf(0x54)
                }
                0x3E -> listOf(0x7E, 0x00)
                else -> listOf(0x7F, sid, 0x11)
            }
        }

        private fun dtcAnswer(sid: Int, codes: List<Int>, can: Boolean): List<Int> {
            if (can) return listOf(sid, codes.size) + codes.flatMap { listOf(it shr 8, it and 0xFF) }
            val padded = codes + List((3 - codes.size % 3) % 3) { 0 }
            if (padded.isEmpty()) return listOf(sid, 0, 0, 0, 0, 0, 0)
            return listOf(sid) + padded.take(3).flatMap { listOf(it shr 8, it and 0xFF) }
        }

        private fun pidData(pid: Int, t: Int): List<Int>? {
            if (pid % 0x20 == 0) {
                val supported = (pids.keys + listOf(0x01)).filter { it in pid + 1..pid + 0x20 }.toMutableList()
                if (pids.keys.any { it > pid + 0x20 }) supported += pid + 0x20
                if (pid != 0 && supported.isEmpty()) return null
                return bitmap(pid, supported)
            }
            if (pid == 0x01) {
                val dtcCount = stored.size
                return listOf((if (milOn) 0x80 else 0) or dtcCount, 0x07, 0x65, 0x21)
            }
            if (pid == 0x41) return listOf(0x00, 0x07, 0x65, 0x65)
            return pids[pid]?.invoke(t)
        }

        companion object {
            fun bitmap(base: Int, pids: Collection<Int>): List<Int> {
                val out = IntArray(4)
                pids.filter { it in base + 1..base + 0x20 }.forEach { p ->
                    val i = p - base - 1
                    out[i / 8] = out[i / 8] or (0x80 shr (i % 8))
                }
                return out.toList()
            }

            private fun wave(t: Int, period: Int, lo: Double, hi: Double): Double =
                lo + (hi - lo) * (0.5 + 0.5 * sin(2 * PI * t / period))

            fun engine(): SimEcu = SimEcu(
                name = "ECM",
                index = 0,
                pids = mapOf(
                    0x04 to { t -> listOf((wave(t, 40, 20.0, 80.0) * 2.55).toInt()) },
                    0x05 to { t -> listOf(40 + 30 + minOf(t, 60)) },
                    0x06 to { _ -> listOf(130) },
                    0x07 to { _ -> listOf(126) },
                    0x0B to { t -> listOf(wave(t, 40, 30.0, 95.0).toInt()) },
                    0x0C to { t -> val rpm = wave(t, 40, 800.0, 3600.0); listOf((rpm * 4).toInt() shr 8, (rpm * 4).toInt() and 0xFF) },
                    0x0D to { t -> listOf(max(0.0, wave(t, 80, -10.0, 130.0)).toInt()) },
                    0x0F to { _ -> listOf(40 + 24) },
                    0x10 to { t -> val maf = (wave(t, 40, 3.0, 40.0) * 100).toInt(); listOf(maf shr 8, maf and 0xFF) },
                    0x11 to { t -> listOf((wave(t, 40, 12.0, 70.0) * 2.55).toInt()) },
                    0x1F to { t -> listOf(t shr 8 and 0xFF, t and 0xFF) },
                    0x2F to { _ -> listOf(150) },
                    0x33 to { _ -> listOf(101) },
                    0x42 to { _ -> listOf(14_100 shr 8, 14_100 and 0xFF) },
                    0x46 to { _ -> listOf(40 + 18) },
                    0x5C to { t -> listOf(40 + 60 + minOf(t / 2, 40)) },
                ),
                stored = mutableListOf(0x0420, 0x0171),
                pending = mutableListOf(0x0300),
                permanent = mutableListOf(0x0420),
                udsDtcs = mutableMapOf(0x042000 to 0x2F, 0x017100 to 0x08),
                dids = mapOf(0xF190 to "WDB12345678901234", 0xF187 to "03L906018AB", 0xF18C to "SN0012345", 0xF197 to "ENGINE ECU", 0xF195 to "SW 0123"),
                vin = "WDB12345678901234",
                ecuName = "ECM-EngineControl",
                mode06 = mapOf(0x21 to listOf(0x80, 0x24, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x64)),
            )

            fun transmission(): SimEcu = SimEcu(
                name = "TCM",
                index = 1,
                pids = mapOf(0x0D to { t -> listOf(max(0.0, wave(t, 80, -10.0, 130.0)).toInt()) }),
                udsDtcs = mutableMapOf(0xC10000 to 0x09),
                dids = mapOf(0xF197 to "TRANSMISSION", 0xF187 to "0AM927769D"),
                ecuName = "TCM-TransmissionCtl",
            )
        }
    }
}

/** Transport backed by [ElmSimulator]: answers after a short simulated latency. */
class SimulatedTransport(
    private val simulator: ElmSimulator,
    private val latencyMs: Long = 0,
    override val description: String = "Demo",
) : ObdTransport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private val pending = StringBuilder()
    @Volatile private var closed = false
    /** Every command received, for test assertions. */
    val received = mutableListOf<String>()

    override suspend fun write(data: ByteArray) {
        if (closed) throw IOException("closed")
        pending.append(String(data, Charsets.ISO_8859_1))
        while (true) {
            val cr = pending.indexOf('\r')
            if (cr < 0) break
            val line = pending.substring(0, cr)
            pending.delete(0, cr + 1)
            if (line.isBlank()) {
                incoming.trySend(">".toByteArray())
                continue
            }
            received += line
            if (latencyMs > 0) kotlinx.coroutines.delay(latencyMs)
            incoming.trySend(simulator.respond(line).toByteArray(Charsets.ISO_8859_1))
        }
    }

    override suspend fun read(timeoutMs: Long): ByteArray? {
        if (closed) throw IOException("closed")
        return withTimeoutOrNull(timeoutMs.coerceAtLeast(1)) { incoming.receive() }
    }

    override fun drain() {
        while (incoming.tryReceive().isSuccess) Unit
    }

    override fun close() {
        closed = true
        incoming.close()
    }
}
