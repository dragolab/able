package com.dragolabs.able.feature.tools.storage

import com.dragolabs.able.core.data.CapacityMath
import android.content.Context
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.SelectableRow
import com.dragolabs.able.feature.tools.common.SelectionSlot
import com.dragolabs.able.feature.tools.common.highlightMatches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import com.dragolabs.able.core.designsystem.R as DsR

/** One labelled group of filter chips (inside the filters sheet). */
@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) { content() }
    }
}

/** True when the location filter applies (media library only; a picked folder is a location). */
private fun StorageUiState.locationFilterable(): Boolean = source == StorageSource.MediaLibrary

/** Filters kept in the sheet that currently narrow the list (size, age, location). */
private fun StorageUiState.sheetFilterCount(): Int =
    (if (filters.size != SizeThreshold.ANY) 1 else 0) +
        (if (filters.age != AgeThreshold.ANY) 1 else 0) +
        (if (locationFilterable() && filters.location != FileLocation.ALL) 1 else 0)

@Composable
private fun sizeLabel(filters: FileFilters): String = when (filters.size) {
    SizeThreshold.ANY -> stringResource(R.string.storage_size_any)
    else -> stringResource(R.string.tools_storage_size_chip, CapacityMath.formatBytes(filters.minSizeBytes))
}

@Composable
private fun ageLabel(age: AgeThreshold): String = when (val days = age.days) {
    null -> stringResource(R.string.storage_age_any)
    365 -> stringResource(R.string.storage_age_year)
    else -> stringResource(R.string.storage_age_days, days)
}

@Composable
private fun ageChipLabel(age: AgeThreshold): String = when (val days = age.days) {
    null -> stringResource(R.string.storage_age_any)
    365 -> stringResource(R.string.storage_age_chip_year)
    else -> stringResource(R.string.tools_storage_age_chip, days)
}

/**
 * Compact filters of the review list (STO-001, 0.11): one row with a Type menu, a Sort menu and
 * a Filters button (size, age and location in a bottom sheet, with an active-count badge), then
 * the active filters as removable chips.
 */
@Composable
internal fun ReviewFilters(
    state: StorageUiState,
    actions: StorageActions,
    modifier: Modifier = Modifier,
) {
    val filters = state.filters
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var customOpen by rememberSaveable { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TypeMenuChip(filters, actions)
            SortMenuChip(filters, actions)
            FiltersButtonChip(count = state.sheetFilterCount(), onOpen = { sheetOpen = true })
        }
        ActiveFilterChips(state, actions)
    }
    if (sheetOpen) {
        ReviewFiltersSheet(
            state = state,
            actions = actions,
            onCustomSize = { customOpen = true },
            onDismiss = { sheetOpen = false },
        )
    }
    if (customOpen) {
        CustomSizeDialog(
            initialMb = filters.customSizeMb,
            onConfirm = { mb -> customOpen = false; actions.onCustomSize(mb) },
            onDismiss = { customOpen = false },
        )
    }
}

/** Type filter as a menu chip; several types can be checked, so the menu stays open. */
@Composable
private fun TypeMenuChip(filters: FileFilters, actions: StorageActions) {
    var expanded by remember { mutableStateOf(false) }
    val label = when (filters.kinds.size) {
        0 -> stringResource(R.string.storage_filter_type)
        1 -> stringResource(filters.kinds.first().labelRes)
        else -> stringResource(R.string.storage_type_chip_many, filters.kinds.size)
    }
    Box {
        AbleFilterChip(
            selected = filters.kinds.isNotEmpty(),
            onClick = { expanded = true },
            haptic = AbleHaptic.Click,
            label = { Text(label, maxLines = 1) },
            leadingIcon = if (filters.kinds.size == 1) {
                { Icon(filters.kinds.first().icon(), contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) }
            } else {
                null
            },
            trailingIcon = {
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            val all = filters.kinds.isEmpty()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.storage_filter_all_types)) },
                onClick = { expanded = false; actions.onClearKinds() },
                leadingIcon = if (all) {
                    { Icon(Icons.Rounded.Check, contentDescription = null) }
                } else {
                    { Spacer(Modifier.size(24.dp)) }
                },
                modifier = Modifier.semantics { selected = all },
            )
            HorizontalDivider()
            FileKind.entries.forEach { kind ->
                val checked = kind in filters.kinds
                DropdownMenuItem(
                    text = { Text(stringResource(kind.labelRes)) },
                    onClick = { actions.onToggleKind(kind) },
                    leadingIcon = { Icon(kind.icon(), contentDescription = null) },
                    trailingIcon = { Checkbox(checked = checked, onCheckedChange = null) },
                    modifier = Modifier.semantics {
                        role = Role.Checkbox
                        toggleableState = ToggleableState(checked)
                    },
                )
            }
        }
    }
}

