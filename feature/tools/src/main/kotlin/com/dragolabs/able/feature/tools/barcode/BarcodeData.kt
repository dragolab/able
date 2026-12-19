package com.dragolabs.able.feature.tools.barcode

import android.content.Context
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/** QR-001/QR-002 and WALLET-001: codes and loyalty cards, all stored on the device only. */

/** Every format ZXing can write, in the order offered by the generator (ZXing names, persisted). */
internal val WritableFormats = listOf(
    "QR_CODE", "AZTEC", "DATA_MATRIX", "PDF_417",
    "CODE_128", "CODE_39", "CODE_93", "CODABAR", "ITF",
    "EAN_13", "EAN_8", "UPC_A", "UPC_E",
)

/** 2D formats: the only ones that can carry structured content (Wi-Fi, contact, event…). */
internal val MatrixFormats = setOf("QR_CODE", "AZTEC", "DATA_MATRIX", "PDF_417")

/** Formats offered for loyalty cards. */
internal val CodeFormats = WritableFormats

internal fun formatLabel(format: String) = when (format) {
    "QR_CODE" -> "QR"
    "DATA_MATRIX" -> "Data Matrix"
    "PDF_417" -> "PDF417"
    "AZTEC" -> "Aztec"
    "CODABAR" -> "Codabar"
    "MAXICODE" -> "MaxiCode"
    "RSS_14" -> "GS1 DataBar"
    "RSS_EXPANDED" -> "GS1 DataBar Expanded"
    "UPC_EAN_EXTENSION" -> "UPC/EAN extension"
    else -> format.replace('_', '-')
}

/** Where an entry of the history came from. */
enum class ScanSource(val key: String) { CAMERA("camera"), IMAGE("image"), CREATED("created") }

data class ScanResult(
    val text: String,
    val format: String,
    val timeMs: Long = System.currentTimeMillis(),
    val favorite: Boolean = false,
    val source: ScanSource = ScanSource.CAMERA,
) {
    val content: ScanContent get() = BarcodeContent.parse(text, format)
}

data class WalletCard(
    val id: Long,
    val name: String,
    val code: String,
    val format: String,
    val color: Int = CardColors.first(),
    val note: String = "",
    val lastUsedMs: Long = 0,
)

/** Tile colours offered for cards (ARGB). */
internal val CardColors = listOf(
    0xFF1E88E5.toInt(), 0xFF43A047.toInt(), 0xFFE53935.toInt(), 0xFFFB8C00.toInt(),
    0xFF8E24AA.toInt(), 0xFF00897B.toInt(), 0xFFFDD835.toInt(), 0xFF6D4C41.toInt(),
    0xFF546E7A.toInt(), 0xFFD81B60.toInt(),
)

/** Encodes [code], or null when it is not valid for [format] (for example a wrong EAN length). */
internal fun encodeBarcode(code: String, format: String): BitMatrix? = runCatching {
    if (code.isEmpty()) return null
    val f = BarcodeFormat.valueOf(format)
    MultiFormatWriter().encode(code, f, 0, 0, mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.CHARACTER_SET to "UTF-8"))
}.getOrNull()

/** Reads the first barcode of an Apple Wallet `.pkpass` (a ZIP with pass.json); null if none. */
internal fun parsePkpass(context: Context, uri: Uri): WalletCard? = runCatching {
    context.contentResolver.openInputStream(uri)!!.use { raw ->
        ZipInputStream(raw).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == "pass.json" } ?: return@use null
            val o = JSONObject(zip.readBytes().decodeToString())
            val b = o.optJSONObject("barcode") ?: o.optJSONArray("barcodes")?.optJSONObject(0) ?: return@use null
            val fmt = when (b.optString("format")) {
                "PKBarcodeFormatPDF417" -> "PDF_417"
                "PKBarcodeFormatCode128" -> "CODE_128"
                "PKBarcodeFormatAztec" -> "AZTEC"
                else -> "QR_CODE"
            }
            val name = o.optString("organizationName").ifBlank { o.optString("description", "Pass") }
            val color = parseCssColor(o.optString("backgroundColor")) ?: CardColors.first()
            WalletCard(System.currentTimeMillis(), name, b.getString("message"), fmt, color, o.optString("description"))
        }
    }
}.getOrNull()

