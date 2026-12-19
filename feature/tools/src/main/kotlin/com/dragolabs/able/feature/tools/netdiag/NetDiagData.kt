package com.dragolabs.able.feature.tools.netdiag

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import org.json.JSONArray
import org.json.JSONObject

/** NET-001..NET-004: network info, ping, DNS, LAN scan and Wake-on-LAN. Plain sockets and system APIs. */
internal enum class Transport { WIFI, CELLULAR, ETHERNET, VPN, OTHER, NONE }

internal data class NetInfo(
    val transport: Transport = Transport.NONE,
    val ipv4: String? = null,
    val ipv6: List<String> = emptyList(),
    val prefix: Int = 24,
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
    val privateDns: String? = null,
    val iface: String? = null,
    val mtu: Int? = null,
    val metered: Boolean = false,
    val validated: Boolean = false,
    val vpn: Boolean = false,
    val captivePortal: Boolean = false,
    val downMbps: Int? = null,
    val upMbps: Int? = null,
    /** Null when unknown; [ssidHidden] tells whether Android redacted it (location permission/off). */
    val ssid: String? = null,
    val ssidHidden: Boolean = false,
    val bssid: String? = null,
    val wifiRssi: Int? = null,
    val wifiMhz: Int? = null,
    val linkMbps: Int? = null,
    val txMbps: Int? = null,
    val rxMbps: Int? = null,
    val wifiStandard: Int? = null,
    val signalLevel: Int? = null,
    val signalMax: Int? = null,
)

internal fun hasLocationPermission(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

internal fun readNetInfo(context: Context): NetInfo {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return NetInfo()
    val network = cm.activeNetwork ?: return NetInfo()
    val caps = cm.getNetworkCapabilities(network)
    val lp = cm.getLinkProperties(network) ?: return NetInfo()
    val vpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
    val transport = when {
        caps == null -> Transport.OTHER
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
        vpn -> Transport.VPN
        else -> Transport.OTHER
    }
    val v4 = lp.linkAddresses.firstOrNull { it.address is Inet4Address }
    val v6 = lp.linkAddresses.filter { it.address !is Inet4Address }.map { it.address.hostAddress.orEmpty().substringBefore('%') }
    var info = NetInfo(
        transport = transport,
        ipv4 = v4?.address?.hostAddress,
        ipv6 = v6,
        prefix = v4?.prefixLength ?: 24,
        gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress,
        dns = lp.dnsServers.mapNotNull { it.hostAddress },
        privateDns = if (lp.isPrivateDnsActive) lp.privateDnsServerName ?: "auto" else null,
        iface = lp.interfaceName,
        mtu = lp.mtu.takeIf { it > 0 },
        metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true,
        validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
        vpn = vpn,
        captivePortal = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL) == true,
        downMbps = caps?.linkDownstreamBandwidthKbps?.takeIf { it > 0 }?.let { it / 1000 },
        upMbps = caps?.linkUpstreamBandwidthKbps?.takeIf { it > 0 }?.let { it / 1000 },
    )
    if (transport == Transport.WIFI) {
        val wm = context.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        val wifi: WifiInfo? = (caps?.transportInfo as? WifiInfo)?.takeIf { it.rssi > -127 } ?: wm?.connectionInfo
        if (wifi != null && wifi.rssi > -127) {
            val rawSsid = wifi.ssid?.removeSurrounding("\"")
            val hidden = rawSsid == null || rawSsid == WifiManager.UNKNOWN_SSID.removeSurrounding("\"") || rawSsid == "<unknown ssid>"
            info = info.copy(
                ssid = rawSsid.takeUnless { hidden },
                ssidHidden = hidden,
                bssid = wifi.bssid?.takeUnless { it == "02:00:00:00:00:00" },
                wifiRssi = wifi.rssi,
                wifiMhz = wifi.frequency.takeIf { it > 0 },
                linkMbps = wifi.linkSpeed.takeIf { it > 0 },
                txMbps = wifi.txLinkSpeedMbps.takeIf { it > 0 },
                rxMbps = wifi.rxLinkSpeedMbps.takeIf { it > 0 },
                wifiStandard = wifi.wifiStandard.takeIf { it != ScanResult.WIFI_STANDARD_UNKNOWN },
                signalLevel = wm?.calculateSignalLevel(wifi.rssi),
                signalMax = wm?.maxSignalLevel,
            )
        }
    }
    return info
}

internal fun wifiStandardName(code: Int?): String? = when (code) {
    ScanResult.WIFI_STANDARD_LEGACY -> "802.11a/b/g"
    ScanResult.WIFI_STANDARD_11N -> "Wi-Fi 4 (802.11n)"
    ScanResult.WIFI_STANDARD_11AC -> "Wi-Fi 5 (802.11ac)"
    ScanResult.WIFI_STANDARD_11AX -> "Wi-Fi 6 (802.11ax)"
    ScanResult.WIFI_STANDARD_11AD -> "WiGig (802.11ad)"
    ScanResult.WIFI_STANDARD_11BE -> "Wi-Fi 7 (802.11be)"
    else -> null
}

