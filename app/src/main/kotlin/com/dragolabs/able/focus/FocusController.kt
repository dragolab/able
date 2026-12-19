package com.dragolabs.able.focus

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.os.SystemClock
import com.dragolabs.able.feature.tools.focus.FocusConfig
import com.dragolabs.able.feature.tools.focus.FocusSettings
import java.util.Calendar
import java.lang.ref.WeakReference

/**
 * Focus mode (FOC-001/FOC-002): when a chosen app comes to the foreground, Able shows its own
 * pause screen (countdown, or "daily limit reached"). No overlay, nothing stored besides the
 * user's rules; usage is read only for apps that have a limit, with Usage access granted by the user.
 */
internal class FocusController(private val service: AccessibilityService) {
    private val settings = FocusSettings(service)
    private var config = FocusConfig()
    private val passUntil = HashMap<String, Long>()
    private var lastPackage: String? = null
    private var prompting = false
    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> config = settings.read() }

    fun start() { config = settings.read(); settings.registerListener(listener); FocusBridge.controller = this }
    fun stop() { settings.unregisterListener(listener); if (FocusBridge.controller === this) FocusBridge.controller = null }
    fun onScreenOff() { passUntil.clear(); lastPackage = null }

    fun onForeground(pkg: String) {
        val previous = lastPackage
        lastPackage = pkg
        if (pkg == service.packageName) return
        if (!config.enabled || pkg == previous) return
        val rule = config.rules.firstOrNull { it.packageName == pkg } ?: return
        val now = SystemClock.elapsedRealtime()
        if ((passUntil[pkg] ?: 0L) > now || prompting) return
        val limitReached = rule.limitMinutes > 0 && usedTodayMinutes(pkg) >= rule.limitMinutes
        prompting = true
        val intent = Intent(service, FocusPauseActivity::class.java)
            .putExtra(FocusPauseActivity.EXTRA_PACKAGE, pkg)
            .putExtra(FocusPauseActivity.EXTRA_SECONDS, if (limitReached) 0 else config.delaySeconds)
            .putExtra(FocusPauseActivity.EXTRA_LIMIT, limitReached)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        if (runCatching { service.startActivity(intent) }.isFailure) prompting = false
    }

    private fun usedTodayMinutes(pkg: String): Long = runCatching {
        val start = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        val stats = service.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(start, System.currentTimeMillis())
        (stats[pkg]?.totalTimeInForeground ?: 0L) / 60000
    }.getOrDefault(0L)

    fun onContinue(pkg: String, minutes: Int) { passUntil[pkg] = SystemClock.elapsedRealtime() + minutes * 60_000L; prompting = false }
    fun onCancelled() { prompting = false; service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
}

internal object FocusBridge {
    private var ref: WeakReference<FocusController>? = null
    var controller: FocusController?
        get() = ref?.get()
        set(value) { ref = value?.let(::WeakReference) }
}
