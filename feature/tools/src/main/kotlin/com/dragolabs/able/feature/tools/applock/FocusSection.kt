package com.dragolabs.able.feature.tools.applock

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Process
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.listGroupItemShape
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.highlightMatches
import com.dragolabs.able.feature.tools.focus.FocusConfig
import com.dragolabs.able.feature.tools.focus.FocusRule
import com.dragolabs.able.feature.tools.focus.FocusSchedule
import com.dragolabs.able.feature.tools.focus.FocusSection
import com.dragolabs.able.feature.tools.focus.FocusSettings
import com.dragolabs.able.feature.tools.focus.FocusToday
import com.dragolabs.able.feature.tools.focus.FocusUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormatSymbols
import java.util.Calendar

/** FOC-001..FOC-006: the Focus part of App lock. */
@Stable
internal class FocusUi(private val settings: FocusSettings) {
    var config by mutableStateOf(settings.read())
        private set
    var usageAccess by mutableStateOf(false)
        internal set
    var editing by mutableStateOf<String?>(null)
    var removing by mutableStateOf<String?>(null)
    var today by mutableStateOf<Map<String, FocusUsage>>(emptyMap())
        internal set

    fun reload() { config = settings.read() }
    fun setEnabled(v: Boolean) = settings.setEnabled(v)
    fun setDelay(s: Int) = settings.setDelay(s)
    fun setBreathing(v: Boolean) = settings.setBreathing(v)
    fun put(rule: FocusRule) = settings.putRule(rule)
    fun remove(pkg: String) = settings.removeRule(pkg)
    fun ruleOf(pkg: String): FocusRule? = config.rule(pkg)
}

private fun usageAccessGranted(context: Context): Boolean = runCatching {
    context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
}.getOrDefault(false)

@Composable
internal fun rememberFocusUi(): FocusUi {
    val context = LocalContext.current
    val ui = remember { FocusUi(FocusSettings(context)) }
    DisposableEffect(ui) {
        val settings = FocusSettings(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> ui.reload() }
        settings.registerListener(listener)
        onDispose { settings.unregisterListener(listener) }
    }
    var resumed by remember { mutableStateOf(0) }
    LifecycleResumeEffect(ui) {
        ui.usageAccess = usageAccessGranted(context)
        resumed++
        onPauseOrDispose { }
    }
    val chosen = ui.config.rules.map { it.packageName }.toSet()
    LaunchedEffect(chosen, ui.usageAccess, resumed) {
        ui.today = if (ui.usageAccess && chosen.isNotEmpty()) withContext(Dispatchers.IO) { FocusToday.load(context, chosen) } else emptyMap()
    }
    ui.editing?.let { pkg -> RuleSheet(ui, pkg) }
    ui.removing?.let { pkg ->
        ConfirmationDialog(
            title = stringResource(R.string.focus_rule_remove_title, remember(pkg) { appLabel(context, pkg) }),
            message = stringResource(R.string.focus_rule_remove_text),
            confirmLabel = stringResource(R.string.focus_rule_remove),
            onConfirm = { ui.remove(pkg); ui.removing = null },
            onDismiss = { ui.removing = null },
            destructive = true,
            icon = Icons.Rounded.DeleteOutline,
        )
    }
    return ui
}

internal fun LazyListScope.focusItems(
    ui: FocusUi,
    serviceEnabled: Boolean,
    onOpenAccessibility: () -> Unit,
    apps: List<LauncherApp>?,
    query: String,
    header: @Composable () -> Unit,
    loadingOrEmpty: LazyListScope.() -> Unit,
) {
    val config = ui.config
    item(key = "focus_hero") { FocusHero(config, serviceEnabled) }
    item(key = "focus_requirements") { FocusRequirements(ui, serviceEnabled, onOpenAccessibility) }
    item(key = "focus_settings") { FocusSettingsCard(ui) }
    item(key = "focus_today") { FocusTodayCard(ui) }
    item(key = "focus_apps_header") { header() }
    if (apps == null || apps.isEmpty()) {
        loadingOrEmpty()
        return
    }
    val chosen = config.rules.map { it.packageName }.toSet()
    val sorted = apps.sortedByDescending { it.packageName in chosen }
    itemsIndexed(sorted, key = { _, app -> "focus_" + app.packageName }) { index, app ->
        FocusAppRow(ui, app, query, index, sorted.size)
    }
}

