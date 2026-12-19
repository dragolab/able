package com.dragolabs.able.feature.tools.gpstracks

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
import android.location.LocationListener
import android.location.LocationManager
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dragolabs.able.feature.tools.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service (type `location`) for GPS-004. Started only by "Start recording" in the app,
 * while the app is visible. The notification shows live distance and time with Pause/Resume and
 * Stop. GPS updates are removed while paused.
 */
class GpsTrackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listener: LocationListener? = null
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                GpsTrackManager.stop(this)
                shutdown()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> GpsTrackManager.setPaused(true)
            ACTION_RESUME -> GpsTrackManager.setPaused(false)
        }
        if (started) return START_NOT_STICKY
        if (!GpsTrackManager.state.value.active ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            if (GpsTrackManager.state.value.active) GpsTrackManager.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.gpstracks_channel), NotificationManager.IMPORTANCE_LOW))
        try {
            ServiceCompat.startForeground(this, ID, notification(GpsTrackManager.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (_: Exception) {
            GpsTrackManager.stop(this)
            stopSelf()
            return START_NOT_STICKY
        }
        started = true
        scope.launch {
            GpsTrackManager.state.map { it.active to it.paused }.distinctUntilChanged().collectLatest { (active, paused) ->
                when {
                    !active -> shutdown()
                    paused -> removeUpdates()
                    else -> requestUpdates()
                }
            }
        }
        scope.launch {
            GpsTrackManager.state.collectLatest { s -> if (s.active) nm.notify(ID, notification(s)) }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates() {
        if (listener != null) return
        val l = LocationListener { loc ->
            GpsTrackManager.onFix(
                t = System.currentTimeMillis(),
                lat = loc.latitude,
                lon = loc.longitude,
                alt = if (loc.hasAltitude()) loc.altitude else null,
                speed = if (loc.hasSpeed()) loc.speed else null,
                accuracy = if (loc.hasAccuracy()) loc.accuracy else null,
            )
        }
        listener = l
        val interval = GpsTrackManager.state.value.intervalSec * 1000L
        runCatching { getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0f, l) }
    }

    private fun removeUpdates() {
        listener?.let { l -> runCatching { getSystemService(LocationManager::class.java).removeUpdates(l) } }
        listener = null
    }

    private fun notification(s: RecorderState): Notification {
        fun action(action: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, GpsTrackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            putExtra("route", "tool/gps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val elapsed = GpsTrackManager.elapsedMs(s)
        val text = buildString {
            append(TrackFormat.distance(s.stats.distanceM))
            s.lastSpeed?.let { append(" · ").append(TrackFormat.speed(it.toDouble())) }
            if (s.paused) append(" · ").append(getString(R.string.gpstracks_status_paused))
            else if (!s.hasSignal) append(" · ").append(getString(R.string.gpstracks_status_waiting))
        }
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(if (s.paused) R.string.gpstracks_notif_paused else R.string.gpstracks_recording))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (!s.paused) {
            // Chronometer counting the recording time, pauses excluded.
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - elapsed)
        } else {
            b.setSubText(TrackFormat.duration(elapsed))
        }
        open?.let { b.setContentIntent(PendingIntent.getActivity(this, 3, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) }
        if (s.paused) {
            b.addAction(0, getString(R.string.gpstracks_resume), action(ACTION_RESUME, 2))
        } else {
            b.addAction(0, getString(R.string.gpstracks_pause), action(ACTION_PAUSE, 1))
        }
        b.addAction(0, getString(R.string.gpstracks_stop), action(ACTION_STOP, 0))
        return b.build()
    }

    private fun shutdown() {
        removeUpdates()
        started = false
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        removeUpdates()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.dragolabs.able.gpstracks.STOP"
        const val ACTION_PAUSE = "com.dragolabs.able.gpstracks.PAUSE"
        const val ACTION_RESUME = "com.dragolabs.able.gpstracks.RESUME"
        private const val CHANNEL = "gps_tracks"
        private const val ID = 7421

        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, GpsTrackService::class.java))

        /** Pause/resume/stop through the service so the notification and GPS updates follow. */
        fun send(context: Context, action: String) {
            runCatching { context.startService(Intent(context, GpsTrackService::class.java).setAction(action)) }
        }
    }
}
