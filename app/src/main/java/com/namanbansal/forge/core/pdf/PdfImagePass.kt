package com.namanbansal.forge.core.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.namanbansal.forge.core.pdf.codec.MozJpeg
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.DrawObject
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.contentstream.operator.state.Concatenate
import com.tom_roush.pdfbox.contentstream.operator.state.Restore
import com.tom_roush.pdfbox.contentstream.operator.state.Save
import com.tom_roush.pdfbox.contentstream.operator.state.SetGraphicsStateParameters
import com.tom_roush.pdfbox.contentstream.operator.state.SetMatrix
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.util.IdentityHashMap

/**
 * How a pass over the document's pictures behaves. [targetDpi] null = no resampling. With [ssim] set, the JPEG quality is
 * searched per picture between [minQuality] and [quality] for the smallest file that still looks like the original;
 * without it [quality] is used as is.
 */
class ImageOptions(
    val targetDpi: Int? = null,
    val quality: Int = 75,
    val gray: Boolean = false,
    /** Keep the original picture unless the new one is clearly smaller (Compress). Grayscale must replace regardless. */
    val onlyIfSmaller: Boolean = true,
    /** Also turn lossless (Flate) photos into JPEG, not only downsample. */
    val reencodeLossless: Boolean = true,
    val ssim: Double? = null,
    val minQuality: Int = quality,
)

/** What a pass did, for the result detail. */
class ImageStats {
    var images = 0; var recompressed = 0; var skipped = 0; var deduped = 0
    var bytesBefore = 0L; var bytesAfter = 0L
}

/** One picture of the document: its stream and the largest size (PDF points) it is painted at. */
class DocImage(val stream: COSStream, val widthPt: Float, val heightPt: Float, val resources: PDResources?)

/** Finds how big (in points) each picture is painted, by running content streams through PDFBox's engine. */
private class PlacementScanner : PDFStreamEngine() {
    val found = IdentityHashMap<COSStream, FloatArray>()

    init {
        addOperator(Concatenate()); addOperator(DrawObject()); addOperator(SetGraphicsStateParameters())
        addOperator(Save()); addOperator(Restore()); addOperator(SetMatrix())
    }

    override fun processOperator(operator: Operator, operands: List<COSBase>) {
        if (operator.name == "Do" && operands.isNotEmpty() && operands[0] is COSName) {
            val xo = runCatching { resources.getXObject(operands[0] as COSName) }.getOrNull()
            if (xo is PDImageXObject) {
                val m = graphicsState.currentTransformationMatrix
                val w = m.scalingFactorX; val h = m.scalingFactorY
                val p = found.getOrPut(xo.cosObject) { floatArrayOf(0f, 0f) }
                if (w * h > p[0] * p[1]) { p[0] = w; p[1] = h }
                return
            }
        }
        super.processOperator(operator, operands)
    }

    fun scan(page: PDPage) {
        runCatching { processPage(page) }
        // Pictures inside annotation appearances (stamps, signatures) are placed by the annotation's rectangle.
        runCatching { for (a in page.annotations) runCatching { showAnnotation(a) } }
    }
}

/**
 * Re-encodes, downsamples and grays the pictures of a document, wherever they are used (pages, forms, patterns,
 * annotation appearances). A picture is only replaced when the result is clearly smaller and still looks the same.
 */
object PdfImagePass {

