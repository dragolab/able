package com.dragolabs.able.widget

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.dragolabs.able.R
import com.dragolabs.able.system.DeviceActions

/** One snapshot of a system resource: used/total in bytes. Refreshed on the widget update period. */
private data class UsageSnapshot(val used: Long, val total: Long, val route: String)

private fun ramSnapshot(context: Context): UsageSnapshot {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return UsageSnapshot(info.totalMem - info.availMem, info.totalMem, "tool/memory")
}

private fun storageSnapshot(): UsageSnapshot {
    val fs = StatFs(Environment.getDataDirectory().path)
    return UsageSnapshot(fs.totalBytes - fs.availableBytes, fs.totalBytes, "tool/storage")
}

private abstract class UsageWidget(private val titleRes: Int, private val snapshot: (Context) -> UsageSnapshot) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val s = snapshot(context)
        val title = context.getString(titleRes)
        val percent = if (s.total > 0) (s.used * 100 / s.total).toInt() else 0
        val detail = context.getString(
            R.string.widget_usage_detail,
            Formatter.formatShortFileSize(context, s.used),
            Formatter.formatShortFileSize(context, s.total),
        )
        provideContent { GlanceTheme { UsageContent(context, title, percent, detail, s.route) } }
    }
}

@Composable
private fun UsageContent(context: Context, title: String, percent: Int, detail: String, route: String) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.secondaryContainer)
            .cornerRadius(28.dp)
            .padding(14.dp)
            .clickable(actionStartActivity(DeviceActions.openAbleIntent(context, route))),
    ) {
        Text(title, style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onSecondaryContainer))
        Text("$percent%", style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onSecondaryContainer))
        Spacer(GlanceModifier.height(6.dp))
        LinearProgressIndicator(
            progress = percent / 100f,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = GlanceTheme.colors.primary,
            backgroundColor = GlanceTheme.colors.surface,
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(detail, style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onSecondaryContainer))
    }
}

private class RamWidget : UsageWidget(R.string.widget_ram_title, ::ramSnapshot)
private class StorageWidget : UsageWidget(R.string.widget_storage_title, { storageSnapshot() })

class AbleRamWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RamWidget()
}

class AbleStorageWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StorageWidget()
}
