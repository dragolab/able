package com.dragolabs.able.feature.tools.toggles

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import com.dragolabs.able.core.designsystem.component.HelpButton
import androidx.compose.material.icons.rounded.ContentCopy
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dragolabs.able.core.data.ableViewModelFactory
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.AbleIconButton
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.LoadingState
import com.dragolabs.able.core.designsystem.component.RadioRow
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.SectionHeader
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.SwitchRow
import com.dragolabs.able.core.designsystem.component.ShizukuRequiredBanner
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.core.model.DnsProfile
import com.dragolabs.able.core.model.PrivateDnsMode
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.MessageEffect
import com.dragolabs.able.feature.tools.common.startFirstAvailable
import com.dragolabs.able.core.designsystem.R as DsR

@Composable
/**
 * System toggles (SYS-001–SYS-003). With [privateDnsOnly] the same screen and state serve the
 * separate Private DNS tool in the Network section (SYS-004, 2026-11-24); the toggles screen then
 * no longer shows the DNS section.
 */
fun SystemTogglesRoute(onBack: () -> Unit, modifier: Modifier = Modifier, privateDnsOnly: Boolean = false) {
    val viewModel: SystemTogglesViewModel = viewModel(
        factory = ableViewModelFactory { container ->
            SystemTogglesViewModel(
                reader = SystemSettingsReader(container.appContext, container.secureSettings, container.shizuku),
                secureSettings = container.secureSettings,
                shizukuState = container.shizuku.connectionState,
                dnsDao = container.database.dnsDao(),
                actionLog = container.actionLog,
                logScope = container.applicationScope,
                describe = { it.resolve(container.appContext) },
                refreshAccess = container.capabilityStatus::refresh,
            )
        },
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    // Live changes (NFC broadcasts, Settings.Global observers) are collected by the ViewModel.
    LaunchedEffect(state.openSettings) {
        val target = state.openSettings ?: return@LaunchedEffect
        viewModel.consumeOpenSettings()
        val intents = when (target) {
            // The NFC panel is not used: AOSP retires it and redirects to the same settings page.
            SettingsTarget.NFC -> arrayOf(Intent(Settings.ACTION_NFC_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            SettingsTarget.WRITE_SETTINGS -> arrayOf(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS),
            )
            SettingsTarget.DEVELOPER_OPTIONS -> arrayOf(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
            SettingsTarget.WIRELESS_DEBUGGING -> viewModel.wirelessDebuggingIntents().toTypedArray()
            SettingsTarget.PRIVATE_DNS -> arrayOf(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }
        if (!context.startFirstAvailable(*intents)) viewModel.reportSettingsUnavailable()
    }

    SystemTogglesScreen(
        state = state,
        onBack = onBack,
        onNfcChange = viewModel::setNfc,
        onAutoBrightnessChange = viewModel::setAutoBrightness,
        onUsbDebuggingChange = { viewModel.setUsbDebugging(it) },
        onWirelessDebuggingChange = { viewModel.setWirelessDebugging(it) },
        onOpenDeveloperOptions = viewModel::openDeveloperOptions,
        onOpenWirelessDebugging = viewModel::openWirelessDebugging,
        adbGrantCommand = viewModel.adbGrantCommand,
        adbRevokeCommand = viewModel.adbRevokeCommand,
        onCopyAdbCommand = {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("adb", viewModel.adbGrantCommand))
            viewModel.reportCopied()
        },
        onApplyDns = viewModel::applyDnsProfile,
        onOpenPrivateDnsSettings = viewModel::openPrivateDnsSettings,
        onShowAddDns = { viewModel.showAddDns(true) },
        onDismissAddDns = { viewModel.showAddDns(false) },
        onAddDns = viewModel::addDnsProfile,
        onDeleteDns = viewModel::deleteDnsProfile,
        onCopyHostname = { host ->
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("dns", host))
            viewModel.reportCopied()
        },
        onConfirmPending = viewModel::confirmPending,
        onDismissPending = viewModel::dismissPending,
        onMessageConsumed = viewModel::consumeMessage,
        modifier = modifier,
        privateDnsOnly = privateDnsOnly,
    )
}

@Composable
fun SystemTogglesScreen(
    state: SystemTogglesUiState,
    onBack: () -> Unit,
    onNfcChange: (Boolean) -> Unit,
    onAutoBrightnessChange: (Boolean) -> Unit,
    onUsbDebuggingChange: (Boolean) -> Unit,
    onWirelessDebuggingChange: (Boolean) -> Unit,
    onOpenDeveloperOptions: () -> Unit,
    onOpenWirelessDebugging: () -> Unit,
    adbGrantCommand: String,
    adbRevokeCommand: String,
    onCopyAdbCommand: () -> Unit,
    onApplyDns: (DnsProfile) -> Unit,
    onOpenPrivateDnsSettings: () -> Unit,
    onShowAddDns: () -> Unit,
    onDismissAddDns: () -> Unit,
    onAddDns: (String, String) -> Unit,
    onDeleteDns: (DnsProfile) -> Unit,
    onCopyHostname: (String) -> Unit,
    onConfirmPending: () -> Unit,
    onDismissPending: () -> Unit,
    onMessageConsumed: () -> Unit,
    modifier: Modifier = Modifier,
    privateDnsOnly: Boolean = false,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    MessageEffect(state.message, snackbarHostState, onMessageConsumed)

    AbleDetailScaffold(
        title = stringResource(if (privateDnsOnly) R.string.tools_privatedns_title else R.string.tools_toggles_title),
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    ) { padding ->
        val snapshot = state.snapshot
        if (snapshot == null) {
            LoadingState(modifier = Modifier.padding(padding))
            return@AbleDetailScaffold
        }
        ReadableWidth {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
            ) {
                AccessBanner(state, adbRevokeCommand, privateDnsOnly)
                if (state.busy.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                        LoadingIndicator()
                        Text(stringResource(R.string.tools_toggles_verifying), style = MaterialTheme.typography.bodyMedium)
                    }
                }

                if (!privateDnsOnly) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionHeader(stringResource(R.string.tools_toggles_section_connectivity), modifier = Modifier.weight(1f))
                    HelpButton(
                        title = stringResource(R.string.tools_toggles_nfc_help_title),
                        text = stringResource(R.string.tools_toggles_nfc_help_text, adbGrantCommand),
                        subject = stringResource(R.string.tools_toggles_connectivity_help_subject),
                    )
                }
                ListGroup {
                    item { shape ->
                        if (snapshot.nfcSupported && !state.directNfc) {
                            // Honest control (UI/UX audit 2026-12, issue 6): Able cannot switch NFC
                            // here, so the row says what it does instead of looking like a switch.
                            OpenSettingsRow(
                                title = stringResource(R.string.tools_toggles_nfc),
                                stateText = onOffText(snapshot.nfcEnabled),
                                hint = stringResource(R.string.tools_toggles_nfc_fallback),
                                shape = shape,
                                icon = Icons.Rounded.Nfc,
                                onClick = { onNfcChange(!snapshot.nfcEnabled) },
                            )
                        } else if (snapshot.nfcSupported) {
                            val nfc = state.display(ToggleKey.NFC) ?: ToggleDisplay(snapshot.nfcEnabled, false)
                            SwitchRow(
                                title = stringResource(R.string.tools_toggles_nfc),
                                checked = nfc.checked,
                                onCheckedChange = onNfcChange,
                                shape = shape,
                                icon = Icons.Rounded.Nfc,
                                enabled = ToggleKey.NFC !in state.busy,
                                supportingText = stringResource(
                                    when {
                                        nfc.transitioning -> transitionRes(nfc.checked)
                                        !state.directNfc -> R.string.tools_toggles_nfc_fallback
                                        snapshot.writeSecureSettings -> R.string.tools_toggles_nfc_direct_advanced
                                        else -> R.string.tools_toggles_nfc_direct_shizuku
                                    },
                                ),
                            )
                        } else {
                            ActionRow(
                                title = stringResource(R.string.tools_toggles_nfc),
                                shape = shape,
                                icon = Icons.Rounded.Nfc,
                                enabled = false,
                                showChevron = false,
                                supportingText = stringResource(R.string.tools_toggles_nfc_unsupported),
                            )
                        }
                    }
                    if (snapshot.nfcSupported && !state.directNfc) {
                        item { shape ->
                            ActionRow(
                                title = stringResource(R.string.tools_toggles_nfc_copy_adb),
                                shape = shape,
                                icon = Icons.Rounded.ContentCopy,
                                supportingText = adbGrantCommand,
                                showChevron = false,
                                onClick = onCopyAdbCommand,
                            )
                        }
                    }
                }

                SectionHeader(stringResource(R.string.tools_toggles_section_display))
                ListGroup {
                    item { shape ->
                        val brightness = state.display(ToggleKey.AUTO_BRIGHTNESS) ?: ToggleDisplay(snapshot.autoBrightness, false)
                        if (!snapshot.writeSettingsGranted) {
                            OpenSettingsRow(
                                title = stringResource(R.string.tools_toggles_auto_brightness),
                                stateText = onOffText(snapshot.autoBrightness),
                                hint = stringResource(R.string.tools_toggles_write_settings_needed),
                                shape = shape,
                                icon = Icons.Rounded.BrightnessAuto,
                                actionLabel = stringResource(R.string.tools_toggles_allow),
                                onClick = { onAutoBrightnessChange(!snapshot.autoBrightness) },
                            )
                            return@item
                        }
                        SwitchRow(
                            title = stringResource(R.string.tools_toggles_auto_brightness),
                            checked = brightness.checked,
                            onCheckedChange = onAutoBrightnessChange,
                            shape = shape,
                            icon = Icons.Rounded.BrightnessAuto,
                            enabled = ToggleKey.AUTO_BRIGHTNESS !in state.busy,
                            supportingText = stringResource(
                                when {
                                    brightness.transitioning -> transitionRes(brightness.checked)
                                    snapshot.writeSettingsGranted -> R.string.tools_toggles_direct
                                    else -> R.string.tools_toggles_write_settings_needed
                                },
                            ),
                        )
                    }
                }

                SectionHeader(stringResource(R.string.tools_toggles_section_developer))
                if (!snapshot.developerOptionsEnabled) {
                    StatusBanner(
                        level = StatusLevel.INFO,
                        title = stringResource(R.string.tools_toggles_dev_off_title),
                        message = stringResource(R.string.tools_toggles_dev_off_message),
                        actionLabel = stringResource(DsR.string.ds_open_android_settings),
                        onAction = onOpenDeveloperOptions,
                    )
                }
                val devFallback = stringResource(R.string.tools_toggles_dev_fallback)
                val direct = stringResource(R.string.tools_toggles_direct)
                ListGroup {
                    item { shape ->
                        val usb = state.display(ToggleKey.USB_DEBUGGING) ?: ToggleDisplay(snapshot.usbDebugging, false)
                        if (!state.directSecure) {
                            OpenSettingsRow(
                                title = stringResource(R.string.tools_toggles_usb_debugging),
                                stateText = onOffText(snapshot.usbDebugging),
                                hint = devFallback,
                                shape = shape,
                                icon = Icons.Rounded.Usb,
                                onClick = onOpenDeveloperOptions,
                            )
                            return@item
                        }
                        SwitchRow(
                            title = stringResource(R.string.tools_toggles_usb_debugging),
                            checked = usb.checked,
                            onCheckedChange = onUsbDebuggingChange,
                            shape = shape,
                            icon = Icons.Rounded.Usb,
                            enabled = ToggleKey.USB_DEBUGGING !in state.busy,
                            supportingText = when {
                                usb.transitioning -> stringResource(transitionRes(usb.checked))
                                state.directSecure -> direct
                                else -> devFallback
                            },
                        )
                    }
                    item { shape ->
                        val wireless = state.display(ToggleKey.WIRELESS_DEBUGGING) ?: ToggleDisplay(snapshot.wirelessDebugging, false)
                        if (!state.directSecure) {
                            OpenSettingsRow(
                                title = stringResource(R.string.tools_toggles_wireless_debugging),
                                stateText = onOffText(snapshot.wirelessDebugging),
                                hint = stringResource(R.string.tools_toggles_wireless_fallback),
                                shape = shape,
                                icon = Icons.Rounded.Wifi,
                                onClick = onOpenWirelessDebugging,
                            )
                            return@item
                        }
                        SwitchRow(
                            title = stringResource(R.string.tools_toggles_wireless_debugging),
                            checked = wireless.checked,
                            onCheckedChange = onWirelessDebuggingChange,
                            shape = shape,
                            icon = Icons.Rounded.Wifi,
                            enabled = ToggleKey.WIRELESS_DEBUGGING !in state.busy,
                            supportingText = when {
                                wireless.transitioning -> stringResource(transitionRes(wireless.checked))
                                state.directSecure -> direct
                                else -> devFallback
                            },
                        )
                    }
                    item { shape ->
                        ActionRow(
                            title = stringResource(R.string.tools_toggles_wireless_info),
                            shape = shape,
                            icon = Icons.Rounded.DeveloperMode,
                            supportingText = wirelessInfo(state),
                            onClick = onOpenWirelessDebugging,
                        )
                    }
                }

                }
                if (privateDnsOnly) {
                    SectionHeader(stringResource(R.string.tools_dns_section))
                    DnsSection(state, onApplyDns, onOpenPrivateDnsSettings, onShowAddDns, onDeleteDns, onCopyHostname)
                }
            }
        }
    }

    if (state.showAddDnsDialog) AddDnsDialog(onAdd = onAddDns, onDismiss = onDismissAddDns)

    state.pendingConfirm?.let { pending ->
        ConfirmationDialog(
            title = stringResource(
                if (pending == PendingConfirm.USB_DEBUGGING_OFF) R.string.tools_toggles_confirm_usb_title else R.string.tools_toggles_confirm_wireless_title,
            ),
            message = stringResource(R.string.tools_toggles_confirm_shizuku_message),
            confirmLabel = stringResource(R.string.tools_toggles_confirm_turn_off),
            onConfirm = onConfirmPending,
            onDismiss = onDismissPending,
            destructive = true,
            icon = Icons.Rounded.Warning,
        )
    }
}

