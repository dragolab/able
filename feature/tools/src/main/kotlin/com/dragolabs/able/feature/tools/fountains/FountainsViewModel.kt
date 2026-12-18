package com.dragolabs.able.feature.tools.fountains

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One-shot snackbar messages. */
enum class FountainsMessage {
    PERMISSION_DENIED, LOCATION_OFF, LOCATION_FAILED,
    ZOOM_TO_UPDATE, AREA_UPDATED, AREA_OFFLINE, AREA_BUSY, AREA_FAILED,
    DATASET_READY, DATASET_REMOVED, DATASET_UNAVAILABLE, DATASET_CHECK_FAILED,
}

/** Where the points on the map come from. */
enum class FountainsSource {
    /** Overpass, area by area (phase A; also outside the offline dataset). */
    LIVE,

    /** The downloaded OpenStreetMap dataset, with newer "update this area" downloads laid over it. */
    DATASET,
}

/** Offline dataset card and info (ADR-056). */
data class OfflineDataState(
    val installed: DatasetInfo? = null,
    /** Dataset proposed for download (first download or a newer version on a metered network). */
    val offer: DatasetInfo? = null,
    val offerIsUpdate: Boolean = false,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val error: DatasetError? = null,
    /** The user chose "Not now": no card, only the "Offline map" row. */
    val declined: Boolean = false,
    val checking: Boolean = false,
) {
    val progress: Float? get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    val showCard: Boolean get() = offer != null
}

data class FountainsCamera(val target: GeoPos, val zoom: Double?, val id: Long)

data class FountainsUiState(
    val startCenter: GeoPos,
    val startZoom: Double,
    val status: AreaStatus = AreaStatus.WAITING,
    /** Drinking-water points of the visible cells and one ring around them (unfiltered). */
    val fountains: List<Fountain> = emptyList(),
    val filters: FountainFilters = FountainFilters(),
    /** Filtered points, nearest to [origin] first. */
    val nearest: List<NearbyFountain> = emptyList(),
    /** The user's position when known, otherwise the map centre. */
    val origin: GeoPos? = null,
    val originIsUser: Boolean = false,
    val user: GeoPos? = null,
    val locating: Boolean = false,
    val locationPermission: Boolean = false,
    val selectedKey: String? = null,
    /** Oldest download time among the shown cells. */
    val fetchedAtMs: Long? = null,
    /** Some shown cells are older saved copies (network failed). */
    val stale: Boolean = false,
    val camera: FountainsCamera? = null,
    val message: FountainsMessage? = null,
    val source: FountainsSource = FountainsSource.LIVE,
    /** Dataset mode: points inside the visible map (before thinning). */
    val visibleTotal: Int = 0,
    /** Dataset mode: cells updated from Overpass after the dataset was built. */
    val updatedCells: Int = 0,
    /** "Update this area" is running. */
    val areaUpdating: Boolean = false,
    val offline: OfflineDataState = OfflineDataState(),
) {
    val visible: List<Fountain> get() = fountains.filter(filters::matches)
    val selected: NearbyFountain? get() = selectedKey?.let { key -> nearest.firstOrNull { it.fountain.key == key } }
        ?: selectedKey?.let { key ->
            fountains.firstOrNull { it.key == key }?.let { f ->
                origin?.let { FountainGeo.nearest(it, listOf(f)).first() } ?: NearbyFountain(f, Double.NaN, Double.NaN)
            }
        }
}

/**
 * Fountains tool (MAP-001). Settles map movements (short debounce, which only decides *when* to
 * look at the viewport). With the offline dataset installed (ADR-056) and the map over its
 * country, points come from the in-memory index at once and Overpass is used only by "Update
 * this area"; otherwise the viewport goes to [FountainsLoader], which owns the single in-flight
 * Overpass request (a movement never cancels a download).
 */
