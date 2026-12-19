package com.dragolabs.able.feature.tools.tapzones

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.FlowRow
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
import com.dragolabs.able.feature.tools.nfctools.TagActions

@Composable
fun TapZonesRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { TapZoneSettings(context) }
    var enabled by remember { mutableStateOf(settings.enabled) }
    var version by remember { mutableIntStateOf(0) }
    var service by remember { mutableStateOf(false) }
    fun serviceOn() = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().contains(context.packageName)
    LifecycleResumeEffect(Unit) { service = serviceOn(); onPauseOrDispose { } }

    AbleDetailScaffold(title = stringResource(R.string.tools_tapzones_title), onBack = onBack, modifier = modifier) { padding ->
        ReadableWidth {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)), verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
                StatusBanner(level = StatusLevel.INFO, title = stringResource(R.string.tapzones_disclosure_title), message = stringResource(R.string.tapzones_disclosure))
                if (!service) StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.focus_needs_service), actionLabel = stringResource(R.string.focus_open_accessibility),
                    onAction = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) })
                AbleCard(title = stringResource(R.string.tapzones_enable), icon = Icons.Rounded.TouchApp, trailing = {
                    Switch(checked = enabled, onCheckedChange = { enabled = it; settings.enabled = it })
                }) { Text(stringResource(R.string.tapzones_hint)) }
                TapZone.entries.forEach { zone ->
                    AbleCard(title = stringResource(when (zone) { TapZone.LEFT -> R.string.tapzones_left; TapZone.CENTER -> R.string.tapzones_center; TapZone.RIGHT -> R.string.tapzones_right })) {
                        TapGesture.entries.forEach { g ->
                            val current = remember(version) { settings.get(zone, g) }
                            Text(stringResource(when (g) { TapGesture.TAP -> R.string.tapzones_tap; TapGesture.DOUBLE -> R.string.tapzones_double; TapGesture.LONG -> R.string.tapzones_long }))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
                                AbleFilterChip(selected = current == null, onClick = { settings.set(zone, g, null); version++ }, label = { Text(stringResource(R.string.focus_no_limit)) })
                                TagActions.forEach { (id, label) ->
                                    AbleFilterChip(selected = current == id, onClick = { settings.set(zone, g, id); version++ }, label = { Text(stringResource(label)) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
