package com.dragolabs.able.core.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.StringRes

/**
 * Localizable detail text for the action history (BAT-005).
 *
 * Older entries stored text already formatted in the locale active when the action ran, so an
 * entry written by a service in English stayed English after switching Able to Italian. New
 * entries store the string resource *entry name* plus typed arguments and are formatted at render
 * time with [format]. Entry names (not numeric ids) are stored because ids change between builds.
 * A formatted fallback is stored too, used when the resource no longer exists or its arguments do
 * not match. Plain text that is not encoded (already stored entries) is returned unchanged.
 */
object ActionLogDetail {
    private const val PREFIX = "\u0001able-res:v1"
    private const val FIELD = '\u001F'
    private const val FALLBACK = '\u001E'

    /** Encodes [resId] with [args] (Int, Long or anything else as text) for [ActionLogRepository.log]. */
    fun encode(context: Context, @StringRes resId: Int, vararg args: Any): String {
        val fallback = runCatching { context.getString(resId, *args) }.getOrDefault("")
        val name = runCatching { context.resources.getResourceEntryName(resId) }.getOrNull() ?: return fallback
        return buildString {
            append(PREFIX).append(FIELD).append(name)
            args.forEach { arg ->
                append(FIELD)
                when (arg) {
                    is Int -> append('i').append(arg)
                    is Long -> append('l').append(arg)
                    else -> append('s').append(arg.toString().sanitize())
                }
            }
            append(FALLBACK).append(fallback.sanitize())
        }
    }

    /** Text to show for a stored detail, in the current locale when the detail was encoded. */
    @SuppressLint("DiscouragedApi") // Entry names are stable across builds; numeric ids are not.
    fun format(context: Context, detail: String): String {
        if (!detail.startsWith(PREFIX)) return detail
        val fallbackIndex = detail.indexOf(FALLBACK)
        val fallback = if (fallbackIndex >= 0) detail.substring(fallbackIndex + 1) else ""
        val body = if (fallbackIndex >= 0) detail.substring(0, fallbackIndex) else detail
        val fields = body.split(FIELD)
        val name = fields.getOrNull(1) ?: return fallback
        val args: Array<Any> = fields.drop(2).map { field ->
            when (field.firstOrNull()) {
                'i' -> field.substring(1).toIntOrNull() ?: field.substring(1)
                'l' -> field.substring(1).toLongOrNull() ?: field.substring(1)
                else -> field.drop(1)
            }
        }.toTypedArray()
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        if (id == 0) return fallback
        return runCatching { context.getString(id, *args) }.getOrDefault(fallback)
    }

    private fun String.sanitize(): String = replace(FIELD, ' ').replace(FALLBACK, ' ')
}
