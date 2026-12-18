package com.dragolabs.able.feature.battery.domain

import com.dragolabs.able.core.model.BatteryState
import com.dragolabs.able.core.model.BatteryStatus
import kotlin.math.abs

/** Direction of the battery current: into the battery (charging) or out of it. */
enum class CurrentDirection { INTO_BATTERY, FROM_BATTERY }

/** Battery current with an explicit direction, ready to show as "+900 mA · charging". */
data class DirectedCurrent(val milliAmperes: Int, val direction: CurrentDirection) {
    val signedMilliAmperes: Int get() = if (direction == CurrentDirection.INTO_BATTERY) milliAmperes else -milliAmperes
}

/**
 * Battery current with a direction the user can trust (UI/UX audit 2026-12: "900 mA" shown while
 * "plugged in, not charging" had no sign and no source).
 *
 * The sign of BATTERY_PROPERTY_CURRENT_NOW differs between devices, so the direction comes from
 * Android's charging state, not from the sign. When the state does not say where the current goes
 * (plugged in but not charging, full, unknown) the value is not reliable and this returns null:
 * the UI hides it instead of guessing.
 */
fun directedCurrent(status: BatteryStatus): DirectedCurrent? {
    val micro = status.currentMicroAmperes ?: return null
    if (micro == 0 || micro == Int.MIN_VALUE) return null
    val milli = abs(micro.toLong()) / 1000
    if (milli <= 0L || milli > MAX_PLAUSIBLE_MA) return null
    val direction = when (status.state) {
        BatteryState.CHARGING -> CurrentDirection.INTO_BATTERY
        BatteryState.DISCHARGING -> CurrentDirection.FROM_BATTERY
        BatteryState.FULL, BatteryState.NOT_CHARGING, BatteryState.UNKNOWN -> return null
    }
    return DirectedCurrent(milli.toInt(), direction)
}

/** Anything above this is a unit error (some kernels report mA or nA), not a real current. */
private const val MAX_PLAUSIBLE_MA = 20_000L
