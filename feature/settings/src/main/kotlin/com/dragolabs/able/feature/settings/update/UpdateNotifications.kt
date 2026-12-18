package com.dragolabs.able.feature.settings.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dragolabs.able.core.data.ableContainer
import com.dragolabs.able.core.database.UserPreferences
import com.dragolabs.able.feature.settings.R
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Where an update notice sends the user inside Settings (UPD-003): [SHOW] pins the update card
 * at the top of Settings; [DOWNLOAD] also starts the download once the release is known
 * (Android still asks the user to confirm the installation).
 */
enum class UpdatesFocus { SHOW, DOWNLOAD }

/**
 * UPD-003: daily background update check with a system notification. Pure decisions live here
 * so they can be unit-tested; Android calls are in [UpdateNotifications] and [UpdateCheckWorker].
 */
object UpdateNotifyPolicy {

    /**
     * Whether the background check and its notification are on. The user's choice
     * ([stored]) applies only while notifications are allowed and the automatic check is on;
     * when the user never chose, it is on by default under the same conditions.
     */
    fun isEnabled(stored: Boolean?, autoCheck: Boolean, notificationsAllowed: Boolean): Boolean =
        autoCheck && notificationsAllowed && (stored ?: true)

    fun isEnabled(prefs: UserPreferences, notificationsAllowed: Boolean): Boolean =
        isEnabled(prefs.updateNotifyEnabled, prefs.updateAutoCheck, notificationsAllowed)

    /** A found version is announced once: never again after it was notified (or shown at app start). */
    fun shouldNotify(
        stored: Boolean?,
        autoCheck: Boolean,
        notificationsAllowed: Boolean,
        foundVersion: String?,
        notifiedVersion: String?,
    ): Boolean = isEnabled(stored, autoCheck, notificationsAllowed) &&
        foundVersion != null &&
        foundVersion != notifiedVersion

    /**
     * Version to announce on Home: the newest release seen by a check when it is newer than the
     * installed version and the user has not hidden it with "Later". Null otherwise.
     */
    fun homeNoticeVersion(installedVersionName: String, latestSeen: String?, dismissed: String?): String? {
        val installed = AppVersion.parse(installedVersionName) ?: return null
        val latest = AppVersion.parse(latestSeen) ?: return null
        if (latest <= installed) return null
        if (AppVersion.parse(dismissed)?.let { it >= latest } == true) return null
        return latest.toString()
    }

    /** Background checks run every 24 h; a check done in the last [BACKGROUND_MIN_INTERVAL_MS] is enough. */
    const val BACKGROUND_MIN_INTERVAL_MS = 20L * 60 * 60 * 1000

    /**
     * First lines of the release notes for the Home notice and the notification: Markdown
     * headings, separators and list markers are dropped; at most [maxLines] lines and
     * [maxChars] characters.
     */
    fun notesExcerpt(notes: String, maxLines: Int = 3, maxChars: Int = 280): String? {
        val lines = notes.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.matches(Regex("^[-*_=]{3,}$")) }
            .map { line ->
                line.replace(Regex("^([-*+]|\\d+[.)])\\s+"), "")
                    .replace("**", "")
                    .replace("__", "")
                    .replace(Regex("`([^`]*)`"), "$1")
                    .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
                    .trim()
            }
            .filter { it.isNotEmpty() }
            .take(maxLines)
            .toList()
        if (lines.isEmpty()) return null
        val text = lines.joinToString("\n")
        return if (text.length <= maxChars) text else text.take(maxChars - 1).trimEnd() + "…"
    }
}

/** System notification for a new release (UPD-003). */
object UpdateNotifications {
    const val CHANNEL_UPDATES = "app_updates"
    private const val ID_UPDATE = 7301

    /** Launch-intent extra read by MainActivity (same key as `EXTRA_ROUTE` in the app module). */
    private const val EXTRA_ROUTE = "route"
    const val ROUTE_UPDATES = "settings/updates"
    const val ROUTE_UPDATES_DOWNLOAD = "settings/updates/download"

    fun notificationsAllowed(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Creates or renames (after a language change) the channel. Safe to call repeatedly. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_UPDATES,
                context.getString(R.string.settings_updates_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.settings_updates_channel_desc) },
        )
    }

    private fun openIntent(context: Context, route: String, requestCode: Int): PendingIntent? {
        val launch = (
            context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            )
            ?.putExtra(EXTRA_ROUTE, route)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            ?: return null
        return PendingIntent.getActivity(context, requestCode, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Posts the notification; false when notifications are off or Android refused it. */
    fun post(context: Context, update: AvailableUpdate): Boolean {
        if (!notificationsAllowed(context)) return false
        ensureChannel(context)
        val text = UpdateNotifyPolicy.notesExcerpt(update.notes)
            ?: context.getString(R.string.settings_updates_notification_text)
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.settings_ic_update)
            .setContentTitle(context.getString(R.string.settings_updates_available_title, update.version.toString()))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent(context, ROUTE_UPDATES, 1))
            .addAction(0, context.getString(R.string.settings_updates_notification_download), openIntent(context, ROUTE_UPDATES_DOWNLOAD, 2))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(ID_UPDATE, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}

/** Enqueues or cancels the daily background check (UPD-003). */
object UpdateCheckScheduler {
    private const val WORK_NAME = "able_update_check"

    /** Keeps the periodic work in line with the settings; cheap to call often (KEEP policy). */
    fun sync(context: Context, prefs: UserPreferences) {
        val workManager = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        val enabled = prefs.onboardingCompleted &&
            UpdateNotifyPolicy.isEnabled(prefs, UpdateNotifications.notificationsAllowed(context))
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        } else {
            workManager.cancelUniqueWork(WORK_NAME)
        }
    }
}

/**
 * Daily check (UPD-003): asks GitHub for the release list (only when online, at most once a
 * day, never downloads) and posts one notification per new version. Failures wait for the
 * next run; nothing is retried in a loop.
 */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = applicationContext.ableContainer
        val prefs = container.preferences.userPreferencesFlow.first()
        val allowed = UpdateNotifications.notificationsAllowed(applicationContext)
        if (!prefs.onboardingCompleted || !UpdateNotifyPolicy.isEnabled(prefs, allowed)) return Result.success()
        val update = AppUpdater.get(container).backgroundCheck() ?: return Result.success()
        val latest = container.preferences.userPreferencesFlow.first()
        val announce = UpdateNotifyPolicy.shouldNotify(
            latest.updateNotifyEnabled,
            latest.updateAutoCheck,
            allowed,
            update.version.toString(),
            latest.updateNotifiedVersion,
        )
        if (announce && UpdateNotifications.post(applicationContext, update)) {
            container.preferences.setUpdateNotifiedVersion(update.version.toString())
        }
        return Result.success()
    }
}
