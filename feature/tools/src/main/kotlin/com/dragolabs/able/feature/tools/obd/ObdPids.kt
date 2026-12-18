package com.dragolabs.able.feature.tools.obd

/** A text in both product languages. UI picks one with [ObdLang] (resource `obd_lang`). */
data class Txt(val en: String, val it: String) {
    fun get(italian: Boolean): String = if (italian) it else en
}

/**
 * One value shown to the user. Standard Mode 01 PIDs have one or more channels (multi-value PIDs
 * such as 0x14 = O2 voltage + trim). Custom PIDs get ids from [CustomPid.channelId].
 */
data class ObdChannel(
    val id: String,
    val name: Txt,
    val unit: String,
    val min: Double,
    val max: Double,
    val decimals: Int,
    /** Decodes from the data bytes after `41 PID`. Returns null when the value is flagged as not available. */
    val decode: (IntArray) -> Double?,
)

/**
 * A standard SAE J1979 / ISO 15031-5 Mode 01 PID. Formulas are from the public J1979 definitions.
 * [bytes] is the data length used to split multi-PID answers; null means the length is variable
 * or not certain, so the PID is always requested alone.
 */
data class PidDef(
    val pid: Int,
    val bytes: Int?,
    val channels: List<ObdChannel>,
    /** Changes slowly (temperatures, levels): adaptive polling reads it less often. */
    val slow: Boolean = false,
)

object ObdPids {

    private fun u16(d: IntArray, i: Int) = d[i] * 256 + d[i + 1]
    private fun s16(d: IntArray, i: Int): Int = u16(d, i).let { if (it >= 0x8000) it - 0x10000 else it }
    private fun has(d: IntArray, n: Int) = d.size >= n

    private fun ch(pid: Int, sub: Int, en: String, it: String, unit: String, min: Double, max: Double, dec: Int, f: (IntArray) -> Double?) =
        ObdChannel(channelId(pid, sub), Txt(en, it), unit, min, max, dec, f)

    fun channelId(pid: Int, sub: Int = 0): String = if (sub == 0) "01%02X".format(pid) else "01%02X.%d".format(pid, sub)

    private fun single(
        pid: Int,
        bytes: Int?,
        en: String,
        it: String,
        unit: String,
        min: Double,
        max: Double,
        dec: Int,
        slow: Boolean = false,
        f: (IntArray) -> Double?,
    ) = PidDef(pid, bytes, listOf(ch(pid, 0, en, it, unit, min, max, dec, f)), slow)

    private val percentA: (IntArray) -> Double? = { d -> if (has(d, 1)) d[0] * 100.0 / 255 else null }
    private val tempA: (IntArray) -> Double? = { d -> if (has(d, 1)) d[0] - 40.0 else null }
    private val trimA: (IntArray) -> Double? = { d -> if (has(d, 1)) (d[0] - 128) * 100.0 / 128 else null }

    private val SENSOR_NAMES = listOf("B1S1", "B1S2", "B1S3", "B1S4", "B2S1", "B2S2", "B2S3", "B2S4")

