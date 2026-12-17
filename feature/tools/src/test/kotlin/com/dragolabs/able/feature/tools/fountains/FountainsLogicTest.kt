package com.dragolabs.able.feature.tools.fountains

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URLDecoder
import java.nio.file.Files

class OverpassQueryTest {

    private val box = BoundingBox(south = 45.46, west = 9.18, north = 45.48, east = 9.20)

    @Test
    fun queryHasHeaderFiltersBoxAndOutput() {
        val q = OverpassQuery.build(box)
        assertTrue(q.startsWith("[out:json][timeout:20][bbox:45.460000,9.180000,45.480000,9.200000];"))
        // Server timeout below the client read timeout, so the server always answers first.
        assertTrue(OverpassQuery.SERVER_TIMEOUT_S * 1000 < OverpassClient.READ_TIMEOUT_MS)
        assertTrue(q.contains("""nwr["amenity"="drinking_water"]["drinking_water"!="no"];"""))
        OverpassQuery.NODE_FILTERS.forEach { filter -> assertTrue("node $filter", q.contains("node$filter;")) }
        assertTrue(q.contains("""node["man_made"="water_tap"]["drinking_water"="yes"]"""))
        assertTrue(q.contains("""node["natural"="spring"]["drinking_water"="yes"]"""))
        assertFalse("taps and springs are nodes only", q.contains("way["))
        assertTrue(q.trimEnd().endsWith("out center tags ${OverpassQuery.MAX_ELEMENTS};"))
    }

    @Test
    fun formBodyIsUrlEncodedDataParameter() {
        val q = OverpassQuery.build(box)
        val body = OverpassQuery.formBody(q)
        assertTrue(body.startsWith("data="))
        assertFalse(body.contains(' '))
        assertEquals(q, URLDecoder.decode(body.removePrefix("data="), "UTF-8"))
    }

    @Test
    fun localeDoesNotChangeDecimalSeparator() {
        val previous = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ITALY)
            assertTrue(OverpassQuery.build(box).contains("45.460000,9.180000"))
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }
}

class OverpassParserTest {

    private val sample = """
        {
          "version": 0.6,
          "generator": "Overpass API",
          "osm3s": {"copyright": "The data included in this document is from www.openstreetmap.org."},
          "elements": [
            {"type": "node", "id": 1, "lat": 41.9, "lon": 12.5,
             "tags": {"amenity": "drinking_water", "name": "Nasone", "bottle": "yes", "wheelchair": "limited",
                      "check_date": "2024-05-01", "seasonal": "no", "operator": "Acea", "fee": "no"}},
            {"type": "node", "id": 2, "lat": 41.91, "lon": 12.51,
             "tags": {"man_made": "water_tap", "drinking_water": "yes", "survey:date": "2023-01-02"}},
            {"type": "node", "id": 3, "lat": 41.92, "lon": 12.52,
             "tags": {"man_made": "water_tap", "drinking_water": "no"}},
            {"type": "way", "id": 4, "center": {"lat": 41.93, "lon": 12.53},
             "tags": {"amenity": "fountain", "drinking_water": "yes", "opening_hours": "Mo-Su 08:00-20:00"}},
            {"type": "node", "id": 5, "lat": 41.94, "lon": 12.54,
             "tags": {"natural": "spring", "drinking_water": "yes", "seasonal": "summer"}},
            {"type": "node", "id": 6, "lat": 41.95, "lon": 12.55, "tags": {"fountain": "drinking"}},
            {"type": "node", "id": 7, "lat": 41.96, "lon": 12.56, "tags": {"amenity": "fountain"}},
            {"type": "node", "id": 8, "lat": 41.97, "lon": 12.57,
             "tags": {"amenity": "drinking_water", "drinking_water": "no"}},
            {"type": "relation", "id": 9, "tags": {"amenity": "drinking_water"}},
            {"type": "node", "id": 1, "lat": 41.9, "lon": 12.5, "tags": {"amenity": "drinking_water"}},
            {"type": "node", "id": 10, "tags": {"amenity": "drinking_water"}}
          ]
        }
    """.trimIndent()

