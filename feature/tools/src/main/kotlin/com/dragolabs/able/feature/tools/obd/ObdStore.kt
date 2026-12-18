package com.dragolabs.able.feature.tools.obd

import android.content.Context
import androidx.core.content.edit
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

enum class GaugeStyle { ARC, DIGITAL, BAR }

data class DashGauge(val channelId: String, val style: GaugeStyle = GaugeStyle.ARC)

data class DashPage(val name: String, val gauges: List<DashGauge>)

/** Everything the OBD tool keeps on the device (no cloud, no telemetry). */
data class ObdSettings(
    val cars: List<CarProfile> = listOf(CarProfile(id = "default", name = "")),
    val selectedCarId: String = "default",
    val customPids: List<CustomPid> = emptyList(),
    val dashboard: List<DashPage> = DEFAULT_DASHBOARD,
    val liveSelection: List<String> = listOf(ObdPids.channelId(0x0C), ObdPids.channelId(0x0D), ObdPids.channelId(0x05), ObdPids.channelId(0x04)),
    val perfHistory: List<PerfResult> = emptyList(),
    val terminalSafeMode: Boolean = true,
    val recordIntervalMs: Long = 1_000,
    val recordGps: Boolean = false,
) {
    val car: CarProfile get() = cars.firstOrNull { it.id == selectedCarId } ?: cars.first()

    companion object {
        val DEFAULT_DASHBOARD = listOf(
            DashPage(
                "1",
                listOf(
                    DashGauge(ObdPids.channelId(0x0D), GaugeStyle.ARC),
                    DashGauge(ObdPids.channelId(0x0C), GaugeStyle.ARC),
                    DashGauge(ObdPids.channelId(0x05), GaugeStyle.BAR),
                    DashGauge(ObdPids.channelId(0x42), GaugeStyle.DIGITAL),
                ),
            ),
        )
    }
}

/** JSON codec (kotlinx.serialization JSON tree, no generated serializers). */
object ObdJson {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(s: ObdSettings): String = buildJsonObject {
        put("v", 1)
        put("cars", JsonArray(s.cars.map(::car)))
        put("selectedCarId", s.selectedCarId)
        put("customPids", JsonArray(s.customPids.map(::pid)))
        put("dashboard", JsonArray(s.dashboard.map(::page)))
        put("live", JsonArray(s.liveSelection.map(::JsonPrimitive)))
        put("perf", JsonArray(s.perfHistory.map(::perf)))
        put("safeMode", s.terminalSafeMode)
        put("recordIntervalMs", s.recordIntervalMs)
        put("recordGps", s.recordGps)
    }.toString()

    fun decode(text: String?): ObdSettings {
        if (text.isNullOrBlank()) return ObdSettings()
        return try {
            val o = json.parseToJsonElement(text).jsonObject
            val d = ObdSettings()
            val cars = o.arr("cars").mapNotNull { runCatching { car(it.jsonObject) }.getOrNull() }.ifEmpty { d.cars }
            ObdSettings(
                cars = cars,
                selectedCarId = o.str("selectedCarId") ?: cars.first().id,
                customPids = o.arr("customPids").mapNotNull { runCatching { pid(it.jsonObject) }.getOrNull() },
                dashboard = o.arr("dashboard").mapNotNull { runCatching { page(it.jsonObject) }.getOrNull() }.ifEmpty { d.dashboard },
                liveSelection = o["live"]?.let { arr -> arr.jsonArray.mapNotNull { it.jsonPrimitive.content } } ?: d.liveSelection,
                perfHistory = o.arr("perf").mapNotNull { runCatching { perf(it.jsonObject) }.getOrNull() },
                terminalSafeMode = o.bool("safeMode") ?: true,
                recordIntervalMs = o["recordIntervalMs"]?.jsonPrimitive?.longOrNull ?: d.recordIntervalMs,
                recordGps = o.bool("recordGps") ?: false,
            )
        } catch (_: Exception) {
            ObdSettings()
        }
    }

