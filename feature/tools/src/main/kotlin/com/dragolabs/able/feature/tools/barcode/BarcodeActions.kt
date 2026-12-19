package com.dragolabs.able.feature.tools.barcode

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.FileProvider
import com.dragolabs.able.core.data.ableContainer
import com.dragolabs.able.core.database.entity.GpsPointEntity
import com.dragolabs.able.core.model.GpsPoint
import java.io.File

/**
 * QR-001 contextual actions. Every action hands the content to an Android system flow the user
 * confirms there (browser, Wi-Fi panel, contact editor, dialer, calendar editor): Able never
 * connects, calls, sends or saves anything by itself, apart from "Save as GPS point".
 */
internal object BarcodeActions {

    /** False when no app on the device can handle the intent. */
    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    fun copy(context: Context, text: String) =
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Able", text))

    fun shareText(context: Context, text: String) =
        start(context, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    fun openUrl(context: Context, url: String) = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))

    /** Android 11+ "Add network" panel: the user sees the network and confirms saving it. */
    fun connectWifi(context: Context, w: ScanContent.Wifi): Boolean {
        val builder = WifiNetworkSuggestion.Builder().setSsid(w.ssid).setIsHiddenSsid(w.hidden)
        when (w.security) {
            WifiSecurity.WPA -> builder.setWpa2Passphrase(w.password)
            WifiSecurity.SAE -> builder.setWpa3Passphrase(w.password)
            WifiSecurity.NONE -> Unit
            WifiSecurity.WEP -> return start(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        val suggestion = runCatching { builder.build() }.getOrNull() ?: return start(context, Intent(Settings.ACTION_WIFI_SETTINGS))
        val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
            .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion))
        return start(context, intent) || start(context, Intent(Settings.ACTION_WIFI_SETTINGS))
    }

    fun addContact(context: Context, c: ContactCard): Boolean {
        val i = Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(ContactsContract.Intents.Insert.NAME, c.name)
            .putExtra(ContactsContract.Intents.Insert.COMPANY, c.organization)
            .putExtra(ContactsContract.Intents.Insert.JOB_TITLE, c.title)
            .putExtra(ContactsContract.Intents.Insert.POSTAL, c.address)
            .putExtra(ContactsContract.Intents.Insert.NOTES, listOf(c.note, c.url).filter(String::isNotBlank).joinToString("\n"))
        val phoneKeys = listOf(ContactsContract.Intents.Insert.PHONE, ContactsContract.Intents.Insert.SECONDARY_PHONE, ContactsContract.Intents.Insert.TERTIARY_PHONE)
        c.phones.take(3).forEachIndexed { idx, p -> i.putExtra(phoneKeys[idx], p) }
        val mailKeys = listOf(ContactsContract.Intents.Insert.EMAIL, ContactsContract.Intents.Insert.SECONDARY_EMAIL, ContactsContract.Intents.Insert.TERTIARY_EMAIL)
        c.emails.take(3).forEachIndexed { idx, m -> i.putExtra(mailKeys[idx], m) }
        if (c.url.isNotBlank()) {
            val row = ContentValues().apply {
                put(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Website.CONTENT_ITEM_TYPE)
                put(ContactsContract.CommonDataKinds.Website.URL, c.url)
            }
            i.putParcelableArrayListExtra(ContactsContract.Intents.Insert.DATA, arrayListOf(row))
        }
        return start(context, i)
    }

    fun openMap(context: Context, g: ScanContent.Geo): Boolean {
        val q = g.query?.let { "(" + Uri.encode(it) + ")" }.orEmpty()
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:${g.latitude},${g.longitude}?q=${g.latitude},${g.longitude}$q")))
    }

    /** Stores the coordinates in the GPS tool's catalog (same database as GPS points). */
    suspend fun saveGpsPoint(context: Context, g: ScanContent.Geo, label: String): Boolean = runCatching {
        val point = GpsPoint(
            latitude = g.latitude,
            longitude = g.longitude,
            accuracyMeters = 0f,
            timestampEpochMs = System.currentTimeMillis(),
            label = g.query ?: label,
        )
        context.ableContainer.database.gpsDao().insertPoint(GpsPointEntity.fromDomain(point))
    }.isSuccess

    fun email(context: Context, e: ScanContent.Email): Boolean {
        val i = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf(e.to))
            .putExtra(Intent.EXTRA_SUBJECT, e.subject).putExtra(Intent.EXTRA_TEXT, e.body)
        return start(context, i)
    }

    fun sms(context: Context, s: ScanContent.Sms) =
        start(context, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(s.number))).putExtra("sms_body", s.body))

    /** Opens the dialer with the number: the user places the call. */
    fun dial(context: Context, number: String) = start(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))

    fun addEvent(context: Context, e: CalendarEvent): Boolean {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, e.summary)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, e.location)
            .putExtra(CalendarContract.Events.DESCRIPTION, e.description)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, e.allDay)
        e.startMs?.let { i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
        e.endMs?.let { i.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
        return start(context, i)
    }

    fun webSearch(context: Context, query: String): Boolean =
        start(context, Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)) ||
            openUrl(context, "https://duckduckgo.com/?q=" + Uri.encode(query))

    private fun pngFile(context: Context, bmp: Bitmap): File {
        val dir = File(context.cacheDir, "codes").apply { mkdirs() }
        val file = File(dir, "able-code.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    fun shareImage(context: Context, bmp: Bitmap): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", pngFile(context, bmp))
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, Intent.createChooser(send, null))
    }.getOrDefault(false)

    /** Writes the PNG into a document the user picked with the system file picker (SAF). */
    fun savePng(context: Context, target: Uri, bmp: Bitmap): Boolean = runCatching {
        context.contentResolver.openOutputStream(target)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.getOrDefault(false)
}
