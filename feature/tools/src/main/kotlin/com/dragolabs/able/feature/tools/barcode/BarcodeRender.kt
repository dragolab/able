package com.dragolabs.able.feature.tools.barcode

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import kotlin.math.max
import kotlin.math.pow

/** QR-002 generator styling. All drawing is local (android.graphics), nothing is downloaded. */
enum class ModuleStyle { SQUARE, ROUNDED, DOTS }

enum class FinderStyle { SQUARE, ROUNDED, CIRCLE }

data class CodeStyle(
    val foreground: Int = 0xFF000000.toInt(),
    val background: Int = 0xFFFFFFFF.toInt(),
    val errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.M,
    val marginModules: Int = 4,
    val modules: ModuleStyle = ModuleStyle.SQUARE,
    val finder: FinderStyle = FinderStyle.SQUARE,
    val logo: Boolean = false,
    /** For 1D codes: print the content under the bars. */
    val humanReadable: Boolean = true,
)

/** WCAG relative-luminance contrast ratio (1..21). */
internal fun contrastRatio(a: Int, b: Int): Double {
    fun lum(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(c shr 16 and 255) + 0.7152 * ch(c shr 8 and 255) + 0.0722 * ch(c and 255)
    }
    val la = lum(a)
    val lb = lum(b)
    return (max(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
}

internal fun isLight(c: Int): Boolean = contrastRatio(c, 0xFF000000.toInt()) > contrastRatio(c, 0xFFFFFFFF.toInt())

/** Width:height of the rendered code (square for QR, Aztec, Data Matrix). */
internal fun aspectOf(format: String): Float = when (format) {
    "QR_CODE", "AZTEC", "DATA_MATRIX" -> 1f
    "PDF_417" -> 3f
    else -> 2f
}

/**
 * Renders [content] as [format] at [sizePx] wide with [style], or null when the content is not
 * valid for the format. QR codes are drawn module by module so they can be styled; other formats
 * use ZXing's matrix with the chosen colours.
 */
internal fun renderCode(content: String, format: String, sizePx: Int, style: CodeStyle = CodeStyle()): Bitmap? {
    if (content.isEmpty()) return null
    return if (format == "QR_CODE") renderQr(content, sizePx, style) else renderMatrix(content, format, sizePx, style)
}

private fun renderQr(content: String, sizePx: Int, style: CodeStyle): Bitmap? {
    val ec = if (style.logo) ErrorCorrectionLevel.H else style.errorCorrection
    val qr = runCatching { Encoder.encode(content, ec, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")) }.getOrNull() ?: return null
    val m: ByteMatrix = qr.matrix
    val n = m.width
    val total = n + style.marginModules * 2
    val cell = sizePx.toFloat() / total
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(style.background)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.foreground }
    val off = style.marginModules * cell

    // Logo area (centre, ~22 % of the code): modules there are left out; H correction recovers them.
    val logoModules = if (style.logo) ((n * 0.22f).toInt() or 1).coerceAtLeast(5) else 0
    val logoStart = (n - logoModules) / 2
    fun inLogo(x: Int, y: Int) = style.logo && x in logoStart until logoStart + logoModules && y in logoStart until logoStart + logoModules
    fun inFinder(x: Int, y: Int) = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)

    for (y in 0 until n) for (x in 0 until n) {
        if (m.get(x, y).toInt() != 1 || inFinder(x, y) || inLogo(x, y)) continue
        val l = off + x * cell
        val t = off + y * cell
        when (style.modules) {
            ModuleStyle.SQUARE -> c.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, paint)
            ModuleStyle.ROUNDED -> c.drawRoundRect(RectF(l, t, l + cell, t + cell), cell * 0.35f, cell * 0.35f, paint)
            ModuleStyle.DOTS -> c.drawCircle(l + cell / 2, t + cell / 2, cell * 0.45f, paint)
        }
    }
    listOf(0 to 0, n - 7 to 0, 0 to n - 7).forEach { (fx, fy) -> drawFinder(c, off + fx * cell, off + fy * cell, cell, style, paint) }
    if (style.logo) {
        val l = off + logoStart * cell
        val size = logoModules * cell
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.background }
        c.drawRoundRect(RectF(l, l, l + size, l + size), size * 0.22f, size * 0.22f, bg)
        drawAbleMark(c, RectF(l + size * 0.15f, l + size * 0.15f, l + size * 0.85f, l + size * 0.85f), style.foreground)
    }
    return bmp
}