    @Test
    fun parsesKindsAndSkipsNonDrinkable() {
        val list = OverpassParser.parse(sample)
        assertEquals(listOf(1L, 2L, 4L, 5L, 6L), list.map { it.osmId })
        val byId = list.associateBy { it.osmId }
        assertEquals(FountainKind.DRINKING_WATER, byId.getValue(1).kind)
        assertEquals(FountainKind.WATER_TAP, byId.getValue(2).kind)
        assertEquals(FountainKind.FOUNTAIN, byId.getValue(4).kind)
        assertEquals(FountainKind.SPRING, byId.getValue(5).kind)
        assertEquals(FountainKind.DRINKING_WATER, byId.getValue(6).kind)
    }

    @Test
    fun parsesTags() {
        val f = OverpassParser.parse(sample).first { it.osmId == 1L }
        assertEquals("Nasone", f.name)
        assertEquals(TriState.YES, f.bottle)
        assertEquals(TriState.LIMITED, f.wheelchair)
        assertEquals(TriState.NO, f.fee)
        assertEquals("no", f.seasonal)
        assertEquals("2024-05-01", f.lastChecked)
        assertEquals("Acea", f.operator)
        assertEquals(GeoPos(41.9, 12.5), f.position)
        assertEquals("node/1", f.key)

        val tap = OverpassParser.parse(sample).first { it.osmId == 2L }
        assertNull(tap.name)
        assertEquals(TriState.UNKNOWN, tap.bottle)
        assertEquals("2023-01-02", tap.lastChecked)
    }

    @Test
    fun wayUsesCenter() {
        val way = OverpassParser.parse(sample).first { it.osmId == 4L }
        assertEquals(OsmType.WAY, way.osmType)
        assertEquals(GeoPos(41.93, 12.53), way.position)
        assertEquals("Mo-Su 08:00-20:00", way.openingHours)
    }

