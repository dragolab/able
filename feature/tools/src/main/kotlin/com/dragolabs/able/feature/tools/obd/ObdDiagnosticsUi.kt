package com.dragolabs.able.feature.tools.obd

import android.app.SearchManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleFilledTonalButton
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleSingleChoiceToggleGroup
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.InlineLoading
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.MetricTile
import com.dragolabs.able.core.designsystem.component.ScrollableDialogText
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R

@Composable
fun RefreshButton(label: String, busy: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilledTonalButton(onClick = onClick, enabled = !busy) {
            Icon(Icons.Rounded.Refresh, contentDescription = null)
            Text(label, modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        if (busy) InlineLoading()
    }
}

@Composable
fun ColumnScope.DtcScreen(viewModel: ObdViewModel, ui: ObdUiState) {
    LaunchedEffect(Unit) { if (ui.dtcReport == null) viewModel.readDtcs() }
    var detail by rememberSaveable { mutableStateOf<String?>(null) }
    var detailStatus by rememberSaveable { mutableStateOf<Int?>(null) }
    var clearTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = ViewModelBusy(ui)

    RefreshButton(stringResource(R.string.obd_dtc_read), ObdViewModel.BUSY_DTC in ui.busy) { viewModel.readDtcs() }
    val report = ui.dtcReport
    if (report == null) {
        if (ObdViewModel.BUSY_DTC !in ui.busy) EmptyState(title = stringResource(R.string.obd_dtc_not_read))
    } else {
        if (report.errors.isNotEmpty()) {
            StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.obd_dtc_partial), message = report.errors.joinToString { it.name })
        }
        if (report.all.isEmpty()) {
            StatusBanner(level = StatusLevel.SUCCESS, title = stringResource(R.string.obd_dtc_none_title), message = stringResource(R.string.obd_dtc_none_message))
        }
        DtcGroup(stringResource(R.string.obd_dtc_stored), report.stored) { detail = it.code; detailStatus = null }
        DtcGroup(stringResource(R.string.obd_dtc_pending), report.pending) { detail = it.code; detailStatus = null }
        DtcGroup(stringResource(R.string.obd_dtc_permanent), report.permanent) { detail = it.code; detailStatus = null }
        if (report.permanent.isNotEmpty()) {
            Text(stringResource(R.string.obd_dtc_permanent_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    ui.freezeFrame?.let { ff -> FreezeFrameCard(ff) }
    if (ui.freezeFrameRead && ui.freezeFrame == null && report?.stored?.isNotEmpty() == true) {
        Text(stringResource(R.string.obd_ff_none), style = MaterialTheme.typography.bodySmall)
    }

    SectionHeader(stringResource(R.string.obd_dtc_all_ecus))
    val ecus = ui.ecus
    if (ecus == null) {
        Text(stringResource(R.string.obd_dtc_all_ecus_hint), style = MaterialTheme.typography.bodyMedium)
        RefreshButton(stringResource(R.string.obd_ecus_scan), busy.ecus) { viewModel.scanEcus() }
        ui.ecuProgress?.let { (i, n) -> LinearWavyProgressIndicator(progress = { (i + 1f) / n }, modifier = Modifier.fillMaxWidth()) }
    } else if (ecus.isEmpty()) {
        Text(stringResource(R.string.obd_ecus_none), style = MaterialTheme.typography.bodyMedium)
    } else {
        ecus.forEach { ecu ->
            val result = ui.udsDtcs[ecu.responseId]
            val loading = (ObdViewModel.BUSY_UDS + ecu.responseId) in ui.busy
            AbleCard(
                title = ecu.displayName,
                subtitle = ecu.responseId,
                icon = Icons.Rounded.Memory,
                trailing = { if (loading) InlineLoading() },
            ) {
                when (result) {
                    null -> AbleTextButton(onClick = { viewModel.readUdsDtcs(ecu) }, enabled = !loading) { Text(stringResource(R.string.obd_dtc_read)) }
                    is ObdOutcome.Fail -> Text(
                        stringResource(R.string.obd_uds_failed, result.error.name + if (result.error == ElmError.NEGATIVE_RESPONSE) " NRC ${result.raw}" else ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    is ObdOutcome.Ok -> {
                        if (result.value.isEmpty()) {
                            Text(stringResource(R.string.obd_dtc_none_title), style = MaterialTheme.typography.bodyMedium)
                        } else {
                            ListGroup {
                                result.value.forEach { dtc ->
                                    item { shape ->
                                        DtcRow(dtc, shape) { detail = dtc.code; detailStatus = dtc.status }
                                    }
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                            AbleTextButton(onClick = { viewModel.readUdsDtcs(ecu) }) { Text(stringResource(R.string.obd_reread)) }
                            if (result.value.isNotEmpty()) {
                                AbleTextButton(onClick = { clearTarget = ecu.responseId }, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_clear_ecu)) }
                            }
                        }
                    }
                }
            }
        }
    }

    SectionHeader(stringResource(R.string.obd_clear_section))
    Text(stringResource(R.string.obd_clear_explain_short), style = MaterialTheme.typography.bodyMedium)
    AbleOutlinedButton(
        onClick = { clearTarget = OBD_TARGET },
        enabled = ObdViewModel.BUSY_CLEAR !in ui.busy,
        haptic = AbleHaptic.Reject,
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Rounded.DeleteForever, contentDescription = null)
        Text(stringResource(R.string.obd_clear_obd), modifier = Modifier.padding(start = AbleSpacing.xs))
    }

    detail?.let { code -> DtcDetailDialog(code, detailStatus, viewModel, onDismiss = { detail = null }) }
    clearTarget?.let { target ->
        ClearConfirmDialog(
            ecuName = if (target == OBD_TARGET) null else ui.ecus?.firstOrNull { it.responseId == target }?.displayName ?: target,
            onConfirm = {
                clearTarget = null
                if (target == OBD_TARGET) viewModel.clearObdCodes() else ui.ecus?.firstOrNull { it.responseId == target }?.let(viewModel::clearUdsCodes)
            },
            onDismiss = { clearTarget = null },
        )
    }
    ui.snapshot?.let { (code, raw) ->
        AlertDialog(
            onDismissRequest = viewModel::dismissSnapshot,
            title = { Text(stringResource(R.string.obd_snapshot_title, code)) },
            text = { ScrollableDialogText(raw?.let { stringResource(R.string.obd_snapshot_raw, it) } ?: stringResource(R.string.obd_snapshot_none)) },
            confirmButton = { AbleTextButton(onClick = viewModel::dismissSnapshot) { Text(stringResource(R.string.obd_close)) } },
        )
    }
}

private const val OBD_TARGET = "obd"

private data class ViewModelBusy(val ui: ObdUiState) {
    val ecus get() = ObdViewModel.BUSY_ECUS in ui.busy
}

@Composable
private fun DtcGroup(title: String, codes: List<Dtc>, onOpen: (Dtc) -> Unit) {
    if (codes.isEmpty()) return
    SectionHeader("$title (${codes.size})")
    ListGroup {
        codes.forEach { dtc -> item { shape -> DtcRow(dtc, shape) { onOpen(dtc) } } }
    }
}

@Composable
private fun DtcRow(dtc: Dtc, shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit) {
    val info = DtcDescriptions.describe(dtc.baseCode)
    val text = info.description?.text()
        ?: if (!info.generic) stringResource(R.string.obd_dtc_manufacturer) else info.area?.text() ?: stringResource(R.string.obd_dtc_unknown)
    val italian = LocalObdItalian.current
    val status = dtc.status?.let { s -> DtcStatusBit.of(s).filter { it == DtcStatusBit.CONFIRMED || it == DtcStatusBit.PENDING || it == DtcStatusBit.TEST_FAILED }.joinToString { it.label.get(italian) } }
    ActionRow(
        title = dtc.code,
        supportingText = listOfNotNull(text, status?.takeIf { it.isNotEmpty() }).joinToString(" · "),
        icon = if (dtc.kind == DtcKind.PENDING) Icons.Rounded.HourglassEmpty else if (dtc.kind == DtcKind.PERMANENT) Icons.Rounded.Lock else Icons.Rounded.ErrorOutline,
        shape = shape,
        onClick = onClick,
    )
}

@Composable
private fun DtcDetailDialog(code: String, status: Int?, viewModel: ObdViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val info = DtcDescriptions.describe(code.substringBefore('-'))
    val italian = LocalObdItalian.current
    val body = buildString {
        append(info.description?.text() ?: (if (!info.generic) stringResource(R.string.obd_dtc_manufacturer_long) else stringResource(R.string.obd_dtc_unknown)))
        append("\n\n")
        append(stringResource(R.string.obd_dtc_system, info.system.label.text()))
        info.area?.let { append("\n").append(stringResource(R.string.obd_dtc_area, it.text())) }
        append("\n").append(stringResource(if (info.generic) R.string.obd_dtc_generic else R.string.obd_dtc_manufacturer))
        if (code.contains('-')) append("\n").append(stringResource(R.string.obd_dtc_ftb, code.substringAfter('-')))
        status?.let { s ->
            append("\n\n").append(stringResource(R.string.obd_dtc_status, "%02X".format(s)))
            DtcStatusBit.of(s).forEach { append("\n• ").append(it.label.get(italian)) }
        }
        append("\n\n").append(stringResource(R.string.obd_dtc_disclaimer))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(code) },
        text = { ScrollableDialogText(body) },
        confirmButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.obd_close)) } },
        dismissButton = {
            AbleTextButton(onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, "${code.substringBefore('-')} OBD"))
                }
            }) { Text(stringResource(R.string.obd_dtc_search)) }
        },
    )
}

