package com.dragolabs.able.focus

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.dragolabs.able.applock.ForegroundPackages
import com.dragolabs.able.feature.tools.focus.FocusConfig
import com.dragolabs.able.feature.tools.focus.FocusDecision
import com.dragolabs.able.feature.tools.focus.FocusGate
import com.dragolabs.able.feature.tools.focus.FocusPolicy
import com.dragolabs.able.feature.tools.focus.FocusSection
import com.dragolabs.able.feature.tools.focus.FocusSettings
import java.lang.ref.WeakReference
import java.util.Calendar
import com.dragolabs.able.feature.tools.R as ToolsR

/**
 * Focus (FOC-001..FOC-005): when a chosen app comes to the foreground, Able shows its own pause or
 * block screen; inside a few known apps it can close short-video sections.
 *
 * Root cause of the 0.12 "no pause screen" bug: the controller kept a `prompting` flag that was
 * set before `startActivity` and cleared only by the pause screen's buttons. A start that Android
 * accepted but never showed (an app's own launch covering it, a start while the keyguard was up)
 * left the flag set, and from then on no app was ever paused until the service restarted. The
 * pause screen's own window also counted as an app change, and its `noHistory` + `onDestroy` path
 * sent the user home whenever the app's launch covered it. Now [FocusGate] tracks the prompt,
 * times it out when it does not appear, re-shows it when the app covers it, and keeps the user's
 * "Continue" for the whole visit so it never loops.
 *
 * Usage access is read only for apps with a daily limit. Nothing is stored or sent.
 */
