package com.dragolabs.able.feature.apps

import com.dragolabs.able.core.designsystem.component.hapticClickable
import com.dragolabs.able.core.designsystem.component.AbleIconButton
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.designsystem.component.AbleSearchField
import com.dragolabs.able.core.designsystem.component.AbleTopLevelScaffold
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.LoadingState
import com.dragolabs.able.core.designsystem.component.MessageState
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.icon
import com.dragolabs.able.core.designsystem.component.listGroupItemShape
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.apps.data.AppInstallState
import com.dragolabs.able.feature.apps.data.UadList
import kotlinx.coroutines.launch

/** Callbacks of the list pane, grouped to keep signatures readable. */
internal class AppsListActions(
    val onOpenSettings: () -> Unit,
    val onQueryChange: (String) -> Unit,
    val onStateFilterChange: (AppStateFilter) -> Unit,
    val onTypeFilterChange: (AppTypeFilter) -> Unit,
    val onProtectedOnlyChange: (Boolean) -> Unit,
    val onToggleList: (UadList) -> Unit,
    val onToggleRemoval: (RemovalFilter) -> Unit,
    val onClearFilters: () -> Unit,
    val onRetry: () -> Unit,
    val onSelect: (String) -> Unit,
)

@Composable
internal fun AppsListPane(
    state: AppsUiState,
    selectedPackage: String?,
    loadIcon: suspend (String) -> ImageBitmap?,
    actions: AppsListActions,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    /** Shown above the search field (the All apps / Background switch). */
    topContent: @Composable () -> Unit = {},
) {
    var showSheet by rememberSaveable { mutableStateOf(false) }
    val loaded = state.catalog is CatalogState.Loaded
    val filters = state.filters
    val scope = rememberCoroutineScope()
    val searchFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Compact header (0.12): once the search field scrolls away it collapses into a search
    // action in the top app bar, which brings the field back and focuses it.
    val searchScrolledAway by remember(listState) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.none { it.key == SEARCH_KEY } && listState.firstVisibleItemIndex > 0 }
    }

    AbleTopLevelScaffold(
        title = stringResource(R.string.apps_title),
        compactHeader = true,
        onOpenSettings = actions.onOpenSettings,
        actions = {
            if (searchScrolledAway) {
                AbleIconButton(
                    onClick = {
                        scope.launch {
                            listState.animateScrollToItem(0)
                            searchFocus.requestFocus()
                            keyboard?.show()
                        }
                    },
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.apps_search_show))
                }
            }
        },
        modifier = modifier,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            // No extra top gap: the view switch sits right under the header, so the first
            // result stays in the top third of the screen (0.12).
            contentPadding = compactListPadding(padding),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.xxs),
        ) {
            item(key = "view_switch", contentType = "view_switch") { topContent() }
            item(key = SEARCH_KEY, contentType = "search") {
                AbleSearchField(
                    query = filters.query,
                    onQueryChange = actions.onQueryChange,
                    placeholder = stringResource(R.string.apps_search_hint_all),
                    clearLabel = stringResource(R.string.apps_search_clear),
                    modifier = Modifier.focusRequester(searchFocus),
                )
            }
            item(key = "filters", contentType = "filters") {
                FilterChipsRow(state, actions, onOpenSheet = { showSheet = true })
            }
            // The count appears only while something narrows the list (search or a filter).
            if (loaded && (!filters.isDefault || filters.query.isNotBlank())) {
                item(key = "count", contentType = "count") {
                    ResultCountRow(state.items.size, state.totalRows, !filters.isDefault, actions.onClearFilters)
                }
            }
            when (state.catalog) {
                CatalogState.Loading -> item(key = "loading") {
                    LoadingState(message = stringResource(R.string.apps_loading))
                }
                CatalogState.Failed -> item(key = "failed") {
                    MessageState(
                        icon = Icons.Rounded.Android,
                        title = stringResource(R.string.apps_load_failed_title),
                        message = stringResource(R.string.apps_load_failed_message),
                        actionLabel = stringResource(R.string.apps_retry),
                        onAction = actions.onRetry,
                    )
                }
                is CatalogState.Loaded -> {
                    if (state.items.isEmpty()) {
                        item(key = "empty") {
                            EmptyState(
                                icon = if (filters.state == AppStateFilter.ABLE_ARCHIVE) Icons.Rounded.Inventory2 else Icons.Rounded.SearchOff,
                                title = stringResource(R.string.apps_empty_title),
                                message = stringResource(R.string.apps_empty_message),
                            )
                        }
                    }
                    val count = state.items.size
                    itemsIndexed(
                        state.items,
                        key = { _, item -> item.packageName },
                        contentType = { _, _ -> "app" },
                    ) { index, item ->
                        AppRow(
                            item = item,
                            selected = item.packageName == selectedPackage,
                            shape = listGroupItemShape(index, count),
                            loadIcon = loadIcon,
                            onClick = actions.onSelect,
                        )
                    }
                }
            }
        }
    }

    if (showSheet) {
        MoreFiltersSheet(filters = filters, actions = actions, onDismiss = { showSheet = false })
    }
}

