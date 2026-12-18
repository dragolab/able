package com.dragolabs.able.feature.tools.fountains

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/** WGS84 coordinate (degrees). */
data class GeoPos(val latitude: Double, val longitude: Double)

/** What kind of OSM feature the drinking-water point is. */
enum class FountainKind { DRINKING_WATER, WATER_TAP, SPRING, FOUNTAIN }

/** Three-state OSM answer (`yes` / `limited` / `no`); [UNKNOWN] when the tag is missing. */
enum class TriState { YES, LIMITED, NO, UNKNOWN }

/** OSM element type, needed for the `openstreetmap.org/<type>/<id>` link. */
enum class OsmType(val path: String) { NODE("node"), WAY("way"), RELATION("relation") }

/**
 * A public drinking-water point from OpenStreetMap (ODbL, © OpenStreetMap contributors).
 * Tags are kept as the raw OSM values where the UI shows them verbatim (opening hours, dates).
 */
data class Fountain(
    val osmType: OsmType,
    val osmId: Long,
    val position: GeoPos,
    val kind: FountainKind,
    val name: String?,
    val bottle: TriState,
    val wheelchair: TriState,
    val fee: TriState,
    /** null when not tagged; "yes"/"no" or a season list such as "summer". */
    val seasonal: String?,
    val openingHours: String?,
    /** `check_date` (or `survey:date`), as tagged (usually YYYY-MM-DD). */
    val lastChecked: String?,
    val operator: String?,
    val description: String?,
) {
    val key: String get() = "${osmType.path}/$osmId"
}

/** Map bounding box in degrees. West may be greater than east only across the antimeridian (not supported: clamped). */
data class BoundingBox(val south: Double, val west: Double, val north: Double, val east: Double) {
    val latSpan: Double get() = north - south
    val lonSpan: Double get() = east - west
    val center: GeoPos get() = GeoPos((south + north) / 2, (west + east) / 2)

    fun contains(point: GeoPos): Boolean =
        point.latitude in south..north && point.longitude in west..east

    fun contains(other: BoundingBox): Boolean =
        other.south >= south && other.north <= north && other.west >= west && other.east <= east
}

/**
 * List/map filters. Since 0.11 the screen offers no filter chips (very few OSM fountains carry
 * `bottle`/`wheelchair` tags, so the filters emptied the map); the model stays for the dataset
 * view and always holds its default (no filter).
 */
data class FountainFilters(val bottleOnly: Boolean = false, val wheelchairOnly: Boolean = false) {
    fun matches(f: Fountain): Boolean =
        (!bottleOnly || f.bottle == TriState.YES) &&
            (!wheelchairOnly || f.wheelchair == TriState.YES || f.wheelchair == TriState.LIMITED)

    val active: Boolean get() = bottleOnly || wheelchairOnly
}

/** Eight-point compass direction for "120 m · NE". */
enum class Compass { N, NE, E, SE, S, SW, W, NW }

/** Pure geodesy helpers (spherical Earth, good to a few metres at walking distances). */
object FountainGeo {
    private const val EARTH_RADIUS_M = 6_371_008.8

    /** Great-circle distance in metres (haversine). */
    fun distanceMeters(a: GeoPos, b: GeoPos): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Initial bearing from [from] to [to], degrees clockwise from north in [0, 360). */
    fun bearingDegrees(from: GeoPos, to: GeoPos): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    fun compass(bearing: Double): Compass {
        val normalized = ((bearing % 360.0) + 360.0) % 360.0
        val index = floor((normalized + 22.5) / 45.0).toInt() % 8
        return Compass.entries[index]
    }

    /** Fountains with their distance from [origin], nearest first (ties broken by id for stable order). */
    fun nearest(origin: GeoPos, fountains: List<Fountain>, limit: Int = Int.MAX_VALUE): List<NearbyFountain> =
        fountains.asSequence()
            .map { f ->
                NearbyFountain(
                    fountain = f,
                    distanceMeters = distanceMeters(origin, f.position),
                    bearingDegrees = bearingDegrees(origin, f.position),
                )
            }
            .sortedWith(compareBy<NearbyFountain> { it.distanceMeters }.thenBy { it.fountain.osmId })
            .take(limit)
            .toList()
}

data class NearbyFountain(val fountain: Fountain, val distanceMeters: Double, val bearingDegrees: Double) {
    val compass: Compass get() = FountainGeo.compass(bearingDegrees)
}

/** One 0.1° × 0.1° grid cell (about 11 km × 8 km in Italy): the unit of loading and caching. */
data class Cell(val row: Int, val col: Int) {
    val box: BoundingBox
        get() = BoundingBox(
            south = row / FountainCells.CELLS_PER_DEG,
            west = col / FountainCells.CELLS_PER_DEG,
            north = (row + 1) / FountainCells.CELLS_PER_DEG,
            east = (col + 1) / FountainCells.CELLS_PER_DEG,
        )
    val center: GeoPos get() = box.center

    /** File name stem of the disk cache entry. */
    val key: String get() = "cell_${row}_$col"
}

/** A rectangle of cells, queried as one bounding box. Bounds are inclusive. */
data class CellRect(val rowMin: Int, val colMin: Int, val rowMax: Int, val colMax: Int) {
    val rows: Int get() = rowMax - rowMin + 1
    val cols: Int get() = colMax - colMin + 1
    val cells: List<Cell> get() = (rowMin..rowMax).flatMap { r -> (colMin..colMax).map { c -> Cell(r, c) } }
    val box: BoundingBox
        get() = BoundingBox(
            south = rowMin / FountainCells.CELLS_PER_DEG,
            west = colMin / FountainCells.CELLS_PER_DEG,
            north = (rowMax + 1) / FountainCells.CELLS_PER_DEG,
            east = (colMax + 1) / FountainCells.CELLS_PER_DEG,
        )
}

