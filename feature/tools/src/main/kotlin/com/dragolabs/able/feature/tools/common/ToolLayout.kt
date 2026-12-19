package com.dragolabs.able.feature.tools.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleSegmentedButton
import com.dragolabs.able.core.designsystem.component.ExpressiveIcon
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.StatusPill
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/** One option of [ToolTabs]. */
class ToolTab(val label: String, val icon: ImageVector)

/**
 * Segmented switch between the parts of a tool (same look as Apps → All / Background), used
 * when one tool groups related functions (for example Scan / Create / Cards).
 */
@Composable
fun ToolTabs(tabs: List<ToolTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        tabs.forEachIndexed { index, tab ->
            AbleSegmentedButton(
                selected = index == selected,
                onClick = { onSelect(index) },
                shape = SegmentedButtonDefaults.itemShape(index, tabs.size),
                icon = { SegmentedButtonDefaults.Icon(index == selected) { Icon(tab.icon, contentDescription = null) } },
            ) { Text(tab.label, maxLines = 1) }
        }
    }
}

/**
 * Hero summary at the top of a tool (the App lock / Button shortcuts pattern): large expressive
 * icon, title and a status pill, then optional [content] full width underneath.
 */
@Composable
fun ToolHero(
    icon: ImageVector,
    title: String,
    status: String?,
    level: StatusLevel,
    modifier: Modifier = Modifier,
    shape: RoundedPolygon = MaterialShapes.Cookie9Sided,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    AbleCard(style = AbleCardStyle.Hero, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
            ExpressiveIcon(icon = icon, shape = shape, size = 64.dp, iconSize = 32.dp)
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs), modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (status != null) StatusPill(text = status, level = level)
            }
            trailing?.invoke()
        }
        content()
    }
}

/** Secondary text used under rows and cards (body small, on-surface-variant). */
@Composable
fun ToolNote(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(horizontal = AbleSpacing.xs))
}
