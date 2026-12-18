package com.dragolabs.able.feature.tools.obd

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dragolabs.able.feature.tools.R
import com.dragolabs.able.feature.tools.common.UiMessage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class TerminalLine(val text: String, val fromUser: Boolean)

data class RecordingFile(val file: File, val sizeBytes: Long, val modifiedMs: Long)

@Immutable
data class ObdUiState(
    val bonded: List<AdapterCandidate> = emptyList(),
    val scanned: List<AdapterCandidate> = emptyList(),
    val scanning: Boolean = false,
    val busy: Set<String> = emptySet(),
    val dtcReport: DtcReport? = null,
    val udsDtcs: Map<String, ObdOutcome<List<Dtc>>> = emptyMap(),
    val freezeFrame: FreezeFrame? = null,
    val freezeFrameRead: Boolean = false,
    val snapshot: Pair<String, String?>? = null,
    val readinessSinceClear: Readiness? = null,
    val readinessThisCycle: Readiness? = null,
    val readinessRead: Boolean = false,
    val vehicleInfo: VehicleInfo? = null,
    val ecus: List<EcuInfo>? = null,
    val ecuProgress: Pair<Int, Int>? = null,
    val mode06: List<Mode06Result>? = null,
    val terminal: List<TerminalLine> = emptyList(),
    val pendingRiskyCommand: String? = null,
    val recordings: List<RecordingFile> = emptyList(),
    val playback: Recording? = null,
    val playbackName: String? = null,
    val message: UiMessage? = null,
)

class ObdViewModel(private val appContext: Context) : ViewModel() {

    private val _ui = MutableStateFlow(ObdUiState())
    val ui: StateFlow<ObdUiState> = _ui.asStateFlow()

    val conn = ObdManager.state
    val settings = ObdManager.settings
    val live = ObdManager.live
    val supported = ObdManager.supported
    val paused = ObdManager.paused
    val trip = ObdManager.trip
    val perf = ObdManager.perf
    val recording = ObdManager.recording
    val voltage = ObdManager.voltage
    val logVersion = ObdManager.logVersion

    private var scanJob: Job? = null

    init {
        ObdManager.init(appContext)
        refreshRecordings()
    }

    fun consumeMessage() = _ui.update { it.copy(message = null) }
    private fun message(res: Int, vararg args: Any) = _ui.update { it.copy(message = UiMessage(res, *args)) }

    // region adapters
    fun refreshBonded() = _ui.update { it.copy(bonded = ObdLinks.bondedDevices(appContext)) }

