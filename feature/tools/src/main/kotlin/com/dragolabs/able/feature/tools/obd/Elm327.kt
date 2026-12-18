package com.dragolabs.able.feature.tools.obd

import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** OBD protocols as numbered by the ELM327 datasheet (`ATSPh` / `ATDPN`). */
enum class ElmProtocol(val code: Char, val label: String, val isCan: Boolean) {
    AUTO('0', "Automatic", false),
    J1850_PWM('1', "SAE J1850 PWM (41.6 kbaud)", false),
    J1850_VPW('2', "SAE J1850 VPW (10.4 kbaud)", false),
    ISO_9141_2('3', "ISO 9141-2 (5 baud init)", false),
    KWP_5BAUD('4', "ISO 14230-4 KWP (5 baud init)", false),
    KWP_FAST('5', "ISO 14230-4 KWP (fast init)", false),
    CAN_11_500('6', "ISO 15765-4 CAN (11 bit, 500 kbaud)", true),
    CAN_29_500('7', "ISO 15765-4 CAN (29 bit, 500 kbaud)", true),
    CAN_11_250('8', "ISO 15765-4 CAN (11 bit, 250 kbaud)", true),
    CAN_29_250('9', "ISO 15765-4 CAN (29 bit, 250 kbaud)", true),
    J1939('A', "SAE J1939 CAN (29 bit, 250 kbaud)", true),
    USER1_CAN('B', "User1 CAN", true),
    USER2_CAN('C', "User2 CAN", true),
    ;

    companion object {
        /** Parses an `ATDPN` answer: "6", or "A6" when the protocol was found automatically. */
        fun fromDpn(answer: String): ElmProtocol? {
            val clean = answer.trim().uppercase()
            if (clean.isEmpty() || clean.length > 2) return null
            val code = clean.last()
            if (clean.length == 2 && clean[0] != 'A') return null
            return entries.firstOrNull { it.code == code }
        }
    }
}

/** Error answers of the ELM327 (datasheet "Messages and errors") plus link-level failures. */
enum class ElmError {
    NO_DATA,
    UNABLE_TO_CONNECT,
    BUS_INIT_ERROR,
    STOPPED,
    CAN_ERROR,
    BUS_ERROR,
    BUS_BUSY,
    DATA_ERROR,
    BUFFER_FULL,
    FEEDBACK_ERROR,
    RX_ERROR,
    LOW_VOLTAGE_RESET,
    INTERNAL_ERROR,
    UNKNOWN_COMMAND,
    /** The ECU answered with a negative response (`7F mode NRC`): service or PID not supported. */
    NEGATIVE_RESPONSE,
    /** No `>` prompt before the timeout. */
    TIMEOUT,
    /** Answer did not contain the expected service/PID. */
    MALFORMED,
    /** Bluetooth / Wi-Fi link lost. */
    LINK_LOST,
}

/** Result of one OBD/AT exchange. */
sealed interface ObdOutcome<out T> {
    data class Ok<T>(val value: T) : ObdOutcome<T>
    data class Fail(val error: ElmError, val raw: String = "") : ObdOutcome<Nothing>
}

fun <T> ObdOutcome<T>.valueOrNull(): T? = (this as? ObdOutcome.Ok<T>)?.value

inline fun <T, R> ObdOutcome<T>.map(transform: (T) -> R): ObdOutcome<R> = when (this) {
    is ObdOutcome.Ok -> ObdOutcome.Ok(transform(value))
    is ObdOutcome.Fail -> this
}

/** Answer lines of one command, after removing echo, prompt, `SEARCHING...` and `BUS INIT: ...OK`. */
data class ElmReply(val command: String, val lines: List<String>, val raw: String) {
    val text: String get() = lines.joinToString("\n")
}

/** Pure parsing helpers for ELM327 answers (headers off, `ATH0`). */
object ElmParser {

    private val INTERNAL_ERROR = Regex("^ERR\\d{2}$")
    private val HEX = Regex("^[0-9A-F]+$")
    private val LENGTH_LINE = Regex("^[0-9A-F]{3}$")
    private val FRAME_LINE = Regex("^([0-9A-F]):([0-9A-F]*)$")

