package com.dragolabs.able.feature.tools.netdiag

import android.content.Context
import android.net.DnsResolver
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.CancellationSignal
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Process-wide state for the network tests and the LAN scan: they keep running when the user
 * leaves the tab or the screen and their results stay until the app process ends (owner request).
 */
private val netScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal enum class PingMethod { ICMP, TCP }

internal data class PingState(
    val host: String = "",
    val running: Boolean = false,
    val method: PingMethod = PingMethod.ICMP,
    val resolvedIp: String? = null,
    val lines: List<String> = emptyList(),
    val times: List<Double?> = emptyList(),
    val error: NetError? = null,
) {
    val stats: PingStats get() = PingStats.of(times)
}

internal data class TraceHop(val ttl: Int, val ip: String?, val name: String? = null, val rttMs: Double? = null, val reached: Boolean = false)

internal data class TraceState(val host: String = "", val running: Boolean = false, val hops: List<TraceHop> = emptyList(), val error: NetError? = null, val done: Boolean = false)

internal data class DnsState(
    val running: Boolean = false,
    val name: String = "",
    val type: DnsType = DnsType.A,
    val server: String? = null,
    val result: DnsResult? = null,
    val elapsedMs: Long? = null,
    val error: NetError? = null,
)

internal data class PortCheckState(val running: Boolean = false, val host: String = "", val port: Int = 0, val result: TcpProbe? = null, val ms: Long? = null)

internal enum class NetError { UNKNOWN_HOST, NO_PING, TIMEOUT, FAILED }

internal object NetTestRunner {
    private val _ping = MutableStateFlow(PingState())
    val ping: StateFlow<PingState> = _ping.asStateFlow()
    private val _trace = MutableStateFlow(TraceState())
    val trace: StateFlow<TraceState> = _trace.asStateFlow()
    private val _dns = MutableStateFlow(DnsState())
    val dns: StateFlow<DnsState> = _dns.asStateFlow()
    private val _port = MutableStateFlow(PortCheckState())
    val port: StateFlow<PortCheckState> = _port.asStateFlow()

    private var pingJob: Job? = null
    private var traceJob: Job? = null
    private var process: Process? = null

    private fun pingCommand(host: String) = if (host.contains(':')) "/system/bin/ping6" else "/system/bin/ping"

    /** [count] 0 = until stopped. */
    fun startPing(host: String, count: Int, intervalS: Double, timeoutS: Int) {
        stopPing()
        _ping.value = PingState(host = host, running = true)
        pingJob = netScope.launch {
            val icmpWorked = runCatching { icmpPing(host, count, intervalS, timeoutS) }.getOrElse { false }
            if (!icmpWorked && _ping.value.error == null && isActive) tcpFallback(host, count, intervalS, timeoutS)
            _ping.update { it.copy(running = false) }
        }
    }

    /** Returns false when ICMP is not available to the app (TCP fallback then runs). */
    private suspend fun icmpPing(host: String, count: Int, intervalS: Double, timeoutS: Int): Boolean {
        val args = mutableListOf(pingCommand(host))
        if (count > 0) args += listOf("-c", count.toString())
        args += listOf("-i", "%.1f".format(java.util.Locale.US, intervalS.coerceAtLeast(0.2)), "-W", timeoutS.toString(), host)
        val p = try {
            ProcessBuilder(args).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return false
        }
        process = p
        val all = StringBuilder()
        var seq = 0
        try {
            p.inputStream.bufferedReader().useLines { lines ->
                for (raw in lines) {
                    all.appendLine(raw)
                    if (raw.isBlank()) continue
                    when (val parsed = PingParser.parse(raw)) {
                        is PingLine.Header -> _ping.update { it.copy(resolvedIp = parsed.ip) }
                        is PingLine.Reply -> {
                            val s = parsed.seq ?: (seq + 1)
                            // Lost probes show up as gaps in icmp_seq.
                            val gaps = (s - seq - 1).coerceAtLeast(0)
                            seq = s
                            _ping.update { st -> st.copy(times = st.times + List(gaps) { null } + parsed.timeMs) }
                        }
                        is PingLine.Unreachable -> {
                            seq++
                            _ping.update { st -> st.copy(times = st.times + null) }
                        }
                        is PingLine.Summary -> {
                            _ping.update { st -> st.copy(times = st.times + List((parsed.sent - st.times.size).coerceAtLeast(0)) { null }) }
                        }
                        else -> Unit
                    }
                    _ping.update { st -> st.copy(lines = (st.lines + raw).takeLast(60)) }
                }
            }
            p.waitFor()
        } finally {
            p.destroy()
            process = null
        }
        val out = all.toString()
        if (PingParser.isUnknownHost(out)) {
            _ping.update { it.copy(error = NetError.UNKNOWN_HOST) }
            return true
        }
        if (PingParser.isIcmpDenied(out) && _ping.value.times.isEmpty()) {
            _ping.update { it.copy(lines = it.lines + "ICMP not available, using TCP") }
            return false
        }
        return true
    }