@Composable
private fun ClearConfirmDialog(ecuName: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var ack by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(if (ecuName == null) stringResource(R.string.obd_clear_title) else stringResource(R.string.obd_clear_ecu_title, ecuName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                Text(stringResource(R.string.obd_clear_explain), style = MaterialTheme.typography.bodyMedium)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = ack, onValueChange = { ack = it }, role = Role.Checkbox),
                ) {
                    Checkbox(checked = ack, onCheckedChange = null)
                    Text(stringResource(R.string.obd_clear_ack), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = AbleSpacing.sm))
                }
            }
        },
        confirmButton = {
            AbleTextButton(
                onClick = onConfirm,
                enabled = ack,
                haptic = AbleHaptic.Reject,
                colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.obd_clear_confirm)) }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.obd_cancel)) } },
    )
}

@Composable
private fun FreezeFrameCard(ff: FreezeFrame) {
    AbleCard(
        title = stringResource(R.string.obd_ff_title),
        subtitle = ff.dtc?.let { stringResource(R.string.obd_ff_caused_by, it) },
        style = AbleCardStyle.Tonal,
    ) {
        if (ff.values.isEmpty()) Text(stringResource(R.string.obd_ff_no_values), style = MaterialTheme.typography.bodyMedium)
        ff.values.forEach { (ch, v) -> InfoLine(ch.name.text(), formatValue(v, ch.decimals) + " " + ch.unit) }
    }
}

