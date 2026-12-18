package com.dragolabs.able.feature.tools.fountains

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

private fun gzip(text: String): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
    return out.toByteArray()
}

private fun point(id: Long, lat: Double, lon: Double, bottle: TriState = TriState.UNKNOWN, type: OsmType = OsmType.NODE) = Fountain(
    osmType = type, osmId = id, position = GeoPos(lat, lon), kind = FountainKind.DRINKING_WATER, name = null,
    bottle = bottle, wheelchair = TriState.UNKNOWN, fee = TriState.UNKNOWN, seasonal = null, openingHours = null,
    lastChecked = null, operator = null, description = null,
)

private fun info(sha: String = "a".repeat(64), time: String? = "2026-12-16T21:21:18Z") = DatasetInfo(
    country = "IT", name = "Italia", format = 1, generatedAt = "2026-12-17T04:30:00Z", osmTimestamp = time,
    count = 3, size = 1234, sha256 = sha, url = DatasetManifest.TRUSTED_PREFIX + "fountains-IT.tsv.gz",
    license = "ODbL 1.0, © OpenStreetMap contributors",
)

class DatasetParserTest {

    private val tsv = listOf(
        "#able-fountains\t1\tIT\t2026-12-16T21:21:18Z",
        "id\tlat_e6\tlon_e6\tkind\tbottle\twheelchair\tfee\tseasonal\tcheck_date\tname\topening_hours\toperator",
        "n1\t41902800\t12496400\td\ty\tl\tn\tsummer\t2024-05-01\tNasone\tMo-Su 08:00-20:00\tAcea",
        "w2\t41910000\t12510000\tt\t\t\t\t\t\t\t\t",
        "r3\t41920000\t12520000\ts",
        "n4\t41930000\t12530000\tf\tn\ty\ty\tno\t\tFontana\t\t",
        "x5\t41940000\t12540000\td",
        "n6\tabc\t12540000\td",
        "n7\t95000000\t12540000\td",
        "n8\t41950000\t12550000\tz",
        "",
    ).joinToString("\n")

