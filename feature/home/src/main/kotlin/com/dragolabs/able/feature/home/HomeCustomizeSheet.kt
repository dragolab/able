package com.dragolabs.able.feature.home

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.listGroupItemShape
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.core.model.HomeCardConfig
import com.dragolabs.able.core.model.HomeCardType
import com.dragolabs.able.core.model.HomeQuickTools
import com.dragolabs.able.core.model.ToolId
import com.dragolabs.able.core.model.movedTo
import sh.calvin.reorderable.ReorderableCollectionItemScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** User intents of the Customize Home sheet. */
internal class HomeCustomizeActions(
    val onSetVisible: (HomeCardType, Boolean) -> Unit,
    /** Moves a card by one position (-1 up, +1 down): accessibility actions and D-pad buttons. */
    val onMove: (HomeCardType, Int) -> Unit,
    /** Drop after a drag: the card's new position. */
    val onMoveTo: (HomeCardType, Int) -> Unit,
    val onSetQuickTools: (List<ToolId>) -> Unit,
    val onReset: () -> Unit,
)

private const val CARD_PREFIX = "card:"
private const val QUICK_PREFIX = "quick:"

private enum class DragSection { CARDS, QUICK }

/**
 * Home customization (HOME-002): show/hide every card, reorder cards and quick actions by
 * dragging (long press on the row or drag on the handle), choose up to [HomeQuickTools.MAX]
 * quick actions and reset to the default layout. Safety banners are not listed because they
 * cannot be hidden (HOME-003).
 *
 * Drag is never the only way: every row has "Move up/down" accessibility actions (TalkBack,
 * Switch Access, keyboard), and devices without a touchscreen (TV, D-pad) show arrow buttons.
 */