private const val SEARCH_KEY = "search"

/** [screenContentPadding] without its extra top gap (read on every access, like the original). */
@Composable
private fun compactListPadding(scaffold: PaddingValues): PaddingValues {
    val base = screenContentPadding(scaffold)
    return remember(base, scaffold) {
        object : PaddingValues {
            override fun calculateTopPadding(): Dp = scaffold.calculateTopPadding()
            override fun calculateBottomPadding(): Dp = base.calculateBottomPadding()
            override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = base.calculateLeftPadding(layoutDirection)
            override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = base.calculateRightPadding(layoutDirection)
        }
    }
}

/**
 * Rounded, filled search field. The keyboard opens only on an explicit tap (never on initial or
 * restored focus), and Search closes it.
 */
@Composable
internal fun AppsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String = stringResource(R.string.apps_search_hint_all),
    modifier: Modifier = Modifier,
) {
    AbleSearchField(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = placeholder,
        clearLabel = stringResource(R.string.apps_search_clear),
        modifier = modifier.padding(bottom = AbleSpacing.sm),
    )
}

/**
 * The single filter row (0.12): "State: All ▾" and "Type: All ▾" open menus, "Filters" opens
 * the sheet with Protected, removal level and package list. Scrolls horizontally when the font
 * scale makes it wider than the screen.
 */
@Composable
private fun FilterChipsRow(state: AppsUiState, actions: AppsListActions, onOpenSheet: () -> Unit) {
    val haptics = rememberAbleHaptics()
    val filters = state.filters
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Android archiving only exists on Android 15+; hide the option when nothing is archived.
        val states = AppStateFilter.entries.filter {
            it != AppStateFilter.ARCHIVED_BY_SYSTEM || state.systemArchivedCount > 0 || filters.state == it
        }
        MenuFilterChip(
            label = stringResource(R.string.apps_filter_state_chip, stringResource(filters.state.labelRes())),
            selected = filters.state != AppStateFilter.ALL,
            options = states,
            selectedOption = filters.state,
            optionLabel = { filter ->
                if (filter == AppStateFilter.ABLE_ARCHIVE && state.archiveCount > 0) {
                    stringResource(R.string.apps_state_able_archive_count, state.archiveCount)
                } else {
                    stringResource(filter.labelRes())
                }
            },
            onSelect = { haptics.tick(); actions.onStateFilterChange(it) },
        )
        MenuFilterChip(
            label = stringResource(R.string.apps_filter_type_chip, stringResource(filters.type.labelRes())),
            selected = filters.type != AppTypeFilter.ALL,
            options = AppTypeFilter.entries,
            selectedOption = filters.type,
            optionLabel = { stringResource(it.labelRes()) },
            onSelect = { haptics.tick(); actions.onTypeFilterChange(it) },
        )
        val count = filters.sheetFilterCount + if (filters.protectedOnly) 1 else 0
        FilterChip(
            selected = count > 0,
            onClick = { haptics.click(); onOpenSheet() },
            label = {
                Text(
                    if (count > 0) stringResource(R.string.apps_filters_chip_count, count)
                    else stringResource(R.string.apps_filters_chip),
                )
            },
            leadingIcon = { Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
        )
    }
}

