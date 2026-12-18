package com.dragolabs.able.feature.tools.obd

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Byte link to an ELM327-compatible adapter (Bluetooth classic SPP, BLE GATT or Wi-Fi TCP).
 * Framing (`>` prompt, lines) is done by [Elm327Session]; transports only move bytes.
 */
interface ObdTransport {
    /** Short human-readable description of the link, e.g. "Wi-Fi 192.168.0.10:35000". */
    val description: String

    /** Writes [data] completely (chunked when the link needs it). Throws [IOException] when the link is gone. */
    suspend fun write(data: ByteArray)

    /** Waits up to [timeoutMs] for incoming bytes. Returns null on timeout; throws [IOException] once the link closed. */
    suspend fun read(timeoutMs: Long): ByteArray?

    /** Discards any input already received (late answers of a previous command). */
    fun drain()

    /** Closes the link. Safe to call more than once. */
    fun close()
}

/** Base for transports whose input arrives asynchronously (reader thread, GATT notifications). */
abstract class ChannelTransport : ObdTransport {
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    override suspend fun read(timeoutMs: Long): ByteArray? {
        val result = withTimeoutOrNull(timeoutMs.coerceAtLeast(1)) { incoming.receiveCatching() } ?: return null
        result.getOrNull()?.let { return it }
        val cause = result.exceptionOrNull()
        throw (cause as? IOException) ?: IOException("OBD link closed", cause)
    }

    override fun drain() {
        while (incoming.tryReceive().isSuccess) Unit
    }

    protected fun deliver(bytes: ByteArray) {
        if (bytes.isNotEmpty()) incoming.trySend(bytes)
    }

    protected fun closeIncoming(cause: Throwable?) {
        incoming.close(cause ?: IOException("OBD link closed"))
    }
}

/** Transport over a blocking stream pair (RFCOMM socket, TCP socket). A daemon thread pumps the input. */
class StreamTransport(
    private val input: InputStream,
    private val output: OutputStream,
    override val description: String,
    private val onClose: () -> Unit,
) : ChannelTransport() {

    @Volatile private var closed = false

    private val reader = Thread({
        val buffer = ByteArray(1024)
        try {
            while (!closed) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) deliver(buffer.copyOf(n))
            }
            closeIncoming(IOException("OBD adapter closed the connection"))
        } catch (e: IOException) {
            closeIncoming(e)
        }
    }, "obd-reader").apply { isDaemon = true }

    fun start(): StreamTransport = apply { reader.start() }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        if (closed) throw IOException("OBD link closed")
        output.write(data)
        output.flush()
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { onClose() }
        closeIncoming(null)
    }
}

/** Wi-Fi adapter presets used by most ELM327 Wi-Fi dongles (documented in their manuals). */
enum class WifiPreset(val host: String, val port: Int) {
    COMMON_A("192.168.0.10", 35000),
    COMMON_B("192.168.1.10", 35000),
    LINK_LOCAL("169.254.1.10", 23),
}

object TcpTransportFactory {
    const val CONNECT_TIMEOUT_MS = 5_000

    /**
     * Opens a TCP connection. [socketFactory] lets the caller bind the socket to the Wi-Fi network:
     * OBD Wi-Fi dongles create an access point without internet, so Android would otherwise route
     * the connection over mobile data.
     */
    suspend fun connect(
        host: String,
        port: Int,
        socketFactory: SocketFactory = SocketFactory.getDefault(),
        timeoutMs: Int = CONNECT_TIMEOUT_MS,
    ): ObdTransport = withContext(Dispatchers.IO) {
        val socket: Socket = socketFactory.createSocket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), timeoutMs)
        } catch (e: IOException) {
            runCatching { socket.close() }
            throw e
        }
        StreamTransport(socket.getInputStream(), socket.getOutputStream(), "Wi-Fi $host:$port") { socket.close() }.start()
    }
}

/** Validates a user-typed "host:port" (or host alone, default port 35000). */
object HostPortParser {
    private val HOST = Regex("^[A-Za-z0-9.-]{1,253}$")

    fun parse(text: String, defaultPort: Int = 35000): Pair<String, Int>? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val idx = trimmed.lastIndexOf(':')
        val host = if (idx > 0) trimmed.substring(0, idx) else trimmed
        val port = if (idx > 0) trimmed.substring(idx + 1).toIntOrNull() ?: return null else defaultPort
        if (port !in 1..65535) return null
        if (!HOST.matches(host)) return null
        return host to port
    }
}