@Composable
private fun FocusHero(config: FocusConfig, serviceEnabled: Boolean) {
    val count = config.rules.size
    ToolHero(
        icon = Icons.Rounded.SelfImprovement,
        shape = MaterialShapes.Flower,
        title = stringResource(R.string.focus_hero_title),
        status = stringResource(
            when {
                !config.enabled -> R.string.applock_status_off
                serviceEnabled -> R.string.applock_status_on
                else -> R.string.applock_status_blocked
            },
        ),
        level = when {
            !config.enabled -> StatusLevel.INFO
            serviceEnabled -> StatusLevel.SUCCESS
            else -> StatusLevel.WARNING
        },
    ) {
        Text(
            if (count == 0) stringResource(R.string.focus_hero_none) else pluralStringResource(R.plurals.focus_hero_count, count, count),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun openUsageAccess(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun FocusRequirements(ui: FocusUi, serviceEnabled: Boolean, onOpenAccessibility: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberAbleHaptics()
    val needsUsage = ui.config.rules.any { it.limitMinutes > 0 }
    AbleCard(title = stringResource(R.string.applock_requirements_title), icon = Icons.Rounded.QueryStats, style = AbleCardStyle.Outlined) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            StatusPill(
                text = stringResource(if (serviceEnabled) R.string.applock_service_on else R.string.applock_service_off),
                level = if (serviceEnabled) StatusLevel.SUCCESS else StatusLevel.WARNING,
                modifier = Modifier.weight(1f, fill = false),
            )
            HelpButton(title = stringResource(R.string.focus_help_title), text = stringResource(R.string.focus_help_text))
        }
        if (!serviceEnabled) {
            Button(onClick = { haptics.click(); onOpenAccessibility() }, modifier = Modifier.focusRing()) {
                Text(stringResource(R.string.applock_open_accessibility))
            }
        }
        StatusPill(
            text = stringResource(
                when {
                    ui.usageAccess -> R.string.focus_usage_on
                    needsUsage -> R.string.focus_usage_needed
                    else -> R.string.focus_usage_optional
                },
            ),
            level = when {
                ui.usageAccess -> StatusLevel.SUCCESS
                needsUsage -> StatusLevel.WARNING
                else -> StatusLevel.INFO
            },
        )
        if (!ui.usageAccess && needsUsage) {
            OutlinedButton(onClick = { haptics.click(); openUsageAccess(context) }, modifier = Modifier.focusRing()) {
                Text(stringResource(R.string.focus_open_usage))
            }
        }
    }
}

@Composable
private fun FocusSettingsCard(ui: FocusUi) {
    AbleCard(title = stringResource(R.string.applock_settings_title), icon = Icons.Rounded.Timer, style = AbleCardStyle.Outlined) {
        ListGroup {
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.focus_enable),
                    supportingText = stringResource(R.string.focus_enable_summary),
                    checked = ui.config.enabled,
                    onCheckedChange = ui::setEnabled,
                    icon = Icons.Rounded.SelfImprovement,
                    shape = shape,
                )
            }
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.focus_breathing),
                    supportingText = stringResource(R.string.focus_breathing_summary),
                    checked = ui.config.breathing,
                    onCheckedChange = ui::setBreathing,
                    icon = Icons.Rounded.Air,
                    enabled = ui.config.enabled,
                    shape = shape,
                )
            }
        }
        SectionHeader(text = stringResource(R.string.focus_delay))
        ListGroup {
            FocusSettings.DELAY_CHOICES.forEach { s ->
                item { shape ->
                    RadioRow(
                        title = pluralStringResource(R.plurals.focus_seconds, s, s),
                        selected = ui.config.delaySeconds == s,
                        onSelect = { ui.setDelay(s) },
                        shape = shape,
                    )
                }
            }
        }
    }
}

@Composable
private fun formatDuration(ms: Long): String {
    val minutes = (ms / 60_000).toInt()
    return if (minutes < 60) stringResource(R.string.focus_time_minutes, minutes) else stringResource(R.string.focus_time_hours, minutes / 60, minutes % 60)
}

