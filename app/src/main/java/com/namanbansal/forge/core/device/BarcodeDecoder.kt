package com.namanbansal.forge.core.device

import android.content.Context
import android.net.Uri
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.compositionLocalOf
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

data class ScannedCode(val raw: String, val format: String)

/** Seam over ML Kit's barcode model (Play services), with ZXing when the model is not available. Replaced by a fake in tests. */
interface BarcodeDecoder {
    /** Decodes one camera frame; always closes [image]. */
    fun decodeFrame(image: ImageProxy, onResult: (ScannedCode?) -> Unit)
    suspend fun decodeUri(context: Context, uri: Uri): ScannedCode?
    fun close()
}

class MlKitBarcodeDecoder : BarcodeDecoder {
    private val scanner: BarcodeScanner by lazy { BarcodeScanning.getClient() }

    @androidx.camera.core.ExperimentalGetImage
    override fun decodeFrame(image: ImageProxy, onResult: (ScannedCode?) -> Unit) {
        val media = image.image
        if (media == null) { image.close(); return }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { codes -> onResult(codes.firstNotNullOfOrNull(::convert)) }
            // Model missing (still downloading, or no Play services): read the luminance plane with ZXing instead.
            .addOnFailureListener { onResult(runCatching { ZxingDecode.luminance(image) }.getOrNull()) }
            .addOnCompleteListener { image.close() }
    }

    override suspend fun decodeUri(context: Context, uri: Uri): ScannedCode? = suspendCancellableCoroutine { cont ->
        try {
            val input = InputImage.fromFilePath(context, uri)
            scanner.process(input)
                .addOnSuccessListener { codes -> if (cont.isActive) cont.resume(codes.firstNotNullOfOrNull(::convert)) }
                .addOnFailureListener { if (cont.isActive) cont.resume(runCatching { ZxingDecode.uri(context, uri) }.getOrNull()) }
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    override fun close() { runCatching { scanner.close() } }

    private fun convert(b: Barcode): ScannedCode? {
        val raw = b.rawValue ?: b.rawBytes?.let { String(it, Charsets.UTF_8) } ?: return null
        return ScannedCode(raw, formatName(b.format))
    }

    private fun formatName(f: Int): String = when (f) {
        Barcode.FORMAT_QR_CODE -> "QR_CODE"; Barcode.FORMAT_EAN_13 -> "EAN_13"; Barcode.FORMAT_EAN_8 -> "EAN_8"
        Barcode.FORMAT_UPC_A -> "UPC_A"; Barcode.FORMAT_UPC_E -> "UPC_E"; Barcode.FORMAT_CODE_128 -> "CODE_128"
        Barcode.FORMAT_CODE_39 -> "CODE_39"; Barcode.FORMAT_CODE_93 -> "CODE_93"; Barcode.FORMAT_ITF -> "ITF"
        Barcode.FORMAT_DATA_MATRIX -> "DATA_MATRIX"; Barcode.FORMAT_PDF417 -> "PDF417"; Barcode.FORMAT_AZTEC -> "AZTEC"
        Barcode.FORMAT_CODABAR -> "CODABAR"; else -> "UNKNOWN"
    }
}

val LocalBarcodeDecoder = compositionLocalOf<BarcodeDecoder?> { null }

/** Offline decoding with ZXing (already bundled for QR generation). */
object ZxingDecode {
    fun uri(context: Context, uri: Uri): ScannedCode? {
        val bmp = com.namanbansal.forge.core.image.ImageIO.decode(context, uri, maxDim = 1600)
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return decode(com.google.zxing.RGBLuminanceSource(bmp.width, bmp.height, px))
    }

    fun luminance(image: ImageProxy): ScannedCode? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer.duplicate().apply { rewind() }
        val data = ByteArray(buffer.remaining()).also { buffer.get(it) }
        val w = image.width.coerceAtMost(plane.rowStride)
        val h = image.height.coerceAtMost(data.size / plane.rowStride.coerceAtLeast(1))
        if (w <= 0 || h <= 0) return null
        return decode(com.google.zxing.PlanarYUVLuminanceSource(data, plane.rowStride, h, 0, 0, w, h, false))
    }

    fun decode(source: com.google.zxing.LuminanceSource): ScannedCode? = try {
        val result = com.google.zxing.MultiFormatReader().decode(
            com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(source)),
            mapOf(com.google.zxing.DecodeHintType.TRY_HARDER to true),
        )
        ScannedCode(result.text, result.barcodeFormat.name)
    } catch (_: com.google.zxing.NotFoundException) {
        null
    }
}