fun formatValue(v: Double, decimals: Int): String = if (v.isNaN()) "–" else "%.${decimals.coerceIn(0, 4)}f".format(v)

@Composable
fun ColumnScope.ReadinessScreen(viewModel: ObdViewModel, ui: ObdUiState) {
    LaunchedEffect(Unit) { if (!ui.readinessRead) viewModel.readReadiness() }
    var thisCycle by rememberSaveable { mutableStateOf(false) }
    RefreshButton(stringResource(R.string.obd_reread), ObdViewModel.BUSY_READINESS in ui.busy) { viewModel.readReadiness() }
    if (ui.readinessThisCycle != null) {
        AbleSingleChoiceToggleGroup(options = listOf(false, true), selected = thisCycle, onSelect = { thisCycle = it }) { opt ->
            Text(stringResource(if (opt) R.string.obd_readiness_cycle else R.string.obd_readiness_since_clear))
        }
    }
    val r = if (thisCycle) ui.readinessThisCycle else ui.readinessSinceClear
    if (r == null) {
        if (ui.readinessRead) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.obd_readiness_unavailable))
        return
    }
    if (!thisCycle) {
        Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            MetricTile(
                label = stringResource(R.string.obd_mil),
                value = stringResource(if (r.milOn) R.string.obd_mil_on else R.string.obd_mil_off),
                emphasized = r.milOn,
                modifier = Modifier.weight(1f),
            )
            MetricTile(label = stringResource(R.string.obd_dtc_count), value = (r.dtcCount ?: 0).toString(), modifier = Modifier.weight(1f))
        }
    }
    val incomplete = r.incomplete.size
    StatusBanner(
        level = if (incomplete == 0) StatusLevel.SUCCESS else StatusLevel.WARNING,
        title = if (incomplete == 0) stringResource(R.string.obd_readiness_all_ready) else stringResource(R.string.obd_readiness_incomplete, incomplete),
        message = stringResource(if (r.compressionIgnition) R.string.obd_engine_diesel else R.string.obd_engine_spark),
    )
    ListGroup {
        r.monitors.sortedBy { !it.supported }.forEach { m ->
            item { shape ->
                ActionRow(
                    title = m.monitor.label.text(),
                    supportingText = stringResource(
                        when {
                            !m.supported -> R.string.obd_monitor_na
                            m.complete -> R.string.obd_monitor_complete
                            else -> R.string.obd_monitor_incomplete
                        },
                    ),
                    icon = when {
                        !m.supported -> Icons.Rounded.RemoveCircleOutline
                        m.complete -> Icons.Rounded.CheckCircle
                        else -> Icons.Rounded.HourglassEmpty
                    },
                    shape = shape,
                    showChevron = false,
                )
            }
        }
    }
}

