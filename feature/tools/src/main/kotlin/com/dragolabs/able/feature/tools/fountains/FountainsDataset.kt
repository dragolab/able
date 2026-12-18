package com.dragolabs.able.feature.tools.fountains

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.GZIPInputStream
import kotlin.math.floor

/*
 * Offline drinking-fountains dataset (MAP-001, ADR-056): a weekly OpenStreetMap extract built by
 * scripts/fountains/build_dataset.py and published as GitHub release assets (tag `fountains-data`).
 * Everything in this file is pure and unit-tested; the Android side is FountainsDatasetStore.
 */

/** One published dataset, as listed in `fountains-manifest.json`. */
data class DatasetInfo(
    val country: String,
    val name: String?,
    val format: Int,
    val generatedAt: String?,
    /** OSM replication timestamp of the extract (ISO-8601), when known. */
    val osmTimestamp: String?,
    val count: Int,
    val size: Long,
    val sha256: String,
    val url: String,
    val license: String?,
) {
    /** Time of the OSM data (falls back to the build time). */
    val dataTimeMs: Long? get() = parseInstant(osmTimestamp) ?: parseInstant(generatedAt)

    companion object {
        fun parseInstant(value: String?): Long? =
            value?.takeIf { it.isNotBlank() }?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
    }
}

/** Reads and writes the manifest JSON (pure, unit-tested). */
object DatasetManifest {
    /** Highest dataset format this app version reads. */
    const val SUPPORTED_FORMAT = 1

    const val MANIFEST_URL = "https://github.com/dragolab/able/releases/download/fountains-data/fountains-manifest.json"

    /** Datasets are downloaded only from this repository's release assets. */
    const val TRUSTED_PREFIX = "https://github.com/dragolab/able/releases/download/fountains-data/"

    /** Refuse anything larger (a few MB are expected for Italy). */
    const val MAX_SIZE_BYTES = 64L * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Valid datasets of the manifest; entries with a bad URL, hash or size are dropped. */
    fun parse(text: String): List<DatasetInfo> {
        val root = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonObject
            ?: throw IllegalArgumentException("Not a manifest")
        val list = root["datasets"] as? JsonArray ?: throw IllegalArgumentException("Missing datasets")
        return list.mapNotNull { (it as? JsonObject)?.let(::entry) }
    }

    fun forCountry(text: String, country: String): DatasetInfo? =
        parse(text).firstOrNull { it.country.equals(country, ignoreCase = true) }

    internal fun entry(o: JsonObject): DatasetInfo? {
        val info = DatasetInfo(
            country = o.str("country")?.uppercase() ?: return null,
            name = o.str("name"),
            format = (o["format"] as? JsonPrimitive)?.intOrNull ?: 1,
            generatedAt = o.str("generated_at"),
            osmTimestamp = o.str("osm_timestamp"),
            count = (o["count"] as? JsonPrimitive)?.intOrNull ?: 0,
            size = (o["size"] as? JsonPrimitive)?.longOrNull ?: return null,
            sha256 = o.str("sha256")?.lowercase() ?: return null,
            url = o.str("url") ?: return null,
            license = o.str("license"),
        )
        return info.takeIf { isAcceptable(it) }
    }

    fun isAcceptable(info: DatasetInfo): Boolean =
        info.url.startsWith(TRUSTED_PREFIX) &&
            !info.url.contains("..") &&
            info.sha256.matches(Regex("[0-9a-f]{64}")) &&
            info.size in 1..MAX_SIZE_BYTES