    /** Splits the raw text received before the prompt into clean lines. */
    fun cleanLines(raw: String, command: String): List<String> {
        val echo = command.replace(" ", "").uppercase()
        return raw.split('\r', '\n')
            .map { it.replace("\u0000", "").trim() }
            .filter { it.isNotEmpty() }
            .map { line ->
                // "BUS INIT: ...OK" may share the line with the first data bytes on slow protocols.
                if (line.uppercase().startsWith("BUS INIT") && !line.uppercase().contains("ERROR")) {
                    line.substringAfter("OK", "").trim()
                } else {
                    line
                }
            }
            .filter { it.isNotEmpty() }
            .filterNot { it.uppercase().startsWith("SEARCHING") }
            .filterNot { echo.isNotEmpty() && it.replace(" ", "").uppercase() == echo }
    }

    /** Maps a line to an ELM error, or null when it is not an error message. */
    fun errorOf(line: String): ElmError? {
        val l = line.trim().uppercase()
        val compact = l.replace(" ", "")
        return when {
            compact == "NODATA" -> ElmError.NO_DATA
            compact.startsWith("UNABLETOCONNECT") -> ElmError.UNABLE_TO_CONNECT
            l.startsWith("BUS INIT") && l.contains("ERROR") -> ElmError.BUS_INIT_ERROR
            compact.startsWith("STOPPED") -> ElmError.STOPPED
            compact.startsWith("CANERROR") -> ElmError.CAN_ERROR
            compact.startsWith("BUSERROR") -> ElmError.BUS_ERROR
            compact.startsWith("BUSBUSY") -> ElmError.BUS_BUSY
            compact.contains("DATAERROR") -> ElmError.DATA_ERROR
            compact.startsWith("BUFFERFULL") -> ElmError.BUFFER_FULL
            compact.startsWith("FBERROR") -> ElmError.FEEDBACK_ERROR
            compact.contains("RXERROR") -> ElmError.RX_ERROR
            compact.startsWith("LVRESET") -> ElmError.LOW_VOLTAGE_RESET
            compact.startsWith("ACTALERT") -> ElmError.LOW_VOLTAGE_RESET
            INTERNAL_ERROR.matches(compact) -> ElmError.INTERNAL_ERROR
            compact == "?" -> ElmError.UNKNOWN_COMMAND
            else -> null
        }
    }

    /**
     * Turns OBD answer lines into messages (byte arrays starting with the response service id).
     *
     * Handles single-frame lines (`410C1AF8`), CAN ISO-TP multi-frame output with headers off
     * (`014` length line, then `0: ...`, `1: ...`) and several ECUs answering (one message each).
     * Non-hex lines (errors, banners) are skipped.
     */
    fun messages(lines: List<String>): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        var multi: MultiFrame? = null

        fun flush() {
            multi?.let { m -> m.build()?.let(out::add) }
            multi = null
        }

