package com.dragolabs.able.feature.battery.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.AbleIconButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.battery.R
import com.dragolabs.able.feature.battery.monitor.MonitorItem
import com.dragolabs.able.feature.battery.monitor.MonitorLayout
import com.dragolabs.able.feature.battery.monitor.MonitorSurface

/**
 * "Customize monitor": which readings the live card and the ongoing notification show, and in
 * which order. Every change is saved at once; "Restore defaults" brings back the original set.
 */
@Composable
internal fun MonitorCustomizeSheet(
    layout: MonitorLayout,
    customized: Boolean,
    onChange: (MonitorLayout?) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = AbleSpacing.screenGutter, end = AbleSpacing.screenGutter, bottom = AbleSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        ) {
            Text(
                stringResource(R.string.battery_customize_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            SupportingText(stringResource(R.string.battery_customize_body))
            MonitorSurface.entries.forEach { surface ->
                SurfaceSection(surface, layout, onChange)
            }
            AbleTextButton(
                onClick = { onChange(null) },
                enabled = customized,
                modifier = Modifier.focusRing(),
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.padding(end = AbleSpacing.sm))
                Text(stringResource(R.string.battery_customize_restore))
            }
            SupportingText(stringResource(R.string.battery_accuracy_note))
        }
    }
}

@Composable
private fun SurfaceSection(surface: MonitorSurface, layout: MonitorLayout, onChange: (MonitorLayout?) -> Unit) {
    val shown = layout.items(surface)
    val hidden = MonitorItem.entries.filter { it.allowedOn(surface) && it !in shown }
    SectionTitle(
        stringResource(
            when (surface) {
                MonitorSurface.TILES -> R.string.battery_customize_tiles
                MonitorSurface.TITLE -> R.string.battery_customize_title_line
                MonitorSurface.LINES -> R.string.battery_customize_lines
            },
        ),
        modifier = Modifier.padding(top = AbleSpacing.md),
    )
    SupportingText(
        stringResource(
            when (surface) {
                MonitorSurface.TILES -> R.string.battery_customize_tiles_body
                MonitorSurface.TITLE -> R.string.battery_customize_title_body
                MonitorSurface.LINES -> R.string.battery_customize_lines_body
            },
        ),
    )
    Column {
        shown.forEachIndexed { index, item ->
            ItemRow(
                item = item,
                checked = true,
                onToggle = { onChange(layout.toggle(surface, item)) },
                canMoveUp = index > 0,
                canMoveDown = index < shown.lastIndex,
                onMove = { delta -> onChange(layout.move(surface, item, delta)) },
            )
        }
        hidden.forEach { item ->
            ItemRow(
                item = item,
                checked = false,
                onToggle = { onChange(layout.toggle(surface, item)) },
                canMoveUp = false,
                canMoveDown = false,
                onMove = null,
            )
        }
    }
}

@Composable
private fun ItemRow(
    item: MonitorItem,
    checked: Boolean,
    onToggle: () -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMove: ((Int) -> Unit)?,
) {
    val haptics = rememberAbleHaptics()
    val label = monitorItemLabel(item)
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(shape)
                .toggleable(value = checked, role = Role.Checkbox) { haptics.toggle(it); onToggle() }
                .focusRing(shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = AbleSpacing.sm))
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = AbleSpacing.sm))
        }
        if (onMove != null) {
            AbleIconButton(onClick = { onMove(-1) }, enabled = canMoveUp, modifier = Modifier.focusRing()) {
                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.battery_customize_move_up, label))
            }
            AbleIconButton(onClick = { onMove(1) }, enabled = canMoveDown, modifier = Modifier.focusRing()) {
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.battery_customize_move_down, label))
            }
        }
    }
}

@Composable
internal fun monitorItemLabel(item: MonitorItem): String = stringResource(
    when (item) {
        MonitorItem.LEVEL -> R.string.battery_customize_item_level
        MonitorItem.STATE -> R.string.battery_customize_item_state
        MonitorItem.TEMPERATURE -> R.string.battery_metric_temperature
        MonitorItem.CURRENT -> R.string.battery_customize_item_current
        MonitorItem.TIME_TO_FULL -> R.string.battery_customize_item_time_to_full
        MonitorItem.SCREEN_ON_TODAY -> R.string.battery_screen_on_today
        MonitorItem.SCREEN_OFF_TODAY -> R.string.battery_screen_off_today
        MonitorItem.SCREEN_ON -> R.string.battery_customize_item_screen_on
        MonitorItem.SCREEN_OFF -> R.string.battery_customize_item_screen_off
        MonitorItem.ACTIVE_DRAIN -> R.string.battery_active_drain
        MonitorItem.IDLE_DRAIN -> R.string.battery_idle_drain
        MonitorItem.AWAKE -> R.string.battery_customize_item_awake
        MonitorItem.DEEP_SLEEP -> R.string.battery_customize_item_deep_sleep
        MonitorItem.PROFILE -> R.string.battery_customize_item_profile
    },
)
