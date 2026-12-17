package com.dragolabs.able.feature.tools.fountains

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** Drinking-water points of one cell and when they were downloaded. */
data class CellData(val fountains: List<Fountain>, val fetchedAtMs: Long)

/** Outcome of an Overpass request for a rectangle of cells. */
sealed interface FountainsResult {
    /** Every cell of the requested rectangle (empty cells included). */
    data class Success(val cells: Map<Cell, CellData>) : FountainsResult

    /** No network / DNS failure on every server. */
    data object Offline : FountainsResult

    /** Rate limit, overload, timeout or server error on every server. */
    data object Busy : FountainsResult

    /** Any other failure (rejected query, unreadable answer). */
    data object Failed : FountainsResult
}

/** Raw Overpass answer. */
sealed interface OverpassResponse {
    data class Ok(val body: String) : OverpassResponse
    data object Offline : OverpassResponse
    data object Busy : OverpassResponse
    data object Failed : OverpassResponse
}

/** Source of Overpass responses (the HTTP client, or a fake in tests). */
internal fun interface OverpassSource {
    suspend fun query(query: String): OverpassResponse
}

/** What the loader needs from the repository (a fake in tests). */
internal interface CellStore {
    /** Cached cells not older than [maxAgeMs], without network. */
    suspend fun cached(cells: Collection<Cell>, maxAgeMs: Long): Map<Cell, CellData>

    /** Downloads [rect] in one request and caches every cell of it. */
    suspend fun fetch(rect: CellRect): FountainsResult
}

/** Minimal Overpass HTTP client: POST `data=`, JSON, a descriptive User-Agent, server fallback. */
internal class OverpassClient(
    private val userAgent: String,
    private val endpoints: List<String> = DEFAULT_ENDPOINTS,
) : OverpassSource {
    /** Index of the server that answered last: tried first next time (it is the one that works now). */
    @Volatile private var preferred = 0

    /**
     * Tries the servers one at a time (never in parallel). Moves to the next server only when this
     * one cannot serve the request (no connection, 429, 5xx, timeout, or an HTML error page sent
     * with status 200); a rejected query (other 4xx) is not retried elsewhere.
     */
    override suspend fun query(query: String): OverpassResponse = withContext(Dispatchers.IO) {
        var sawBusy = false
        val start = preferred
        val body = OverpassQuery.formBody(query)
        for (i in endpoints.indices) {
            val index = (start + i) % endpoints.size
            when (val r = post(endpoints[index], body)) {
                is OverpassResponse.Ok -> {
                    preferred = index
                    return@withContext r
                }
                OverpassResponse.Busy -> sawBusy = true
                OverpassResponse.Offline -> Unit
                OverpassResponse.Failed -> return@withContext r
            }
        }
        if (sawBusy) OverpassResponse.Busy else OverpassResponse.Offline
    }

    private fun post(endpoint: String, body: String): OverpassResponse {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val text = connection.inputStream.use { stream ->
                        stream.readNBytesCompat(MAX_RESPONSE_BYTES).toString(Charsets.UTF_8)
                    }
                    if (looksLikeData(text)) OverpassResponse.Ok(text) else OverpassResponse.Busy
                }
                429 -> OverpassResponse.Busy
                else -> if (code >= 500) OverpassResponse.Busy else OverpassResponse.Failed
            }
        } catch (_: UnknownHostException) {
            OverpassResponse.Offline
        } catch (_: ConnectException) {
            OverpassResponse.Offline
        } catch (_: NoRouteToHostException) {
            OverpassResponse.Offline
        } catch (_: SocketTimeoutException) {
            OverpassResponse.Busy
        } catch (_: IOException) {
            // Reset connections, TLS failures, truncated answers: another server may do better.
            OverpassResponse.Busy
        } catch (_: SecurityException) {
            OverpassResponse.Failed
        } finally {
            connection?.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        if (out.size() >= limit) throw IOException("Overpass response too large")
        return out.toByteArray()
    }

    companion object {
        /**
         * Public Overpass instances listed on the OSM wiki, tried one at a time (usage policy).
         * Checked 2026-12-17 with curl: overpass-api.de alternated 502 "at capacity" and 35 s
         * answers; maps.mail.ru answered in 7–13 s (one 504); overpass.private.coffee answered
         * 200 with an HTML "runtime error" page (database down, handled as busy);
         * overpass.kumi.systems showed the same broken database and was dropped.
         */
        val DEFAULT_ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
        )
        private const val CONNECT_TIMEOUT_MS = 8_000
        /** Longer than the query's server-side `[timeout:20]`, so the server always answers first. */
        const val READ_TIMEOUT_MS = 30_000
        private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024

        /** Overpass JSON with elements and no server-side runtime error (pure, unit-tested). */
        fun looksLikeData(text: String): Boolean {
            val head = text.trimStart()
            if (!head.startsWith("{")) return false
            if (!text.contains("\"elements\"")) return false
            return !(text.contains("\"remark\"") && text.contains("runtime error"))
        }
    }
}

