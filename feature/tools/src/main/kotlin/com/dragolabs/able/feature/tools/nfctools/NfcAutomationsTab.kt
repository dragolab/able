package com.dragolabs.able.feature.tools.nfctools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dragolabs.able.core.designsystem.component.AbleButton
import com.dragolabs.able.core.designsystem.component.AbleButtonFlow
import com.dragolabs.able.core.designsystem.component.AbleCard
import com.dragolabs.able.core.designsystem.component.AbleCardStyle
import com.dragolabs.able.core.designsystem.component.AbleOutlinedButton
import com.dragolabs.able.core.designsystem.component.ActionRow
import com.dragolabs.able.core.designsystem.component.ConfirmationDialog
import com.dragolabs.able.core.designsystem.component.EmptyState
import com.dragolabs.able.core.designsystem.component.ListGroup
import com.dragolabs.able.core.designsystem.component.StatusBanner
import com.dragolabs.able.core.designsystem.component.StatusLevel
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import com.dragolabs.able.feature.tools.buttons.ButtonTargets
import com.dragolabs.able.feature.tools.buttons.targetLabel
import com.dragolabs.able.feature.tools.common.ToolNote

/** NFC-002: tags bound by UID to an Able target, without writing anything to the tag. */
@Composable
internal fun NfcAutomationsTab(session: NfcSession, nfcOn: Boolean) {
    var editing by remember { mutableStateOf<TagBinding?>(null) }
    val candidate = session.bindCandidate
    LaunchedEffect(candidate) {
        if (candidate != null) {
            editing = session.binding(candidate.uid) ?: TagBinding(candidate.uid, candidate.chip ?: "", ButtonTarget.Catalog("torch"))
            session.bindCandidate = null
        }
    }

    AbleCard(title = stringResource(R.string.nfctools_bind_title), icon = Icons.Rounded.Bolt, style = AbleCardStyle.Outlined) {
        ToolNote(stringResource(R.string.nfctools_bind_note))
        val bindings = session.bindings
        if (bindings.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Bolt,
                title = stringResource(R.string.nfctools_bind_empty_title),
                message = stringResource(R.string.nfctools_bind_empty_message),
            )
        } else {
            ListGroup {
                bindings.forEach { b ->
                    item { shape ->
                        ActionRow(
                            title = b.name.ifBlank { b.uid },
                            supportingText = targetLabel(b.target) + " · " + b.uid,
                            icon = ButtonTargets.icon(b.target),
                            shape = shape,
                            onClick = { editing = b },
                        )
                    }
                }
            }
        }
        AbleButton(onClick = { session.arm(PendingOp.Bind) }, enabled = session.pending == null) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Text(stringResource(R.string.nfctools_bind_add))
        }
        if (!nfcOn) ToolNote(stringResource(R.string.nfctools_pending_nfc_off))
    }

    editing?.let { binding ->
        BindingEditor(
            initial = binding,
            exists = session.binding(binding.uid) != null,
            onSave = { session.saveBinding(it); editing = null; session.outcome = OutcomeMessage(StatusLevel.SUCCESS, R.string.nfctools_bind_saved) },
            onDelete = { session.deleteBinding(binding.uid); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BindingEditor(
    initial: TagBinding,
    exists: Boolean,
    onSave: (TagBinding) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var target by remember(initial) { mutableStateOf(initial.target) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.padding(horizontal = AbleSpacing.lg).padding(bottom = AbleSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AbleSpacing.md),
        ) {
            Text(stringResource(if (exists) R.string.nfctools_bind_edit else R.string.nfctools_bind_new), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.nfctools_bind_uid, initial.uid), style = MaterialTheme.typography.bodyMedium)
            if (looksRandomUid(initial.uid)) {
                StatusBanner(level = StatusLevel.WARNING, title = stringResource(R.string.nfctools_bind_random_uid))
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                label = { Text(stringResource(R.string.nfctools_bind_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            ListGroup {
                item { shape ->
                    ActionRow(
                        title = targetLabel(target),
                        supportingText = stringResource(R.string.nfctools_action_change),
                        icon = ButtonTargets.icon(target),
                        shape = shape,
                        onClick = { picking = true },
                    )
                }
            }
            ToolNote(stringResource(R.string.nfctools_bind_confirm_note))
            AbleButtonFlow {
                AbleButton(onClick = { onSave(TagBinding(initial.uid, name.trim(), target)) }) {
                    Text(stringResource(R.string.nfctools_save))
                }
                if (exists) {
                    AbleOutlinedButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Text(stringResource(R.string.nfctools_delete))
                    }
                }
            }
        }
    }
    if (picking) {
        NfcTargetPicker(
            title = stringResource(R.string.nfctools_kind_action),
            onPick = { target = it; picking = false },
            onDismiss = { picking = false },
        )
    }
    if (confirmDelete) {
        ConfirmationDialog(
            title = stringResource(R.string.nfctools_bind_delete_title),
            message = stringResource(R.string.nfctools_bind_delete_message, name.ifBlank { initial.uid }),
            confirmLabel = stringResource(R.string.nfctools_delete),
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
}

/** ISO 14443-3 random IDs (phones, many payment cards) are 4 bytes starting with 0x08. */
internal fun looksRandomUid(uid: String): Boolean = uid.isEmpty() || (uid.length == 11 && uid.startsWith("08"))
