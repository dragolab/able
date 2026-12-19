package com.dragolabs.able.focus

import android.app.Activity
import android.os.Bundle
import android.os.CountDownTimer
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.dragolabs.able.R

/** FOC-001/002 pause screen: breathe for a few seconds, then choose to continue or go back to the home screen. */
class FocusPauseActivity : Activity() {
    private var timer: CountDownTimer? = null
    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE).orEmpty()
        val seconds = intent.getIntExtra(EXTRA_SECONDS, 10)
        val limit = intent.getBooleanExtra(EXTRA_LIMIT, false)
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val title = TextView(this).apply { textSize = 22f; gravity = Gravity.CENTER; text = getString(if (limit) R.string.focus_limit_title else R.string.focus_pause_title, label) }
        val countdown = TextView(this).apply { textSize = 40f; gravity = Gravity.CENTER; setPadding(0, pad, 0, pad) }
        val cont = Button(this).apply { text = getString(R.string.focus_continue); isEnabled = seconds == 0 }
        val back = Button(this).apply { text = getString(R.string.focus_not_now) }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(pad, pad, pad, pad)
            addView(title); if (seconds > 0) addView(countdown); addView(cont); addView(back)
        })
        cont.setOnClickListener { done = true; FocusBridge.controller?.onContinue(pkg, if (limit) 10 else 5); finish() }
        back.setOnClickListener { done = true; FocusBridge.controller?.onCancelled(); finish() }
        if (seconds > 0) {
            timer = object : CountDownTimer(seconds * 1000L, 250) {
                override fun onTick(ms: Long) { countdown.text = getString(R.string.focus_breathe, (ms / 1000 + 1).toInt()) }
                override fun onFinish() { countdown.text = ""; cont.isEnabled = true }
            }.start()
        }
    }

    override fun onBackPressed() { done = true; FocusBridge.controller?.onCancelled(); finish() }

    override fun onDestroy() {
        timer?.cancel()
        if (!done) FocusBridge.controller?.onCancelled()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PACKAGE = "pkg"; const val EXTRA_SECONDS = "seconds"; const val EXTRA_LIMIT = "limit"
    }
}
