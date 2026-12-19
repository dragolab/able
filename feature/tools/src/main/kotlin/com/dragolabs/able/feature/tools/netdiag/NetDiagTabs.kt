package com.dragolabs.able.feature.tools.netdiag

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.NetworkPing
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Shortcut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleLinearProgress
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class TestMode { PING, TRACE, DNS, PORT }

private fun Double.ms(): String = if (this < 10) "%.1f ms".format(this) else "%.0f ms".format(this)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TestTab(host: String, onHostChange: (String) -> Unit, onCopy: (String) -> Unit) {
    val context = LocalContext.current
    val history = remember { HostHistory(context) }
    val recent = remember { mutableStateListOf<String>().apply { addAll(history.load()) } }
    var mode by rememberSaveable { mutableStateOf(TestMode.PING) }
    val target = host.trim()
    val addHistory: () -> Unit = {
        if (target.isNotEmpty()) {
            recent.clear()
            recent.addAll(history.add(target))
        }
    }
    AbleCard(title = stringResource(R.string.netdiag_test_title), icon = Icons.Rounded.NetworkPing, style = AbleCardStyle.Outlined) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            TestMode.entries.forEach { m ->
                AbleFilterChip(
                    selected = mode == m,
                    onClick = { mode = m },
                    label = {
                        Text(
                            stringResource(
                                when (m) {
                                    TestMode.PING -> R.string.netdiag_ping
                                    TestMode.TRACE -> R.string.netdiag_trace
                                    TestMode.DNS -> R.string.netdiag_lookup
                                    TestMode.PORT -> R.string.netdiag_port_check
                                },
                            ),
                        )
                    },
                )
            }
        }
        OutlinedTextField(
            value = host,
            onValueChange = { onHostChange(it.trim()) },
            label = { Text(stringResource(R.string.netdiag_host)) },
            placeholder = { Text("1.1.1.1 · example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            trailingIcon = if (host.isNotEmpty()) {
                { IconButton(onClick = { onHostChange("") }) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.netdiag_clear)) } }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        val suggestions = (recent + listOf("1.1.1.1", "8.8.8.8", "google.com")).distinct().filter { it != target }.take(6)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            suggestions.forEach { s ->
                AbleFilterChip(
                    selected = false,
                    onClick = { onHostChange(s) },
                    label = { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = if (s in recent) {
                        { Icon(Icons.Rounded.History, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
            if (recent.isNotEmpty()) {
                AbleTextButton(onClick = { history.clear(); recent.clear() }) { Text(stringResource(R.string.netdiag_history_clear)) }
            }
        }
        when (mode) {
            TestMode.PING -> PingPanel(target, addHistory, onCopy)
            TestMode.TRACE -> TracePanel(target, addHistory, onCopy)
            TestMode.DNS -> DnsPanel(target, addHistory, onCopy)
            TestMode.PORT -> PortPanel(target, addHistory)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PingPanel(target: String, onStart: () -> Unit, onCopy: (String) -> Unit) {
    val state by NetTestRunner.ping.collectAsStateWithLifecycle()
    var count by rememberSaveable { mutableIntStateOf(4) }
    var interval by rememberSaveable { mutableStateOf(1.0) }
    var timeout by rememberSaveable { mutableIntStateOf(2) }
    OptionRow(stringResource(R.string.netdiag_count), listOf(4, 10, 50, 0), count, { if (it == 0) stringResource(R.string.netdiag_continuous) else it.toString() }) { count = it }
    OptionRow(stringResource(R.string.netdiag_interval), listOf(0.2, 0.5, 1.0, 2.0), interval, { "${it}s" }) { interval = it }
    OptionRow(stringResource(R.string.netdiag_timeout), listOf(1, 2, 5), timeout, { "${it}s" }) { timeout = it }
    AbleButtonFlow {
        if (state.running) {
            AbleButton(onClick = { NetTestRunner.stopPing() }) { Text(stringResource(R.string.netdiag_stop)) }
        } else {
            AbleButton(enabled = target.isNotEmpty(), onClick = { onStart(); NetTestRunner.startPing(target, count, interval, timeout) }) {
                Text(stringResource(R.string.netdiag_ping))
            }
        }
    }
    if (state.host.isEmpty()) {
        ToolNote(stringResource(R.string.netdiag_ping_note))
        return
    }
    if (state.running) AbleLinearProgress(modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        StatusPill(text = if (state.method == PingMethod.ICMP) "ICMP" else stringResource(R.string.netdiag_tcp_fallback), level = StatusLevel.INFO)
        state.resolvedIp?.takeIf { it != state.host }?.let { StatusPill(text = it, level = StatusLevel.INFO) }
    }
    when (state.error) {
        NetError.UNKNOWN_HOST -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_unknown_host))
        null -> Unit
        else -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_failed))
    }
    val s = state.stats
    if (s.sent > 0) {
        InfoPairs(
            items = listOf(
                stringResource(R.string.netdiag_min) to (s.minMs?.ms() ?: "–"),
                stringResource(R.string.netdiag_avg) to (s.avgMs?.ms() ?: "–"),
                stringResource(R.string.netdiag_max) to (s.maxMs?.ms() ?: "–"),
                stringResource(R.string.netdiag_jitter) to (s.jitterMs?.ms() ?: "–"),
                stringResource(R.string.netdiag_lost) to "${s.sent - s.received}/${s.sent} (${s.lossPercent}%)",
                stringResource(R.string.netdiag_received) to "${s.received}",
            ),
            onCopy = onCopy,
        )
    }
    if (state.lines.isNotEmpty()) ConsoleBox(state.lines.takeLast(12), onCopy = { onCopy(state.lines.joinToString("\n")) })
}

@Composable
private fun <T> OptionRow(label: String, options: List<T>, selected: T, text: @Composable (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            options.forEach { o -> AbleFilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(text(o)) }) }
        }
    }
}

