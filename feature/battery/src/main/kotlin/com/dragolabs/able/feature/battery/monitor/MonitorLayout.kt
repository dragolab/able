package com.dragolabs.able.feature.battery.monitor

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where a monitor reading can be shown. */
enum class MonitorSurface { TILES, TITLE, LINES }

/**
 * Readings the user can place on the live card and in the ongoing notification. Each entry lists
 * the surfaces where it makes sense: "today" screen time is only known to the app (it reads the
 * history), the charging state and profiles have their own place on the card.
 */
enum class MonitorItem(vararg surfaces: MonitorSurface) {
    LEVEL(MonitorSurface.TILES, MonitorSurface.TITLE, MonitorSurface.LINES),
    STATE(MonitorSurface.TITLE, MonitorSurface.LINES),
    TEMPERATURE(MonitorSurface.TILES, MonitorSurface.TITLE, MonitorSurface.LINES),
    CURRENT(MonitorSurface.TILES, MonitorSurface.TITLE, MonitorSurface.LINES),
    TIME_TO_FULL(MonitorSurface.TILES, MonitorSurface.LINES),
    SCREEN_ON_TODAY(MonitorSurface.TILES),
    SCREEN_OFF_TODAY(MonitorSurface.TILES),
    SCREEN_ON(MonitorSurface.TILES, MonitorSurface.LINES),
    SCREEN_OFF(MonitorSurface.TILES, MonitorSurface.LINES),
    ACTIVE_DRAIN(MonitorSurface.TILES, MonitorSurface.TITLE, MonitorSurface.LINES),
    IDLE_DRAIN(MonitorSurface.TILES, MonitorSurface.TITLE, MonitorSurface.LINES),
    AWAKE(MonitorSurface.TILES, MonitorSurface.LINES),
    DEEP_SLEEP(MonitorSurface.TILES, MonitorSurface.LINES),
    PROFILE(MonitorSurface.LINES),
    ;

    val surfaces: Set<MonitorSurface> = surfaces.toSet()

    fun allowedOn(surface: MonitorSurface): Boolean = surface in surfaces
}

/**
 * The user's choice and order of readings for the live card tiles, the notification title and
 * the notification detail lines. Pure value with a stable text encoding.
 */