    fun startScan() {
        if (scanJob?.isActive == true) return
        _ui.update { it.copy(scanning = true, scanned = emptyList()) }
        scanJob = viewModelScope.launch {
            withTimeoutOrNull(12_000) {
                ObdLinks.scanBle(appContext)
                    .catch { message(R.string.obd_scan_failed) }
                    .collect { c ->
                        _ui.update { s ->
                            if (s.scanned.any { it.ref == c.ref } || s.bonded.any { it.ref.label == c.ref.label && (it.ref as? AdapterRef.Ble)?.address == (c.ref as AdapterRef.Ble).address }) s
                            else s.copy(scanned = (s.scanned + c).sortedWith(compareByDescending<AdapterCandidate> { ObdLinks.looksLikeObd(it.ref.label) }.thenByDescending { it.rssi ?: -200 }))
                        }
                    }
            }
            _ui.update { it.copy(scanning = false) }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        _ui.update { it.copy(scanning = false) }
    }

    fun connect(ref: AdapterRef) {
        stopScan()
        _ui.update { ObdUiState(recordings = it.recordings, terminal = it.terminal) }
        ObdManager.connect(appContext, ref)
    }

    fun reconnect() = ObdManager.reconnect(appContext)

    fun disconnect() = ObdManager.disconnect()
    // endregion

    private fun busy(key: String, on: Boolean) = _ui.update { it.copy(busy = if (on) it.busy + key else it.busy - key) }

    private fun launchOp(key: String, block: suspend (ObdDiagnostics) -> Unit) {
        if (key in _ui.value.busy) return
        viewModelScope.launch {
            busy(key, true)
            val ok = ObdManager.run { block(it); true }
            if (ok == null) message(R.string.obd_not_connected)
            busy(key, false)
        }
    }

    // region diagnostics
    fun readDtcs() = launchOp(BUSY_DTC) { d ->
        val report = d.dtcs()
        _ui.update { it.copy(dtcReport = report) }
        if (report.all.any { it.kind == DtcKind.STORED }) {
            val ff = d.freezeFrame()
            _ui.update { it.copy(freezeFrame = ff, freezeFrameRead = true) }
        } else {
            _ui.update { it.copy(freezeFrame = null, freezeFrameRead = true) }
        }
    }

    fun readUdsDtcs(ecu: EcuInfo) = launchOp(BUSY_UDS + ecu.responseId) { d ->
        val r = d.udsDtcs(ecu.responseId)
        _ui.update { it.copy(udsDtcs = it.udsDtcs + (ecu.responseId to r)) }
    }

    fun readSnapshot(ecu: String, dtc: Dtc) = launchOp(BUSY_SNAPSHOT) { d ->
        val raw = d.udsSnapshot(ecu, dtc)
        _ui.update { it.copy(snapshot = dtc.code to raw) }
    }

    fun dismissSnapshot() = _ui.update { it.copy(snapshot = null) }

    fun clearObdCodes() = launchOp(BUSY_CLEAR) { d ->
        ObdManager.log("User confirmed: clear OBD codes (Mode 04)")
        when (val r = d.clearObd()) {
            is ObdOutcome.Ok -> {
                if (r.value.isEmpty()) message(R.string.obd_clear_done) else message(R.string.obd_clear_remaining, r.value.size)
                _ui.update { it.copy(dtcReport = null, freezeFrame = null, freezeFrameRead = false, readinessRead = false) }
                val report = d.dtcs()
                _ui.update { it.copy(dtcReport = report) }
            }
            is ObdOutcome.Fail -> message(R.string.obd_clear_failed, r.error.name)
        }
    }

    fun clearUdsCodes(ecu: EcuInfo) = launchOp(BUSY_CLEAR) { d ->
        ObdManager.log("User confirmed: clear UDS codes (0x14 FFFFFF) on ${ecu.responseId}")
        when (val r = d.clearUds(ecu.responseId)) {
            is ObdOutcome.Ok -> {
                _ui.update { it.copy(udsDtcs = it.udsDtcs + (ecu.responseId to r)) }
                if (r.value.isEmpty()) message(R.string.obd_clear_done) else message(R.string.obd_clear_remaining, r.value.size)
            }
            is ObdOutcome.Fail -> message(R.string.obd_clear_failed, r.error.name + (if (r.error == ElmError.NEGATIVE_RESPONSE) " NRC ${r.raw}" else ""))
        }
    }

    fun readReadiness() = launchOp(BUSY_READINESS) { d ->
        val since = d.readiness(false)
        val cycle = if (0x41 in ObdManager.supported.value) d.readiness(true) else null
        _ui.update { it.copy(readinessSinceClear = since, readinessThisCycle = cycle, readinessRead = true) }
    }

    fun readInfo() = launchOp(BUSY_INFO) { d ->
        val info = d.vehicleInfo()
        _ui.update { it.copy(vehicleInfo = info) }
    }

    fun scanEcus() = launchOp(BUSY_ECUS) { d ->
        val list = d.scanEcus { i, n -> _ui.update { it.copy(ecuProgress = i to n) } }
        _ui.update { it.copy(ecus = list, ecuProgress = null) }
    }

    fun readMode06() = launchOp(BUSY_MODE06) { d ->
        val r = d.mode06()
        _ui.update { it.copy(mode06 = r) }
    }
    // endregion

    // region terminal
    fun sendTerminal(command: String, confirmed: Boolean = false) {
        val cmd = TerminalPolicy.normalize(command)
        when (TerminalPolicy.check(cmd, ObdManager.settings.value.terminalSafeMode)) {
            TerminalPolicy.Verdict.INVALID -> return message(R.string.obd_term_invalid)
            TerminalPolicy.Verdict.BLOCK -> return message(R.string.obd_term_blocked)
            TerminalPolicy.Verdict.WARN -> if (!confirmed) {
                _ui.update { it.copy(pendingRiskyCommand = cmd) }
                return
            }
            TerminalPolicy.Verdict.ALLOW -> Unit
        }
        _ui.update { it.copy(pendingRiskyCommand = null, terminal = (it.terminal + TerminalLine(cmd, true)).takeLast(300)) }
        viewModelScope.launch {
            val out = ObdManager.run { d -> d.let { ObdManager.session?.exchange(cmd, 10_000) } }
            val text = when (out) {
                null -> null
                is ObdOutcome.Ok -> out.value.lines.joinToString("\n").ifEmpty { "OK" }
                is ObdOutcome.Fail -> "(${out.error.name}) ${out.raw.trim()}"
            }
            if (text == null) message(R.string.obd_not_connected) else _ui.update { it.copy(terminal = (it.terminal + TerminalLine(text, false)).takeLast(300)) }
        }
    }

    /** Leaving the console: undo AT settings the user may have changed, then resume polling. */
    fun leaveTerminal() {
        viewModelScope.launch {
            ObdManager.run { it.restoreDefaults() }
            ObdManager.setPaused(false)
        }
    }

    fun dismissRisky() = _ui.update { it.copy(pendingRiskyCommand = null) }
    fun clearTerminal() = _ui.update { it.copy(terminal = emptyList()) }
    fun setSafeMode(on: Boolean) = ObdManager.updateSettings { it.copy(terminalSafeMode = on) }
    // endregion

    // region settings / garage / custom PIDs
    fun updateSettings(transform: (ObdSettings) -> ObdSettings) = ObdManager.updateSettings(transform)

    fun saveCar(car: CarProfile) = ObdManager.updateSettings { s ->
        val exists = s.cars.any { it.id == car.id }
        s.copy(cars = if (exists) s.cars.map { if (it.id == car.id) car else it } else s.cars + car, selectedCarId = car.id)
    }

    fun deleteCar(id: String) = ObdManager.updateSettings { s ->
        val left = s.cars.filterNot { it.id == id }.ifEmpty { listOf(CarProfile(UUID.randomUUID().toString(), "")) }
        s.copy(cars = left, selectedCarId = if (s.selectedCarId == id) left.first().id else s.selectedCarId)
    }

    fun selectCar(id: String) = ObdManager.updateSettings { it.copy(selectedCarId = id) }

    fun newId(): String = UUID.randomUUID().toString()

    fun saveCustomPid(pid: CustomPid) = ObdManager.updateSettings { s ->
        val exists = s.customPids.any { it.id == pid.id }
        s.copy(customPids = if (exists) s.customPids.map { if (it.id == pid.id) pid else it } else s.customPids + pid)
    }

    fun deleteCustomPid(id: String) = ObdManager.updateSettings { s ->
        s.copy(
            customPids = s.customPids.filterNot { it.id == id },
            liveSelection = s.liveSelection - "C:$id",
            dashboard = s.dashboard.map { p -> p.copy(gauges = p.gauges.filterNot { it.channelId == "C:$id" }) },
        )
    }

    fun testCustomPid(pid: CustomPid) = launchOp(BUSY_CUSTOM) { d ->
        when (val r = d.readCustom(pid)) {
            is ObdOutcome.Ok -> message(R.string.obd_custom_test_ok, "%.3f".format(r.value) + " " + pid.unit)
            is ObdOutcome.Fail -> message(R.string.obd_custom_test_fail, r.error.name)
        }
    }

    fun importCustomPids(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().take(MAX_IMPORT).toByteArray().toString(Charsets.UTF_8) } }.getOrNull()
            }
            if (text == null) return@launch message(R.string.obd_import_failed)
            val result = TorqueCsv.import(text) { UUID.randomUUID().toString() }
            ObdManager.updateSettings { it.copy(customPids = it.customPids + result.pids) }
            message(R.string.obd_import_done, result.pids.size, result.skipped)
        }
    }

    fun exportCustomPids(uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    appContext.contentResolver.openOutputStream(uri, "wt")?.use { it.write(TorqueCsv.export(ObdManager.settings.value.customPids).toByteArray()) } != null
                }.getOrDefault(false)
            }
            message(if (ok) R.string.obd_export_done else R.string.obd_export_failed)
        }
    }
    // endregion

    // region live / dashboard / trip / perf
    fun setDemand(owner: String, channels: Set<String>) = ObdManager.setDemand(owner, channels)
    fun setPaused(p: Boolean) = ObdManager.setPaused(p)
    fun resetStats() = ObdManager.resetStats()
    fun startTrip(reset: Boolean) = ObdManager.startTrip(reset)
    fun stopTrip() = ObdManager.stopTrip()
    fun resetTrip() = ObdManager.resetTrip()
    fun startPerf(test: PerfTest) = ObdManager.startPerf(test)
    fun stopPerf() = ObdManager.stopPerf()
    fun clearPerfHistory() = ObdManager.updateSettings { it.copy(perfHistory = emptyList()) }
    // endregion

    // region recordings
    /** Returns true when the service should be started by the caller (needs an Activity context for permissions). */
    fun startRecording(channels: List<String>, gps: Boolean): Boolean {
        val file = ObdManager.startRecording(appContext, channels, gps)
        if (file == null) {
            message(R.string.obd_rec_failed)
            return false
        }
        ObdRecordingService.start(appContext)
        return true
    }

    fun stopRecording() {
        ObdManager.stopRecording()
        refreshRecordings()
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                ObdManager.recordingsDir(appContext).listFiles { f -> f.extension == "csv" }.orEmpty()
                    .map { RecordingFile(it, it.length(), it.lastModified()) }.sortedByDescending { it.modifiedMs }
            }
            _ui.update { it.copy(recordings = list) }
        }
    }

    fun openPlayback(file: File) {
        viewModelScope.launch {
            val rec = withContext(Dispatchers.IO) { runCatching { RecordingCsv.parse(file.readText()) }.getOrNull() }
            if (rec == null) message(R.string.obd_playback_failed) else _ui.update { it.copy(playback = rec, playbackName = file.name) }
        }
    }

    fun closePlayback() = _ui.update { it.copy(playback = null, playbackName = null) }

    fun deleteRecording(file: File) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { file.delete() }
            refreshRecordings()
        }
    }

    fun exportRecording(file: File, uri: Uri) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { appContext.contentResolver.openOutputStream(uri, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } } != null }.getOrDefault(false)
            }
            message(if (ok) R.string.obd_export_done else R.string.obd_export_failed)
        }
    }
    // endregion

    override fun onCleared() {
        stopScan()
        ObdManager.stopPerf()
        // Leaving the tool closes the link unless a recording keeps it in a foreground service.
        if (!ObdManager.recording.value.active) {
            ObdManager.stopTrip()
            ObdManager.disconnect()
        }
    }

    companion object {
        const val BUSY_DTC = "dtc"
        const val BUSY_UDS = "uds:"
        const val BUSY_SNAPSHOT = "snapshot"
        const val BUSY_CLEAR = "clear"
        const val BUSY_READINESS = "readiness"
        const val BUSY_INFO = "info"
        const val BUSY_ECUS = "ecus"
        const val BUSY_MODE06 = "mode06"
        const val BUSY_CUSTOM = "custom"
        private const val MAX_IMPORT = 512 * 1024
    }
}
