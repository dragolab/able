package com.dragolabs.able.feature.tools.netdiag

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.LinkProperties
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs
import kotlinx.coroutines.launch

/**
 * Network tools (NET-001..NET-004; clean-room, functions of NetLens and Android IP Scanner plus
 * Shellwave's Wake-on-LAN): connection details, ping, traceroute, DNS and port checks, devices on
 * the local network, and waking saved devices. Tests and scans keep running in the background of
 * the app process ([NetTestRunner], [LanScanner]) so leaving the screen does not stop them.
 */
@Composable
fun NetDiagRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var info by remember { mutableStateOf(readNetInfo(context)) }
    LifecycleResumeEffect(Unit) {
        info = readNetInfo(context)
        onPauseOrDispose { }
    }
    // Live updates when the network changes while the screen is open.
    DisposableEffect(Unit) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) = post()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = post()
            override fun onLost(network: Network) = post()
            private fun post() = ContextCompat.getMainExecutor(context).execute { info = readNetInfo(context) }
        }
        runCatching { cm?.registerDefaultNetworkCallback(cb) }
        onDispose { runCatching { cm?.unregisterNetworkCallback(cb) } }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var host by rememberSaveable { mutableStateOf("") }
    var wolPrefill by remember { mutableStateOf<WolDevice?>(null) }
    var details by remember { mutableStateOf(false) }
    val copiedLabel = stringResource(R.string.netdiag_copied)
    val copy: (String) -> Unit = { value ->
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Able", value))
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(copiedLabel.format(value))
        }
    }

    val title = stringResource(R.string.tools_netdiag_title)
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        snackbarHostState = snackbar,
        actions = { HelpButton(title = title, text = stringResource(R.string.netdiag_help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                ConnectionHero(info, onRefresh = { info = readNetInfo(context) }, onCopy = copy, onDetails = { details = true }, onInfoChanged = { info = readNetInfo(context) })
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
                    0 -> TestTab(host, { host = it }, onCopy = copy)
                    1 -> LanTab(
                        info = info,
                        onCopy = copy,
                        onPing = { ip -> host = ip; tab = 0 },
                        onAddWol = { h ->
                            wolPrefill = WolDevice(name = h.label, mac = "", broadcast = broadcastOf(info.ipv4, info.prefix))
                            tab = 2
                        },
                    )
                    else -> WolTab(info, prefill = wolPrefill, onPrefillConsumed = { wolPrefill = null }, snackbar = snackbar)
                }
            }
        }
    }
    if (details) DetailsSheet(info, onCopy = copy, onDismiss = { details = false })
}

@Composable
private fun transportLabel(info: NetInfo): String = stringResource(
    when (info.transport) {
        Transport.WIFI -> R.string.netdiag_wifi
        Transport.CELLULAR -> R.string.netdiag_cellular
        Transport.ETHERNET -> R.string.netdiag_ethernet
        Transport.VPN -> R.string.netdiag_vpn
        Transport.OTHER -> R.string.netdiag_other
        Transport.NONE -> R.string.netdiag_offline
    },
)

