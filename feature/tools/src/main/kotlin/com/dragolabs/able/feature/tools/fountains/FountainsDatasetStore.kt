package com.dragolabs.able.feature.tools.fountains

import android.content.Context
import android.net.ConnectivityManager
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
import java.security.MessageDigest

/** Outcome of reading the manifest. */
sealed interface ManifestResult {
    data class Ok(val dataset: DatasetInfo?) : ManifestResult
    data object Offline : ManifestResult
    data object Failed : ManifestResult
}

/** Why a dataset download did not complete. */
enum class DatasetError { OFFLINE, FAILED, CORRUPT, NO_SPACE }

/** Outcome of a dataset download. */
sealed interface DownloadResult {
    data class Ok(val index: DatasetIndex) : DownloadResult
    data class Error(val error: DatasetError) : DownloadResult
}

/** What the ViewModel needs from the dataset store (a fake in tests). */
internal interface DatasetSource {
    val country: String
    fun installedInfo(): DatasetInfo?
    suspend fun loadIndex(): DatasetIndex?
    suspend fun fetchManifest(): ManifestResult
    suspend fun download(info: DatasetInfo, onProgress: (done: Long, total: Long) -> Unit): DownloadResult
    suspend fun delete()
    fun isUnmetered(): Boolean
    var declined: Boolean
    var lastCheckMs: Long?
}

/**
 * Offline dataset on disk (ADR-056): `files/fountains-data/fountains-<CC>.tsv.gz` plus the manifest
 * entry it was downloaded with. Downloads go to a `.part` file, are checked against the manifest's
 * size and SHA-256 and parsed before they replace the installed copy; the installed copy is checked
 * again on load. Only GitHub release assets of this repository are accepted.
 */
