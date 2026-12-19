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
import kotlinx.coroutines.launch

/** Foreground service (type `location`) for GPS-004. Started only by "Start recording"; Stop is in the notification. */
class GpsTrackService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listener: LocationListener? = null

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { GpsTrackManager.stop(); shutdown(); return START_NOT_STICKY }
        if (listener != null) return START_NOT_STICKY
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) { GpsTrackManager.stop(); stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.gpstracks_channel), NotificationManager.IMPORTANCE_LOW))
        try {
            ServiceCompat.startForeground(this, ID, notification(getString(R.string.gpstracks_recording)), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) { GpsTrackManager.stop(); stopSelf(); return START_NOT_STICKY }
        val l = LocationListener { loc ->
            GpsTrackManager.add(TrackPoint(System.currentTimeMillis(), loc.latitude, loc.longitude, if (loc.hasAltitude()) loc.altitude else null, if (loc.hasSpeed()) loc.speed else null))
        }
        listener = l
        val interval = GpsTrackManager.state.value.intervalSec * 1000L
        getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.GPS_PROVIDER, interval, 0f, l)
        scope.launch {
            GpsTrackManager.state.collectLatest { s ->
                if (!s.active) shutdown()
                else nm.notify(ID, notification("%.2f km".format(s.stats.distanceM / 1000)))
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(text: String): Notification {
        val stop = PendingIntent.getService(this, 0, Intent(this, GpsTrackService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(getString(R.string.gpstracks_recording)).setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.gpstracks_stop), stop).build()
    }

    private fun shutdown() {
        listener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }
        listener = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() { scope.cancel(); listener?.let { getSystemService(LocationManager::class.java).removeUpdates(it) }; super.onDestroy() }

    companion object {
        const val ACTION_STOP = "com.dragolabs.able.gpstracks.STOP"
        private const val CHANNEL = "gps_tracks"
        private const val ID = 7421
        fun start(context: Context) = ContextCompat.startForegroundService(context, Intent(context, GpsTrackService::class.java))
    }
}
