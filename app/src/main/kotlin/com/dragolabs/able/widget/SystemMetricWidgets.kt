package com.dragolabs.able.widget

import android.app.ActivityManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.dragolabs.able.R
import com.dragolabs.able.system.DeviceActions
import java.util.Date

/**
 * WIDGET-002: one "System" widget with RAM and internal storage in use, in the same style as the
 * battery widget (MON-004). A convenience summary refreshed on the widget period, not a live meter:
 * it shows when it was last refreshed. Each row opens its tool.
 */
private data class UsageSnapshot(val used: Long, val total: Long) {
    val percent: Int get() = if (total > 0) (used * 100 / total).toInt() else 0
}

private fun ramSnapshot(context: Context): UsageSnapshot {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return UsageSnapshot(info.totalMem - info.availMem, info.totalMem)
}

private fun storageSnapshot(): UsageSnapshot {
    val fs = StatFs(Environment.getDataDirectory().path)
    return UsageSnapshot(fs.totalBytes - fs.availableBytes, fs.totalBytes)
}

class SystemWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val ram = ramSnapshot(context)
        val storage = storageSnapshot()
        val updatedAt = DateFormat.getTimeFormat(context).format(Date())
        provideContent { GlanceTheme { SystemContent(context, ram, storage, updatedAt) } }
    }
}

@Composable
private fun SystemContent(context: Context, ram: UsageSnapshot, storage: UsageSnapshot, updatedAt: String) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.primaryContainer)
            .cornerRadius(28.dp)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                context.getString(R.string.widget_system_title),
                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = GlanceTheme.colors.onPrimaryContainer),
                modifier = GlanceModifier.defaultWeight(),
            )
            // Able mark (BRAND-001), tinted with the dynamic palette.
            Image(
                provider = ImageProvider(R.drawable.ic_tile_able),
                contentDescription = null,
                modifier = GlanceModifier.size(22.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.primary),
            )
        }
        UsageRow(context, R.string.widget_ram_title, ram, "tool/memory")
        UsageRow(context, R.string.widget_storage_title, storage, "tool/storage")
        Text(
            text = context.getString(R.string.widget_updated_at, updatedAt),
            style = TextStyle(fontSize = 11.sp, color = GlanceTheme.colors.onPrimaryContainer),
        )
    }
}

@Composable
private fun UsageRow(context: Context, labelRes: Int, s: UsageSnapshot, route: String) {
    Column(
        modifier = GlanceModifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clickable(actionStartActivity(DeviceActions.openAbleIntent(context, route))),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = GlanceModifier.fillMaxWidth()) {
            Text(
                context.getString(labelRes),
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.onPrimaryContainer),
                modifier = GlanceModifier.defaultWeight(),
            )
            Text(
                "${s.percent}%",
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = GlanceTheme.colors.onPrimaryContainer),
            )
        }
        Spacer(GlanceModifier.height(4.dp))
        LinearProgressIndicator(
            progress = s.percent / 100f,
            modifier = GlanceModifier.fillMaxWidth().height(6.dp),
            color = GlanceTheme.colors.primary,
            backgroundColor = GlanceTheme.colors.surface,
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            context.getString(
                R.string.widget_usage_detail,
                Formatter.formatShortFileSize(context, s.used),
                Formatter.formatShortFileSize(context, s.total),
            ),
            style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.onPrimaryContainer),
        )
    }
}

class AbleSystemWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SystemWidget()
}
