package com.dragolabs.able.feature.tools.focus

import android.content.Context

/** FOC-001/FOC-002: mindful pause before opening chosen apps, optional daily limit. Local only. */
data class FocusRule(val packageName: String, val limitMinutes: Int)

data class FocusConfig(val enabled: Boolean = false, val delaySeconds: Int = 10, val rules: List<FocusRule> = emptyList())

class FocusSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_focus", Context.MODE_PRIVATE)

    fun read() = FocusConfig(
        enabled = prefs.getBoolean("enabled", false),
        delaySeconds = prefs.getInt("delay", 10),
        rules = prefs.getStringSet("rules", null).orEmpty().mapNotNull { s ->
            val i = s.lastIndexOf('|'); if (i <= 0) null else FocusRule(s.substring(0, i), s.substring(i + 1).toIntOrNull() ?: 0)
        }.sortedBy { it.packageName },
    )

    fun setEnabled(v: Boolean) = prefs.edit().putBoolean("enabled", v).apply()
    fun setDelay(s: Int) = prefs.edit().putInt("delay", s).apply()
    fun setRule(pkg: String, limitMinutes: Int?) {
        val set = prefs.getStringSet("rules", null).orEmpty().filterNot { it.startsWith("$pkg|") }.toMutableSet()
        if (limitMinutes != null) set += "$pkg|$limitMinutes"
        prefs.edit().putStringSet("rules", set).apply()
    }

    fun registerListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(l)
    fun unregisterListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(l)
}
