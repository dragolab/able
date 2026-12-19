package com.dragolabs.able.feature.tools

import android.content.pm.PackageManager
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.CreditCard
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.WhereToVote
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dragolabs.able.core.capability.DeviceCapabilities
import com.dragolabs.able.core.capability.ShizukuConnectionState
import com.dragolabs.able.core.data.ableViewModelFactory
import com.dragolabs.able.core.designsystem.component.AbleCardCornerRadius
import com.dragolabs.able.core.designsystem.component.AbleSearchField
import com.dragolabs.able.core.designsystem.component.AbleSharedKeys
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.listGroupItemShape
import com.dragolabs.able.core.designsystem.component.AbleTopLevelScaffold
import com.dragolabs.able.core.designsystem.component.ExpressiveIcon
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.AbleSharedBounds
import com.dragolabs.able.core.designsystem.component.scrollToTopOnReselect
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleIconShapes
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.core.model.ToolId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// State
// ---------------------------------------------------------------------------------------------

enum class ToolSection(@StringRes val titleRes: Int) {
    DEVICE(R.string.tools_section_device),
    NETWORK(R.string.tools_section_network),
    FILES_AND_APPS(R.string.tools_section_files_apps),
    MEASURE(R.string.tools_section_measure),
    ADVANCED(R.string.tools_section_advanced),
    // Last, after Advanced (owner request for 0.11).
    VEHICLE(R.string.tools_section_vehicle),
}

/** One hub entry. [unavailableReason] is non-null when the device cannot run the tool. */
@Immutable
data class ToolEntry(
    val id: ToolId,
    val section: ToolSection,
    @StringRes val unavailableReason: Int? = null,
    @StringRes val hintRes: Int? = null,
) {
    val available: Boolean get() = unavailableReason == null
}

@Immutable
data class ToolsUiState(val entries: List<ToolEntry> = emptyList())

