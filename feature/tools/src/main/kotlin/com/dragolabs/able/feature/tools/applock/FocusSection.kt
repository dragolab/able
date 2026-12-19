package com.dragolabs.able.feature.tools.applock

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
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
import com.dragolabs.able.feature.tools.focus.FocusSettings

/** FOC-001/FOC-002: the Focus part of App lock (pause before opening chosen apps, daily limit). */
@Stable
internal class FocusUi(private val settings: FocusSettings) {
    var config by mutableStateOf(settings.read())
        private set
    var usageAccess by mutableStateOf(false)
        internal set
    var editing by mutableStateOf<String?>(null)

    fun reload() { config = settings.read() }
    fun setEnabled(v: Boolean) = settings.setEnabled(v)
    fun setDelay(s: Int) = settings.setDelay(s)
    fun setRule(pkg: String, limit: Int?) = settings.setRule(pkg, limit)
    fun limitOf(pkg: String): Int? = config.rules.firstOrNull { it.packageName == pkg }?.limitMinutes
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
    LifecycleResumeEffect(ui) {
        ui.usageAccess = usageAccessGranted(context)
        onPauseOrDispose { }
    }
    ui.editing?.let { pkg -> LimitDialog(ui, pkg) }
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
            OutlinedButton(
                onClick = {
                    haptics.click()
                    runCatching { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                },
                modifier = Modifier.focusRing(),
            ) { Text(stringResource(R.string.focus_open_usage)) }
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
        }
        SectionHeader(text = stringResource(R.string.focus_delay))
        ListGroup {
            listOf(5, 10, 15).forEach { s ->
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
private fun FocusAppRow(ui: FocusUi, app: LauncherApp, query: String, index: Int, count: Int) {
    val haptics = rememberAbleHaptics()
    val limit = ui.limitOf(app.packageName)
    val chosen = limit != null
    val shape = listGroupItemShape(index, count)
    val enabled = ui.config.enabled
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(shape)
            .toggleable(value = chosen, enabled = enabled, role = Role.Switch) {
                haptics.toggle(it)
                ui.setRule(app.packageName, if (it) 0 else null)
            }
            .focusRing(shape),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = { AppIcon(app.packageName) },
        headlineContent = { Text(highlightMatches(app.label, query)) },
        supportingContent = {
            if (chosen) {
                Text(
                    if (limit == 0) stringResource(R.string.focus_row_pause) else stringResource(R.string.focus_row_limit, limit!!),
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                Text(app.packageName, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (chosen) {
                    TextButton(onClick = { ui.editing = app.packageName }, enabled = enabled) {
                        Text(stringResource(R.string.focus_limit))
                    }
                }
                Switch(checked = chosen, onCheckedChange = null, enabled = enabled)
            }
        },
    )
}

@Composable
private fun LimitDialog(ui: FocusUi, pkg: String) {
    val current = ui.limitOf(pkg) ?: 0
    AlertDialog(
        onDismissRequest = { ui.editing = null },
        icon = { androidx.compose.material3.Icon(Icons.Rounded.HourglassBottom, contentDescription = null) },
        title = { Text(stringResource(R.string.focus_limit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                Text(stringResource(R.string.focus_limit_explain), style = MaterialTheme.typography.bodyMedium)
                ListGroup {
                    listOf(0, 15, 30, 60, 120).forEach { m ->
                        item { shape ->
                            RadioRow(
                                title = if (m == 0) stringResource(R.string.focus_no_limit) else stringResource(R.string.focus_minutes, m),
                                selected = current == m,
                                onSelect = { ui.setRule(pkg, m); ui.editing = null },
                                shape = shape,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { ui.editing = null }) { Text(stringResource(R.string.barcode_close)) } },
    )
}