@Composable
private fun ConnectionHero(info: NetInfo, onRefresh: () -> Unit, onCopy: (String) -> Unit, onDetails: () -> Unit, onInfoChanged: () -> Unit) {
    val context = LocalContext.current
    val offline = info.transport == Transport.NONE
    val publicIp by PublicIp.state.collectAsStateWithLifecycle()
    var askLocation by remember { mutableStateOf(false) }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onInfoChanged() }
    ToolHero(
        icon = when {
            info.vpn -> Icons.Rounded.VpnLock
            info.transport == Transport.WIFI -> Icons.Rounded.Wifi
            info.transport == Transport.CELLULAR -> Icons.Rounded.SignalCellularAlt
            offline -> Icons.Rounded.WifiOff
            else -> Icons.Rounded.Lan
        },
        shape = MaterialShapes.Cookie6Sided,
        title = info.ssid ?: transportLabel(info),
        status = stringResource(
            when {
                offline -> R.string.netdiag_status_offline
                info.captivePortal -> R.string.netdiag_status_captive
                !info.validated -> R.string.netdiag_status_no_internet
                else -> R.string.netdiag_status_online
            },
        ),
        level = when {
            offline || info.captivePortal || !info.validated -> StatusLevel.WARNING
            else -> StatusLevel.SUCCESS
        },
        trailing = {
            IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.netdiag_refresh)) }
        },
    ) {
        if (offline) return@ToolHero
        val signal = info.wifiRssi?.let { rssi ->
            buildString {
                append("$rssi dBm")
                WifiBands.band(info.wifiMhz ?: 0)?.let { append(" · ").append(it) }
            }
        }
        InfoPairs(
            items = buildList {
                add(stringResource(R.string.netdiag_ip) to (info.ipv4 ?: info.ipv6.firstOrNull() ?: "–"))
                add(stringResource(R.string.netdiag_gateway) to (info.gateway ?: "–"))
                add(stringResource(R.string.netdiag_dns) to (info.privateDns ?: info.dns.firstOrNull() ?: "–"))
                if (signal != null) add(stringResource(R.string.netdiag_signal) to signal)
                else add(stringResource(R.string.netdiag_metered) to stringResource(if (info.metered) R.string.netdiag_yes else R.string.netdiag_no))
                publicIp.ip?.let { add(stringResource(R.string.netdiag_public_ip) to it) }
                publicIp.org?.let { add(stringResource(R.string.netdiag_provider) to it) }
            },
            onCopy = onCopy,
        )
        AbleButtonFlow {
            AbleOutlinedButton(onClick = onDetails) {
                Icon(Icons.Rounded.Info, contentDescription = null)
                Text(stringResource(R.string.netdiag_details), Modifier.padding(start = AbleSpacing.sm))
            }
            if (publicIp.ip == null) {
                AbleOutlinedButton(onClick = { PublicIp.fetch() }, enabled = !publicIp.loading) {
                    Icon(Icons.Rounded.Public, contentDescription = null)
                    Text(stringResource(if (publicIp.loading) R.string.netdiag_public_ip_loading else R.string.netdiag_public_ip_show), Modifier.padding(start = AbleSpacing.sm))
                }
            }
            if (info.transport == Transport.WIFI && info.ssidHidden) {
                AbleTextButton(onClick = { askLocation = true }) { Text(stringResource(R.string.netdiag_show_ssid)) }
            }
        }
        if (publicIp.failed) Text(stringResource(R.string.netdiag_public_ip_failed), style = MaterialTheme.typography.bodySmall)
    }
    if (askLocation) {
        val granted = hasLocationPermission(context)
        AlertDialog(
            onDismissRequest = { askLocation = false },
            icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
            title = { Text(stringResource(R.string.netdiag_ssid_title)) },
            text = { Text(stringResource(if (granted) R.string.netdiag_ssid_location_off else R.string.netdiag_ssid_text)) },
            confirmButton = {
                AbleTextButton(onClick = {
                    askLocation = false
                    if (granted) {
                        runCatching {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    } else {
                        locationLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    }
                }) { Text(stringResource(if (granted) R.string.netdiag_open_location else R.string.netdiag_allow)) }
            },
            dismissButton = { AbleTextButton(onClick = { askLocation = false }) { Text(stringResource(R.string.netdiag_not_now)) } },
        )
    }
}

