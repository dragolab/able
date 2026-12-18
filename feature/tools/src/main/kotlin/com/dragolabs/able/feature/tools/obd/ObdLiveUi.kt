package com.dragolabs.able.feature.tools.obd

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EditOff
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilledTonalButton
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.AbleIconButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R

/** Distinct series colors from the theme (chart, recordings). */
@Composable
fun seriesColors(): List<Color> = listOf(
    MaterialTheme.colorScheme.primary,
    MaterialTheme.colorScheme.tertiary,
    MaterialTheme.colorScheme.error,
    MaterialTheme.colorScheme.secondary,
)

@Composable
fun ColumnScope.LiveScreen(viewModel: ObdViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    val paused by viewModel.paused.collectAsStateWithLifecycle()
    val selection = settings.liveSelection
    var chart by rememberSaveable { mutableStateOf(selection.take(2)) }
    var picking by rememberSaveable { mutableStateOf(false) }

    DisposableEffect(selection) {
        viewModel.setDemand("live", selection.toSet())
        onDispose { viewModel.setDemand("live", emptySet()) }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        AbleFilledTonalButton(onClick = { picking = true }) {
            Icon(Icons.Rounded.Tune, contentDescription = null)
            Text(stringResource(R.string.obd_live_choose), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        AbleFilledTonalButton(onClick = { viewModel.setPaused(!paused) }) {
            Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, contentDescription = null)
            Text(stringResource(if (paused) R.string.obd_resume else R.string.obd_pause), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
        AbleTextButton(onClick = viewModel::resetStats) {
            Icon(Icons.Rounded.RestartAlt, contentDescription = null)
            Text(stringResource(R.string.obd_reset_stats), modifier = Modifier.padding(start = AbleSpacing.xs))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        StatusPill(stringResource(R.string.obd_rate, "%.1f".format(live.cyclesPerSecond)), StatusLevel.INFO)
        if (live.multiPidActive) StatusPill(stringResource(R.string.obd_multi_pid), StatusLevel.SUCCESS)
        if (paused) StatusPill(stringResource(R.string.obd_paused), StatusLevel.WARNING)
    }
    if (selection.isEmpty()) {
        EmptyState(title = stringResource(R.string.obd_live_empty), actionLabel = stringResource(R.string.obd_live_choose), onAction = { picking = true })
    }

    val colors = seriesColors()
    val charted = chart.filter { it in selection }
    if (charted.isNotEmpty()) {
        AbleCard(style = AbleCardStyle.Tonal, title = stringResource(R.string.obd_chart)) {
            LineChart(
                series = charted.mapIndexed { i, id ->
                    val info = ObdManager.channelInfo(id, settings)
                    ChartSeries(live.series[id].orEmpty(), colors[i % colors.size], info?.min ?: 0.0, info?.max ?: 1.0)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                charted.forEachIndexed { i, id ->
                    val info = ObdManager.channelInfo(id, settings)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(colors[i % colors.size], MaterialTheme.shapes.extraSmall))
                        Text(" " + (info?.name?.text() ?: id), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Text(stringResource(R.string.obd_chart_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    selection.forEach { id ->
        val info = ObdManager.channelInfo(id, settings) ?: return@forEach
        val value = live.values[id]
        val stats = live.stats[id]
        val inChart = id in charted
        LiveRow(
            info = info,
            value = value,
            stats = stats,
            unavailable = id in live.unavailable,
            inChart = inChart,
            chartColor = if (inChart) colors[charted.indexOf(id) % colors.size] else null,
            onToggleChart = {
                chart = if (inChart) chart - id else (chart + id).takeLast(4)
            },
        )
    }

    if (picking) {
        ChannelPickerDialog(
            available = ObdManager.availableChannels(),
            selected = selection,
            multi = true,
            onDismiss = { picking = false },
            onConfirm = { ids ->
                picking = false
                viewModel.updateSettings { it.copy(liveSelection = ids) }
            },
        )
    }
}

@Composable
private fun LiveRow(
    info: ChannelInfo,
    value: Double?,
    stats: ChannelStats?,
    unavailable: Boolean,
    inChart: Boolean,
    chartColor: Color?,
    onToggleChart: () -> Unit,
) {
    val valueText = value?.let { formatValue(it, info.decimals) } ?: "–"
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (inChart) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = inChart, onValueChange = { onToggleChart() }, role = Role.Switch)
            .semantics(mergeDescendants = true) { contentDescription = "${info.name.en}: $valueText ${info.unit}" },
    ) {
        Row(Modifier.padding(AbleSpacing.md), verticalAlignment = Alignment.CenterVertically) {
            if (chartColor != null) Box(Modifier.width(4.dp).height(40.dp).background(chartColor, MaterialTheme.shapes.extraSmall))
            Column(Modifier.weight(1f).padding(start = AbleSpacing.sm)) {
                Text(info.name.text(), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val statText = if (unavailable) stringResource(R.string.obd_unavailable)
                else stats?.let { stringResource(R.string.obd_stats, formatValue(it.min, info.decimals), formatValue(it.avg, info.decimals), formatValue(it.max, info.decimals)) }
                    ?: ""
                Text(statText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(valueText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(" " + info.unit, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

data class ChartSeries(val points: List<Float>, val color: Color, val min: Double, val max: Double)

/**
 * Overlaid line chart. Each series is scaled to its own observed range (falling back to the PID
 * range), so curves with different units can be compared by shape.
 */
@Composable
fun LineChart(series: List<ChartSeries>, modifier: Modifier = Modifier, cursor: Float? = null) {
    val grid = MaterialTheme.colorScheme.outlineVariant
    val cursorColor = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        for (i in 0..4) {
            val y = size.height * i / 4f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }
        series.forEach { s ->
            if (s.points.size < 2) return@forEach
            val finite = s.points.filter { it.isFinite() }
            if (finite.isEmpty()) return@forEach
            var lo = finite.min()
            var hi = finite.max()
            if (hi - lo < 1e-6f) { lo = s.min.toFloat(); hi = s.max.toFloat() }
            if (hi - lo < 1e-6f) hi = lo + 1f
            val step = size.width / (s.points.size - 1)
            val path = Path()
            var started = false
            s.points.forEachIndexed { i, v ->
                if (!v.isFinite()) { started = false; return@forEachIndexed }
                val x = i * step
                val y = size.height - ((v - lo) / (hi - lo)) * size.height * 0.9f - size.height * 0.05f
                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
            }
            drawPath(path, s.color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        cursor?.let { c ->
            val x = size.width * c.coerceIn(0f, 1f)
            drawLine(cursorColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.5.dp.toPx())
        }
    }
}

@Composable
fun ChannelPickerDialog(
    available: List<ChannelInfo>,
    selected: List<String>,
    multi: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by remember { mutableStateOf(selected) }
    val italian = LocalObdItalian.current
    val filtered = available.filter { query.isBlank() || it.name.get(italian).contains(query, ignoreCase = true) || it.id.contains(query, ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (multi) R.string.obd_live_choose else R.string.obd_pick_one)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.take(40) },
                    label = { Text(stringResource(R.string.obd_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (available.isEmpty()) Text(stringResource(R.string.obd_no_channels), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(filtered, key = { it.id }) { ch ->
                        val on = ch.id in chosen
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .toggleable(value = on, role = Role.Checkbox, onValueChange = {
                                    chosen = if (!multi) listOf(ch.id) else if (on) chosen - ch.id else chosen + ch.id
                                    if (!multi) onConfirm(chosen)
                                })
                                .padding(vertical = AbleSpacing.xs),
                        ) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Column(Modifier.padding(start = AbleSpacing.sm)) {
                                Text(ch.name.text(), style = MaterialTheme.typography.bodyMedium)
                                Text(ch.id + if (ch.unit.isNotEmpty()) " · ${ch.unit}" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { if (multi) AbleTextButton(onClick = { onConfirm(chosen) }) { Text(stringResource(R.string.obd_done)) } },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.obd_cancel)) } },
    )
}

// region dashboard

@Composable
fun DashboardScreen(viewModel: ObdViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val live by viewModel.live.collectAsStateWithLifecycle()
    var pageIndex by rememberSaveable { mutableStateOf(0) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var hud by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val pages = settings.dashboard.ifEmpty { ObdSettings.DEFAULT_DASHBOARD }
    val page = pages[pageIndex.coerceIn(0, pages.lastIndex)]

    DisposableEffect(page) {
        viewModel.setDemand("dashboard", page.gauges.map { it.channelId }.toSet())
        onDispose { viewModel.setDemand("dashboard", emptySet()) }
    }
    // Keep the screen on while the dashboard is visible (driving use).
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    fun updatePage(transform: (DashPage) -> DashPage) = viewModel.updateSettings { s ->
        val list = s.dashboard.ifEmpty { ObdSettings.DEFAULT_DASHBOARD }.toMutableList()
        val i = pageIndex.coerceIn(0, list.lastIndex)
        list[i] = transform(list[i])
        s.copy(dashboard = list)
    }

    if (hud) {
        BackHandler { hud = false }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            GaugeGrid(page, live, settings, editing = false, hud = true, modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = -1f).safeDrawingPadding().padding(AbleSpacing.lg), onRemove = {}, onStyle = {})
            AbleIconButton(onClick = { hud = false }, modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(AbleSpacing.sm)) {
                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.obd_hud_exit), tint = Color.White)
            }
        }
        return
    }

    val title = stringResource(R.string.obd_section_dashboard)
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        actions = {
            AbleIconButton(onClick = { hud = true }) { Icon(Icons.Rounded.Flip, contentDescription = stringResource(R.string.obd_hud)) }
            AbleIconButton(onClick = { editing = !editing }) {
                Icon(if (editing) Icons.Rounded.EditOff else Icons.Rounded.Edit, contentDescription = stringResource(R.string.obd_dash_edit))
            }
            HelpButton(title = title, text = stringResource(R.string.obd_help_dashboard))
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(screenContentPadding(padding)),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            if (pages.size > 1 || editing) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    pages.forEachIndexed { i, _ ->
                        AbleFilterChip(selected = i == pageIndex, onClick = { pageIndex = i }, label = { Text(stringResource(R.string.obd_dash_page, i + 1)) })
                    }
                    if (editing && pages.size < 6) {
                        AbleFilterChip(selected = false, onClick = {
                            viewModel.updateSettings { it.copy(dashboard = pages + DashPage("${pages.size + 1}", emptyList())) }
                            pageIndex = pages.size
                        }, label = { Text(stringResource(R.string.obd_dash_add_page)) }, leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null) })
                    }
                }
            }
            if (page.gauges.isEmpty()) {
                EmptyState(title = stringResource(R.string.obd_dash_empty), actionLabel = stringResource(R.string.obd_dash_add), onAction = { adding = true })
            }
            GaugeGrid(
                page, live, settings, editing, hud = false,
                modifier = Modifier.fillMaxWidth(),
                onRemove = { idx -> updatePage { p -> p.copy(gauges = p.gauges.filterIndexed { i, _ -> i != idx }) } },
                onStyle = { idx ->
                    updatePage { p ->
                        p.copy(gauges = p.gauges.mapIndexed { i, g -> if (i == idx) g.copy(style = GaugeStyle.entries[(g.style.ordinal + 1) % GaugeStyle.entries.size]) else g })
                    }
                },
            )
            if (editing) {
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                    if (page.gauges.size < 6) {
                        AbleFilledTonalButton(onClick = { adding = true }) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Text(stringResource(R.string.obd_dash_add), modifier = Modifier.padding(start = AbleSpacing.xs))
                        }
                    }
                    if (pages.size > 1) {
                        AbleTextButton(onClick = {
                            viewModel.updateSettings { s -> s.copy(dashboard = s.dashboard.filterIndexed { i, _ -> i != pageIndex }) }
                            pageIndex = 0
                        }, haptic = AbleHaptic.Reject) { Text(stringResource(R.string.obd_dash_remove_page)) }
                    }
                }
            }
        }
    }
    if (adding) {
        ChannelPickerDialog(
            available = ObdManager.availableChannels(),
            selected = emptyList(),
            multi = false,
            onDismiss = { adding = false },
            onConfirm = { ids ->
                adding = false
                ids.firstOrNull()?.let { id -> updatePage { p -> p.copy(gauges = (p.gauges + DashGauge(id)).take(6)) } }
            },
        )
    }
}

@Composable
private fun GaugeGrid(
    page: DashPage,
    live: LiveSnapshot,
    settings: ObdSettings,
    editing: Boolean,
    hud: Boolean,
    modifier: Modifier,
    onRemove: (Int) -> Unit,
    onStyle: (Int) -> Unit,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val columns = when {
        page.gauges.size <= 1 -> 1
        landscape -> minOf(3, page.gauges.size)
        else -> 2
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
        page.gauges.withIndex().chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                row.forEach { (i, g) ->
                    val info = ObdManager.channelInfo(g.channelId, settings)
                    Box(Modifier.weight(1f)) {
                        Gauge(g.style, info, live.values[g.channelId], hud)
                        if (editing) {
                            Row(Modifier.align(Alignment.TopEnd)) {
                                AbleIconButton(onClick = { onStyle(i) }) { Icon(Icons.Rounded.Style, contentDescription = stringResource(R.string.obd_dash_style)) }
                                AbleIconButton(onClick = { onRemove(i) }, haptic = AbleHaptic.Reject) { Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.obd_dash_remove)) }
                            }
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun Gauge(style: GaugeStyle, info: ChannelInfo?, value: Double?, hud: Boolean = false) {
    val name = info?.name?.text() ?: "?"
    val unit = info?.unit.orEmpty()
    val min = info?.min ?: 0.0
    val max = info?.max ?: 100.0
    val text = value?.let { formatValue(it, minOf(info?.decimals ?: 0, 1)) } ?: "–"
    val fraction by animateFloatAsState(
        targetValue = value?.let { ((it - min) / (max - min)).toFloat().coerceIn(0f, 1f) } ?: 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "gauge",
    )
    val fg = if (hud) Color.White else MaterialTheme.colorScheme.onSurface
    val accent = if (hud) Color(0xFF7CFFB2) else MaterialTheme.colorScheme.primary
    val track = if (hud) Color(0xFF333333) else MaterialTheme.colorScheme.surfaceContainerHighest
    val container = if (hud) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh
    Surface(
        color = container,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = "$name: $text $unit" },
    ) {
        when (style) {
            GaugeStyle.ARC -> BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1f).padding(AbleSpacing.sm), contentAlignment = Alignment.Center) {
                val big = (maxWidth.value / 5f).coerceIn(18f, 72f)
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = size.minDimension * 0.085f
                    val inset = stroke / 2f + 2.dp.toPx()
                    val arcSize = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawArc(track, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    if (fraction > 0.001f) drawArc(accent, 135f, 270f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(text, color = fg, fontSize = big.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(unit, color = fg, style = MaterialTheme.typography.titleSmall)
                    Text(name, color = fg.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = AbleSpacing.lg))
                }
            }
            GaugeStyle.DIGITAL -> BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.4f).padding(AbleSpacing.md), contentAlignment = Alignment.Center) {
                val big = (maxWidth.value / 3.6f).coerceIn(24f, 110f)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name, color = fg.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(text, color = accent, fontSize = big.sp, fontWeight = FontWeight.Black, maxLines = 1)
                    Text(unit, color = fg, style = MaterialTheme.typography.titleMedium)
                }
            }
            GaugeStyle.BAR -> Column(Modifier.fillMaxWidth().padding(AbleSpacing.lg), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                Text(name, color = fg.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(text, color = fg, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    Text(" $unit", color = fg, style = MaterialTheme.typography.titleMedium)
                }
                LinearProgressIndicator(progress = { fraction }, color = accent, trackColor = track, modifier = Modifier.fillMaxWidth().height(12.dp))
                Row {
                    Text(formatValue(min, 0), color = fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                    Text(formatValue(max, 0), color = fg.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
// endregion