    val all: List<PidDef> = buildList {
        add(single(0x04, 1, "Calculated engine load", "Carico motore calcolato", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x05, 1, "Coolant temperature", "Temperatura liquido refrigerante", "°C", -40.0, 215.0, 0, slow = true, f = tempA))
        add(single(0x06, 1, "Short-term fuel trim bank 1", "Correzione carburante breve banco 1", "%", -100.0, 99.2, 1, f = trimA))
        add(single(0x07, 1, "Long-term fuel trim bank 1", "Correzione carburante lunga banco 1", "%", -100.0, 99.2, 1, slow = true, f = trimA))
        add(single(0x08, 1, "Short-term fuel trim bank 2", "Correzione carburante breve banco 2", "%", -100.0, 99.2, 1, f = trimA))
        add(single(0x09, 1, "Long-term fuel trim bank 2", "Correzione carburante lunga banco 2", "%", -100.0, 99.2, 1, slow = true, f = trimA))
        add(single(0x0A, 1, "Fuel pressure (gauge)", "Pressione carburante (relativa)", "kPa", 0.0, 765.0, 0) { d -> if (has(d, 1)) d[0] * 3.0 else null })
        add(single(0x0B, 1, "Intake manifold pressure", "Pressione collettore aspirazione", "kPa", 0.0, 255.0, 0) { d -> if (has(d, 1)) d[0].toDouble() else null })
        add(single(0x0C, 2, "Engine speed", "Regime motore", "rpm", 0.0, 8000.0, 0) { d -> if (has(d, 2)) u16(d, 0) / 4.0 else null })
        add(single(0x0D, 1, "Vehicle speed", "Velocità veicolo", "km/h", 0.0, 255.0, 0) { d -> if (has(d, 1)) d[0].toDouble() else null })
        add(single(0x0E, 1, "Timing advance", "Anticipo accensione", "°", -64.0, 63.5, 1) { d -> if (has(d, 1)) d[0] / 2.0 - 64 else null })
        add(single(0x0F, 1, "Intake air temperature", "Temperatura aria aspirata", "°C", -40.0, 215.0, 0, slow = true, f = tempA))
        add(single(0x10, 2, "Mass air flow (MAF)", "Flusso massa aria (MAF)", "g/s", 0.0, 655.35, 2) { d -> if (has(d, 2)) u16(d, 0) / 100.0 else null })
        add(single(0x11, 1, "Throttle position", "Posizione farfalla", "%", 0.0, 100.0, 1, f = percentA))
        for (i in 0 until 8) {
            val pid = 0x14 + i
            val s = SENSOR_NAMES[i]
            add(
                PidDef(
                    pid, 2,
                    listOf(
                        ch(pid, 0, "O2 sensor $s voltage", "Sonda lambda $s tensione", "V", 0.0, 1.275, 3) { d -> if (has(d, 1)) d[0] / 200.0 else null },
                        ch(pid, 1, "O2 sensor $s short-term trim", "Sonda lambda $s correzione breve", "%", -100.0, 99.2, 1) { d ->
                            if (has(d, 2) && d[1] != 0xFF) (d[1] - 128) * 100.0 / 128 else null
                        },
                    ),
                ),
            )
        }
        add(single(0x1F, 2, "Run time since engine start", "Tempo dall'avvio motore", "s", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(single(0x21, 2, "Distance with MIL on", "Distanza con spia MIL accesa", "km", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(single(0x22, 2, "Fuel rail pressure (vs. manifold)", "Pressione rail (rispetto al collettore)", "kPa", 0.0, 5177.0, 1) { d -> if (has(d, 2)) u16(d, 0) * 0.079 else null })
        add(single(0x23, 2, "Fuel rail pressure (gauge)", "Pressione rail (relativa)", "kPa", 0.0, 655350.0, 0) { d -> if (has(d, 2)) u16(d, 0) * 10.0 else null })
        for (i in 0 until 8) {
            val pid = 0x24 + i
            val s = SENSOR_NAMES[i]
            add(
                PidDef(
                    pid, 4,
                    listOf(
                        ch(pid, 0, "O2 sensor $s lambda", "Sonda lambda $s lambda", "λ", 0.0, 2.0, 3) { d -> if (has(d, 2)) u16(d, 0) * 2.0 / 65536 else null },
                        ch(pid, 1, "O2 sensor $s voltage (wide)", "Sonda lambda $s tensione (banda larga)", "V", 0.0, 8.0, 3) { d -> if (has(d, 4)) u16(d, 2) * 8.0 / 65536 else null },
                    ),
                ),
            )
        }
        add(single(0x2C, 1, "Commanded EGR", "EGR comandato", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x2D, 1, "EGR error", "Errore EGR", "%", -100.0, 99.2, 1, f = trimA))
        add(single(0x2E, 1, "Commanded evaporative purge", "Spurgo EVAP comandato", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x2F, 1, "Fuel tank level", "Livello carburante", "%", 0.0, 100.0, 1, slow = true, f = percentA))
        add(single(0x30, 1, "Warm-ups since codes cleared", "Riscaldamenti dalla cancellazione codici", "", 0.0, 255.0, 0, slow = true) { d -> if (has(d, 1)) d[0].toDouble() else null })
        add(single(0x31, 2, "Distance since codes cleared", "Distanza dalla cancellazione codici", "km", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(single(0x32, 2, "EVAP system vapor pressure", "Pressione vapori EVAP", "Pa", -8192.0, 8191.75, 2, slow = true) { d -> if (has(d, 2)) s16(d, 0) / 4.0 else null })
        add(single(0x33, 1, "Barometric pressure", "Pressione barometrica", "kPa", 0.0, 255.0, 0, slow = true) { d -> if (has(d, 1)) d[0].toDouble() else null })
        for (i in 0 until 8) {
            val pid = 0x34 + i
            val s = SENSOR_NAMES[i]
            add(
                PidDef(
                    pid, 4,
                    listOf(
                        ch(pid, 0, "O2 sensor $s lambda", "Sonda lambda $s lambda", "λ", 0.0, 2.0, 3) { d -> if (has(d, 2)) u16(d, 0) * 2.0 / 65536 else null },
                        ch(pid, 1, "O2 sensor $s current", "Sonda lambda $s corrente", "mA", -128.0, 128.0, 2) { d -> if (has(d, 4)) u16(d, 2) / 256.0 - 128 else null },
                    ),
                ),
            )
        }
        listOf(0x3C to "B1S1", 0x3D to "B2S1", 0x3E to "B1S2", 0x3F to "B2S2").forEach { (pid, s) ->
            add(single(pid, 2, "Catalyst temperature $s", "Temperatura catalizzatore $s", "°C", -40.0, 1000.0, 1, slow = true) { d -> if (has(d, 2)) u16(d, 0) / 10.0 - 40 else null })
        }
        add(single(0x42, 2, "Control module voltage", "Tensione centralina", "V", 0.0, 20.0, 2, slow = true) { d -> if (has(d, 2)) u16(d, 0) / 1000.0 else null })
        add(single(0x43, 2, "Absolute load", "Carico assoluto", "%", 0.0, 400.0, 1) { d -> if (has(d, 2)) u16(d, 0) * 100.0 / 255 else null })
        add(single(0x44, 2, "Commanded air-fuel equivalence ratio", "Rapporto lambda comandato", "λ", 0.0, 2.0, 3) { d -> if (has(d, 2)) u16(d, 0) * 2.0 / 65536 else null })
        add(single(0x45, 1, "Relative throttle position", "Posizione farfalla relativa", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x46, 1, "Ambient air temperature", "Temperatura aria esterna", "°C", -40.0, 215.0, 0, slow = true, f = tempA))
        add(single(0x47, 1, "Absolute throttle position B", "Posizione farfalla assoluta B", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x48, 1, "Absolute throttle position C", "Posizione farfalla assoluta C", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x49, 1, "Accelerator pedal position D", "Posizione pedale acceleratore D", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x4A, 1, "Accelerator pedal position E", "Posizione pedale acceleratore E", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x4B, 1, "Accelerator pedal position F", "Posizione pedale acceleratore F", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x4C, 1, "Commanded throttle actuator", "Attuatore farfalla comandato", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x4D, 2, "Time run with MIL on", "Tempo con spia MIL accesa", "min", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(single(0x4E, 2, "Time since codes cleared", "Tempo dalla cancellazione codici", "min", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(
            PidDef(
                0x4F, 4,
                listOf(
                    ch(0x4F, 0, "Max equivalence ratio", "Rapporto lambda massimo", "λ", 0.0, 255.0, 0) { d -> if (has(d, 1)) d[0].toDouble() else null },
                    ch(0x4F, 1, "Max O2 sensor voltage", "Tensione massima sonda lambda", "V", 0.0, 255.0, 0) { d -> if (has(d, 2)) d[1].toDouble() else null },
                    ch(0x4F, 2, "Max O2 sensor current", "Corrente massima sonda lambda", "mA", 0.0, 255.0, 0) { d -> if (has(d, 3)) d[2].toDouble() else null },
                    ch(0x4F, 3, "Max intake manifold pressure", "Pressione collettore massima", "kPa", 0.0, 2550.0, 0) { d -> if (has(d, 4)) d[3] * 10.0 else null },
                ),
                slow = true,
            ),
        )
        add(single(0x50, 4, "Max MAF value", "Valore MAF massimo", "g/s", 0.0, 2550.0, 0, slow = true) { d -> if (has(d, 1)) d[0] * 10.0 else null })
        add(single(0x52, 1, "Ethanol fuel percentage", "Percentuale etanolo", "%", 0.0, 100.0, 1, slow = true, f = percentA))
        add(single(0x53, 2, "Absolute EVAP vapor pressure", "Pressione vapori EVAP assoluta", "kPa", 0.0, 327.675, 3, slow = true) { d -> if (has(d, 2)) u16(d, 0) / 200.0 else null })
        add(single(0x54, 2, "EVAP vapor pressure (wide)", "Pressione vapori EVAP (estesa)", "Pa", -32768.0, 32767.0, 0, slow = true) { d -> if (has(d, 2)) s16(d, 0).toDouble() else null })
        listOf(0x55 to Pair("Short-term secondary O2 trim", "Correzione secondaria breve"), 0x56 to Pair("Long-term secondary O2 trim", "Correzione secondaria lunga"),
            0x57 to Pair("Short-term secondary O2 trim", "Correzione secondaria breve"), 0x58 to Pair("Long-term secondary O2 trim", "Correzione secondaria lunga"),
        ).forEach { (pid, names) ->
            val banks = if (pid == 0x55 || pid == 0x56) 1 to 3 else 2 to 4
            add(
                PidDef(
                    pid, 2,
                    listOf(
                        ch(pid, 0, "${names.first} bank ${banks.first}", "${names.second} banco ${banks.first}", "%", -100.0, 99.2, 1, trimA),
                        ch(pid, 1, "${names.first} bank ${banks.second}", "${names.second} banco ${banks.second}", "%", -100.0, 99.2, 1) { d ->
                            if (has(d, 2)) (d[1] - 128) * 100.0 / 128 else null
                        },
                    ),
                ),
            )
        }
        add(single(0x59, 2, "Fuel rail absolute pressure", "Pressione rail assoluta", "kPa", 0.0, 655350.0, 0) { d -> if (has(d, 2)) u16(d, 0) * 10.0 else null })
        add(single(0x5A, 1, "Relative accelerator pedal position", "Posizione pedale relativa", "%", 0.0, 100.0, 1, f = percentA))
        add(single(0x5B, 1, "Hybrid battery remaining life", "Vita residua batteria ibrida", "%", 0.0, 100.0, 1, slow = true, f = percentA))
        add(single(0x5C, 1, "Engine oil temperature", "Temperatura olio motore", "°C", -40.0, 210.0, 0, slow = true, f = tempA))
        add(single(0x5D, 2, "Fuel injection timing", "Fasatura iniezione", "°", -210.0, 301.992, 2) { d -> if (has(d, 2)) u16(d, 0) / 128.0 - 210 else null })
        add(single(0x5E, 2, "Engine fuel rate", "Consumo orario motore", "L/h", 0.0, 3212.75, 2) { d -> if (has(d, 2)) u16(d, 0) / 20.0 else null })
        add(single(0x61, 1, "Driver's demand torque", "Coppia richiesta dal conducente", "%", -125.0, 130.0, 0) { d -> if (has(d, 1)) d[0] - 125.0 else null })
        add(single(0x62, 1, "Actual engine torque", "Coppia motore effettiva", "%", -125.0, 130.0, 0) { d -> if (has(d, 1)) d[0] - 125.0 else null })
        add(single(0x63, 2, "Engine reference torque", "Coppia di riferimento motore", "Nm", 0.0, 65535.0, 0, slow = true) { d -> if (has(d, 2)) u16(d, 0).toDouble() else null })
        add(
            PidDef(
                0x64, 5,
                listOf(
                    ch(0x64, 0, "Torque at idle", "Coppia al minimo", "%", -125.0, 130.0, 0) { d -> if (has(d, 1)) d[0] - 125.0 else null },
                    ch(0x64, 1, "Torque point 1", "Coppia punto 1", "%", -125.0, 130.0, 0) { d -> if (has(d, 2)) d[1] - 125.0 else null },
                    ch(0x64, 2, "Torque point 2", "Coppia punto 2", "%", -125.0, 130.0, 0) { d -> if (has(d, 3)) d[2] - 125.0 else null },
                    ch(0x64, 3, "Torque point 3", "Coppia punto 3", "%", -125.0, 130.0, 0) { d -> if (has(d, 4)) d[3] - 125.0 else null },
                    ch(0x64, 4, "Torque point 4", "Coppia punto 4", "%", -125.0, 130.0, 0) { d -> if (has(d, 5)) d[4] - 125.0 else null },
                ),
                slow = true,
            ),
        )
        add(
            PidDef(
                0x66, 5,
                listOf(
                    ch(0x66, 0, "MAF sensor A", "Sensore MAF A", "g/s", 0.0, 2048.0, 2) { d -> if (has(d, 3) && d[0] and 1 != 0) u16(d, 1) / 32.0 else null },
                    ch(0x66, 1, "MAF sensor B", "Sensore MAF B", "g/s", 0.0, 2048.0, 2) { d -> if (has(d, 5) && d[0] and 2 != 0) u16(d, 3) / 32.0 else null },
                ),
            ),
        )
        add(
            PidDef(
                0x67, 3,
                listOf(
                    ch(0x67, 0, "Coolant temperature sensor 1", "Temperatura refrigerante sensore 1", "°C", -40.0, 215.0, 0) { d -> if (has(d, 2) && d[0] and 1 != 0) d[1] - 40.0 else null },
                    ch(0x67, 1, "Coolant temperature sensor 2", "Temperatura refrigerante sensore 2", "°C", -40.0, 215.0, 0) { d -> if (has(d, 3) && d[0] and 2 != 0) d[2] - 40.0 else null },
                ),
                slow = true,
            ),
        )
        add(
            PidDef(
                0x68, null,
                listOf(
                    ch(0x68, 0, "Intake air temperature sensor 1", "Temperatura aria sensore 1", "°C", -40.0, 215.0, 0) { d -> if (has(d, 2) && d[0] and 1 != 0) d[1] - 40.0 else null },
                    ch(0x68, 1, "Intake air temperature sensor 2", "Temperatura aria sensore 2", "°C", -40.0, 215.0, 0) { d -> if (has(d, 3) && d[0] and 2 != 0) d[2] - 40.0 else null },
                ),
                slow = true,
            ),
        )
        add(
            PidDef(
                0x73, 5,
                listOf(
                    ch(0x73, 0, "Exhaust pressure bank 1", "Pressione scarico banco 1", "kPa", 0.0, 655.35, 2) { d -> if (has(d, 3) && d[0] and 1 != 0) u16(d, 1) / 100.0 else null },
                    ch(0x73, 1, "Exhaust pressure bank 2", "Pressione scarico banco 2", "kPa", 0.0, 655.35, 2) { d -> if (has(d, 5) && d[0] and 2 != 0) u16(d, 3) / 100.0 else null },
                ),
            ),
        )
        add(
            PidDef(
                0x74, 5,
                listOf(
                    ch(0x74, 0, "Turbocharger A speed", "Velocità turbocompressore A", "rpm", 0.0, 655350.0, 0) { d -> if (has(d, 3) && d[0] and 1 != 0) u16(d, 1) * 10.0 else null },
                    ch(0x74, 1, "Turbocharger B speed", "Velocità turbocompressore B", "rpm", 0.0, 655350.0, 0) { d -> if (has(d, 5) && d[0] and 2 != 0) u16(d, 3) * 10.0 else null },
                ),
            ),
        )
        listOf(0x78 to 1, 0x79 to 2).forEach { (pid, bank) ->
            add(
                PidDef(
                    pid, 9,
                    (0 until 4).map { s ->
                        ch(pid, s, "Exhaust gas temperature bank $bank sensor ${s + 1}", "Temperatura gas di scarico banco $bank sensore ${s + 1}", "°C", -40.0, 1200.0, 1) { d ->
                            if (has(d, 3 + s * 2) && d[0] and (1 shl s) != 0) u16(d, 1 + s * 2) / 10.0 - 40 else null
                        }
                    },
                    slow = true,
                ),
            )
        }
        listOf(0x7A to 1, 0x7B to 2).forEach { (pid, bank) ->
            add(
                PidDef(
                    pid, 7,
                    listOf(
                        ch(pid, 0, "DPF bank $bank differential pressure", "FAP banco $bank pressione differenziale", "kPa", -327.68, 327.67, 2) { d ->
                            if (has(d, 3) && d[0] and 1 != 0) s16(d, 1) / 100.0 else null
                        },
                        ch(pid, 1, "DPF bank $bank inlet pressure", "FAP banco $bank pressione ingresso", "kPa", -327.68, 327.67, 2) { d ->
                            if (has(d, 5) && d[0] and 2 != 0) s16(d, 3) / 100.0 else null
                        },
                        ch(pid, 2, "DPF bank $bank outlet pressure", "FAP banco $bank pressione uscita", "kPa", -327.68, 327.67, 2) { d ->
                            if (has(d, 7) && d[0] and 4 != 0) s16(d, 5) / 100.0 else null
                        },
                    ),
                ),
            )
        }
        add(
            PidDef(
                0x7C, 9,
                listOf(
                    ch(0x7C, 0, "DPF bank 1 inlet temperature", "FAP banco 1 temperatura ingresso", "°C", -40.0, 1200.0, 1) { d -> if (has(d, 3) && d[0] and 1 != 0) u16(d, 1) / 10.0 - 40 else null },
                    ch(0x7C, 1, "DPF bank 1 outlet temperature", "FAP banco 1 temperatura uscita", "°C", -40.0, 1200.0, 1) { d -> if (has(d, 5) && d[0] and 2 != 0) u16(d, 3) / 10.0 - 40 else null },
                    ch(0x7C, 2, "DPF bank 2 inlet temperature", "FAP banco 2 temperatura ingresso", "°C", -40.0, 1200.0, 1) { d -> if (has(d, 7) && d[0] and 4 != 0) u16(d, 5) / 10.0 - 40 else null },
                    ch(0x7C, 3, "DPF bank 2 outlet temperature", "FAP banco 2 temperatura uscita", "°C", -40.0, 1200.0, 1) { d -> if (has(d, 9) && d[0] and 8 != 0) u16(d, 7) / 10.0 - 40 else null },
                ),
                slow = true,
            ),
        )
        add(
            PidDef(
                0x7F, 13,
                listOf(
                    ch(0x7F, 0, "Total engine run time", "Tempo totale di funzionamento", "h", 0.0, 1.2e6, 1) { d -> if (has(d, 5) && d[0] and 1 != 0) u32(d, 1) / 3600.0 else null },
                    ch(0x7F, 1, "Total idle run time", "Tempo totale al minimo", "h", 0.0, 1.2e6, 1) { d -> if (has(d, 9) && d[0] and 2 != 0) u32(d, 5) / 3600.0 else null },
                ),
                slow = true,
            ),
        )
        add(single(0x84, 1, "Manifold surface temperature", "Temperatura superficie collettore", "°C", -40.0, 215.0, 0, slow = true, f = tempA))
        add(
            PidDef(
                0x87, 5,
                listOf(
                    ch(0x87, 0, "Intake manifold pressure A", "Pressione collettore A", "kPa", 0.0, 2048.0, 1) { d -> if (has(d, 3) && d[0] and 1 != 0) u16(d, 1) / 32.0 else null },
                    ch(0x87, 1, "Intake manifold pressure B", "Pressione collettore B", "kPa", 0.0, 2048.0, 1) { d -> if (has(d, 5) && d[0] and 2 != 0) u16(d, 3) / 32.0 else null },
                ),
            ),
        )
        add(single(0x8E, 1, "Engine friction torque", "Coppia di attrito motore", "%", -125.0, 130.0, 0) { d -> if (has(d, 1)) d[0] - 125.0 else null })
        add(
            PidDef(
                0x9D, 4,
                listOf(
                    ch(0x9D, 0, "Engine fuel rate (mass)", "Consumo motore (massa)", "g/s", 0.0, 1310.7, 2) { d -> if (has(d, 2)) u16(d, 0) * 0.02 else null },
                    ch(0x9D, 1, "Vehicle fuel rate (mass)", "Consumo veicolo (massa)", "g/s", 0.0, 1310.7, 2) { d -> if (has(d, 4)) u16(d, 2) * 0.02 else null },
                ),
            ),
        )
        add(single(0x9E, 2, "Exhaust flow rate", "Portata gas di scarico", "kg/h", 0.0, 13107.0, 1) { d -> if (has(d, 2)) u16(d, 0) / 5.0 else null })
        add(single(0xA2, 2, "Cylinder fuel rate", "Carburante per cilindro", "mg/stroke", 0.0, 2048.0, 2) { d -> if (has(d, 2)) u16(d, 0) / 32.0 else null })
        add(
            PidDef(
                0xA4, 4,
                listOf(
                    ch(0xA4, 0, "Transmission gear", "Marcia inserita", "", 0.0, 15.0, 0) { d -> if (has(d, 2) && d[0] and 2 != 0) (d[1] shr 4).toDouble() else null },
                    ch(0xA4, 1, "Gear ratio", "Rapporto marcia", "", 0.0, 65.5, 3) { d -> if (has(d, 4) && d[0] and 2 != 0) u16(d, 2) / 1000.0 else null },
                ),
            ),
        )
        add(single(0xA6, 4, "Odometer", "Contachilometri", "km", 0.0, 4.3e8, 1, slow = true) { d -> if (has(d, 4)) u32(d, 0) / 10.0 else null })
    }

    private fun u32(d: IntArray, i: Int): Double = (d[i].toLong() shl 24 or (d[i + 1].toLong() shl 16) or (d[i + 2].toLong() shl 8) or d[i + 3].toLong()).toDouble()

    private val byPid: Map<Int, PidDef> = all.associateBy { it.pid }
    private val byChannel: Map<String, Pair<PidDef, ObdChannel>> = all.flatMap { def -> def.channels.map { it.id to (def to it) } }.toMap()

    fun def(pid: Int): PidDef? = byPid[pid]
    fun channel(id: String): Pair<PidDef, ObdChannel>? = byChannel[id]

    /** PIDs at the start of each "supported PIDs" range (0x00, 0x20, ... 0xC0). */
    val SUPPORT_PIDS = listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0)

    /** Decodes a 4-byte "PIDs supported [base+1 .. base+0x20]" bitmap into PID numbers. */
    fun supportedFromBitmap(base: Int, bitmap: ByteArray): Set<Int> {
        val out = mutableSetOf<Int>()
        for (i in 0 until 32) {
            val byte = bitmap.u(i / 8)
            if (byte and (0x80 shr (i % 8)) != 0) out += base + i + 1
        }
        return out
    }

    /**
     * Splits a multi-PID answer (`41 0C aa bb 0D cc ...`) by the known data length of each PID.
     * Returns null when a PID with unknown length appears or the message is truncated.
     */
    fun splitMulti(message: ByteArray, requested: List<Int>): Map<Int, IntArray>? {
        if (message.isEmpty() || message.u(0) != 0x41) return null
        val out = mutableMapOf<Int, IntArray>()
        var i = 1
        while (i < message.size) {
            val pid = message.u(i)
            if (pid !in requested) return if (out.isEmpty()) null else out
            val len = def(pid)?.bytes ?: return null
            if (i + 1 + len > message.size) return null
            out[pid] = IntArray(len) { message.u(i + 1 + it) }
            i += 1 + len
        }
        return out
    }
}