    private val GRAY_FILTER get() = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0.299f, 0.587f, 0.114f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )))
    }

    private val SMASK = COSName.SMASK
    private val MASK = COSName.MASK

    /** Every picture of the document (soft masks and stencil masks of other pictures are not listed). */
    fun images(doc: PDDocument, pages: Set<Int>? = null, withPlacement: Boolean = true): List<DocImage> {
        val images = LinkedHashMap<Int, COSStream>() // identity-ordered by discovery
        val seen = IdentityHashMap<COSBase, Boolean>()
        val masks = IdentityHashMap<COSStream, Boolean>()
        val owners = IdentityHashMap<COSStream, PDResources>()
        val roots = if (pages == null) listOf<COSBase>(doc.document.trailer)
        else pages.mapNotNull { i -> doc.pages.elementAtOrNull(i)?.cosObject }
        var order = 0
        CosWalker.walk(roots, seen, skipKeys = if (pages == null) emptySet() else setOf(COSName.PARENT, COSName.P)) { node ->
            if (node is COSStream && node.getCOSName(COSName.SUBTYPE) == COSName.IMAGE) {
                images[order++] = node
                (node.getDictionaryObject(SMASK) as? COSStream)?.let { masks[it] = true }
                (node.getDictionaryObject(MASK) as? COSStream)?.let { masks[it] = true }
            }
            if (node is COSDictionary) {
                val res = node.getDictionaryObject(COSName.RESOURCES) as? COSDictionary
                val xo = res?.getDictionaryObject(COSName.XOBJECT) as? COSDictionary
                if (xo != null) for (k in xo.keySet()) (xo.getDictionaryObject(k) as? COSStream)?.let { owners.getOrPut(it) { PDResources(res) } }
            }
        }
        val scanner = PlacementScanner()
        var maxW = 0f; var maxH = 0f
        for ((i, page) in doc.pages.withIndex()) {
            if (pages != null && i !in pages) continue
            val box = page.cropBox
            maxW = maxOf(maxW, box.width); maxH = maxOf(maxH, box.height)
            if (withPlacement) scanner.scan(page)
        }
        // A picture whose placement is unknown is assumed to cover the largest page: the cautious bound.
        return images.values.filterNot { masks.containsKey(it) }.map {
            val p = scanner.found[it]
            if (p != null && p[0] >= 1f && p[1] >= 1f) DocImage(it, p[0], p[1], owners[it]) else DocImage(it, maxW, maxH, owners[it])
        }
    }

    private fun scaleFor(w: Int, h: Int, img: DocImage, opts: ImageOptions): Float {
        val target = opts.targetDpi ?: return 1f
        if (img.widthPt < 1f || img.heightPt < 1f) return 1f
        val dpi = minOf(w / (img.widthPt / 72f), h / (img.heightPt / 72f))
        if (dpi <= target * 1.15f) return 1f // already about at the target
        return (target / dpi).coerceIn(0.02f, 1f)
    }

    /** The colour space as something [ImageDecoder] can read; null for CMYK, Separation, Lab and other print spaces. */
    private fun space(cs: COSBase?, res: PDResources?, depth: Int = 0): ImageDecoder.Space? = runCatching {
        var base: COSBase? = cs
        if (base is COSName && base.name !in DEVICE_SPACES && res != null) {
            base = (res.cosObject.getDictionaryObject(COSName.COLORSPACE) as? COSDictionary)?.getDictionaryObject(base) ?: base
        }
        when {
            base is COSName -> when (base.name) { "DeviceGray", "CalGray", "G" -> ImageDecoder.Space(1); "DeviceRGB", "CalRGB", "RGB" -> ImageDecoder.Space(3); else -> null }
            base is COSArray -> when ((base.getObject(0) as? COSName)?.name) {
                "CalGray" -> ImageDecoder.Space(1)
                "CalRGB" -> ImageDecoder.Space(3)
                "ICCBased" -> ((base.getObject(1) as? COSStream)?.getInt(COSName.N) ?: 0).takeIf { it == 1 || it == 3 }?.let { ImageDecoder.Space(it) }
                "Indexed" -> if (depth > 0) null else space(base.getObject(1), res, depth + 1)?.let { indexedSpace(base, it.components) }
                else -> null
            }
            else -> null
        }
    }.getOrNull()

    private fun indexedSpace(cs: COSArray, comps: Int): ImageDecoder.Space? {
        val hival = (cs.getObject(2) as COSNumber).intValue()
        val lut = when (val l = cs.getObject(3)) {
            is COSString -> l.bytes
            is COSStream -> l.createInputStream().use { it.readBytes() }
            else -> return null
        }
        val n = minOf(hival + 1, lut.size / comps)
        if (n <= 0) return null
        fun at(i: Int) = lut[i].toInt() and 255
        val palette = IntArray(n) { i -> if (comps == 1) -0x1000000 or (at(i) * 0x010101) else -0x1000000 or (at(3 * i) shl 16) or (at(3 * i + 1) shl 8) or at(3 * i + 2) }
        return ImageDecoder.Space(3, palette)
    }

    private val DEVICE_SPACES = setOf("DeviceGray", "DeviceRGB", "DeviceCMYK", "G", "RGB")

    /** The pixels of [image] (without its mask), at least [width] x [height] for reduced JPEG decoding; null if unsupported. */
    fun bitmap(image: DocImage, width: Int, height: Int): Bitmap? =
        space(image.stream.getDictionaryObject(COSName.COLORSPACE), image.resources)?.let { ImageDecoder.decode(image.stream, it, width, height) }

    private fun isDct(s: COSStream): Boolean {
        val f = s.filters
        return f == COSName.DCT_DECODE || (f is COSArray && f.size() == 1 && f.getObject(0) == COSName.DCT_DECODE)
    }

    /** Raw bytes of an image plus its soft mask: what it costs in the file. */
    fun cost(s: COSStream): Long = s.length + ((s.getDictionaryObject(SMASK) as? COSStream)?.length ?: 0L)

    /**
     * The replacement for [image], or null to keep it as it is (unsupported colour space, mask tricks that need exact
     * values, or no worthwhile saving).
     */
    fun process(doc: PDDocument, image: DocImage, opts: ImageOptions): COSStream? {
        val s = image.stream
        val w = s.getInt(COSName.WIDTH); val h = s.getInt(COSName.HEIGHT)
        if (w <= 0 || h <= 0 || s.getBoolean(COSName.IMAGE_MASK, false)) return null
        val bpc = s.getInt(COSName.BITS_PER_COMPONENT, 8)
        if (bpc < 2 && !isDct(s)) return null // bilevel scans are already tiny
        if (s.getDictionaryObject(MASK) is COSArray) return null // colour-key masks need the exact colours
        if (w.toLong() * h < 4096 && !opts.gray) return null
        val cs = s.getDictionaryObject(COSName.COLORSPACE)
        // CMYK, Separation, Lab, or JPX without a colour space: leave print colours alone.
        val space = if (cs == null) return null else space(cs, image.resources) ?: return null
        val comps = space.components
        if (w.toLong() * h > MAX_DECODE_PIXELS) return null

        val smask = s.getDictionaryObject(SMASK) as? COSStream
        val matte = smask?.containsKey(COSName.getPDFName("Matte")) == true
        val wantGray = opts.gray && comps != 1
        if (matte && !wantGray) return null
        val scale = if (matte) 1f else scaleFor(w, h, image, opts)
        val dct = isDct(s)
        if (!dct && !opts.reencodeLossless && !opts.gray && scale >= 1f) return null

        try {
            /** The picture encoded at [at] times its size; the flag says whether it is flat graphics. */
            fun encodeAt(at: Float): Pair<Encoded, Boolean>? {
                val tw = maxOf(1, (w * at).toInt()); val th = maxOf(1, (h * at).toInt())
                var bmp = ImageDecoder.decode(s, space, tw, th) ?: return null
                bmp = resize(bmp, tw, th, opts.gray)
                val px = IntArray(tw * th).also { bmp.getPixels(it, 0, tw, 0, 0, tw, th) }
                val neutral = opts.gray || comps == 1 || ImageQuality.isNeutral(px)
                var flat = 0f
                val best = if (dct) {
                    jpegCandidate(bmp, neutral, opts)
                } else {
                    flat = ImageQuality.flatness(px, tw, th)
                    val candidates = ArrayList<Encoded>(3)
                    if (flat > 0.35f || !opts.reencodeLossless) candidates += LosslessImage.candidates(px, tw, th, neutral, opts.ssim)
                    if (opts.reencodeLossless || candidates.isEmpty()) {
                        // Flat graphics ring badly as JPEG, so they are held to a much higher standard.
                        jpegCandidate(bmp, neutral, if (flat > 0.35f) opts.strict() else opts).let { if (flat <= 0.35f || it.passed) candidates += it }
                    }
                    candidates.minByOrNull { it.data.size }
                }
                bmp.recycle()
                return best?.let { it to (flat > 0.35f) }
            }

            var (base, flat) = encodeAt(scale) ?: return null
            var used = scale
            // Resampling flat graphics adds in-between colours that can pack worse than the sharper original, so the
            // gentler resolutions compete too. This also keeps "Smaller" from ever coming out bigger than "Balanced".
            if (!dct && scale < 1f) {
                val gentler = CompressLevel.entries.map { scaleFor(w, h, image, ImageOptions(targetDpi = it.strength.dpi)) }
                    .filter { it > scale }.plus(1f).distinct()
                for (at in gentler) {
                    val (other, otherFlat) = encodeAt(at) ?: continue
                    if ((flat || otherFlat) && other.data.size < base.data.size) { base = other; used = at }
                }
            }
            val tw = base.width; val th = base.height

            // Soft mask: drop it when it is fully opaque, otherwise shrink it alongside the picture.
            var newMask: COSStream? = smask
            if (smask != null && !matte) newMask = processMask(doc, smask, tw, th, opts)

            val before = cost(s)
            val after = base.data.size.toLong() + (newMask?.length ?: 0L)
            val worthIt = !opts.onlyIfSmaller || wantGray || if (used < 1f) after < before else after < before * 0.9
            if (!worthIt) {
                // The picture stays, but a smaller mask on its own is still a saving.
                if (smask != null && newMask !== smask && (newMask == null || newMask.length < smask.length)) {
                    if (newMask == null) s.removeItem(SMASK) else s.setItem(SMASK, newMask)
                }
                return null
            }
            val colour: COSBase = when {
                base.palette != null -> COSArray().apply {
                    add(COSName.INDEXED); add(COSName.DEVICERGB)
                    add(COSInteger.get((base.palette.size / 3 - 1).toLong()))
                    add(COSString(base.palette))
                }
                // A JPEG made from a JPEG keeps its colour profile, so colours don't shift.
                dct && cs is COSArray && (cs.getObject(0) as? COSName)?.name != "Indexed" && comps == base.components -> cs
                base.components == 1 -> COSName.DEVICEGRAY
                else -> COSName.DEVICERGB
            }
            return build(doc, base, colour).also { out ->
                for (key in listOf(COSName.INTERPOLATE, COSName.getPDFName("Intent"), COSName.getPDFName("OC"), COSName.STRUCT_PARENT, COSName.STRUCT_PARENTS, MASK)) {
                    s.getItem(key)?.let { out.setItem(key, it) }
                }
                newMask?.let { out.setItem(SMASK, it) }
            }
        } catch (_: OutOfMemoryError) {
            return null
        } catch (_: Exception) {
            return null
        }
    }

    private fun ImageOptions.strict() = ImageOptions(
        targetDpi, maxOf(quality, 90), gray, onlyIfSmaller, reencodeLossless, ssim?.let { maxOf(it + 0.025, 0.985) }, maxOf(minQuality, 70),
    )

    private fun jpegCandidate(bmp: Bitmap, gray: Boolean, opts: ImageOptions): Encoded {
        val target = opts.ssim
        var q = opts.quality
        var passed = true
        if (target != null) {
            val found = ImageQuality.searchQuality(bmp, gray, opts.minQuality, opts.quality, target)
            q = found.first; passed = found.second
        }
        return Encoded(MozJpeg.encode(bmp, q, gray), bmp.width, bmp.height, if (gray && com.namanbansal.forge.core.pdf.codec.NativePdf.available) 1 else 3, 8, COSName.DCT_DECODE, null, passed = passed)
    }

    private fun processMask(doc: PDDocument, mask: COSStream, tw: Int, th: Int, opts: ImageOptions): COSStream? {
        val mw = mask.getInt(COSName.WIDTH); val mh = mask.getInt(COSName.HEIGHT)
        if (mw <= 0 || mh <= 0 || mw.toLong() * mh > MAX_DECODE_PIXELS) return mask
        val dw = minOf(mw, tw); val dh = minOf(mh, th)
        val bmp = ImageDecoder.decode(mask, ImageDecoder.Space(1), dw, dh) ?: return mask
        val small = resize(bmp, dw, dh, false)
        val px = IntArray(dw * dh).also { small.getPixels(it, 0, dw, 0, 0, dw, dh) }
        small.recycle()
        if (px.all { (it and 0xFF) >= 251 }) return null // fully opaque: the mask does nothing
        val enc = LosslessImage.gray(px, dw, dh)
        return if (enc.data.size < mask.length) build(doc, enc, COSName.DEVICEGRAY) else mask
    }

    /** Scales by repeated halving then once exactly (no aliasing on big reductions), on white, optionally in gray. */
    private fun resize(src: Bitmap, tw: Int, th: Int, gray: Boolean): Bitmap {
        var cur = src
        while (cur.width >= tw * 2 && cur.height >= th * 2) {
            val half = Bitmap.createScaledBitmap(cur, cur.width / 2, cur.height / 2, true)
            if (half !== cur) cur.recycle()
            cur = half
        }
        if (!gray && cur.width == tw && cur.height == th && cur.config == Bitmap.Config.ARGB_8888 && !cur.hasAlpha()) return cur
        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(cur, null, android.graphics.Rect(0, 0, tw, th), if (gray) GRAY_FILTER else Paint(Paint.FILTER_BITMAP_FLAG))
        cur.recycle()
        return out
    }

    private fun build(doc: PDDocument, e: Encoded, colour: COSBase): COSStream {
        val out = doc.document.createCOSStream()
        out.createRawOutputStream().use { it.write(e.data) }
        out.setItem(COSName.TYPE, COSName.XOBJECT)
        out.setItem(COSName.SUBTYPE, COSName.IMAGE)
        out.setInt(COSName.WIDTH, e.width)
        out.setInt(COSName.HEIGHT, e.height)
        out.setInt(COSName.BITS_PER_COMPONENT, e.bits)
        out.setItem(COSName.COLORSPACE, colour)
        out.setItem(COSName.FILTER, e.filter)
        e.parms?.let { out.setItem(COSName.DECODE_PARMS, it) }
        return out
    }

    /**
     * Runs the pass. [pages] limits it (the live preview only needs one page). Returns what it did.
     * Pictures shared by many pages are handled once; identical ones are processed once and merged.
     */
    fun run(doc: PDDocument, opts: ImageOptions, ctx: TransformCtx = TransformCtx({}, {}), pages: Set<Int>? = null): ImageStats {
        val stats = ImageStats()
        val all = images(doc, pages, withPlacement = opts.targetDpi != null)
        val replaced = IdentityHashMap<COSStream, COSStream>()
        val total = all.size.coerceAtLeast(1)
        for ((idx, image) in all.withIndex()) {
            ctx.checkCancelled()
            ctx.onProgress(idx.toFloat() / total)
            stats.images++
            val before = cost(image.stream)
            stats.bytesBefore += before
            val fresh = process(doc, image, opts)
            if (fresh != null) {
                replaced[image.stream] = fresh; stats.recompressed++
                stats.bytesAfter += cost(fresh)
            } else {
                stats.skipped++
                stats.bytesAfter += cost(image.stream)
            }
        }
        CosWalker.replace(doc, replaced)
        stats.deduped = PdfCleanup.dedupeStreams(doc)
        ctx.onProgress(1f)
        return stats
    }

    const val MAX_DECODE_PIXELS = 48_000_000L
}