    @Test
    fun parsesHeaderRowsAndFlagsAndSkipsBadLines() {
        val parsed = DatasetParser.parseGzip(ByteArrayInputStream(gzip(tsv)))
        assertEquals(DatasetParser.Header(1, "IT", "2026-12-16T21:21:18Z"), parsed.header)
        assertEquals(listOf("node/1", "way/2", "relation/3", "node/4"), parsed.fountains.map { it.key })

        val nasone = parsed.fountains[0]
        assertEquals(GeoPos(41.9028, 12.4964), nasone.position)
        assertEquals(FountainKind.DRINKING_WATER, nasone.kind)
        assertEquals("Nasone", nasone.name)
        assertEquals(TriState.YES, nasone.bottle)
        assertEquals(TriState.LIMITED, nasone.wheelchair)
        assertEquals(TriState.NO, nasone.fee)
        assertEquals("summer", nasone.seasonal)
        assertEquals("2024-05-01", nasone.lastChecked)
        assertEquals("Mo-Su 08:00-20:00", nasone.openingHours)
        assertEquals("Acea", nasone.operator)

        val tap = parsed.fountains[1]
        assertEquals(FountainKind.WATER_TAP, tap.kind)
        assertNull(tap.name)
        assertEquals(TriState.UNKNOWN, tap.bottle)
        assertNull(tap.seasonal)
        assertEquals(FountainKind.SPRING, parsed.fountains[2].kind)
        assertEquals(FountainKind.FOUNTAIN, parsed.fountains[3].kind)
        assertEquals("no", parsed.fountains[3].seasonal)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtherFiles() {
        DatasetParser.parse(ByteArrayInputStream("{\"elements\":[]}".toByteArray()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNewerFormat() {
        DatasetParser.parse(ByteArrayInputStream("#able-fountains\t99\tIT\t\n".toByteArray()))
    }

    @Test
    fun missingTimestampIsNull() {
        val parsed = DatasetParser.parse(ByteArrayInputStream("#able-fountains\t1\tIT\t\nn1\t1000000\t2000000\td\n".toByteArray()))
        assertNull(parsed.header.osmTimestamp)
        assertEquals(1, parsed.fountains.size)
    }
}

class DatasetManifestTest {

    private val sha = "b4d0e6f5683fcc8dba14e92ffc54b5e293579d94dddf135feffa327e71bf1d35"

    private fun manifest(url: String = DatasetManifest.TRUSTED_PREFIX + "fountains-IT.tsv.gz", hash: String = sha, size: Long = 3_100_000) = """
        {"format": 1, "license": "ODbL 1.0, © OpenStreetMap contributors", "generated_at": "2026-12-17T04:30:00Z",
         "datasets": [
           {"country": "IT", "name": "Italia", "format": 1, "generated_at": "2026-12-17T04:30:00Z",
            "osm_timestamp": "2026-12-16T21:21:18Z", "count": 41234, "size": $size, "sha256": "$hash",
            "url": "$url", "license": "ODbL 1.0, © OpenStreetMap contributors", "source": "x", "future": [1, 2]}
         ]}
    """.trimIndent()

    @Test
    fun readsCountryEntry() {
        val info = DatasetManifest.forCountry(manifest(), "it")
        assertNotNull(info)
        info!!
        assertEquals("IT", info.country)
        assertEquals(41234, info.count)
        assertEquals(3_100_000L, info.size)
        assertEquals(sha, info.sha256)
        assertEquals(java.time.Instant.parse("2026-12-16T21:21:18Z").toEpochMilli(), info.dataTimeMs)
        assertNull(DatasetManifest.forCountry(manifest(), "FR"))
    }

    @Test
    fun dropsUntrustedOrInvalidEntries() {
        assertNull(DatasetManifest.forCountry(manifest(url = "https://example.com/fountains-IT.tsv.gz"), "IT"))
        assertNull(DatasetManifest.forCountry(manifest(url = "http://github.com/dragolab/able/releases/download/fountains-data/x"), "IT"))
        assertNull(DatasetManifest.forCountry(manifest(url = DatasetManifest.TRUSTED_PREFIX + "../able-1.0/app.apk"), "IT"))
        assertNull(DatasetManifest.forCountry(manifest(hash = "not-a-hash"), "IT"))
        assertNull(DatasetManifest.forCountry(manifest(size = 0), "IT"))
        assertNull(DatasetManifest.forCountry(manifest(size = DatasetManifest.MAX_SIZE_BYTES + 1), "IT"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonManifest() {
        DatasetManifest.parse("<html>rate limited</html>")
    }

    @Test
    fun writeRoundTrips() {
        val original = info(sha = sha)
        assertEquals(original, DatasetManifest.forCountry(DatasetManifest.write(original), "IT"))
        val noTime = info(sha = sha, time = null)
        val back = DatasetManifest.forCountry(DatasetManifest.write(noTime), "IT")!!
        assertNull(back.osmTimestamp)
        // Falls back to the build time.
        assertEquals(java.time.Instant.parse("2026-12-17T04:30:00Z").toEpochMilli(), back.dataTimeMs)
    }
}

class DatasetIntegrityTest {

    @Test
    fun sha256OfKnownInput() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DatasetIntegrity.sha256Hex(ByteArrayInputStream("abc".toByteArray())),
        )
    }

    @Test
    fun fileMatchesOnlyItsOwnHash() {
        val file = Files.createTempFile("fountains", ".gz").toFile()
        try {
            file.writeBytes(gzip("#able-fountains\t1\tIT\t\n"))
            val hash = DatasetIntegrity.sha256Hex(file)
            assertTrue(DatasetIntegrity.matches(file, hash))
            assertTrue(DatasetIntegrity.matches(file, hash.uppercase()))
            assertFalse(DatasetIntegrity.matches(file, "0".repeat(64)))
            file.appendBytes(byteArrayOf(1))
            assertFalse(DatasetIntegrity.matches(file, hash))
        } finally {
            file.delete()
        }
        assertFalse(DatasetIntegrity.matches(file, "0".repeat(64)))
    }
}

class DatasetIndexTest {

    private val points = listOf(
        point(1, 41.905, 12.495), // Rome, cell (419, 124)
        point(2, 41.915, 12.505), // cell (419, 125)
        point(3, 45.465, 9.185), // Milan, cell (454, 91)
        point(4, 37.505, 15.085), // Catania, cell (375, 150)
    )
    private val index = DatasetIndex(info(), points)

    @Test
    fun smallBoxWalksBoxCells() {
        val box = BoundingBox(41.90, 12.49, 41.92, 12.51)
        assertEquals(setOf(Cell(419, 124), Cell(419, 125)), index.cellsIn(box).toSet())
    }

    @Test
    fun largeBoxWalksIndexCells() {
        val italy = BoundingBox(35.0, 6.0, 47.5, 19.0)
        assertEquals(4, index.cellsIn(italy).size)
        val north = BoundingBox(44.0, 6.0, 47.5, 19.0)
        assertEquals(listOf(Cell(454, 91)), index.cellsIn(north))
    }

    @Test
    fun coversItsOwnExtentOnly() {
        assertEquals(BoundingBox(37.505, 9.185, 45.465, 15.085), index.bounds)
        assertTrue(index.covers(GeoPos(41.9, 12.5)))
        assertTrue(index.covers(GeoPos(45.5, 9.2)))
        assertTrue(index.covers(GeoPos(41.75, 12.3))) // two cells from Rome's data
        assertFalse(index.covers(GeoPos(48.85, 2.35))) // Paris: outside the extent
        assertFalse(index.covers(GeoPos(42.15, 9.1))) // Corsica: inside the extent, no data nearby
        assertFalse(DatasetIndex(null, emptyList()).covers(GeoPos(41.9, 12.5)))
    }
}

class DatasetViewTest {

    private val datasetTime = java.time.Instant.parse("2026-12-16T21:21:18Z").toEpochMilli()
    private val rome = listOf(
        point(1, 41.905, 12.495, bottle = TriState.YES),
        point(2, 41.906, 12.496),
        point(3, 41.915, 12.505),
    )
    private val index = DatasetIndex(info(), rome)
    private val box = BoundingBox(41.90, 12.49, 41.92, 12.51)

    @Test
    fun withoutOverridesShowsTheDataset() {
        val slice = DatasetView.compose(index, box, emptyMap(), datasetTime)
        assertEquals(setOf("node/1", "node/2", "node/3"), slice.fountains.map { it.key }.toSet())
        assertEquals(3, slice.total)
        assertEquals(3, slice.visibleTotal)
        assertEquals(0, slice.updatedCells)
        assertNull(slice.oldestUpdateMs)
    }

    @Test
    fun newerOverpassCellReplacesTheDatasetCell() {
        // Cell (419, 124): fountain 2 was removed and 9 added in OSM after the dataset was built.
        val newer = CellData(listOf(point(1, 41.905, 12.495), point(9, 41.907, 12.497)), datasetTime + 1_000)
        val slice = DatasetView.compose(index, box, mapOf(Cell(419, 124) to newer), datasetTime)
        assertEquals(setOf("node/1", "node/9", "node/3"), slice.fountains.map { it.key }.toSet())
        assertEquals(1, slice.updatedCells)
        assertEquals(datasetTime + 1_000, slice.oldestUpdateMs)
        // The Overpass copy wins: node 1 has no bottle tag there.
        assertEquals(TriState.UNKNOWN, slice.fountains.first { it.key == "node/1" }.bottle)
    }

    @Test
    fun emptyNewerCellRemovesItsPoints() {
        val slice = DatasetView.compose(index, box, mapOf(Cell(419, 124) to CellData(emptyList(), datasetTime + 1)), datasetTime)
        assertEquals(listOf("node/3"), slice.fountains.map { it.key })
    }

    @Test
    fun olderOverpassCellIsIgnored() {
        val older = CellData(emptyList(), datasetTime - 1)
        val slice = DatasetView.compose(index, box, mapOf(Cell(419, 124) to older), datasetTime)
        assertEquals(3, slice.fountains.size)
        assertEquals(0, slice.updatedCells)
    }

    @Test
    fun overrideOutsideTheBoxIsNotCounted() {
        val far = CellData(listOf(point(50, 45.465, 9.185)), datasetTime + 1)
        val slice = DatasetView.compose(index, box, mapOf(Cell(454, 91) to far), datasetTime)
        assertEquals(0, slice.updatedCells)
        assertTrue(slice.fountains.none { it.key == "node/50" })
    }

    @Test
    fun overrideAddsPointsInCellsMissingFromTheDataset() {
        // Cell (418, 124) has no dataset points; an Overpass download found one there.
        val newCell = CellData(listOf(point(60, 41.895, 12.495)), datasetTime + 1)
        val wider = BoundingBox(41.89, 12.49, 41.92, 12.51)
        val slice = DatasetView.compose(index, wider, mapOf(Cell(418, 124) to newCell), datasetTime)
        assertEquals(setOf("node/1", "node/2", "node/3", "node/60"), slice.fountains.map { it.key }.toSet())
        assertEquals(1, slice.updatedCells)
    }

    @Test
    fun filtersApplyBeforeCounting() {
        val slice = DatasetView.compose(index, box, emptyMap(), datasetTime, FountainFilters(bottleOnly = true))
        assertEquals(listOf("node/1"), slice.fountains.map { it.key })
        assertEquals(1, slice.total)
    }

    @Test
    fun visibleTotalCountsOnlyTheVisibleBox() {
        val visible = BoundingBox(41.90, 12.49, 41.91, 12.50)
        val slice = DatasetView.compose(index, box.grow(0.5), emptyMap(), datasetTime, visible = visible)
        assertEquals(3, slice.total)
        assertEquals(2, slice.visibleTotal)
    }

    @Test
    fun pinnedSelectionStaysWhenThinned() {
        val many = (0 until 2_000).map { i -> point(1_000L + i, 41.0 + (i % 50) * 0.01, 12.0 + (i / 50) * 0.01) }
        val big = DatasetIndex(info(), many)
        val area = BoundingBox(41.0, 12.0, 41.5, 12.4)
        val pinned = many.last()
        val slice = DatasetView.compose(big, area, emptyMap(), datasetTime, pinned = pinned, maxPoints = 100)
        assertTrue(slice.fountains.size <= 101)
        assertTrue(slice.fountains.any { it.key == pinned.key })
        assertEquals(2_000, slice.total)
    }

    @Test
    fun thinningCapsAndKeepsSmallSetsUntouched() {
        val many = (0 until 10_000).map { i -> point(i.toLong(), 36.0 + (i % 100) * 0.1, 7.0 + (i / 100) * 0.1) }
        val italy = BoundingBox(36.0, 7.0, 46.0, 17.0)
        val thinned = DatasetView.thin(many, italy, 1_000)
        assertTrue(thinned.size in 1..1_000)
        assertEquals(thinned.size, thinned.distinctBy { it.key }.size)
        val few = many.take(10)
        assertTrue(DatasetView.thin(few, italy, 1_000) === few)
    }

    @Test
    fun nearbyBoxIsCentredOnOrigin() {
        val b = DatasetView.nearbyBox(GeoPos(41.9, 12.5))
        assertEquals(GeoPos(41.9, 12.5).latitude, b.center.latitude, 1e-9)
        assertEquals(0.3, b.latSpan, 1e-9)
    }
}

class DatasetUpdatePolicyTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 1_800_000_000_000L

    @Test
    fun checksAtMostWeekly() {
        assertTrue(DatasetUpdatePolicy.shouldCheck(null, now))
        assertFalse(DatasetUpdatePolicy.shouldCheck(now - day, now))
        assertFalse(DatasetUpdatePolicy.shouldCheck(now - 6 * day, now))
        assertTrue(DatasetUpdatePolicy.shouldCheck(now - 7 * day, now))
        // Clock moved back by more than a day: check again rather than never.
        assertTrue(DatasetUpdatePolicy.shouldCheck(now + 2 * day, now))
        assertFalse(DatasetUpdatePolicy.shouldCheck(now + day / 2, now))
    }

    @Test
    fun firstDownloadAlwaysAsks() {
        val remote = info()
        assertEquals(DatasetAction.OFFER, DatasetUpdatePolicy.decide(null, remote, declined = false, unmetered = true))
        assertEquals(DatasetAction.OFFER, DatasetUpdatePolicy.decide(null, remote, declined = false, unmetered = false))
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(null, remote, declined = true, unmetered = true))
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(null, null, declined = false, unmetered = true))
    }

    @Test
    fun updatesOnlyWhenTheFileChanged() {
        val installed = info(sha = "a".repeat(64))
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(installed, info(sha = "A".repeat(64)), declined = false, unmetered = true))
        val changed = info(sha = "b".repeat(64))
        assertEquals(DatasetAction.AUTO_DOWNLOAD, DatasetUpdatePolicy.decide(installed, changed, declined = false, unmetered = true))
        assertEquals(DatasetAction.ASK_UPDATE, DatasetUpdatePolicy.decide(installed, changed, declined = false, unmetered = false))
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(installed, null, declined = false, unmetered = true))
    }

    @Test
    fun ignoresNewerFormats() {
        val future = info(sha = "b".repeat(64)).copy(format = DatasetManifest.SUPPORTED_FORMAT + 1)
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(info(), future, declined = false, unmetered = true))
        assertEquals(DatasetAction.NONE, DatasetUpdatePolicy.decide(null, future, declined = false, unmetered = true))
    }
}