    @Test
    fun emptyElements() {
        assertTrue(OverpassParser.parse("""{"elements": []}""").isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsHtmlErrorPage() {
        OverpassParser.parse("<html><body>rate_limited</body></html>")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMissingElements() {
        OverpassParser.parse("""{"remark": "runtime error"}""")
    }

    @Test
    fun triState() {
        assertEquals(TriState.YES, OverpassParser.triState("Yes"))
        assertEquals(TriState.LIMITED, OverpassParser.triState("limited"))
        assertEquals(TriState.NO, OverpassParser.triState("no"))
        assertEquals(TriState.UNKNOWN, OverpassParser.triState(null))
        assertEquals(TriState.UNKNOWN, OverpassParser.triState("maybe"))
    }
}

class FountainGeoTest {

    @Test
    fun distanceKnownValues() {
        // Colosseum to St Peter's Square, Rome: ~3.4 km.
        val d = FountainGeo.distanceMeters(GeoPos(41.8902, 12.4922), GeoPos(41.9022, 12.4567))
        assertEquals(3_200.0, d, 150.0)
        // One degree of latitude ~ 111.2 km.
        assertEquals(111_195.0, FountainGeo.distanceMeters(GeoPos(0.0, 0.0), GeoPos(1.0, 0.0)), 50.0)
        assertEquals(0.0, FountainGeo.distanceMeters(GeoPos(45.0, 9.0), GeoPos(45.0, 9.0)), 1e-6)
    }

    @Test
    fun bearingAndCompass() {
        val o = GeoPos(45.0, 9.0)
        assertEquals(0.0, FountainGeo.bearingDegrees(o, GeoPos(45.01, 9.0)), 0.5)
        assertEquals(90.0, FountainGeo.bearingDegrees(o, GeoPos(45.0, 9.01)), 0.5)
        assertEquals(180.0, FountainGeo.bearingDegrees(o, GeoPos(44.99, 9.0)), 0.5)
        assertEquals(270.0, FountainGeo.bearingDegrees(o, GeoPos(45.0, 8.99)), 0.5)
        assertEquals(Compass.N, FountainGeo.compass(0.0))
        assertEquals(Compass.N, FountainGeo.compass(359.0))
        assertEquals(Compass.N, FountainGeo.compass(22.4))
        assertEquals(Compass.NE, FountainGeo.compass(22.6))
        assertEquals(Compass.E, FountainGeo.compass(90.0))
        assertEquals(Compass.SW, FountainGeo.compass(225.0))
        assertEquals(Compass.NW, FountainGeo.compass(-45.0))
    }

    @Test
    fun nearestSortsAndLimits() {
        val o = GeoPos(45.0, 9.0)
        val far = fountain(1, GeoPos(45.02, 9.0))
        val near = fountain(2, GeoPos(45.001, 9.0))
        val mid = fountain(3, GeoPos(45.0, 9.01))
        val result = FountainGeo.nearest(o, listOf(far, near, mid), limit = 2)
        assertEquals(listOf(2L, 3L), result.map { it.fountain.osmId })
        assertEquals(Compass.N, result[0].compass)
        assertEquals(Compass.E, result[1].compass)
    }

    @Test
    fun filters() {
        val bottle = fountain(1, GeoPos(0.0, 0.0), bottle = TriState.YES)
        val wheel = fountain(2, GeoPos(0.0, 0.0), wheelchair = TriState.LIMITED)
        val none = fountain(3, GeoPos(0.0, 0.0))
        val all = listOf(bottle, wheel, none)
        assertEquals(all, all.filter(FountainFilters()::matches))
        assertEquals(listOf(bottle), all.filter(FountainFilters(bottleOnly = true)::matches))
        assertEquals(listOf(wheel), all.filter(FountainFilters(wheelchairOnly = true)::matches))
        assertTrue(all.none(FountainFilters(bottleOnly = true, wheelchairOnly = true)::matches))
    }
}

class FountainCellsTest {

    @Test
    fun cellOfAndBox() {
        assertEquals(Cell(418, 124), FountainCells.cellOf(GeoPos(41.8955, 12.4823)))
        // Grid lines belong to the cell to their north/east, despite floating-point error.
        assertEquals(Cell(419, 124), FountainCells.cellOf(GeoPos(41.9, 12.4823)))
        assertEquals(Cell(-1, -1), FountainCells.cellOf(GeoPos(-0.05, -0.05)))
        val box = Cell(418, 124).box
        assertEquals(41.8, box.south, 1e-9)
        assertEquals(41.9, box.north, 1e-9)
        assertEquals(12.4, box.west, 1e-9)
        assertEquals(12.5, box.east, 1e-9)
        assertEquals("cell_418_124", Cell(418, 124).key)
    }

    @Test
    fun cellsInBox() {
        // A street-level view inside one cell.
        assertEquals(setOf(Cell(418, 124)), FountainCells.cellsIn(BoundingBox(41.89, 12.48, 41.895, 12.49)))
        // Edges exactly on grid lines do not add the neighbouring cells.
        assertEquals(setOf(Cell(418, 124)), FountainCells.cellsIn(BoundingBox(41.8, 12.4, 41.9, 12.5)))
        // Straddling a corner touches four cells.
        assertEquals(4, FountainCells.cellsIn(BoundingBox(41.89, 12.49, 41.91, 12.51)).size)
        // Largest accepted view: at most 7 × 9 cells.
        val big = FountainCells.cellsIn(BoundingBox(41.55, 12.15, 42.15, 12.95))
        assertTrue(big.size <= 7 * 9)
    }

    @Test
    fun tooLarge() {
        assertFalse(FountainCells.isTooLarge(BoundingBox(41.65, 12.25, 42.2, 13.0)))
        assertTrue(FountainCells.isTooLarge(BoundingBox(41.0, 12.0, 41.7, 12.2)))
        assertTrue(FountainCells.isTooLarge(BoundingBox(41.0, 12.0, 41.1, 12.9)))
    }

    @Test
    fun expandAddsRings() {
        assertEquals(9, FountainCells.expand(setOf(Cell(0, 0)), 1).size)
        assertEquals(25, FountainCells.expand(setOf(Cell(0, 0)), 2).size)
        assertEquals(setOf(Cell(0, 0)), FountainCells.expand(setOf(Cell(0, 0)), 0))
    }

    @Test
    fun nextBatchStartsAtCentreAndMergesAdjacentCells() {
        val grid = (0..4).flatMap { r -> (0..4).map { c -> Cell(r, c) } }.toSet()
        val centre = Cell(2, 2).center
        val rect = FountainCells.nextBatch(grid, centre)!!
        assertEquals(CellRect(1, 1, 3, 3), rect)
        assertEquals(9, rect.cells.size)
        assertEquals(0.0, rect.box.south - 0.1, 1e-9)
        assertEquals(0.4, rect.box.north, 1e-9)

        // Only missing cells are merged; the rectangle never covers loaded ones.
        val lShape = setOf(Cell(0, 0), Cell(0, 1), Cell(1, 0))
        val r2 = FountainCells.nextBatch(lShape, Cell(0, 0).center)!!
        assertTrue(r2.cells.all { it in lShape })
        assertTrue(Cell(0, 0) in r2.cells)

        assertNull(FountainCells.nextBatch(emptySet(), centre))
    }
}

class FountainRenderingTest {

    private val view = BoundingBox(41.89, 12.48, 41.90, 12.49)

    private fun grid(n: Int, box: BoundingBox, startId: Long = 0) = (0 until n).map { i ->
        fountain(startId + i, GeoPos(box.south + box.latSpan * ((i % 17) + 0.5) / 17, box.west + box.lonSpan * ((i / 17 % 17) + 0.5) / 17))
    }

    @Test
    fun countsOnlyPointsOnScreen() {
        // 900 loaded points around the view, 250 on screen: drop markers.
        val around = grid(650, BoundingBox(41.95, 12.55, 42.0, 12.6), startId = 10_000)
        val inside = grid(250, view)
        val all = inside + around
        assertEquals(250, FountainRendering.visibleCount(all, view))
        assertFalse(FountainRendering.useDots(all, view))
        // 301 on screen: dots.
        assertTrue(FountainRendering.useDots(grid(301, view) + around, view))
        // Before the first layout the total decides.
        assertTrue(FountainRendering.useDots(all, null))
        assertFalse(FountainRendering.useDots(inside, null))
    }

    @Test
    fun markerSubsetKeepsNearPointsAndSelection() {
        val inside = fountain(1, GeoPos(41.895, 12.485))
        val margin = fountain(2, GeoPos(41.904, 12.485)) // within half a view above
        val far = fountain(3, GeoPos(42.2, 12.9))
        val all = listOf(inside, margin, far)
        assertEquals(listOf(1L, 2L), FountainRendering.markerSubset(all, view, null).map { it.osmId })
        assertEquals(listOf(1L, 2L, 3L), FountainRendering.markerSubset(all, view, "node/3").map { it.osmId })
        assertEquals(all, FountainRendering.markerSubset(all, null, null))
    }
}

class FountainLinksTest {

    @Test
    fun links() {
        val p = GeoPos(41.9, 12.5)
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=41.900000,12.500000&travelmode=walking",
            FountainLinks.walkingDirections(p),
        )
        assertEquals("geo:41.900000,12.500000?q=41.900000,12.500000(Fontanella%20%C3%A8)", FountainLinks.geoUri(p, "Fontanella è"))
        assertEquals("https://www.openstreetmap.org/way/4", FountainLinks.osmElement(fountain(4, p, type = OsmType.WAY)))
        assertEquals("41.900000, 12.500000", FountainLinks.coordinates(p))
    }
}

class OverpassClientTest {

    @Test
    fun recognisesDataAndErrorPages() {
        assertTrue(OverpassClient.looksLikeData("""{"version":0.6,"elements":[]}"""))
        assertFalse(OverpassClient.looksLikeData("<?xml version=\"1.0\"?><html>runtime error</html>"))
        assertFalse(OverpassClient.looksLikeData("# 502 Gateway Timeout\nThis Overpass API server is currently at capacity."))
        assertFalse(OverpassClient.looksLikeData("""{"elements":[],"remark":"runtime error: Query timed out"}"""))
    }
}

class FountainsRepositoryTest {

    private val cell = Cell(454, 91) // Milan
    private val rect = CellRect(454, 91, 454, 91)

    // One point inside the cell, one in the cell to the east (a way crossing the edge): only the first is kept.
    private val body = """{"elements":[
        {"type":"node","id":1,"lat":45.47,"lon":9.19,"tags":{"amenity":"drinking_water"}},
        {"type":"way","id":2,"center":{"lat":45.47,"lon":9.21},"tags":{"amenity":"drinking_water"}}
    ]}"""

    @Test
    fun cachesCellsInMemoryAndOnDisk() = runBlocking {
        var calls = 0
        val dir = Files.createTempDirectory("fountains").toFile()
        try {
            val now = 1_800_000_000_000L
            val repo = FountainsRepository({ calls++; OverpassResponse.Ok(body) }, dir) { now }
            val result = repo.fetch(rect) as FountainsResult.Success
            assertEquals(setOf(cell), result.cells.keys)
            assertEquals(listOf(1L), result.cells.getValue(cell).fountains.map { it.osmId })
            assertEquals(1, calls)
            assertTrue(File(dir, "cell_454_91.json").isFile)

            // A new repository (process restart) reads the disk copy without a request.
            val again = FountainsRepository({ calls++; OverpassResponse.Ok(body) }, dir) { now + 60_000 }
            val cached = again.cached(listOf(cell, Cell(454, 92)), FountainsRepository.FRESH_TTL_MS)
            assertEquals(setOf(cell), cached.keys)
            assertEquals(now, cached.getValue(cell).fetchedAtMs)
            assertEquals(1, cached.getValue(cell).fountains.size)
            assertEquals(1, calls)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun emptyCellsAreCachedToo() = runBlocking {
        val dir = Files.createTempDirectory("fountains").toFile()
        try {
            val repo = FountainsRepository({ OverpassResponse.Ok("""{"elements":[]}""") }, dir) { 1_000_000L }
            val result = repo.fetch(CellRect(0, 0, 0, 1)) as FountainsResult.Success
            assertEquals(setOf(Cell(0, 0), Cell(0, 1)), result.cells.keys)
            val fresh = FountainsRepository({ OverpassResponse.Busy }, dir) { 1_000_000L }
            assertEquals(2, fresh.cached(listOf(Cell(0, 0), Cell(0, 1)), FountainsRepository.FRESH_TTL_MS).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun staleCopiesUpToThirtyDays() = runBlocking {
        val dir = Files.createTempDirectory("fountains").toFile()
        try {
            val t0 = 1_800_000_000_000L
            FountainsRepository({ OverpassResponse.Ok(body) }, dir) { t0 }.fetch(rect)
            val day = 24L * 60 * 60 * 1000

            val twoDays = FountainsRepository({ OverpassResponse.Offline }, dir) { t0 + 2 * day }
            assertTrue(twoDays.cached(listOf(cell), FountainsRepository.FRESH_TTL_MS).isEmpty())
            assertEquals(t0, twoDays.cached(listOf(cell), FountainsRepository.STALE_TTL_MS).getValue(cell).fetchedAtMs)
            assertEquals(FountainsResult.Offline, twoDays.fetch(rect))

            val fortyDays = FountainsRepository({ OverpassResponse.Offline }, dir) { t0 + 40 * day }
            assertTrue(fortyDays.cached(listOf(cell), FountainsRepository.STALE_TTL_MS).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mapsErrors() = runBlocking {
        assertEquals(FountainsResult.Offline, FountainsRepository({ OverpassResponse.Offline }, null).fetch(rect))
        assertEquals(FountainsResult.Busy, FountainsRepository({ OverpassResponse.Busy }, null).fetch(rect))
        assertEquals(FountainsResult.Failed, FountainsRepository({ OverpassResponse.Failed }, null).fetch(rect))
        assertEquals(FountainsResult.Failed, FountainsRepository({ OverpassResponse.Ok("<html/>") }, null).fetch(rect))
    }

    @Test
    fun userAgentIsDescriptive() {
        assertEquals("Able/0.9.3-beta (+https://github.com/dragolab/able)", FountainsRepository.userAgent("0.9.3-beta"))
    }
}

/** Fake cell store: caches what it fetched, counts requests, can hold the first one open until [gate] completes. */
private class FakeStore(
    var now: Long = 1_800_000_000_000L,
    var result: (CellRect) -> FountainsResult = { r -> FountainsResult.Success(r.cells.associateWith { CellData(emptyList(), 0L) }) },
) : CellStore {
    val fetched = mutableListOf<CellRect>()
    var gate: CompletableDeferred<Unit>? = null
    var inFlight = 0
    var maxInFlight = 0
    val stale = HashMap<Cell, CellData>()

    override suspend fun cached(cells: Collection<Cell>, maxAgeMs: Long): Map<Cell, CellData> =
        cells.mapNotNull { c -> stale[c]?.takeIf { now - it.fetchedAtMs <= maxAgeMs }?.let { c to it } }.toMap()

    override suspend fun fetch(rect: CellRect): FountainsResult {
        fetched += rect
        inFlight++
        maxInFlight = maxOf(maxInFlight, inFlight)
        try {
            gate?.let { g -> gate = null; g.await() }
            return when (val r = result(rect)) {
                is FountainsResult.Success -> FountainsResult.Success(r.cells.mapValues { it.value.copy(fetchedAtMs = now) })
                    .also { stale.putAll(it.cells) } // like the repository's cache
                else -> r
            }
        } finally {
            inFlight--
        }
    }
}

class FountainsLoaderTest {

    // Street-level views in three different cells, each more than 2 km apart.
    private val a = BoundingBox(41.891, 12.481, 41.899, 12.489) // cell (418, 124)
    private val b = BoundingBox(42.151, 12.481, 42.159, 12.489) // cell (421, 124)
    private val c = BoundingBox(42.251, 12.481, 42.259, 12.489) // cell (422, 124)

    private suspend fun settle(loader: FountainsLoader) {
        repeat(1000) {
            yield()
            if (!loader.inFlight) return
        }
        error("loader did not settle")
    }

    @Test
    fun mapMovesNeverCancelOrDuplicateTheRequestInFlight() = runBlocking {
        val store = FakeStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val loader = FountainsLoader(this, store, { store.now }, minIntervalMs = 0)

        loader.setViewport(a)
        yield()
        assertEquals(1, store.fetched.size)
        assertEquals(AreaStatus.LOADING, loader.state.value.status)

        // The user keeps panning while the first request is still open.
        loader.setViewport(b)
        loader.setViewport(c)
        yield()
        assertEquals("no parallel request", 1, store.fetched.size)

        gate.complete(Unit)
        settle(loader)
        assertEquals(1, store.maxInFlight)
        // First request completes, then exactly one more for the latest viewport (c), not b.
        assertEquals(2, store.fetched.size)
        assertTrue(Cell(422, 124) in store.fetched.last().cells)
        assertTrue(store.fetched.none { Cell(421, 124) in it.cells })
        assertEquals(AreaStatus.LOADED, loader.state.value.status)
    }

    @Test
    fun smallPansInsideLoadedCellsDoNoWork() = runBlocking {
        val store = FakeStore()
        val loader = FountainsLoader(this, store, { store.now }, minIntervalMs = 0)
        loader.setViewport(a)
        settle(loader)
        assertEquals(1, store.fetched.size)
        loader.setViewport(BoundingBox(41.892, 12.482, 41.898, 12.488))
        settle(loader)
        // Back to a cell already loaded: no request either.
        loader.setViewport(b)
        settle(loader)
        loader.setViewport(a)
        settle(loader)
        assertEquals(2, store.fetched.size)
    }

    @Test
    fun failureShowsStaleCellsAndBacksOff() = runBlocking {
        val store = FakeStore(result = { FountainsResult.Offline })
        val day = 24L * 60 * 60 * 1000
        val f = Fountain(OsmType.NODE, 7, GeoPos(41.895, 12.485), FountainKind.DRINKING_WATER, null,
            TriState.UNKNOWN, TriState.UNKNOWN, TriState.UNKNOWN, null, null, null, null, null)
        store.stale[Cell(418, 124)] = CellData(listOf(f), store.now - 3 * day)
        val loader = FountainsLoader(this, store, { store.now }, minIntervalMs = 0)

        loader.setViewport(a)
        settle(loader)
        val snap = loader.state.value
        assertEquals(AreaStatus.OFFLINE, snap.status)
        assertEquals(listOf(7L), snap.fountains.map { it.osmId })
        assertTrue(snap.stale)
        assertEquals(store.now - 3 * day, snap.oldestFetchMs)
        assertEquals(1, store.fetched.size)

        // During the back-off, moving to new cells does not hammer the server...
        loader.setViewport(b)
        settle(loader)
        assertEquals(1, store.fetched.size)
        assertEquals(AreaStatus.OFFLINE, loader.state.value.status)

        // ...but the user can retry at once.
        store.result = { r -> FountainsResult.Success(r.cells.associateWith { CellData(emptyList(), 0L) }) }
        loader.refresh()
        settle(loader)
        assertEquals(2, store.fetched.size)
        assertEquals(AreaStatus.LOADED, loader.state.value.status)
        assertFalse(loader.state.value.stale)
    }

    @Test
    fun refreshReloadsFreshCells() = runBlocking {
        val store = FakeStore()
        val loader = FountainsLoader(this, store, { store.now }, minIntervalMs = 0)
        loader.setViewport(a)
        settle(loader)
        loader.refresh()
        settle(loader)
        assertEquals(2, store.fetched.size)
        assertEquals(store.fetched[0], store.fetched[1])
    }

    @Test
    fun tooLargeViewAsksToZoomInWithoutRequests() = runBlocking {
        val store = FakeStore()
        val loader = FountainsLoader(this, store, { store.now }, minIntervalMs = 0)
        loader.setViewport(BoundingBox(40.0, 10.0, 42.0, 14.0))
        settle(loader)
        assertEquals(AreaStatus.ZOOM_IN, loader.state.value.status)
        assertTrue(store.fetched.isEmpty())
    }
}

private fun fountain(
    id: Long,
    position: GeoPos,
    bottle: TriState = TriState.UNKNOWN,
    wheelchair: TriState = TriState.UNKNOWN,
    type: OsmType = OsmType.NODE,
) = Fountain(
    osmType = type,
    osmId = id,
    position = position,
    kind = FountainKind.DRINKING_WATER,
    name = null,
    bottle = bottle,
    wheelchair = wheelchair,
    fee = TriState.UNKNOWN,
    seasonal = null,
    openingHours = null,
    lastChecked = null,
    operator = null,
    description = null,
)