internal class FountainsDatasetStore(
    context: Context,
    private val userAgent: String,
    override val country: String = DEFAULT_COUNTRY,
    private val manifestUrl: String = DatasetManifest.MANIFEST_URL,
) : DatasetSource {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "fountains-data")
    private val dataFile get() = File(dir, "fountains-$country.tsv.gz")
    private val infoFile get() = File(dir, "fountains-$country.json")
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val mutex = Mutex()
    @Volatile private var cached: DatasetIndex? = null

    override var declined: Boolean
        get() = prefs.getBoolean(KEY_DECLINED, false)
        set(value) = prefs.edit().putBoolean(KEY_DECLINED, value).apply()

    override var lastCheckMs: Long?
        get() = prefs.getLong(KEY_LAST_CHECK, -1L).takeIf { it >= 0 }
        set(value) = prefs.edit().apply { if (value == null) remove(KEY_LAST_CHECK) else putLong(KEY_LAST_CHECK, value) }.apply()

    override fun installedInfo(): DatasetInfo? =
        runCatching { infoFile.takeIf { it.isFile }?.readText()?.let { DatasetManifest.forCountry(it, country) } }.getOrNull()
            ?.takeIf { dataFile.isFile }

    override suspend fun loadIndex(): DatasetIndex? = mutex.withLock {
        cached?.let { return@withLock it }
        withContext(Dispatchers.IO) {
            val info = installedInfo() ?: return@withContext null
            val ok = runCatching { DatasetIntegrity.matches(dataFile, info.sha256) }.getOrDefault(false)
            if (!ok) {
                // Damaged copy: remove it, the offer will show again.
                dataFile.delete(); infoFile.delete()
                return@withContext null
            }
            val parsed = runCatching { dataFile.inputStream().buffered().use { DatasetParser.parseGzip(it) } }.getOrNull()
            if (parsed == null) {
                dataFile.delete(); infoFile.delete()
                return@withContext null
            }
            DatasetIndex(info, parsed.fountains)
        }?.also { cached = it }
    }

    override suspend fun fetchManifest(): ManifestResult = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = open(manifestUrl)
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val text = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    ManifestResult.Ok(runCatching { DatasetManifest.forCountry(text, country) }.getOrElse { return@withContext ManifestResult.Failed })
                }
                // No dataset published yet: behave as if there were none.
                HttpURLConnection.HTTP_NOT_FOUND -> ManifestResult.Ok(null)
                else -> ManifestResult.Failed
            }
        } catch (e: IOException) {
            if (e.isOffline()) ManifestResult.Offline else ManifestResult.Failed
        } catch (_: SecurityException) {
            ManifestResult.Failed
        } finally {
            connection?.disconnect()
        }
    }

    override suspend fun download(info: DatasetInfo, onProgress: (done: Long, total: Long) -> Unit): DownloadResult =
        withContext(Dispatchers.IO) {
            if (!DatasetManifest.isAcceptable(info)) return@withContext DownloadResult.Error(DatasetError.FAILED)
            if (dir.usableSpaceOrZero() in 1 until info.size * 3) return@withContext DownloadResult.Error(DatasetError.NO_SPACE)
            dir.mkdirs()
            val part = File(dir, dataFile.name + ".part")
            var connection: HttpURLConnection? = null
            try {
                connection = open(info.url)
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    return@withContext DownloadResult.Error(DatasetError.FAILED)
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var done = 0L
                connection.inputStream.use { input ->
                    part.outputStream().buffered().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            done += n
                            if (done > info.size) return@withContext DownloadResult.Error(DatasetError.CORRUPT).also { part.delete() }
                            digest.update(buffer, 0, n)
                            out.write(buffer, 0, n)
                            if (done - lastReport >= 64 * 1024 || done == info.size) {
                                lastReport = done
                                onProgress(done, info.size)
                            }
                        }
                    }
                }
                val hash = with(DatasetIntegrity) { digest.digest().toHex() }
                if (done != info.size || !hash.equals(info.sha256, ignoreCase = true)) {
                    part.delete()
                    return@withContext DownloadResult.Error(DatasetError.CORRUPT)
                }
                val parsed = runCatching { part.inputStream().buffered().use { DatasetParser.parseGzip(it) } }.getOrNull()
                if (parsed == null || !parsed.header.country.equals(country, ignoreCase = true)) {
                    part.delete()
                    return@withContext DownloadResult.Error(DatasetError.CORRUPT)
                }
                val index = DatasetIndex(info, parsed.fountains)
                mutex.withLock {
                    if (!part.renameTo(dataFile)) {
                        dataFile.delete()
                        if (!part.renameTo(dataFile)) throw IOException("rename failed")
                    }
                    infoFile.writeText(DatasetManifest.write(info))
                    cached = index
                }
                declined = false
                DownloadResult.Ok(index)
            } catch (e: IOException) {
                part.delete()
                val error = when {
                    e.isOffline() -> DatasetError.OFFLINE
                    e.message?.contains("ENOSPC") == true -> DatasetError.NO_SPACE
                    else -> DatasetError.FAILED
                }
                DownloadResult.Error(error)
            } catch (_: SecurityException) {
                part.delete()
                DownloadResult.Error(DatasetError.FAILED)
            } finally {
                connection?.disconnect()
            }
        }

    override suspend fun delete() {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                dataFile.delete(); infoFile.delete()
                File(dir, dataFile.name + ".part").delete()
            }
            cached = null
        }
        lastCheckMs = null
    }

    override fun isUnmetered(): Boolean = runCatching {
        val cm = appContext.getSystemService(ConnectivityManager::class.java)
        cm != null && cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }.getOrDefault(false)

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            // GitHub redirects release assets to its download CDN (https → https).
            instanceFollowRedirects = true
            useCaches = false
            setRequestProperty("User-Agent", userAgent)
        }

    private fun IOException.isOffline() =
        this is UnknownHostException || this is ConnectException || this is NoRouteToHostException ||
            this is SocketTimeoutException

    private fun File.usableSpaceOrZero(): Long = runCatching { (if (exists()) this else parentFile)?.usableSpace ?: 0L }.getOrDefault(0L)

    companion object {
        /** Only Italy is published for now; the store and manifest already handle more countries. */
        const val DEFAULT_COUNTRY = "IT"
        private const val PREFS = "able_fountains_dataset"
        private const val KEY_DECLINED = "declined"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 30_000

        @Volatile private var instance: FountainsDatasetStore? = null

        /** Process-wide instance, so the parsed index survives leaving and reopening the tool. */
        fun get(context: Context): FountainsDatasetStore = instance ?: synchronized(this) {
            instance ?: run {
                val ctx = context.applicationContext
                val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()
                FountainsDatasetStore(ctx, FountainsRepository.userAgent(version)).also { instance = it }
            }
        }
    }
}