    /** One entry as a manifest-shaped document (stored next to the installed file). */
    fun write(info: DatasetInfo): String {
        fun p(v: String?) = v?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull
        val entry = JsonObject(
            mapOf(
                "country" to JsonPrimitive(info.country),
                "name" to p(info.name),
                "format" to JsonPrimitive(info.format),
                "generated_at" to p(info.generatedAt),
                "osm_timestamp" to p(info.osmTimestamp),
                "count" to JsonPrimitive(info.count),
                "size" to JsonPrimitive(info.size),
                "sha256" to JsonPrimitive(info.sha256),
                "url" to JsonPrimitive(info.url),
                "license" to p(info.license),
            ),
        )
        return JsonObject(mapOf("format" to JsonPrimitive(SUPPORTED_FORMAT), "datasets" to JsonArray(listOf(entry)))).toString()
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
}

/** SHA-256 helpers (pure, unit-tested). */
object DatasetIntegrity {
    fun sha256Hex(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().toHex()
    }

    fun sha256Hex(file: File): String = file.inputStream().use(::sha256Hex)

    fun matches(file: File, expected: String): Boolean =
        file.isFile && sha256Hex(file).equals(expected, ignoreCase = true)

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/** Parses the gzip'd TSV dataset (format 1, see scripts/fountains/README.md). Pure, unit-tested. */
object DatasetParser {
    const val MAGIC = "#able-fountains"

    data class Header(val format: Int, val country: String, val osmTimestamp: String?)
    data class Parsed(val header: Header, val fountains: List<Fountain>)

    fun parseGzip(input: InputStream): Parsed = parse(GZIPInputStream(input, 64 * 1024))

    /** @throws IllegalArgumentException on a missing/unknown header (single bad lines are skipped). */
    fun parse(input: InputStream): Parsed {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 64 * 1024)
        val first = reader.readLine() ?: throw IllegalArgumentException("Empty dataset")
        val head = first.split('\t')
        require(head.size >= 3 && head[0] == MAGIC) { "Not a fountains dataset" }
        val format = head[1].toIntOrNull() ?: throw IllegalArgumentException("Bad format")
        require(format in 1..DatasetManifest.SUPPORTED_FORMAT) { "Unsupported format $format" }
        val header = Header(format, head[2], head.getOrNull(3)?.takeIf { it.isNotBlank() })
        val fountains = ArrayList<Fountain>(64 * 1024)
        reader.lineSequence().forEach { line ->
            if (line.isEmpty() || line.startsWith("id\t") || line.startsWith("#")) return@forEach
            parseLine(line)?.let(fountains::add)
        }
        return Parsed(header, fountains)
    }

    internal fun parseLine(line: String): Fountain? {
        val f = line.split('\t')
        if (f.size < 4) return null
        val id = f[0]
        if (id.length < 2) return null
        val type = when (id[0]) {
            'n' -> OsmType.NODE
            'w' -> OsmType.WAY
            'r' -> OsmType.RELATION
            else -> return null
        }
        val osmId = id.substring(1).toLongOrNull() ?: return null
        val lat = (f[1].toLongOrNull() ?: return null) / 1_000_000.0
        val lon = (f[2].toLongOrNull() ?: return null) / 1_000_000.0
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val kind = when (f[3]) {
            "d" -> FountainKind.DRINKING_WATER
            "t" -> FountainKind.WATER_TAP
            "s" -> FountainKind.SPRING
            "f" -> FountainKind.FOUNTAIN
            else -> return null
        }
        fun col(i: Int): String? = f.getOrNull(i)?.takeIf { it.isNotBlank() }
        return Fountain(
            osmType = type,
            osmId = osmId,
            position = GeoPos(lat, lon),
            kind = kind,
            name = col(9),
            bottle = tri(col(4)),
            wheelchair = tri(col(5)),
            fee = tri(col(6)),
            seasonal = col(7),
            openingHours = col(10),
            lastChecked = col(8),
            operator = col(11),
            description = null,
        )
    }

    private fun tri(v: String?): TriState = when (v) {
        "y" -> TriState.YES
        "l" -> TriState.LIMITED
        "n" -> TriState.NO
        else -> TriState.UNKNOWN
    }
}

/** In-memory grid index of a dataset: points grouped by 0.1° [Cell] for fast box queries. */
class DatasetIndex(val info: DatasetInfo?, fountains: List<Fountain>) {
    private val byCell: Map<Cell, List<Fountain>> = fountains.groupBy { FountainCells.cellOf(it.position) }