@Composable
internal fun HomeCustomizeSheet(
    cards: List<HomeCardConfig>,
    quickTools: List<ToolId>,
    onDismiss: () -> Unit,
    actions: HomeCustomizeActions,
) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden)
    val haptics = rememberAbleHaptics()
    val noTouch = LocalConfiguration.current.touchscreen == Configuration.TOUCHSCREEN_NOTOUCH

    // Local copies follow the stored order, except while an item is being dragged.
    var localCards by remember { mutableStateOf(cards) }
    var localQuick by remember { mutableStateOf(quickTools) }
    var dragging by remember { mutableStateOf<DragSection?>(null) }
    LaunchedEffect(cards) { if (dragging != DragSection.CARDS) localCards = cards }
    LaunchedEffect(quickTools) { if (dragging != DragSection.QUICK) localQuick = quickTools }
    var showPicker by rememberSaveable { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        when {
            fromKey.startsWith(CARD_PREFIX) && toKey.startsWith(CARD_PREFIX) -> {
                val fromIndex = localCards.indexOfFirst { CARD_PREFIX + it.cardType.name == fromKey }
                val toIndex = localCards.indexOfFirst { CARD_PREFIX + it.cardType.name == toKey }
                if (fromIndex >= 0 && toIndex >= 0) {
                    localCards = localCards.movedTo(fromIndex, toIndex)
                    haptics.tick()
                }
            }
            fromKey.startsWith(QUICK_PREFIX) && toKey.startsWith(QUICK_PREFIX) -> {
                val fromIndex = localQuick.indexOfFirst { QUICK_PREFIX + it.key == fromKey }
                val toIndex = localQuick.indexOfFirst { QUICK_PREFIX + it.key == toKey }
                if (fromIndex >= 0 && toIndex >= 0) {
                    localQuick = localQuick.movedTo(fromIndex, toIndex)
                    haptics.tick()
                }
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier.padding(horizontal = AbleSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        ) {
            Text(stringResource(R.string.home_customize_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.home_customize_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(AbleSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "header_cards") {
                SectionTitle(
                    title = stringResource(R.string.home_customize_cards_header),
                    hint = stringResource(R.string.home_customize_cards_hint),
                )
            }
            itemsIndexed(localCards, key = { _, card -> CARD_PREFIX + card.cardType.name }) { index, card ->
                ReorderableItem(
                    reorderState,
                    key = CARD_PREFIX + card.cardType.name,
                    // A card is never a drop target while a quick action is dragged, and vice versa.
                    enabled = dragging != DragSection.QUICK,
                ) { isDragging ->
                    CardRow(
                        card = card,
                        index = index,
                        count = localCards.size,
                        isDragging = isDragging,
                        showArrows = noTouch,
                        actions = actions,
                        onDragStarted = {
                            dragging = DragSection.CARDS
                            haptics.click()
                        },
                        onDragStopped = {
                            dragging = null
                            val position = localCards.indexOfFirst { it.cardType == card.cardType }
                            if (position >= 0) actions.onMoveTo(card.cardType, position)
                        },
                    )
                }
            }

            item(key = "header_quick") {
                SectionTitle(
                    title = stringResource(R.string.home_customize_quick_header) + " · " +
                        stringResource(R.string.home_customize_quick_count, localQuick.size, HomeQuickTools.MAX),
                    hint = stringResource(R.string.home_customize_quick_hint, HomeQuickTools.MAX),
                    modifier = Modifier.padding(top = AbleSpacing.lg),
                )
            }
            if (localQuick.isEmpty()) {
                item(key = "quick_empty") {
                    Text(
                        stringResource(R.string.home_customize_quick_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = AbleSpacing.sm),
                    )
                }
            }
            itemsIndexed(localQuick, key = { _, tool -> QUICK_PREFIX + tool.key }) { index, tool ->
                ReorderableItem(
                    reorderState,
                    key = QUICK_PREFIX + tool.key,
                    enabled = dragging != DragSection.CARDS,
                ) { isDragging ->
                    QuickToolRow(
                        tool = tool,
                        index = index,
                        count = localQuick.size,
                        isDragging = isDragging,
                        showArrows = noTouch,
                        onMove = { offset ->
                            val updated = localQuick.movedTo(index, index + offset)
                            localQuick = updated
                            actions.onSetQuickTools(updated)
                        },
                        onRemove = {
                            val updated = localQuick - tool
                            localQuick = updated
                            actions.onSetQuickTools(updated)
                        },
                        onDragStarted = {
                            dragging = DragSection.QUICK
                            haptics.click()
                        },
                        onDragStopped = {
                            dragging = null
                            actions.onSetQuickTools(localQuick)
                        },
                    )
                }
            }
            item(key = "quick_add") {
                val full = localQuick.size >= HomeQuickTools.MAX
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = AbleSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs),
                ) {
                    OutlinedButton(onClick = { showPicker = true }, enabled = !full) {
                        Icon(Icons.Rounded.Add, contentDescription = null)
                        Text(
                            stringResource(R.string.home_customize_quick_add),
                            modifier = Modifier.padding(start = AbleSpacing.sm),
                        )
                    }
                    if (full) {
                        Text(
                            stringResource(R.string.home_customize_quick_full, HomeQuickTools.MAX),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "reset") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = AbleSpacing.lg),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(onClick = actions.onReset) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                        Text(
                            stringResource(R.string.home_customize_reset),
                            modifier = Modifier.padding(start = AbleSpacing.sm),
                        )
                    }
                }
            }
        }
    }

    if (showPicker) {
        QuickToolPicker(
            available = ToolId.entries.filterNot { it in localQuick },
            onPick = { tool ->
                showPicker = false
                val updated = HomeQuickTools.add(localQuick, tool)
                localQuick = updated
                actions.onSetQuickTools(updated)
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun SectionTitle(title: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(bottom = AbleSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs),
    ) {
        SectionHeader(title)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Visual container of a reorderable row: grouped shape at rest, lifted card while dragged. */
@Composable
private fun ReorderableRowSurface(
    index: Int,
    count: Int,
    isDragging: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val shape: Shape = if (isDragging) MaterialTheme.shapes.medium else listGroupItemShape(index, count)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow,
        shadowElevation = if (isDragging) 6.dp else 0.dp,
        tonalElevation = if (isDragging) 2.dp else 0.dp,
    ) {
        content()
    }
}

/**
 * The handle drags at once; the whole row also drags after a long press. It is a touch target
 * only: screen readers use the row's "Move up/down" actions instead.
 */
@Composable
private fun ReorderableCollectionItemScope.DragHandle(
    onDragStarted: () -> Unit,
    onDragStopped: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .draggableHandle(onDragStarted = { onDragStarted() }, onDragStopped = onDragStopped),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.DragIndicator, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun moveActions(
    title: String,
    index: Int,
    count: Int,
    onMove: (Int) -> Unit,
): List<CustomAccessibilityAction> {
    val moveUp = stringResource(R.string.home_customize_move_up, title)
    val moveDown = stringResource(R.string.home_customize_move_down, title)
    return buildList {
        if (index > 0) add(CustomAccessibilityAction(moveUp) { onMove(-1); true })
        if (index < count - 1) add(CustomAccessibilityAction(moveDown) { onMove(1); true })
    }
}

@Composable
private fun ArrowButtons(title: String, index: Int, count: Int, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0, modifier = Modifier.focusRing(CircleShape)) {
        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.home_customize_move_up, title))
    }
    IconButton(onClick = { onMove(1) }, enabled = index < count - 1, modifier = Modifier.focusRing(CircleShape)) {
        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.home_customize_move_down, title))
    }
}