/** Pure mapping from device capabilities to hub entries, kept separate for unit testing. */
internal fun buildToolEntries(
    device: DeviceCapabilities,
    hasLocation: Boolean,
    shizuku: ShizukuConnectionState,
): List<ToolEntry> {
    val privilegedHint = if (shizuku == ShizukuConnectionState.READY) R.string.tools_hint_direct else R.string.tools_hint_settings
    return listOf(
        ToolEntry(ToolId.TORCH, ToolSection.DEVICE, if (device.hasFlashTorch) null else R.string.tools_reason_no_flash, R.string.tools_hint_torch),
        ToolEntry(ToolId.SCREEN_LOCK, ToolSection.DEVICE, hintRes = R.string.tools_hint_lock),
        ToolEntry(ToolId.SYSTEM_TOGGLES, ToolSection.DEVICE, hintRes = privilegedHint),
        ToolEntry(ToolId.BUTTON_MAPPER, ToolSection.DEVICE, hintRes = R.string.tools_hint_buttons),
        // Network (owner request 2026-11-24): connection tools together; Private DNS left System toggles.
        ToolEntry(ToolId.SPEEDTEST, ToolSection.NETWORK, hintRes = R.string.tools_speedtest_summary),
        ToolEntry(ToolId.HOTSPOT, ToolSection.NETWORK, hintRes = R.string.tools_hint_hotspot),
        ToolEntry(ToolId.PRIVATE_DNS, ToolSection.NETWORK, hintRes = R.string.tools_hint_privatedns),
        ToolEntry(ToolId.DOWNDETECTOR, ToolSection.NETWORK, hintRes = R.string.tools_downdetector_summary),
        ToolEntry(ToolId.APP_LOCK, ToolSection.ADVANCED, hintRes = R.string.tools_hint_applock),
        ToolEntry(ToolId.SHELL, ToolSection.ADVANCED, hintRes = R.string.tools_hint_shell),
        ToolEntry(ToolId.STORAGE, ToolSection.FILES_AND_APPS, hintRes = R.string.tools_hint_storage),
        ToolEntry(ToolId.MEMORY, ToolSection.FILES_AND_APPS, hintRes = R.string.tools_hint_memory),
        ToolEntry(ToolId.SHORTCUT_MAKER, ToolSection.FILES_AND_APPS, hintRes = R.string.tools_hint_shortcuts),
        ToolEntry(ToolId.ACTIVITY_LAUNCHER, ToolSection.FILES_AND_APPS, hintRes = R.string.tools_hint_activities),
        ToolEntry(ToolId.GPS, ToolSection.MEASURE, if (hasLocation) null else R.string.tools_reason_no_location, R.string.tools_hint_gps),
        // Fake GPS sits next to the coordinate catalog: both are GPS tools (owner request 2026-11-23).
        ToolEntry(ToolId.FAKE_GPS, ToolSection.MEASURE, hintRes = R.string.tools_hint_fakegps),
        // Right after Fake GPS (owner request for 0.11).
        ToolEntry(ToolId.FOUNTAINS, ToolSection.MEASURE, hintRes = R.string.tools_fountains_summary),
        ToolEntry(ToolId.LEVEL, ToolSection.MEASURE, if (device.hasAccelerometer) null else R.string.tools_reason_no_accelerometer, R.string.tools_hint_level),
        ToolEntry(ToolId.RULER, ToolSection.MEASURE, if (device.hasTouchscreen) null else R.string.tools_reason_no_touchscreen, R.string.tools_hint_ruler),
        ToolEntry(
            ToolId.COMPASS,
            ToolSection.MEASURE,
            if (device.hasMagnetometer && device.hasAccelerometer) null else R.string.tools_reason_no_magnetometer,
            R.string.tools_hint_compass,
        ),
        // Car diagnostics (OBD-001…012, ADR-057), owner request 2026-12-18.
        ToolEntry(ToolId.WALLET, ToolSection.FILES_AND_APPS, unavailableReason = null, hintRes = R.string.tools_wallet_summary),
        ToolEntry(ToolId.WAKE_ON_LAN, ToolSection.NETWORK, unavailableReason = null, hintRes = R.string.tools_wol_summary),
        ToolEntry(ToolId.NFC_NOTE, ToolSection.DEVICE, unavailableReason = null, hintRes = R.string.tools_nfcnote_summary),
        ToolEntry(ToolId.NETDIAG, ToolSection.NETWORK, unavailableReason = null, hintRes = R.string.tools_netdiag_summary),
        ToolEntry(ToolId.BARCODE, ToolSection.DEVICE, unavailableReason = null, hintRes = R.string.tools_barcode_summary),
        ToolEntry(ToolId.NFC_TOOLS, ToolSection.DEVICE, unavailableReason = null, hintRes = R.string.tools_nfctools_summary),
        ToolEntry(ToolId.GPS_TRACKS, ToolSection.MEASURE, unavailableReason = null, hintRes = R.string.tools_gpstracks_summary),
        ToolEntry(ToolId.FOCUS, ToolSection.ADVANCED, unavailableReason = null, hintRes = R.string.tools_focus_summary),
        ToolEntry(ToolId.TAP_ZONES, ToolSection.ADVANCED, unavailableReason = null, hintRes = R.string.tools_tapzones_summary),
        ToolEntry(ToolId.OBD, ToolSection.VEHICLE, hintRes = R.string.tools_obd_summary),
    )
}

class ToolsViewModel(
    device: DeviceCapabilities,
    hasLocation: Boolean,
    shizukuState: StateFlow<ShizukuConnectionState>,
) : ViewModel() {
    val uiState: StateFlow<ToolsUiState> = shizukuState
        .map { ToolsUiState(buildToolEntries(device, hasLocation, it)) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ToolsUiState(buildToolEntries(device, hasLocation, shizukuState.value)),
        )
}

// ---------------------------------------------------------------------------------------------
// Route + screen
// ---------------------------------------------------------------------------------------------

