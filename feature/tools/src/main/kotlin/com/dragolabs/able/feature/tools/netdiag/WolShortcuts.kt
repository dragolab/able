package com.dragolabs.able.feature.tools.netdiag

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.dragolabs.able.feature.tools.R
import kotlin.concurrent.thread

/**
 * NET-004: a launcher shortcut per Wake-on-LAN device. The launcher starts this activity as Able
 * (pinned shortcuts run as their publisher, so it is not exported); it sends the packet, shows a
 * toast and closes without opening any screen.
 */
class WolShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getStringExtra(EXTRA_DEVICE_ID)
        val device = id?.let { WolStore(this).find(it) }
        if (device == null) {
            Toast.makeText(this, R.string.netdiag_wol_shortcut_missing, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val app = applicationContext
        thread(name = "able-wol") {
            val ok = sendMagicPacket(device)
            ContextCompat.getMainExecutor(app).execute {
                Toast.makeText(
                    app,
                    if (ok) app.getString(R.string.netdiag_wol_sent, device.name) else app.getString(R.string.netdiag_wol_failed),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
        finish()
    }

    companion object {
        const val EXTRA_DEVICE_ID = "com.dragolabs.able.extra.WOL_DEVICE"

        internal fun shortcutId(device: WolDevice) = "wol_" + device.id

        /** Asks the launcher to pin the shortcut; false when pinning is not supported. */
        internal fun requestPin(context: Context, device: WolDevice): Boolean {
            if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
            val intent = Intent(context, WolShortcutActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(EXTRA_DEVICE_ID, device.id)
            val info = ShortcutInfoCompat.Builder(context, shortcutId(device))
                .setShortLabel(device.name.take(24))
                .setLongLabel(context.getString(R.string.netdiag_wol_shortcut_long, device.name).take(48))
                .setIcon(IconCompat.createWithAdaptiveBitmap(icon(context)))
                .setIntent(intent)
                .build()
            return runCatching {
                if (ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).any { it.id == info.id }) {
                    ShortcutManagerCompat.updateShortcuts(context, listOf(info))
                } else {
                    ShortcutManagerCompat.requestPinShortcut(context, info, null)
                }
            }.getOrDefault(false)
        }

        /** Keeps a pinned shortcut's label current, or disables it when the device was deleted. */
        internal fun onDeviceChanged(context: Context, device: WolDevice, deleted: Boolean) {
            runCatching {
                val id = shortcutId(device)
                if (ShortcutManagerCompat.getShortcuts(context, ShortcutManagerCompat.FLAG_MATCH_PINNED).none { it.id == id }) return
                if (deleted) {
                    ShortcutManagerCompat.disableShortcuts(context, listOf(id), context.getString(R.string.netdiag_wol_shortcut_missing))
                } else {
                    requestPin(context, device)
                }
            }
        }

        private fun icon(context: Context): android.graphics.Bitmap {
            val px = (108 * context.resources.displayMetrics.density).toInt()
            val bmp = createBitmap(px, px)
            val c = Canvas(bmp)
            c.drawColor(Color.rgb(0x2E, 0x3A, 0x8C))
            val glyph = ContextCompat.getDrawable(context, R.drawable.netdiag_ic_power) ?: return bmp
            val g = px * 44 / 108
            val o = (px - g) / 2
            glyph.setBounds(o, o, o + g, o + g)
            glyph.setTint(Color.WHITE)
            glyph.draw(c)
            return bmp
        }
    }
}
