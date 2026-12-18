package com.dragolabs.able.feature.tools.obd

import android.content.Context
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Connection state of the OBD tool. */
sealed interface ObdConnState {
    data object Idle : ObdConnState
    data class Connecting(val adapter: AdapterRef, val step: InitStep?) : ObdConnState
    data class Connected(val adapter: AdapterRef, val report: ElmInitReport, val description: String) : ObdConnState
    data class Failed(val adapter: AdapterRef?, val error: ConnectError, val detail: String? = null, val elmError: ElmError? = null) : ObdConnState
}

/** Display metadata of a channel (standard PID channel or custom PID). */
data class ChannelInfo(val id: String, val name: Txt, val unit: String, val min: Double, val max: Double, val decimals: Int)

data class ChannelStats(val min: Double, val max: Double, val sum: Double, val count: Int) {
    val avg: Double get() = if (count > 0) sum / count else Double.NaN
    fun add(v: Double) = ChannelStats(min(min, v), max(max, v), sum + v, count + 1)

    companion object {
        fun of(v: Double) = ChannelStats(v, v, v, 1)
    }
}

data class LiveSnapshot(
    val values: Map<String, Double> = emptyMap(),
    val stats: Map<String, ChannelStats> = emptyMap(),
    /** Recent values per channel (oldest first) for charts. */
    val series: Map<String, List<Float>> = emptyMap(),
    val updatedAtMs: Long = 0,
    /** Request cycles per second (all demanded channels refreshed once per cycle at most). */
    val cyclesPerSecond: Double = 0.0,
    val multiPidActive: Boolean = false,
    /** Channels that the car did not answer. */
    val unavailable: Set<String> = emptySet(),
)

data class TripState(
    val running: Boolean = false,
    val distanceKm: Double = 0.0,
    val fuelLiters: Double = 0.0,
    val totalMs: Long = 0,
    val idleMs: Long = 0,
    val averageSpeed: Double? = null,
    val maxSpeed: Double = 0.0,
    val litersPer100Km: Double? = null,
    val cost: Double? = null,
    val instantLph: Double? = null,
    val instantL100: Double? = null,
    val source: FuelSource? = null,
)

data class RecordingState(
    val active: Boolean = false,
    val file: File? = null,
    val rows: Int = 0,
    val startedAtMs: Long = 0,
    val gps: Boolean = false,
)

data class GpsFix(val lat: Double, val lon: Double, val speedKmh: Double?, val timeMs: Long)

/**
 * Process-wide OBD session: one adapter link, one polling loop shared by live data, dashboard,
 * trip, performance and recording ("demands"), so screens and the recording service never open
 * a second connection. Lives outside ViewModels so a recording survives leaving the screen.
 */
object ObdManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<ObdConnState>(ObdConnState.Idle)
    val state: StateFlow<ObdConnState> = _state.asStateFlow()

    private val _settings = MutableStateFlow(ObdSettings())
    val settings: StateFlow<ObdSettings> = _settings.asStateFlow()
    private var store: ObdStore? = null

    private val _supported = MutableStateFlow<Set<Int>>(emptySet())
    val supported: StateFlow<Set<Int>> = _supported.asStateFlow()

    private val _live = MutableStateFlow(LiveSnapshot())
    val live: StateFlow<LiveSnapshot> = _live.asStateFlow()

    private val _paused = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = _paused.asStateFlow()

    private val _trip = MutableStateFlow(TripState())
    val trip: StateFlow<TripState> = _trip.asStateFlow()
    private val tripComputer = TripComputer()

    private val _perf = MutableStateFlow<Pair<PerfTest, PerfState>?>(null)
    val perf: StateFlow<Pair<PerfTest, PerfState>?> = _perf.asStateFlow()
    private var perfMeter: PerformanceMeter? = null

    private val _recording = MutableStateFlow(RecordingState())
    val recording: StateFlow<RecordingState> = _recording.asStateFlow()
    private var writer: RecordingWriter? = null
    private var lastRowMs = 0L

    val gps = MutableStateFlow<GpsFix?>(null)

    private val _voltage = MutableStateFlow<Double?>(null)
    val voltage: StateFlow<Double?> = _voltage.asStateFlow()

    private val logLines = ArrayDeque<String>()
    private val _logVersion = MutableStateFlow(0)
    val logVersion: StateFlow<Int> = _logVersion.asStateFlow()

    private val demands = mutableMapOf<String, Set<String>>()
    private val demandLock = Any()

    @Volatile var session: Elm327Session? = null
        private set
    @Volatile var diagnostics: ObdDiagnostics? = null
        private set

    private var connectJob: Job? = null
    private var pollJob: Job? = null
    private var multiPid = true
    private val series = mutableMapOf<String, ArrayDeque<Float>>()
    private val unavailableCount = mutableMapOf<String, Int>()

    private const val SERIES_POINTS = 240
    private const val SLOW_EVERY = 5
    private const val PERF_OWNER = "perf"
    const val TRIP_OWNER = "trip"
    const val RECORDING_OWNER = "recording"

    fun init(context: Context) {
        if (store != null) return
        val s = ObdStore(context.applicationContext)
        store = s
        _settings.value = s.load()
    }

    fun updateSettings(transform: (ObdSettings) -> ObdSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        store?.save(next)
    }

    // region log
    fun log(line: String) {
        val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        synchronized(logLines) {
            logLines.addLast("$stamp $line")
            while (logLines.size > 3_000) logLines.removeFirst()
        }
        _logVersion.update { it + 1 }
    }

    fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }

    fun clearLog() {
        synchronized(logLines) { logLines.clear() }
        _logVersion.update { it + 1 }
    }
    // endregion

    // region connection
    fun connect(context: Context, adapter: AdapterRef) {
        init(context)
        disconnect(keepState = false)
        val car = _settings.value.car
        updateSettings { s -> s.copy(cars = s.cars.map { if (it.id == car.id) it.copy(adapter = adapter) else it }) }
        _state.value = ObdConnState.Connecting(adapter, null)
        log("Connecting to ${adapter.label} (${adapter::class.simpleName}), profile '${car.name}' options ${car.elmOptions()}")
        connectJob = scope.launch {
            var transport: ObdTransport? = null
            try {
                transport = ObdLinks.open(context.applicationContext, adapter)
                val s = Elm327Session(transport, trace = { log(it.replace("\r", "\\r")) })
                val report = s.initialize(car.elmOptions()) { step -> _state.value = ObdConnState.Connecting(adapter, step) }
                log("Init report: $report")
                if (report.protocol == ElmProtocol.J1939) {
                    transport.close()
                    _state.value = ObdConnState.Failed(adapter, ConnectError.J1939_UNSUPPORTED)
                    return@launch
                }
                if (!report.ecuConnected) {
                    transport.close()
                    _state.value = ObdConnState.Failed(adapter, ConnectError.NO_ECU, elmError = report.error)
                    return@launch
                }
                session = s
                val d = ObdDiagnostics(s, report.protocol, car.timeoutHex)
                diagnostics = d
                multiPid = car.multiPid
                _voltage.value = report.voltage
                _supported.value = d.supportedPids(report.pids0100)
                log("Supported PIDs: ${_supported.value.sorted().joinToString(" ") { "%02X".format(it) }}")
                _state.value = ObdConnState.Connected(adapter, report, transport.description)
                startPolling()
            } catch (e: CancellationException) {
                transport?.close()
                throw e
            } catch (e: ObdConnectException) {
                transport?.close()
                log("Connection failed: ${e.reason} ${e.message}")
                _state.value = ObdConnState.Failed(adapter, e.reason, e.message)
            } catch (e: NotAnElmException) {
                transport?.close()
                log("Not an ELM327: ${e.message}")
                _state.value = ObdConnState.Failed(adapter, ConnectError.NOT_ELM, e.message)
            } catch (e: IOException) {
                transport?.close()
                log("Link error: ${e.message}")
                _state.value = ObdConnState.Failed(adapter, ConnectError.LINK_LOST, e.message)
            }
        }
    }

    fun reconnect(context: Context) {
        val adapter = when (val s = _state.value) {
            is ObdConnState.Failed -> s.adapter
            is ObdConnState.Connected -> s.adapter
            else -> null
        } ?: _settings.value.car.adapter ?: return
        connect(context, adapter)
    }

    fun disconnect(keepState: Boolean = false) {
        stopRecording()
        stopPerf()
        connectJob?.cancel()
        pollJob?.cancel()
        pollJob = null
        session?.close()
        session = null
        diagnostics = null
        _supported.value = emptySet()
        _live.value = LiveSnapshot()
        synchronized(series) { series.clear() }
        unavailableCount.clear()
        if (!keepState) _state.value = ObdConnState.Idle
    }

    private fun onLinkLost(e: Exception) {
        log("Link lost: ${e.message}")
        val adapter = (state.value as? ObdConnState.Connected)?.adapter
        stopRecording()
        pollJob = null
        session?.close()
        session = null
        diagnostics = null
        _state.value = ObdConnState.Failed(adapter, ConnectError.LINK_LOST, e.message)
    }

    /** Runs a one-shot diagnostic operation; link loss is turned into the Failed state. */
    suspend fun <T> run(block: suspend (ObdDiagnostics) -> T): T? {
        val d = diagnostics ?: return null
        return try {
            block(d)
        } catch (e: ObdLinkException) {
            onLinkLost(e)
            null
        }
    }
    // endregion

    // region polling
    fun setDemand(owner: String, channels: Set<String>) {
        synchronized(demandLock) {
            if (channels.isEmpty()) demands.remove(owner) else demands[owner] = channels
        }
    }

    fun setPaused(value: Boolean) {
        _paused.value = value
    }

    fun resetStats() {
        synchronized(series) { series.clear() }
        _live.update { it.copy(stats = emptyMap()) }
    }

    fun channelInfo(id: String, settings: ObdSettings = _settings.value): ChannelInfo? {
        ObdPids.channel(id)?.let { (_, ch) -> return ChannelInfo(ch.id, ch.name, ch.unit, ch.min, ch.max, ch.decimals) }
        if (id.startsWith("C:")) {
            val p = settings.customPids.firstOrNull { it.channelId == id } ?: return null
            return ChannelInfo(id, Txt(p.name, p.name), p.unit, p.min, p.max, 2)
        }
        return null
    }

    /** Standard channels the connected car supports, in PID order. */
    fun availableChannels(): List<ChannelInfo> {
        val sup = _supported.value
        return ObdPids.all.filter { it.pid in sup }.flatMap { d -> d.channels.map { ChannelInfo(it.id, it.name, it.unit, it.min, it.max, it.decimals) } } +
            _settings.value.customPids.map { ChannelInfo(it.channelId, Txt(it.name, it.name), it.unit, it.min, it.max, 2) }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var cycle = 0
            var lastKeepAlive = System.currentTimeMillis()
            val cycleTimes = ArrayDeque<Long>()
            while (isActive) {
                val d = diagnostics ?: break
                val wanted = synchronized(demandLock) {
                    if (PERF_OWNER in demands) demands[PERF_OWNER]!! else demands.values.flatten().toSet()
                }
                val now = System.currentTimeMillis()
                if (wanted.isEmpty() || _paused.value) {
                    if (now - lastKeepAlive > 5_000) {
                        lastKeepAlive = now
                        try {
                            // Keep-alive / link check: also refreshes the battery voltage.
                            session?.exchange("ATRV")?.valueOrNull()?.text?.let(ElmParser::parseVoltage)?.let { _voltage.value = it }
                        } catch (e: ObdLinkException) {
                            onLinkLost(e)
                            break
                        }
                    }
                    delay(200)
                    continue
                }
                try {
                    val values = pollOnce(d, wanted, cycle)
                    lastKeepAlive = System.currentTimeMillis()
                    cycleTimes.addLast(lastKeepAlive)
                    while (cycleTimes.size > 10) cycleTimes.removeFirst()
                    val rate = if (cycleTimes.size >= 2) (cycleTimes.size - 1) * 1000.0 / max(1L, cycleTimes.last - cycleTimes.first) else 0.0
                    publish(values, wanted, lastKeepAlive, rate)
                } catch (e: ObdLinkException) {
                    onLinkLost(e)
                    break
                }
                cycle++
                if (PERF_OWNER !in demands) delay(20)
            }
        }
    }

    private suspend fun pollOnce(d: ObdDiagnostics, wanted: Set<String>, cycle: Int): Map<String, Double> {
        val sup = _supported.value
        val pids = wanted.mapNotNull { ObdPids.channel(it)?.first }.distinct().filter { sup.isEmpty() || it.pid in sup }
        val due = pids.filter { !it.slow || cycle % SLOW_EVERY == 0 || it.channels.none { ch -> ch.id in _live.value.values } }
        val (raw, multiOk) = d.readPids(due.map { it.pid }, multiPid)
        if (multiPid && !multiOk) {
            multiPid = false
            log("Multi-PID requests disabled for this session (adapter/ECU answered only part of the list)")
        }
        val out = mutableMapOf<String, Double>()
        for (def in due) {
            val data = raw[def.pid]
            def.channels.forEach { ch ->
                val v = data?.let(ch.decode)
                if (v != null && v.isFinite()) out[ch.id] = v
            }
        }
        val custom = _settings.value.customPids.filter { it.channelId in wanted }
        for (p in custom) {
            val r = d.readCustom(p)
            if (r is ObdOutcome.Ok) out[p.channelId] = r.value
        }
        return out
    }

    private fun publish(values: Map<String, Double>, wanted: Set<String>, now: Long, rate: Double) {
        val prev = _live.value
        val merged = prev.values.filterKeys { it in wanted } + values
        val stats = prev.stats.toMutableMap()
        values.forEach { (k, v) -> stats[k] = stats[k]?.add(v) ?: ChannelStats.of(v) }
        val seriesCopy = synchronized(series) {
            values.forEach { (k, v) ->
                val buf = series.getOrPut(k) { ArrayDeque() }
                buf.addLast(v.toFloat())
                while (buf.size > SERIES_POINTS) buf.removeFirst()
            }
            wanted.associateWith { id -> series[id]?.toList().orEmpty() }
        }
        wanted.forEach { id ->
            if (id in values) unavailableCount.remove(id) else unavailableCount[id] = (unavailableCount[id] ?: 0) + 1
        }
        val unavailable = unavailableCount.filterValues { it >= 3 }.keys
        _live.value = LiveSnapshot(
            values = merged,
            stats = stats,
            series = seriesCopy,
            updatedAtMs = now,
            cyclesPerSecond = rate,
            multiPidActive = multiPid && (diagnostics?.isCan == true),
            unavailable = unavailable,
        )
        onTripSample(now, merged)
        onPerfSample(now, values)
        onRecordSample(now, merged)
    }
    // endregion

    // region trip
    val TRIP_CHANNELS = setOf(0x0D, 0x10, 0x5E, 0x0B, 0x0F, 0x0C, 0x44).map { ObdPids.channelId(it) }.toSet()

    fun startTrip(reset: Boolean) {
        if (reset) tripComputer.reset()
        setDemand(TRIP_OWNER, TRIP_CHANNELS)
        _trip.update { it.copy(running = true) }
    }

    fun stopTrip() {
        setDemand(TRIP_OWNER, emptySet())
        _trip.update { it.copy(running = false) }
    }

    fun resetTrip() {
        tripComputer.reset()
        _trip.update { TripState(running = it.running) }
    }

    private fun onTripSample(now: Long, values: Map<String, Double>) {
        if (!_trip.value.running) return
        val car = _settings.value.car
        val speed = values[ObdPids.channelId(0x0D)]
        val rate = FuelMath.rate(values, car)
        tripComputer.add(now, speed, rate?.litersPerHour)
        _trip.value = TripState(
            running = true,
            distanceKm = tripComputer.distanceKm,
            fuelLiters = tripComputer.fuelLiters,
            totalMs = tripComputer.totalMs,
            idleMs = tripComputer.idleMs,
            averageSpeed = tripComputer.averageSpeed,
            maxSpeed = tripComputer.maxSpeed,
            litersPer100Km = tripComputer.litersPer100Km,
            cost = tripComputer.cost(car.fuelPrice),
            instantLph = rate?.litersPerHour,
            instantL100 = rate?.litersPer100Km(speed),
            source = rate?.source,
        )
    }
    // endregion

    // region performance
    fun startPerf(test: PerfTest) {
        val meter = PerformanceMeter(test)
        perfMeter = meter
        _perf.value = test to meter.state
        setDemand(PERF_OWNER, setOf(ObdPids.channelId(0x0D)))
    }

    fun stopPerf() {
        perfMeter = null
        _perf.value = null
        setDemand(PERF_OWNER, emptySet())
    }

    private fun onPerfSample(now: Long, values: Map<String, Double>) {
        val meter = perfMeter ?: return
        val speed = values[ObdPids.channelId(0x0D)] ?: return
        val st = meter.onSample(now, speed)
        _perf.value = meter.test to st
        if (st is PerfState.Done || st is PerfState.Aborted) {
            setDemand(PERF_OWNER, emptySet())
            perfMeter = null
            if (st is PerfState.Done) updateSettings { it.copy(perfHistory = (listOf(st.result) + it.perfHistory).take(50)) }
        }
    }
    // endregion

    // region recording
    fun recordingsDir(context: Context): File = File(context.filesDir, "obd/recordings").apply { mkdirs() }

    /** Opens the CSV file and registers the channels; the foreground service keeps the process alive. */
    fun startRecording(context: Context, channels: List<String>, gpsEnabled: Boolean): File? {
        if (_recording.value.active || channels.isEmpty()) return null
        val name = "obd-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".csv"
        val file = File(recordingsDir(context), name)
        val cols = buildList {
            if (gpsEnabled) {
                add(RecColumn(RecordingCsv.GPS_LAT, "Latitude", "deg"))
                add(RecColumn(RecordingCsv.GPS_LON, "Longitude", "deg"))
                add(RecColumn(RecordingCsv.GPS_SPEED, "GPS speed", "km/h"))
            }
            channels.forEach { id -> channelInfo(id)?.let { add(RecColumn(id, it.name.en, it.unit)) } }
        }
        writer = try {
            RecordingWriter(file, cols)
        } catch (e: IOException) {
            log("Cannot create recording: ${e.message}")
            return null
        }
        lastRowMs = 0
        setDemand(RECORDING_OWNER, channels.toSet())
        _recording.value = RecordingState(active = true, file = file, startedAtMs = System.currentTimeMillis(), gps = gpsEnabled)
        log("Recording to ${file.name}: ${channels.joinToString()}")
        return file
    }

    fun stopRecording() {
        val w = writer ?: return
        writer = null
        w.close()
        setDemand(RECORDING_OWNER, emptySet())
        log("Recording stopped: ${w.rows} rows")
        _recording.value = RecordingState(active = false, file = w.file, rows = w.rows)
    }

    private fun onRecordSample(now: Long, values: Map<String, Double>) {
        val w = writer ?: return
        val interval = _settings.value.recordIntervalMs
        if (now - lastRowMs < interval) return
        lastRowMs = now
        val row = values.toMutableMap()
        gps.value?.takeIf { now - it.timeMs < 5_000 }?.let { fix ->
            row[RecordingCsv.GPS_LAT] = fix.lat
            row[RecordingCsv.GPS_LON] = fix.lon
            fix.speedKmh?.let { row[RecordingCsv.GPS_SPEED] = it }
        }
        try {
            w.write(now, row)
            _recording.update { it.copy(rows = w.rows) }
        } catch (e: IOException) {
            log("Recording write failed: ${e.message}")
            stopRecording()
        }
    }
    // endregion
}