        for (rawLine in lines) {
            val line = rawLine.replace(" ", "").uppercase()
            if (line.isEmpty()) continue
            when {
                LENGTH_LINE.matches(line) -> {
                    flush()
                    multi = MultiFrame(line.toInt(16))
                }
                FRAME_LINE.matches(line) -> {
                    val data = FRAME_LINE.find(line)!!.groupValues[2]
                    if (data.length % 2 != 0) continue
                    val current = multi
                    if (current == null || current.isComplete()) {
                        flush()
                        multi = MultiFrame(null).also { it.append(hexToBytes(data)) }
                    } else {
                        current.append(hexToBytes(data))
                    }
                }
                HEX.matches(line) && line.length % 2 == 0 -> {
                    flush()
                    out += hexToBytes(line)
                }
                else -> Unit
            }
        }
        flush()
        return out
    }

    /**
     * Messages answering service [mode] (and [pid] when given), e.g. mode 0x01, pid 0x0C keeps
     * messages starting with `41 0C`. Returns a failure when only errors / negative answers arrived.
     */
    fun responsesFor(reply: ElmReply, mode: Int, pid: Int? = null): ObdOutcome<List<ByteArray>> {
        val messages = messages(reply.lines)
        val expected = (mode + 0x40) and 0xFF
        val matching = messages.filter { msg ->
            msg.isNotEmpty() && (msg[0].toInt() and 0xFF) == expected &&
                (pid == null || (msg.size > 1 && (msg[1].toInt() and 0xFF) == pid))
        }
        if (matching.isNotEmpty()) return ObdOutcome.Ok(matching)
        val negative = messages.any { it.size >= 2 && (it[0].toInt() and 0xFF) == 0x7F && (it[1].toInt() and 0xFF) == mode }
        if (negative) return ObdOutcome.Fail(ElmError.NEGATIVE_RESPONSE, reply.raw)
        val error = reply.lines.firstNotNullOfOrNull(::errorOf)
        return ObdOutcome.Fail(error ?: ElmError.MALFORMED, reply.raw)
    }

    /**
     * Messages answering a request whose first byte is service [sid] and whose next bytes
     * [echo] are repeated in a positive answer (UDS `22 F1 90` -> `62 F1 90 ...`, OBD `01 0C` -> `41 0C`).
     * `7F sid 78` (response pending) is ignored; any other `7F sid NRC` becomes NEGATIVE_RESPONSE
     * with the NRC hex in [ObdOutcome.Fail.raw].
     */
    fun responsesForPrefix(reply: ElmReply, sid: Int, echo: ByteArray = ByteArray(0)): ObdOutcome<List<ByteArray>> {
        val messages = messages(reply.lines)
        val expected = (sid + 0x40) and 0xFF
        val matching = messages.filter { msg ->
            msg.size >= 1 + echo.size && msg.u(0) == expected && echo.indices.all { msg[1 + it] == echo[it] }
        }
        if (matching.isNotEmpty()) return ObdOutcome.Ok(matching)
        val negative = messages.firstOrNull { it.size >= 3 && it.u(0) == 0x7F && it.u(1) == sid && it.u(2) != 0x78 }
        if (negative != null) return ObdOutcome.Fail(ElmError.NEGATIVE_RESPONSE, "%02X".format(negative.u(2)))
        val error = reply.lines.firstNotNullOfOrNull(::errorOf)
        return ObdOutcome.Fail(error ?: ElmError.MALFORMED, reply.raw)
    }

    /**
     * Parses CAN frames printed with headers on (`ATH1`, `ATS0`): `7E8064100BE3EA813` (11 bit) or
     * `18DAF110064100BE3EA813` (29 bit). Returns (responder id, payload without PCI) for single
     * frames and the first frame of multi-frame answers; consecutive frames are skipped. Used to
     * discover which ECUs answer a functional request.
     */
    fun headerFrames(lines: List<String>, extended: Boolean): List<Pair<String, ByteArray>> {
        val headerLen = if (extended) 8 else 3
        return lines.mapNotNull { raw ->
            val line = raw.replace(" ", "").uppercase()
            if (line.length < headerLen + 2 || !HEX.matches(line)) return@mapNotNull null
            if ((line.length - headerLen) % 2 != 0) return@mapNotNull null
            val header = line.substring(0, headerLen)
            val data = hexToBytes(line.substring(headerLen))
            if (data.isEmpty()) return@mapNotNull null
            when (data.u(0) shr 4) {
                0 -> {
                    val len = data.u(0) and 0x0F
                    if (len == 0 || len > data.size - 1) null else header to data.copyOfRange(1, 1 + len)
                }
                1 -> if (data.size > 2) header to data.copyOfRange(2, data.size) else null
                else -> null
            }
        }
    }

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** Parses `ATRV` ("12.6V", "12.6 V"). */
    fun parseVoltage(text: String): Double? {
        val match = Regex("(\\d{1,2}(?:[.,]\\d{1,2})?)\\s*V", RegexOption.IGNORE_CASE).find(text) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        return value.takeIf { it in 0.0..40.0 }
    }

    private class MultiFrame(private val expectedLength: Int?) {
        private val data = ArrayList<Byte>()
        fun append(bytes: ByteArray) = bytes.forEach { data += it }
        fun isComplete(): Boolean = expectedLength != null && data.size >= expectedLength
        fun build(): ByteArray? {
            if (data.isEmpty()) return null
            val len = expectedLength?.coerceAtMost(data.size) ?: data.size
            return ByteArray(len) { data[it] }
        }
    }
}

fun ByteArray.u(index: Int): Int = this[index].toInt() and 0xFF

fun ByteArray.toHex(separator: String = " "): String = joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }

/** Exception raised when the link to the adapter is gone. */
class ObdLinkException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Hints that the adapter is a low-quality clone (warnings only: most clones still work for basics). */
enum class CloneHint {
    /** `ATI` answered "v1.5": a version Elm Electronics never released. */
    FAKE_VERSION,
    /** Standard commands (`ATAT1`, `ATDPN`, ...) answered with `?`. */
    MISSING_COMMANDS,
    /** `ATRV` did not return a voltage. */
    NO_VOLTAGE,
}