@Composable
private fun ConsoleBox(lines: List<String>, onCopy: () -> Unit) {
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(AbleSpacing.md), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xxs)) {
            Row {
                Text(stringResource(R.string.netdiag_output), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f).padding(top = AbleSpacing.sm))
                IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.netdiag_copy)) }
            }
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun TracePanel(target: String, onStart: () -> Unit, onCopy: (String) -> Unit) {
    val state by NetTestRunner.trace.collectAsStateWithLifecycle()
    AbleButtonFlow {
        if (state.running) {
            AbleButton(onClick = { NetTestRunner.stopTrace() }) { Text(stringResource(R.string.netdiag_stop)) }
        } else {
            AbleButton(enabled = target.isNotEmpty(), onClick = { onStart(); NetTestRunner.startTrace(target) }) { Text(stringResource(R.string.netdiag_trace)) }
        }
    }
    if (state.host.isEmpty()) {
        ToolNote(stringResource(R.string.netdiag_trace_note))
        return
    }
    if (state.running) AbleLinearProgress(modifier = Modifier.fillMaxWidth())
    when (state.error) {
        NetError.UNKNOWN_HOST -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_unknown_host))
        NetError.NO_PING -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_trace_unsupported))
        else -> Unit
    }
    if (state.hops.isNotEmpty()) {
        ListGroup {
            state.hops.forEach { hop ->
                item { shape ->
                    ActionRow(
                        title = "${hop.ttl}. " + (hop.name ?: hop.ip ?: "* * *"),
                        supportingText = listOfNotNull(hop.ip?.takeIf { hop.name != null }, hop.rttMs?.ms()).joinToString(" · ").ifEmpty { null },
                        icon = if (hop.reached) Icons.Rounded.Dns else Icons.Rounded.Route,
                        shape = shape,
                        showChevron = false,
                        onClick = hop.ip?.let { ip -> { onCopy(ip) } },
                    )
                }
            }
        }
    }
    if (state.done && state.error == null && state.hops.lastOrNull()?.reached != true) {
        StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.netdiag_trace_incomplete))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DnsPanel(target: String, onStart: () -> Unit, onCopy: (String) -> Unit) {
    val state by NetTestRunner.dns.collectAsStateWithLifecycle()
    var type by rememberSaveable { mutableStateOf(DnsType.A) }
    var custom by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf("1.1.1.1") }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        DnsType.entries.forEach { t -> AbleFilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.name) }) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilterChip(selected = !custom, onClick = { custom = false }, label = { Text(stringResource(R.string.netdiag_resolver_system)) })
        AbleFilterChip(selected = custom, onClick = { custom = true }, label = { Text(stringResource(R.string.netdiag_resolver_custom)) })
    }
    if (custom) {
        OutlinedTextField(
            value = server,
            onValueChange = { server = it.trim() },
            label = { Text(stringResource(R.string.netdiag_resolver_ip)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    AbleButtonFlow {
        AbleButton(
            enabled = target.isNotEmpty() && !state.running && (!custom || server.isNotEmpty()),
            onClick = { onStart(); NetTestRunner.lookup(target, type, if (custom) server else null) },
        ) { Text(stringResource(R.string.netdiag_lookup)) }
    }
    if (state.running) AbleLinearProgress(modifier = Modifier.fillMaxWidth())
    if (state.name.isEmpty() || state.running) return
    when {
        state.error == NetError.TIMEOUT -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_dns_timeout))
        state.error != null -> StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.netdiag_failed))
        else -> {
            val r = state.result ?: return
            val via = state.server ?: stringResource(R.string.netdiag_resolver_system)
            Text(
                "${state.type.name} · ${DnsCodec.rcodeName(r.rcode)} · $via · ${state.elapsedMs ?: 0} ms",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (r.records.isEmpty()) {
                StatusBanner(level = StatusLevel.WARNING, title = stringResource(if (r.rcode == 3) R.string.netdiag_dns_nxdomain else R.string.netdiag_dns_none))
            } else {
                ListGroup {
                    r.records.forEach { rec ->
                        item { shape ->
                            ActionRow(
                                title = rec.value,
                                supportingText = "${rec.type} · ${rec.name} · TTL ${rec.ttl}s",
                                icon = Icons.Rounded.Dns,
                                shape = shape,
                                showChevron = false,
                                onClick = { onCopy(rec.value) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortPanel(target: String, onStart: () -> Unit) {
    val state by NetTestRunner.port.collectAsStateWithLifecycle()
    var port by rememberSaveable { mutableStateOf("443") }
    val p = port.toIntOrNull()?.takeIf { it in 1..65535 }
    OutlinedTextField(
        value = port,
        onValueChange = { v -> port = v.filter(Char::isDigit).take(5) },
        label = { Text(stringResource(R.string.netdiag_port)) },
        isError = port.isNotEmpty() && p == null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    AbleButtonFlow {
        AbleButton(enabled = target.isNotEmpty() && p != null && !state.running, onClick = { onStart(); NetTestRunner.checkPort(target, p!!) }) {
            Text(stringResource(R.string.netdiag_port_check))
        }
    }
    if (state.running) AbleLinearProgress(modifier = Modifier.fillMaxWidth())
    state.result?.let { r ->
        StatusBanner(
            level = if (r == TcpProbe.OPEN) StatusLevel.SUCCESS else StatusLevel.WARNING,
            title = stringResource(
                when (r) {
                    TcpProbe.OPEN -> R.string.netdiag_port_open
                    TcpProbe.CLOSED -> R.string.netdiag_port_closed
                    TcpProbe.NO_ANSWER -> R.string.netdiag_port_filtered
                },
                "${state.host}:${state.port}",
            ),
            message = if (r == TcpProbe.OPEN) "${state.ms} ms" + (portService(state.port)?.let { " · $it" } ?: "") else null,
        )
    }
}

private enum class LanSort { IP, NAME, PORTS }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanTab(info: NetInfo, onCopy: (String) -> Unit, onPing: (String) -> Unit, onAddWol: (LanHost) -> Unit) {
    val context = LocalContext.current
    val state by LanScanner.state.collectAsStateWithLifecycle()
    var sort by rememberSaveable { mutableStateOf(LanSort.IP) }
    var filter by rememberSaveable { mutableStateOf("") }
    var openOnly by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    val canScan = (info.transport == Transport.WIFI || info.transport == Transport.ETHERNET) && info.ipv4 != null
    AbleCard(title = stringResource(R.string.netdiag_lan_title), icon = Icons.Rounded.Devices, style = AbleCardStyle.Outlined) {
        if (!canScan && state.hosts.isEmpty()) {
            StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.netdiag_lan_needs_wifi))
            return@AbleCard
        }
        ToolNote(stringResource(R.string.netdiag_lan_note))
        AbleButtonFlow {
            if (state.running) {
                AbleButton(onClick = { LanScanner.stop() }) { Text(stringResource(R.string.netdiag_lan_stop)) }
            } else {
                AbleButton(enabled = canScan, onClick = { LanScanner.start(context, info) }) {
                    Text(stringResource(if (state.hosts.isEmpty()) R.string.netdiag_lan_start else R.string.netdiag_lan_again))
                }
            }
        }
        if (state.running) {
            AbleLinearProgress(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            Text(
                stringResource(R.string.netdiag_lan_progress, state.checked, state.total, state.hosts.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (state.finishedAt != null) {
            Text(
                stringResource(if (state.stopped) R.string.netdiag_lan_stopped else R.string.netdiag_lan_done, state.hosts.size, state.subnet ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.hosts.size > 1) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.netdiag_lan_filter)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                LanSort.entries.forEach { s ->
                    AbleFilterChip(
                        selected = sort == s,
                        onClick = { sort = s },
                        label = {
                            Text(
                                stringResource(
                                    when (s) {
                                        LanSort.IP -> R.string.netdiag_sort_ip
                                        LanSort.NAME -> R.string.netdiag_sort_name
                                        LanSort.PORTS -> R.string.netdiag_sort_ports
                                    },
                                ),
                            )
                        },
                    )
                }
                AbleFilterChip(selected = openOnly, onClick = { openOnly = !openOnly }, label = { Text(stringResource(R.string.netdiag_filter_open)) })
            }
        }
        val shown = state.hosts
            .filter { h -> !openOnly || h.ports.isNotEmpty() }
            .filter { h -> filter.isBlank() || listOfNotNull(h.ip, h.name, h.mdnsName).any { it.contains(filter.trim(), ignoreCase = true) } || h.services.any { it.contains(filter.trim(), true) } }
            .let { list ->
                when (sort) {
                    LanSort.IP -> list.sortedBy { Subnet.toInt(it.ip)?.toLong()?.and(0xFFFFFFFFL) ?: 0L }
                    LanSort.NAME -> list.sortedBy { it.label.lowercase() }
                    LanSort.PORTS -> list.sortedByDescending { it.ports.size }
                }
            }
        if (shown.isNotEmpty()) {
            ListGroup {
                shown.forEach { h ->
                    item { shape ->
                        ActionRow(
                            title = h.label,
                            supportingText = hostSummary(h),
                            icon = when {
                                h.isGateway -> Icons.Rounded.Router
                                h.isSelf -> Icons.Rounded.PhoneAndroid
                                else -> Icons.Rounded.Devices
                            },
                            shape = shape,
                            trailing = when {
                                h.isSelf -> { { StatusPill(text = stringResource(R.string.netdiag_this_device), level = StatusLevel.INFO) } }
                                h.isGateway -> { { StatusPill(text = stringResource(R.string.netdiag_gateway), level = StatusLevel.INFO) } }
                                else -> null
                            },
                            onClick = { selected = h.ip },
                        )
                    }
                }
            }
        } else if (state.finishedAt != null && !state.running) {
            EmptyState(icon = Icons.Rounded.Devices, title = stringResource(R.string.netdiag_lan_none))
        }
    }
    selected?.let { ip ->
        val host = state.hosts.firstOrNull { it.ip == ip }
        if (host == null) {
            selected = null
        } else {
            HostSheet(host, onDismiss = { selected = null }, onCopy = onCopy, onPing = { selected = null; onPing(ip) }, onAddWol = { selected = null; onAddWol(host) })
        }
    }
}

@Composable
private fun hostSummary(h: LanHost): String? = buildList {
    if (h.label != h.ip) add(h.ip)
    if (h.services.isNotEmpty()) add(h.services.take(3).joinToString())
    if (h.ports.isNotEmpty()) add(stringResource(R.string.netdiag_ports, h.ports.take(5).joinToString()))
    h.rttMs?.let { add("$it ms") }
}.joinToString(" · ").ifEmpty { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HostSheet(host: LanHost, onDismiss: () -> Unit, onCopy: (String) -> Unit, onPing: () -> Unit, onAddWol: () -> Unit) {
    val ports by LanScanner.ports.collectAsStateWithLifecycle()
    val scan = ports[host.ip]
    var range by rememberSaveable { mutableStateOf(false) }
    var from by rememberSaveable { mutableStateOf("1") }
    var to by rememberSaveable { mutableStateOf("1024") }
    val fromP = from.toIntOrNull()?.takeIf { it in 1..65535 }
    val toP = to.toIntOrNull()?.takeIf { it in 1..65535 }
    val rangeOk = fromP != null && toP != null && toP >= fromP && toP - fromP < 10000
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = AbleSpacing.lg).padding(bottom = AbleSpacing.xl).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(host.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            InfoPairs(
                items = buildList {
                    add("IP" to host.ip)
                    host.name?.let { add(stringResource(R.string.netdiag_host_name) to it) }
                    host.mdnsName?.let { add("mDNS" to it) }
                    host.rttMs?.let { add(stringResource(R.string.netdiag_response) to "$it ms") }
                    if (host.services.isNotEmpty()) add(stringResource(R.string.netdiag_services) to host.services.joinToString())
                },
                onCopy = onCopy,
            )
            AbleButtonFlow {
                AbleOutlinedButton(onClick = onPing) { Text(stringResource(R.string.netdiag_ping)) }
                AbleOutlinedButton(onClick = { onCopy(host.ip) }) { Text(stringResource(R.string.netdiag_copy_ip)) }
                if (!host.isSelf) AbleOutlinedButton(onClick = onAddWol) { Text(stringResource(R.string.netdiag_add_wol)) }
            }
            SectionHeader(stringResource(R.string.netdiag_port_scan))
            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                AbleFilterChip(selected = !range, onClick = { range = false }, label = { Text(stringResource(R.string.netdiag_top_ports)) })
                AbleFilterChip(selected = range, onClick = { range = true }, label = { Text(stringResource(R.string.netdiag_port_range)) })
            }
            if (range) {
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    OutlinedTextField(from, { from = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.netdiag_from)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(to, { to = it.filter(Char::isDigit).take(5) }, label = { Text(stringResource(R.string.netdiag_to)) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                if (!rangeOk) Text(stringResource(R.string.netdiag_range_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            AbleButtonFlow {
                if (scan?.running == true) {
                    AbleButton(onClick = { LanScanner.stopPorts(host.ip) }) { Text(stringResource(R.string.netdiag_stop)) }
                } else {
                    AbleButton(enabled = !range || rangeOk, onClick = {
                        LanScanner.scanPorts(host.ip, if (range) (fromP!!..toP!!).toList() else TopPorts)
                    }) { Text(stringResource(R.string.netdiag_port_scan_start)) }
                }
            }
            val open = (scan?.open ?: host.ports).distinct().sorted()
            if (scan != null) {
                if (scan.running) AbleLinearProgress(progress = { scan.checked / scan.total.coerceAtLeast(1).toFloat() }, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.netdiag_port_scan_status, scan.checked, scan.total, scan.open.size), style = MaterialTheme.typography.labelMedium)
            }
            if (open.isNotEmpty()) {
                ListGroup {
                    open.forEach { p ->
                        item { shape ->
                            ActionRow(
                                title = p.toString(),
                                supportingText = portService(p),
                                icon = Icons.Rounded.SettingsEthernet,
                                shape = shape,
                                showChevron = false,
                                onClick = { onCopy("${host.ip}:$p") },
                            )
                        }
                    }
                }
            } else if (scan != null && !scan.running) {
                Text(stringResource(R.string.netdiag_no_open_ports), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun WolTab(info: NetInfo, prefill: WolDevice?, onPrefillConsumed: () -> Unit, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { WolStore(context) }
    val devices = remember { mutableStateListOf<WolDevice>().apply { addAll(store.load()) } }
    var editing by remember { mutableStateOf<WolDevice?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<WolDevice?>(null) }
    var sending by remember { mutableStateOf<WolDevice?>(null) }
    var sendResult by remember { mutableStateOf<Pair<WolDevice, Boolean>?>(null) }
    val defaultBroadcast = broadcastOf(info.ipv4, info.prefix)
    LaunchedEffect(prefill) {
        if (prefill != null) {
            editing = prefill
            isNew = true
            onPrefillConsumed()
        }
    }
    val pinUnsupported = stringResource(R.string.netdiag_wol_pin_unsupported)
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
                            supportingText = "${d.mac} · ${d.broadcast}:${d.port}" + if (d.password.isNotBlank()) " · SecureOn" else "",
                            icon = Icons.Rounded.PowerSettingsNew,
                            shape = shape,
                            showChevron = false,
                            trailing = {
                                Row {
                                    IconButton(onClick = {
                                        if (!WolShortcutActivity.requestPin(context, d)) scope.launch { snackbar.showSnackbar(pinUnsupported) }
                                    }) { Icon(Icons.Rounded.Shortcut, contentDescription = stringResource(R.string.netdiag_wol_pin)) }
                                    IconButton(onClick = { editing = d; isNew = false }) { Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.netdiag_wol_edit)) }
                                    IconButton(onClick = { deleting = d }) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.netdiag_wol_delete)) }
                                }
                            },
                            onClick = { sending = d },
                        )
                    }
                }
            }
        }
        sendResult?.let { (d, ok) ->
            StatusBanner(
                level = if (ok) StatusLevel.SUCCESS else StatusLevel.WARNING,
                title = if (ok) stringResource(R.string.netdiag_wol_sent, d.name) else stringResource(R.string.netdiag_wol_failed),
                message = if (ok) stringResource(R.string.netdiag_wol_sent_note) else null,
            )
        }
        AbleButtonFlow {
            AbleOutlinedButton(onClick = { editing = WolDevice(name = "", mac = "", broadcast = defaultBroadcast); isNew = true }) {
                Text(stringResource(R.string.netdiag_wol_add))
            }
        }
    }
    sending?.let { d ->
        ConfirmationDialog(
            title = stringResource(R.string.netdiag_wol_send_title, d.name),
            message = stringResource(R.string.netdiag_wol_send_message, d.mac, "${d.broadcast}:${d.port}"),
            confirmLabel = stringResource(R.string.netdiag_wol_send),
            icon = Icons.Rounded.Send,
            onConfirm = {
                sending = null
                scope.launch { sendResult = d to withContext(Dispatchers.IO) { sendMagicPacket(d) } }
            },
            onDismiss = { sending = null },
        )
    }
    deleting?.let { d ->
        ConfirmationDialog(
            title = stringResource(R.string.netdiag_wol_delete_title, d.name),
            message = stringResource(R.string.netdiag_wol_delete_message),
            confirmLabel = stringResource(R.string.netdiag_wol_delete),
            destructive = true,
            icon = Icons.Rounded.Delete,
            onConfirm = {
                devices.removeAll { it.id == d.id }
                store.save(devices)
                WolShortcutActivity.onDeviceChanged(context, d, deleted = true)
                if (sendResult?.first?.id == d.id) sendResult = null
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
    editing?.let { d ->
        WolEditor(
            initial = d,
            isNew = isNew,
            onDismiss = { editing = null },
            onSave = { saved ->
                val idx = devices.indexOfFirst { it.id == d.id && !isNew }
                val withId = if (isNew) saved.copy(id = uniqueId(saved, devices)) else saved.copy(id = d.id)
                if (idx >= 0) devices[idx] = withId else devices += withId
                store.save(devices)
                if (!isNew) WolShortcutActivity.onDeviceChanged(context, withId, deleted = false)
                editing = null
            },
        )
    }
}

private fun uniqueId(d: WolDevice, existing: List<WolDevice>): String {
    val base = normalizeMac(d.mac) ?: d.mac
    if (existing.none { it.id == base }) return base
    var i = 2
    while (existing.any { it.id == "$base#$i" }) i++
    return "$base#$i"
}

@Composable
private fun WolEditor(initial: WolDevice, isNew: Boolean, onDismiss: () -> Unit, onSave: (WolDevice) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var mac by rememberSaveable { mutableStateOf(initial.mac) }
    var broadcast by rememberSaveable { mutableStateOf(initial.broadcast) }
    var port by rememberSaveable { mutableIntStateOf(initial.port) }
    var password by rememberSaveable { mutableStateOf(initial.password) }
    val macOk = normalizeMac(mac) != null
    val passOk = password.isBlank() || normalizeMac(password) != null
    val bcOk = broadcast.isNotBlank() && !broadcast.contains(' ')
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Lan, contentDescription = null) },
        title = { Text(stringResource(if (isNew) R.string.netdiag_wol_add else R.string.netdiag_wol_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.netdiag_wol_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    mac, { mac = it.trim() },
                    label = { Text(stringResource(R.string.netdiag_wol_mac)) },
                    placeholder = { Text(stringResource(R.string.netdiag_wol_mac_hint)) },
                    isError = mac.isNotEmpty() && !macOk,
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    broadcast, { broadcast = it.trim() },
                    label = { Text(stringResource(R.string.netdiag_wol_broadcast)) },
                    supportingText = { Text(stringResource(R.string.netdiag_wol_broadcast_hint)) },
                    isError = !bcOk, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.netdiag_port), style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    listOf(9, 7).forEach { p -> AbleFilterChip(selected = port == p, onClick = { port = p }, label = { Text("UDP $p") }) }
                }
                OutlinedTextField(
                    password, { password = it.trim() },
                    label = { Text(stringResource(R.string.netdiag_wol_secureon)) },
                    supportingText = { Text(stringResource(R.string.netdiag_wol_secureon_hint)) },
                    isError = !passOk, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            AbleTextButton(enabled = name.isNotBlank() && macOk && passOk && bcOk, onClick = {
                onSave(WolDevice(name = name.trim(), mac = normalizeMac(mac)!!, broadcast = broadcast, port = port, password = normalizeMac(password).orEmpty(), id = initial.id))
            }) { Text(stringResource(R.string.netdiag_wol_save)) }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.netdiag_cancel)) } },
    )
}
