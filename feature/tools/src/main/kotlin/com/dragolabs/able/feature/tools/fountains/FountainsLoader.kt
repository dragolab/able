package com.dragolabs.able.feature.tools.fountains

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the area lookup stands. */
enum class AreaStatus { WAITING, LOADING, LOADED, ZOOM_IN, OFFLINE, BUSY, FAILED }

/** What the map and the sheet show. */
data class LoaderSnapshot(
    val status: AreaStatus = AreaStatus.WAITING,
    /** Points of the visible cells plus one ring around them (unfiltered, distinct). */
    val fountains: List<Fountain> = emptyList(),
    /** Oldest download time among the shown cells (null when nothing is shown). */
    val oldestFetchMs: Long? = null,
    /** At least one shown cell is older than [FountainsRepository.FRESH_TTL_MS] (offline fallback). */
    val stale: Boolean = false,
    /** Visible cells still without data. */
    val missingCells: Int = 0,
)

/**
 * Loads the cells under the map, one Overpass request at a time.
 *
 * Map movements only update the wanted viewport: they never cancel the request in flight (an
 * HttpURLConnection cannot be interrupted, so cancelling only piled up parallel requests). When
 * a request completes, the loop looks at the latest viewport and asks for the next missing cells,
 * centre first. After a failure it shows cached cells up to 30 days old and waits [busyBackoffMs]
 * / [errorBackoffMs] before trying again on its own; [refresh] retries at once.
 */