    private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.dbl(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.int(k: String): Int? = (this[k] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull

    private fun car(c: CarProfile): JsonObject = buildJsonObject {
        put("id", c.id)
        put("name", c.name)
        put("fuel", c.fuel.name)
        put("disp", c.displacementLiters)
        put("ve", c.volumetricEfficiency)
        put("price", c.fuelPrice)
        put("protocol", c.protocol.name)
        put("at", c.adaptiveTiming)
        c.timeoutHex?.let { put("st", it) }
        put("al", c.allowLongMessages)
        c.isoBaud?.let { put("ib", it) }
        put("multi", c.multiPid)
        c.adapter?.let { put("adapter", adapter(it)) }
    }

    private fun car(o: JsonObject) = CarProfile(
        id = o.str("id") ?: UUID.randomUUID().toString(),
        name = o.str("name").orEmpty(),
        fuel = o.str("fuel")?.let { n -> FuelType.entries.firstOrNull { it.name == n } } ?: FuelType.GASOLINE,
        displacementLiters = o.dbl("disp") ?: 1.4,
        volumetricEfficiency = o.dbl("ve") ?: 0.85,
        fuelPrice = o.dbl("price") ?: 0.0,
        protocol = o.str("protocol")?.let { n -> ElmProtocol.entries.firstOrNull { it.name == n } } ?: ElmProtocol.AUTO,
        adaptiveTiming = o.int("at") ?: 1,
        timeoutHex = o.int("st"),
        allowLongMessages = o.bool("al") ?: false,
        isoBaud = o.int("ib"),
        multiPid = o.bool("multi") ?: true,
        adapter = (o["adapter"] as? JsonObject)?.let(::adapter),
    )

    fun adapter(a: AdapterRef): JsonObject = buildJsonObject {
        when (a) {
            is AdapterRef.Classic -> { put("t", "spp"); put("addr", a.address); put("name", a.name) }
            is AdapterRef.Ble -> { put("t", "ble"); put("addr", a.address); put("name", a.name) }
            is AdapterRef.Wifi -> { put("t", "wifi"); put("host", a.host); put("port", a.port) }
            AdapterRef.Demo -> put("t", "demo")
        }
    }

    fun adapter(o: JsonObject): AdapterRef? = when (o.str("t")) {
        "spp" -> AdapterRef.Classic(o.str("addr") ?: return null, o.str("name").orEmpty())
        "ble" -> AdapterRef.Ble(o.str("addr") ?: return null, o.str("name").orEmpty())
        "wifi" -> AdapterRef.Wifi(o.str("host") ?: return null, o.int("port") ?: 35000)
        "demo" -> AdapterRef.Demo
        else -> null
    }

    private fun pid(p: CustomPid) = buildJsonObject {
        put("id", p.id); put("name", p.name); put("short", p.shortName); put("req", p.request); put("f", p.formula)
        put("unit", p.unit); put("min", p.min); put("max", p.max); put("hdr", p.header)
    }

    private fun pid(o: JsonObject) = CustomPid(
        id = o.str("id")!!, name = o.str("name")!!, shortName = o.str("short").orEmpty(), request = o.str("req")!!,
        formula = o.str("f")!!, unit = o.str("unit").orEmpty(), min = o.dbl("min") ?: 0.0, max = o.dbl("max") ?: 100.0, header = o.str("hdr").orEmpty(),
    )

    private fun page(p: DashPage) = buildJsonObject {
        put("name", p.name)
        put("g", buildJsonArray { p.gauges.forEach { g -> add(buildJsonObject { put("id", g.channelId); put("s", g.style.name) }) } })
    }

    private fun page(o: JsonObject) = DashPage(
        o.str("name").orEmpty(),
        o.arr("g").map { e ->
            val g = e.jsonObject
            DashGauge(g.str("id")!!, g.str("s")?.let { n -> GaugeStyle.entries.firstOrNull { it.name == n } } ?: GaugeStyle.ARC)
        },
    )

    private fun perf(r: PerfResult) = buildJsonObject {
        put("k", r.test.kind.name); put("from", r.test.fromKmh); put("to", r.test.toKmh); put("ts", r.timestampMs)
        put("s", r.seconds); put("d", r.distanceM); put("v", r.endSpeedKmh); put("dt", r.sampleIntervalMs)
    }

    private fun perf(o: JsonObject) = PerfResult(
        test = PerfTest(PerfTestKind.valueOf(o.str("k")!!), o.int("from") ?: 0, o.int("to") ?: 0),
        timestampMs = (o["ts"] as JsonPrimitive).longOrNull ?: 0L,
        seconds = o.dbl("s") ?: 0.0,
        distanceM = o.dbl("d") ?: 0.0,
        endSpeedKmh = o.dbl("v") ?: 0.0,
        sampleIntervalMs = (o["dt"] as? JsonPrimitive)?.longOrNull ?: 0L,
    )
}

/** SharedPreferences-backed store; a single JSON document keeps the settings atomic. */
class ObdStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("obd_tool", Context.MODE_PRIVATE)

    fun load(): ObdSettings = ObdJson.decode(prefs.getString(KEY, null))

    fun save(settings: ObdSettings) {
        prefs.edit { putString(KEY, ObdJson.encode(settings)) }
    }

    private companion object {
        const val KEY = "settings_v1"
    }
}
