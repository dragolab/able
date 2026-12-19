package com.dragolabs.able.feature.tools.nfctools

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.dragolabs.able.core.common.AbleResult
import com.dragolabs.able.core.data.ableContainer
import com.dragolabs.able.core.model.ActionExecutionStatus
import kotlinx.coroutines.delay

/**
 * Turns NFC on from the NFC tool with Able's own switch (the same path as the NFC tile and
 * catalog action: NfcAdapter.enable() with WRITE_SECURE_SETTINGS, self-granted through Shizuku
 * when needed), then reads the adapter back. Without that access the caller opens Android's NFC
 * settings instead.
 */
internal object NfcEnabler {
    enum class Result { ENABLED, UNVERIFIED, FAILED, NEEDS_SETTINGS }

    fun canEnableDirectly(context: Context): Boolean =
        runCatching { context.ableContainer.secureSettings.canToggleNfcDirectly() }.getOrDefault(false)

    suspend fun enable(context: Context): Result {
        val container = context.ableContainer
        val settings = container.secureSettings
        if (!settings.canToggleNfcDirectly()) return Result.NEEDS_SETTINGS
        if (settings.isNfcEnabled() == true) return Result.ENABLED
        val accepted = settings.setNfcEnabled(true) is AbleResult.Success
        val result = if (!accepted) {
            Result.FAILED
        } else {
            var on = false
            for (step in 0 until READ_BACK_STEPS) {
                if (settings.isNfcEnabled() == true) { on = true; break }
                delay(READ_BACK_INTERVAL_MS)
            }
            if (on) Result.ENABLED else Result.UNVERIFIED
        }
        runCatching {
            container.actionLog.log(
                ACTION_ID,
                when (result) {
                    Result.ENABLED -> ActionExecutionStatus.SUCCESS
                    Result.UNVERIFIED -> ActionExecutionStatus.ATTEMPTED
                    else -> ActionExecutionStatus.FAILED
                },
                "NFC tool: NfcAdapter.enable(); read back = ${settings.isNfcEnabled()}",
            )
        }
        return result
    }

    fun settingsIntent(): Intent = Intent(Settings.ACTION_NFC_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private const val ACTION_ID = "nfc"
    private const val READ_BACK_STEPS = 24
    private const val READ_BACK_INTERVAL_MS = 250L
}