    val size: Int = fountains.size
    val cellCount: Int get() = byCell.size

    /** Extent of the data (null when empty). */
    val bounds: BoundingBox? = if (fountains.isEmpty()) null else BoundingBox(
        south = fountains.minOf { it.position.latitude },
        west = fountains.minOf { it.position.longitude },
        north = fountains.maxOf { it.position.latitude },
        east = fountains.maxOf { it.position.longitude },
    )

    /**
     * The dataset speaks for this point: some of its points lie within [COVER_RADIUS_CELLS] cells
     * (about 20 km). Outside (another country, open sea) the map falls back to Overpass, so a
     * border area or an island of another country is never shown as empty.
     */
    fun covers(point: GeoPos): Boolean {
        val b = bounds ?: return false
        if (point.latitude !in (b.south - COVER_MARGIN_DEG)..(b.north + COVER_MARGIN_DEG) ||
            point.longitude !in (b.west - COVER_MARGIN_DEG)..(b.east + COVER_MARGIN_DEG)
        ) return false
        val c = FountainCells.cellOf(point)
        for (dr in -COVER_RADIUS_CELLS..COVER_RADIUS_CELLS) {
            for (dc in -COVER_RADIUS_CELLS..COVER_RADIUS_CELLS) {
                if (Cell(c.row + dr, c.col + dc) in byCell) return true
            }
        }
        return false
    }

    fun cell(cell: Cell): List<Fountain> = byCell[cell].orEmpty()

    /** Non-empty cells touching [box] (walks the smaller of the box's cells or the index). */
    fun cellsIn(box: BoundingBox): List<Cell> {
        val range = CellRange.of(box)
        return if (range.area <= byCell.size) {
            FountainCells.cellsIn(box).filter { it in byCell }
        } else {
            byCell.keys.filter(range::contains)
        }
    }

    companion object {
        const val COVER_MARGIN_DEG = 0.25
        const val COVER_RADIUS_CELLS = 2
    }
}

/** Rows and columns of the cells a box touches (no allocation per cell, unlike [FountainCells.cellsIn]). */
internal data class CellRange(val rows: IntRange, val cols: IntRange) {
    val area: Long get() = (rows.last - rows.first + 1).toLong() * (cols.last - cols.first + 1)
    fun contains(cell: Cell): Boolean = cell.row in rows && cell.col in cols

    companion object {
        fun of(box: BoundingBox): CellRange {
            val lo = FountainCells.cellOf(GeoPos(box.south, box.west))
            val hi = FountainCells.cellOf(GeoPos(box.north, box.east))
            return CellRange(lo.row..maxOf(lo.row, hi.row), lo.col..maxOf(lo.col, hi.col))
        }
    }
}

/** A composed view of the dataset, with newer Overpass cells laid over it. */
data class DatasetSlice(
    /** Points to draw (thinned when the area is very large). */
    val fountains: List<Fountain>,
    /** Points in the area before thinning (after the filters). */
    val total: Int,
    /** Of [total], those inside the visible box passed to [DatasetView.compose]. */
    val visibleTotal: Int,
    /** Cells whose points come from a newer Overpass download. */
    val updatedCells: Int,
    /** Oldest Overpass download among [updatedCells], if any. */
    val oldestUpdateMs: Long?,
)

/**
 * Merge and thinning policy (pure, unit-tested).
 *
 * Overpass answers are per cell and complete, so a cell downloaded after the dataset's OSM time
 * replaces the dataset's points of that cell entirely (new, changed and deleted fountains);
 * older downloads are ignored. Very large areas are thinned to one point per small grid square,
 * so the dot overlay never receives more than [MAX_POINTS] points.
 */
object DatasetView {
    const val MAX_POINTS = 6_000

