package com.dragolabs.able.feature.tools.tapzones

import android.content.Context

/** GEST-001: the status bar is split in three zones; each zone maps tap / double tap / long press to an Able action id. */
enum class TapZone { LEFT, CENTER, RIGHT }
enum class TapGesture { TAP, DOUBLE, LONG }

class TapZoneSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_tapzones", Context.MODE_PRIVATE)
    var enabled: Boolean
        get() = prefs.getBoolean("enabled", false)
        set(v) = prefs.edit().putBoolean("enabled", v).apply()
    fun get(z: TapZone, g: TapGesture): String? = prefs.getString("${z.name}.${g.name}", null)
    fun set(z: TapZone, g: TapGesture, actionId: String?) = prefs.edit().apply { if (actionId == null) remove("${z.name}.${g.name}") else putString("${z.name}.${g.name}", actionId) }.apply()
    fun anyConfigured() = TapZone.entries.any { z -> TapGesture.entries.any { g -> get(z, g) != null } }
    fun registerListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(l)
    fun unregisterListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(l)
}
