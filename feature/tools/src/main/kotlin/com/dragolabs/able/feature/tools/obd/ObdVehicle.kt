package com.dragolabs.able.feature.tools.obd

import kotlin.math.max

/** Fuel properties used for estimates: stoichiometric air/fuel ratio and density (g/L at ~15 °C). */
enum class FuelType(val label: Txt, val stoichAfr: Double, val densityGPerL: Double) {
    GASOLINE(Txt("Petrol", "Benzina"), 14.7, 745.0),
    DIESEL(Txt("Diesel", "Diesel"), 14.5, 832.0),
    LPG(Txt("LPG", "GPL"), 15.5, 540.0),
    E85(Txt("Ethanol E85", "Etanolo E85"), 9.8, 785.0),
}

/** Where the adapter is reachable. */
sealed interface AdapterRef {
    val label: String

    data class Classic(val address: String, val name: String) : AdapterRef {
        override val label get() = name.ifBlank { address }
    }

    data class Ble(val address: String, val name: String) : AdapterRef {
        override val label get() = name.ifBlank { address }
    }

    data class Wifi(val host: String, val port: Int) : AdapterRef {
        override val label get() = "$host:$port"
    }

    /** Built-in simulated car for trying the tool without an adapter (clearly labelled demo). */
    data object Demo : AdapterRef {
        override val label get() = "Demo"
    }
}

/** A car in the garage: estimates and connection settings are per car. */
data class CarProfile(
    val id: String,
    val name: String,
    val fuel: FuelType = FuelType.GASOLINE,
    val displacementLiters: Double = 1.4,
    /** Volumetric efficiency for the speed-density estimate (0.5..1.2). */
    val volumetricEfficiency: Double = 0.85,
    /** Fuel price per litre, user-entered, for trip cost (0 = not set). */
    val fuelPrice: Double = 0.0,
    val protocol: ElmProtocol = ElmProtocol.AUTO,
    val adaptiveTiming: Int = 1,
    val timeoutHex: Int? = null,
    val allowLongMessages: Boolean = false,
    val isoBaud: Int? = null,
    /** Several PIDs per request on CAN (faster). Turn off for clones that mishandle it. */
    val multiPid: Boolean = true,
    val adapter: AdapterRef? = null,
) {
    fun elmOptions() = ElmOptions(protocol, adaptiveTiming, timeoutHex, allowLongMessages, isoBaud)
}

enum class FuelSource { PID_FUEL_RATE, MAF, SPEED_DENSITY }

data class FuelRate(val litersPerHour: Double, val source: FuelSource) {
    fun litersPer100Km(speedKmh: Double?): Double? =
        if (speedKmh != null && speedKmh >= FuelMath.MIN_SPEED_FOR_DISTANCE) litersPerHour / speedKmh * 100 else null
}

/**
 * Fuel consumption ESTIMATES. Order of preference: PID 5E (engine fuel rate reported by the ECU),
 * then MAF (petrol/LPG/E85 only: diesel runs lean so air flow does not give fuel flow), then
 * speed-density from MAP + IAT + RPM with the displacement and volumetric efficiency of the profile.
 */
object FuelMath {
    const val MIN_SPEED_FOR_DISTANCE = 5.0
    private const val R_AIR = 287.05

    fun rate(values: Map<String, Double>, car: CarProfile): FuelRate? {
        values[ObdPids.channelId(0x5E)]?.let { return FuelRate(it, FuelSource.PID_FUEL_RATE) }
        if (car.fuel == FuelType.DIESEL) return null
        val lambda = values[ObdPids.channelId(0x44)]?.takeIf { it in 0.5..2.0 } ?: 1.0
        values[ObdPids.channelId(0x10)]?.let { maf ->
            return FuelRate(airToLitersPerHour(maf, car.fuel, lambda), FuelSource.MAF)
        }
        val map = values[ObdPids.channelId(0x0B)] ?: return null
        val iat = values[ObdPids.channelId(0x0F)] ?: return null
        val rpm = values[ObdPids.channelId(0x0C)] ?: return null
        val air = speedDensityAirGps(rpm, map, iat, car.displacementLiters, car.volumetricEfficiency)
        return FuelRate(airToLitersPerHour(air, car.fuel, lambda), FuelSource.SPEED_DENSITY)
    }

    fun airToLitersPerHour(airGps: Double, fuel: FuelType, lambda: Double = 1.0): Double =
        airGps / (fuel.stoichAfr * lambda) * 3600.0 / fuel.densityGPerL