/**
 * Cell policy (pure, unit-tested). The visible box is split into fixed 0.1° cells, each cached on
 * its own, so panning reuses everything already loaded and only new cells are requested. Missing
 * cells are fetched centre-first, in rectangles of at most [MAX_BATCH] × [MAX_BATCH] cells.
 */
object FountainCells {
    const val CELLS_PER_DEG = 10.0

    /** Largest visible span accepted before asking the user to zoom in. */
    const val MAX_LAT_SPAN = 0.6
    const val MAX_LON_SPAN = 0.8

    /** Largest rectangle (in cells per side) merged into one Overpass request. */
    const val MAX_BATCH = 3

    /** Map moves shorter than this, inside the same cells, never trigger any work (as Fontanelle.org). */
    const val RELOAD_DISTANCE_M = 2_000.0

    private const val ROW_MIN = -900
    private const val ROW_MAX = 899
    private const val COL_MIN = -1800
    private const val COL_MAX = 1799
    private const val EPS = 1e-7

    fun isTooLarge(box: BoundingBox): Boolean = box.latSpan > MAX_LAT_SPAN || box.lonSpan > MAX_LON_SPAN

    fun cellOf(p: GeoPos): Cell = Cell(row(p.latitude), col(p.longitude))

    /** Every cell the box touches (a box edge lying exactly on a grid line does not add a cell). */
    fun cellsIn(box: BoundingBox): Set<Cell> {
        val r0 = row(box.south)
        val r1 = maxOf(r0, row(box.north - EPS))
        val c0 = col(box.west)
        val c1 = maxOf(c0, col(box.east - EPS))
        return buildSet { for (r in r0..r1) for (c in c0..c1) add(Cell(r, c)) }
    }

    /** [cells] grown by [rings] cells on every side. */
    fun expand(cells: Set<Cell>, rings: Int): Set<Cell> {
        if (cells.isEmpty() || rings <= 0) return cells
        return buildSet {
            cells.forEach { cell ->
                for (dr in -rings..rings) for (dc in -rings..rings) {
                    val r = cell.row + dr
                    val c = cell.col + dc
                    if (r in ROW_MIN..ROW_MAX && c in COL_MIN..COL_MAX) add(Cell(r, c))
                }
            }
        }
    }

    /**
     * Next request: the missing cell nearest to [center], grown into a rectangle of missing cells
     * (at most [MAX_BATCH] per side). Null when nothing is missing.
     */
    fun nextBatch(missing: Set<Cell>, center: GeoPos): CellRect? {
        val seed = missing.minWithOrNull(
            compareBy<Cell> { FountainGeo.distanceMeters(center, it.center) }.thenBy { it.row }.thenBy { it.col },
        ) ?: return null
        var rect = CellRect(seed.row, seed.col, seed.row, seed.col)
        fun allMissing(rows: IntRange, cols: IntRange) = rows.all { r -> cols.all { c -> Cell(r, c) in missing } }
        var grown = true
        while (grown) {
            grown = false
            if (rect.rows < MAX_BATCH && allMissing(rect.rowMax + 1..rect.rowMax + 1, rect.colMin..rect.colMax)) {
                rect = rect.copy(rowMax = rect.rowMax + 1); grown = true
            }
            if (rect.cols < MAX_BATCH && allMissing(rect.rowMin..rect.rowMax, rect.colMax + 1..rect.colMax + 1)) {
                rect = rect.copy(colMax = rect.colMax + 1); grown = true
            }
            if (rect.rows < MAX_BATCH && allMissing(rect.rowMin - 1..rect.rowMin - 1, rect.colMin..rect.colMax)) {
                rect = rect.copy(rowMin = rect.rowMin - 1); grown = true
            }
            if (rect.cols < MAX_BATCH && allMissing(rect.rowMin..rect.rowMax, rect.colMin - 1..rect.colMin - 1)) {
                rect = rect.copy(colMin = rect.colMin - 1); grown = true
            }
        }
        return rect
    }

    private fun row(lat: Double): Int = floor(lat * CELLS_PER_DEG + EPS).toInt().coerceIn(ROW_MIN, ROW_MAX)
    private fun col(lon: Double): Int = floor(lon * CELLS_PER_DEG + EPS).toInt().coerceIn(COL_MIN, COL_MAX)
}

/**
 * Marker policy (pure, unit-tested): drop markers when at most [MARKER_LIMIT] points are inside
 * the visible map bounds, otherwise fast dots. In marker mode only points near the view get a
 * marker (visible box plus [MARGIN] of its size on each side), so a dense ring of loaded cells
 * around the view never turns into thousands of markers.
 */
object FountainRendering {
    const val MARKER_LIMIT = 300
    const val MARGIN = 0.5

    fun visibleCount(points: List<Fountain>, visible: BoundingBox): Int = points.count { visible.contains(it.position) }

    fun useDots(points: List<Fountain>, visible: BoundingBox?): Boolean =
        if (visible == null) points.size > MARKER_LIMIT else visibleCount(points, visible) > MARKER_LIMIT

    /** Points that get a drop marker: those near [visible], plus the selected one wherever it is. */
    fun markerSubset(points: List<Fountain>, visible: BoundingBox?, selectedKey: String?): List<Fountain> {
        if (visible == null) return points
        val dLat = visible.latSpan * MARGIN
        val dLon = visible.lonSpan * MARGIN
        val near = BoundingBox(visible.south - dLat, visible.west - dLon, visible.north + dLat, visible.east + dLon)
        return points.filter { near.contains(it.position) || it.key == selectedKey }
    }
}