@Composable
fun ToolsRoute(
    onOpenSettings: () -> Unit,
    onOpenTool: (ToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ToolsViewModel = viewModel(
        factory = ableViewModelFactory { container ->
            ToolsViewModel(
                device = container.capabilityStatus.device,
                hasLocation = container.appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION),
                shizukuState = container.shizuku.connectionState,
            )
        },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ToolsScreen(state = state, onOpenSettings = onOpenSettings, onOpenTool = onOpenTool, modifier = modifier)
}

@Composable
fun ToolsScreen(
    state: ToolsUiState,
    onOpenSettings: () -> Unit,
    onOpenTool: (ToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Saveable: the hub keeps its scroll position under a tool, so the row it was opened from
    // is composed at the same place when the tool shrinks back into it.
    val gridState = rememberLazyGridState()
    var query by rememberSaveable { mutableStateOf("") }
    // Filter on the localized title and hint, ignoring case and accents ("velocita" finds
    // "Test velocità").
    val visibleEntries = remember(state.entries, query, context) {
        val needle = query.normalizedForFilter()
        if (needle.isEmpty()) {
            state.entries
        } else {
            state.entries.filter { entry ->
                val title = context.getString(entry.id.presentation().labelRes)
                val hint = (entry.unavailableReason ?: entry.hintRes)?.let(context::getString).orEmpty()
                title.normalizedForFilter().contains(needle) || hint.normalizedForFilter().contains(needle)
            }
        }
    }
    AbleTopLevelScaffold(
        title = stringResource(R.string.tools_title),
        subtitle = stringResource(R.string.tools_subtitle),
        onOpenSettings = onOpenSettings,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Dense hub (0.12): 72 dp list rows (icon, title, one-line hint) grouped by section,
            // one column on phones and more columns of rows on wide windows. One row height for
            // the whole hub: the tallest title at the current width and font scale, so rows never
            // differ between sections.
            val available = maxWidth - AbleSpacing.screenGutter * 2
            val columns = ((available + RowSpacing) / (RowMinWidth + RowSpacing)).toInt().coerceAtLeast(1)
            val rowWidth = (available - RowSpacing * (columns - 1)) / columns
            val rowHeight = rememberToolRowHeight(state.entries, rowWidth)
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                // Re-selecting Tools on the hub scrolls back to the top (SHELL-001 re-select).
                modifier = Modifier
                    .fillMaxSize()
                    .scrollToTopOnReselect("tools") { gridState.animateScrollToItem(0) },
                contentPadding = screenContentPadding(padding),
                horizontalArrangement = Arrangement.spacedBy(RowSpacing),
                // Connected rows in one column (2 dp, like ListGroup); spaced rows in a grid.
                verticalArrangement = Arrangement.spacedBy(if (columns == 1) AbleSpacing.xxs else RowSpacing),
            ) {
                item(key = "filter", span = { GridItemSpan(maxLineSpan) }, contentType = "filter") {
                    AbleSearchField(
                        query = query,
                        onQueryChange = { query = it },
                        placeholder = stringResource(R.string.tools_filter_hint),
                        clearLabel = stringResource(R.string.tools_filter_clear),
                        modifier = Modifier.padding(bottom = AbleSpacing.sm),
                    )
                }
                if (visibleEntries.isEmpty()) {
                    item(key = "empty", span = { GridItemSpan(maxLineSpan) }, contentType = "empty") {
                        EmptyState(
                            icon = Icons.Rounded.SearchOff,
                            title = stringResource(R.string.tools_filter_empty_title),
                            message = stringResource(R.string.tools_filter_empty_message),
                            actionLabel = stringResource(R.string.tools_filter_clear),
                            onAction = { query = "" },
                        )
                    }
                }
                ToolSection.entries.forEach { section ->
                    val entries = visibleEntries.filter { it.section == section }
                    if (entries.isEmpty()) return@forEach
                    item(key = "header-${section.name}", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                        SectionHeader(
                            stringResource(section.titleRes),
                            modifier = Modifier.padding(top = AbleSpacing.md, bottom = AbleSpacing.sm, start = AbleSpacing.xs),
                        )
                    }
                    itemsIndexed(entries, key = { _, entry -> entry.id.key }, contentType = { _, _ -> "tool" }) { index, entry ->
                        val presentation = entry.id.presentation()
                        val reason = entry.unavailableReason?.let { stringResource(it) }
                        val shape = if (columns == 1) listGroupItemShape(index, entries.size) else MaterialTheme.shapes.large
                        // App-open transform into the tool screen (same key as ToolDetailRoute).
                        AbleSharedBounds(
                            key = if (entry.available) AbleSharedKeys.tool(AbleSharedKeys.ORIGIN_TOOLS, entry.id.key) else null,
                            containerColor = toolRowContainer(enabled = true),
                            // Corner the transform starts from: close to the row's own corners.
                            cornerRadius = when {
                                columns > 1 -> AbleCardCornerRadius
                                entries.size == 1 -> ConnectedOuterCorner
                                index == 0 || index == entries.lastIndex -> ConnectedEndCorner
                                else -> ConnectedInnerCorner
                            },
                        ) {
                            ToolHubRow(
                                icon = presentation.icon,
                                label = stringResource(presentation.labelRes),
                                iconShape = section.iconShape(),
                                shape = shape,
                                enabled = entry.available,
                                supportingText = reason ?: entry.hintRes?.let { stringResource(it) },
                                modifier = Modifier.fillMaxWidth().height(rowHeight),
                                onClick = {
                                    if (entry.available) {
                                        onOpenTool(entry.id)
                                    } else if (reason != null) {
                                        // Unavailable tools stay visible but explain why instead of opening.
                                        scope.launch {
                                            snackbarHostState.currentSnackbarData?.dismiss()
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.tools_unavailable_snackbar, context.getString(presentation.labelRes), reason),
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Category shape of the tool icons in [this] section (design system: one shape per category). */
internal fun ToolSection.iconShape(): RoundedPolygon = when (this) {
    ToolSection.DEVICE -> AbleIconShapes.device
    ToolSection.NETWORK -> AbleIconShapes.network
    ToolSection.VEHICLE -> AbleIconShapes.device
    ToolSection.FILES_AND_APPS -> AbleIconShapes.filesAndApps
    ToolSection.MEASURE -> AbleIconShapes.measure
    ToolSection.ADVANCED -> AbleIconShapes.advanced
}

private fun String.normalizedForFilter(): String =
    Normalizer.normalize(trim(), Normalizer.Form.NFD)
        .replace(CombiningMarks, "")
        .lowercase(Locale.ROOT)

private val CombiningMarks = Regex("\\p{Mn}+")

/** Rows narrower than this do not share a line (one column on phones). */
private val RowMinWidth = 320.dp
private val RowSpacing = AbleSpacing.sm
private val RowMinHeight = 72.dp
private val RowHorizontalPadding = AbleSpacing.lg
private val RowVerticalPadding = AbleSpacing.md
private val RowIconSize = 40.dp
private val RowIconGap = AbleSpacing.lg
private const val ROW_TITLE_LINES = 2

@Composable
private fun toolRowContainer(enabled: Boolean) =
    if (enabled) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest

/** Text styles of [ToolHubRow]; [rememberToolRowHeight] measures with the same styles. */
@Composable
private fun rowTitleStyle(): TextStyle = MaterialTheme.typography.titleMedium

@Composable
private fun rowHintStyle(): TextStyle = MaterialTheme.typography.bodyMedium

/**
 * Height of the tallest hub row at [rowWidth]: vertical padding + the tallest title (at most
 * [ROW_TITLE_LINES] lines) + one hint line, and never less than 72 dp. Re-measured when the
 * width, font scale, locale or entries change.
 */
@Composable
private fun rememberToolRowHeight(entries: List<ToolEntry>, rowWidth: Dp): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val titleStyle = rowTitleStyle()
    val hintStyle = rowHintStyle()
    return remember(entries, rowWidth, density, configuration, titleStyle, hintStyle) {
        with(density) {
            val textWidth = (rowWidth - RowHorizontalPadding * 2 - RowIconSize - RowIconGap - ChevronSize).roundToPx().coerceAtLeast(1)
            val constraints = Constraints(maxWidth = textWidth)
            fun height(text: String, style: TextStyle, lines: Int): Int =
                measurer.measure(text, style, maxLines = lines, constraints = constraints).size.height
            val titleHeight = entries.maxOfOrNull { height(context.getString(it.id.presentation().labelRes), titleStyle, ROW_TITLE_LINES) } ?: 0
            val hintHeight = if (entries.any { (it.unavailableReason ?: it.hintRes) != null }) height("Ag", hintStyle, 1) else 0
            maxOf(RowMinHeight, RowVerticalPadding * 2 + titleHeight.toDp() + hintHeight.toDp())
        }
    }
}

private val ChevronSize = 24.dp

/** Approximate corners of connected rows (see listGroupItemShape) for the shared transform. */
private val ConnectedOuterCorner = 24.dp
private val ConnectedEndCorner = 12.dp
private val ConnectedInnerCorner = 6.dp

/**
 * Hub row: category-shaped icon, title and a one-line hint, in a single container (no card in
 * a card). Same colors and haptics as the design-system rows; unavailable tools stay focusable
 * and explain why on tap.
 */
@Composable
private fun ToolHubRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    iconShape: RoundedPolygon,
    shape: Shape,
    enabled: Boolean,
    supportingText: String?,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val content = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.6f)
    val haptics = rememberAbleHaptics()
    Surface(
        onClick = { if (enabled) haptics.click() else haptics.reject(); onClick() },
        modifier = modifier.focusRing(shape),
        shape = shape,
        color = toolRowContainer(enabled),
        contentColor = content,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = RowHorizontalPadding, vertical = RowVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(RowIconGap),
        ) {
            ExpressiveIcon(
                icon = icon,
                shape = iconShape,
                containerColor = if (enabled) scheme.secondaryContainer else scheme.surfaceContainerHighest,
                contentColor = if (enabled) scheme.onSecondaryContainer else content,
                size = RowIconSize,
                iconSize = 22.dp,
            )
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = rowTitleStyle(),
                    maxLines = ROW_TITLE_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                if (supportingText != null) {
                    Text(
                        supportingText,
                        style = rowHintStyle(),
                        color = if (enabled) scheme.onSurfaceVariant else content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(ChevronSize),
            )
        }
    }
}

/** Icon, label and expressive shape for each tool. Shared with the detail dispatcher. */
@Immutable
internal data class ToolPresentation(val icon: ImageVector, @StringRes val labelRes: Int, val shape: RoundedPolygon)

internal fun ToolId.presentation(): ToolPresentation = when (this) {
    ToolId.TORCH -> ToolPresentation(Icons.Rounded.FlashlightOn, R.string.tools_torch_title, MaterialShapes.Sunny)
    ToolId.HOTSPOT -> ToolPresentation(Icons.Rounded.WifiTethering, R.string.tools_hotspot_title, MaterialShapes.Cookie9Sided)
    ToolId.SCREEN_LOCK -> ToolPresentation(Icons.Rounded.Lock, R.string.tools_lock_title, MaterialShapes.Clover4Leaf)
    ToolId.FAKE_GPS -> ToolPresentation(Icons.Rounded.WhereToVote, R.string.tools_fakegps_title, MaterialShapes.Clover4Leaf)
    ToolId.MEMORY -> ToolPresentation(Icons.Rounded.Memory, R.string.tools_memory_title, MaterialShapes.Cookie6Sided)
    ToolId.SHELL -> ToolPresentation(Icons.Rounded.Terminal, R.string.tools_shell_title, MaterialShapes.Square)
    ToolId.APP_LOCK -> ToolPresentation(Icons.Rounded.Fingerprint, R.string.tools_applock_title, MaterialShapes.Clover8Leaf)
    ToolId.BUTTON_MAPPER -> ToolPresentation(Icons.Rounded.SmartButton, R.string.tools_buttons_title, MaterialShapes.Pill)
    ToolId.SYSTEM_TOGGLES -> ToolPresentation(Icons.Rounded.Tune, R.string.tools_toggles_title, MaterialShapes.Cookie7Sided)
    ToolId.STORAGE -> ToolPresentation(Icons.Rounded.FolderOpen, R.string.tools_storage_title, MaterialShapes.Square)
    ToolId.ACTIVITY_LAUNCHER -> ToolPresentation(Icons.Rounded.Apps, R.string.tools_activities_title, MaterialShapes.Pill)
    ToolId.SHORTCUT_MAKER -> ToolPresentation(Icons.Rounded.AddToHomeScreen, R.string.tools_shortcuts_title, MaterialShapes.Ghostish)
    ToolId.GPS -> ToolPresentation(Icons.Rounded.MyLocation, R.string.tools_gps_title, MaterialShapes.Circle)
    ToolId.LEVEL -> ToolPresentation(Icons.Rounded.Balance, R.string.tools_level_title, MaterialShapes.Pentagon)
    ToolId.RULER -> ToolPresentation(Icons.Rounded.Straighten, R.string.tools_ruler_title, MaterialShapes.Slanted)
    ToolId.COMPASS -> ToolPresentation(Icons.Rounded.Explore, R.string.tools_compass_title, MaterialShapes.Cookie12Sided)
    ToolId.WALLET -> ToolPresentation(Icons.Rounded.CreditCard, R.string.tools_wallet_title, MaterialShapes.Cookie9Sided)
    ToolId.WAKE_ON_LAN -> ToolPresentation(Icons.Rounded.PowerSettingsNew, R.string.tools_wol_title, MaterialShapes.Sunny)
    ToolId.NFC_NOTE -> ToolPresentation(Icons.Rounded.Nfc, R.string.tools_nfcnote_title, MaterialShapes.Cookie4Sided)
    ToolId.NETDIAG -> ToolPresentation(Icons.Rounded.Lan, R.string.tools_netdiag_title, MaterialShapes.Cookie6Sided)
    ToolId.BARCODE -> ToolPresentation(Icons.Rounded.QrCodeScanner, R.string.tools_barcode_title, MaterialShapes.Cookie12Sided)
    ToolId.NFC_TOOLS -> ToolPresentation(Icons.Rounded.Nfc, R.string.tools_nfctools_title, MaterialShapes.Clover4Leaf)
    ToolId.GPS_TRACKS -> ToolPresentation(Icons.Rounded.Route, R.string.tools_gpstracks_title, MaterialShapes.Cookie9Sided)
    ToolId.FOCUS -> ToolPresentation(Icons.Rounded.SelfImprovement, R.string.tools_focus_title, MaterialShapes.Cookie7Sided)
    ToolId.TAP_ZONES -> ToolPresentation(Icons.Rounded.TouchApp, R.string.tools_tapzones_title, MaterialShapes.Pentagon)
    ToolId.OBD -> ToolPresentation(Icons.Rounded.DirectionsCar, R.string.tools_obd_title, MaterialShapes.Cookie7Sided)
    ToolId.FOUNTAINS -> ToolPresentation(Icons.Rounded.WaterDrop, R.string.tools_fountains_title, MaterialShapes.Cookie6Sided)
    ToolId.SPEEDTEST -> ToolPresentation(Icons.Rounded.Speed, R.string.tools_speedtest_title, MaterialShapes.Sunny)
    ToolId.DOWNDETECTOR -> ToolPresentation(Icons.Rounded.CloudOff, R.string.tools_downdetector_title, MaterialShapes.Pentagon)
    ToolId.PRIVATE_DNS -> ToolPresentation(Icons.Rounded.Dns, R.string.tools_privatedns_title, MaterialShapes.Cookie4Sided)
}