@Composable
private fun ReorderableCollectionItemScope.CardRow(
    card: HomeCardConfig,
    index: Int,
    count: Int,
    isDragging: Boolean,
    showArrows: Boolean,
    actions: HomeCustomizeActions,
    onDragStarted: () -> Unit,
    onDragStopped: () -> Unit,
) {
    val title = stringResource(card.cardType.titleRes())
    val visibility = stringResource(R.string.home_customize_visible, title)
    val a11yMoves = moveActions(title, index, count) { offset -> actions.onMove(card.cardType, offset) }
    ReorderableRowSurface(
        index = index,
        count = count,
        isDragging = isDragging,
        modifier = Modifier
            .longPressDraggableHandle(onDragStarted = { onDragStarted() }, onDragStopped = onDragStopped)
            .semantics { customActions = a11yMoves },
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!showArrows) {
                        DragHandle(onDragStarted, onDragStopped)
                    }
                    Icon(card.cardType.icon(), contentDescription = null)
                }
            },
            supportingContent = {
                Text(
                    stringResource(
                        if (card.isVisible) R.string.home_customize_state_shown else R.string.home_customize_state_hidden,
                    ) + " · " + stringResource(card.cardType.descriptionRes()),
                )
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showArrows) ArrowButtons(title, index, count) { actions.onMove(card.cardType, it) }
                    Switch(
                        checked = card.isVisible,
                        onCheckedChange = { actions.onSetVisible(card.cardType, it) },
                        modifier = Modifier
                            .focusRing(CircleShape)
                            .semantics { contentDescription = visibility },
                    )
                }
            },
        ) {
            Text(title)
        }
    }
}

@Composable
private fun ReorderableCollectionItemScope.QuickToolRow(
    tool: ToolId,
    index: Int,
    count: Int,
    isDragging: Boolean,
    showArrows: Boolean,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onDragStarted: () -> Unit,
    onDragStopped: () -> Unit,
) {
    val presentation = tool.quickTool()
    val title = stringResource(presentation.labelRes)
    val a11yMoves = moveActions(title, index, count, onMove)
    ReorderableRowSurface(
        index = index,
        count = count,
        isDragging = isDragging,
        modifier = Modifier
            .longPressDraggableHandle(onDragStarted = { onDragStarted() }, onDragStopped = onDragStopped)
            .semantics { customActions = a11yMoves },
    ) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            leadingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!showArrows) {
                        DragHandle(onDragStarted, onDragStopped)
                    }
                    Icon(presentation.icon, contentDescription = null)
                }
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showArrows) ArrowButtons(title, index, count, onMove)
                    IconButton(onClick = onRemove, modifier = Modifier.focusRing(CircleShape)) {
                        Icon(
                            Icons.Rounded.RemoveCircleOutline,
                            contentDescription = stringResource(R.string.home_customize_quick_remove, title),
                        )
                    }
                }
            },
        ) {
            Text(title)
        }
    }
}

@Composable
private fun QuickToolPicker(available: List<ToolId>, onPick: (ToolId) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_customize_quick_picker_title)) },
        text = {
            if (available.isEmpty()) {
                Text(stringResource(R.string.home_customize_quick_picker_none))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(available, key = { it.key }) { tool ->
                        val presentation = tool.quickTool()
                        PickerRow(presentation.icon, stringResource(presentation.labelRes)) { onPick(tool) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            AbleTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun PickerRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .focusRing(MaterialTheme.shapes.medium),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, contentDescription = null) },
    ) {
        Text(label)
    }
}
