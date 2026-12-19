package com.dragolabs.able.buttons

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.widget.Toast
import com.dragolabs.able.feature.tools.buttons.BarSwipe
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * GEST-002: a horizontal swipe along the status bar adjusts the screen brightness or the media
 * volume. The full bar width spans the whole range. Brightness needs "Modify system settings"
 * (granted from the tool); without it the swipe shows a hint and changes nothing.
 */
internal class StatusBarSwipe(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    /** Current level as a 0..1 fraction, or null when the setting cannot be changed. */
    fun begin(mode: BarSwipe): Float? = when (mode) {
        BarSwipe.NONE -> null
        BarSwipe.VOLUME -> audio?.takeIf { !it.isVolumeFixed }?.let {
            val max = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            it.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
        BarSwipe.BRIGHTNESS -> if (!Settings.System.canWrite(context)) {
            Toast.makeText(context, com.dragolabs.able.feature.tools.R.string.buttons_bar_brightness_missing, Toast.LENGTH_SHORT).show()
            null
        } else {
            runCatching {
                val resolver = context.contentResolver
                // Adaptive brightness would override a manual level: the user's swipe switches to manual.
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val raw = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
                // Perceptual scale: equal swipe distances look like equal brightness steps.
                raw.coerceIn(0f, 1f).pow(1f / GAMMA)
            }.getOrNull()
        }
    }

    fun adjust(mode: BarSwipe, start: Float, deltaFraction: Float) {
        val level = (start + deltaFraction).coerceIn(0f, 1f)
        when (mode) {
            BarSwipe.NONE -> Unit
            BarSwipe.VOLUME -> audio?.let {
                val max = it.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (level * max).roundToInt()
                if (target != it.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                    runCatching { it.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI) }
                }
            }
            BarSwipe.BRIGHTNESS -> runCatching {
                val value = (level.pow(GAMMA) * 254).roundToInt() + 1
                Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
            }
        }
    }

    private companion object {
        const val GAMMA = 2.2f
    }
}
