package com.dragolabs.able.feature.tools.obd

/** Readiness monitor ids (SAE J1979 PID 01/41 bytes B-D). */
enum class Monitor(val label: Txt) {
    MISFIRE(Txt("Misfire", "Mancate accensioni")),
    FUEL_SYSTEM(Txt("Fuel system", "Sistema carburante")),
    COMPONENTS(Txt("Comprehensive components", "Componenti generali")),
    CATALYST(Txt("Catalyst", "Catalizzatore")),
    HEATED_CATALYST(Txt("Heated catalyst", "Catalizzatore riscaldato")),
    EVAP(Txt("Evaporative system", "Sistema evaporativo (EVAP)")),
    SECONDARY_AIR(Txt("Secondary air system", "Aria secondaria")),
    AC_REFRIGERANT(Txt("A/C refrigerant", "Refrigerante A/C")),
    O2_SENSOR(Txt("Oxygen sensor", "Sonda lambda")),
    O2_HEATER(Txt("Oxygen sensor heater", "Riscaldatore sonda lambda")),
    EGR_VVT(Txt("EGR and/or VVT system", "Sistema EGR e/o VVT")),
    NMHC_CATALYST(Txt("NMHC catalyst", "Catalizzatore NMHC")),
    NOX_SCR(Txt("NOx/SCR aftertreatment", "Post-trattamento NOx/SCR")),
    BOOST_PRESSURE(Txt("Boost pressure", "Pressione di sovralimentazione")),
    EXHAUST_SENSOR(Txt("Exhaust gas sensor", "Sensore gas di scarico")),
    PM_FILTER(Txt("PM filter (DPF)", "Filtro antiparticolato (FAP/DPF)")),
}

data class MonitorState(val monitor: Monitor, val supported: Boolean, val complete: Boolean)

data class Readiness(
    val milOn: Boolean,
    /** Number of confirmed emission-related DTCs (only for PID 01; null for PID 41). */
    val dtcCount: Int?,
    val compressionIgnition: Boolean,
    val monitors: List<MonitorState>,
) {
    val supported: List<MonitorState> get() = monitors.filter { it.supported }
    val incomplete: List<MonitorState> get() = supported.filter { !it.complete }
}

data class Dtc(
    /** "P0420" for OBD codes; UDS codes carry the failure type byte as "P0420-1C". */
    val code: String,
    val kind: DtcKind,
    /** UDS status byte (ISO 14229 DTCStatusMask) when read with service 0x19. */
    val status: Int? = null,
    /** ECU that reported it (e.g. "7E8"), when known. */
    val ecu: String? = null,
) {
    val baseCode: String get() = code.substringBefore('-')
}

enum class DtcKind { STORED, PENDING, PERMANENT, UDS }

/** ISO 14229-1 DTC status bits. */
enum class DtcStatusBit(val mask: Int, val label: Txt) {
    TEST_FAILED(0x01, Txt("Failing now", "Guasto attuale")),
    FAILED_THIS_CYCLE(0x02, Txt("Failed this cycle", "Guasto in questo ciclo")),
    PENDING(0x04, Txt("Pending", "In attesa (pending)")),
    CONFIRMED(0x08, Txt("Confirmed", "Confermato")),
    NOT_COMPLETED_SINCE_CLEAR(0x10, Txt("Test not completed since clear", "Test non completato dalla cancellazione")),
    FAILED_SINCE_CLEAR(0x20, Txt("Failed since clear", "Guasto dalla cancellazione")),
    NOT_COMPLETED_THIS_CYCLE(0x40, Txt("Test not completed this cycle", "Test non completato in questo ciclo")),
    WARNING_INDICATOR(0x80, Txt("Warning light requested", "Spia richiesta")),
    ;

    companion object {
        fun of(status: Int): List<DtcStatusBit> = entries.filter { status and it.mask != 0 }
    }
}

/** In-use performance tracking counters (Mode 09 PID 08 spark / 0B compression ignition). */
data class IptrCounter(val name: Txt, val completions: Int, val conditions: Int) {
    val ratio: Double? get() = if (conditions > 0) completions.toDouble() / conditions else null
}

data class InUsePerformance(val obdConditions: Int, val ignitionCycles: Int, val counters: List<IptrCounter>)

object ObdDecoders {