/** "rgb(r, g, b)" or "#RRGGBB" as used in pass.json. */
internal fun parseCssColor(s: String?): Int? {
    if (s.isNullOrBlank()) return null
    val t = s.trim()
    Regex("rgb\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)").find(t)?.let { m ->
        val (r, g, b) = m.destructured
        return (0xFF shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
    }
    return parseHexColor(t)
}

internal fun parseHexColor(s: String): Int? {
    val h = s.trim().removePrefix("#")
    if (h.length != 6 && h.length != 8) return null
    val v = h.toLongOrNull(16) ?: return null
    return if (h.length == 6) (0xFF000000 or v).toInt() else v.toInt()
}

internal fun hexOf(color: Int) = "#%06X".format(color and 0xFFFFFF)

/** Scanner preferences (beep, vibration, continuous scan). */
internal data class ScannerPrefs(val beep: Boolean = false, val vibrate: Boolean = true, val continuous: Boolean = false)

/** SharedPreferences store for cards and scan history (local only, never synced). */
internal class BarcodeStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("able_barcode", Context.MODE_PRIVATE)

    init {
        // 0.12.0 kept cards in their own tool ("able_wallet", same JSON) and the scan history as
        // plain strings under "h": move both once.
        if (!prefs.contains("cards")) {
            val old = context.applicationContext.getSharedPreferences("able_wallet", Context.MODE_PRIVATE)
            prefs.edit().putString("cards", old.getString("cards", "[]")).apply()
            old.edit().clear().apply()
        }
        if (!prefs.contains("history") && prefs.contains("h")) {
            val old = runCatching { JSONArray(prefs.getString("h", "[]")) }.getOrNull()
            val list = (0 until (old?.length() ?: 0)).mapNotNull { old?.optString(it)?.takeIf(String::isNotEmpty) }
            saveHistory(list.map { ScanResult(it, "QR_CODE", timeMs = 0) })
            prefs.edit().remove("h").apply()
        }
    }

    fun cards(): List<WalletCard> = runCatching {
        val arr = JSONArray(prefs.getString("cards", "[]"))
        (0 until arr.length()).map {
            arr.getJSONObject(it).let { o ->
                WalletCard(
                    o.getLong("id"), o.getString("name"), o.getString("code"), o.getString("format"),
                    if (o.has("color")) o.getInt("color") else CardColors[(o.getLong("id") % CardColors.size).toInt()],
                    o.optString("note"), o.optLong("used"),
                )
            }
        }
    }.getOrDefault(emptyList())

    fun saveCards(cards: List<WalletCard>) {
        val arr = JSONArray()
        cards.forEach {
            arr.put(
                JSONObject().put("id", it.id).put("name", it.name).put("code", it.code).put("format", it.format)
                    .put("color", it.color).put("note", it.note).put("used", it.lastUsedMs),
            )
        }
        prefs.edit().putString("cards", arr.toString()).apply()
    }

    fun history(): List<ScanResult> = runCatching {
        val arr = JSONArray(prefs.getString("history", "[]"))
        (0 until arr.length()).map {
            arr.getJSONObject(it).let { o ->
                ScanResult(
                    o.getString("t"), o.optString("f", "QR_CODE"), o.optLong("ts"), o.optBoolean("fav"),
                    ScanSource.entries.firstOrNull { s -> s.key == o.optString("src") } ?: ScanSource.CAMERA,
                )
            }
        }
    }.getOrDefault(emptyList())

    /** Keeps every favourite and the most recent [MAX_HISTORY] other entries. */
    fun saveHistory(list: List<ScanResult>) {
        var others = 0
        val kept = list.filter { it.favorite || others++ < MAX_HISTORY }
        val arr = JSONArray()
        kept.forEach { arr.put(JSONObject().put("t", it.text).put("f", it.format).put("ts", it.timeMs).put("fav", it.favorite).put("src", it.source.key)) }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun scannerPrefs() = ScannerPrefs(prefs.getBoolean("beep", false), prefs.getBoolean("vibrate", true), prefs.getBoolean("continuous", false))

    fun saveScannerPrefs(p: ScannerPrefs) =
        prefs.edit().putBoolean("beep", p.beep).putBoolean("vibrate", p.vibrate).putBoolean("continuous", p.continuous).apply()

    private companion object {
        const val MAX_HISTORY = 500
    }
}
