package com.dragolabs.able.buttons

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import com.dragolabs.able.feature.tools.buttons.ButtonGesture
import com.dragolabs.able.feature.tools.buttons.ButtonMapperConfig
import com.dragolabs.able.feature.tools.buttons.ButtonMapperSettings

/**
 * GEST-001, part of Shortcuts and gestures: a transparent `TYPE_ACCESSIBILITY_OVERLAY` strip over
 * the status bar split in three zones, recognising a double tap or a hold per zone and running the
 * target assigned in [ButtonMapperSettings] through the same [ButtonActionExecutor] as the volume
 * keys. The strip exists only while a status-bar gesture is assigned, the screen is on, the device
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
    private val doubleMs = ViewConfiguration.getDoubleTapTimeout().toLong() + 100
    private var config = ButtonMapperConfig()
    private var view: View? = null
    private var statusBarVisible = true
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> config = settings.read(); refresh() }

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
        var held = false
        var lastTapAt = 0L
        var lastTapZone = -1
        val longPress = Runnable {
            held = true
            fire(v, zoneOf(downX, v.width), double = false)
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; swiped = false; held = false
                    handler.postDelayed(longPress, longMs)
                }
                MotionEvent.ACTION_MOVE -> if (!swiped && (e.y - downY > slop * 2 || kotlin.math.abs(e.x - downX) > slop * 2)) {
                    swiped = true
                    handler.removeCallbacks(longPress)
                    if (e.y - downY > slop * 2) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (!swiped && !held) {
                        val zone = zoneOf(downX, v.width)
                        if (zone == lastTapZone && e.eventTime - lastTapAt <= doubleMs) {
                            lastTapAt = 0L
                            fire(v, zone, double = true)
                        } else {
                            lastTapAt = e.eventTime
                            lastTapZone = zone
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            BASE_FLAGS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP }
        if (runCatching { wm.addView(v, lp) }.isSuccess) view = v
    }

    private fun zoneOf(x: Float, width: Int) = when {
        x < width / 3f -> 0
        x < width * 2f / 3f -> 1
        else -> 2
    }

    private fun fire(v: View, zone: Int, double: Boolean) {
        val gesture = if (double) DOUBLES[zone] else LONGS[zone]
        val target = config.mappings[gesture] ?: return
        if (config.haptic) v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        executor.run(target)
    }

    private fun remove() {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }

    private companion object {
        const val BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        val DOUBLES = listOf(ButtonGesture.BAR_LEFT_DOUBLE, ButtonGesture.BAR_CENTER_DOUBLE, ButtonGesture.BAR_RIGHT_DOUBLE)
        val LONGS = listOf(ButtonGesture.BAR_LEFT_LONG, ButtonGesture.BAR_CENTER_LONG, ButtonGesture.BAR_RIGHT_LONG)
    }
}