    /** Air mass flow (g/s) of a 4-stroke engine: half a displacement per revolution at the given density. */
    fun speedDensityAirGps(rpm: Double, mapKpa: Double, iatC: Double, displacementL: Double, ve: Double): Double {
        val density = mapKpa * 1000.0 / (R_AIR * (iatC + 273.15)) // kg/m3
        val volumePerSecond = rpm / 120.0 * displacementL / 1000.0 * ve // m3/s
        return density * volumePerSecond * 1000.0
    }
}

/** Trip computer integrating speed and fuel rate samples. All fuel values are estimates. */
class TripComputer {
    var distanceKm = 0.0
        private set
    var fuelLiters = 0.0
        private set
    var drivingMs = 0L
        private set
    var idleMs = 0L
        private set
    var maxSpeed = 0.0
        private set
    private var lastMs: Long? = null
    private var lastSpeed: Double? = null

    fun reset() {
        distanceKm = 0.0; fuelLiters = 0.0; drivingMs = 0; idleMs = 0; maxSpeed = 0.0; lastMs = null; lastSpeed = null
    }

    /** Adds a sample; gaps over 10 s (connection lost) are not integrated. */
    fun add(timeMs: Long, speedKmh: Double?, fuelLph: Double?) {
        val prev = lastMs
        lastMs = timeMs
        if (prev != null) {
            val dt = timeMs - prev
            if (dt in 1..10_000) {
                val v = speedKmh ?: lastSpeed ?: 0.0
                val vAvg = ((lastSpeed ?: v) + v) / 2.0
                distanceKm += vAvg * dt / 3_600_000.0
                if (fuelLph != null) fuelLiters += fuelLph * dt / 3_600_000.0
                if (v < 1.0) idleMs += dt else drivingMs += dt
            }
        }
        if (speedKmh != null) {
            lastSpeed = speedKmh
            maxSpeed = max(maxSpeed, speedKmh)
        }
    }

    val totalMs: Long get() = drivingMs + idleMs
    val averageSpeed: Double? get() = if (totalMs > 0) distanceKm / (totalMs / 3_600_000.0) else null
    val litersPer100Km: Double? get() = if (distanceKm >= 0.1) fuelLiters / distanceKm * 100 else null
    fun cost(pricePerLiter: Double): Double? = if (pricePerLiter > 0) fuelLiters * pricePerLiter else null
}

enum class PerfTestKind { ACCELERATION, QUARTER_MILE, EIGHTH_MILE, BRAKING }

data class PerfTest(val kind: PerfTestKind, val fromKmh: Int = 0, val toKmh: Int = 100) {
    val id: String get() = "${kind.name}:$fromKmh:$toKmh"

    companion object {
        val PRESETS = listOf(
            PerfTest(PerfTestKind.ACCELERATION, 0, 100),
            PerfTest(PerfTestKind.ACCELERATION, 0, 60),
            PerfTest(PerfTestKind.ACCELERATION, 80, 120),
            PerfTest(PerfTestKind.ACCELERATION, 100, 200),
            PerfTest(PerfTestKind.QUARTER_MILE),
            PerfTest(PerfTestKind.EIGHTH_MILE),
            PerfTest(PerfTestKind.BRAKING, 100, 0),
            PerfTest(PerfTestKind.BRAKING, 50, 0),
        )
    }
}

data class PerfResult(
    val test: PerfTest,
    val timestampMs: Long,
    val seconds: Double,
    /** Metres travelled during the run (braking distance, or distance of the acceleration run). */
    val distanceM: Double,
    /** Speed at the end (trap speed for 1/4 and 1/8 mile). */
    val endSpeedKmh: Double,
    /** Average interval between speed samples: lower is more accurate. */
    val sampleIntervalMs: Long,
)

sealed interface PerfState {
    /** Waiting for the right starting condition (e.g. stop the car for 0-100). */
    data object WaitingForStart : PerfState
    data object Armed : PerfState
    data class Running(val elapsedS: Double, val distanceM: Double, val speedKmh: Double) : PerfState
    data class Done(val result: PerfResult) : PerfState
    data class Aborted(val reason: PerfAbort) : PerfState
}

enum class PerfAbort { SLOWED_DOWN, ACCELERATED, NO_DATA, TIMEOUT }

/**
 * Speed-based performance meter. Crossing times are linearly interpolated between samples, so the
 * precision depends on the sample rate of PID 0D (shown with the result).
 */
class PerformanceMeter(val test: PerfTest, private val nowMs: () -> Long = { System.currentTimeMillis() }) {
    var state: PerfState = PerfState.WaitingForStart
        private set

    private var lastT: Long? = null
    private var lastV: Double? = null
    private var startT: Double? = null
    private var distance = 0.0
    private var samples = 0
    private var firstSampleT: Long? = null

