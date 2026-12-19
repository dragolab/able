package com.dragolabs.able.feature.tools.focus

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.applock.LauncherApp
import com.dragolabs.able.feature.tools.applock.LauncherAppsSource

private fun serviceOn(context: Context): Boolean =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().contains(context.packageName)

private fun usageOn(context: Context): Boolean =
    context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

@Composable
fun FocusRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { FocusSettings(context) }
    var config by remember { mutableStateOf(settings.read()) }
    var apps by remember { mutableStateOf<List<LauncherApp>>(emptyList()) }
    var service by remember { mutableStateOf(serviceOn(context)) }
    var usage by remember { mutableStateOf(usageOn(context)) }
    LaunchedEffect(Unit) { apps = LauncherAppsSource(context).load() }
    LifecycleResumeEffect(Unit) { service = serviceOn(context); usage = usageOn(context); onPauseOrDispose { } }
    fun reload() { config = settings.read() }

    AbleDetailScaffold(title = stringResource(R.string.tools_focus_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            LazyColumn(contentPadding = screenContentPadding(padding), verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
                        StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.focus_disclosure_title), message = stringResource(R.string.focus_disclosure))
                        if (!service) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.focus_needs_service),
                            actionLabel = stringResource(R.string.focus_open_accessibility),
                            onAction = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                        if (!usage && config.rules.any { it.limitMinutes > 0 }) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.focus_needs_usage),
                            actionLabel = stringResource(R.string.focus_open_usage),
                            onAction = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                        AbleCard(title = stringResource(R.string.focus_enable), icon = Icons.Rounded.SelfImprovement, trailing = {
                            Switch(checked = config.enabled, onCheckedChange = { settings.setEnabled(it); reload() })
                        }) {
                            Text(stringResource(R.string.focus_delay))
                            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                                listOf(5, 10, 15).forEach { s -> AbleFilterChip(selected = config.delaySeconds == s, onClick = { settings.setDelay(s); reload() }, label = { Text("$s s") }) }
                            }
                        }
                        Text(stringResource(R.string.focus_apps), modifier = Modifier.padding(top = AbleSpacing.sm))
                    }
                }
                items(apps, key = { it.packageName }) { app ->
                    val rule = config.rules.firstOrNull { it.packageName == app.packageName }
                    AbleCard(title = app.label, onClick = { settings.setRule(app.packageName, if (rule == null) 0 else null); reload() }) {
                        if (rule != null) {
                            Text(stringResource(R.string.focus_limit))
                            Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                                listOf(0, 15, 30, 60).forEach { m ->
                                    AbleFilterChip(selected = rule.limitMinutes == m, onClick = { settings.setRule(app.packageName, m); reload() },
                                        label = { Text(if (m == 0) stringResource(R.string.focus_no_limit) else "$m min") })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
