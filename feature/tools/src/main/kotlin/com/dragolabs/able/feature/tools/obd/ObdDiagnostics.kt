package com.dragolabs.able.feature.tools.obd

/** An ECU found by the multi-ECU scan. */
data class EcuInfo(
    /** Response CAN id, e.g. "7E8" or "18DAF110". */
    val responseId: String,
    /** Request CAN id used with ATSH, e.g. "7E0" or "DA10F1". */
    val requestHeader: String,
    val answersObd: Boolean,
    val systemName: String? = null,
    val obdName: String? = null,
    val vin: String? = null,
    val partNumber: String? = null,
    val serial: String? = null,
    val hardwareVersion: String? = null,
    val softwareVersion: String? = null,
) {
    val displayName: String get() = systemName ?: obdName ?: conventionalName ?: "ECU $responseId"

    /** ISO 15765-4 conventional assignment for the first two physical addresses. */
    private val conventionalName: String?
        get() = when (responseId) {
            "7E8", "18DAF110" -> "Engine (ECM)"
            "7E9", "18DAF118" -> "Transmission (TCM)"
            else -> null
        }
}

data class VehicleInfo(
    val vin: String?,
    val calibrationIds: List<String>,
    val cvns: List<String>,
    val ecuNames: List<String>,
    val inUse: InUsePerformance?,
)

data class FreezeFrame(val dtc: String?, val values: List<Pair<ObdChannel, Double>>)

data class DtcReport(val stored: List<Dtc>, val pending: List<Dtc>, val permanent: List<Dtc>, val errors: List<ElmError>) {
    val all: List<Dtc> get() = stored + pending + permanent
}

/**
 * Diagnostic operations over an initialized [Elm327Session], all built from SAE J1979 (OBD modes)
 * and ISO 14229 (UDS 0x22 / 0x19 / 0x14 / 0x3E) public message formats.
 */
