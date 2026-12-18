package com.dragolabs.able.feature.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/*
 * Filter controls shared by the All apps and Background views: a menu chip for single-choice
 * filters and a "Filters" chip that opens a bottom sheet with the less common filters.
 */

/** Filter chip that opens a single-choice menu; the chip label shows the current choice. */
@Composable
internal fun <T> MenuFilterChip(
    label: String,
    selected: Boolean,
    options: List<T>,
    selectedOption: T,
    optionLabel: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val haptics = rememberAbleHaptics()
    Box {
        FilterChip(
            selected = selected,
            onClick = { haptics.click(); expanded = true },
            label = { Text(label, maxLines = 1) },
            trailingIcon = {
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize))
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val isSelected = option == selectedOption
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = { expanded = false; onSelect(option) },
                    leadingIcon = if (isSelected) {
                        { Icon(Icons.Rounded.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    modifier = Modifier.semantics { this.selected = isSelected },
                )
            }
        }
    }
}

/** "Filters" chip with the number of active sheet filters; opens the filter sheet. */
@Composable
internal fun FiltersSheetChip(activeCount: Int, onClick: () -> Unit) {
    val haptics = rememberAbleHaptics()
    FilterChip(
        selected = activeCount > 0,
        onClick = { haptics.click(); onClick() },
        label = {
            Text(
                if (activeCount > 0) stringResource(R.string.apps_filters_chip_count, activeCount)
                else stringResource(R.string.apps_filters_chip),
                maxLines = 1,
            )
        },
        leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
    )
}

/**
 * Bottom sheet scaffolding for filters: title, scrollable [content], and Clear (shown when
 * [onClear] is not null) / Done at the end.
 */
@Composable
internal fun FiltersSheet(
    title: String,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = AbleSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm, Alignment.End),
            ) {
                if (onClear != null) {
                    AbleTextButton(onClick = onClear) { Text(stringResource(R.string.apps_filters_clear)) }
                }
                AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.apps_filters_done)) }
            }
        }
    }
}
