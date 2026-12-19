package com.dragolabs.able.feature.tools.netdiag

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleLinearProgress
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.MetricGrid
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.ToolNote
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Network tools (NET-001..NET-004; clean-room, inspired by NetLens and Android IP Scanner, plus
 * Wake-on-LAN from Shellwave): connection summary, ping and DNS lookup, devices on the local
 * network, and waking saved devices.
 */
@Composable
fun NetDiagRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var info by remember { mutableStateOf(NetInfo()) }
    LifecycleResumeEffect(Unit) { info = readNetInfo(context); onPauseOrDispose { } }
    var tab by rememberSaveable { mutableStateOf(0) }

    val title = stringResource(R.string.tools_netdiag_title)
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        actions = { HelpButton(title = title, text = stringResource(R.string.netdiag_help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                ConnectionHero(info) { info = readNetInfo(context) }
                ToolTabs(
                    tabs = listOf(
                        ToolTab(stringResource(R.string.netdiag_tab_test), Icons.Rounded.NetworkPing),
                        ToolTab(stringResource(R.string.netdiag_tab_lan), Icons.Rounded.Devices),
                        ToolTab(stringResource(R.string.netdiag_tab_wol), Icons.Rounded.PowerSettingsNew),
                    ),
                    selected = tab,
                    onSelect = { tab = it },
                )
                when (tab) {
                    0 -> TestTab()
                    1 -> LanTab(info)
                    else -> WolTab(info)
                }
            }
        }
    }
}

@Composable
private fun ConnectionHero(info: NetInfo, onRefresh: () -> Unit) {
    val offline = info.transport == Transport.NONE
    ToolHero(
        icon = when (info.transport) {
            Transport.WIFI -> Icons.Rounded.Wifi
            Transport.CELLULAR -> Icons.Rounded.SignalCellularAlt
            Transport.NONE -> Icons.Rounded.WifiOff
            else -> Icons.Rounded.Lan
        },
        shape = MaterialShapes.Cookie6Sided,
        title = stringResource(
            when (info.transport) {
                Transport.WIFI -> R.string.netdiag_wifi
                Transport.CELLULAR -> R.string.netdiag_cellular
                Transport.ETHERNET -> R.string.netdiag_ethernet
                Transport.VPN -> R.string.netdiag_vpn
                Transport.OTHER -> R.string.netdiag_other
                Transport.NONE -> R.string.netdiag_offline
            },
        ),
        status = stringResource(if (offline) R.string.netdiag_status_offline else R.string.netdiag_status_online),
        level = if (offline) StatusLevel.WARNING else StatusLevel.SUCCESS,
        trailing = {
            IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.netdiag_refresh)) }
        },
    ) {
        if (!offline) {
            MetricGrid(
                metrics = buildList {
                    add(stringResource(R.string.netdiag_ip) to (info.ipv4 ?: info.ipv6 ?: "–"))
                    add(stringResource(R.string.netdiag_gateway) to (info.gateway ?: "–"))
                    add(stringResource(R.string.netdiag_dns) to (info.privateDns ?: info.dns.firstOrNull() ?: "–"))
                    if (info.wifiRssi != null) {
                        add(stringResource(R.string.netdiag_signal) to "${info.wifiRssi} dBm · ${"%.1f".format((info.wifiMhz ?: 0) / 1000f)} GHz")
                    }
                },
            )
        }
    }
}