private fun drawFinder(c: Canvas, x: Float, y: Float, cell: Float, style: CodeStyle, paint: Paint) {
    val outer = RectF(x, y, x + 7 * cell, y + 7 * cell)
    val hole = RectF(x + cell, y + cell, x + 6 * cell, y + 6 * cell)
    val eye = RectF(x + 2 * cell, y + 2 * cell, x + 5 * cell, y + 5 * cell)
    val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
    when (style.finder) {
        FinderStyle.SQUARE -> {
            path.addRect(outer, Path.Direction.CW); path.addRect(hole, Path.Direction.CW)
            c.drawPath(path, paint); c.drawRect(eye, paint)
        }
        FinderStyle.ROUNDED -> {
            path.addRoundRect(outer, cell * 2f, cell * 2f, Path.Direction.CW)
            path.addRoundRect(hole, cell * 1.3f, cell * 1.3f, Path.Direction.CW)
            c.drawPath(path, paint); c.drawRoundRect(eye, cell, cell, paint)
        }
        FinderStyle.CIRCLE -> {
            path.addOval(outer, Path.Direction.CW); path.addOval(hole, Path.Direction.CW)
            c.drawPath(path, paint); c.drawOval(eye, paint)
        }
    }
}

/** The Able "Pulse" mark (ring + stem, BRAND-001) drawn in [box]. */
internal fun drawAbleMark(c: Canvas, box: RectF, color: Int) {
    val s = box.width() / 24f
    val ox = box.left
    val oy = box.top
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = 3.7f * s }
    c.drawCircle(ox + 10.84f * s, oy + 12.23f * s, 6.98f * s, p)
    p.style = Paint.Style.FILL
    c.drawRoundRect(RectF(ox + 18.28f * s, oy + 2.93f * s, ox + 22f * s, oy + 20.6f * s), 1.86f * s, 1.86f * s, p)
}

private fun renderMatrix(content: String, format: String, sizePx: Int, style: CodeStyle): Bitmap? {
    val m = encodeBarcode(content, format) ?: return null
    val oneD = format !in MatrixFormats
    val margin = style.marginModules
    val cols = m.width + margin * 2
    val cell = sizePx.toFloat() / cols
    val textPx = if (oneD && style.humanReadable) sizePx * 0.07f else 0f
    val barsH = if (oneD) sizePx / aspectOf(format) else m.height * cell
    val height = (barsH + margin * cell * 2 + textPx * 1.4f).toInt().coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(sizePx, height, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(style.background)
    val paint = Paint().apply { color = style.foreground }
    val top = margin * cell
    if (oneD) {
        for (x in 0 until m.width) if (m.get(x, 0)) c.drawRect(margin * cell + x * cell, top, margin * cell + (x + 1) * cell + 0.5f, top + barsH, paint)
        if (textPx > 0) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = style.foreground; textSize = textPx; textAlign = Paint.Align.CENTER; typeface = Typeface.MONOSPACE
            }
            c.drawText(content, sizePx / 2f, top + barsH + textPx * 1.1f, tp)
        }
    } else {
        for (y in 0 until m.height) for (x in 0 until m.width) {
            if (m.get(x, y)) c.drawRect(margin * cell + x * cell, top + y * cell, margin * cell + (x + 1) * cell + 0.5f, top + (y + 1) * cell + 0.5f, paint)
        }
    }
    return bmp
}

/** Why [content] does not fit [format], for the generator's hint; null when nothing specific applies. */
internal fun formatRule(format: String): FormatRule? = when (format) {
    "EAN_13" -> FormatRule.EAN13
    "EAN_8" -> FormatRule.EAN8
    "UPC_A" -> FormatRule.UPCA
    "UPC_E" -> FormatRule.UPCE
    "ITF" -> FormatRule.ITF
    "CODABAR" -> FormatRule.CODABAR
    "CODE_39", "CODE_93" -> FormatRule.CODE39
    "CODE_128" -> FormatRule.ASCII
    else -> null
}

enum class FormatRule { EAN13, EAN8, UPCA, UPCE, ITF, CODABAR, CODE39, ASCII }
