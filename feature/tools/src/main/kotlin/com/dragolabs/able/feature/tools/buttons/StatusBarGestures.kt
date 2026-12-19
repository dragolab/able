package com.dragolabs.able.feature.tools.buttons

/**
 * Pure status-bar gesture logic (GEST-001), shared by the `:app` overlay and unit tests: zone
 * layout and tap counting. No Android types, so it runs on the JVM.
 */

/** Zone ids (0 left, 1 centre, 2 right) used for [count] zones. */
fun barZonesFor(count: Int): List<Int> = when (count.coerceIn(1, 3)) {
    1 -> listOf(1)
    2 -> listOf(0, 2)
    else -> listOf(0, 1, 2)
}

/**
 * The zone under [x] on a bar [width] wide. [split] is the centre zone's width in percent with
 * three zones, the left zone's width with two.
 */
fun barZoneAt(x: Float, width: Int, count: Int, split: Int): Int {
    if (width <= 0) return barZonesFor(count).first()
    val f = x / width
    return when (count.coerceIn(1, 3)) {
        1 -> 1
        2 -> if (f < split / 100f) 0 else 2
        else -> {
            val side = (1f - split / 100f) / 2f
            when {
                f < side -> 0
                f < side + split / 100f -> 1
                else -> 2
            }
        }
    }
}

/**
 * Counts taps per zone. A tap sequence fires as soon as it reaches the highest tap count assigned
 * to its zone; otherwise it waits [tapWindowMs] after the last tap for another one and then fires
 * the count reached (if that count is assigned). A tap in another zone ends the pending sequence.
 *
 * @param maxTaps highest assigned tap count for a zone (0 = no tap gesture there).
 */
class BarTapMachine(private val tapWindowMs: Long, private val maxTaps: (zone: Int) -> Int) {
    /** What to do after a tap: run [fire] now (zone to taps), and/or wait until [waitUntil]. */
    data class Result(val fire: List<Pair<Int, Int>> = emptyList(), val waitUntil: Long? = null)

    private var zone = -1
    private var count = 0
    private var lastUp = 0L

    fun onTap(tapZone: Int, timeMs: Long): Result {
        val fire = mutableListOf<Pair<Int, Int>>()
        if (count > 0 && (tapZone != zone || timeMs - lastUp > tapWindowMs)) {
            fire += zone to count
            count = 0
        }
        val max = maxTaps(tapZone)
        if (max <= 0) {
            reset()
            return Result(fire)
        }
        zone = tapZone
        count += 1
        lastUp = timeMs
        if (count >= max) {
            fire += zone to count
            reset()
            return Result(fire)
        }
        return Result(fire, timeMs + tapWindowMs)
    }

    /** Called at the deadline returned by [onTap]; returns the sequence to fire, if it expired. */
    fun onTimeout(timeMs: Long): Pair<Int, Int>? {
        if (count == 0 || timeMs - lastUp < tapWindowMs) return null
        val result = zone to count
        reset()
        return result
    }

    fun reset() {
        zone = -1
        count = 0
        lastUp = 0L
    }
}
