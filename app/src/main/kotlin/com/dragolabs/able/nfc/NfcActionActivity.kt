package com.dragolabs.able.nfc

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.dragolabs.able.R
import com.dragolabs.able.actions.ActionCatalog
import com.dragolabs.able.actions.ActionRunner
import com.dragolabs.able.actions.ReportMode
import com.dragolabs.able.system.DeviceActions
import kotlinx.coroutines.launch

/**
 * NFC-002: runs an Able catalog action or opens a tool when a tag written by Able is scanned
 * (`able://action/<id>`, `able://tool/<key>`). Not BROWSABLE, so web pages cannot trigger it, and the
 * user confirms every run: a tag can be written by anyone.
 */
class NfcActionActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val kind = uri?.host
        val id = uri?.pathSegments?.firstOrNull()
        if (uri?.scheme != "able" || id == null) return finish()
        val action = if (kind == "action") ActionCatalog.find(id) else null
        if (kind == "action" && action == null) return finish()
        val label = action?.let { getString(it.titleRes) } ?: id
        AlertDialog.Builder(this)
            .setTitle(R.string.nfc_action_title)
            .setMessage(getString(R.string.nfc_action_message, label))
            .setPositiveButton(R.string.nfc_action_run) { _, _ ->
                if (action != null) {
                    lifecycleScope.launch { ActionRunner.execute(applicationContext, action, ReportMode.ALWAYS); finish() }
                } else {
                    startActivity(DeviceActions.openAbleIntent(this, "tool/$id")); finish()
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
