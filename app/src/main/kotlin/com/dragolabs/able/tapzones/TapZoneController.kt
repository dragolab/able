package com.dragolabs.able.tapzones

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import com.dragolabs.able.actions.ActionCatalog
import com.dragolabs.able.actions.ActionRunner
import com.dragolabs.able.actions.ReportMode
import com.dragolabs.able.feature.tools.tapzones.TapGesture
import com.dragolabs.able.feature.tools.tapzones.TapZone
import com.dragolabs.able.feature.tools.tapzones.TapZoneSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * GEST-001: a transparent `TYPE_ACCESSIBILITY_OVERLAY` strip over the status bar, split in three
 * zones. Only present while the feature is on, at least one gesture is set, the screen is on, the
 * device is unlocked and the status bar is visible; a swipe down still opens the notification shade.
 */
internal class TapZoneController(private val service: AccessibilityService) {
    private val settings = TapZoneSettings(service)
    private val wm = service.getSystemService(WindowManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private val longMs = ViewConfiguration.getLongPressTimeout().toLong()
    private var view: View? = null
    private var statusBarVisible = true
    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    fun start() { settings.registerListener(listener); refresh() }
    fun stop() { settings.unregisterListener(listener); remove(); scope.cancel(); handler.removeCallbacksAndMessages(null) }

    fun refresh() {
        val wanted = settings.enabled && settings.anyConfigured() && power.isInteractive && !keyguard.isKeyguardLocked
        if (!wanted) remove() else if (view == null) add()
        view?.let { v -> val p = v.layoutParams as WindowManager.LayoutParams
            val flags = if (statusBarVisible) baseFlags else baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (p.flags != flags) { p.flags = flags; runCatching { wm.updateViewLayout(v, p) } } }
    }

    private val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

    @SuppressLint("ClickableViewAccessibility")
    private fun add() {
        val height = service.resources.getIdentifier("status_bar_height", "dimen", "android").let { if (it > 0) service.resources.getDimensionPixelSize(it) else (24 * service.resources.displayMetrics.density).toInt() }
        val v = View(service)
        v.setOnApplyWindowInsetsListener { _, insets ->
            val visible = insets.isVisible(WindowInsets.Type.statusBars()); if (visible != statusBarVisible) { statusBarVisible = visible; handler.post { refresh() } }; insets
        }
        var downX = 0f; var downY = 0f; var downT = 0L; var swiped = false; var pendingTap: Runnable? = null; var tapZone: TapZone? = null
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; downT = e.eventTime; swiped = false }
                MotionEvent.ACTION_MOVE -> if (!swiped && e.y - downY > slop * 2) { swiped = true; pendingTap?.let(handler::removeCallbacks); pendingTap = null; service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
                MotionEvent.ACTION_UP -> if (!swiped) {
                    val zone = zoneOf(downX, view.width)
                    if (e.eventTime - downT >= longMs) fire(zone, TapGesture.LONG)
                    else if (pendingTap != null && tapZone == zone) { handler.removeCallbacks(pendingTap!!); pendingTap = null; fire(zone, TapGesture.DOUBLE) }
                    else if (settings.get(zone, TapGesture.DOUBLE) == null) fire(zone, TapGesture.TAP)
                    else { tapZone = zone; val r = Runnable { pendingTap = null; fire(zone, TapGesture.TAP) }; pendingTap = r; handler.postDelayed(r, 300) }
                }
            }
            true
        }
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, baseFlags, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP }
        if (runCatching { wm.addView(v, lp) }.isSuccess) view = v
    }

    private fun zoneOf(x: Float, width: Int) = when { x < width / 3f -> TapZone.LEFT; x < width * 2f / 3f -> TapZone.CENTER; else -> TapZone.RIGHT }

    private fun fire(zone: TapZone, gesture: TapGesture) {
        val action = ActionCatalog.find(settings.get(zone, gesture)) ?: return
        scope.launch { ActionRunner.execute(service.applicationContext, action, ReportMode.FAILURES_ONLY) }
    }

    private fun remove() { view?.let { runCatching { wm.removeView(it) } }; view = null }
}