internal class FountainsLoader(
    private val scope: CoroutineScope,
    private val store: CellStore,
    private val clock: () -> Long = System::currentTimeMillis,
    private val minIntervalMs: Long = MIN_REQUEST_INTERVAL_MS,
    private val busyBackoffMs: Long = BUSY_BACKOFF_MS,
    private val errorBackoffMs: Long = ERROR_BACKOFF_MS,
) {
    private val _state = MutableStateFlow(LoaderSnapshot())
    val state: StateFlow<LoaderSnapshot> = _state.asStateFlow()

    /** Number of Overpass requests started (for tests and diagnostics). */
    var requests: Int = 0
        private set

    private var viewport: BoundingBox? = null
    private var lastVisible: Set<Cell> = emptySet()
    private var lastCenter: GeoPos? = null
    private var lastTooLarge = false
    private val loaded = HashMap<Cell, CellData>()
    private var forced: Set<Cell> = emptySet()
    private var job: Job? = null
    private var lastRequestAtMs: Long? = null
    private var retryAfterMs = 0L
    private var errorStatus: AreaStatus? = null
    private var shownSignature: List<Pair<Cell, Long>>? = null

    val inFlight: Boolean get() = job?.isActive == true

    /**
     * New settled viewport. Work starts only when new cells became visible, the centre moved more
     * than [FountainCells.RELOAD_DISTANCE_M], or the zoom crossed the "too large" limit.
     */
    fun setViewport(box: BoundingBox) {
        viewport = box
        val tooLarge = FountainCells.isTooLarge(box)
        val visible = if (tooLarge) emptySet() else FountainCells.cellsIn(box)
        val center = box.center
        val moved = lastCenter?.let { FountainGeo.distanceMeters(it, center) > FountainCells.RELOAD_DISTANCE_M } ?: true
        val changed = tooLarge != lastTooLarge || visible != lastVisible || moved
        if (!changed && _state.value.status != AreaStatus.WAITING) return
        lastTooLarge = tooLarge
        lastVisible = visible
        lastCenter = center
        pump()
    }

    /** User asked to reload: visible cells are downloaded again, ignoring caches and back-off. */
    fun refresh() {
        val box = viewport ?: return
        if (FountainCells.isTooLarge(box)) return
        forced = FountainCells.cellsIn(box)
        retryAfterMs = 0L
        pump()
    }

    private fun pump() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    private suspend fun run() {
        while (true) {
            val box = viewport ?: return
            if (FountainCells.isTooLarge(box)) {
                publish(AreaStatus.ZOOM_IN, emptySet())
                return
            }
            val visible = FountainCells.cellsIn(box)
            val now = clock()
            fun needed() = visible.filter { it in forced || loaded[it]?.isFresh(now) != true }.toSet()

            var missing = needed()
            val fromCache = missing - forced
            if (fromCache.isNotEmpty()) {
                loaded.putAll(store.cached(fromCache, FountainsRepository.FRESH_TTL_MS))
                missing = needed()
            }
            if (missing.isEmpty()) {
                errorStatus = null
                publish(AreaStatus.LOADED, visible)
                return
            }
            if (clock() < retryAfterMs) {
                // Recent failure: show what we have (older copies included) and wait for the back-off.
                fillStale(missing)
                publish(errorStatus ?: AreaStatus.BUSY, visible)
                return
            }
            publish(AreaStatus.LOADING, visible)
            lastRequestAtMs?.let { last ->
                val wait = last + minIntervalMs - clock()
                if (wait > 0) delay(wait)
            }
            // The viewport may have moved while waiting: pick the batch from the latest one.
            val latest = viewport ?: return
            if (FountainCells.isTooLarge(latest)) continue
            val latestMissing = FountainCells.cellsIn(latest)
                .filter { it in forced || loaded[it]?.isFresh(clock()) != true }.toSet()
            val rect = FountainCells.nextBatch(latestMissing, latest.center) ?: continue
            lastRequestAtMs = clock()
            requests++
            when (val result = store.fetch(rect)) {
                is FountainsResult.Success -> {
                    loaded.putAll(result.cells)
                    // A store that left out a cell must not make the loop ask for it forever.
                    val at = clock()
                    rect.cells.forEach { if (it !in result.cells) loaded[it] = CellData(emptyList(), at) }
                    forced = forced - rect.cells.toSet()
                    errorStatus = null
                }
                FountainsResult.Busy -> fail(AreaStatus.BUSY, busyBackoffMs)
                FountainsResult.Offline -> fail(AreaStatus.OFFLINE, errorBackoffMs)
                FountainsResult.Failed -> fail(AreaStatus.FAILED, errorBackoffMs)
            }
            if (errorStatus != null) {
                val current = viewport?.takeUnless(FountainCells::isTooLarge)?.let(FountainCells::cellsIn).orEmpty()
                fillStale(current.filter { loaded[it] == null }.toSet())
                publish(errorStatus!!, current)
                return
            }
        }
    }

    private fun fail(status: AreaStatus, backoffMs: Long) {
        errorStatus = status
        retryAfterMs = clock() + backoffMs
        forced = emptySet()
    }

    private suspend fun fillStale(cells: Set<Cell>) {
        val absent = cells.filter { loaded[it] == null }
        if (absent.isNotEmpty()) loaded.putAll(store.cached(absent, FountainsRepository.STALE_TTL_MS))
    }

    private fun CellData.isFresh(now: Long) = now - fetchedAtMs <= FountainsRepository.FRESH_TTL_MS

    private fun publish(status: AreaStatus, visible: Set<Cell>) {
        val shown = FountainCells.expand(visible, 1)
        // Keep the working set small: forget cells far from the view (the repository still caches them).
        val keep = FountainCells.expand(visible, 2)
        loaded.keys.retainAll(keep)
        val cells = shown.mapNotNull { c -> loaded[c]?.let { c to it } }.sortedWith(compareBy({ it.first.row }, { it.first.col }))
        val signature = cells.map { it.first to it.second.fetchedAtMs }
        val previous = _state.value
        // Same cells with the same data: reuse the list instance so the map does not redraw.
        val fountains = if (signature == shownSignature) {
            previous.fountains
        } else {
            cells.flatMap { it.second.fountains }.distinctBy { it.key }
        }
        shownSignature = signature
        val now = clock()
        _state.value = LoaderSnapshot(
            status = status,
            fountains = fountains,
            oldestFetchMs = cells.minOfOrNull { it.second.fetchedAtMs },
            stale = cells.any { !it.second.isFresh(now) },
            missingCells = visible.count { loaded[it] == null },
        )
    }

    companion object {
        /** Pause between two consecutive requests of the same loading run (Overpass etiquette). */
        const val MIN_REQUEST_INTERVAL_MS = 1_500L
        const val BUSY_BACKOFF_MS = 60_000L
        const val ERROR_BACKOFF_MS = 15_000L
    }
}
