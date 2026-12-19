package com.dragolabs.able.feature.tools.netdiag

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import org.json.JSONArray
import org.json.JSONObject

/** NET-001..NET-004: network info, TCP ping, DNS lookup, LAN scan and Wake-on-LAN. Plain sockets, no root, no cloud. */
internal enum class Transport { WIFI, CELLULAR, ETHERNET, VPN, OTHER, NONE }

internal data class NetInfo(
    val transport: Transport = Transport.NONE,
    val ipv4: String? = null,
    val ipv6: String? = null,
    val prefix: Int = 24,
    val gateway: String? = null,
    val dns: List<String> = emptyList(),
    val privateDns: String? = null,
    val wifiRssi: Int? = null,
    val wifiMhz: Int? = null,
)

internal fun readNetInfo(context: Context): NetInfo {
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return NetInfo()
    val network = cm.activeNetwork ?: return NetInfo()
    val caps = cm.getNetworkCapabilities(network)
    val lp = cm.getLinkProperties(network) ?: return NetInfo()
    val transport = when {
        caps == null -> Transport.OTHER
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        else -> Transport.OTHER
    }
    val v4 = lp.linkAddresses.firstOrNull { it.address is Inet4Address }
    val v6 = lp.linkAddresses.firstOrNull { it.address !is Inet4Address && !it.address.isLinkLocalAddress }
    @Suppress("DEPRECATION")
    val wifi = if (transport == Transport.WIFI) context.getSystemService(WifiManager::class.java)?.connectionInfo?.takeIf { it.rssi > -127 } else null
    return NetInfo(
        transport = transport,
        ipv4 = v4?.address?.hostAddress,
        ipv6 = v6?.address?.hostAddress?.substringBefore('%'),
        prefix = v4?.prefixLength ?: 24,
        gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress,
        dns = lp.dnsServers.mapNotNull { it.hostAddress },
        privateDns = if (lp.isPrivateDnsActive) lp.privateDnsServerName ?: "auto" else null,
        wifiRssi = wifi?.rssi,
        wifiMhz = wifi?.frequency,
    )
}

/** TCP connect time in ms, or null when the port does not answer within [timeoutMs]. */
internal fun tcpPing(host: String, port: Int, timeoutMs: Int): Long? = runCatching {
    val t0 = System.nanoTime()
    Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
    (System.nanoTime() - t0) / 1_000_000
}.getOrNull()

/** Host addresses of the subnet of [ip] (prefix clamped to /22../30), the device itself excluded. */
internal fun subnetHosts(ip: String, prefix: Int): List<String> {
    val p = ip.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return emptyList()
    val bits = prefix.coerceIn(22, 30)
    val self = (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
    val net = self and (-1 shl (32 - bits))
    return (1..(1 shl (32 - bits)) - 2).map { net + it }.filter { it != self }
        .map { "${it ushr 24 and 255}.${it ushr 16 and 255}.${it ushr 8 and 255}.${it and 255}" }
}

internal val ScanPorts = listOf(80, 443, 22, 445, 53, 8080, 62078)

internal data class LanHost(val ip: String, val name: String?, val ports: List<Int>)

internal fun probeHost(ip: String): LanHost? {
    val open = ScanPorts.filter { tcpPing(ip, it, 250) != null }
    val reachable = open.isNotEmpty() || runCatching { InetAddress.getByName(ip).isReachable(300) }.getOrDefault(false)
    if (!reachable) return null
    val name = runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip }
    return LanHost(ip, name, open)
}

/** Wake-on-LAN target (NET-004). */
internal data class WolDevice(val name: String, val mac: String, val broadcast: String, val port: Int = 9)

/** 6 x 0xFF followed by the MAC 16 times; null for a malformed MAC. */
internal fun magicPacket(mac: String): ByteArray? {
    val parts = mac.trim().split(':', '-')
    if (parts.size != 6 || parts.any { it.length != 2 }) return null
    val bytes = parts.map { it.toIntOrNull(16)?.toByte() ?: return null }
    return ByteArray(6) { 0xFF.toByte() } + List(16) { bytes }.flatten().toByteArray()
}

internal fun sendMagicPacket(d: WolDevice): Boolean = runCatching {
    val packet = magicPacket(d.mac) ?: return false
    DatagramSocket().use { s ->
        s.broadcast = true
        s.send(DatagramPacket(packet, packet.size, InetAddress.getByName(d.broadcast), d.port))
    }
}.isSuccess

/** Broadcast address of a /prefix subnet, used as the default WoL target. */
internal fun broadcastOf(ip: String?, prefix: Int): String {
    val p = ip?.split('.')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 4 } ?: return "255.255.255.255"
    val v = (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
    val b = v or ((1 shl (32 - prefix.coerceIn(8, 30))) - 1)
    return "${b ushr 24 and 255}.${b ushr 16 and 255}.${b ushr 8 and 255}.${b and 255}"
}

internal class WolStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_wol", Context.MODE_PRIVATE)

    fun load(): List<WolDevice> = runCatching {
        val arr = JSONArray(prefs.getString("devices", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> WolDevice(o.getString("n"), o.getString("m"), o.getString("b"), o.optInt("p", 9)) } }
    }.getOrDefault(emptyList())

    fun save(list: List<WolDevice>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("n", it.name).put("m", it.mac).put("b", it.broadcast).put("p", it.port)) }
        prefs.edit().putString("devices", arr.toString()).apply()
    }
}