    private val targetDistance = when (test.kind) {
        PerfTestKind.QUARTER_MILE -> 402.336
        PerfTestKind.EIGHTH_MILE -> 201.168
        else -> 0.0
    }

    private val standing get() = test.kind == PerfTestKind.QUARTER_MILE || test.kind == PerfTestKind.EIGHTH_MILE || (test.kind == PerfTestKind.ACCELERATION && test.fromKmh == 0)

    fun onSample(timeMs: Long, speedKmh: Double): PerfState {
        val prevT = lastT
        val prevV = lastV
        lastT = timeMs
        lastV = speedKmh
        if (state is PerfState.Done || state is PerfState.Aborted) return state
        if (prevT != null && timeMs - prevT > 3_000 && state is PerfState.Running) {
            state = PerfState.Aborted(PerfAbort.NO_DATA)
            return state
        }
        when (state) {
            PerfState.WaitingForStart, PerfState.Armed -> {
                val armed = when (test.kind) {
                    PerfTestKind.BRAKING -> speedKmh >= test.fromKmh + 3
                    else -> if (standing) speedKmh < 0.5 else speedKmh < test.fromKmh - 2
                }
                if (armed) {
                    state = PerfState.Armed
                } else if (state == PerfState.Armed && prevT != null && prevV != null) {
                    val crossing = when (test.kind) {
                        PerfTestKind.BRAKING -> speedKmh <= test.fromKmh
                        else -> if (standing) speedKmh >= 0.5 else speedKmh >= test.fromKmh
                    }
                    if (crossing) {
                        val threshold = if (standing) 0.0 else test.fromKmh.toDouble()
                        // For a standing start the run begins at the last zero sample.
                        val t0 = if (standing) prevT.toDouble() else interpolate(prevT, prevV, timeMs, speedKmh, threshold)
                        startT = t0
                        firstSampleT = prevT
                        samples = 1
                        distance = 0.0
                        val v0 = if (standing) 0.0 else threshold
                        distance += (v0 + speedKmh) / 2.0 / 3.6 * ((timeMs - t0) / 1000.0)
                        state = PerfState.Running((timeMs - t0) / 1000.0, distance, speedKmh)
                        return checkEnd(prevT, prevV, timeMs, speedKmh)
                    }
                }
            }
            is PerfState.Running -> {
                if (prevT != null && prevV != null) {
                    samples++
                    distance += (prevV + speedKmh) / 2.0 / 3.6 * ((timeMs - prevT) / 1000.0)
                    state = PerfState.Running((timeMs - startT!!) / 1000.0, distance, speedKmh)
                    return checkEnd(prevT, prevV, timeMs, speedKmh)
                }
            }
            else -> Unit
        }
        return state
    }

    private fun checkEnd(prevT: Long, prevV: Double, t: Long, v: Double): PerfState {
        val start = startT ?: return state
        val elapsed = (t - start) / 1000.0
        if (elapsed > 120) {
            state = PerfState.Aborted(PerfAbort.TIMEOUT)
            return state
        }
        val interval = firstSampleT?.let { (t - it) / max(1, samples) } ?: 0L
        when (test.kind) {
            PerfTestKind.ACCELERATION -> {
                if (v >= test.toKmh) {
                    val tEnd = interpolate(prevT, prevV, t, v, test.toKmh.toDouble())
                    state = PerfState.Done(PerfResult(test, nowMs(), (tEnd - start) / 1000.0, distance, test.toKmh.toDouble(), interval))
                } else if (v < prevV - 8 || (!standing && v < test.fromKmh - 3)) {
                    state = PerfState.Aborted(PerfAbort.SLOWED_DOWN)
                }
            }
            PerfTestKind.QUARTER_MILE, PerfTestKind.EIGHTH_MILE -> {
                if (distance >= targetDistance) {
                    state = PerfState.Done(PerfResult(test, nowMs(), elapsed, targetDistance, v, interval))
                } else if (v < 1.0 && elapsed > 2) {
                    state = PerfState.Aborted(PerfAbort.SLOWED_DOWN)
                }
            }
            PerfTestKind.BRAKING -> {
                if (v < 0.5) {
                    state = PerfState.Done(PerfResult(test, nowMs(), elapsed, distance, 0.0, interval))
                } else if (v > prevV + 3) {
                    state = PerfState.Aborted(PerfAbort.ACCELERATED)
                }
            }
        }
        return state
    }

    private fun interpolate(t1: Long, v1: Double, t2: Long, v2: Double, target: Double): Double {
        if (v2 == v1) return t2.toDouble()
        val f = ((target - v1) / (v2 - v1)).coerceIn(0.0, 1.0)
        return t1 + (t2 - t1) * f
    }
}