@Composable
private fun TestTab() {
    val scope = rememberCoroutineScope()
    var host by rememberSaveable { mutableStateOf("1.1.1.1") }
    val pings = remember { mutableStateListOf<Long?>() }
    var dns by remember { mutableStateOf<List<String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    AbleCard(title = stringResource(R.string.netdiag_test_title), icon = Icons.Rounded.NetworkPing, style = AbleCardStyle.Outlined) {
        OutlinedTextField(host, { host = it.trim() }, label = { Text(stringResource(R.string.netdiag_host)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        AbleButtonFlow {
            AbleButton(enabled = !busy && host.isNotBlank(), onClick = {
                pings.clear(); dns = null; busy = true
                scope.launch {
                    repeat(4) { pings += withContext(Dispatchers.IO) { tcpPing(host, 443, 2000) ?: tcpPing(host, 80, 2000) } }
                    busy = false
                }
            }) { Text(stringResource(R.string.netdiag_ping)) }
            AbleOutlinedButton(enabled = !busy && host.isNotBlank(), onClick = {
                pings.clear(); busy = true
                scope.launch {
                    dns = withContext(Dispatchers.IO) { runCatching { InetAddress.getAllByName(host).mapNotNull { it.hostAddress } }.getOrDefault(emptyList()) }
                    busy = false
                }
            }) { Text(stringResource(R.string.netdiag_lookup)) }
        }
        if (busy) AbleLinearProgress(modifier = Modifier.fillMaxWidth())
        if (pings.isNotEmpty()) {
            val ok = pings.filterNotNull()
            MetricGrid(
                metrics = listOf(
                    stringResource(R.string.netdiag_min) to (ok.minOrNull()?.let { "$it ms" } ?: "–"),
                    stringResource(R.string.netdiag_avg) to (ok.takeIf { it.isNotEmpty() }?.average()?.let { "%.0f ms".format(it) } ?: "–"),
                    stringResource(R.string.netdiag_max) to (ok.maxOrNull()?.let { "$it ms" } ?: "–"),
                    stringResource(R.string.netdiag_lost) to "${pings.count { it == null }}/${pings.size}",
                ),
            )
        }
        dns?.let { list ->
            if (list.isEmpty()) {
                StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_dns_none))
            } else {
                ListGroup { list.forEach { a -> item { shape -> ActionRow(title = a, icon = Icons.Rounded.Dns, shape = shape, showChevron = false) } } }
            }
        }
        ToolNote(stringResource(R.string.netdiag_ping_note))
    }
}

@Composable
private fun LanTab(info: NetInfo) {
    val scope = rememberCoroutineScope()
    val found = remember { mutableStateListOf<LanHost>() }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf(0f) }
    var done by remember { mutableStateOf(false) }
    val scanning = job?.isActive == true
    val canScan = info.transport == Transport.WIFI || info.transport == Transport.ETHERNET
    AbleCard(title = stringResource(R.string.netdiag_lan_title), icon = Icons.Rounded.Devices, style = AbleCardStyle.Outlined) {
        if (!canScan) {
            StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.netdiag_lan_needs_wifi))
            return@AbleCard
        }
        ToolNote(stringResource(R.string.netdiag_lan_note))
        AbleButtonFlow {
            AbleButton(onClick = {
                if (scanning) { job?.cancel(); job = null; return@AbleButton }
                val ip = info.ipv4 ?: return@AbleButton
                val hosts = subnetHosts(ip, info.prefix)
                found.clear(); progress = 0f; done = false
                job = scope.launch {
                    var checked = 0
                    withContext(Dispatchers.IO) {
                        val gate = Semaphore(48)
                        coroutineScope {
                            hosts.map { h ->
                                async {
                                    gate.withPermit {
                                        val r = probeHost(h)
                                        withContext(Dispatchers.Main) {
                                            checked++; progress = checked / hosts.size.toFloat()
                                            if (r != null) found += r
                                        }
                                    }
                                }
                            }.awaitAll()
                        }
                    }
                    done = true
                    job = null
                }
            }) { Text(stringResource(if (scanning) R.string.netdiag_lan_stop else R.string.netdiag_lan_start)) }
        }
        if (scanning) AbleLinearProgress(progress = { progress }, modifier = Modifier.fillMaxWidth())
        if (found.isNotEmpty()) {
            ListGroup {
                found.sortedBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 }.forEach { h ->
                    item { shape ->
                        ActionRow(
                            title = h.name ?: h.ip,
                            supportingText = buildString {
                                if (h.name != null) append(h.ip)
                                if (h.ip == info.gateway) append(if (isEmpty()) "" else " · ").append(stringResource(R.string.netdiag_gateway))
                                if (h.ports.isNotEmpty()) append(if (isEmpty()) "" else " · ").append(stringResource(R.string.netdiag_ports, h.ports.joinToString()))
                            }.ifEmpty { null },
                            icon = if (h.ip == info.gateway) Icons.Rounded.Router else Icons.Rounded.Devices,
                            shape = shape,
                            showChevron = false,
                        )
                    }
                }
            }
        } else if (done) {
            EmptyState(icon = Icons.Rounded.Devices, title = stringResource(R.string.netdiag_lan_none))
        }
    }
}

@Composable
private fun WolTab(info: NetInfo) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { WolStore(context) }
    val devices = remember { mutableStateListOf<WolDevice>().apply { addAll(store.load()) } }
    var adding by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<StatusLevel, String>?>(null) }
    val sent = stringResource(R.string.netdiag_wol_sent)
    val failed = stringResource(R.string.netdiag_wol_failed)
    AbleCard(title = stringResource(R.string.netdiag_wol_title), icon = Icons.Rounded.PowerSettingsNew, style = AbleCardStyle.Outlined) {
        ToolNote(stringResource(R.string.netdiag_wol_note))
        if (devices.isEmpty()) {
            EmptyState(icon = Icons.Rounded.PowerSettingsNew, title = stringResource(R.string.netdiag_wol_empty))
        } else {
            ListGroup {
                devices.forEach { d ->
                    item { shape ->
                        ActionRow(
                            title = d.name,
                            supportingText = "${d.mac} · ${d.broadcast}",
                            icon = Icons.Rounded.PowerSettingsNew,
                            shape = shape,
                            showChevron = false,
                            trailing = {
                                IconButton(onClick = { devices.remove(d); store.save(devices) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.netdiag_wol_delete))
                                }
                            },
                            onClick = {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) { sendMagicPacket(d) }
                                    message = if (ok) StatusLevel.SUCCESS to sent.format(d.name) else StatusLevel.WARNING to failed
                                }
                            },
                        )
                    }
                }
            }
        }
        AbleButtonFlow { AbleOutlinedButton(onClick = { adding = true }) { Text(stringResource(R.string.netdiag_wol_add)) } }
        message?.let { (l, t) -> StatusBanner(level = l, title = t) }
    }
    if (adding) {
        WolEditor(defaultBroadcast = broadcastOf(info.ipv4, info.prefix), onSave = { devices += it; store.save(devices); adding = false }, onDismiss = { adding = false })
    }
}

@Composable
private fun WolEditor(defaultBroadcast: String, onSave: (WolDevice) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var mac by remember { mutableStateOf("") }
    var broadcast by remember { mutableStateOf(defaultBroadcast) }
    val macOk = magicPacket(mac) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null) },
        title = { Text(stringResource(R.string.netdiag_wol_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.netdiag_wol_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    mac, { mac = it.uppercase() }, label = { Text(stringResource(R.string.netdiag_wol_mac)) }, singleLine = true,
                    isError = mac.isNotBlank() && !macOk,
                    supportingText = { Text(stringResource(R.string.netdiag_wol_mac_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(broadcast, { broadcast = it.trim() }, label = { Text(stringResource(R.string.netdiag_wol_broadcast)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            AbleButton(enabled = name.isNotBlank() && macOk && broadcast.isNotBlank(), onClick = { onSave(WolDevice(name.trim(), mac.trim(), broadcast)) }) {
                Text(stringResource(R.string.netdiag_wol_save))
            }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.barcode_cancel)) } },
    )
}