/** Filter chip that opens a single-choice menu; the chip label shows the current choice. */
@Composable
private fun <T> MenuFilterChip(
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

@Composable
private fun ResultCountRow(shown: Int, total: Int, filtered: Boolean, onClear: () -> Unit) {
    val description = stringResource(R.string.apps_results_count_description, shown, total)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(horizontal = AbleSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.apps_results_count, shown, total),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = description },
        )
        if (filtered) {
            AbleTextButton(onClick = onClear) { Text(stringResource(R.string.apps_filters_clear)) }
        }
    }
}

@Composable
private fun MoreFiltersSheet(filters: AppFilters, actions: AppsListActions, onDismiss: () -> Unit) {
    val haptics = rememberAbleHaptics()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(stringResource(R.string.apps_filters_sheet_title), style = MaterialTheme.typography.titleLarge)

            SectionHeader(stringResource(R.string.apps_filters_show))
            FilterChip(
                selected = filters.protectedOnly,
                onClick = { haptics.tick(); actions.onProtectedOnlyChange(!filters.protectedOnly) },
                label = { Text(stringResource(R.string.apps_filter_protected)) },
                leadingIcon = { Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(FilterChipDefaults.IconSize)) },
            )

            SectionHeader(stringResource(R.string.apps_filters_removal))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                RemovalFilter.entries.forEach { removal ->
                    FilterChip(
                        selected = removal in filters.removals,
                        onClick = { haptics.tick(); actions.onToggleRemoval(removal) },
                        label = { Text(stringResource(removal.labelRes())) },
                        leadingIcon = {
                            Icon(
                                removal.level().statusLevel().icon(),
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        },
                    )
                }
            }

            SectionHeader(stringResource(R.string.apps_filters_list))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                UadList.entries.forEach { list ->
                    FilterChip(
                        selected = list in filters.lists,
                        onClick = { haptics.tick(); actions.onToggleList(list) },
                        label = { Text(stringResource(list.labelRes())) },
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = AbleSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm, Alignment.End),
            ) {
                if (filters.sheetFilterCount > 0 || filters.protectedOnly) {
                    AbleTextButton(onClick = {
                        filters.removals.forEach(actions.onToggleRemoval)
                        filters.lists.forEach(actions.onToggleList)
                        if (filters.protectedOnly) actions.onProtectedOnlyChange(false)
                    }) { Text(stringResource(R.string.apps_filters_clear)) }
                }
                AbleTextButton(onClick = onDismiss) { Text(stringResource(R.string.apps_filters_done)) }
            }
        }
    }
}

@Composable
private fun AppRow(
    item: AppListItem,
    selected: Boolean,
    shape: Shape,
    loadIcon: suspend (String) -> ImageBitmap?,
    onClick: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val inactive = item.state != AppInstallState.INSTALLED
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .hapticClickable(onClickLabel = stringResource(R.string.apps_row_open_details)) { onClick(item.packageName) }
            .focusRing(shape),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        ),
        leadingContent = {
            AppIcon(
                item.packageName,
                loadIcon,
                size = 40.dp,
                modifier = if (inactive) Modifier.alpha(0.5f) else Modifier,
            )
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
                // The end of a package name identifies it (…navbar.twobutton), so truncate at the start.
                Text(item.packageName, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                val hasPills = item.removal != null || item.list != null || inactive || item.isProtected || item.inAbleArchive
                if (hasPills) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(AbleSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs),
                    ) {
                        if (item.removal != null) RemovalPill(item.removal)
                        item.list?.let { ListChip(it) }
                        if (inactive) StatePill(item.state)
                        if (item.isProtected) ProtectedPill()
                        if (item.inAbleArchive) ArchivePill()
                    }
                }
            }
        },
    ) {
        Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Lazily loaded app icon with a neutral placeholder when Android cannot provide one. */
@Composable
internal fun AppIcon(
    packageName: String,
    loadIcon: suspend (String) -> ImageBitmap?,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val icon by produceState<ImageBitmap?>(initialValue = null, packageName) { value = loadIcon(packageName) }
    val bitmap = icon
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, modifier = modifier.size(size))
    } else {
        Icon(
            Icons.Rounded.Android,
            contentDescription = null,
            modifier = modifier.size(size),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