/** Two-column label/value pairs; values stay on one line, tap or long-press copies the full value. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InfoPairs(items: List<Pair<String, String>>, onCopy: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                row.forEach { (label, value) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .combinedClickable(onClick = { onCopy(value) }, onLongClick = { onCopy(value) }),
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Column(Modifier.weight(1f)) { }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailsSheet(info: NetInfo, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val publicIp by PublicIp.state.collectAsStateWithLifecycle()
    val yes = stringResource(R.string.netdiag_yes)
    val no = stringResource(R.string.netdiag_no)
    val hidden = stringResource(R.string.netdiag_hidden)
    val connection = buildList {
        add(stringResource(R.string.netdiag_type) to transportLabel(info))
        info.iface?.let { add(stringResource(R.string.netdiag_iface) to it) }
        add(stringResource(R.string.netdiag_internet) to if (info.validated) yes else no)
        add(stringResource(R.string.netdiag_metered) to if (info.metered) yes else no)
        add(stringResource(R.string.netdiag_vpn) to if (info.vpn) yes else no)
        info.mtu?.let { add("MTU" to it.toString()) }
        if (info.downMbps != null || info.upMbps != null) {
            add(stringResource(R.string.netdiag_bandwidth) to "↓ ${info.downMbps ?: "–"} · ↑ ${info.upMbps ?: "–"} Mbps")
        }
    }
    val addresses = buildList {
        info.ipv4?.let { add("IPv4" to it) }
        add(stringResource(R.string.netdiag_subnet) to "${Subnet.mask(info.prefix)} (/${info.prefix})")
        info.ipv4?.let { ip -> Subnet.network(ip, info.prefix)?.let { add(stringResource(R.string.netdiag_network) to it) } }
        info.ipv4?.let { add(stringResource(R.string.netdiag_broadcast) to broadcastOf(it, info.prefix)) }
        info.ipv6.forEach { add("IPv6" to it) }
        info.gateway?.let { add(stringResource(R.string.netdiag_gateway) to it) }
        publicIp.ip?.let { add(stringResource(R.string.netdiag_public_ip) to it) }
        publicIp.org?.let { add(stringResource(R.string.netdiag_provider) to it) }
        publicIp.place?.let { add(stringResource(R.string.netdiag_place) to it) }
    }
    val dns = buildList {
        info.dns.forEach { add(stringResource(R.string.netdiag_dns) to it) }
        add(stringResource(R.string.netdiag_private_dns) to (info.privateDns ?: stringResource(R.string.netdiag_off)))
    }
    val wifi = if (info.transport != Transport.WIFI) emptyList() else buildList {
        add("SSID" to (info.ssid ?: hidden))
        add("BSSID" to (info.bssid ?: hidden))
        wifiStandardName(info.wifiStandard)?.let { add(stringResource(R.string.netdiag_standard) to it) }
        info.wifiMhz?.let { mhz ->
            val ch = WifiBands.channel(mhz)
            add(stringResource(R.string.netdiag_frequency) to "${WifiBands.band(mhz) ?: "$mhz MHz"} · $mhz MHz" + (ch?.let { " · ch $it" } ?: ""))
        }
        info.wifiRssi?.let { r ->
            val q = if (info.signalLevel != null && info.signalMax != null && info.signalMax > 0) " · ${quality(context, info.signalLevel, info.signalMax)}" else ""
            add(stringResource(R.string.netdiag_signal) to "$r dBm$q")
        }
        info.linkMbps?.let { add(stringResource(R.string.netdiag_link_speed) to "$it Mbps") }
        if (info.txMbps != null || info.rxMbps != null) add(stringResource(R.string.netdiag_tx_rx) to "↑ ${info.txMbps ?: "–"} · ↓ ${info.rxMbps ?: "–"} Mbps")
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = AbleSpacing.lg).padding(bottom = AbleSpacing.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(stringResource(R.string.netdiag_details), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.netdiag_details_copy_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailGroup(stringResource(R.string.netdiag_section_connection), connection, onCopy)
            if (wifi.isNotEmpty()) DetailGroup(stringResource(R.string.netdiag_wifi), wifi, onCopy)
            DetailGroup(stringResource(R.string.netdiag_section_addresses), addresses, onCopy)
            DetailGroup(stringResource(R.string.netdiag_dns), dns, onCopy)
        }
    }
}

private fun quality(context: Context, level: Int, max: Int): String {
    val f = level.toFloat() / max
    return context.getString(
        when {
            f >= 0.75f -> R.string.netdiag_quality_excellent
            f >= 0.5f -> R.string.netdiag_quality_good
            f >= 0.25f -> R.string.netdiag_quality_fair
            else -> R.string.netdiag_quality_weak
        },
    )
}

@Composable
private fun DetailGroup(title: String, rows: List<Pair<String, String>>, onCopy: (String) -> Unit) {
    SectionHeader(text = title)
    ListGroup {
        rows.forEach { (label, value) ->
            item { shape ->
                ActionRow(
                    title = value,
                    supportingText = label,
                    shape = shape,
                    showChevron = false,
                    trailing = { Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.netdiag_copy)) },
                    onClick = { onCopy(value) },
                )
            }
        }
    }
}