    private suspend fun tcpFallback(host: String, count: Int, intervalS: Double, timeoutS: Int) {
        _ping.update { it.copy(method = PingMethod.TCP, times = emptyList()) }
        val ip = runCatching { InetAddress.getByName(host).hostAddress }.getOrNull()
        if (ip == null) {
            _ping.update { it.copy(error = NetError.UNKNOWN_HOST) }
            return
        }
        _ping.update { it.copy(resolvedIp = ip) }
        var i = 0
        while (netScope.isActive && (count == 0 || i < count)) {
            i++
            var (r, ms) = tcpProbe(ip, 443, timeoutS * 1000)
            if (r == TcpProbe.NO_ANSWER) {
                val alt = tcpProbe(ip, 80, timeoutS * 1000)
                r = alt.first; ms = alt.second
            }
            val t = if (r == TcpProbe.NO_ANSWER) null else ms.toDouble()
            val line = if (t == null) "tcp seq=$i timeout" else "tcp $ip seq=$i time=${t.toLong()} ms"
            _ping.update { st -> st.copy(times = st.times + t, lines = (st.lines + line).takeLast(60)) }
            if (pingJob?.isActive != true) break
            delay((intervalS * 1000).toLong().coerceAtLeast(200))
        }
    }

    fun stopPing() {
        process?.destroy()
        pingJob?.cancel()
        pingJob = null
        _ping.update { it.copy(running = false) }
    }

    fun startTrace(host: String) {
        stopTrace()
        _trace.value = TraceState(host = host, running = true)
        traceJob = netScope.launch {
            val ip = runCatching { InetAddress.getByName(host).hostAddress }.getOrNull()
            if (ip == null) {
                _trace.update { it.copy(running = false, error = NetError.UNKNOWN_HOST, done = true) }
                return@launch
            }
            var ttl = 1
            var reached = false
            while (!reached && ttl <= 30 && isActive) {
                // Four probes at a time keeps the trace quick without flooding the first hops.
                val batch = (ttl until minOf(ttl + 4, 31)).map { t -> async { probeHop(ip, t) } }.awaitAll()
                if (batch.all { it == null } && ttl == 1) {
                    _trace.update { it.copy(running = false, error = NetError.NO_PING, done = true) }
                    return@launch
                }
                for (hop in batch.filterNotNull()) {
                    if (reached) break
                    _trace.update { it.copy(hops = it.hops + hop) }
                    if (hop.reached) reached = true
                    hop.ip?.let { hip -> launch { resolveHopName(hop.ttl, hip) } }
                }
                ttl += 4
            }
            _trace.update { it.copy(running = false, done = true) }
        }
    }

    /** One probe with the given TTL; null when the ping binary cannot run. */
    private fun probeHop(ip: String, ttl: Int): TraceHop? {
        val t0 = System.nanoTime()
        val p = try {
            ProcessBuilder(pingCommand(ip), "-c", "1", "-t", ttl.toString(), "-W", "2", ip).redirectErrorStream(true).start()
        } catch (_: IOException) {
            return null
        }
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        val elapsed = (System.nanoTime() - t0) / 1e6
        if (PingParser.isIcmpDenied(out)) return null
        for (line in out.lines()) {
            when (val parsed = PingParser.parse(line)) {
                is PingLine.Reply -> return TraceHop(ttl, parsed.from, rttMs = parsed.timeMs, reached = true)
                is PingLine.TtlExceeded -> return TraceHop(ttl, parsed.from, rttMs = elapsed)
                else -> Unit
            }
        }
        return TraceHop(ttl, null)
    }

