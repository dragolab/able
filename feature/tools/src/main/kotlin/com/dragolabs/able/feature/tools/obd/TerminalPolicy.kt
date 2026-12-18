package com.dragolabs.able.feature.tools.obd

/**
 * Guards the raw terminal. Read requests pass; commands that write to the car or the adapter
 * (clear codes, write data, routines, actuator control, programming, reset, adapter EEPROM) are
 * blocked in safe mode (default) and need an explicit confirmation otherwise.
 */
object TerminalPolicy {
    enum class Verdict { ALLOW, WARN, BLOCK, INVALID }

    private val AT_CHARS = Regex("^AT[A-Z0-9@]{1,20}$")
    private val HEX = Regex("^[0-9A-F]{2,64}$")

    /** Adapter commands that change stored adapter settings or identity. */
    private val AT_WRITES = listOf("PP", "SD", "@3")

    /** Commands that block the adapter until a key is pressed (harmless, but confusing). */
    private val AT_MONITOR = listOf("MA", "MR", "MT", "BD", "BI")

    /**
     * OBD/UDS services that change state: 04 clear OBD codes, 08 OBD control, 10 02 programming
     * session, 11 reset, 14 clear DTCs, 27 security access, 28 communication control, 2E write DID,
     * 2F I/O control (actuators), 31 routines, 34-37 download/upload, 3B/3D write, 85 DTC setting.
     */
    private val RISKY_SERVICES = setOf(0x04, 0x08, 0x11, 0x14, 0x27, 0x28, 0x2E, 0x2F, 0x31, 0x34, 0x35, 0x36, 0x37, 0x3B, 0x3D, 0x85)

    fun normalize(input: String): String = input.uppercase().replace(" ", "").trim()

    fun check(input: String, safeMode: Boolean): Verdict {
        val cmd = normalize(input)
        if (cmd.isEmpty()) return Verdict.INVALID
        if (cmd.startsWith("AT")) {
            if (!AT_CHARS.matches(cmd)) return Verdict.INVALID
            val body = cmd.removePrefix("AT")
            if (AT_WRITES.any { body.startsWith(it) }) return if (safeMode) Verdict.BLOCK else Verdict.WARN
            if (AT_MONITOR.any { body.startsWith(it) }) return Verdict.WARN
            return Verdict.ALLOW
        }
        // Optional trailing digit = number of expected answers (ELM327 v1.3+).
        val hex = if (cmd.length % 2 == 1 && cmd.last().isDigit()) cmd.dropLast(1) else cmd
        if (!HEX.matches(hex) || hex.length % 2 != 0) return Verdict.INVALID
        val sid = hex.substring(0, 2).toInt(16)
        val risky = sid in RISKY_SERVICES || (sid == 0x10 && hex.length >= 4 && hex.substring(2, 4) == "02")
        return when {
            risky && safeMode -> Verdict.BLOCK
            risky -> Verdict.WARN
            else -> Verdict.ALLOW
        }
    }
}