@Composable
fun ColumnScope.InfoScreen(viewModel: ObdViewModel, ui: ObdUiState, conn: ObdConnState) {
    LaunchedEffect(Unit) { if (ui.vehicleInfo == null) viewModel.readInfo() }
    val voltage by viewModel.voltage.collectAsStateWithLifecycle()
    RefreshButton(stringResource(R.string.obd_reread), ObdViewModel.BUSY_INFO in ui.busy) { viewModel.readInfo() }
    val info = ui.vehicleInfo
    AbleCard(title = stringResource(R.string.obd_info_vehicle), style = AbleCardStyle.Standard) {
        InfoLine(stringResource(R.string.obd_vin), info?.vin ?: "–")
        info?.vin?.let { vin ->
            Text(VinDecoder.summary(vin, LocalObdItalian.current), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        InfoLine(stringResource(R.string.obd_ecu_names), info?.ecuNames?.joinToString("\n")?.ifEmpty { null } ?: "–")
        InfoLine(stringResource(R.string.obd_cal_ids), info?.calibrationIds?.joinToString("\n")?.ifEmpty { null } ?: "–")
        InfoLine(stringResource(R.string.obd_cvns), info?.cvns?.joinToString("\n")?.ifEmpty { null } ?: "–")
    }
    (conn as? ObdConnState.Connected)?.let { c ->
        AbleCard(title = stringResource(R.string.obd_info_adapter)) {
            InfoLine(stringResource(R.string.obd_adapter), c.description)
            InfoLine(stringResource(R.string.obd_adapter_version), c.report.version ?: "–")
            InfoLine(stringResource(R.string.obd_protocol), c.report.protocol?.label ?: c.report.protocolDescription ?: "–")
            InfoLine(stringResource(R.string.obd_battery), voltage?.let { "%.1f V".format(it) } ?: "–")
            InfoLine(stringResource(R.string.obd_supported_pids), viewModel.supported.collectAsStateWithLifecycle().value.size.toString())
        }
    }
    info?.inUse?.let { iu ->
        AbleCard(title = stringResource(R.string.obd_iptr_title), subtitle = stringResource(R.string.obd_iptr_counts, iu.obdConditions, iu.ignitionCycles)) {
            iu.counters.forEach { c ->
                InfoLine(c.name.text(), "${c.completions} / ${c.conditions}" + (c.ratio?.let { "  (%.2f)".format(it) } ?: ""))
            }
            Text(stringResource(R.string.obd_iptr_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ColumnScope.EcuScreen(viewModel: ObdViewModel, ui: ObdUiState) {
    Text(stringResource(R.string.obd_ecus_intro), style = MaterialTheme.typography.bodyMedium)
    RefreshButton(stringResource(R.string.obd_ecus_scan), ObdViewModel.BUSY_ECUS in ui.busy) { viewModel.scanEcus() }
    ui.ecuProgress?.let { (i, n) -> LinearWavyProgressIndicator(progress = { (i + 1f) / n }, modifier = Modifier.fillMaxWidth()) }
    val ecus = ui.ecus ?: return
    if (ecus.isEmpty()) {
        StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.obd_ecus_none), message = stringResource(R.string.obd_ecus_none_message))
        return
    }
    ecus.forEach { e ->
        AbleCard(title = e.displayName, subtitle = "${e.requestHeader} → ${e.responseId}", icon = Icons.Rounded.Memory) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                StatusPill(stringResource(if (e.answersObd) R.string.obd_ecu_obd else R.string.obd_ecu_uds_only), StatusLevel.INFO)
            }
            e.obdName?.let { InfoLine(stringResource(R.string.obd_ecu_obd_name), it) }
            e.vin?.let { InfoLine(stringResource(R.string.obd_vin), it) }
            e.partNumber?.let { InfoLine(stringResource(R.string.obd_ecu_part), it) }
            e.serial?.let { InfoLine(stringResource(R.string.obd_ecu_serial), it) }
            e.hardwareVersion?.let { InfoLine(stringResource(R.string.obd_ecu_hw), it) }
            e.softwareVersion?.let { InfoLine(stringResource(R.string.obd_ecu_sw), it) }
        }
    }
}

@Composable
fun ColumnScope.Mode06Screen(viewModel: ObdViewModel, ui: ObdUiState) {
    LaunchedEffect(Unit) { if (ui.mode06 == null) viewModel.readMode06() }
    RefreshButton(stringResource(R.string.obd_reread), ObdViewModel.BUSY_MODE06 in ui.busy) { viewModel.readMode06() }
    val list = ui.mode06 ?: return
    if (list.isEmpty()) {
        StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.obd_mode06_none), message = stringResource(R.string.obd_mode06_none_message))
        return
    }
    val failed = list.count { !it.passed }
    StatusBanner(
        level = if (failed == 0) StatusLevel.SUCCESS else StatusLevel.WARNING,
        title = if (failed == 0) stringResource(R.string.obd_mode06_all_pass, list.size) else stringResource(R.string.obd_mode06_failed, failed, list.size),
    )
    list.groupBy { it.mid }.forEach { (mid, results) ->
        AbleCard(title = ObdMode06.midName(mid).text(), subtitle = "OBDMID $%02X".format(mid)) {
            results.forEach { r ->
                val unit = if (r.scaled) r.unit else stringResource(R.string.obd_mode06_raw)
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                        Text(ObdMode06.tidName(r.tid).text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        StatusPill(stringResource(if (r.passed) R.string.obd_pass else R.string.obd_fail), if (r.passed) StatusLevel.SUCCESS else StatusLevel.CRITICAL)
                    }
                    Text(
                        stringResource(R.string.obd_mode06_values, fmt3(r.value), fmt3(r.min), fmt3(r.max), unit),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun fmt3(v: Double) = "%.3f".format(v).trimEnd('0').trimEnd('.', ',')
