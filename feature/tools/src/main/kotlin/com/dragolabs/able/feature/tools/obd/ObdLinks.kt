package com.dragolabs.able.feature.tools.obd

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import java.io.IOException
import java.util.UUID
import javax.net.SocketFactory
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Why a connection could not be opened; mapped to user-facing messages and fixes. */
enum class ConnectError {
    NO_BLUETOOTH,
    BLUETOOTH_OFF,
    PERMISSION_DENIED,
    DEVICE_UNREACHABLE,
    BLE_NO_SERIAL_SERVICE,
    WIFI_UNREACHABLE,
    NOT_ELM,
    NO_ECU,
    J1939_UNSUPPORTED,
    LINK_LOST,
}

class ObdConnectException(val reason: ConnectError, message: String? = null, cause: Throwable? = null) : IOException(message ?: reason.name, cause)

/** A device the user can pick. */
data class AdapterCandidate(val ref: AdapterRef, val bonded: Boolean, val rssi: Int? = null)

/** GATT characteristic description used to choose the serial-like pair on BLE adapters. */
data class GattCharSpec(val service: UUID, val characteristic: UUID, val properties: Int)

/**
 * Chooses the notify (adapter -> phone) and write (phone -> adapter) characteristics of a BLE OBD
 * adapter. Known layouts (FFF0/FFF1/FFF2, FFE0/FFE1, 18F0/2AF0/2AF1) are preferred, otherwise
 * the first non-standard service with both a notifying and a writable characteristic is used.
 */
object BleCharacteristicPicker {
    private fun short(id: Int): UUID = UUID.fromString("0000%04x-0000-1000-8000-00805f9b34fb".format(id))
    private val IGNORED_SERVICES = setOf(0x1800, 0x1801, 0x180A, 0x180F, 0x1805).map(::short).toSet()
    private val KNOWN = listOf(
        Triple(short(0xFFF0), short(0xFFF1), short(0xFFF2)),
        Triple(short(0xFFE0), short(0xFFE1), short(0xFFE1)),
        Triple(short(0x18F0), short(0x2AF0), short(0x2AF1)),
    )
    private const val NOTIFY = BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE
    private const val WRITE = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE

    /** Returns (notify, write) or null when no serial-like pair exists. */
    fun pick(chars: List<GattCharSpec>): Pair<GattCharSpec, GattCharSpec>? {
        for ((svc, n, w) in KNOWN) {
            val notify = chars.firstOrNull { it.service == svc && it.characteristic == n && it.properties and NOTIFY != 0 }
            val write = chars.firstOrNull { it.service == svc && it.characteristic == w && it.properties and WRITE != 0 }
            if (notify != null && write != null) return notify to write
        }
        val byService = chars.filter { it.service !in IGNORED_SERVICES }.groupBy { it.service }
        for ((_, list) in byService) {
            val notify = list.firstOrNull { it.properties and NOTIFY != 0 }
            val write = list.firstOrNull { it.properties and WRITE != 0 && it.characteristic == notify?.characteristic }
                ?: list.firstOrNull { it.properties and WRITE != 0 }
            if (notify != null && write != null) return notify to write
        }
        return null
    }
}

