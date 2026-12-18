package com.dragolabs.able.feature.battery.domain

import com.dragolabs.able.core.model.BatteryState
import com.dragolabs.able.core.model.BatteryStatus
import com.dragolabs.able.core.model.PlugType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CurrentFlowTest {
    private fun status(state: BatteryState, micro: Int?, plug: PlugType = PlugType.NONE) =
        BatteryStatus.Unavailable.copy(state = state, currentMicroAmperes = micro, plugType = plug)

    @Test
    fun chargingIsIntoBatteryWhateverTheSign() {
        assertEquals(DirectedCurrent(900, CurrentDirection.INTO_BATTERY), directedCurrent(status(BatteryState.CHARGING, -900_000, PlugType.USB)))
        assertEquals(900, directedCurrent(status(BatteryState.CHARGING, 900_000, PlugType.AC))?.signedMilliAmperes)
    }

    @Test
    fun dischargingUnpluggedIsFromBattery() {
        val c = directedCurrent(status(BatteryState.DISCHARGING, 350_000))
        assertEquals(CurrentDirection.FROM_BATTERY, c?.direction)
        assertEquals(-350, c?.signedMilliAmperes)
    }

    @Test
    fun ambiguousStatesAreHidden() {
        // The audit case: plugged in, not charging, 900 mA with no direction.
        assertNull(directedCurrent(status(BatteryState.NOT_CHARGING, 900_000, PlugType.USB)))
        assertNull(directedCurrent(status(BatteryState.FULL, 50_000, PlugType.AC)))
        assertNull(directedCurrent(status(BatteryState.UNKNOWN, 50_000)))
        // A weak charger: Android says the battery is discharging, so the direction is known.
        assertEquals(-200, directedCurrent(status(BatteryState.DISCHARGING, 200_000, PlugType.USB))?.signedMilliAmperes)
    }

    @Test
    fun missingOrImplausibleValuesAreHidden() {
        assertNull(directedCurrent(status(BatteryState.DISCHARGING, null)))
        assertNull(directedCurrent(status(BatteryState.DISCHARGING, 0)))
        assertNull(directedCurrent(status(BatteryState.DISCHARGING, Int.MIN_VALUE)))
        assertNull(directedCurrent(status(BatteryState.DISCHARGING, 500)))
        assertNull(directedCurrent(status(BatteryState.DISCHARGING, 90_000_000)))
    }
}
