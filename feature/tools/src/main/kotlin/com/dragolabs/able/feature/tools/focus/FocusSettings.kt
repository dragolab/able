package com.dragolabs.able.feature.tools.focus

import android.content.Context
import android.content.SharedPreferences

/**
 * Scheduled block (FOC-004): [days] is a bitmask, bit 0 = Monday … bit 6 = Sunday; the window runs
 * from [startMinute] to [endMinute] (minutes of the day) and may cross midnight, in which case the
 * part after midnight belongs to the day the window started.
 */
data class FocusSchedule(val days: Int, val startMinute: Int, val endMinute: Int) {
    val isSet: Boolean get() = days and ALL_DAYS != 0 && startMinute != endMinute

    /** [isoDay] 1 = Monday … 7 = Sunday; [minute] of the day 0..1439. */
    fun contains(isoDay: Int, minute: Int): Boolean {
        if (!isSet) return false
        val today = dayBit(isoDay)
        val yesterday = dayBit(if (isoDay == 1) 7 else isoDay - 1)
        return if (startMinute < endMinute) {
            days and today != 0 && minute >= startMinute && minute < endMinute
        } else {
            (days and today != 0 && minute >= startMinute) || (days and yesterday != 0 && minute < endMinute)
        }
    }

    companion object {
        const val ALL_DAYS = 0x7F
        const val WORK_DAYS = 0x1F
        fun dayBit(isoDay: Int): Int = 1 shl (isoDay - 1).coerceIn(0, 6)
    }
}

/**
 * One chosen app (FOC-001..FOC-005). [pause] shows the mindful pause before it opens,
 * [limitMinutes] is the daily budget (0 = none), [schedule] blocks it at set times, and
 * [blockSections] closes short-video sections inside it (only for [FocusSections] apps).
 */
data class FocusRule(
    val packageName: String,
    val limitMinutes: Int = 0,
    val pause: Boolean = true,
    val schedule: FocusSchedule? = null,
    val blockSections: Boolean = false,
)

data class FocusConfig(
    val enabled: Boolean = false,
    val delaySeconds: Int = FocusSettings.DEFAULT_DELAY,
    val breathing: Boolean = true,
    val rules: List<FocusRule> = emptyList(),
) {
    fun rule(pkg: String): FocusRule? = rules.firstOrNull { it.packageName == pkg }
}

/**
 * Focus settings, stored only in the local SharedPreferences file `able_focus`. Keys (stable):
 * `enabled` Boolean, `delay` Int seconds (5..60), `breathing` Boolean, `rules` StringSet of
 * [FocusRuleCodec] entries. Read by this tool and by the `:app` Accessibility service.
 */
class FocusSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun read() = FocusConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        delaySeconds = prefs.getInt(KEY_DELAY, DEFAULT_DELAY).coerceIn(MIN_DELAY, MAX_DELAY),
        breathing = prefs.getBoolean(KEY_BREATHING, true),
        rules = prefs.getStringSet(KEY_RULES, null).orEmpty().mapNotNull(FocusRuleCodec::decode).sortedBy { it.packageName },
    )

    fun setEnabled(v: Boolean) = prefs.edit().putBoolean(KEY_ENABLED, v).apply()
    fun setDelay(s: Int) = prefs.edit().putInt(KEY_DELAY, s.coerceIn(MIN_DELAY, MAX_DELAY)).apply()
    fun setBreathing(v: Boolean) = prefs.edit().putBoolean(KEY_BREATHING, v).apply()

    /** Adds or replaces the rule for its package. */
    fun putRule(rule: FocusRule) {
        val set = prefs.getStringSet(KEY_RULES, null).orEmpty()
            .filterNot { FocusRuleCodec.decode(it)?.packageName == rule.packageName }.toMutableSet()
        set += FocusRuleCodec.encode(rule)
        prefs.edit().putStringSet(KEY_RULES, set).apply()
    }

    fun removeRule(pkg: String) {
        val set = prefs.getStringSet(KEY_RULES, null).orEmpty().filterNot { FocusRuleCodec.decode(it)?.packageName == pkg }.toSet()
        prefs.edit().putStringSet(KEY_RULES, set).apply()
    }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(l)
    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(l)

    companion object {
        const val FILE = "able_focus"
        const val KEY_ENABLED = "enabled"
        const val KEY_DELAY = "delay"
        const val KEY_BREATHING = "breathing"
        const val KEY_RULES = "rules"
        const val DEFAULT_DELAY = 10
        const val MIN_DELAY = 5
        const val MAX_DELAY = 60
        val DELAY_CHOICES = listOf(5, 10, 15, 30, 45, 60)
    }
}

/**
 * Rule entry format `pkg|limit|flags|days|start|end` (flags: bit 0 pause, bit 1 block sections).
 * Entries from 0.12 (`pkg|limit`) decode as a pause with that limit.
 */
object FocusRuleCodec {
    fun encode(rule: FocusRule): String {
        val flags = (if (rule.pause) 1 else 0) or (if (rule.blockSections) 2 else 0)
        val s = rule.schedule
        return listOf(rule.packageName, rule.limitMinutes, flags, s?.days ?: 0, s?.startMinute ?: 0, s?.endMinute ?: 0).joinToString("|")
    }

    fun decode(raw: String): FocusRule? {
        val parts = raw.split('|')
        val pkg = parts.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val limit = parts.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: return null
        if (parts.size < 6) return FocusRule(pkg, limit)
        val flags = parts[2].toIntOrNull() ?: 1
        val days = parts[3].toIntOrNull() ?: 0
        val start = parts[4].toIntOrNull()?.coerceIn(0, 1439) ?: 0
        val end = parts[5].toIntOrNull()?.coerceIn(0, 1439) ?: 0
        val schedule = FocusSchedule(days and FocusSchedule.ALL_DAYS, start, end).takeIf { it.isSet }
        return FocusRule(pkg, limit, pause = flags and 1 != 0, schedule = schedule, blockSections = flags and 2 != 0)
    }
}
