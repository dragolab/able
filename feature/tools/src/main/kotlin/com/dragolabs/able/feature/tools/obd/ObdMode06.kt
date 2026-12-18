package com.dragolabs.able.feature.tools.obd

/**
 * Mode 06 (on-board monitoring test results) for CAN vehicles, ISO 15031-5 / SAE J1979 format:
 * `46 OBDMID` followed by 8-byte records `TID UASID value(2) min(2) max(2)`.
 *
 * The scaling table below is written by us from the public J1979 "unit and scaling ID" definitions;
 * unknown UASIDs are shown as raw numbers and labelled as such.
 */
data class Mode06Result(
    val mid: Int,
    val tid: Int,
    val uasid: Int,
    val value: Double,
    val min: Double,
    val max: Double,
    val unit: String,
    /** False when the UASID is not in our table: values are raw counts. */
    val scaled: Boolean,
) {
    val passed: Boolean get() = value in min..max
}

object ObdMode06 {

    private data class Scaling(val factor: Double, val offset: Double, val unit: String, val signed: Boolean)

    private val SCALING: Map<Int, Scaling> = buildMap {
        fun put(id: Int, factor: Double, unit: String, offset: Double = 0.0) {
            this[id] = Scaling(factor, offset, unit, false)
        }
        put(0x01, 1.0, "")
        put(0x02, 0.1, "")
        put(0x03, 0.01, "")
        put(0x04, 0.001, "")
        put(0x05, 0.0000305, "")
        put(0x06, 0.000305, "")
        put(0x07, 0.25, "rpm")
        put(0x08, 0.01, "km/h")
        put(0x09, 1.0, "km/h")
        put(0x0A, 0.122, "mV")
        put(0x0B, 0.001, "V")
        put(0x0C, 0.01, "V")
        put(0x0D, 0.00390625, "mA")
        put(0x0E, 0.001, "A")
        put(0x0F, 0.01, "A")
        put(0x10, 1.0, "ms")
        put(0x11, 100.0, "ms")
        put(0x12, 1.0, "s")
        put(0x13, 1.0, "mΩ")
        put(0x14, 1.0, "Ω")
        put(0x15, 1.0, "kΩ")
        put(0x16, 0.1, "°C", offset = -40.0)
        put(0x17, 0.01, "kPa")
        put(0x18, 0.0117, "kPa")
        put(0x19, 0.079, "kPa")
        put(0x1A, 1.0, "kPa")
        put(0x1B, 10.0, "kPa")
        put(0x1C, 0.01, "°")
        put(0x1D, 0.5, "°")
        put(0x1E, 0.0000305, "λ")
        put(0x1F, 0.05, "A/F")
        put(0x20, 0.0039062, "")
        put(0x21, 1.0, "mHz")
        put(0x22, 1.0, "Hz")
        put(0x23, 1.0, "kHz")
        put(0x24, 1.0, "")
        put(0x25, 1.0, "km")
        put(0x26, 0.1, "mV/ms")
        put(0x27, 0.01, "g/s")
        put(0x28, 1.0, "g/s")
        put(0x29, 0.25, "Pa/s")
        put(0x2A, 0.001, "kg/h")
        put(0x2B, 1.0, "")
        put(0x2C, 0.01, "g/cyl")
        put(0x2D, 0.01, "mg/stroke")
        put(0x2E, 1.0, "")
        put(0x2F, 0.01, "%")
        put(0x30, 0.001526, "%")
        put(0x31, 0.001, "L")
        put(0x34, 1.0, "min")
        put(0x35, 10.0, "ms")
        put(0x36, 0.01, "g")
        put(0x37, 0.1, "g")
        put(0x38, 1.0, "g")
        // Signed variants (0x81..0xFE) used by J1979 for values that can be negative.
        listOf(
            0x81 to (1.0 to ""), 0x82 to (0.1 to ""), 0x83 to (0.01 to ""), 0x84 to (0.001 to ""),
            0x85 to (0.0000305 to ""), 0x86 to (0.000305 to ""), 0x8A to (0.122 to "mV"), 0x8B to (0.001 to "V"),
            0x8C to (0.01 to "V"), 0x8D to (0.00390625 to "mA"), 0x8E to (0.001 to "A"), 0x90 to (1.0 to "ms"),
            0x96 to (0.1 to "°C"), 0x9C to (0.01 to "°"), 0x9D to (0.5 to "°"), 0xA8 to (1.0 to "g/s"),
            0xA9 to (0.25 to "Pa/s"), 0xAD to (0.01 to "mg/stroke"), 0xAE to (0.1 to "mg/stroke"),
            0xAF to (0.01 to "%"), 0xB0 to (0.003052 to "%"), 0xFC to (0.01 to "kPa"), 0xFD to (0.001 to "kPa"),
            0xFE to (0.25 to "Pa"),
        ).forEach { (id, v) -> this[id] = Scaling(v.first, 0.0, v.second, true) }
    }