private fun transitionRes(target: Boolean): Int =
    if (target) R.string.tools_toggles_turning_on else R.string.tools_toggles_turning_off

@Composable
private fun AccessBanner(state: SystemTogglesUiState, revokeCommand: String, privateDnsOnly: Boolean) {
    val snapshot = state.snapshot
    when {
        snapshot?.writeSecureSettings == true && snapshot.selfGranted -> Row(verticalAlignment = Alignment.CenterVertically) {
            StatusBanner(
                level = StatusLevel.SUCCESS,
                title = stringResource(R.string.tools_toggles_access_direct_title),
                message = stringResource(R.string.tools_toggles_access_self_granted),
                modifier = Modifier.weight(1f),
            )
            HelpButton(
                title = stringResource(R.string.tools_toggles_self_grant_help_title),
                text = stringResource(R.string.tools_toggles_self_grant_help_text, revokeCommand),
            )
        }
        snapshot?.writeSecureSettings == true -> StatusBanner(
            level = StatusLevel.SUCCESS,
            title = stringResource(R.string.tools_toggles_access_direct_title),
            message = stringResource(R.string.tools_toggles_access_direct_wss),
        )
        state.shizukuReady -> StatusBanner(
            level = StatusLevel.SUCCESS,
            title = stringResource(R.string.tools_toggles_access_direct_title),
            message = stringResource(R.string.tools_toggles_access_shizuku_grant),
        )
        else -> ShizukuRequiredBanner(
            state = state.shizuku,
            title = stringResource(R.string.tools_toggles_shizuku_title),
            reason = stringResource(
                if (privateDnsOnly) R.string.tools_dns_shizuku_reason else R.string.tools_toggles_shizuku_reason,
            ),
        )
    }
}