@Composable
private fun SortMenuChip(filters: FileFilters, actions: StorageActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AbleFilterChip(
            selected = false,
            onClick = { expanded = true },
            haptic = AbleHaptic.Click,
            label = { Text(stringResource(R.string.storage_sort_chip, stringResource(filters.sort.labelRes)), maxLines = 1) },
            leadingIcon = {
                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
            },
            trailingIcon = {
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FileSort.entries.forEach { sort ->
                val isSelected = sort == filters.sort
                DropdownMenuItem(
                    text = { Text(stringResource(sort.labelRes)) },
                    onClick = { expanded = false; actions.onSortChange(sort) },
                    leadingIcon = if (isSelected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        { Spacer(Modifier.size(24.dp)) }
                    },
                    modifier = Modifier.semantics { selected = isSelected },
                )
            }
        }
    }
}

@Composable
private fun FiltersButtonChip(count: Int, onOpen: () -> Unit) {
    val description = if (count > 0) {
        pluralStringResource(R.plurals.storage_filters_active_cd, count, count)
    } else {
        stringResource(R.string.storage_filters_chip)
    }
    AbleFilterChip(
        selected = count > 0,
        onClick = onOpen,
        haptic = AbleHaptic.Click,
        label = { Text(stringResource(R.string.storage_filters_chip), maxLines = 1) },
        leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
        trailingIcon = if (count > 0) {
            { Badge { Text(count.toString()) } }
        } else {
            null
        },
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            onClick { onOpen(); true }
        },
    )
}

/** The narrowing filters as input chips; tapping one removes it. */
@Composable
private fun ActiveFilterChips(state: StorageUiState, actions: StorageActions) {
    val filters = state.filters
    val chips = buildList {
        filters.kinds.sortedBy { it.ordinal }.forEach { kind ->
            add(ActiveChip(stringResource(kind.labelRes), kind.icon()) { actions.onToggleKind(kind) })
        }
        if (filters.size != SizeThreshold.ANY) {
            add(ActiveChip(sizeLabel(filters), null) { actions.onSizeChange(SizeThreshold.ANY) })
        }
        if (filters.age != AgeThreshold.ANY) {
            add(ActiveChip(ageChipLabel(filters.age), null) { actions.onAgeChange(AgeThreshold.ANY) })
        }
        if (state.locationFilterable() && filters.location != FileLocation.ALL) {
            add(ActiveChip(stringResource(filters.location.labelRes), null) { actions.onLocationChange(FileLocation.ALL) })
        }
    }
    if (chips.isEmpty()) return
    val haptics = rememberAbleHaptics()
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        chips.forEach { chip ->
            val removeDescription = stringResource(R.string.storage_filter_remove_cd, chip.label)
            InputChip(
                selected = false,
                onClick = { haptics.tick(); chip.onRemove() },
                label = { Text(chip.label, maxLines = 1) },
                leadingIcon = chip.icon?.let { icon ->
                    { Icon(icon, contentDescription = null, modifier = Modifier.size(InputChipDefaults.IconSize)) }
                },
                trailingIcon = {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(InputChipDefaults.IconSize))
                },
                modifier = Modifier.semantics(mergeDescendants = true) {
                    contentDescription = removeDescription
                },
            )
        }
    }
}

private class ActiveChip(val label: String, val icon: ImageVector?, val onRemove: () -> Unit)

