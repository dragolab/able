package com.dragolabs.able.feature.tools.nfctools

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Contactless
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleDetailScaffold
import com.dragolabs.able.core.designsystem.component.AbleTextButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.HelpButton
import com.dragolabs.able.core.designsystem.component.ReadableWidth
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.component.screenContentPadding
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.ToolHero
import com.dragolabs.able.feature.tools.common.ToolTab
import com.dragolabs.able.feature.tools.common.ToolTabs
import kotlinx.coroutines.launch

/**
 * NFC tags (NFC-001..NFC-005; ideas from TagMacro, GPL-3.0, and NFC Archiver, MIT — no code
 * copied): read every detail of a tag, write links, text, contacts, Wi-Fi and more, run Able
 * targets from tags or from a tag's UID, copy, format and lock tags, and split an encrypted
 * archive across several tags. Reader mode is on only while this screen is in the foreground;
 * the record to write is built when the user taps Write, never during composition.
 */
@Composable
fun NfcToolsRoute(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val adapter = remember { runCatching { NfcAdapter.getDefaultAdapter(context) }.getOrNull() }
    var nfcOn by remember { mutableStateOf(adapter?.isEnabled == true) }
    val session = remember { NfcSession(NfcStore(context)) }
    val scope = rememberCoroutineScope()
    var enabling by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    // Live adapter state: also catches NFC turned on from the panel or by Able's own switch.
    DisposableEffect(adapter) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                nfcOn = adapter?.isEnabled == true
            }
        }
        if (adapter != null) {
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        onDispose { if (adapter != null) runCatching { context.unregisterReceiver(receiver) } }
    }

    LifecycleResumeEffect(adapter, activity, nfcOn) {
        nfcOn = adapter?.isEnabled == true
        if (adapter != null && activity != null && nfcOn) {
            val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
            runCatching { adapter.enableReaderMode(activity, { tag -> runCatching { session.onTag(tag) } }, READER_FLAGS, extras) }
        }
        onPauseOrDispose { if (adapter != null && activity != null) runCatching { adapter.disableReaderMode(activity) } }
    }

    val enableNfc: () -> Unit = {
        if (NfcEnabler.canEnableDirectly(context)) {
            enabling = true
            scope.launch {
                val result = runCatching { NfcEnabler.enable(context) }.getOrDefault(NfcEnabler.Result.FAILED)
                enabling = false
                nfcOn = adapter?.isEnabled == true
                when (result) {
                    NfcEnabler.Result.ENABLED -> session.outcome = OutcomeMessage(StatusLevel.SUCCESS, R.string.nfctools_nfc_enabled)
                    NfcEnabler.Result.UNVERIFIED -> session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_nfc_unverified)
                    NfcEnabler.Result.FAILED -> session.outcome = OutcomeMessage(StatusLevel.WARNING, R.string.nfctools_nfc_enable_failed)
                    NfcEnabler.Result.NEEDS_SETTINGS -> runCatching { context.startActivity(NfcEnabler.settingsIntent()) }
                }
            }
        } else {
            runCatching { context.startActivity(NfcEnabler.settingsIntent()) }
        }
    }

    val title = stringResource(R.string.tools_nfctools_title)
    val pending = session.pending
    AbleDetailScaffold(
        title = title,
        onBack = onBack,
        modifier = modifier,
        actions = { HelpButton(title = title, text = stringResource(R.string.nfctools_help)) },
    ) { padding ->
        ReadableWidth {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(screenContentPadding(padding)),
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
            ) {
                ToolHero(
                    icon = Icons.Rounded.Contactless,
                    shape = MaterialShapes.Clover4Leaf,
                    title = when {
                        adapter == null || !nfcOn -> stringResource(R.string.nfctools_hero_idle)
                        pending != null -> pendingHint(pending)
                        else -> stringResource(R.string.nfctools_hold_tag)
                    },
                    status = stringResource(
                        when {
                            adapter == null -> R.string.nfctools_status_missing
                            enabling -> R.string.nfctools_status_enabling
                            !nfcOn -> R.string.nfctools_status_off
                            pending != null -> R.string.nfctools_status_waiting
                            else -> R.string.nfctools_status_ready
                        },
                    ),
                    level = when {
                        adapter == null || !nfcOn -> StatusLevel.WARNING
                        pending != null -> StatusLevel.INFO
                        else -> StatusLevel.SUCCESS
                    },
                ) {
                    if (adapter != null && !nfcOn) {
                        val direct = remember(nfcOn) { NfcEnabler.canEnableDirectly(context) }
                        AbleButtonFlow {
                            AbleButton(onClick = enableNfc, enabled = !enabling) {
                                Text(stringResource(if (direct) R.string.nfctools_turn_on else R.string.nfctools_open_settings))
                            }
                            if (direct) {
                                AbleTextButton(onClick = { runCatching { context.startActivity(NfcEnabler.settingsIntent()) } }) {
                                    Text(stringResource(R.string.nfctools_open_settings))
                                }
                            }
                        }
                    }
                }
                if (adapter == null) return@Column
                if (pending != null) {
                    StatusBanner(
                        level = StatusLevel.INFO,
                        title = pendingHint(pending),
                        message = if (nfcOn) null else stringResource(R.string.nfctools_pending_nfc_off),
                        actionLabel = stringResource(R.string.nfctools_cancel),
                        onAction = { session.arm(null) },
                    )
                }
                session.outcome?.let { o ->
                    StatusBanner(level = o.level, title = if (o.arg == null) stringResource(o.res) else stringResource(o.res, o.arg))
                }
                ToolTabs(
                    tabs = listOf(
                        ToolTab(stringResource(R.string.nfctools_tab_read), Icons.Rounded.Nfc),
                        ToolTab(stringResource(R.string.nfctools_tab_write), Icons.Rounded.Edit),
                        ToolTab(stringResource(R.string.nfctools_tab_automations), Icons.Rounded.Bolt),
                        ToolTab(stringResource(R.string.nfctools_tab_archive), Icons.Rounded.EnhancedEncryption),
                    ),
                    selected = tab,
                    onSelect = {
                        tab = it
                        session.outcome = null
                        // A half-done operation belongs to the tab that started it.
                        if (session.pending !is PendingOp.ArchiveWrite) session.arm(null)
                    },
                )
                when (tab) {
                    0 -> NfcReadTab(session, onBind = { session.bindCandidate = it; tab = 2 })
                    1 -> NfcWriteTab(session, nfcOn)
                    2 -> NfcAutomationsTab(session, nfcOn)
                    else -> NfcArchiveTab(session, nfcOn)
                }
            }
        }
    }
}

@Composable
private fun pendingHint(op: PendingOp): String = when (op) {
    is PendingOp.Write -> stringResource(R.string.nfctools_pending_write)
    PendingOp.Erase -> stringResource(R.string.nfctools_pending_erase)
    PendingOp.Format -> stringResource(R.string.nfctools_pending_format)
    PendingOp.Lock -> stringResource(R.string.nfctools_pending_lock)
    PendingOp.CopySource -> stringResource(R.string.nfctools_pending_copy_source)
    is PendingOp.CopyTarget -> stringResource(R.string.nfctools_pending_copy_target)
    is PendingOp.ArchiveWrite -> stringResource(R.string.nfctools_pending_archive, op.next + 1, op.parts.size)
    PendingOp.Bind -> stringResource(R.string.nfctools_pending_bind)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val READER_FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