class ObdDiagnostics(
    private val session: Elm327Session,
    val protocol: ElmProtocol?,
    /** Profile timeout restored after fast ECU probing (null = adapter default 0x32). */
    private val timeoutHex: Int? = null,
) {
    val isCan: Boolean get() = protocol?.isCan == true
    val extended: Boolean get() = protocol == ElmProtocol.CAN_29_500 || protocol == ElmProtocol.CAN_29_250

    /** Supported Mode 01 PIDs, following the 0x20 / 0x40 ... chain. */
    suspend fun supportedPids(first: ByteArray? = null): Set<Int> = supportedChain(0x01, first)

    private suspend fun supportedChain(mode: Int, first: ByteArray?, extra: String = ""): Set<Int> {
        val out = mutableSetOf<Int>()
        var base = 0x00
        var bitmap = first
        while (base <= 0xE0) {
            if (bitmap == null) {
                val r = session.request(mode, base, extra)
                bitmap = (r as? ObdOutcome.Ok)?.value?.let { msgs ->
                    Elm327Session.mergeBitmaps(msgs, headerBytes = 2 + extra.length / 2)
                } ?: break
            }
            val set = ObdPids.supportedFromBitmap(base, bitmap)
            out += set
            if ((base + 0x20) !in set) break
            base += 0x20
            bitmap = null
        }
        return out.filterNot { it % 0x20 == 0 }.toSet()
    }

    /**
     * Reads Mode 01 PIDs. On CAN, up to 6 PIDs are combined in one request when [multi] is true;
     * returns data bytes per PID and the PIDs whose multi-PID answer was unusable (re-read singly).
     */
    suspend fun readPids(pids: List<Int>, multi: Boolean): Pair<Map<Int, IntArray>, Boolean> {
        val out = mutableMapOf<Int, IntArray>()
        var multiOk = multi
        val batchable = if (multi && isCan) pids.filter { ObdPids.def(it)?.bytes != null } else emptyList()
        for (chunk in batchable.chunked(6)) {
            if (chunk.size == 1) continue
            val extra = chunk.drop(1).joinToString("") { "%02X".format(it) }
            val msgs = session.request(0x01, chunk.first(), extra).valueOrNull().orEmpty()
            // Several ECUs may each answer part of the list: merge every usable message.
            val parsed = msgs.mapNotNull { ObdPids.splitMulti(it, chunk) }.fold(mutableMapOf<Int, IntArray>()) { acc, m -> acc.apply { putAll(m) } }
            out += parsed
            if (parsed.size < chunk.size) {
                // A clone that answers only the first PID: fall back to one PID per request.
                multiOk = false
                break
            }
        }
        for (pid in pids) {
            if (pid in out) continue
            val r = session.request(0x01, pid, singleResponse = true)
            val msg = (r as? ObdOutcome.Ok)?.value?.firstOrNull() ?: continue
            out[pid] = IntArray(msg.size - 2) { msg.u(2 + it) }
        }
        return out to multiOk
    }

    suspend fun readiness(thisCycle: Boolean = false): Readiness? {
        val pid = if (thisCycle) 0x41 else 0x01
        val msgs = session.request(0x01, pid).valueOrNull() ?: return null
        // With several ECUs answering, the engine ECU (largest DTC count / MIL) is the reference; merge MIL.
        val parsed = msgs.mapNotNull { m -> ObdDecoders.readiness(IntArray(m.size - 2) { m.u(2 + it) }, thisCycle) }
        if (parsed.isEmpty()) return null
        val main = parsed.maxBy { it.supported.size }
        return main.copy(
            milOn = parsed.any { it.milOn },
            dtcCount = if (thisCycle) null else parsed.sumOf { it.dtcCount ?: 0 },
        )
    }

    suspend fun dtcs(): DtcReport {
        val errors = mutableListOf<ElmError>()
        suspend fun read(mode: Int, kind: DtcKind): List<Dtc> = when (val r = session.request(mode, timeoutMs = 5_000)) {
            is ObdOutcome.Ok -> ObdDecoders.dtcs(r.value, isCan, kind)
            is ObdOutcome.Fail -> {
                // NO DATA to mode 03/07/0A means "no codes" on many ECUs; anything else is reported.
                if (r.error != ElmError.NO_DATA && r.error != ElmError.NEGATIVE_RESPONSE) errors += r.error
                emptyList()
            }
        }
        return DtcReport(read(0x03, DtcKind.STORED), read(0x07, DtcKind.PENDING), read(0x0A, DtcKind.PERMANENT), errors)
    }

    suspend fun freezeFrame(): FreezeFrame? {
        val dtcMsg = session.request(0x02, 0x02, "00").valueOrNull()?.firstOrNull()
        val dtc = dtcMsg?.takeIf { it.size >= 5 }?.let { if (it.u(3) == 0 && it.u(4) == 0) null else ObdDecoders.dtcCode(it.u(3), it.u(4)) }
        val supported = supportedChain(0x02, null, "00")
        if (supported.isEmpty() && dtc == null) return null
        val values = mutableListOf<Pair<ObdChannel, Double>>()
        for (pid in supported.sorted()) {
            if (pid == 0x01 || pid == 0x02 || ObdPids.def(pid) == null) continue
            val msg = session.request(0x02, pid, "00").valueOrNull()?.firstOrNull() ?: continue
            values += ObdDecoders.freezeFrameValues(msg)
        }
        return FreezeFrame(dtc, values)
    }

    suspend fun vehicleInfo(): VehicleInfo {
        val supported = supportedChain(0x09, null)
        suspend fun get(pid: Int) = if (supported.isEmpty() || pid in supported) session.request(0x09, pid, timeoutMs = 5_000).valueOrNull() else null
        val vin = get(0x02)?.let { ObdDecoders.vin(it, isCan) }
        val cal = get(0x04)?.let { ObdDecoders.calibrationIds(it, isCan) }.orEmpty()
        val cvn = get(0x06)?.let { ObdDecoders.cvns(it, isCan) }.orEmpty()
        val names = get(0x0A)?.let { ObdDecoders.ecuNames(it, isCan) }.orEmpty()
        val iptr = (get(0x08)?.let { ObdDecoders.inUsePerformance(it, isCan, diesel = false) })
            ?: get(0x0B)?.let { ObdDecoders.inUsePerformance(it, isCan, diesel = true) }
        return VehicleInfo(vin, cal, cvn, names, iptr)
    }

    /** Mode 06 results (CAN format only). */
    suspend fun mode06(): List<Mode06Result> {
        if (!isCan) return emptyList()
        val mids = supportedChain(0x06, null)
        val out = mutableListOf<Mode06Result>()
        for (mid in mids.sorted()) {
            val msgs = session.request(0x06, mid).valueOrNull() ?: continue
            msgs.forEach { out += ObdMode06.parse(it) }
        }
        return out
    }

    private fun functionalHeaderCommands(): List<String> =
        if (extended) listOf("ATCP18", "ATSHDB33F1", "ATAR", "ATH0") else listOf("ATSH7DF", "ATAR", "ATH0")

    private fun restoreTimeout() = "ATST%02X".format(timeoutHex ?: 0x32)

    /**
     * Multi-ECU scan (CAN only): finds responders to a functional `0100` (headers on), then probes
     * the physical addresses 7E0-7E7 (11 bit) or DA10F1-DA17F1 (29 bit) with Tester Present, then
     * reads ISO 14229 identification DIDs from each ECU. Header settings are restored afterwards.
     */
    suspend fun scanEcus(onProgress: (Int, Int) -> Unit = { _, _ -> }): List<EcuInfo> {
        if (!isCan) return emptyList()
        val found = linkedMapOf<String, Boolean>()
        session.transaction {
            exchange("ATH1")
            (exchange("0100", 3_000) as? ObdOutcome.Ok)?.value?.let { reply ->
                ElmParser.headerFrames(reply.lines, extended).forEach { (id, data) ->
                    if (data.isNotEmpty() && data.u(0) == 0x41) found[id] = true
                }
            }
            exchange("ATH0")
            exchange("ATST19")
            for (i in 0 until 8) {
                onProgress(i, 8)
                val (req, resp) = ids(i)
                if (resp in found) continue
                if (extended) exchange("ATCP18")
                exchange("ATSH$req")
                exchange("ATCRA$resp")
                val r = exchange("3E00", 1_000)
                if (r is ObdOutcome.Ok && ElmParser.messages(r.value.lines).any { it.isNotEmpty() && (it.u(0) == 0x7E || it.u(0) == 0x7F) }) {
                    found[resp] = false
                }
            }
            exchange(restoreTimeout())
            functionalHeaderCommands().forEach { exchange(it) }
        }
        val result = mutableListOf<EcuInfo>()
        found.entries.sortedBy { it.key }.forEachIndexed { idx, (resp, obd) ->
            onProgress(idx, found.size)
            result += identify(resp, obd)
        }
        return result
    }

    /** Restores the session settings Able relies on (after raw terminal use). */
    suspend fun restoreDefaults() = session.transaction {
        (listOf("ATE0", "ATL0", "ATS0") + functionalHeaderCommands()).forEach { exchange(it) }
    }

    private fun ids(i: Int): Pair<String, String> =
        if (extended) "DA%02XF1".format(0x10 + i) to "18DAF1%02X".format(0x10 + i)
        else "%03X".format(0x7E0 + i) to "%03X".format(0x7E8 + i)

    /** Request header for a response id: 7E8 -> 7E0, 18DAF110 -> DA10F1. */
    fun requestHeaderFor(responseId: String): String =
        if (responseId.length == 8) "DA%sF1".format(responseId.substring(6, 8)) else "%03X".format(responseId.toInt(16) - 8)

    private suspend fun <T> withEcu(responseId: String, block: suspend Elm327Session.Tx.() -> T): T = session.transaction {
        if (extended) exchange("ATCP18")
        exchange("ATSH" + requestHeaderFor(responseId))
        exchange("ATCRA$responseId")
        try {
            block()
        } finally {
            functionalHeaderCommands().forEach { exchange(it) }
        }
    }

    private suspend fun identify(responseId: String, answersObd: Boolean): EcuInfo = withEcu(responseId) {
        suspend fun did(id: Int): String? {
            val msg = (request("22%04X".format(id), 2_000) as? ObdOutcome.Ok)?.value?.firstOrNull() ?: return null
            if (msg.size <= 3) return null
            return String(CharArray(msg.size - 3) { i -> msg.u(3 + i).let { c -> if (c in 0x20..0x7E) c.toChar() else ' ' } }).trim().ifEmpty { null }
        }
        val obdName = if (answersObd) {
            (request("090A", 2_000) as? ObdOutcome.Ok)?.value?.let { ObdDecoders.ecuNames(it, true).firstOrNull() }
        } else null
        EcuInfo(
            responseId = responseId,
            requestHeader = requestHeaderFor(responseId),
            answersObd = answersObd,
            systemName = did(0xF197),
            obdName = obdName,
            vin = did(0xF190),
            partNumber = did(0xF187),
            serial = did(0xF18C),
            hardwareVersion = did(0xF191) ?: did(0xF193),
            softwareVersion = did(0xF195),
        )
    }

    /** UDS ReadDTCInformation 0x19 0x02 with status mask 0xFF. */
    suspend fun udsDtcs(responseId: String): ObdOutcome<List<Dtc>> = withEcu(responseId) {
        when (val r = request("1902FF", 5_000)) {
            is ObdOutcome.Ok -> ObdOutcome.Ok(r.value.flatMap { ObdDecoders.udsDtcs(it, responseId) })
            is ObdOutcome.Fail -> r
        }
    }

    /** UDS 0x19 0x04 snapshot record (DTC snapshot): format is manufacturer-specific, returned raw. */
    suspend fun udsSnapshot(responseId: String, dtc: Dtc): String? {
        val code = dtc.code
        val hi = codeBytes(code.substringBefore('-')) ?: return null
        val ftb = code.substringAfter('-', "00").toIntOrNull(16) ?: 0
        return withEcu(responseId) {
            (request("1904%02X%02X%02XFF".format(hi.first, hi.second, ftb), 5_000) as? ObdOutcome.Ok)?.value?.firstOrNull()?.toHex()
        }
    }

    /** Clears emission-related DTCs with Mode 04 and re-reads Mode 03 to verify. Returns codes still present. */
    suspend fun clearObd(): ObdOutcome<List<Dtc>> {
        return when (val r = session.request(0x04, timeoutMs = 5_000)) {
            is ObdOutcome.Fail -> r
            is ObdOutcome.Ok -> ObdOutcome.Ok(dtcs().stored)
        }
    }

    /** UDS ClearDiagnosticInformation 0x14 FFFFFF on one ECU, then re-reads with 0x19. */
    suspend fun clearUds(responseId: String): ObdOutcome<List<Dtc>> {
        val r = withEcu(responseId) { request("14FFFFFF", 5_000) }
        if (r is ObdOutcome.Fail) return r
        return udsDtcs(responseId)
    }

    /** Reads one custom PID (switching header when it has one). */
    suspend fun readCustom(pid: CustomPid): ObdOutcome<Double> {
        val expr = try {
            ObdExpression.compile(pid.formula)
        } catch (e: ExprException) {
            return ObdOutcome.Fail(ElmError.MALFORMED, e.message.orEmpty())
        }
        val request = pid.request.uppercase()
        val result = if (pid.header.isNotEmpty() && isCan) {
            session.transaction {
                val h = pid.header.uppercase()
                if (h.length == 8) {
                    exchange("ATCP" + h.substring(0, 2)); exchange("ATSH" + h.substring(2))
                } else {
                    exchange("ATSH$h")
                }
                try {
                    request(request)
                } finally {
                    functionalHeaderCommands().forEach { exchange(it) }
                }
            }
        } else {
            session.requestHex(request)
        }
        return when (result) {
            is ObdOutcome.Fail -> result
            is ObdOutcome.Ok -> {
                val msg = result.value.first()
                val offset = 1 + pid.echoLength
                val data = IntArray((msg.size - offset).coerceAtLeast(0)) { msg.u(offset + it) }
                try {
                    val v = expr.evaluate(data)
                    if (v.isNaN() || v.isInfinite()) ObdOutcome.Fail(ElmError.MALFORMED) else ObdOutcome.Ok(v)
                } catch (e: ExprException) {
                    ObdOutcome.Fail(ElmError.MALFORMED, e.message.orEmpty())
                }
            }
        }
    }

    companion object {
        /** "P0420" -> (0x04, 0x20). */
        fun codeBytes(code: String): Pair<Int, Int>? {
            if (!DtcDescriptions.isValid(code)) return null
            val letter = "PCBU".indexOf(code[0])
            val hi = (letter shl 6) or (code[1].digitToInt() shl 4) or code[2].digitToInt(16)
            val lo = code.substring(3, 5).toInt(16)
            return hi to lo
        }
    }
}
