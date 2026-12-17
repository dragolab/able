package com.dragolabs.able.feature.tools.fountains

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One-shot snackbar messages. */
enum class FountainsMessage { PERMISSION_DENIED, LOCATION_OFF, LOCATION_FAILED }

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
 * look at the viewport) and hands them to [FountainsLoader], which owns the single in-flight
 * Overpass request; a movement never cancels a download.
 */
internal class FountainsViewModel(
    private val appContext: Context,
    repository: CellStore,
    private val locator: FountainsLocator,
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

    init {
        viewModelScope.launch {
            loader.state.collect { snap ->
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
            delay(DEBOUNCE_MS)
            prefs.edit()
                .putFloat(KEY_LAT, box.center.latitude.toFloat())
                .putFloat(KEY_LON, box.center.longitude.toFloat())
                .putFloat(KEY_ZOOM, zoom.toFloat())
                .apply()
            loader.setViewport(box)
            recomputeNearest()
        }
    }

    fun refresh() {
        viewport?.let(loader::setViewport)
        loader.refresh()
    }

    fun setBottleOnly(on: Boolean) {
        _state.update { it.copy(filters = it.filters.copy(bottleOnly = on)) }
        recomputeNearest()
    }

    fun setWheelchairOnly(on: Boolean) {
        _state.update { it.copy(filters = it.filters.copy(wheelchairOnly = on)) }
        recomputeNearest()
    }

    fun select(fountain: Fountain) {
        _state.update { it.copy(selectedKey = fountain.key) }
        requestCamera(fountain.position, zoom = null)
    }

    fun clearSelection() = _state.update { it.copy(selectedKey = null) }

    fun consumeMessage() = _state.update { it.copy(message = null) }

    private fun recomputeNearest() {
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