@Composable
private fun wirelessInfo(state: SystemTogglesUiState): String {
    val snapshot = state.snapshot ?: return ""
    if (!snapshot.wirelessDebugging) return stringResource(R.string.tools_toggles_wireless_off)
    val ip = snapshot.wifiIpAddress ?: return stringResource(R.string.tools_toggles_wireless_no_wifi)
    val address = state.wirelessPort?.let { stringResource(R.string.tools_toggles_wireless_address, ip, it) }
        ?: stringResource(R.string.tools_toggles_wireless_ip_only, ip)
    return stringResource(R.string.tools_toggles_wireless_pairing, address)
}

@Composable
private fun DnsSection(
    state: SystemTogglesUiState,
    onApplyDns: (DnsProfile) -> Unit,
    onOpenPrivateDnsSettings: () -> Unit,
    onShowAddDns: () -> Unit,
    onDeleteDns: (DnsProfile) -> Unit,
    onCopyHostname: (String) -> Unit,
) {
    val snapshot = state.snapshot ?: return
    val current = when (snapshot.dnsMode) {
        PrivateDnsMode.OFF -> stringResource(R.string.tools_dns_off)
        PrivateDnsMode.OPPORTUNISTIC -> stringResource(R.string.tools_dns_automatic)
        PrivateDnsMode.HOSTNAME -> snapshot.dnsHostname
    }
    Text(stringResource(R.string.tools_dns_current, current), style = MaterialTheme.typography.bodyMedium)
    if (!state.directSecure) {
        DnsFallbackSection(state, onOpenPrivateDnsSettings, onCopyHostname, onShowAddDns, onDeleteDns)
        return
    }
    Text(
        stringResource(R.string.tools_dns_direct),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val activeId = state.activeProfileId
    val enabled = ToggleKey.PRIVATE_DNS !in state.busy
    ListGroup {
        (state.presetProfiles + state.customProfiles).forEach { profile ->
            item { shape ->
                RadioRow(
                    title = profile.displayName(),
                    selected = profile.id == activeId,
                    onSelect = { if (enabled) onApplyDns(profile) },
                    shape = shape,
                    supportingText = profile.hostname.takeIf { profile.mode == PrivateDnsMode.HOSTNAME },
                )
            }
        }
    }
    if (state.customProfiles.isNotEmpty()) {
        Text(stringResource(R.string.tools_dns_saved), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = AbleSpacing.sm))
        ListGroup {
            state.customProfiles.forEach { profile ->
                item { shape ->
                    ActionRow(
                        title = profile.name,
                        shape = shape,
                        icon = Icons.Rounded.Dns,
                        supportingText = profile.hostname,
                        showChevron = false,
                        trailing = {
                            AbleIconButton(onClick = { onDeleteDns(profile) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.tools_dns_delete, profile.name))
                            }
                        },
                    )
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md), modifier = Modifier.padding(top = AbleSpacing.sm)) {
        AbleOutlinedButton(onClick = onShowAddDns, modifier = Modifier.focusRing()) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Text(stringResource(R.string.tools_dns_add), modifier = Modifier.padding(start = AbleSpacing.sm))
        }
        AbleTextButton(onClick = onOpenPrivateDnsSettings) { Text(stringResource(DsR.string.ds_open_android_settings)) }
    }
}

