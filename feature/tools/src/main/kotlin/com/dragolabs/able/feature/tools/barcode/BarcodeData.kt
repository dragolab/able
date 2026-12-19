package com.dragolabs.able.feature.tools.barcode

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.MultiFormatWriter
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/** QR-001/QR-002 and WALLET-001: codes and loyalty cards, all stored on the device only. */

/** Formats offered when creating a code or a card (ZXing names, persisted). */
internal val CodeFormats = listOf("QR_CODE", "CODE_128", "EAN_13", "PDF_417", "DATA_MATRIX")

internal fun formatLabel(format: String) = when (format) {
    "QR_CODE" -> "QR"
    "DATA_MATRIX" -> "Data Matrix"
    "PDF_417" -> "PDF417"
    else -> format.replace('_', '-')
}

internal enum class ScanKind { URL, WIFI, GEO, EMAIL, PHONE, TEXT }

internal fun classify(text: String): ScanKind = when {
    text.startsWith("http://", true) || text.startsWith("https://", true) -> ScanKind.URL
    text.startsWith("WIFI:", true) -> ScanKind.WIFI
    text.startsWith("geo:", true) -> ScanKind.GEO
    text.startsWith("mailto:", true) -> ScanKind.EMAIL
    text.startsWith("tel:", true) -> ScanKind.PHONE
    else -> ScanKind.TEXT
}

data class ScanResult(val text: String, val format: String)

data class WalletCard(val id: Long, val name: String, val code: String, val format: String)

/** Encodes [code], or null when it is not valid for [format] (for example a wrong EAN length). */
internal fun encodeBarcode(code: String, format: String): BitMatrix? = runCatching {
    val f = BarcodeFormat.valueOf(format)
    val square = f == BarcodeFormat.QR_CODE || f == BarcodeFormat.DATA_MATRIX
    MultiFormatWriter().encode(code, f, if (square) 0 else 600, 0, mapOf(EncodeHintType.MARGIN to 1))
}.getOrNull()

/** The code as a white-background bitmap, for sharing. */
internal fun BitMatrix.toBitmap(scale: Int = 8): Bitmap {
    val bmp = Bitmap.createBitmap(width * scale, height * scale, Bitmap.Config.ARGB_8888)
    for (y in 0 until bmp.height) for (x in 0 until bmp.width) {
        bmp.setPixel(x, y, if (get(x / scale, y / scale)) Color.BLACK else Color.WHITE)
    }
    return bmp
}

internal fun decodeImage(context: Context, uri: Uri): ScanResult? = runCatching {
    val bmp = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }
    val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
    val r = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
        .decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px))))
    ScanResult(r.text, r.barcodeFormat.name)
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
                else -> "QR_CODE"
            }
            val name = o.optString("organizationName").ifBlank { o.optString("description", "Pass") }
            WalletCard(System.currentTimeMillis(), name, b.getString("message"), fmt)
        }
    }
}.getOrNull()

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
            saveHistory(list.map { ScanResult(it, "QR_CODE") })
            prefs.edit().remove("h").apply()
        }
    }

    fun cards(): List<WalletCard> = runCatching {
        val arr = JSONArray(prefs.getString("cards", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> WalletCard(o.getLong("id"), o.getString("name"), o.getString("code"), o.getString("format")) } }
    }.getOrDefault(emptyList())

    fun saveCards(cards: List<WalletCard>) {
        val arr = JSONArray()
        cards.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("code", it.code).put("format", it.format)) }
        prefs.edit().putString("cards", arr.toString()).apply()
    }

    fun history(): List<ScanResult> = runCatching {
        val arr = JSONArray(prefs.getString("history", "[]"))
        (0 until arr.length()).map { arr.getJSONObject(it).let { o -> ScanResult(o.getString("t"), o.optString("f", "QR_CODE")) } }
    }.getOrDefault(emptyList())

    fun saveHistory(list: List<ScanResult>) {
        val arr = JSONArray()
        list.take(30).forEach { arr.put(JSONObject().put("t", it.text).put("f", it.format)) }
        prefs.edit().putString("history", arr.toString()).apply()
    }
}