internal class FountainsViewModel(
    private val appContext: Context,
    private val repository: CellStore,
    private val locator: FountainsLocator,
    private val dataset: DatasetSource,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(initialState())
    val uiState: StateFlow<FountainsUiState> = _state.asStateFlow()

    private val loader = FountainsLoader(viewModelScope, repository)
    private var viewport: BoundingBox? = null
    private var debounceJob: Job? = null
    private var locateJob: Job? = null
    private var cameraId = 0L
    private var autoLocated = false

    private var index: DatasetIndex? = null
    /** Overpass cells (cache or "update this area") that may be newer than the dataset. */
    private val overrides = HashMap<Cell, CellData>()
    private val checkedCells = HashSet<Cell>()
    private var selectedFountain: Fountain? = null
    private var datasetJob: Job? = null
    private var areaJob: Job? = null
    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            val loaded = dataset.loadIndex()
            val installed = loaded?.info
            _state.update { it.copy(offline = it.offline.copy(installed = installed, declined = dataset.declined)) }
            if (loaded != null) activate(loaded)
            checkManifest(force = false)
        }
        viewModelScope.launch {
            loader.state.collect { snap ->
                if (usesDataset()) return@collect
                _state.update { s ->
                    s.copy(
                        status = snap.status,
                        fountains = snap.fountains,
                        fetchedAtMs = snap.oldestFetchMs,
                        stale = snap.stale,
                        selectedKey = s.selectedKey?.takeIf { key -> snap.fountains.any { it.key == key } },
                    )
                }
                recomputeNearest()
            }
        }
    }

    private fun initialState(): FountainsUiState {
        val lat = prefs.getFloat(KEY_LAT, Float.NaN)
        val lon = prefs.getFloat(KEY_LON, Float.NaN)
        val zoom = prefs.getFloat(KEY_ZOOM, Float.NaN)
        val saved = if (!lat.isNaN() && !lon.isNaN()) GeoPos(lat.toDouble(), lon.toDouble()) else null
        return FountainsUiState(
            startCenter = saved ?: ROME,
            startZoom = if (saved != null && !zoom.isNaN()) zoom.toDouble() else START_ZOOM,
            locationPermission = hasPermission(),
        )
    }

    /** Called on resume: refresh the permission and, the first time it is granted, centre on the user. */
    fun refreshPermission() {
        val granted = hasPermission()
        _state.update { it.copy(locationPermission = granted) }
        if (granted && !autoLocated) {
            autoLocated = true
            locate(showErrors = false)
        }
    }

    fun onPermissionResult(granted: Boolean) {
        _state.update { it.copy(locationPermission = granted) }
        if (granted) {
            autoLocated = true
            locate(showErrors = true)
        } else {
            _state.update { it.copy(message = FountainsMessage.PERMISSION_DENIED) }
        }
    }

    fun locateMe() = locate(showErrors = true)

    /** Last known fix first (instant camera move), then a fresh fix; no address lookup. */
    private fun locate(showErrors: Boolean) {
        if (!hasPermission()) {
            if (showErrors) _state.update { it.copy(message = FountainsMessage.PERMISSION_DENIED) }
            return
        }
        val enabled = appContext.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: false
        if (!enabled) {
            if (showErrors) _state.update { it.copy(message = FountainsMessage.LOCATION_OFF) }
            return
        }
        _state.value.user?.let { requestCamera(it, START_ZOOM) }
        if (locateJob?.isActive == true) return
        locateJob = viewModelScope.launch {
            _state.update { it.copy(locating = true) }
            var centredOn: GeoPos? = _state.value.user
            if (centredOn == null) {
                locator.lastKnown()?.let { last ->
                    setUser(last)
                    requestCamera(last, START_ZOOM)
                    centredOn = last
                }
            }
            val fresh = withTimeoutOrNull(LOCATE_TIMEOUT_MS) { locator.current() }
            _state.update { it.copy(locating = false) }
            if (fresh != null) {
                setUser(fresh)
                val previous = centredOn
                if (previous == null || FountainGeo.distanceMeters(previous, fresh) > RECENTRE_DISTANCE_M) {
                    requestCamera(fresh, START_ZOOM)
                }
            } else if (centredOn == null && showErrors) {
                _state.update { it.copy(message = FountainsMessage.LOCATION_FAILED) }
            }
        }
    }

    private fun setUser(user: GeoPos) {
        _state.update { it.copy(user = user) }
        recomputeNearest()
    }

    /** Map moved or zoomed (every frame of a gesture). Only the settled viewport reaches the loader. */
    fun onViewport(box: BoundingBox, zoom: Double) {
        viewport = box
        debounceJob?.cancel()
        debounceJob = viewModelScope.launch {
            delay(if (usesDataset()) DATASET_DEBOUNCE_MS else DEBOUNCE_MS)
            prefs.edit()
                .putFloat(KEY_LAT, box.center.latitude.toFloat())
                .putFloat(KEY_LON, box.center.longitude.toFloat())
                .putFloat(KEY_ZOOM, zoom.toFloat())
                .apply()
            if (usesDataset()) {
                showDataset()
            } else {
                showLive()
                loader.setViewport(box)
                recomputeNearest()
            }
        }
    }

    /** Toolbar/Retry: with the dataset, "Update this area" from Overpass; otherwise reload the area. */
    fun refresh() {
        if (usesDataset()) {
            updateArea()
            return
        }
        viewport?.let(loader::setViewport)
        loader.refresh()
    }

    // region Offline dataset (ADR-056)

    /**
     * Dataset installed and the map over its country: the centre has dataset points nearby, or the
     * view is too large for Overpass anyway and overlaps the dataset (a whole-country view).
     */
    private fun usesDataset(): Boolean {
        val idx = index ?: return false
        val box = viewport ?: return true
        if (idx.covers(box.center)) return true
        val b = idx.bounds ?: return false
        val overlaps = box.south <= b.north && box.north >= b.south && box.west <= b.east && box.east >= b.west
        return overlaps && FountainCells.isTooLarge(box)
    }

    private fun activate(loaded: DatasetIndex) {
        index = loaded
        checkedCells.clear()
        if (usesDataset()) showDataset()
    }

    private fun showLive() {
        if (_state.value.source == FountainsSource.LIVE) return
        val snap = loader.state.value
        _state.update {
            it.copy(
                source = FountainsSource.LIVE,
                status = snap.status,
                fountains = snap.fountains,
                fetchedAtMs = snap.oldestFetchMs,
                stale = snap.stale,
                updatedCells = 0,
            )
        }
        viewport?.let(loader::setViewport)
        recomputeNearest()
    }

    /** Recomposes the dataset slice for the current viewport (off the main thread). */
    private fun showDataset() {
        val idx = index ?: return
        val box = viewport ?: return
        datasetJob?.cancel()
        datasetJob = viewModelScope.launch {
            // Saved Overpass cells newer than the dataset (looked up once per cell, small areas only).
            if (!FountainCells.isTooLarge(box)) {
                val unchecked = FountainCells.cellsIn(box).filter { it !in checkedCells }
                if (unchecked.isNotEmpty()) {
                    overrides.putAll(repository.cached(unchecked, FountainsRepository.STALE_TTL_MS))
                    checkedCells.addAll(unchecked)
                }
            }
            val s = _state.value
            val user = s.user
            val snapshot = HashMap(overrides)
            val pinned = selectedFountain
            val (slice, nearest) = withContext(Dispatchers.Default) {
                val time = idx.info?.dataTimeMs
                val shown = DatasetView.compose(idx, box.grow(VIEW_MARGIN), snapshot, time, s.filters, pinned, visible = box)
                val origin = user ?: box.center
                var candidates = DatasetView.compose(idx, DatasetView.nearbyBox(origin), snapshot, time, s.filters, maxPoints = Int.MAX_VALUE)
                if (candidates.fountains.isEmpty()) {
                    candidates = DatasetView.compose(idx, DatasetView.nearbyBox(origin, 1.0), snapshot, time, s.filters, maxPoints = Int.MAX_VALUE)
                }
                shown to FountainGeo.nearest(origin, candidates.fountains, NEAREST_LIMIT)
            }
            _state.update { st ->
                st.copy(
                    source = FountainsSource.DATASET,
                    status = AreaStatus.LOADED,
                    fountains = slice.fountains,
                    visibleTotal = slice.visibleTotal,
                    updatedCells = slice.updatedCells,
                    fetchedAtMs = idx.info?.dataTimeMs,
                    stale = false,
                    origin = user ?: box.center,
                    originIsUser = user != null,
                    nearest = nearest,
                    selectedKey = st.selectedKey?.takeIf { key -> slice.fountains.any { it.key == key } },
                )
            }
        }
    }

    /** "Update this area": the visible cells from Overpass, laid over the dataset. */
    private fun updateArea() {
        val box = viewport ?: return
        if (FountainCells.isTooLarge(box)) {
            _state.update { it.copy(message = FountainsMessage.ZOOM_TO_UPDATE) }
            return
        }
        if (areaJob?.isActive == true) return
        areaJob = viewModelScope.launch {
            _state.update { it.copy(areaUpdating = true) }
            var missing = FountainCells.cellsIn(box)
            var failure: FountainsResult? = null
            var first = true
            while (missing.isNotEmpty()) {
                if (!first) delay(FountainsLoader.MIN_REQUEST_INTERVAL_MS)
                first = false
                val rect = FountainCells.nextBatch(missing, box.center) ?: break
                when (val result = repository.fetch(rect)) {
                    is FountainsResult.Success -> {
                        val at = clock()
                        rect.cells.forEach { cell -> overrides[cell] = result.cells[cell] ?: CellData(emptyList(), at) }
                        checkedCells.addAll(rect.cells)
                        missing = missing - rect.cells.toSet()
                        if (usesDataset()) showDataset()
                    }
                    else -> {
                        failure = result
                        break
                    }
                }
            }
            val message = when (failure) {
                null -> FountainsMessage.AREA_UPDATED
                FountainsResult.Offline -> FountainsMessage.AREA_OFFLINE
                FountainsResult.Busy -> FountainsMessage.AREA_BUSY
                else -> FountainsMessage.AREA_FAILED
            }
            _state.update { it.copy(areaUpdating = false, message = message) }
        }
    }

    /**
     * Reads the manifest: always while a first download can be offered, at most weekly once a
     * dataset is installed, never after "Not now" unless the user asks ([force]).
     */
    private fun checkManifest(force: Boolean) {
        val installed = dataset.installedInfo()
        val declined = dataset.declined
        if (!force) {
            if (installed == null && declined) return
            if (installed != null && !DatasetUpdatePolicy.shouldCheck(dataset.lastCheckMs, clock())) return
        }
        viewModelScope.launch {
            _state.update { it.copy(offline = it.offline.copy(checking = true)) }
            val result = dataset.fetchManifest()
            _state.update { it.copy(offline = it.offline.copy(checking = false)) }
            when (result) {
                is ManifestResult.Ok -> {
                    if (installed != null) dataset.lastCheckMs = clock()
                    val remote = result.dataset
                    val action = DatasetUpdatePolicy.decide(installed, remote, declined && !force, dataset.isUnmetered())
                    when (action) {
                        DatasetAction.OFFER, DatasetAction.ASK_UPDATE -> _state.update {
                            it.copy(offline = it.offline.copy(offer = remote, offerIsUpdate = action == DatasetAction.ASK_UPDATE, error = null))
                        }
                        DatasetAction.AUTO_DOWNLOAD -> if (remote != null) download(remote, auto = true)
                        DatasetAction.NONE -> if (force && installed == null) {
                            _state.update { it.copy(message = FountainsMessage.DATASET_UNAVAILABLE) }
                        }
                    }
                }
                ManifestResult.Offline, ManifestResult.Failed -> if (force) {
                    _state.update { it.copy(message = FountainsMessage.DATASET_CHECK_FAILED) }
                }
            }
        }
    }

    /** Card "Download". */
    fun downloadDataset() {
        val info = _state.value.offline.offer ?: return
        download(info, auto = false)
    }

    private fun download(info: DatasetInfo, auto: Boolean) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            _state.update {
                it.copy(offline = it.offline.copy(downloading = !auto, downloadedBytes = 0, totalBytes = info.size, error = null))
            }
            var lastShown = -1
            val result = dataset.download(info) { done, total ->
                val percent = if (total > 0) (done * 100 / total).toInt() else 0
                if (!auto && percent != lastShown) {
                    lastShown = percent
                    _state.update { it.copy(offline = it.offline.copy(downloadedBytes = done, totalBytes = total)) }
                }
            }
            when (result) {
                is DownloadResult.Ok -> {
                    dataset.lastCheckMs = clock()
                    _state.update {
                        it.copy(
                            offline = it.offline.copy(installed = info, offer = null, downloading = false, declined = false, error = null),
                            message = if (auto) it.message else FountainsMessage.DATASET_READY,
                        )
                    }
                    activate(result.index)
                    if (!usesDataset()) showLive()
                }
                is DownloadResult.Error -> _state.update {
                    // A background update that fails is tried again at the next weekly check.
                    if (auto) it else it.copy(offline = it.offline.copy(downloading = false, error = result.error))
                }
            }
        }
    }

    /** Card "Not now": a first offer is not shown again (the "Offline map" row stays); an update waits a week. */
    fun dismissOffer() {
        val offline = _state.value.offline
        if (offline.downloading) return
        if (!offline.offerIsUpdate) dataset.declined = true
        if (offline.offerIsUpdate) dataset.lastCheckMs = clock()
        _state.update {
            it.copy(offline = it.offline.copy(offer = null, error = null, declined = it.offline.declined || !offline.offerIsUpdate))
        }
    }

    /** "Offline map" row after "Not now": read the manifest again and show the card. */
    fun offerDataset() = checkManifest(force = true)

    /** Removes the offline dataset; the map goes back to Overpass. */
    fun removeDataset() {
        if (downloadJob?.isActive == true) return
        viewModelScope.launch {
            dataset.delete()
            dataset.declined = true
            index = null
            overrides.clear()
            checkedCells.clear()
            _state.update {
                it.copy(
                    offline = it.offline.copy(installed = null, declined = true, offer = null),
                    message = FountainsMessage.DATASET_REMOVED,
                    visibleTotal = 0,
                    updatedCells = 0,
                )
            }
            showLive()
        }
    }

    // endregion

    fun setBottleOnly(on: Boolean) {
        _state.update { it.copy(filters = it.filters.copy(bottleOnly = on)) }
        recomputeNearest()
    }

    fun setWheelchairOnly(on: Boolean) {
        _state.update { it.copy(filters = it.filters.copy(wheelchairOnly = on)) }
        recomputeNearest()
    }

    fun select(fountain: Fountain) {
        selectedFountain = fountain
        _state.update { it.copy(selectedKey = fountain.key) }
        requestCamera(fountain.position, zoom = null)
    }

    fun clearSelection() {
        selectedFountain = null
        _state.update { it.copy(selectedKey = null) }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun recomputeNearest() {
        if (usesDataset()) {
            showDataset()
            return
        }
        _state.update { s ->
            val origin = s.user ?: viewport?.center
            val filtered = s.fountains.filter(s.filters::matches)
            s.copy(
                origin = origin,
                originIsUser = s.user != null,
                nearest = origin?.let { FountainGeo.nearest(it, filtered, NEAREST_LIMIT) } ?: emptyList(),
            )
        }
    }

    private fun requestCamera(target: GeoPos, zoom: Double?) {
        cameraId++
        _state.update { it.copy(camera = FountainsCamera(target, zoom, cameraId)) }
    }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        /** Without any saved or current position the map opens on Rome, as Fontanelle.org does. */
        val ROME = GeoPos(41.9028, 12.4964)

        /** Street level: a few hundred metres around the user, like Fontanelle.org. */
        const val START_ZOOM = 15.5
        const val DEBOUNCE_MS = 400L

        /** The dataset answers locally: a shorter settle time keeps the map feeling instant. */
        const val DATASET_DEBOUNCE_MS = 120L

        /** Dataset points are composed for the visible box grown by this fraction on each side. */
        private const val VIEW_MARGIN = 0.5
        private const val LOCATE_TIMEOUT_MS = 20_000L

        /** Move the camera again for a fresh fix only when it is this far from the first guess. */
        private const val RECENTRE_DISTANCE_M = 300.0
        private const val NEAREST_LIMIT = 50
        private const val PREFS = "able_fountains"
        private const val KEY_LAT = "last_lat"
        private const val KEY_LON = "last_lon"
        private const val KEY_ZOOM = "last_zoom"
    }
}

/** The box grown by [fraction] of its size on each side. */
internal fun BoundingBox.grow(fraction: Double): BoundingBox {
    val dLat = latSpan * fraction
    val dLon = lonSpan * fraction
    return BoundingBox(
        (south - dLat).coerceAtLeast(-90.0),
        (west - dLon).coerceAtLeast(-180.0),
        (north + dLat).coerceAtMost(90.0),
        (east + dLon).coerceAtMost(180.0),
    )
}