    private suspend fun resolveHopName(ttl: Int, ip: String) {
        val name = withTimeoutOrNull(4000) { reverseName(ip) } ?: return
        _trace.update { st -> st.copy(hops = st.hops.map { if (it.ttl == ttl) it.copy(name = name) else it }) }
    }

    fun stopTrace() {
        traceJob?.cancel()
        traceJob = null
        _trace.update { it.copy(running = false) }
    }

    fun lookup(name: String, type: DnsType, server: String?) {
        _dns.value = DnsState(running = true, name = name, type = type, server = server)
        netScope.launch {
            val t0 = System.currentTimeMillis()
            val result = runCatching {
                if (server.isNullOrBlank()) systemQuery(name, type) else DnsCodec.queryServer(server, name, type.code)
            }
            _dns.update {
                it.copy(
                    running = false,
                    result = result.getOrNull(),
                    elapsedMs = System.currentTimeMillis() - t0,
                    error = when (result.exceptionOrNull()) {
                        null -> null
                        is java.net.SocketTimeoutException -> NetError.TIMEOUT
                        else -> NetError.FAILED
                    },
                )
            }
        }
    }

    private val dnsExecutor = Executors.newSingleThreadExecutor()

    private suspend fun systemQuery(name: String, type: DnsType): DnsResult = withTimeoutOrNull(8000) {
        suspendCancellableCoroutine<DnsResult> { cont ->
            val cancel = CancellationSignal()
            cont.invokeOnCancellation { cancel.cancel() }
            DnsResolver.getInstance().rawQuery(
                null, name, DnsResolver.CLASS_IN, type.code, DnsResolver.FLAG_EMPTY, dnsExecutor, cancel,
                object : DnsResolver.Callback<ByteArray> {
                    override fun onAnswer(answer: ByteArray, rcode: Int) {
                        cont.resume(runCatching { DnsCodec.parse(answer) }.getOrElse { DnsResult(rcode, emptyList()) })
                    }

                    override fun onError(error: DnsResolver.DnsException) {
                        cont.resume(DnsResult(-1, emptyList()))
                    }
                },
            )
        }
    } ?: throw java.net.SocketTimeoutException()

    fun checkPort(host: String, port: Int) {
        _port.value = PortCheckState(running = true, host = host, port = port)
        netScope.launch {
            val (r, ms) = runCatching { tcpProbe(host, port, 3000) }.getOrDefault(TcpProbe.NO_ANSWER to 0L)
            _port.value = PortCheckState(false, host, port, r, ms)
        }
    }
}

internal fun reverseName(ip: String): String? =
    runCatching { InetAddress.getByName(ip).canonicalHostName }.getOrNull()?.takeIf { it != ip && it.isNotBlank() }