/** Connection options from the car profile (ELM327 datasheet AT commands). */
data class ElmOptions(
    val protocol: ElmProtocol = ElmProtocol.AUTO,
    /** `ATAT0..2`: 1 is the ELM default; 2 is aggressive; 0 disables adaptive timing (slow ECUs). */
    val adaptiveTiming: Int = 1,
    /** `ATSTxx` in units of 4 ms, null keeps the adapter default (about 200 ms). */
    val timeoutHex: Int? = null,
    /** `ATAL`: accept messages longer than 7 bytes (needed by a few non-CAN ECUs). */
    val allowLongMessages: Boolean = false,
    /** `ATIB10` / `ATIB96`: ISO 9141 / KWP baud rate for slow-init ECUs (null = default 10400). */
    val isoBaud: Int? = null,
)

enum class InitStep { RESET, CONFIGURE, ADAPTER_INFO, VOLTAGE, SEARCH_PROTOCOL, PROTOCOL, DONE }

/** What the initialization found. [error] is set when no ECU could be reached. */
data class ElmInitReport(
    val version: String?,
    val voltage: Double?,
    val protocol: ElmProtocol?,
    val protocolDescription: String?,
    val pids0100: ByteArray?,
    val cloneHints: Set<CloneHint>,
    val error: ElmError?,
) {
    val ecuConnected: Boolean get() = error == null && pids0100 != null

    override fun equals(other: Any?): Boolean = other is ElmInitReport && version == other.version &&
        voltage == other.voltage && protocol == other.protocol && protocolDescription == other.protocolDescription &&
        pids0100.contentEquals(other.pids0100) && cloneHints == other.cloneHints && error == other.error

    override fun hashCode(): Int = listOf(version, voltage, protocol, protocolDescription, pids0100?.contentHashCode(), cloneHints, error).hashCode()
}

/** Raised when the device behind the link does not behave like an ELM327 (no answer to `ATZ`). */
class NotAnElmException(message: String) : IOException(message)

/**
 * Command/response session with an ELM327 (datasheet: commands end with CR, every answer ends with
 * the `>` prompt). All exchanges are serialized by a mutex so polling, terminal and one-shot reads
 * can share the link.
 */