    fun compose(
        index: DatasetIndex,
        box: BoundingBox,
        overrides: Map<Cell, CellData>,
        datasetTimeMs: Long?,
        filters: FountainFilters = FountainFilters(),
        pinned: Fountain? = null,
        maxPoints: Int = MAX_POINTS,
        visible: BoundingBox = box,
    ): DatasetSlice {
        val newer = overrides.filterValues { datasetTimeMs == null || it.fetchedAtMs > datasetTimeMs }
        val range = CellRange.of(box)
        val replaced = newer.filterKeys(range::contains)
        val points = ArrayList<Fountain>()
        index.cellsIn(box).forEach { cell -> if (cell !in replaced) points += index.cell(cell) }
        replaced.values.forEach { points += it.fountains }
        val matching = if (filters.active) points.filter(filters::matches) else points
        val distinct = matching.distinctBy { it.key }
        var shown = thin(distinct, box, maxPoints)
        if (pinned != null && shown.none { it.key == pinned.key }) {
            // The selected fountain stays on the map, unless a newer download removed or changed it.
            val current = distinct.firstOrNull { it.key == pinned.key } ?: pinned.takeIf { FountainCells.cellOf(it.position) !in replaced }
            if (current != null) shown = shown + current
        }
        return DatasetSlice(
            fountains = shown,
            total = distinct.size,
            visibleTotal = distinct.count { visible.contains(it.position) },
            updatedCells = replaced.size,
            oldestUpdateMs = replaced.values.minOfOrNull { it.fetchedAtMs },
        )
    }

    /** At most [maxPoints] points: one per grid square, the square doubling until they fit. */
    fun thin(points: List<Fountain>, box: BoundingBox, maxPoints: Int): List<Fountain> {
        if (points.size <= maxPoints) return points
        var step = maxOf(box.latSpan, box.lonSpan, 1e-6) / 256.0
        while (true) {
            val seen = HashSet<Long>()
            val out = ArrayList<Fountain>()
            for (p in points) {
                val r = floor((p.position.latitude + 90.0) / step).toLong()
                val c = floor((p.position.longitude + 180.0) / step).toLong()
                if (seen.add(r * 4_000_000L + c)) out += p
            }
            if (out.size <= maxPoints) return out
            step *= 2
        }
    }

    /** Area searched for the "nearest fountains" list around [origin] (about 30 km × 40 km). */
    fun nearbyBox(origin: GeoPos, halfSpanDeg: Double = 0.15): BoundingBox =
        BoundingBox(origin.latitude - halfSpanDeg, origin.longitude - halfSpanDeg, origin.latitude + halfSpanDeg, origin.longitude + halfSpanDeg)
}

/** What to do after reading the manifest. */
enum class DatasetAction { NONE, OFFER, AUTO_DOWNLOAD, ASK_UPDATE }

/** When to check for and download a new dataset (pure, unit-tested). */
object DatasetUpdatePolicy {
    /** The manifest of an installed dataset is checked at most once a week. */
    const val CHECK_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    private const val CLOCK_SKEW_MS = 24L * 60 * 60 * 1000

    fun shouldCheck(lastCheckMs: Long?, nowMs: Long): Boolean =
        lastCheckMs == null || nowMs - lastCheckMs >= CHECK_INTERVAL_MS || nowMs < lastCheckMs - CLOCK_SKEW_MS

    /**
     * First download always asks (consent, size shown). An installed dataset is replaced only
     * when the published file differs: on its own on an unmetered network, otherwise after asking.
     */
    fun decide(installed: DatasetInfo?, remote: DatasetInfo?, declined: Boolean, unmetered: Boolean): DatasetAction = when {
        remote == null || remote.format > DatasetManifest.SUPPORTED_FORMAT -> DatasetAction.NONE
        installed == null -> if (declined) DatasetAction.NONE else DatasetAction.OFFER
        installed.sha256.equals(remote.sha256, ignoreCase = true) -> DatasetAction.NONE
        unmetered -> DatasetAction.AUTO_DOWNLOAD
        else -> DatasetAction.ASK_UPDATE
    }
}