/**
 * Without Shizuku or `WRITE_SECURE_SETTINGS` Able cannot set Private DNS, so instead of radio
 * buttons that silently open Android settings, the list offers each hostname to copy and one
 * explicit "Open" row (UI/UX audit 2026-12, issue 6).
 */
@Composable
private fun DnsFallbackSection(
    state: SystemTogglesUiState,
    onOpenPrivateDnsSettings: () -> Unit,
    onCopyHostname: (String) -> Unit,
    onShowAddDns: () -> Unit,
    onDeleteDns: (DnsProfile) -> Unit,
) {
    ListGroup {
        item { shape ->
            OpenSettingsRow(
                title = stringResource(R.string.tools_dns_open_android),
                stateText = null,
                hint = stringResource(R.string.tools_dns_open_android_hint),
                shape = shape,
                icon = Icons.Rounded.Dns,
                onClick = onOpenPrivateDnsSettings,
            )
        }
    }
    Text(
        stringResource(R.string.tools_dns_copy_section),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(top = AbleSpacing.sm),
    )
    val custom = state.customProfiles.map { it.id }.toSet()
    ListGroup {
        (state.presetProfiles + state.customProfiles).filter { it.mode == PrivateDnsMode.HOSTNAME }.forEach { profile ->
            item { shape ->
                val copyLabel = stringResource(R.string.tools_dns_copy_hostname, profile.displayName())
                ActionRow(
                    title = profile.displayName(),
                    shape = shape,
                    supportingText = profile.hostname,
                    showChevron = false,
                    onClick = { onCopyHostname(profile.hostname) },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = copyLabel)
                            if (profile.id in custom) {
                                AbleIconButton(onClick = { onDeleteDns(profile) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.tools_dns_delete, profile.name))
                                }
                            }
                        }
                    },
                )
            }
        }
    }
    AbleOutlinedButton(onClick = onShowAddDns, modifier = Modifier.focusRing().padding(top = AbleSpacing.sm)) {
        Icon(Icons.Rounded.Add, contentDescription = null)
        Text(stringResource(R.string.tools_dns_add), modifier = Modifier.padding(start = AbleSpacing.sm))
    }
}

