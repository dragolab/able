package com.dragolabs.able.focus

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dragolabs.able.R
import com.dragolabs.able.actions.ui.AbleActivityTheme
import com.dragolabs.able.core.designsystem.component.ExpressiveIcon
import com.dragolabs.able.core.designsystem.component.focusRing
import com.dragolabs.able.core.designsystem.component.rememberAbleHaptics
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.focus.FocusDecision
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar

/**
 * FOC-001..FOC-004 pause / block screen, started only by the Accessibility service. Mindful pause:
 * a countdown (with an optional breathing animation) before "Continue". Daily limit and scheduled
 * block: "Close" or, after a wait, "Open for 5 minutes", so Focus never traps the user.
 */
class FocusPauseActivity : ComponentActivity() {
    private var request by mutableStateOf<Request?>(null)
    private var decided = false

    private data class Request(
        val pkg: String,
        val label: String,
        val kind: FocusDecision,
        val seconds: Int,
        val breathing: Boolean,
        val used: Long,
        val limit: Int,
        val untilMinute: Int,
        val id: Long = System.nanoTime(),
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        FocusBridge.attach(this)
        if (!read(intent)) return
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { notNow() }
        })
        setContent {
            AbleActivityTheme {
                request?.let { r -> PauseScreen(r, onContinue = ::continueToApp, onNotNow = ::notNow) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val next = intent.getStringExtra(EXTRA_PACKAGE)
        // Re-shown for the same app (its launch covered this screen): keep the running countdown.
        if (next != null && next != request?.pkg) {
            decided = false
            read(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        request?.let { FocusBridge.controller?.onShown(it.pkg) }
    }

    override fun onDestroy() {
        val r = request
        if (!decided && r != null && !isChangingConfigurations) FocusBridge.controller?.onClosed(r.pkg)
        FocusBridge.attach(null)
        super.onDestroy()
    }

    /** Closed by the service because the user left (home, another app, screen off). */
    fun closeQuietly() {
        decided = true
        finish()
    }

    private fun read(intent: Intent): Boolean {
        val pkg = intent.getStringExtra(EXTRA_PACKAGE)
        if (pkg == null || FocusBridge.controller == null) {
            decided = true
            finish()
            return false
        }
        val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val kind = runCatching { FocusDecision.valueOf(intent.getStringExtra(EXTRA_KIND).orEmpty()) }.getOrDefault(FocusDecision.PAUSE)
        val reduceMotion = runCatching { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
        request = Request(
            pkg = pkg,
            label = label,
            kind = kind,
            seconds = intent.getIntExtra(EXTRA_SECONDS, 10).coerceIn(0, 60),
            breathing = intent.getBooleanExtra(EXTRA_BREATHING, true) && !reduceMotion,
            used = intent.getLongExtra(EXTRA_USED, 0L),
            limit = intent.getIntExtra(EXTRA_LIMIT, 0),
            untilMinute = intent.getIntExtra(EXTRA_UNTIL, -1),
        )
        return true
    }

    private fun continueToApp() {
        val r = request ?: return
        decided = true
        FocusBridge.controller?.onContinue(r.pkg, bypass = r.kind != FocusDecision.PAUSE)
        finish()
    }

    private fun notNow() {
        val r = request
        decided = true
        if (r != null) FocusBridge.controller?.onNotNow(r.pkg)
        finish()
    }

    companion object {
        const val EXTRA_PACKAGE = "pkg"
        const val EXTRA_KIND = "kind"
        const val EXTRA_SECONDS = "seconds"
        const val EXTRA_BREATHING = "breathing"
        const val EXTRA_USED = "used"
        const val EXTRA_LIMIT = "limit"
        const val EXTRA_UNTIL = "until"
        private const val BYPASS_WAIT_S = 15
    }

    @Composable
    private fun PauseScreen(r: Request, onContinue: () -> Unit, onNotNow: () -> Unit) {
        val haptics = rememberAbleHaptics()
        val wait = if (r.kind == FocusDecision.PAUSE) r.seconds else BYPASS_WAIT_S
        var left by remember(r.id) { mutableIntStateOf(wait) }
        LaunchedEffect(r.id) {
            while (left > 0) {
                delay(1_000)
                left--
            }
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(AbleSpacing.xl), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AbleSpacing.lg),
                modifier = Modifier.widthIn(max = 480.dp),
            ) {
                if (r.kind == FocusDecision.PAUSE && r.breathing) {
                    Breathing(left > 0)
                } else {
                    ExpressiveIcon(
                        icon = when (r.kind) {
                            FocusDecision.LIMIT -> Icons.Rounded.HourglassBottom
                            FocusDecision.SCHEDULE -> Icons.Rounded.EventBusy
                            else -> Icons.Rounded.SelfImprovement
                        },
                        shape = MaterialShapes.Cookie9Sided,
                        size = 96.dp,
                        iconSize = 48.dp,
                    )
                }
                Text(
                    stringResource(
                        when (r.kind) {
                            FocusDecision.LIMIT -> R.string.focus_limit_title
                            FocusDecision.SCHEDULE -> R.string.focus_schedule_title
                            else -> R.string.focus_pause_title
                        },
                        r.label,
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                when (r.kind) {
                    FocusDecision.LIMIT -> Body(stringResource(R.string.focus_limit_body, r.used.toInt(), r.limit))
                    FocusDecision.SCHEDULE -> Body(
                        if (r.untilMinute >= 0) stringResource(R.string.focus_schedule_body, timeOf(r.untilMinute)) else stringResource(R.string.focus_schedule_body_plain),
                    )
                    else -> Unit
                }
                if (left > 0) {
                    Text(
                        if (r.kind == FocusDecision.PAUSE) stringResource(R.string.focus_breathe, left) else pluralStringResource(R.plurals.focus_bypass_wait, left, left),
                        style = if (r.kind == FocusDecision.PAUSE) MaterialTheme.typography.displaySmall else MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(AbleSpacing.sm), modifier = Modifier.fillMaxWidth()) {
                    if (r.kind == FocusDecision.PAUSE) {
                        Button(onClick = { haptics.click(); onNotNow() }, modifier = Modifier.fillMaxWidth().focusRing()) {
                            Text(stringResource(R.string.focus_not_now))
                        }
                        OutlinedButton(onClick = { haptics.click(); onContinue() }, enabled = left == 0, modifier = Modifier.fillMaxWidth().focusRing()) {
                            Text(stringResource(R.string.focus_continue_to, r.label), maxLines = 1)
                        }
                    } else {
                        Button(onClick = { haptics.click(); onNotNow() }, modifier = Modifier.fillMaxWidth().focusRing()) {
                            Text(stringResource(R.string.focus_close))
                        }
                        OutlinedButton(onClick = { haptics.click(); onContinue() }, enabled = left == 0, modifier = Modifier.fillMaxWidth().focusRing()) {
                            Text(stringResource(R.string.focus_open_anyway))
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Body(text: String) {
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    /** 4 s in, 4 s out; the label follows the circle. */
    @Composable
    private fun Breathing(running: Boolean) {
        val transition = rememberInfiniteTransition(label = "breath")
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BREATH_MS, easing = LinearEasing), RepeatMode.Restart),
            label = "phase",
        )
        val inhale = phase < 0.5f
        val t = if (inhale) phase * 2f else (1f - phase) * 2f
        val eased = (1f - kotlin.math.cos(t * Math.PI.toFloat())) / 2f
        val scale = if (running) 0.6f + 0.4f * eased else 1f
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AbleSpacing.md)) {
            Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier.size(180.dp).scale(scale),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(Icons.Rounded.SelfImprovement, contentDescription = null, modifier = Modifier.size(64.dp))
                    }
                }
            }
            if (running) {
                Text(
                    stringResource(if (inhale) R.string.focus_breathe_in else R.string.focus_breathe_out),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }

    private fun timeOf(minute: Int): String {
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minute / 60); set(Calendar.MINUTE, minute % 60) }
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(cal.time)
    }
}

private const val BREATH_MS = 8_000
