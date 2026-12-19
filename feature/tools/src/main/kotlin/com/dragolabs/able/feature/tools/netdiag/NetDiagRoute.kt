package com.dragolabs.able.feature.tools.netdiag

import android.content.Context
import android.net.ConnectivityManager
import android.net.wifi.WifiManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** NET-001..003: network info, ping/DNS lookup and a LAN scan. Plain Java sockets, no root, no cloud. */
internal data class NetInfo(val lines: List<Pair<String, String>>, val localIp: Inet4Address?, val prefix: Int)

internal fun readNetInfo(context: Context): NetInfo {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val lp = cm.activeNetwork?.let { cm.getLinkProperties(it) } ?: return NetInfo(emptyList(), null, 24)
    val addr = lp.linkAddresses.firstOrNull { it.address is Inet4Address }
    val gateway = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
    val lines = buildList {
        add("IP" to lp.linkAddresses.joinToString { it.address.hostAddress.orEmpty().substringBefore('%') })
        gateway?.let { add("Gateway" to it) }
        add("DNS" to lp.dnsServers.joinToString { it.hostAddress.orEmpty() })
        if (lp.isPrivateDnsActive) add("Private DNS" to (lp.privateDnsServerName ?: "auto"))
        add("Interface" to (lp.interfaceName ?: "-"))
        @Suppress("DEPRECATION")
        context.getSystemService(WifiManager::class.java)?.connectionInfo?.takeIf { it.rssi > -127 }?.let {
            add("Wi-Fi" to "${it.rssi} dBm · ${it.frequency} MHz")
        }
    }
    return NetInfo(lines, addr?.address as? Inet4Address, addr?.prefixLength ?: 24)
}

/** TCP connect latency in ms, or null on failure/timeouts. */
internal fun tcpPing(host: String, port: Int, timeoutMs: Int): Long? = runCatching {
    val t0 = System.nanoTime()
    Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
    (System.nanoTime() - t0) / 1_000_000
}.getOrNull()

/** Host addresses of the /24 (or smaller) subnet of [ip], excluding the device itself. Pure for tests. */
internal fun subnetHosts(ip: String, prefix: Int): List<String> {
    val p = ip.split('.').mapNotNull { it.toIntOrNull() }
    if (p.size != 4) return emptyList()
    val bits = prefix.coerceIn(22, 30)
    val self = (p[0] shl 24) or (p[1] shl 16) or (p[2] shl 8) or p[3]
    val mask = (-1 shl (32 - bits))
    val net = self and mask
    val count = (1 shl (32 - bits)) - 2
    return (1..count).map { net + it }.filter { it != self }.map { "${it ushr 24 and 255}.${it ushr 16 and 255}.${it ushr 8 and 255}.${it and 255}" }
}

private val ScanPorts = listOf(80, 443, 22, 445, 53, 8080)

@Composable
fun NetDiagRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(NetInfo(emptyList(), null, 24)) }
    LaunchedEffect(Unit) { info = readNetInfo(context) }
    var host by remember { mutableStateOf("1.1.1.1") }
    var pingOut by remember { mutableStateOf(listOf<String>()) }
    var dnsOut by remember { mutableStateOf<String?>(null) }
    val found = remember { mutableStateListOf<String>() }
    var scanning by remember { mutableStateOf(false) }
    var scanJob by remember { mutableStateOf<Job?>(null) }
    val timeout = stringResource(R.string.netdiag_timeout)
    val noResult = stringResource(R.string.netdiag_dns_none)

    AbleDetailScaffold(title = stringResource(R.string.tools_netdiag_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                AbleCard(title = stringResource(R.string.netdiag_info), icon = Icons.Rounded.Lan) {
                    if (info.lines.isEmpty()) Text(stringResource(R.string.netdiag_offline))
                    info.lines.forEach { (k, v) ->
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            Text(k, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = AbleSpacing.sm))
                            Text(v)
                        }
                    }
                    AbleButton(onClick = { info = readNetInfo(context) }) { Text(stringResource(R.string.netdiag_refresh)) }
                }
                AbleCard(title = stringResource(R.string.netdiag_ping_dns), icon = Icons.Rounded.Lan) {
                    OutlinedTextField(host, { host = it.trim() }, label = { Text(stringResource(R.string.netdiag_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                        AbleButton(onClick = {
                            pingOut = emptyList()
                            scope.launch {
                                repeat(4) { i ->
                                    val ms = withContext(Dispatchers.IO) { tcpPing(host, 443, 2000) ?: tcpPing(host, 80, 2000) }
                                    pingOut = pingOut + "#${i + 1}: " + (ms?.let { "$it ms" } ?: timeout)
                                }
                            }
                        }) { Text("Ping (TCP)") }
                        AbleButton(onClick = {
                            scope.launch {
                                dnsOut = withContext(Dispatchers.IO) {
                                    runCatching { InetAddress.getAllByName(host).joinToString("\n") { it.hostAddress.orEmpty() } }.getOrNull()
                                } ?: noResult
                            }
                        }) { Text("DNS") }
                    }
                    pingOut.forEach { Text(it) }
                    dnsOut?.let { Text(it) }
                }
                AbleCard(title = stringResource(R.string.netdiag_scan), icon = Icons.Rounded.Lan) {
                    Text(stringResource(R.string.netdiag_scan_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AbleButton(onClick = {
                        if (scanning) { scanJob?.cancel(); return@AbleButton }
                        val ip = readNetInfo(context).localIp?.hostAddress ?: return@AbleButton
                        found.clear(); scanning = true
                        scanJob = scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    val gate = Semaphore(48)
                                    coroutineScope {
                                        subnetHosts(ip, info.prefix).map { h ->
                                            async {
                                                gate.withPermit {
                                                    val alive = ScanPorts.any { tcpPing(h, it, 250) != null } ||
                                                        runCatching { InetAddress.getByName(h).isReachable(250) }.getOrDefault(false)
                                                    if (alive) {
                                                        val name = runCatching { InetAddress.getByName(h).canonicalHostName }.getOrDefault(h)
                                                        withContext(Dispatchers.Main) { found.add(if (name != h) "$h  ($name)" else h) }
                                                    }
                                                }
                                            }
                                        }.awaitAll()
                                    }
                                }
                            } finally { scanning = false }
                        }
                    }) { Text(stringResource(if (scanning) R.string.netdiag_stop else R.string.netdiag_scan_start)) }
                    found.sorted().forEach { Text(it) }
                }
            }
        }
    }
}