/**
 * Row for a setting Able cannot change directly: current state, what tapping does, and an
 * explicit trailing "Open" instead of a switch or radio (UI/UX audit 2026-12, issue 6).
 */
@Composable
private fun OpenSettingsRow(
    title: String,
    stateText: String?,
    hint: String,
    shape: androidx.compose.ui.graphics.Shape,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    actionLabel: String = stringResource(R.string.tools_toggles_open),
) {
    ActionRow(
        title = title,
        shape = shape,
        icon = icon,
        supportingText = listOfNotNull(stateText, hint).joinToString(" · "),
        onClick = onClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Icon(
                    Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = AbleSpacing.xs),
                )
            }
        },
    )
}

@Composable
private fun onOffText(on: Boolean): String = stringResource(if (on) R.string.tools_toggles_state_on else R.string.tools_toggles_state_off)

@Composable
private fun DnsProfile.displayName(): String = when (id) {
    DnsProfile.Off.id -> stringResource(R.string.tools_dns_off)
    DnsProfile.Opportunistic.id -> stringResource(R.string.tools_dns_automatic)
    DnsProfile.Cloudflare.id -> stringResource(R.string.tools_dns_cloudflare)
    DnsProfile.AdGuard.id -> stringResource(R.string.tools_dns_adguard)
    DnsProfile.Google.id -> stringResource(R.string.tools_dns_google)
    DnsProfile.Quad9.id -> stringResource(R.string.tools_dns_quad9)
    else -> name
}

@Composable
private fun AddDnsDialog(onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var hostname by rememberSaveable { mutableStateOf("") }
    val valid = isValidDnsHostname(hostname.trim())
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
        title = { Text(stringResource(R.string.tools_dns_add_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text(stringResource(R.string.tools_dns_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = hostname,
                    onValueChange = { hostname = it.take(253).trim() },
                    label = { Text(stringResource(R.string.tools_dns_hostname)) },
                    singleLine = true,
                    isError = hostname.isNotEmpty() && !valid,
                    supportingText = { Text(stringResource(R.string.tools_dns_hostname_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            AbleTextButton(onClick = { onAdd(name, hostname) }, enabled = valid) { Text(stringResource(DsR.string.ds_save)) }
        },
        dismissButton = { AbleTextButton(onClick = onDismiss) { Text(stringResource(DsR.string.ds_cancel)) } },
    )
}