/** Recent hosts typed in the Test tab (local only). */
internal class HostHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_netdiag", Context.MODE_PRIVATE)

    fun load(): List<String> = runCatching {
        val a = JSONArray(prefs.getString("hosts", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun add(host: String): List<String> {
        val list = (listOf(host) + load().filterNot { it.equals(host, true) }).take(10)
        prefs.edit().putString("hosts", JSONArray(list).toString()).apply()
        return list
    }

    fun clear() = prefs.edit().remove("hosts").apply()
}

internal data class PublicIpState(val loading: Boolean = false, val ip: String? = null, val org: String? = null, val place: String? = null, val failed: Boolean = false)

/** Public address, only on request: one HTTPS call to speed.cloudflare.com (ADR-055 destination). */
internal object PublicIp {
    private val _state = MutableStateFlow(PublicIpState())
    val state: StateFlow<PublicIpState> = _state.asStateFlow()

    fun fetch() {
        _state.value = PublicIpState(loading = true)
        netScope.launch {
            val r = runCatching {
                val c = URL("https://speed.cloudflare.com/meta").openConnection() as HttpURLConnection
                c.connectTimeout = 6000
                c.readTimeout = 6000
                c.setRequestProperty("User-Agent", "Able network tools")
                try {
                    JSONObject(c.inputStream.bufferedReader().readText())
                } finally {
                    c.disconnect()
                }
            }.getOrNull()
            _state.value = if (r == null) {
                PublicIpState(failed = true)
            } else {
                PublicIpState(
                    ip = r.optString("clientIp").ifEmpty { null },
                    org = r.optString("asOrganization").ifEmpty { null },
                    place = listOf(r.optString("city"), r.optString("country")).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { null },
                    failed = r.optString("clientIp").isEmpty(),
                )
            }
        }
    }
}

internal data class LanHost(
    val ip: String,
    val name: String? = null,
    val mdnsName: String? = null,
    val services: List<String> = emptyList(),
    val ports: List<Int> = emptyList(),
    val rttMs: Long? = null,
    val isSelf: Boolean = false,
    val isGateway: Boolean = false,
) {
    val label: String get() = mdnsName ?: name ?: ip
}

internal data class LanScanState(
    val running: Boolean = false,
    val checked: Int = 0,
    val total: Int = 0,
    val hosts: List<LanHost> = emptyList(),
    val subnet: String? = null,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val stopped: Boolean = false,
) {
    val progress: Float get() = if (total == 0) 0f else checked / total.toFloat()
}

internal data class PortScanState(val ip: String, val running: Boolean, val checked: Int, val total: Int, val open: List<Int>)

internal object LanScanner {
    private val _state = MutableStateFlow(LanScanState())
    val state: StateFlow<LanScanState> = _state.asStateFlow()
    private val _ports = MutableStateFlow<Map<String, PortScanState>>(emptyMap())
    val ports: StateFlow<Map<String, PortScanState>> = _ports.asStateFlow()
    private var job: Job? = null
    private val portJobs = mutableMapOf<String, Job>()

    /** mDNS service types most home devices announce (printers, TVs, NAS, computers, phones). */
    private val serviceTypes = listOf(
        "_workstation._tcp", "_http._tcp", "_ipp._tcp", "_printer._tcp", "_pdl-datastream._tcp", "_googlecast._tcp",
        "_airplay._tcp", "_raop._tcp", "_smb._tcp", "_afpovertcp._tcp", "_ssh._tcp", "_sftp-ssh._tcp", "_device-info._tcp",
        "_companion-link._tcp", "_spotify-connect._tcp", "_hap._tcp", "_androidtvremote2._tcp", "_amzn-wplay._tcp",
        "_sonos._tcp", "_home-assistant._tcp", "_daap._tcp", "_scanner._tcp", "_uscan._tcp", "_nvstream._tcp",
    )

    fun start(context: Context, info: NetInfo) {
        val ip = info.ipv4 ?: return
        stop()
        val hosts = subnetHosts(ip, info.prefix)
        val self = LanHost(ip = ip, name = android.os.Build.MODEL, isSelf = true, isGateway = ip == info.gateway)
        _state.value = LanScanState(
            running = true,
            total = hosts.size,
            hosts = listOf(self),
            subnet = Subnet.network(ip, info.prefix.coerceIn(22, 30)),
            startedAt = System.currentTimeMillis(),
        )
        val app = context.applicationContext
        job = netScope.launch {
            val mdns = launch { discoverMdns(app) }
            val gate = Semaphore(48)
            coroutineScope {
                hosts.map { h ->
                    async {
                        gate.withPermit {
                            ensureActive()
                            val found = probe(h, info.gateway)
                            _state.update { st ->
                                val list = if (found == null) st.hosts else mergeHost(st.hosts, found)
                                st.copy(checked = st.checked + 1, hosts = list)
                            }
                        }
                    }
                }.awaitAll()
            }
            // Leave mDNS a little longer: some devices answer late.
            delay(3000)
            mdns.cancel()
            _state.update { it.copy(running = false, finishedAt = System.currentTimeMillis()) }
        }
    }

    fun stop() {
        if (job?.isActive == true) _state.update { it.copy(running = false, stopped = true, finishedAt = System.currentTimeMillis()) }
        job?.cancel()
        job = null
    }

    private fun mergeHost(list: List<LanHost>, h: LanHost): List<LanHost> {
        val old = list.firstOrNull { it.ip == h.ip } ?: return list + h
        val merged = old.copy(
            name = old.name ?: h.name,
            mdnsName = old.mdnsName ?: h.mdnsName,
            services = (old.services + h.services).distinct(),
            ports = (old.ports + h.ports).distinct().sorted(),
            rttMs = old.rttMs ?: h.rttMs,
            isGateway = old.isGateway || h.isGateway,
        )
        return list.map { if (it.ip == h.ip) merged else it }
    }

    private fun probe(ip: String, gateway: String?): LanHost? {
        var alive = false
        var rtt: Long? = null
        val open = mutableListOf<Int>()
        for (port in ScanPorts) {
            val (r, ms) = tcpProbe(ip, port, 220)
            if (r != TcpProbe.NO_ANSWER) {
                alive = true
                if (rtt == null) rtt = ms
            }
            if (r == TcpProbe.OPEN) open += port
        }
        if (!alive) {
            val t0 = System.nanoTime()
            alive = runCatching { InetAddress.getByName(ip).isReachable(350) }.getOrDefault(false)
            if (alive) rtt = (System.nanoTime() - t0) / 1_000_000
        }
        if (!alive) return null
        return LanHost(ip = ip, name = reverseName(ip), ports = open.sorted(), rttMs = rtt, isGateway = ip == gateway)
    }

    private suspend fun discoverMdns(context: Context) {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val resolveLock = Mutex()
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            for (type in serviceTypes) {
                val l = object : NsdManager.DiscoveryListener {
                    override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                    override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                    override fun onDiscoveryStarted(serviceType: String?) = Unit
                    override fun onDiscoveryStopped(serviceType: String?) = Unit
                    override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        scope.launch { resolveLock.withLock { resolve(nsd, serviceInfo) } }
                    }
                }
                runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { listeners += l }
            }
            delay(Long.MAX_VALUE)
        } finally {
            listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
            scope.cancel()
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, service: NsdServiceInfo) {
        val info: NsdServiceInfo = withTimeoutOrNull(4000) {
            suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                runCatching {
                    nsd.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo?, errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (cont.isActive) cont.resume(serviceInfo)
                        }
                    })
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        } ?: return
        val ip = info.host?.hostAddress?.takeIf { !it.contains(':') } ?: return
        val type = service.serviceType.orEmpty().trim('.').removeSuffix(".local").substringBefore("._").removePrefix("_")
        _state.update { st ->
            st.copy(hosts = mergeHost(st.hosts, LanHost(ip = ip, mdnsName = info.serviceName, services = listOf(type))))
        }
    }

    fun scanPorts(ip: String, ports: List<Int>) {
        portJobs.remove(ip)?.cancel()
        _ports.update { it + (ip to PortScanState(ip, true, 0, ports.size, emptyList())) }
        portJobs[ip] = netScope.launch {
            val gate = Semaphore(32)
            coroutineScope {
                ports.map { port ->
                    async {
                        gate.withPermit {
                            ensureActive()
                            val (r, _) = tcpProbe(ip, port, 400)
                            _ports.update { m ->
                                val s = m[ip] ?: return@update m
                                m + (ip to s.copy(checked = s.checked + 1, open = if (r == TcpProbe.OPEN) (s.open + port).sorted() else s.open))
                            }
                        }
                    }
                }.awaitAll()
            }
            _ports.update { m -> m[ip]?.let { m + (ip to it.copy(running = false)) } ?: m }
            _state.update { st ->
                val open = _ports.value[ip]?.open.orEmpty()
                st.copy(hosts = st.hosts.map { if (it.ip == ip) it.copy(ports = (it.ports + open).distinct().sorted()) else it })
            }
        }
    }

    fun stopPorts(ip: String) {
        portJobs.remove(ip)?.cancel()
        _ports.update { m -> m[ip]?.let { m + (ip to it.copy(running = false)) } ?: m }
    }
}

private fun CoroutineScope.cancel() = coroutineContext[Job]?.cancel()
