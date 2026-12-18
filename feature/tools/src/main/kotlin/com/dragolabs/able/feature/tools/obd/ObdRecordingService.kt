package com.dragolabs.able.feature.tools.obd

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dragolabs.able.feature.tools.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Foreground service (type `connectedDevice`, plus `location` when GPS logging is on) that keeps
 * the OBD link and the CSV recording alive while the screen is off or Able is in the background.
 * Started only by an explicit "Start recording" action; the notification has a Stop action.
 */
class ObdRecordingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var locationListener: LocationListener? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            ObdManager.stopRecording()
            shutdown()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        started = true
        ensureChannel(this)
        val rec = ObdManager.recording.value
        val gps = rec.gps && hasLocation()
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (gps) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(0), type)
        } catch (e: Exception) {
            // SecurityException (missing prerequisite permission) or ForegroundServiceStartNotAllowedException.
            ObdManager.log("Recording service could not start in foreground: ${e.message}")
            ObdManager.stopRecording()
            stopSelf()
            return START_NOT_STICKY
        }
        if (gps) startGps()
        scope.launch {
            ObdManager.recording.collectLatest { r ->
                if (!r.active) {
                    shutdown()
                } else {
                    updateNotification(r.rows)
                }
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") // POST_NOTIFICATIONS is checked on the first line.
    private fun updateNotification(rows: Int) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(rows))
        } catch (_: SecurityException) {
            // Permission revoked meanwhile: the foreground notification keeps its last text.
        }
    }

    private fun hasLocation() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun startGps() {
        val lm = getSystemService(LocationManager::class.java) ?: return
        val listener = LocationListener { loc: Location ->
            ObdManager.gps.value = GpsFix(loc.latitude, loc.longitude, if (loc.hasSpeed()) loc.speed * 3.6 else null, System.currentTimeMillis())
        }
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
            locationListener = listener
        } catch (e: Exception) {
            ObdManager.log("GPS unavailable: ${e.message}")
        }
    }

    private fun shutdown() {
        locationListener?.let { l -> runCatching { getSystemService(LocationManager::class.java)?.removeUpdates(l) } }
        locationListener = null
        ObdManager.gps.value = null
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        locationListener?.let { l -> runCatching { getSystemService(LocationManager::class.java)?.removeUpdates(l) } }
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(rows: Int): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.obd_ic_notification)
        .setContentTitle(getString(R.string.obd_rec_notif_title))
        .setContentText(getString(R.string.obd_rec_notif_text, rows))
        .setContentIntent(openToolIntent())
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .addAction(
            0,
            getString(R.string.obd_rec_stop),
            PendingIntent.getService(
                this, 1, Intent(this, ObdRecordingService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun openToolIntent(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?.putExtra("route", "tool/obd")
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?: return null
        return PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val ACTION_STOP = "com.dragolabs.able.obd.STOP_RECORDING"
        private const val CHANNEL_ID = "obd_recording"
        private const val NOTIFICATION_ID = 7311

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, ObdRecordingService::class.java))
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.obd_rec_channel), NotificationManager.IMPORTANCE_LOW)
                    .apply { description = context.getString(R.string.obd_rec_channel_desc) },
            )
        }
    }
}