@Composable
private fun FocusTodayCard(ui: FocusUi) {
    val context = LocalContext.current
    val haptics = rememberAbleHaptics()
    val rules = ui.config.rules
    AbleCard(title = stringResource(R.string.focus_today_title), icon = Icons.Rounded.Today, style = AbleCardStyle.Outlined) {
        when {
            rules.isEmpty() -> Text(
                stringResource(R.string.focus_today_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            !ui.usageAccess -> {
                Text(
                    stringResource(R.string.focus_today_usage_needed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { haptics.click(); openUsageAccess(context) }, modifier = Modifier.focusRing()) {
                    Text(stringResource(R.string.focus_open_usage))
                }
            }
            else -> ListGroup {
                rules.sortedByDescending { ui.today[it.packageName]?.foregroundMs ?: 0L }.forEach { rule ->
                    item { shape ->
                        val usage = ui.today[rule.packageName] ?: FocusUsage(0, 0)
                        ListItem(
                            modifier = Modifier.fillMaxWidth().clip(shape),
                            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            leadingContent = { AppIcon(rule.packageName, size = 32.dp) },
                            headlineContent = { Text(appLabel(context, rule.packageName), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = {
                                Text(
                                    stringResource(
                                        R.string.focus_today_row,
                                        pluralStringResource(R.plurals.focus_opens, usage.opens, usage.opens),
                                        formatDuration(usage.foregroundMs),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun appLabel(context: Context, pkg: String): String = runCatching {
    val pm = context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrDefault(pkg)

@Composable
private fun ruleSummary(rule: FocusRule): String {
    val parts = buildList {
        if (rule.pause) add(stringResource(R.string.focus_row_pause))
        if (rule.limitMinutes > 0) add(stringResource(R.string.focus_row_limit, rule.limitMinutes))
        rule.schedule?.let { add(stringResource(R.string.focus_row_schedule, scheduleText(it))) }
        if (rule.blockSections && FocusSection.forPackage(rule.packageName) != null) add(stringResource(R.string.focus_row_sections))
    }
    return if (parts.isEmpty()) stringResource(R.string.focus_row_nothing) else parts.joinToString(" · ")
}

@Composable
private fun scheduleText(s: FocusSchedule): String {
    val context = LocalContext.current
    val names = DateFormatSymbols.getInstance().shortWeekdays
    val days = (1..7).filter { s.days and FocusSchedule.dayBit(it) != 0 }.joinToString(" ") { names[it % 7 + 1] }
    return "$days ${timeText(context, s.startMinute)}–${timeText(context, s.endMinute)}"
}

private fun timeText(context: Context, minute: Int): String {
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60) }
    return DateFormat.getTimeFormat(context).format(cal.time)
}

@Composable
private fun FocusAppRow(ui: FocusUi, app: LauncherApp, query: String, index: Int, count: Int) {
    val haptics = rememberAbleHaptics()
    val rule = ui.ruleOf(app.packageName)
    val chosen = rule != null
    val shape = listGroupItemShape(index, count)
    val enabled = ui.config.enabled
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(shape)
            .toggleable(value = chosen, enabled = enabled, role = Role.Switch) {
                haptics.toggle(it)
                when {
                    it -> ui.put(FocusRule(app.packageName))
                    // Only a plain pause is removed at once; configured rules ask first.
                    rule == FocusRule(app.packageName) -> ui.remove(app.packageName)
                    else -> ui.removing = app.packageName
                }
            }
            .focusRing(shape),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = { AppIcon(app.packageName) },
        headlineContent = { Text(highlightMatches(app.label, query), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                if (rule != null) ruleSummary(rule) else stringResource(R.string.focus_row_off),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (chosen) {
                    IconButton(onClick = { haptics.click(); ui.editing = app.packageName }, enabled = enabled, modifier = Modifier.focusRing()) {
                        Icon(Icons.Rounded.Timer, contentDescription = stringResource(R.string.focus_edit_cd, app.label))
                    }
                }
                Switch(checked = chosen, onCheckedChange = null, enabled = enabled)
            }
        },
    )
}

/** Rule editor (FOC-001..FOC-005) for one chosen app. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RuleSheet(ui: FocusUi, pkg: String) {
    val context = LocalContext.current
    val haptics = rememberAbleHaptics()
    val rule = ui.ruleOf(pkg)
    if (rule == null) {
        LaunchedEffect(pkg) { ui.editing = null }
        return
    }
    val label = remember(pkg) { appLabel(context, pkg) }
    val section = FocusSection.forPackage(pkg)
    var confirmRemove by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Boolean?>(null) } // true = start, false = end
    val schedule = rule.schedule ?: FocusSchedule(0, 22 * 60, 7 * 60)
    val scheduleOn = rule.schedule != null
    // Draft kept while the schedule switch is on but no day is chosen yet.
    var draft by remember(pkg) { mutableStateOf(schedule) }
    ModalBottomSheet(onDismissRequest = { ui.editing = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .padding(bottom = AbleSpacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                AppIcon(pkg, size = 48.dp)
                Text(label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            ListGroup {
                item { shape ->
                    SwitchRow(
                        title = stringResource(R.string.focus_rule_pause),
                        supportingText = stringResource(R.string.focus_rule_pause_summary),
                        checked = rule.pause,
                        onCheckedChange = { ui.put(rule.copy(pause = it)) },
                        icon = Icons.Rounded.SelfImprovement,
                        shape = shape,
                    )
                }
                if (section != null) {
                    item { shape ->
                        SwitchRow(
                            title = stringResource(R.string.focus_rule_sections, stringResource(sectionLabel(section))),
                            supportingText = stringResource(R.string.focus_rule_sections_summary),
                            checked = rule.blockSections,
                            onCheckedChange = { ui.put(rule.copy(blockSections = it)) },
                            icon = Icons.Rounded.SmartDisplay,
                            shape = shape,
                        )
                    }
                }
            }
            SectionHeader(text = stringResource(R.string.focus_limit))
            Text(stringResource(R.string.focus_limit_explain), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                listOf(0, 15, 30, 45, 60, 90, 120, 180).forEach { m ->
                    FilterChip(
                        selected = rule.limitMinutes == m,
                        onClick = { haptics.tick(); ui.put(rule.copy(limitMinutes = m)) },
                        label = { Text(if (m == 0) stringResource(R.string.focus_no_limit) else stringResource(R.string.focus_minutes, m)) },
                        leadingIcon = if (m > 0 && rule.limitMinutes == m) { { Icon(Icons.Rounded.HourglassBottom, contentDescription = null) } } else null,
                    )
                }
            }
            ListGroup {
                item { shape ->
                    SwitchRow(
                        title = stringResource(R.string.focus_rule_schedule),
                        supportingText = stringResource(R.string.focus_rule_schedule_summary),
                        checked = scheduleOn,
                        onCheckedChange = { on ->
                            if (on) {
                                val start = if (draft.days == 0) draft.copy(days = FocusSchedule.WORK_DAYS) else draft
                                draft = start
                                ui.put(rule.copy(schedule = start))
                            } else {
                                ui.put(rule.copy(schedule = null))
                            }
                        },
                        icon = Icons.Rounded.EventBusy,
                        shape = shape,
                    )
                }
            }
            if (scheduleOn) {
                val names = remember { DateFormatSymbols.getInstance().shortWeekdays }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                    (1..7).forEach { iso ->
                        val bit = FocusSchedule.dayBit(iso)
                        FilterChip(
                            selected = schedule.days and bit != 0,
                            onClick = {
                                haptics.tick()
                                val next = schedule.copy(days = schedule.days xor bit)
                                draft = next
                                // With no day left the schedule turns off instead of saving an empty one.
                                ui.put(rule.copy(schedule = next.takeIf { it.days != 0 }))
                            },
                            label = { Text(names[iso % 7 + 1]) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { picking = true }, modifier = Modifier.weight(1f).focusRing()) {
                        Text(stringResource(R.string.focus_rule_from, timeText(context, schedule.startMinute)))
                    }
                    OutlinedButton(onClick = { picking = false }, modifier = Modifier.weight(1f).focusRing()) {
                        Text(stringResource(R.string.focus_rule_to, timeText(context, schedule.endMinute)))
                    }
                }
            }
            ListGroup {
                item { shape ->
                    ActionRow(
                        title = stringResource(R.string.focus_rule_remove),
                        icon = Icons.Rounded.DeleteOutline,
                        showChevron = false,
                        shape = shape,
                        onClick = { confirmRemove = true },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { haptics.click(); ui.editing = null }, modifier = Modifier.focusRing()) { Text(stringResource(R.string.focus_rule_done)) }
            }
        }
    }
    picking?.let { start ->
        val initial = if (start) schedule.startMinute else schedule.endMinute
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = DateFormat.is24HourFormat(context))
        AlertDialog(
            onDismissRequest = { picking = null },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    val m = state.hour * 60 + state.minute
                    val next = if (start) schedule.copy(startMinute = m) else schedule.copy(endMinute = m)
                    draft = next
                    ui.put(rule.copy(schedule = next.takeIf { it.isSet }))
                    picking = null
                }) { Text(stringResource(R.string.focus_rule_done)) }
            },
            dismissButton = { TextButton(onClick = { picking = null }) { Text(stringResource(com.dragolabs.able.core.designsystem.R.string.ds_cancel)) } },
        )
    }
    if (confirmRemove) {
        ConfirmationDialog(
            title = stringResource(R.string.focus_rule_remove_title, label),
            message = stringResource(R.string.focus_rule_remove_text),
            confirmLabel = stringResource(R.string.focus_rule_remove),
            onConfirm = {
                confirmRemove = false
                ui.remove(pkg)
                ui.editing = null
            },
            onDismiss = { confirmRemove = false },
            destructive = true,
            icon = Icons.Rounded.DeleteOutline,
        )
    }
}

internal fun sectionLabel(section: FocusSection): Int = when (section) {
    FocusSection.YOUTUBE_SHORTS -> R.string.focus_section_shorts
    FocusSection.INSTAGRAM_REELS -> R.string.focus_section_instagram
    FocusSection.FACEBOOK_REELS -> R.string.focus_section_facebook
    FocusSection.TIKTOK_FEED -> R.string.focus_section_tiktok
}
