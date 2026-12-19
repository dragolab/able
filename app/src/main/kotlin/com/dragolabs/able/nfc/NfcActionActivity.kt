package com.dragolabs.able.nfc

import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.core.content.IntentCompat
import com.dragolabs.able.R
import com.dragolabs.able.actions.ActionCatalog
import com.dragolabs.able.actions.ActionRoute
import com.dragolabs.able.actions.ActionRunner
import com.dragolabs.able.actions.ReportMode
import com.dragolabs.able.buttons.ButtonActionExecutor
import com.dragolabs.able.core.data.ableContainer
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import com.dragolabs.able.feature.tools.nfctools.NfcStore
import com.dragolabs.able.system.DeviceActions
import kotlinx.coroutines.launch

/**
 * NFC-002: runs what a tag asks for, always after the user confirms (anyone can write a tag).
 * - Tags written by Able (`NDEF_DISCOVERED`, scheme `able`, not BROWSABLE): `able://action/<id>`,
 *   `able://camera`, `able://app/<pkg>`, `able://activity/<pkg>/<class>`, `able://tool/<key>`.
 * - Any tag bound by UID in the NFC tool (`TECH_DISCOVERED` / `TAG_DISCOVERED` through the
 *   `NfcTagAlias` alias, enabled only while bindings exist). Unknown tags close silently.
 */
class NfcActionActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = intent ?: return finish()
        when (intent.action) {
            NfcAdapter.ACTION_NDEF_DISCOVERED -> fromAbleUri(intent)
            NfcAdapter.ACTION_TECH_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED -> fromBinding(intent)
            else -> finish()
        }
    }

    private fun fromAbleUri(intent: Intent) {
        val uri = intent.data
        if (uri?.scheme != "able") return finish()
        if (uri.host == "tool") {
            val key = uri.pathSegments?.firstOrNull()?.takeIf { TOOL_KEY.matches(it) } ?: return finish()
            return confirm(getString(R.string.nfc_action_message, key)) {
                startActivity(DeviceActions.openAbleIntent(this, "tool/$key"))
            }
        }
        val target = NfcStore.parseAbleUri(uri.toString()) ?: return finish()
        if (target is ButtonTarget.Catalog && ActionCatalog.find(target.actionId) == null) return finish()
        confirm(getString(R.string.nfc_action_message, label(target))) { run(target) }
    }

    private fun fromBinding(intent: Intent) {
        val tag = IntentCompat.getParcelableExtra(intent, NfcAdapter.EXTRA_TAG, Tag::class.java) ?: return finish()
        val binding = runCatching { NfcStore(this).binding(NfcStore.uidOf(tag.id)) }.getOrNull() ?: return finish()
        val name = binding.name.ifBlank { binding.uid }
        confirm(getString(R.string.nfc_action_bound_message, name, label(binding.target))) { run(binding.target) }
    }

    private fun confirm(message: String, onRun: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(R.string.nfc_action_title)
            .setMessage(message)
            .setPositiveButton(R.string.nfc_action_run) { _, _ -> onRun(); finish() }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /** Catalog actions run in place report every outcome; the rest goes through the button executor. */
    private fun run(target: ButtonTarget) {
        val app = applicationContext
        val action = (target as? ButtonTarget.Catalog)?.let { ActionCatalog.find(it.actionId) }
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        // Locked + requiresUnlock goes through the executor, which explains why it did not run.
        if (action != null && !(action.requiresUnlock && locked) && runCatching { action.route(app) }.getOrNull() == ActionRoute.RunInPlace) {
            app.ableContainer.applicationScope.launch { ActionRunner.execute(app, action, ReportMode.ALWAYS) }
        } else {
            ButtonActionExecutor(app).run(target)
        }
    }

    private fun label(target: ButtonTarget): String = when (target) {
        is ButtonTarget.Catalog -> ActionCatalog.find(target.actionId)?.let { getString(it.titleRes) } ?: target.actionId
        ButtonTarget.Camera -> getString(R.string.nfc_action_camera)
        is ButtonTarget.App -> appLabel(target.packageName)
        is ButtonTarget.Activity -> getString(R.string.nfc_action_activity, target.className.substringAfterLast('.'), appLabel(target.packageName))
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private companion object {
        val TOOL_KEY = Regex("^[a-z0-9_]+$")
    }
}