/**
 * Fountains per 0.1° cell: in-memory cache plus a small private disk cache with one Overpass-shaped
 * file per cell (including empty cells). Entries younger than [FRESH_TTL_MS] are used as they are;
 * older ones, up to [STALE_TTL_MS], only when the network fails ("data from …"). Only the
 * requested rectangle's bounding box ever leaves the device.
 */
internal class FountainsRepository(
    private val client: OverpassSource,
    private val cacheDir: File?,
    private val clock: () -> Long = System::currentTimeMillis,
) : CellStore {
    private val memory = LinkedHashMap<Cell, CellData>(64, 0.75f, true)
    private val mutex = Mutex()

    override suspend fun cached(cells: Collection<Cell>, maxAgeMs: Long): Map<Cell, CellData> {
        if (cells.isEmpty()) return emptyMap()
        return mutex.withLock {
            val out = HashMap<Cell, CellData>()
            cells.forEach { cell ->
                val hit = memory[cell]?.takeIf { withinAge(it.fetchedAtMs, maxAgeMs) }
                    ?: readDisk(cell, maxAgeMs)?.also { put(cell, it) }
                if (hit != null) out[cell] = hit
            }
            out
        }
    }

    override suspend fun fetch(rect: CellRect): FountainsResult =
        when (val response = client.query(OverpassQuery.build(rect.box))) {
            is OverpassResponse.Ok -> {
                val parsed = withContext(Dispatchers.Default) {
                    runCatching { OverpassParser.parseWithRaw(response.body) }.getOrNull()
                }
                if (parsed == null) {
                    FountainsResult.Failed
                } else {
                    val now = clock()
                    val byCell = parsed.groupBy { FountainCells.cellOf(it.second.position) }
                    val cells = rect.cells.associateWith { cell ->
                        CellData(byCell[cell].orEmpty().map { it.second }, now)
                    }
                    mutex.withLock {
                        cells.forEach { (cell, data) -> put(cell, data) }
                        writeDisk(rect.cells.associateWith { byCell[it].orEmpty().map { p -> p.first } }, now)
                    }
                    FountainsResult.Success(cells)
                }
            }
            OverpassResponse.Busy -> FountainsResult.Busy
            OverpassResponse.Offline -> FountainsResult.Offline
            OverpassResponse.Failed -> FountainsResult.Failed
        }

    /** Within [maxAgeMs]; a timestamp slightly in the future (clock adjustments) still counts. */
    private fun withinAge(atMs: Long, maxAgeMs: Long) = clock() - atMs in -CLOCK_SKEW_MS..maxAgeMs

    private fun put(cell: Cell, value: CellData) {
        memory[cell] = value
        while (memory.size > MEMORY_CELLS) memory.remove(memory.keys.first())
    }

    private suspend fun readDisk(cell: Cell, maxAgeMs: Long): CellData? = withContext(Dispatchers.IO) {
        val dir = cacheDir ?: return@withContext null
        val file = File(dir, cell.key + ".json")
        if (!file.isFile) return@withContext null
        val at = file.lastModified()
        if (!withinAge(at, maxAgeMs)) return@withContext null
        runCatching { OverpassParser.parse(file.readText()) }.getOrNull()?.let { CellData(it, at) }
    }

    private suspend fun writeDisk(cells: Map<Cell, List<kotlinx.serialization.json.JsonObject>>, now: Long) =
        withContext(Dispatchers.IO) {
            val dir = cacheDir ?: return@withContext
            runCatching {
                dir.mkdirs()
                cells.forEach { (cell, elements) ->
                    val file = File(dir, cell.key + ".json")
                    file.writeText(OverpassParser.document(elements))
                    file.setLastModified(now)
                }
                prune(dir)
            }
        }

    /** Drops legacy area files, cells older than [STALE_TTL_MS] and all but the newest [DISK_CELLS]. */
    private fun prune(dir: File) {
        val files = dir.listFiles() ?: return
        val (cellFiles, legacy) = files.partition { it.name.startsWith("cell_") && it.name.endsWith(".json") }
        legacy.forEach { it.delete() }
        cellFiles.sortedByDescending { it.lastModified() }.forEachIndexed { index, f ->
            if (index >= DISK_CELLS || !withinAge(f.lastModified(), STALE_TTL_MS)) f.delete()
        }
    }

    companion object {
        /** Cells newer than this are used without asking the server again. */
        const val FRESH_TTL_MS = 24L * 60 * 60 * 1000

        /** Cells up to this age are still shown, marked with their date, when the network fails. */
        const val STALE_TTL_MS = 30L * 24 * 60 * 60 * 1000
        private const val CLOCK_SKEW_MS = 5L * 60 * 1000
        private const val MEMORY_CELLS = 300
        private const val DISK_CELLS = 600

        @Volatile private var instance: FountainsRepository? = null

        /** Process-wide instance, so the in-memory cache survives leaving and reopening the tool. */
        fun get(context: Context): FountainsRepository = instance ?: synchronized(this) {
            instance ?: create(context.applicationContext).also { instance = it }
        }

        private fun create(context: Context): FountainsRepository {
            val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
            return FountainsRepository(OverpassClient(userAgent(version)), File(context.cacheDir, "fountains"))
        }

        fun userAgent(version: String?): String = "Able/${version ?: "dev"} (+https://github.com/dragolab/able)"
    }
}