/** Size (with custom), age and location filters (0.11, same pattern as the Apps list). */
@Composable
private fun ReviewFiltersSheet(
    state: StorageUiState,
    actions: StorageActions,
    onCustomSize: () -> Unit,
    onDismiss: () -> Unit,
) {
    val filters = state.filters
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
        ) {
            Text(stringResource(R.string.storage_filters_sheet_title), style = MaterialTheme.typography.titleLarge)
            FilterGroup(stringResource(R.string.storage_filter_size)) {
                SizeThreshold.entries.forEach { size ->
                    val label = when (size) {
                        SizeThreshold.ANY -> stringResource(R.string.storage_size_any)
                        SizeThreshold.CUSTOM -> if (filters.size == SizeThreshold.CUSTOM) {
                            stringResource(R.string.tools_storage_size_chip, CapacityMath.formatBytes(filters.minSizeBytes))
                        } else {
                            stringResource(R.string.storage_size_custom)
                        }
                        else -> stringResource(R.string.tools_storage_size_chip, CapacityMath.formatBytes(size.bytes))
                    }
                    AbleFilterChip(
                        selected = filters.size == size,
                        onClick = { if (size == SizeThreshold.CUSTOM) onCustomSize() else actions.onSizeChange(size) },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
            FilterGroup(stringResource(R.string.storage_filter_age)) {
                AgeThreshold.entries.forEach { age ->
                    AbleFilterChip(
                        selected = filters.age == age,
                        onClick = { actions.onAgeChange(age) },
                        label = { Text(ageLabel(age), maxLines = 1) },
                    )
                }
            }
            if (state.locationFilterable()) {
                FilterGroup(stringResource(R.string.storage_filter_location)) {
                    FileLocation.entries.forEach { location ->
                        AbleFilterChip(
                            selected = filters.location == location,
                            onClick = { actions.onLocationChange(location) },
                            label = { Text(stringResource(location.labelRes), maxLines = 1) },
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = AbleSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm, Alignment.End),
            ) {
                if (state.sheetFilterCount() > 0) {
                    AbleTextButton(
                        onClick = {
                            actions.onSizeChange(SizeThreshold.ANY)
                            actions.onAgeChange(AgeThreshold.ANY)
                            actions.onLocationChange(FileLocation.ALL)
                        },
                        modifier = Modifier.focusRing(),
                    ) { Text(stringResource(R.string.storage_filters_clear)) }
                }
                AbleTextButton(onClick = onDismiss, modifier = Modifier.focusRing()) {
                    Text(stringResource(R.string.storage_filters_done))
                }
            }
        }
    }
}

@Composable
private fun CustomSizeDialog(initialMb: Long, onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(initialMb.toString()) }
    val value = text.trim().toLongOrNull()?.takeIf { it in 0..FileFilters.MAX_CUSTOM_MB }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.storage_custom_size_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { new -> text = new.filter(Char::isDigit).take(7) },
                label = { Text(stringResource(R.string.storage_custom_size_label)) },
                singleLine = true,
                isError = value == null,
                supportingText = if (value == null) {
                    { Text(stringResource(R.string.storage_custom_size_invalid)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            AbleTextButton(onClick = { value?.let(onConfirm) }, enabled = value != null, modifier = Modifier.focusRing()) {
                Text(stringResource(DsR.string.ds_confirm))
            }
        },
        dismissButton = {
            AbleTextButton(onClick = onDismiss, modifier = Modifier.focusRing()) { Text(stringResource(DsR.string.ds_cancel)) }
        },
    )
}

/** "N files · size" plus Select all; selection count and actions live in the selection bar. */
@Composable
internal fun ReviewResultsHeader(state: StorageUiState, onSelectAll: () -> Unit) {
    if (!state.scanned || state.items.isEmpty()) return
    val visible = state.visibleItems
    val total = CapacityMath.formatBytes(visible.sumOf { it.sizeBytes })
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (visible.size == state.items.size) {
                    stringResource(R.string.tools_storage_results, visible.size, total)
                } else {
                    stringResource(R.string.storage_results_filtered, visible.size, state.items.size, total)
                },
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (state.shownItems.isNotEmpty() && state.selected.size < state.shownItems.size) {
                AbleTextButton(onClick = onSelectAll, modifier = Modifier.focusRing()) { Text(stringResource(R.string.tools_storage_select_all)) }
            }
        }
        if (state.truncated) {
            Text(
                stringResource(R.string.storage_results_truncated, state.items.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ReviewFileRow(
    item: ReviewFile,
    query: String,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val date = if (item.lastModifiedEpochMs > 0) dateFormat.format(Date(item.lastModifiedEpochMs)) else stringResource(R.string.tools_storage_date_unknown)
    val meta = stringResource(R.string.tools_storage_item_meta, CapacityMath.formatBytes(item.sizeBytes), date)
    SelectableRow(
        selected = selected,
        onToggle = onToggle,
        slot = if (enabled) SelectionSlot.CHECKBOX else SelectionSlot.BUSY,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier,
        leading = { FileThumbnail(item) },
        headline = { Text(highlightMatches(item.displayName, query), maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supporting = {
            Text(meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val path = item.relativePath?.trimEnd('/')
            if (!path.isNullOrEmpty()) {
                Text(
                    stringResource(R.string.storage_file_location, stringResource(item.kind.labelRes), path),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    )
}

/** Cached image/video thumbnails, decoded at the row size off the main thread. */
private object ThumbnailCache {
    private val cache = LruCache<String, ImageBitmap>(120)

    fun cached(uri: String): ImageBitmap? = cache.get(uri)

    suspend fun load(context: Context, uri: String, sizePx: Int): ImageBitmap? {
        cache.get(uri)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.loadThumbnail(Uri.parse(uri), Size(sizePx, sizePx), null).asImageBitmap()
            }.getOrNull()?.also { cache.put(uri, it) }
        }
    }
}

/** Thumbnail for images and videos when Android provides one; a type icon otherwise. */
@Composable
private fun FileThumbnail(item: ReviewFile, size: Dp = 48.dp) {
    val context = LocalContext.current.applicationContext
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    val shape = MaterialTheme.shapes.small
    val thumbnail by produceState(initialValue = ThumbnailCache.cached(item.uriString), item.uriString, item.hasThumbnail) {
        if (value == null && item.hasThumbnail) value = ThumbnailCache.load(context, item.uriString, sizePx)
    }
    val bitmap = thumbnail
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(shape),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(item.kind.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun FileKind.icon(): ImageVector = when (this) {
    FileKind.IMAGE -> Icons.Rounded.Image
    FileKind.VIDEO -> Icons.Rounded.Movie
    FileKind.AUDIO -> Icons.Rounded.AudioFile
    FileKind.DOCUMENT -> Icons.Rounded.Description
    FileKind.ARCHIVE -> Icons.Rounded.FolderZip
    FileKind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}
