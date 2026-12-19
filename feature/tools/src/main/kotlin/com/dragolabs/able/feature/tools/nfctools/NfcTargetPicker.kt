package com.dragolabs.able.feature.tools.nfctools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.activities.ActivityCatalog
import com.dragolabs.able.feature.tools.activities.LaunchableActivity
import com.dragolabs.able.feature.tools.applock.AppIcon
import com.dragolabs.able.feature.tools.applock.LauncherApp
import com.dragolabs.able.feature.tools.applock.LauncherAppsSource
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import com.dragolabs.able.feature.tools.buttons.ButtonTargets
import com.dragolabs.able.feature.tools.common.ToolsSearchField
import com.dragolabs.able.feature.tools.common.highlightMatches
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/**
 * What an NFC tag runs: the same targets as Shortcuts and gestures (Able actions, camera, apps,
 * activities). With [appsOnly] it picks an app for an Android Application Record.
 */
@Composable
internal fun NfcTargetPicker(
    title: String,
    onPick: (ButtonTarget) -> Unit,
    onDismiss: () -> Unit,
    appsOnly: Boolean = false,
) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(if (appsOnly) 1 else 0) }
    var query by rememberSaveable { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<LauncherApp>?>(null) }
    var activities by remember { mutableStateOf<List<LaunchableActivity>?>(null) }
    LaunchedEffect(tab) {
        if (tab == 1 && apps == null) apps = runCatching { LauncherAppsSource(context).load() }.getOrDefault(emptyList())
        if (tab == 2 && activities == null) {
            activities = runCatching { ActivityCatalog(context).load().flatMap { it.activities } }.getOrDefault(emptyList())
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = AbleSpacing.lg), verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (!appsOnly) {
                SecondaryTabRow(selectedTabIndex = tab) {
                    listOf(R.string.buttons_picker_tab_actions, R.string.buttons_picker_tab_apps, R.string.buttons_picker_tab_activities)
                        .forEachIndexed { index, label ->
                            Tab(selected = tab == index, onClick = { tab = index; query = "" }, text = { Text(stringResource(label)) })
                        }
                }
            }
            if (tab != 0) {
                ToolsSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = stringResource(if (tab == 1) R.string.buttons_picker_search_apps else R.string.buttons_picker_search_activities),
                )
            }
            val q = query.trim()
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                when (tab) {
                    0 -> {
                        item(key = "camera") {
                            PickerRow(
                                title = stringResource(R.string.buttons_target_camera),
                                subtitle = stringResource(R.string.buttons_target_camera_hint),
                                leading = { Icon(Icons.Rounded.CameraAlt, contentDescription = null) },
                                onClick = { onPick(ButtonTarget.Camera) },
                            )
                        }
                        items(ButtonTargets.catalogOptions, key = { it.actionId }) { option ->
                            PickerRow(
                                title = stringResource(option.labelRes),
                                leading = { Icon(option.icon, contentDescription = null) },
                                onClick = { onPick(ButtonTarget.Catalog(option.actionId)) },
                            )
                        }
                    }
                    1 -> {
                        val list = apps
                        if (list == null) {
                            item(key = "loading") { LoadingRow() }
                        } else {
                            items(list.filter { q.isEmpty() || it.label.contains(q, true) || it.packageName.contains(q, true) }, key = { it.packageName }) { app ->
                                PickerRow(
                                    title = app.label,
                                    query = q,
                                    subtitle = app.packageName,
                                    leading = { AppIcon(app.packageName) },
                                    onClick = { onPick(ButtonTarget.App(app.packageName)) },
                                )
                            }
                        }
                    }
                    else -> {
                        val list = activities
                        if (list == null) {
                            item(key = "loading") { LoadingRow() }
                        } else {
                            val filtered = list.filter {
                                q.isEmpty() || it.label.contains(q, true) || it.appLabel.contains(q, true) || it.className.contains(q, true)
                            }
                            items(filtered, key = { it.key }) { activity ->
                                PickerRow(
                                    title = activity.label,
                                    query = q,
                                    subtitle = "${activity.appLabel} · ${activity.shortClassName}",
                                    leading = { AppIcon(activity.packageName) },
                                    onClick = { onPick(ButtonTarget.Activity(activity.packageName, activity.className)) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingRow() {
    Row(Modifier.fillMaxWidth().padding(AbleSpacing.lg), horizontalArrangement = Arrangement.Center) { LoadingIndicator() }
}

@Composable
private fun PickerRow(title: String, leading: @Composable () -> Unit, onClick: () -> Unit, subtitle: String? = null, query: String = "") {
    val shape = MaterialTheme.shapes.medium
    ListItem(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).focusRing(shape),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        leadingContent = leading,
        headlineContent = { Text(highlightMatches(title, query)) },
        supportingContent = subtitle?.let { { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1) } },
    )
}
