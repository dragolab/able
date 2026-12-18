package com.dragolabs.able.core.model

/**
 * Tools shown in the Home "Quick actions" card (HOME-002, 0.11 §3.4). The user picks up to
 * [MAX] tools and orders them; the "All tools" tile is not part of the list and is always last.
 *
 * Stored as a comma-separated list of [ToolId.key] values. A missing value means "never
 * customised" and resolves to [DEFAULT]; an empty value is a deliberate empty list.
 */
object HomeQuickTools {
    const val MAX = 8

    val DEFAULT: List<ToolId> = listOf(
        ToolId.TORCH,
        ToolId.SCREEN_LOCK,
        ToolId.GPS,
        ToolId.STORAGE,
        ToolId.SYSTEM_TOGGLES,
    )

    /** Result of validating a list of keys from storage or a backup. */
    data class Sanitized(val tools: List<ToolId>, val rejected: Int)

    /**
     * Keeps known, distinct keys in their order, at most [MAX]. Unknown keys, duplicates and
     * entries beyond the limit are counted as rejected.
     */
    fun sanitize(keys: List<String>): Sanitized {
        val tools = mutableListOf<ToolId>()
        var rejected = 0
        keys.forEach { key ->
            val tool = ToolId.fromKey(key.trim())
            when {
                tool == null || tool in tools -> rejected++
                tools.size >= MAX -> rejected++
                else -> tools += tool
            }
        }
        return Sanitized(tools, rejected)
    }

    /** Parses the stored value; null (never customised) gives [DEFAULT]. */
    fun decode(stored: String?): List<ToolId> = when {
        stored == null -> DEFAULT
        stored.isBlank() -> emptyList()
        else -> sanitize(stored.split(',')).tools
    }

    fun encode(tools: List<ToolId>): String = tools.distinct().take(MAX).joinToString(",") { it.key }

    /** Adds [tool] at the end when it is not there yet and the limit allows it. */
    fun add(tools: List<ToolId>, tool: ToolId): List<ToolId> =
        if (tool in tools || tools.size >= MAX) tools else tools + tool
}

/** Moves the item at [from] to [to] (clamped); returns the list unchanged when [from] is out of range. */
fun <T> List<T>.movedTo(from: Int, to: Int): List<T> {
    if (from !in indices) return this
    val target = to.coerceIn(0, lastIndex)
    if (from == target) return this
    return toMutableList().apply { add(target, removeAt(from)) }
}
