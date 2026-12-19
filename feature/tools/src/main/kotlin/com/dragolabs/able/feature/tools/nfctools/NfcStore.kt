package com.dragolabs.able.feature.tools.nfctools

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.Immutable
import com.dragolabs.able.feature.tools.buttons.ButtonTarget
import org.json.JSONArray
import org.json.JSONObject

/** A tag (by UID) bound to an Able target without writing it (NFC-002). */
@Immutable
data class TagBinding(val uid: String, val name: String, val target: ButtonTarget)

/** One entry of the read history: the decoded lines shown in the Read tab. */
@Immutable
data class TagReading(val time: Long, val uid: String, val title: String, val lines: List<Pair<String, String>>)

/**
 * Local store of the NFC tool (never synced): UID bindings and the last tag readings. Also keeps
 * the `NfcTagAlias` activity-alias (TECH/TAG_DISCOVERED dispatch) enabled only while at least one
 * binding exists, so Able never claims unrelated tags.
 */
class NfcStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("able_nfc", Context.MODE_PRIVATE)

    fun bindings(): List<TagBinding> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_BINDINGS, "[]"))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val target = NfcPayloads.parseTarget(o.getString("t")) ?: return@mapNotNull null
            TagBinding(o.getString("u"), o.optString("n"), target)
        }
    }.getOrDefault(emptyList())

    fun binding(uid: String): TagBinding? = bindings().firstOrNull { it.uid.equals(uid, ignoreCase = true) }

    fun saveBinding(binding: TagBinding) = writeBindings(bindings().filterNot { it.uid == binding.uid } + binding)

    fun deleteBinding(uid: String) = writeBindings(bindings().filterNot { it.uid == uid })

    private fun writeBindings(list: List<TagBinding>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("u", it.uid).put("n", it.name).put("t", NfcPayloads.targetUri(it.target))) }
        prefs.edit().putString(KEY_BINDINGS, arr.toString()).apply()
        syncAlias(list.isNotEmpty())
    }

    private fun syncAlias(enabled: Boolean) {
        runCatching {
            app.packageManager.setComponentEnabledSetting(
                ComponentName(app.packageName, ALIAS_CLASS),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    fun history(): List<TagReading> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_HISTORY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val lines = o.getJSONArray("l")
            TagReading(
                o.getLong("time"), o.getString("u"), o.getString("title"),
                (0 until lines.length()).map { j -> lines.getJSONArray(j).let { it.getString(0) to it.getString(1) } },
            )
        }
    }.getOrDefault(emptyList())

    fun addReading(reading: TagReading) {
        val list = (listOf(reading) + history()).take(MAX_HISTORY)
        val arr = JSONArray()
        list.forEach { r ->
            val lines = JSONArray()
            r.lines.forEach { (k, v) -> lines.put(JSONArray().put(k).put(v)) }
            arr.put(JSONObject().put("time", r.time).put("u", r.uid).put("title", r.title).put("l", lines))
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clearHistory() = prefs.edit().remove(KEY_HISTORY).apply()

    companion object {
        private const val KEY_BINDINGS = "bindings"
        private const val KEY_HISTORY = "history"
        private const val MAX_HISTORY = 20

        /** Target of an `able://` tag URI, or null (used by the app's NFC dispatch activity). */
        fun parseAbleUri(uri: String?): ButtonTarget? = NfcPayloads.parseTarget(uri)

        /** UID formatted as stored in bindings. */
        fun uidOf(id: ByteArray?): String = NfcPayloads.hex(id ?: ByteArray(0))

        /** Declared in the app manifest; resolved against the app namespace, not the application id. */
        const val ALIAS_CLASS = "com.dragolabs.able.nfc.NfcTagAlias"
    }
}
