package com.dragolabs.able.feature.tools.torch

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dragolabs.able.core.data.ableViewModelFactory
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleHaptic
import com.dragolabs.able.core.designsystem.component.AbleToggleButton
import com.dragolabs.able.core.designsystem.component.AbleSlider
import com.dragolabs.able.core.designsystem.component.AbleFilterChip
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.ExpressiveIcon
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.UnsupportedState
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleIconShapes
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.MessageEffect

@Composable
fun TorchRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val viewModel: TorchViewModel = viewModel(
        factory = ableViewModelFactory { container -> TorchViewModel(TorchController(container.appContext)) },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    // Flashing patterns never outlive the screen (TORCH-002 explicit stop behavior).
    DisposableEffect(viewModel) { onDispose { viewModel.stopPattern(turnOff = true) } }
    TorchScreen(
        state = state,
        onBack = onBack,
        onToggleSteady = viewModel::toggleSteady,
        onSelectMode = viewModel::selectMode,
        onStrengthChange = viewModel::setStrength,
        onMorseTextChange = viewModel::setMorseText,
        onIntervalChange = viewModel::setInterval,
        onStartPattern = viewModel::startPattern,
        onStopPattern = { viewModel.stopPattern(turnOff = true) },
        onMessageConsumed = viewModel::consumeMessage,
        modifier = modifier,
    )
}

@Composable
fun TorchScreen(
    state: TorchUiState,
    onBack: () -> Unit,
    onToggleSteady: () -> Unit,
    onSelectMode: (TorchMode) -> Unit,
    onStrengthChange: (Int) -> Unit,
    onMorseTextChange: (String) -> Unit,
    onIntervalChange: (Long) -> Unit,
    onStartPattern: () -> Unit,
    onStopPattern: () -> Unit,
    onMessageConsumed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbarHostState, onMessageConsumed)
    // Control hero (0.12): state and the primary action live in the hero, not in a FAB.
    AbleDetailScaffold(
        title = stringResource(R.string.tools_torch_title),
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) { padding ->
        if (!state.available) {
            UnsupportedState(reason = stringResource(R.string.tools_reason_no_flash), modifier = Modifier.padding(padding))
            return@AbleDetailScaffold
        }
        ReadableWidth {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                TorchHero(state, onToggleSteady, onStartPattern, onStopPattern)
                if (state.cameraBusy) {
                    StatusBanner(
                        level = StatusLevel.WARNING,
                        title = stringResource(R.string.tools_torch_busy_title),
                        message = stringResource(R.string.tools_torch_busy_message),
                    )
                }
                TorchModeSelector(selected = state.mode, onSelect = onSelectMode)
                when (state.mode) {
                    TorchMode.STEADY -> Unit
                    TorchMode.SOS -> Text(
                        stringResource(R.string.tools_torch_sos_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TorchMode.MORSE -> OutlinedTextField(
                        value = state.morseText,
                        onValueChange = onMorseTextChange,
                        label = { Text(stringResource(R.string.tools_torch_morse_label)) },
                        supportingText = { Text(stringResource(R.string.tools_torch_morse_hint)) },
                        singleLine = true,
                        enabled = !state.patternRunning,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TorchMode.INTERVAL -> IntervalChips(state.intervalMs, onIntervalChange)
                }
                StrengthCard(state, onStrengthChange)
                Text(
                    stringResource(R.string.tools_torch_stop_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Control hero: the current state as the headline (not the screen title again), the mode and
 * level underneath, and the primary action as a full-width button. The button grows with the
 * font scale (labels wrap instead of overlapping) and never floats over the content or the bar.
 */
@Composable
private fun TorchHero(
    state: TorchUiState,
    onToggleSteady: () -> Unit,
    onStartPattern: () -> Unit,
    onStopPattern: () -> Unit,
) {
    val lit = state.isOn || state.patternRunning
    val stateText = when {
        state.cameraBusy -> stringResource(R.string.tools_torch_status_busy)
        state.patternRunning -> stringResource(R.string.tools_torch_status_flashing)
        state.isOn -> stringResource(R.string.tools_torch_state_on)
        else -> stringResource(R.string.tools_torch_state_off)
    }
    val modeText = stringResource(state.mode.labelRes())
    val detailText = if (state.strengthSupported) {
        stringResource(R.string.tools_torch_hero_detail_level, modeText, state.strength, state.maxStrength)
    } else {
        modeText
    }
    val scheme = MaterialTheme.colorScheme
    AbleCard(style = AbleCardStyle.Hero) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.lg)) {
            ExpressiveIcon(
                icon = if (lit) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                shape = if (lit) AbleIconShapes.active else AbleIconShapes.device,
                containerColor = if (lit) scheme.primary else scheme.surfaceContainerHighest,
                contentColor = if (lit) scheme.onPrimary else scheme.onSurfaceVariant,
                size = 72.dp,
                iconSize = 36.dp,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs),
            ) {
                Text(stateText, style = MaterialTheme.typography.headlineMedium)
                Text(
                    detailText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onPrimaryContainer.copy(alpha = 0.8f),
                )
            }
        }
        TorchPrimaryAction(state, onToggleSteady, onStartPattern, onStopPattern)
    }
}

@Composable
private fun TorchModeSelector(selected: TorchMode, onSelect: (TorchMode) -> Unit) {
    // 2x2 connected grid: four labels in one row truncated ("Lampe", "Mors") at larger font
    // scales. Each label also shrinks down to 12 sp and ellipsizes only as a last resort.
    val labelStyle = MaterialTheme.typography.labelLarge
    Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        Text(stringResource(R.string.tools_torch_mode), style = MaterialTheme.typography.titleSmall)
        TorchMode.entries.chunked(2).forEach { rowModes ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                rowModes.forEachIndexed { index, mode ->
                    val label = stringResource(mode.labelRes())
                    AbleToggleButton(
                        checked = mode == selected,
                        onCheckedChange = { onSelect(mode) },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            rowModes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .focusRing()
                            .semantics {
                                role = Role.RadioButton
                                contentDescription = label
                            },
                    ) {
                        Text(
                            label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = labelStyle,
                            autoSize = TextAutoSize.StepBased(
                                minFontSize = 12.sp,
                                maxFontSize = labelStyle.fontSize,
                            ),
                        )
                    }
                }
            }
        }
    }
}

private fun TorchMode.labelRes(): Int = when (this) {
    TorchMode.STEADY -> R.string.tools_torch_mode_steady
    TorchMode.SOS -> R.string.tools_torch_mode_sos
    TorchMode.MORSE -> R.string.tools_torch_mode_morse
    TorchMode.INTERVAL -> R.string.tools_torch_mode_interval
}

@Composable
private fun IntervalChips(selectedMs: Long, onSelect: (Long) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
        TorchPatterns.INTERVAL_OPTIONS_MS.forEach { ms ->
            AbleFilterChip(
                selected = ms == selectedMs,
                onClick = { onSelect(ms) },
                label = { Text(stringResource(R.string.tools_torch_interval_ms, ms)) },
            )
        }
    }
}

