package com.namanbansal.forge.core.pdf.codec

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File

/** Loads libforgepdf (qpdf + MozJPEG). Devices without it (non-arm64) use the Java fallbacks. */
object NativePdf {
    // Unit tests run on the host JVM and pass the path of a host build of the same sources.
    val available: Boolean by lazy { load(System.getProperty("forge.nativepdf")) }

    /** False, never a crash, when the library is missing or won't load (UnsatisfiedLinkError). */
    internal fun load(path: String?): Boolean = runCatching { if (path != null) System.load(path) else System.loadLibrary("forgepdf") }.isSuccess
}

/** Lossless structural optimisation with qpdf: object streams, level-9 Flate, unused resources, linearisation. */
object QpdfOptimizer {
    /** Rewrites [inPath] to [outPath]. Keeps the input's encryption ([password] opens it). Returns false without the native library. */
    fun optimize(inPath: String, outPath: String, linearize: Boolean, password: String = ""): Boolean {
        if (!NativePdf.available) return false
        nativeOptimize(inPath, outPath, linearize, password)
        return File(outPath).length() > 0
    }

    private external fun nativeOptimize(inPath: String, outPath: String, linearize: Boolean, password: String)
}

/** JPEG encoding: MozJPEG (progressive, trellis; real one-channel gray) with Android's encoder as fallback. */
object MozJpeg {
    fun encode(bitmap: Bitmap, quality: Int, gray: Boolean): ByteArray {
        val q = quality.coerceIn(5, 100)
        if (NativePdf.available) {
            val px = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            nativeEncode(px, bitmap.width, bitmap.height, q, gray)?.let { return it }
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()
    }

    private external fun nativeEncode(pixels: IntArray, width: Int, height: Int, quality: Int, gray: Boolean): ByteArray?
}