@SuppressLint("MissingPermission") // Every entry point checks BLUETOOTH_CONNECT / BLUETOOTH_SCAN first.
object ObdLinks {
    val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    fun hasConnectPermission(context: Context) = granted(context, Manifest.permission.BLUETOOTH_CONNECT)
    fun hasScanPermission(context: Context) = granted(context, Manifest.permission.BLUETOOTH_SCAN)
    private fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    fun bluetoothAdapter(context: Context): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Paired devices (requires BLUETOOTH_CONNECT). LE-only devices are opened over GATT. */
    fun bondedDevices(context: Context): List<AdapterCandidate> {
        if (!hasConnectPermission(context)) return emptyList()
        val adapter = bluetoothAdapter(context) ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return try {
            adapter.bondedDevices.orEmpty().map { d ->
                val name = d.name.orEmpty()
                val ref = if (d.type == BluetoothDevice.DEVICE_TYPE_LE) AdapterRef.Ble(d.address, name) else AdapterRef.Classic(d.address, name)
                AdapterCandidate(ref, bonded = true)
            }.sortedByDescending { looksLikeObd(it.ref.label) }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    fun looksLikeObd(name: String): Boolean = Regex("obd|elm|vlink|v-link|vgate|icar|obdlink|konnwei|veepeak|carista|kiwi", RegexOption.IGNORE_CASE).containsMatchIn(name)

    /** BLE scan results (requires BLUETOOTH_SCAN, declared `neverForLocation`). Runs until collection stops. */
    fun scanBle(context: Context): Flow<AdapterCandidate> = callbackFlow {
        val scanner = bluetoothAdapter(context)?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null || !hasScanPermission(context)) {
            close()
            return@callbackFlow
        }
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = try { result.device.name } catch (_: SecurityException) { null } ?: result.scanRecord?.deviceName
                if (name.isNullOrBlank()) return
                trySend(AdapterCandidate(AdapterRef.Ble(result.device.address, name), bonded = false, rssi = result.rssi))
            }

            override fun onScanFailed(errorCode: Int) {
                close(IOException("BLE scan failed: $errorCode"))
            }
        }
        try {
            scanner.startScan(callback)
        } catch (e: SecurityException) {
            close(e)
            return@callbackFlow
        }
        awaitClose { runCatching { scanner.stopScan(callback) } }
    }

    suspend fun open(context: Context, ref: AdapterRef): ObdTransport = when (ref) {
        is AdapterRef.Classic -> openSpp(context, ref)
        is AdapterRef.Ble -> openBle(context, ref)
        is AdapterRef.Wifi -> try {
            TcpTransportFactory.connect(ref.host, ref.port, wifiSocketFactory(context))
        } catch (e: IOException) {
            throw ObdConnectException(ConnectError.WIFI_UNREACHABLE, e.message, e)
        }
        AdapterRef.Demo -> SimulatedTransport(ElmSimulator(), latencyMs = 25, description = "Demo")
    }

    /**
     * Wi-Fi OBD dongles create an access point without internet; Android would route sockets over
     * mobile data, so the socket is bound to the Wi-Fi network when one is connected.
     */
    @Suppress("DEPRECATION")
    fun wifiSocketFactory(context: Context): SocketFactory {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return SocketFactory.getDefault()
        val wifi = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        return wifi?.socketFactory ?: SocketFactory.getDefault()
    }

    private fun requireAdapter(context: Context): BluetoothAdapter {
        val adapter = bluetoothAdapter(context) ?: throw ObdConnectException(ConnectError.NO_BLUETOOTH)
        if (!hasConnectPermission(context)) throw ObdConnectException(ConnectError.PERMISSION_DENIED)
        if (!adapter.isEnabled) throw ObdConnectException(ConnectError.BLUETOOTH_OFF)
        return adapter
    }

    /** Classic Bluetooth SPP: secure RFCOMM first, insecure as fallback (many clones need it). */
    private suspend fun openSpp(context: Context, ref: AdapterRef.Classic): ObdTransport = withContext(Dispatchers.IO) {
        val adapter = requireAdapter(context)
        if (hasScanPermission(context)) runCatching { adapter.cancelDiscovery() }
        val device = try {
            adapter.getRemoteDevice(ref.address)
        } catch (e: IllegalArgumentException) {
            throw ObdConnectException(ConnectError.DEVICE_UNREACHABLE, e.message, e)
        }
        val job = coroutineContext[Job]
        var lastError: IOException? = null
        for (secure in listOf(true, false)) {
            val socket: BluetoothSocket = try {
                if (secure) device.createRfcommSocketToServiceRecord(SPP_UUID) else device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            } catch (e: IOException) {
                lastError = e
                continue
            }
            val handle = job?.invokeOnCompletion { runCatching { socket.close() } }
            try {
                socket.connect()
                handle?.dispose()
                return@withContext StreamTransport(socket.inputStream, socket.outputStream, "Bluetooth ${ref.label}") { socket.close() }.start()
            } catch (e: IOException) {
                handle?.dispose()
                runCatching { socket.close() }
                lastError = e
            } catch (e: SecurityException) {
                runCatching { socket.close() }
                throw ObdConnectException(ConnectError.PERMISSION_DENIED, e.message, e)
            }
        }
        throw ObdConnectException(ConnectError.DEVICE_UNREACHABLE, lastError?.message, lastError)
    }

    private suspend fun openBle(context: Context, ref: AdapterRef.Ble): ObdTransport {
        val adapter = requireAdapter(context)
        val device = try {
            adapter.getRemoteDevice(ref.address)
        } catch (e: IllegalArgumentException) {
            throw ObdConnectException(ConnectError.DEVICE_UNREACHABLE, e.message, e)
        }
        val transport = BleTransport(context, device, "BLE ${ref.label}")
        try {
            withTimeout(15_000) { transport.connect() }
        } catch (e: Exception) {
            transport.close()
            if (e is ObdConnectException) throw e
            throw ObdConnectException(ConnectError.DEVICE_UNREACHABLE, e.message, e)
        }
        return transport
    }

    /** BLE GATT link: writes are chunked to the negotiated MTU and serialized; notifications feed the reader. */
    private class BleTransport(
        private val context: Context,
        private val device: BluetoothDevice,
        override val description: String,
    ) : ChannelTransport() {
        private var gatt: BluetoothGatt? = null
        private var notifyChar: BluetoothGattCharacteristic? = null
        private var writeChar: BluetoothGattCharacteristic? = null
        private var mtu = 23
        private val ready = CompletableDeferred<Unit>()
        @Volatile private var writeAck: CompletableDeferred<Int>? = null
        private val writeMutex = Mutex()
        @Volatile private var closed = false

        private val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    g.discoverServices()
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val e = ObdConnectException(ConnectError.LINK_LOST, "GATT disconnected ($status)")
                    ready.completeExceptionally(e)
                    writeAck?.completeExceptionally(e)
                    closeIncoming(e)
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (!g.requestMtu(247)) setUp(g)
            }

            override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
                setUp(g)
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (descriptor.uuid == CCCD) ready.complete(Unit)
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                if (characteristic.uuid == notifyChar?.uuid) deliver(value.copyOf())
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                writeAck?.complete(status)
            }
        }

        private fun setUp(g: BluetoothGatt) {
            if (ready.isCompleted) return
            val specs = g.services.flatMap { s -> s.characteristics.map { GattCharSpec(s.uuid, it.uuid, it.properties) } }
            val pair = BleCharacteristicPicker.pick(specs)
            if (pair == null) {
                ready.completeExceptionally(ObdConnectException(ConnectError.BLE_NO_SERIAL_SERVICE))
                return
            }
            val n = g.getService(pair.first.service).getCharacteristic(pair.first.characteristic)
            val w = g.getService(pair.second.service).getCharacteristic(pair.second.characteristic)
            notifyChar = n
            writeChar = w
            g.setCharacteristicNotification(n, true)
            val cccd = n.getDescriptor(CCCD)
            if (cccd == null) {
                ready.complete(Unit)
                return
            }
            val value = if (n.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
            if (g.writeDescriptor(cccd, value) != BluetoothStatusCodes.SUCCESS) ready.complete(Unit)
        }

        @Suppress("DEPRECATION") // The 4-argument overload is the one available on minSdk 33.
        suspend fun connect() {
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ready.await()
        }

        override suspend fun write(data: ByteArray) = writeMutex.withLock {
            val g = gatt ?: throw IOException("not connected")
            val ch = writeChar ?: throw IOException("not connected")
            if (closed) throw IOException("closed")
            val noResponse = ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE == 0
            val type = if (noResponse) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            val chunk = (mtu - 3).coerceAtLeast(20)
            var offset = 0
            while (offset < data.size) {
                val part = data.copyOfRange(offset, minOf(data.size, offset + chunk))
                val ack = CompletableDeferred<Int>()
                writeAck = ack
                var attempts = 0
                while (true) {
                    val rc = try {
                        g.writeCharacteristic(ch, part, type)
                    } catch (e: SecurityException) {
                        throw IOException(e)
                    }
                    if (rc == BluetoothStatusCodes.SUCCESS) break
                    if (++attempts > 20) throw IOException("BLE write failed ($rc)")
                    delay(10)
                }
                withTimeoutOrNull(2_000) { ack.await() } ?: throw IOException("BLE write not acknowledged")
                offset += part.size
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            runCatching { gatt?.disconnect() }
            runCatching { gatt?.close() }
            closeIncoming(null)
        }
    }
}