    /** Decodes PID 01 (since codes cleared) or PID 41 (this drive cycle). [data] starts after `41 01`. */
    fun readiness(data: IntArray, thisCycle: Boolean = false): Readiness? {
        if (data.size < 4) return null
        val a = data[0]
        val b = data[1]
        val c = data[2]
        val d = data[3]
        val diesel = b and 0x08 != 0
        val monitors = mutableListOf(
            MonitorState(Monitor.MISFIRE, b and 0x01 != 0, b and 0x10 == 0),
            MonitorState(Monitor.FUEL_SYSTEM, b and 0x02 != 0, b and 0x20 == 0),
            MonitorState(Monitor.COMPONENTS, b and 0x04 != 0, b and 0x40 == 0),
        )
        val bits = if (diesel) {
            listOf(0 to Monitor.NMHC_CATALYST, 1 to Monitor.NOX_SCR, 3 to Monitor.BOOST_PRESSURE, 5 to Monitor.EXHAUST_SENSOR, 6 to Monitor.PM_FILTER, 7 to Monitor.EGR_VVT)
        } else {
            listOf(
                0 to Monitor.CATALYST, 1 to Monitor.HEATED_CATALYST, 2 to Monitor.EVAP, 3 to Monitor.SECONDARY_AIR,
                4 to Monitor.AC_REFRIGERANT, 5 to Monitor.O2_SENSOR, 6 to Monitor.O2_HEATER, 7 to Monitor.EGR_VVT,
            )
        }
        bits.forEach { (bit, monitor) ->
            monitors += MonitorState(monitor, c and (1 shl bit) != 0, d and (1 shl bit) == 0)
        }
        return Readiness(
            milOn = !thisCycle && a and 0x80 != 0,
            dtcCount = if (thisCycle) null else a and 0x7F,
            compressionIgnition = diesel,
            monitors = monitors,
        )
    }

    /** Two DTC bytes -> "P0420" (SAE J2012 / ISO 15031-6 encoding). */
    fun dtcCode(hi: Int, lo: Int): String {
        val letter = "PCBU"[(hi shr 6) and 0x03]
        val digit = (hi shr 4) and 0x03
        return "%c%d%X%02X".format(letter, digit, hi and 0x0F, lo)
    }

    /**
     * Decodes answers to modes 03 / 07 / 0A. On CAN each message is `43 NN` followed by NN codes;
     * on older protocols each message is `43` followed by three code slots padded with 0000.
     */
    fun dtcs(messages: List<ByteArray>, isCan: Boolean, kind: DtcKind): List<Dtc> {
        val out = LinkedHashSet<String>()
        for (m in messages) {
            if (m.isEmpty()) continue
            val start: Int
            val count: Int
            if (isCan && m.size >= 2 && (m.size - 2) % 2 == 0 && m.u(1) * 2 <= m.size - 2) {
                start = 2
                count = m.u(1)
            } else {
                start = 1
                count = (m.size - 1) / 2
            }
            for (i in 0 until count) {
                val idx = start + i * 2
                if (idx + 1 >= m.size) break
                val hi = m.u(idx)
                val lo = m.u(idx + 1)
                if (hi == 0 && lo == 0) continue
                out += dtcCode(hi, lo)
            }
        }
        return out.map { Dtc(it, kind) }
    }

    /** UDS 0x19 0x02 answer: `59 02 availMask` then 4-byte records (3 DTC bytes + status). */
    fun udsDtcs(message: ByteArray, ecu: String?): List<Dtc> {
        if (message.size < 3 || message.u(0) != 0x59) return emptyList()
        val out = mutableListOf<Dtc>()
        var i = 3
        while (i + 3 < message.size) {
            val hi = message.u(i)
            val mid = message.u(i + 1)
            val ftb = message.u(i + 2)
            val status = message.u(i + 3)
            if (hi != 0 || mid != 0 || ftb != 0) {
                out += Dtc("%s-%02X".format(dtcCode(hi, mid), ftb), DtcKind.UDS, status, ecu)
            }
            i += 4
        }
        return out
    }

    /**
     * Joins Mode 09 answers into one payload per ECU. On CAN each message is already one ISO-TP
     * message `49 PID NODI data...`; on older protocols the answer comes as several messages
     * `49 PID seq data(4)` that are joined in sequence order.
     */
    fun mode09Payloads(messages: List<ByteArray>, isCan: Boolean): List<ByteArray> {
        if (messages.isEmpty()) return emptyList()
        if (isCan || messages.size == 1) return messages.filter { it.size > 3 }.map { it.copyOfRange(3, it.size) }
        val joined = messages.filter { it.size > 3 }.sortedBy { it.u(2) }.flatMap { it.copyOfRange(3, it.size).toList() }
        return listOf(joined.toByteArray())
    }

