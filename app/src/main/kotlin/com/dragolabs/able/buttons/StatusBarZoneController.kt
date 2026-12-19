package com.dragolabs.able.buttons

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import com.dragolabs.able.feature.tools.buttons.BarSwipe
import com.dragolabs.able.feature.tools.buttons.BarTapMachine
import com.dragolabs.able.feature.tools.buttons.ButtonGesture
import com.dragolabs.able.feature.tools.buttons.ButtonMapperConfig
import com.dragolabs.able.feature.tools.buttons.ButtonMapperSettings
import com.dragolabs.able.feature.tools.buttons.barZoneAt

/**
 * GEST-001/GEST-002, part of Shortcuts and gestures: a transparent `TYPE_ACCESSIBILITY_OVERLAY`
 * strip over the status bar split in one to three zones, recognising single (opt-in), double and
 * triple taps and a hold per zone ([BarTapMachine]) and running the target assigned in
 * [ButtonMapperSettings] through the same [ButtonActionExecutor] as the volume keys. A horizontal
 * swipe can adjust brightness or media volume ([StatusBarSwipe]). The strip exists only while a status-bar gesture is assigned, the screen is on, the device
 * is unlocked and the status bar is visible; a swipe down still opens the notification shade.
 */
internal class StatusBarZoneController(private val service: AccessibilityService) {
    private val settings = ButtonMapperSettings(service)
    private val executor = ButtonActionExecutor(service)
    private val wm = service.getSystemService(WindowManager::class.java)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private val longMs = ViewConfiguration.getLongPressTimeout().toLong()
    private val tapWindowMs = ViewConfiguration.getDoubleTapTimeout().toLong() + 100
    private val taps = BarTapMachine(tapWindowMs, ::maxTaps)
    private val swipe = StatusBarSwipe(service)
    private var tapTimeout: Runnable = Runnable { }
    private var config = ButtonMapperConfig()
    private var view: View? = null
    private var statusBarVisible = true
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ButtonMapperSettings.KEY_LAST_DETECTED) return@OnSharedPreferenceChangeListener
        config = settings.read()
        taps.reset()
        refresh()
    }

    fun start() {
        config = settings.read()
        settings.registerListener(listener)
        refresh()
    }

    fun stop() {
        settings.unregisterListener(listener)
        remove()
        handler.removeCallbacksAndMessages(null)
    }

    fun refresh() {
        val wanted = config.barActive && power.isInteractive && !keyguard.isKeyguardLocked
        if (!wanted) remove() else if (view == null) add()
        val v = view ?: return
        val p = v.layoutParams as WindowManager.LayoutParams
        val flags = if (statusBarVisible) BASE_FLAGS else BASE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (p.flags != flags) {
            p.flags = flags
            runCatching { wm.updateViewLayout(v, p) }
        }
    }

    @SuppressLint("ClickableViewAccessibility", "DiscouragedApi")
    private fun add() {
        val res = service.resources
        val id = res.getIdentifier("status_bar_height", "dimen", "android")
        val height = if (id > 0) res.getDimensionPixelSize(id) else (24 * res.displayMetrics.density).toInt()
        val v = View(service)
        v.setOnApplyWindowInsetsListener { _, insets ->
            val visible = insets.isVisible(WindowInsets.Type.statusBars())
            if (visible != statusBarVisible) {
                statusBarVisible = visible
                handler.post { refresh() }
            }
            insets
        }
        var downX = 0f
        var downY = 0f
        var swiped = false
        var adjusting = false
        var held = false
        var startLevel = 0f
        val longPress = Runnable {
            held = true
            fire(v, barZoneAt(downX, v.width, config.barZoneCount, config.barSplit), 0)
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; swiped = false; adjusting = false; held = false
                    val zone = barZoneAt(downX, v.width, config.barZoneCount, config.barSplit)
                    if (wants(zone, 0)) handler.postDelayed(longPress, longMs)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.x - downX
                    val dy = e.y - downY
                    if (adjusting) {
                        swipe.adjust(config.barSwipe, startLevel, dx / v.width.coerceAtLeast(1))
                    } else if (!swiped && !held && (dy > slop * 2 || kotlin.math.abs(dx) > slop * 2)) {
                        swiped = true
                        handler.removeCallbacks(longPress)
                        if (dy > slop * 2 && dy >= kotlin.math.abs(dx)) {
                            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                        } else if (config.barSwipe != BarSwipe.NONE && kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            taps.reset()
                            startLevel = swipe.begin(config.barSwipe) ?: return@setOnTouchListener true
                            adjusting = true
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (!swiped && !held) {
                        val zone = barZoneAt(downX, v.width, config.barZoneCount, config.barSplit)
                        val result = taps.onTap(zone, e.eventTime)
                        result.fire.forEach { (z, n) -> fire(v, z, n) }
                        handler.removeCallbacks(tapTimeout)
                        result.waitUntil?.let { handler.postAtTime(tapTimeout, it + 1) }
                    }
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            true
        }
        tapTimeout = Runnable { taps.onTimeout(SystemClock.uptimeMillis())?.let { (z, n) -> fire(v, z, n) } }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            BASE_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP }
        if (runCatching { wm.addView(v, lp) }.isSuccess) view = v
    }

    /** In test mode every gesture of a zone in use is reported; otherwise only assigned ones run. */
    private fun wants(zone: Int, count: Int): Boolean {
        val gesture = ButtonGesture.bar(zone, count) ?: return false
        if (config.testMode) return zone in config.barZones && (count != 1 || config.barSingleTap)
        return gesture in config.barMappings
    }

    private fun maxTaps(zone: Int): Int = (3 downTo 1).firstOrNull { wants(zone, it) } ?: 0

    private fun fire(v: View, zone: Int, count: Int) {
        if (!wants(zone, count)) return
        val gesture = ButtonGesture.bar(zone, count) ?: return
        if (config.haptic) v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        if (config.testMode) {
            settings.reportDetected(gesture, System.currentTimeMillis(), true)
            return
        }
        settings.reportDetected(gesture, System.currentTimeMillis(), false)
        config.barMappings[gesture]?.let(executor::run)
    }

    private fun remove() {
        handler.removeCallbacks(tapTimeout)
        taps.reset()
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    private companion object {
        const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
    }
}
