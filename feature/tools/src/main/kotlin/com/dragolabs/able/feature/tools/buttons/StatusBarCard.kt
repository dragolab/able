package com.dragolabs.able.feature.tools.buttons

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import kotlin.math.roundToInt

/** Settings writes for the status-bar card (GEST-001/GEST-002). */
class StatusBarActions(
    val onSingleTapChange: (Boolean) -> Unit,
    val onZoneCountChange: (Int) -> Unit,
    val onSplitChange: (Int) -> Unit,
    val onSwipeChange: (BarSwipe) -> Unit,
)

@androidx.annotation.StringRes
internal fun barZoneLabel(zone: Int, count: Int): Int = when {
    count == 1 -> R.string.buttons_bar_zone_whole
    zone == 0 -> R.string.buttons_bar_zone_left
    zone == 1 -> R.string.buttons_bar_zone_center
    else -> R.string.buttons_bar_zone_right
}

@androidx.annotation.StringRes
private fun barTapsLabel(taps: Int): Int = when (taps) {
    1 -> R.string.buttons_bar_g_tap
    2 -> R.string.buttons_bar_g_double
    3 -> R.string.buttons_bar_g_triple
    else -> R.string.buttons_bar_g_long
}

private fun canWriteSettings(context: Context) = runCatching { Settings.System.canWrite(context) }.getOrDefault(false)

/**
 * Status-bar gestures (GEST-001/GEST-002): zone layout, per-zone gestures, single-tap opt-in and
 * the swipe along the bar. Brightness asks for "Modify system settings" only when chosen.
 */
@Composable
internal fun StatusBarCard(
    state: ButtonMapperUiState,
    actions: StatusBarActions,
    onPick: (ButtonGesture) -> Unit,
    onClear: (ButtonGesture) -> Unit,
) {
    val haptics = rememberAbleHaptics()
    val context = LocalContext.current
    val config = state.config
    var confirmSingle by rememberSaveable { mutableStateOf(false) }
    var canWrite by remember { mutableStateOf(canWriteSettings(context)) }
    LifecycleResumeEffect(Unit) {
        canWrite = canWriteSettings(context)
        onPauseOrDispose { }
    }
    AbleCard(
        title = stringResource(R.string.buttons_bar_title),
        icon = Icons.Rounded.TouchApp,
        style = AbleCardStyle.Outlined,
        trailing = { HelpButton(title = stringResource(R.string.buttons_bar_title), text = stringResource(R.string.buttons_bar_help)) },
    ) {
        Text(stringResource(R.string.buttons_bar_layout), style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            listOf(R.string.buttons_bar_zones_1, R.string.buttons_bar_zones_2, R.string.buttons_bar_zones_3).forEachIndexed { i, label ->
                SegmentedButton(
                    selected = config.barZoneCount == i + 1,
                    onClick = { haptics.tick(); actions.onZoneCountChange(i + 1) },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                    enabled = config.enabled,
                    modifier = Modifier.focusRing(),
                ) { Text(stringResource(label)) }
            }
        }
        if (config.barZoneCount > 1) {
            var slider by remember(config.barSplit) { mutableFloatStateOf(config.barSplit.toFloat()) }
            val shown = (slider / 2).roundToInt() * 2
            Text(
                stringResource(if (config.barZoneCount == 3) R.string.buttons_bar_split_center else R.string.buttons_bar_split_left, shown),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = slider,
                onValueChange = { slider = it },
                onValueChangeFinished = { actions.onSplitChange(shown) },
                valueRange = ButtonMapperSettings.MIN_BAR_SPLIT.toFloat()..ButtonMapperSettings.MAX_BAR_SPLIT.toFloat(),
                enabled = config.enabled,
                modifier = Modifier.focusRing(),
            )
        }
        ListGroup {
            item { shape ->
                SwitchRow(
                    title = stringResource(R.string.buttons_bar_single_title),
                    supportingText = stringResource(R.string.buttons_bar_single_summary),
                    checked = config.barSingleTap,
                    onCheckedChange = { on -> if (on) confirmSingle = true else actions.onSingleTapChange(false) },
                    icon = Icons.Rounded.TouchApp,
                    enabled = config.enabled,
                    shape = shape,
                )
            }
        }
        config.barZones.forEach { zone ->
            Text(stringResource(barZoneLabel(zone, config.barZoneCount)), style = MaterialTheme.typography.titleSmall)
            ListGroup {
                listOf(1, 2, 3, 0).filter { it != 1 || config.barSingleTap }.forEach { taps ->
                    val gesture = ButtonGesture.bar(zone, taps) ?: return@forEach
                    item { shape ->
                        val target = config.mappings[gesture]
                        ActionRow(
                            title = stringResource(barTapsLabel(taps)),
                            supportingText = if (target != null) targetLabel(target) else stringResource(R.string.buttons_unassigned),
                            icon = target?.let(ButtonTargets::icon) ?: Icons.Rounded.AddCircleOutline,
                            enabled = config.enabled,
                            shape = shape,
                            trailing = if (target != null) {
                                {
                                    IconButton(onClick = { haptics.reject(); onClear(gesture) }, enabled = config.enabled) {
                                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.buttons_clear_cd, stringResource(barTapsLabel(taps))))
                                    }
                                }
                            } else {
                                null
                            },
                            onClick = { onPick(gesture) },
                        )
                    }
                }
            }
        }
        Text(stringResource(R.string.buttons_bar_swipe_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.buttons_bar_swipe_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ListGroup {
            listOf(
                BarSwipe.NONE to R.string.buttons_bar_swipe_none,
                BarSwipe.BRIGHTNESS to R.string.buttons_bar_swipe_brightness,
                BarSwipe.VOLUME to R.string.buttons_bar_swipe_volume,
            ).forEach { (swipe, label) ->
                item { shape ->
                    RadioRow(
                        title = stringResource(label),
                        selected = config.barSwipe == swipe,
                        onSelect = { if (config.enabled) actions.onSwipeChange(swipe) },
                        shape = shape,
                    )
                }
            }
        }
        if (config.barSwipe == BarSwipe.BRIGHTNESS && !canWrite) {
            StatusBanner(
                level = StatusLevel.WARNING,
                title = stringResource(R.string.buttons_bar_swipe_brightness),
                message = stringResource(R.string.buttons_bar_brightness_needed),
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = {
                        haptics.click()
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    modifier = Modifier.focusRing(),
                ) { Text(stringResource(R.string.buttons_bar_brightness_grant)) }
            }
        }
        if (!config.enabled) {
            Text(
                stringResource(R.string.buttons_enable_first),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (confirmSingle) {
        ConfirmationDialog(
            title = stringResource(R.string.buttons_bar_single_title),
            message = stringResource(R.string.buttons_bar_single_warning),
            confirmLabel = stringResource(R.string.buttons_bar_single_enable),
            onConfirm = { confirmSingle = false; actions.onSingleTapChange(true) },
            onDismiss = { confirmSingle = false },
            icon = Icons.Rounded.Warning,
        )
    }
}