/** Result of a TCP connect: an answer (open), a reset (closed but the host is up) or nothing. */
internal enum class TcpProbe { OPEN, CLOSED, NO_ANSWER }

internal fun tcpProbe(host: String, port: Int, timeoutMs: Int): Pair<TcpProbe, Long> {
    val t0 = System.nanoTime()
    val r = try {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        TcpProbe.OPEN
    } catch (_: ConnectException) {
        // ECONNREFUSED comes back from the host itself; "unreachable" is a routing failure.
        TcpProbe.CLOSED
    } catch (_: SocketTimeoutException) {
        TcpProbe.NO_ANSWER
    } catch (_: Exception) {
        TcpProbe.NO_ANSWER
    }
    val ms = (System.nanoTime() - t0) / 1_000_000
    return r to ms
}

/** TCP connect time in ms, or null when the port does not answer within [timeoutMs]. */
internal fun tcpPing(host: String, port: Int, timeoutMs: Int): Long? =
    tcpProbe(host, port, timeoutMs).let { (r, ms) -> if (r == TcpProbe.OPEN) ms else null }

/** Host addresses of the subnet of [ip] (prefix clamped to /22../30), the device itself excluded. */
internal fun subnetHosts(ip: String, prefix: Int): List<String> {
    val self = Subnet.toInt(ip) ?: return emptyList()
    val bits = prefix.coerceIn(22, 30)
    val net = self and (-1 shl (32 - bits))
    return (1..(1 shl (32 - bits)) - 2).map { net + it }.filter { it != self }.map(Subnet::fromInt)
}

/** Ports tried on every host during the LAN scan (fast, common services). */
internal val ScanPorts = listOf(80, 443, 22, 445, 139, 53, 8080, 62078, 548, 631, 9100, 8009)

/** Broadcast address of a /prefix subnet, used as the default WoL target. */
internal fun broadcastOf(ip: String?, prefix: Int): String {
    val v = ip?.let(Subnet::toInt) ?: return "255.255.255.255"
    return Subnet.fromInt(v or ((1 shl (32 - prefix.coerceIn(8, 30))) - 1))
}

/** Wake-on-LAN target (NET-004). [password] is the optional 6-byte SecureOn password. */
internal data class WolDevice(
    val name: String,
    val mac: String,
    val broadcast: String,
    val port: Int = 9,
    val password: String = "",
    val id: String = normalizeMac(mac) ?: mac,
)

internal fun normalizeMac(mac: String): String? {
    val hex = mac.trim().replace(":", "").replace("-", "").replace(".", "").replace(" ", "")
    if (hex.length != 12 || hex.any { it.digitToIntOrNull(16) == null }) return null
    return hex.uppercase().chunked(2).joinToString(":")
}

private fun hexBytes(value: String): ByteArray? = normalizeMac(value)?.split(':')?.map { it.toInt(16).toByte() }?.toByteArray()

/** 6 x 0xFF, the MAC 16 times and the optional SecureOn password; null for a malformed input. */
internal fun magicPacket(mac: String, password: String = ""): ByteArray? {
    val bytes = hexBytes(mac) ?: return null
    val pass = if (password.isBlank()) ByteArray(0) else hexBytes(password) ?: return null
    return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] } + pass
}

internal fun sendMagicPacket(d: WolDevice): Boolean = runCatching {
    val packet = magicPacket(d.mac, d.password) ?: return false
    DatagramSocket().use { s ->
        s.broadcast = true
        val target = InetAddress.getByName(d.broadcast)
        // Some adapters listen only on one port: send to the chosen port, three times like most WoL tools.
        repeat(3) { s.send(DatagramPacket(packet, packet.size, target, d.port)) }
    }
}.isSuccess

internal class WolStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_wol", Context.MODE_PRIVATE)

    fun load(): List<WolDevice> = runCatching {
        val arr = JSONArray(prefs.getString("devices", "[]"))
        (0 until arr.length()).map {
            arr.getJSONObject(it).let { o ->
                val mac = o.getString("m")
                WolDevice(
                    name = o.getString("n"),
                    mac = mac,
                    broadcast = o.getString("b"),
                    port = o.optInt("p", 9),
                    password = o.optString("s", ""),
                    id = o.optString("i", "").ifEmpty { normalizeMac(mac) ?: mac },
                )
            }
        }
    }.getOrDefault(emptyList())

    fun save(list: List<WolDevice>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().put("n", it.name).put("m", it.mac).put("b", it.broadcast).put("p", it.port).put("s", it.password).put("i", it.id))
        }
        prefs.edit().putString("devices", arr.toString()).apply()
    }

    fun find(id: String): WolDevice? = load().firstOrNull { it.id == id }
}