data class MonitorLayout(
    val tiles: List<MonitorItem>,
    val title: List<MonitorItem>,
    val lines: List<MonitorItem>,
) {
    fun items(surface: MonitorSurface): List<MonitorItem> = when (surface) {
        MonitorSurface.TILES -> tiles
        MonitorSurface.TITLE -> title
        MonitorSurface.LINES -> lines
    }

    fun with(surface: MonitorSurface, items: List<MonitorItem>): MonitorLayout {
        val clean = sanitize(surface, items)
        return when (surface) {
            MonitorSurface.TILES -> copy(tiles = clean)
            MonitorSurface.TITLE -> copy(title = clean)
            MonitorSurface.LINES -> copy(lines = clean)
        }
    }

    /** Shows or hides [item]; a newly shown item goes to the end. */
    fun toggle(surface: MonitorSurface, item: MonitorItem): MonitorLayout {
        if (!item.allowedOn(surface)) return this
        val current = items(surface)
        return with(surface, if (item in current) current - item else current + item)
    }

    /** Moves a shown [item] by [delta] positions (−1 up, +1 down); out-of-range moves are ignored. */
    fun move(surface: MonitorSurface, item: MonitorItem, delta: Int): MonitorLayout {
        val current = items(surface).toMutableList()
        val from = current.indexOf(item)
        val to = from + delta
        if (from < 0 || to !in current.indices) return this
        current.removeAt(from)
        current.add(to, item)
        return with(surface, current)
    }

    fun encode(): String = listOf(
        KEY_TILES to tiles,
        KEY_TITLE to title,
        KEY_LINES to lines,
    ).joinToString(";") { (key, items) -> key + "=" + items.joinToString(",") { it.name } }

    companion object {
        private const val KEY_TILES = "tiles"
        private const val KEY_TITLE = "title"
        private const val KEY_LINES = "lines"

        /**
         * Defaults: what the monitor showed before customisation (0.10), plus active and idle
         * drain. [showPower] carries over the old "Show current and power" switch.
         */
        fun defaults(showPower: Boolean = true): MonitorLayout = MonitorLayout(
            tiles = listOf(
                MonitorItem.CURRENT,
                MonitorItem.LEVEL,
                MonitorItem.ACTIVE_DRAIN,
                MonitorItem.IDLE_DRAIN,
                MonitorItem.SCREEN_ON_TODAY,
                MonitorItem.SCREEN_OFF_TODAY,
                MonitorItem.TIME_TO_FULL,
            ),
            title = listOf(MonitorItem.LEVEL, MonitorItem.STATE),
            lines = listOfNotNull(
                MonitorItem.SCREEN_ON,
                MonitorItem.SCREEN_OFF,
                MonitorItem.ACTIVE_DRAIN,
                MonitorItem.IDLE_DRAIN,
                MonitorItem.TEMPERATURE,
                MonitorItem.CURRENT.takeIf { showPower },
                MonitorItem.TIME_TO_FULL,
                MonitorItem.PROFILE,
            ),
        )

        /** Keeps known items allowed on [surface], once each, in the given order. */
        fun sanitize(surface: MonitorSurface, items: List<MonitorItem>): List<MonitorItem> =
            items.filter { it.allowedOn(surface) }.distinct()

        /** Parses [encode]'s output; unknown names are dropped, a missing section keeps its default. */
        fun decode(text: String?, showPower: Boolean = true): MonitorLayout? {
            if (text.isNullOrBlank()) return null
            val sections = text.split(';').mapNotNull { part ->
                val eq = part.indexOf('=')
                if (eq <= 0) null else part.substring(0, eq).trim() to part.substring(eq + 1)
            }.toMap()
            if (sections.isEmpty()) return null
            fun parse(value: String): List<MonitorItem> = value.split(',')
                .mapNotNull { name -> MonitorItem.entries.firstOrNull { it.name == name.trim() } }
            val fallback = defaults(showPower)
            return MonitorLayout(
                tiles = sections[KEY_TILES]?.let { sanitize(MonitorSurface.TILES, parse(it)) } ?: fallback.tiles,
                title = sections[KEY_TITLE]?.let { sanitize(MonitorSurface.TITLE, parse(it)) } ?: fallback.title,
                lines = sections[KEY_LINES]?.let { sanitize(MonitorSurface.LINES, parse(it)) } ?: fallback.lines,
            )
        }
    }
}

/**
 * Local store of the monitor layout. Process-wide so the service and the screen see the same
 * value; `null` until the user customises it (then [MonitorLayout.defaults] applies).
 */
class MonitorLayoutStore private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _encoded = MutableStateFlow(prefs.getString(KEY_LAYOUT, null))

    /** The stored encoded layout, or null when the user never customised it. */
    val encoded: StateFlow<String?> = _encoded.asStateFlow()

    @Synchronized
    fun save(layout: MonitorLayout?) {
        val text = layout?.encode()
        prefs.edit().apply { if (text == null) remove(KEY_LAYOUT) else putString(KEY_LAYOUT, text) }.apply()
        _encoded.value = text
    }

    companion object {
        private const val FILE = "battery_monitor_layout"
        private const val KEY_LAYOUT = "layout"

        @Volatile
        private var instance: MonitorLayoutStore? = null

        fun get(context: Context): MonitorLayoutStore = instance ?: synchronized(this) {
            instance ?: MonitorLayoutStore(context).also { instance = it }
        }

        /** The layout in effect for a stored value and the legacy show-power preference. */
        fun resolve(encoded: String?, showPower: Boolean): MonitorLayout =
            MonitorLayout.decode(encoded, showPower) ?: MonitorLayout.defaults(showPower)
    }
}
