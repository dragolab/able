package com.dragolabs.able.feature.tools.barcode

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.dragolabs.able.core.designsystem.theme.AbleSpacing
import com.dragolabs.able.feature.tools.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.Result
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

/** Every format ZXing can read (QR-001). */
private val ReadFormats = listOf(
    BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417, BarcodeFormat.MAXICODE,
    BarcodeFormat.EAN_8, BarcodeFormat.EAN_13, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E, BarcodeFormat.UPC_EAN_EXTENSION,
    BarcodeFormat.CODE_39, BarcodeFormat.CODE_93, BarcodeFormat.CODE_128, BarcodeFormat.CODABAR, BarcodeFormat.ITF,
    BarcodeFormat.RSS_14, BarcodeFormat.RSS_EXPANDED,
)

private fun reader(tryHarder: Boolean) = MultiFormatReader().apply {
    setHints(
        buildMap {
            put(DecodeHintType.POSSIBLE_FORMATS, ReadFormats)
            put(DecodeHintType.CHARACTER_SET, "UTF-8")
            if (tryHarder) put(DecodeHintType.TRY_HARDER, true)
        },
    )
}

private fun MultiFormatReader.tryDecode(source: LuminanceSource): Result? {
    val r = runCatching { decodeWithState(BinaryBitmap(HybridBinarizer(source))) }.getOrNull()
        // Light-on-dark codes: try the inverted image too.
        ?: runCatching { decodeWithState(BinaryBitmap(HybridBinarizer(source.invert()))) }.getOrNull()
    reset()
    return r
}

/** Decodes a picked image, also rotated by 90° (1D codes are read only horizontally). */
internal fun decodeImage(context: Context, uri: Uri): ScanResult? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)!!.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    decodeBitmap(bmp)
}.getOrNull()

internal fun decodeBitmap(bmp: Bitmap): ScanResult? {
    val r = reader(tryHarder = true)
    fun src(b: Bitmap): LuminanceSource {
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        return RGBLuminanceSource(b.width, b.height, px)
    }
    val res = r.tryDecode(src(bmp)) ?: r.tryDecode(src(rotate(bmp)))
    return res?.let { ScanResult(it.text, it.barcodeFormat.name, source = ScanSource.IMAGE) }
}

private fun rotate(b: Bitmap): Bitmap =
    Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(90f) }, true)

/** Rotates a Y plane by 90° so vertical 1D codes in a landscape sensor frame read too. */
private fun rotateY(data: ByteArray, stride: Int, width: Int, height: Int): ByteArray {
    val out = ByteArray(width * height)
    for (y in 0 until height) for (x in 0 until width) out[x * height + (height - 1 - y)] = data[y * stride + x]
    return out
}

/** Feedback when a code is read, as chosen in the scanner settings. */
internal class ScanFeedback(private val context: Context) {
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull()

    fun play(prefs: ScannerPrefs) {
        if (prefs.beep) tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        if (prefs.vibrate) {
            context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
        }
    }

    fun release() = tone?.release()
}

/**
 * Camera preview with live decoding. Pinch to zoom, tap to focus, torch button. [onResult] is
 * called on the main thread; with [continuous] the camera keeps running and the same code is
 * reported again only after 2 seconds.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
internal fun CameraScanner(continuous: Boolean, onResult: (ScanResult) -> Unit, modifier: Modifier = Modifier) {
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val decoder = remember { reader(tryHarder = false) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    val emit by rememberUpdatedState(onResult)
    val keepGoing by rememberUpdatedState(continuous)
    DisposableEffect(Unit) { onDispose { provider?.unbindAll(); executor.shutdown() } }
    val frameColor = MaterialTheme.colorScheme.primary
    Box(modifier.fillMaxWidth().height(300.dp).clip(MaterialTheme.shapes.large)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).also { view ->
                    var last: String? = null
                    var lastAt = 0L
                    var stopped = false
                    var frame = 0
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        val p = future.get().also { provider = it }
                        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                        val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(executor) { image ->
                            try {
                                if (stopped) return@setAnalyzer
                                val plane = image.planes[0]
                                val bytes = ByteArray(plane.buffer.remaining()).also { plane.buffer.get(it) }
                                val stride = plane.rowStride
                                // Alternate frames: as captured, and rotated for vertical 1D codes.
                                val source = if (frame++ % 2 == 0) {
                                    PlanarYUVLuminanceSource(bytes, stride, image.height, 0, 0, image.width, image.height, false)
                                } else {
                                    PlanarYUVLuminanceSource(rotateY(bytes, stride, image.width, image.height), image.height, image.width, 0, 0, image.height, image.width, false)
                                }
                                val r = decoder.tryDecode(source) ?: return@setAnalyzer
                                val now = System.currentTimeMillis()
                                if (r.text == last && now - lastAt < 2000) return@setAnalyzer
                                last = r.text
                                lastAt = now
                                if (!keepGoing) stopped = true
                                ContextCompat.getMainExecutor(ctx).execute { emit(ScanResult(r.text, r.barcodeFormat.name, source = ScanSource.CAMERA)) }
                            } finally {
                                image.close()
                            }
                        }
                        runCatching {
                            p.unbindAll()
                            camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                        }
                    }, ContextCompat.getMainExecutor(ctx))

                    val scale = ScaleGestureDetector(
                        ctx,
                        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(d: ScaleGestureDetector): Boolean {
                                val cam = camera ?: return false
                                val z = cam.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                                cam.cameraControl.setZoomRatio(z * d.scaleFactor)
                                return true
                            }
                        },
                    )
                    val tap = GestureDetector(
                        ctx,
                        object : GestureDetector.SimpleOnGestureListener() {
                            override fun onSingleTapUp(e: MotionEvent): Boolean {
                                val point = view.meteringPointFactory.createPoint(e.x, e.y)
                                camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).build())
                                return true
                            }
                        },
                    )
                    view.setOnTouchListener { _, e -> scale.onTouchEvent(e); tap.onTouchEvent(e); true }
                }
            },
        )
        // Viewfinder guide.
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width * 0.7f
            val h = size.height * 0.6f
            drawRoundRect(
                color = frameColor,
                topLeft = Offset((size.width - w) / 2, (size.height - h) / 2),
                size = Size(w, h),
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(width = 5f),
            )
        }
        if (camera?.cameraInfo?.hasFlashUnit() == true) {
            FilledTonalIconButton(
                onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) },
                modifier = Modifier.align(Alignment.TopEnd).padding(AbleSpacing.sm),
            ) {
                Icon(
                    if (torch) Icons.Rounded.FlashlightOff else Icons.Rounded.FlashlightOn,
                    contentDescription = stringResource(if (torch) R.string.barcode_torch_off else R.string.barcode_torch_on),
                )
            }
        }
    }
}