@Composable
private fun StrengthCard(state: TorchUiState, onStrengthChange: (Int) -> Unit) {
    AbleCard(style = AbleCardStyle.Tonal, title = stringResource(R.string.tools_torch_strength)) {
        if (state.strengthSupported) {
            val levelText = stringResource(R.string.tools_torch_strength_value, state.strength, state.maxStrength)
            Text(levelText, style = MaterialTheme.typography.bodyMedium)
            AbleSlider(
                value = state.strength.toFloat(),
                onValueChange = { onStrengthChange(it.toInt()) },
                valueRange = 1f..state.maxStrength.toFloat(),
                steps = (state.maxStrength - 2).coerceAtLeast(0),
                enabled = !state.patternRunning,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { stateDescription = levelText },
            )
        } else {
            Text(
                stringResource(R.string.tools_torch_strength_unsupported),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TorchPrimaryAction(
    state: TorchUiState,
    onToggleSteady: () -> Unit,
    onStartPattern: () -> Unit,
    onStopPattern: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (icon, label) = when {
        state.patternRunning -> Icons.Rounded.Stop to R.string.tools_torch_stop
        state.mode == TorchMode.STEADY ->
            (if (state.isOn) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn) to
                (if (state.isOn) R.string.tools_torch_turn_off else R.string.tools_torch_turn_on)
        else -> Icons.Rounded.PlayArrow to R.string.tools_torch_start
    }
    val onClick = when {
        state.patternRunning -> onStopPattern
        state.mode == TorchMode.STEADY -> onToggleSteady
        else -> onStartPattern
    }
    AbleButton(
        onClick = onClick,
        haptic = if (state.patternRunning) AbleHaptic.Reject else AbleHaptic.Confirm,
        colors = if (state.patternRunning) {
            ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
        } else {
            ButtonDefaults.buttonColors()
        },
        contentPadding = PaddingValues(horizontal = AbleSpacing.xl, vertical = AbleSpacing.md),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HeroButtonMinHeight)
            .focusRing(),
    ) {
        Icon(icon, contentDescription = null)
        Text(
            stringResource(label),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = AbleSpacing.sm),
        )
    }
}

/** Primary hero buttons are at least this tall (comfortable target, M3 large button). */
private val HeroButtonMinHeight = 56.dp