    /** VIN from Mode 09 PID 02 (17 characters). */
    fun vin(messages: List<ByteArray>, isCan: Boolean): String? = mode09Payloads(messages, isCan)
        .map { p -> ascii(p).filter { it.isLetterOrDigit() } }
        .firstOrNull { it.length >= 17 }
        ?.takeLast(17)

    /** Calibration IDs (Mode 09 PID 04): 16 ASCII characters each. */
    fun calibrationIds(messages: List<ByteArray>, isCan: Boolean): List<String> =
        mode09Payloads(messages, isCan).flatMap { p -> p.toList().chunked(16).map { ascii(it.toByteArray()).trim() } }.filter { it.isNotEmpty() }

    /** Calibration verification numbers (Mode 09 PID 06): 4 bytes each, shown as hex. */
    fun cvns(messages: List<ByteArray>, isCan: Boolean): List<String> =
        mode09Payloads(messages, isCan).flatMap { p -> p.toList().chunked(4).filter { it.size == 4 }.map { it.toByteArray().toHex("") } }

    /** ECU names (Mode 09 PID 0A): 20 ASCII characters, often "ECM-EngineControl". */
    fun ecuNames(messages: List<ByteArray>, isCan: Boolean): List<String> =
        mode09Payloads(messages, isCan).map { ascii(it).trim().replace('\u0000', ' ').trim() }.filter { it.isNotEmpty() }

    private val SPARK_COUNTERS = listOf(
        Txt("Catalyst bank 1", "Catalizzatore banco 1"),
        Txt("Catalyst bank 2", "Catalizzatore banco 2"),
        Txt("O2 sensor bank 1", "Sonda lambda banco 1"),
        Txt("O2 sensor bank 2", "Sonda lambda banco 2"),
        Txt("EGR/VVT", "EGR/VVT"),
        Txt("Secondary air", "Aria secondaria"),
        Txt("EVAP", "EVAP"),
        Txt("Secondary O2 sensor bank 1", "Sonda lambda secondaria banco 1"),
        Txt("Secondary O2 sensor bank 2", "Sonda lambda secondaria banco 2"),
    )
    private val DIESEL_COUNTERS = listOf(
        Txt("NMHC catalyst", "Catalizzatore NMHC"),
        Txt("NOx catalyst", "Catalizzatore NOx"),
        Txt("NOx adsorber", "Assorbitore NOx"),
        Txt("PM filter", "Filtro antiparticolato"),
        Txt("Exhaust gas sensor", "Sensore gas di scarico"),
        Txt("EGR/VVT", "EGR/VVT"),
        Txt("Boost pressure", "Pressione di sovralimentazione"),
        Txt("Fuel monitor", "Monitor carburante"),
    )

    /** In-use performance tracking: 2-byte counters, OBDCOND and IGNCNTR then completion/condition pairs. */
    fun inUsePerformance(messages: List<ByteArray>, isCan: Boolean, diesel: Boolean): InUsePerformance? {
        val payload = mode09Payloads(messages, isCan).firstOrNull() ?: return null
        val values = payload.toList().chunked(2).filter { it.size == 2 }.map { (it[0].toInt() and 0xFF) * 256 + (it[1].toInt() and 0xFF) }
        if (values.size < 2) return null
        val names = if (diesel) DIESEL_COUNTERS else SPARK_COUNTERS
        val pairs = values.drop(2).chunked(2).filter { it.size == 2 }
        val counters = pairs.mapIndexedNotNull { i, (comp, cond) -> names.getOrNull(i)?.let { IptrCounter(it, comp, cond) } }
        return InUsePerformance(values[0], values[1], counters)
    }

    private fun ascii(bytes: ByteArray): String = String(CharArray(bytes.size) { i ->
        val c = bytes.u(i)
        if (c in 0x20..0x7E) c.toChar() else ' '
    })

    /** Decodes a freeze-frame answer `42 PID frame data...` with the Mode 01 definition of the PID. */
    fun freezeFrameValues(message: ByteArray): List<Pair<ObdChannel, Double>> {
        if (message.size < 4 || message.u(0) != 0x42) return emptyList()
        val def = ObdPids.def(message.u(1)) ?: return emptyList()
        val data = IntArray(message.size - 3) { message.u(3 + it) }
        return def.channels.mapNotNull { ch -> ch.decode(data)?.let { ch to it } }
    }
}
