package com.namanbansal.forge.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.namanbansal.forge.core.image.ImageIO
import com.namanbansal.forge.core.pdf.PageRasterizers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** A preview of a file: the picture (first page / photo / video frame) and the one or two facts shown beside it. */
data class FileThumb(
    val bitmap: Bitmap?,
    val pages: Int? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
) {
    /** "46 pages", "4000 × 3000", "1:12 · 1080p"; null when nothing is known. */
    fun facts(kind: FileKind): String? = when (kind) {
        FileKind.PDF -> pages?.let { if (it == 1) "1 page" else "$it pages" }
        FileKind.IMAGE -> if (width > 0 && height > 0) "$width × $height" else null
        FileKind.VIDEO -> listOfNotNull(clock(durationMs), if (width > 0 && height > 0) "${minOf(width, height)}p" else null).joinToString(" · ").ifEmpty { null }
        FileKind.AUDIO -> clock(durationMs)
        else -> null
    }

    private fun clock(ms: Long): String? = if (ms <= 0) null else (ms / 1000).let { s ->
        if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}

/**
 * Real previews for Recent, the file sheet and results. Small bitmaps held in a byte-bounded LRU; everything is loaded
 * off the main thread, two at a time, and any failure (gone, encrypted, corrupt, too big) just means "no picture".
 */
object FileThumbs {
    private const val MAX_PDF_BYTES = 80L * 1024 * 1024
    const val DEFAULT_PX = 240

    private val gate = Semaphore(2)
    private val cache = object : LruCache<String, FileThumb>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: FileThumb) = value.bitmap?.allocationByteCount ?: 64
    }

    private fun key(uri: Uri, size: Long, px: Int) = "$uri|$size|$px"

    fun peek(uri: Uri, size: Long, px: Int = DEFAULT_PX): FileThumb? = cache.get(key(uri, size, px))

    fun clear() = cache.evictAll()

    suspend fun load(context: Context, uri: Uri, kind: FileKind, size: Long, px: Int = DEFAULT_PX): FileThumb {
        val k = key(uri, size, px)
        cache.get(k)?.let { return it }
        return gate.withPermit {
            cache.get(k) ?: withContext(Dispatchers.IO) {
                val t = try {
                    when (kind) {
                        FileKind.PDF -> pdf(context, uri, size, px)
                        FileKind.IMAGE -> image(context, uri, px)
                        FileKind.VIDEO, FileKind.AUDIO -> media(context, uri, px, kind)
                        else -> FileThumb(null)
                    }
                } catch (_: Exception) {
                    FileThumb(null)
                } catch (_: OutOfMemoryError) {
                    cache.evictAll(); FileThumb(null)
                }
                cache.put(k, t)
                t
            }
        }
    }

    private fun pdf(context: Context, uri: Uri, size: Long, px: Int): FileThumb {
        if (size > MAX_PDF_BYTES) return FileThumb(null)
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        val name = MessageDigest.getInstance("SHA-1").digest(uri.toString().toByteArray()).joinToString("") { "%02x".format(it) }
        val png = File(dir, "$name-$size-$px.png")
        val meta = File(dir, "$name-$size-$px.txt")
        if (png.exists() && meta.exists()) BitmapFactory.decodeFile(png.path)?.let { return FileThumb(it, pages = meta.readText().toIntOrNull()) }
        val direct = uri.path?.takeIf { uri.scheme == "file" }?.let(::File)
        val source = direct ?: File.createTempFile("thumb", ".pdf", dir).also { tmp ->
            context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        }
        try {
            PageRasterizers.factory(source).use { r ->
                val (w, h) = r.pageSize(0) ?: return FileThumb(null, pages = r.pageCount)
                val s = px.toFloat() / maxOf(w, h).coerceAtLeast(1)
                val bmp = Bitmap.createBitmap((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                r.render(0, bmp)
                runCatching { png.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }; meta.writeText(r.pageCount.toString()) }
                return FileThumb(bmp, pages = r.pageCount)
            }
        } finally {
            if (direct == null) source.delete()
        }
    }

    private fun image(context: Context, uri: Uri, px: Int): FileThumb {
        val info = ImageIO.info(context, uri)
        val bmp = ImageIO.decode(context, uri, maxDim = px)
        return FileThumb(bmp, width = info.width, height = info.height)
    }

    private fun media(context: Context, uri: Uri, px: Int, kind: FileKind): FileThumb {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun meta(key: Int) = r.extractMetadata(key)?.toLongOrNull() ?: 0L
            val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
            if (kind == FileKind.AUDIO) return FileThumb(null, durationMs = duration)
            val frame = r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, px, px)
            val w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
            val h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
            return FileThumb(frame, width = w, height = h, durationMs = duration)
        } finally {
            r.release()
        }
    }
}
