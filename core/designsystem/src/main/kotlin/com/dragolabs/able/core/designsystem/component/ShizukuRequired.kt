package com.dragolabs.able.core.designsystem.component

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dragolabs.able.core.capability.ShizukuAdapter
import com.dragolabs.able.core.capability.ShizukuConnectionState
import com.dragolabs.able.core.designsystem.R
import com.dragolabs.able.core.designsystem.theme.AbleSpacing

/**
 * Single "Shizuku required" pattern (UI/UX audit 2026-12, issue 5). Every screen that cannot work
 * without Shizuku uses [ShizukuRequiredState] (full-screen empty state) or [ShizukuRequiredBanner]
 * (compact, above actions that stay visible but disabled). Both lead to the same
 * [ShizukuSetupSheet] with the three setup steps, so no screen is a dead end.
 *
 * Primary action:
 * - Shizuku not running/not installed: "Set up Shizuku" (opens the guide);
 * - Shizuku running, Able not authorized: "Authorize Able" (Shizuku's permission dialog).
 * "Check again" re-reads the connection and then calls [onCheckAgain] so the caller can reload.
 */
private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

@Composable
fun ShizukuRequiredState(
    state: ShizukuConnectionState,
    reason: String,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.shizuku_required_title),
    onCheckAgain: () -> Unit = {},
) {
    val controller = rememberShizukuSetupController(state, onCheckAgain)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AbleSpacing.xl, vertical = AbleSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
    ) {
        Box(contentAlignment = Alignment.Center) {
            ExpressiveIcon(icon = Icons.Rounded.AdminPanelSettings, shape = MaterialShapes.Cookie9Sided, size = 88.dp, iconSize = 40.dp)
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        StatusPill(text = stringResource(state.labelRes()), level = state.statusLevel())
        AbleButton(onClick = controller.primary) { Text(controller.primaryLabel) }
        if (controller.needsPermission) {
            AbleOutlinedButton(onClick = controller.openGuide) { Text(stringResource(R.string.shizuku_setup_action)) }
        }
        AbleTextButton(onClick = controller.checkAgain) { Text(stringResource(R.string.shizuku_check_again)) }
        StillNotConnected(controller)
    }
    controller.Sheet()
}

/**
 * Compact variant: one banner above a group of actions that need Shizuku. The actions below stay
 * visible but disabled, so the user sees what becomes possible.
 */
@Composable
fun ShizukuRequiredBanner(
    state: ShizukuConnectionState,
    reason: String,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.shizuku_required_title),
    onCheckAgain: () -> Unit = {},
) {
    val controller = rememberShizukuSetupController(state, onCheckAgain)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(AbleSpacing.lg), verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
                Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null)
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                )
            }
            Text(reason, style = MaterialTheme.typography.bodyMedium)
            AbleButtonFlow {
                AbleButton(onClick = controller.primary) { Text(controller.primaryLabel, maxLines = 1) }
                if (controller.needsPermission) {
                    AbleTextButton(onClick = controller.openGuide) { Text(stringResource(R.string.shizuku_setup_action)) }
                }
                AbleTextButton(onClick = controller.checkAgain) { Text(stringResource(R.string.shizuku_check_again)) }
            }
            StillNotConnected(controller)
        }
    }
    controller.Sheet()
}

/** Step-by-step guide: install Shizuku, start it with wireless debugging, allow Able. */
@Composable
fun ShizukuSetupSheet(
    state: ShizukuConnectionState,
    onDismiss: () -> Unit,
    onCheckAgain: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val installed = remember { isShizukuInstalled(context) }
    var openFailed by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AbleSpacing.lg)
                .padding(bottom = AbleSpacing.lg)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(
                stringResource(R.string.shizuku_setup_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.shizuku_setup_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StatusPill(text = stringResource(state.labelRes()), level = state.statusLevel())
            SetupStep(1, stringResource(R.string.shizuku_step_install_title), stringResource(R.string.shizuku_step_install_text))
            SetupStep(2, stringResource(R.string.shizuku_step_start_title), stringResource(R.string.shizuku_step_start_text))
            SetupStep(3, stringResource(R.string.shizuku_step_allow_title), stringResource(R.string.shizuku_step_allow_text))
            AbleButtonFlow {
                if (installed) {
                    AbleButton(onClick = { openFailed = !ShizukuAdapter.instance.openShizukuApp(context) }) {
                        Text(stringResource(R.string.alert_open_shizuku))
                    }
                }
                val storeButton: @Composable () -> Unit = {
                    Text(stringResource(R.string.shizuku_play_store))
                }
                if (installed) {
                    AbleOutlinedButton(onClick = { openFailed = !openPlayStore(context) }) { storeButton() }
                } else {
                    AbleButton(onClick = { openFailed = !openPlayStore(context) }) { storeButton() }
                }
                AbleTextButton(onClick = onCheckAgain) { Text(stringResource(R.string.shizuku_check_again)) }
            }
            if (openFailed) {
                Text(
                    stringResource(R.string.ds_no_handler),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}

@Composable
private fun SetupStep(number: Int, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(number.toString(), style = MaterialTheme.typography.titleSmall)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AbleSpacing.xs)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StillNotConnected(controller: ShizukuSetupController) {
    if (controller.checkedWithoutChange) {
        Text(
            stringResource(R.string.shizuku_still_not_connected),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

private class ShizukuSetupController(
    val needsPermission: Boolean,
    val primaryLabel: String,
    val primary: () -> Unit,
    val openGuide: () -> Unit,
    val checkAgain: () -> Unit,
    val checkedWithoutChange: Boolean,
    val Sheet: @Composable () -> Unit,
)

@Composable
private fun rememberShizukuSetupController(state: ShizukuConnectionState, onCheckAgain: () -> Unit): ShizukuSetupController {
    var showGuide by rememberSaveable { mutableStateOf(false) }
    var checked by rememberSaveable { mutableStateOf(false) }
    val needsPermission = state == ShizukuConnectionState.WAITING_FOR_PERMISSION || state == ShizukuConnectionState.PERMISSION_DENIED
    val checkAgain: () -> Unit = {
        val adapter = ShizukuAdapter.instance
        adapter.updateState()
        checked = !adapter.isReady()
        onCheckAgain()
    }
    val openGuide: () -> Unit = { showGuide = true }
    return ShizukuSetupController(
        needsPermission = needsPermission,
        primaryLabel = stringResource(if (needsPermission) R.string.shizuku_authorize_able else R.string.shizuku_setup_action),
        primary = if (needsPermission) {
            { if (!ShizukuAdapter.instance.requestPermission()) showGuide = true }
        } else {
            openGuide
        },
        openGuide = openGuide,
        checkAgain = checkAgain,
        checkedWithoutChange = checked && state != ShizukuConnectionState.READY,
        Sheet = {
            if (showGuide) {
                ShizukuSetupSheet(
                    state = state,
                    onDismiss = { showGuide = false },
                    onCheckAgain = {
                        checkAgain()
                        if (ShizukuAdapter.instance.isReady()) showGuide = false
                    },
                )
            }
        },
    )
}

private fun isShizukuInstalled(context: Context): Boolean =
    runCatching { context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) != null }.getOrDefault(false)

private fun openPlayStore(context: Context): Boolean {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$SHIZUKU_PACKAGE"))
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$SHIZUKU_PACKAGE"))
    return listOf(market, web).any { intent ->
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