    /** Names of standard OBD monitor ids (J1979 OBDMID table, our wording). */
    fun midName(mid: Int): Txt {
        val o2 = listOf("B1S1", "B1S2", "B1S3", "B1S4", "B2S1", "B2S2", "B2S3", "B2S4", "B3S1", "B3S2", "B3S3", "B3S4", "B4S1", "B4S2", "B4S3", "B4S4")
        return when (mid) {
            in 0x01..0x10 -> Txt("Oxygen sensor monitor ${o2[mid - 1]}", "Monitor sonda lambda ${o2[mid - 1]}")
            in 0x21..0x24 -> Txt("Catalyst monitor bank ${mid - 0x20}", "Monitor catalizzatore banco ${mid - 0x20}")
            in 0x31..0x34 -> Txt("EGR monitor bank ${mid - 0x30}", "Monitor EGR banco ${mid - 0x30}")
            in 0x35..0x38 -> Txt("VVT monitor bank ${mid - 0x34}", "Monitor VVT banco ${mid - 0x34}")
            0x39 -> Txt("EVAP monitor (cap off / 0.150\")", "Monitor EVAP (tappo aperto / 0,150\")")
            0x3A -> Txt("EVAP monitor (0.090\")", "Monitor EVAP (0,090\")")
            0x3B -> Txt("EVAP monitor (0.040\")", "Monitor EVAP (0,040\")")
            0x3C -> Txt("EVAP monitor (0.020\")", "Monitor EVAP (0,020\")")
            0x3D -> Txt("Purge flow monitor", "Monitor flusso spurgo")
            in 0x41..0x50 -> Txt("Oxygen sensor heater ${o2[mid - 0x41]}", "Riscaldatore sonda lambda ${o2[mid - 0x41]}")
            in 0x61..0x64 -> Txt("Heated catalyst bank ${mid - 0x60}", "Catalizzatore riscaldato banco ${mid - 0x60}")
            in 0x71..0x74 -> Txt("Secondary air monitor ${mid - 0x70}", "Monitor aria secondaria ${mid - 0x70}")
            in 0x81..0x84 -> Txt("Fuel system monitor bank ${mid - 0x80}", "Monitor sistema carburante banco ${mid - 0x80}")
            in 0x85..0x88 -> Txt("Boost pressure control bank ${mid - 0x84}", "Controllo sovralimentazione banco ${mid - 0x84}")
            in 0x90..0x91 -> Txt("NOx adsorber bank ${mid - 0x8F}", "Assorbitore NOx banco ${mid - 0x8F}")
            in 0x98..0x99 -> Txt("NOx/SCR catalyst bank ${mid - 0x97}", "Catalizzatore NOx/SCR banco ${mid - 0x97}")
            0xA1 -> Txt("Misfire monitor (general)", "Monitor mancate accensioni (generale)")
            in 0xA2..0xAD -> Txt("Misfire cylinder ${mid - 0xA1}", "Mancate accensioni cilindro ${mid - 0xA1}")
            in 0xB0..0xB1 -> Txt("PM filter bank ${mid - 0xAF}", "Filtro antiparticolato banco ${mid - 0xAF}")
            else -> Txt("Monitor $%02X".format(mid), "Monitor $%02X".format(mid))
        }
    }

    /** Standard test ids 0x01-0x0A (O2 sensor tests); 0x80+ are manufacturer defined. */
    fun tidName(tid: Int): Txt = when (tid) {
        0x01 -> Txt("Rich-to-lean threshold voltage", "Soglia tensione ricco→magro")
        0x02 -> Txt("Lean-to-rich threshold voltage", "Soglia tensione magro→ricco")
        0x03 -> Txt("Low voltage for switch time", "Tensione bassa per tempo commutazione")
        0x04 -> Txt("High voltage for switch time", "Tensione alta per tempo commutazione")
        0x05 -> Txt("Rich-to-lean switch time", "Tempo commutazione ricco→magro")
        0x06 -> Txt("Lean-to-rich switch time", "Tempo commutazione magro→ricco")
        0x07 -> Txt("Minimum sensor voltage", "Tensione minima sensore")
        0x08 -> Txt("Maximum sensor voltage", "Tensione massima sensore")
        0x09 -> Txt("Time between transitions", "Tempo tra le transizioni")
        0x0A -> Txt("Sensor period", "Periodo sensore")
        else -> if (tid >= 0x80) Txt("Manufacturer test $%02X".format(tid), "Test del costruttore $%02X".format(tid))
        else Txt("Test $%02X".format(tid), "Test $%02X".format(tid))
    }

    fun parse(message: ByteArray): List<Mode06Result> {
        if (message.size < 2 || message.u(0) != 0x46) return emptyList()
        val mid = message.u(1)
        val out = mutableListOf<Mode06Result>()
        var i = 2
        while (i + 8 <= message.size) {
            val tid = message.u(i)
            val uasid = message.u(i + 1)
            val rawValue = message.u(i + 2) * 256 + message.u(i + 3)
            val rawMin = message.u(i + 4) * 256 + message.u(i + 5)
            val rawMax = message.u(i + 6) * 256 + message.u(i + 7)
            val s = SCALING[uasid]
            fun scale(raw: Int): Double {
                if (s == null) return raw.toDouble()
                val v = if (s.signed && raw >= 0x8000) raw - 0x10000 else raw
                return v * s.factor + s.offset
            }
            out += Mode06Result(mid, tid, uasid, scale(rawValue), scale(rawMin), scale(rawMax), s?.unit.orEmpty(), s != null)
            i += 8
        }
        return out
    }
}