class Elm327Session(
    private val transport: ObdTransport,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val trace: ((String) -> Unit)? = null,
) {
    private val mutex = Mutex()

    @Volatile var protocol: ElmProtocol? = null
        private set

    /** True when the "expected responses" suffix (`010C1`) works: faster polling on CAN. */
    @Volatile var singleResponseSuffix: Boolean = false
        private set

    val description: String get() = transport.description

    /** Sends [command] and waits for the prompt. Throws [ObdLinkException] if the link dies, returns TIMEOUT failures otherwise. */
    suspend fun exchange(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ObdOutcome<ElmReply> = mutex.withLock {
        exchangeLocked(command, timeoutMs)
    }

    private suspend fun exchangeLocked(command: String, timeoutMs: Long): ObdOutcome<ElmReply> {
        transport.drain()
        trace?.invoke("> $command")
        try {
            transport.write((command + "\r").toByteArray(Charsets.ISO_8859_1))
        } catch (e: IOException) {
            throw ObdLinkException("write failed", e)
        }
        val buffer = StringBuilder()
        val deadline = nowMs() + timeoutMs
        while (true) {
            val remaining = deadline - nowMs()
            if (remaining <= 0) break
            val chunk = try {
                transport.read(remaining)
            } catch (e: IOException) {
                throw ObdLinkException("read failed", e)
            } ?: break
            buffer.append(String(chunk, Charsets.ISO_8859_1))
            val prompt = buffer.indexOf('>')
            if (prompt >= 0) {
                val raw = buffer.substring(0, prompt)
                trace?.invoke(raw.trim())
                return ObdOutcome.Ok(ElmReply(command, ElmParser.cleanLines(raw, command), raw))
            }
        }
        trace?.invoke("(timeout) ${buffer.toString().trim()}")
        return ObdOutcome.Fail(ElmError.TIMEOUT, buffer.toString())
    }

    /** Sends an OBD request such as "010C" and returns the matching messages. */
    suspend fun request(
        mode: Int,
        pid: Int? = null,
        extra: String = "",
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        singleResponse: Boolean = false,
    ): ObdOutcome<List<ByteArray>> {
        val base = buildString {
            append("%02X".format(mode))
            if (pid != null) append("%02X".format(pid))
            append(extra)
            if (singleResponse && singleResponseSuffix) append('1')
        }
        return when (val reply = exchange(base, timeoutMs)) {
            is ObdOutcome.Fail -> reply
            is ObdOutcome.Ok -> ElmParser.responsesFor(reply.value, mode, pid)
        }
    }

    /** Runs several exchanges atomically (header switch + request + restore) without polling interleaving. */
    suspend fun <T> transaction(block: suspend Tx.() -> T): T = mutex.withLock { Tx().block() }

    inner class Tx {
        suspend fun exchange(command: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ObdOutcome<ElmReply> =
            exchangeLocked(command, timeoutMs)

        /** Sends hex request bytes (e.g. "22F190") and returns positive answers. */
        suspend fun request(hex: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ObdOutcome<List<ByteArray>> {
            val bytes = ElmParser.hexToBytes(hex)
            if (bytes.isEmpty()) return ObdOutcome.Fail(ElmError.MALFORMED)
            val echoLen = echoLength(bytes.u(0), bytes.size)
            return when (val r = exchangeLocked(hex, timeoutMs)) {
                is ObdOutcome.Fail -> r
                is ObdOutcome.Ok -> ElmParser.responsesForPrefix(r.value, bytes.u(0), bytes.copyOfRange(1, 1 + echoLen))
            }
        }
    }

    /** Sends hex request bytes outside of a transaction. */
    suspend fun requestHex(hex: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): ObdOutcome<List<ByteArray>> =
        transaction { request(hex, timeoutMs) }

    /**
     * ELM327 start-up sequence: `ATZ`, `ATE0`, `ATL0`, `ATS0`, `ATH0`, `ATAT1`, `ATSP0` (or the
     * protocol chosen in the car profile), `ATI`, `ATRV`, `0100` (automatic protocol search, may print
     * `SEARCHING...`), `ATDPN`, `ATDP`. Clone quirks: AT commands answered with `?` are skipped
     * and reported as [CloneHint.MISSING_COMMANDS].
     */
    suspend fun initialize(options: ElmOptions = ElmOptions(), onStep: (InitStep) -> Unit = {}): ElmInitReport = mutex.withLock {
        val hints = mutableSetOf<CloneHint>()
        onStep(InitStep.RESET)
        // Some adapters need a bare CR to abandon a half-received command before ATZ is understood.
        try {
            transport.write("\r".toByteArray())
        } catch (e: IOException) {
            throw ObdLinkException("write failed", e)
        }
        readUntilQuiet()
        var reset = exchangeLocked("ATZ", RESET_TIMEOUT_MS)
        if (reset !is ObdOutcome.Ok || reset.value.lines.isEmpty()) {
            reset = exchangeLocked("ATZ", RESET_TIMEOUT_MS)
        }
        if (reset !is ObdOutcome.Ok) throw NotAnElmException("No answer to ATZ")
        var version = VERSION.find(reset.value.text)?.let { "ELM327 v" + it.groupValues[1] }

        onStep(InitStep.CONFIGURE)
        val setup = buildList {
            add("ATE0"); add("ATL0"); add("ATS0"); add("ATH0")
            add("ATAT${options.adaptiveTiming.coerceIn(0, 2)}")
            options.timeoutHex?.let { add("ATST%02X".format(it.coerceIn(1, 255))) }
            if (options.allowLongMessages) add("ATAL")
            options.isoBaud?.let { add(if (it == 9600) "ATIB96" else "ATIB10") }
            add("ATSP${options.protocol.code}")
        }
        for (cmd in setup) {
            val r = exchangeLocked(cmd, DEFAULT_TIMEOUT_MS)
            if (r is ObdOutcome.Ok && r.value.lines.any { it.trim() == "?" }) hints += CloneHint.MISSING_COMMANDS
            if (r is ObdOutcome.Fail && cmd == "ATE0") throw NotAnElmException("No answer to ATE0")
        }

        onStep(InitStep.ADAPTER_INFO)
        val ati = exchangeLocked("ATI", DEFAULT_TIMEOUT_MS).valueOrNull()?.text?.trim()
        if (!ati.isNullOrEmpty() && ati != "?") version = ati
        if (version != null && FAKE_VERSION.containsMatchIn(version)) hints += CloneHint.FAKE_VERSION

        onStep(InitStep.VOLTAGE)
        val voltage = exchangeLocked("ATRV", DEFAULT_TIMEOUT_MS).valueOrNull()?.text?.let(ElmParser::parseVoltage)
        if (voltage == null) hints += CloneHint.NO_VOLTAGE

        onStep(InitStep.SEARCH_PROTOCOL)
        var pids: ByteArray? = null
        var error: ElmError? = null
        when (val r = exchangeLocked("0100", SEARCH_TIMEOUT_MS)) {
            is ObdOutcome.Fail -> error = r.error
            is ObdOutcome.Ok -> when (val parsed = ElmParser.responsesFor(r.value, 0x01, 0x00)) {
                is ObdOutcome.Ok -> pids = mergeBitmaps(parsed.value)
                is ObdOutcome.Fail -> error = parsed.error
            }
        }

        onStep(InitStep.PROTOCOL)
        val dpn = exchangeLocked("ATDPN", DEFAULT_TIMEOUT_MS).valueOrNull()?.lines?.firstOrNull()
        if (dpn == "?") hints += CloneHint.MISSING_COMMANDS
        protocol = dpn?.let(ElmProtocol::fromDpn)?.takeIf { it != ElmProtocol.AUTO }
            ?: options.protocol.takeIf { it != ElmProtocol.AUTO && pids != null }
        val dp = exchangeLocked("ATDP", DEFAULT_TIMEOUT_MS).valueOrNull()?.lines?.firstOrNull()?.takeIf { it != "?" }

        singleResponseSuffix = false
        if (pids != null && protocol?.isCan == true) {
            // ELM327 v1.3+: a trailing digit tells how many answers to wait for. Probe once.
            val probe = exchangeLocked("01001", DEFAULT_TIMEOUT_MS)
            singleResponseSuffix = probe is ObdOutcome.Ok && ElmParser.responsesFor(probe.value, 0x01, 0x00) is ObdOutcome.Ok
        }
        onStep(InitStep.DONE)
        ElmInitReport(
            version = version,
            voltage = voltage,
            protocol = protocol,
            protocolDescription = dp,
            pids0100 = pids,
            cloneHints = hints,
            error = error,
        )
    }

    /** Reads and discards input until the line is quiet (best effort before ATZ). */
    private suspend fun readUntilQuiet() {
        repeat(3) {
            val chunk = try {
                transport.read(QUIET_MS)
            } catch (e: IOException) {
                throw ObdLinkException("read failed", e)
            } ?: return
            if (chunk.isEmpty()) return
        }
        transport.drain()
    }

    fun close() = transport.close()

    companion object {
        const val DEFAULT_TIMEOUT_MS = 2_500L
        const val RESET_TIMEOUT_MS = 4_000L
        const val SEARCH_TIMEOUT_MS = 15_000L
        const val QUIET_MS = 200L
        private val VERSION = Regex("ELM327\\s*v?([0-9.]+[a-z]?)", RegexOption.IGNORE_CASE)
        private val FAKE_VERSION = Regex("v1\\.5\\b", RegexOption.IGNORE_CASE)

        /**
         * How many request bytes after the service id a positive answer repeats: OBD modes 01/02/05/06/08/09
         * and UDS 0x22/0x19/0x31/0x2F repeat the PID / DID / sub-function; 03/04/07/0A/14 repeat nothing.
         */
        fun echoLength(sid: Int, requestSize: Int): Int = when (sid) {
            0x01, 0x06, 0x08, 0x09 -> 1
            0x02 -> 1
            0x05 -> 2
            0x22 -> 2
            0x19, 0x10, 0x3E, 0x31 -> 1
            else -> 0
        }.coerceAtMost(requestSize - 1)

        /** ORs the 4-byte bitmaps of every ECU answering a "PIDs supported" request. */
        fun mergeBitmaps(messages: List<ByteArray>, headerBytes: Int = 2): ByteArray? {
            val maps = messages.filter { it.size >= headerBytes + 4 }
            if (maps.isEmpty()) return null
            val out = ByteArray(4)
            // The bitmap is always the last 4 bytes (legacy Mode 09 answers add a message-count byte).
            maps.forEach { m -> for (i in 0 until 4) out[i] = (out[i].toInt() or m[m.size - 4 + i].toInt()).toByte() }
            return out
        }
    }
}