internal class FocusController(
    private val service: AccessibilityService,
    private val packages: ForegroundPackages,
) {
    private val settings = FocusSettings(service)
    private val handler = Handler(Looper.getMainLooper())
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val gate = FocusGate()
    private var config = FocusConfig()
    private var lastPrompt: Intent? = null
    private var sectionPackage: String? = null
    private var sectionCooldownUntil = 0L
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> config = settings.read() }

    private val watchdog = Runnable {
        val pkg = gate.pendingPackage ?: return@Runnable
        if (gate.isStale(SystemClock.elapsedRealtime())) {
            Log.w(TAG, "Pause screen did not appear for $pkg")
            gate.onPromptFailed(pkg)
        }
    }

    private val sectionCheck = Runnable { checkSections() }

    fun start() {
        config = settings.read()
        settings.registerListener(listener)
        FocusBridge.controller = this
    }

    fun stop() {
        settings.unregisterListener(listener)
        handler.removeCallbacksAndMessages(null)
        if (FocusBridge.controller === this) FocusBridge.controller = null
        FocusBridge.finishPrompt()
    }

    fun onScreenOff() {
        gate.onScreenOff()
        handler.removeCallbacks(watchdog)
        FocusBridge.finishPrompt()
    }

    /** After unlock the chosen app may already be in front without a new window event. */
    fun onUserPresent() {
        if (!config.enabled) return
        handler.postDelayed({
            val pkg = runCatching { service.rootInActiveWindow?.packageName?.toString() }.getOrNull() ?: return@postDelayed
            if (pkg != packages.launcherPackage) onForeground(pkg)
        }, USER_PRESENT_DELAY_MS)
    }

    fun onForeground(pkg: String) {
        sectionPackage = pkg
        if (!config.enabled) return
        val pendingBefore = gate.pendingPackage
        val now = SystemClock.elapsedRealtime()
        val action = gate.onForeground(pkg, packages.leavesPrevious(pkg), now)
        // The user left the prompt (home, recents, another app): close it without acting.
        if (pendingBefore != null && gate.pendingPackage == null) FocusBridge.finishPrompt()
        when (action) {
            FocusGate.Action.NONE -> Unit
            FocusGate.Action.REFRONT -> lastPrompt?.let(::launch)
            FocusGate.Action.EVALUATE -> evaluate(pkg)
        }
    }

    private fun evaluate(pkg: String) {
        if (pkg == service.packageName) return
        val rule = config.rule(pkg) ?: return
        // Never cover the keyguard; onUserPresent re-checks after unlock.
        if (keyguard?.isKeyguardLocked == true) return
        val cal = Calendar.getInstance()
        val isoDay = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val used = if (rule.limitMinutes > 0) usedTodayMinutes(pkg) else null
        val decision = FocusPolicy.decide(rule, isoDay, minute, used)
        if (decision == FocusDecision.NONE) {
            gate.allow(pkg)
            return
        }
        val intent = Intent(service, FocusPauseActivity::class.java)
            .putExtra(FocusPauseActivity.EXTRA_PACKAGE, pkg)
            .putExtra(FocusPauseActivity.EXTRA_KIND, decision.name)
            .putExtra(FocusPauseActivity.EXTRA_SECONDS, config.delaySeconds)
            .putExtra(FocusPauseActivity.EXTRA_BREATHING, config.breathing)
            .putExtra(FocusPauseActivity.EXTRA_USED, used ?: 0L)
            .putExtra(FocusPauseActivity.EXTRA_LIMIT, rule.limitMinutes)
            .putExtra(FocusPauseActivity.EXTRA_UNTIL, if (decision == FocusDecision.SCHEDULE) rule.schedule?.endMinute ?: -1 else -1)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
        lastPrompt = intent
        gate.onPromptStarted(pkg, SystemClock.elapsedRealtime())
        launch(intent)
    }

    private fun launch(intent: Intent) {
        val pkg = intent.getStringExtra(FocusPauseActivity.EXTRA_PACKAGE) ?: return
        if (runCatching { service.startActivity(intent) }.isFailure) {
            Log.w(TAG, "Could not start the pause screen for $pkg")
            gate.onPromptFailed(pkg)
            return
        }
        handler.removeCallbacks(watchdog)
        handler.postDelayed(watchdog, FocusGate.SHOWN_TIMEOUT_MS + 100)
    }

    private fun usedTodayMinutes(pkg: String): Long? = runCatching {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val stats = service.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(start, System.currentTimeMillis())
        // An empty result means Usage access is missing: the limit cannot be checked.
        if (stats.isEmpty()) null else (stats[pkg]?.totalTimeInForeground ?: 0L) / 60_000
    }.getOrNull()

    // region In-app sections (FOC-005)

    /** Window content or state changes; only the chosen apps with section blocking are inspected. */
    fun onSectionEvent(event: AccessibilityEvent) {
        if (!config.enabled) return
        val pkg = event.packageName?.toString() ?: return
        val section = FocusSection.forPackage(pkg) ?: return
        if (config.rule(pkg)?.blockSections != true) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            FocusSection.matches(section, null, event.className?.toString())
        ) {
            closeSection(section)
            return
        }
        handler.removeCallbacks(sectionCheck)
        handler.postDelayed(sectionCheck, SECTION_DEBOUNCE_MS)
    }

    private fun checkSections() {
        val root = runCatching { service.rootInActiveWindow }.getOrNull() ?: return
        val pkg = root.packageName?.toString() ?: return
        val section = FocusSection.forPackage(pkg) ?: return
        if (config.rule(pkg)?.blockSections != true) return
        if (containsSection(root, pkg, section)) closeSection(section)
    }

    private fun containsSection(root: AccessibilityNodeInfo, pkg: String, section: FocusSection): Boolean {
        for (fragment in section.idFragments.filter { it.startsWith(":id/") }) {
            val found = runCatching { root.findAccessibilityNodeInfosByViewId(pkg + fragment) }.getOrNull().orEmpty()
            if (found.any { it.isVisibleToUser }) return true
        }
        val loose = section.idFragments.any { !it.startsWith(":id/") } || section.classFragments.isNotEmpty()
        if (!loose) return false
        // Bounded walk for sections without a stable full ID.
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisibleToUser && FocusSection.matches(section, node.viewIdResourceName, node.className?.toString())) return true
            for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
        }
        return false
    }

    private fun closeSection(section: FocusSection) {
        val now = SystemClock.elapsedRealtime()
        if (now < sectionCooldownUntil) return
        sectionCooldownUntil = now + SECTION_COOLDOWN_MS
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        val label = service.getString(sectionLabel(section))
        Toast.makeText(service, service.getString(ToolsR.string.focus_section_closed, label), Toast.LENGTH_SHORT).show()
    }

    // endregion

    // region Results from FocusPauseActivity

    fun onShown(pkg: String) {
        gate.onPromptShown(pkg)
        handler.removeCallbacks(watchdog)
    }

    /** [bypass]: the user opened the app despite a limit or schedule, for a few minutes. */
    fun onContinue(pkg: String, bypass: Boolean) {
        val until = if (bypass) SystemClock.elapsedRealtime() + BYPASS_MS else Long.MAX_VALUE
        gate.onContinue(pkg, until)
        lastPrompt = null
    }

    fun onNotNow(pkg: String) {
        gate.onNotNow(pkg)
        lastPrompt = null
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
    }

    /** The screen went away without a choice (covered, or closed by the system). */
    fun onClosed(pkg: String) {
        if (gate.pendingPackage == pkg) gate.onPromptFailed(pkg)
    }

    // endregion

    companion object {
        private const val TAG = "AbleFocus"
        private const val USER_PRESENT_DELAY_MS = 300L
        private const val SECTION_DEBOUNCE_MS = 250L
        private const val SECTION_COOLDOWN_MS = 1_500L
        private const val MAX_NODES = 400
        const val BYPASS_MS = 5 * 60_000L

        fun sectionLabel(section: FocusSection): Int = when (section) {
            FocusSection.YOUTUBE_SHORTS -> ToolsR.string.focus_section_shorts
            FocusSection.INSTAGRAM_REELS -> ToolsR.string.focus_section_instagram
            FocusSection.FACEBOOK_REELS -> ToolsR.string.focus_section_facebook
            FocusSection.TIKTOK_FEED -> ToolsR.string.focus_section_tiktok
        }
    }
}

/** In-process link between [FocusPauseActivity] and the running controller (main thread only). */
internal object FocusBridge {
    private var ref: WeakReference<FocusController>? = null
    private var activity: WeakReference<FocusPauseActivity>? = null

    var controller: FocusController?
        get() = ref?.get()
        set(value) { ref = value?.let(::WeakReference) }

    fun attach(a: FocusPauseActivity?) { activity = a?.let(::WeakReference) }

    fun finishPrompt() { activity?.get()?.closeQuietly() }
}
