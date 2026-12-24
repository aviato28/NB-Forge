package com.namanbansal.forge.core.pdf

import com.namanbansal.forge.core.pdf.codec.QpdfOptimizer
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.util.UUID

/** How hard to squeeze: pictures are resampled to [dpi] and encoded at the lowest quality that still reaches [ssim]. */
class Strength(val dpi: Int, val ssim: Double, val minQuality: Int, val maxQuality: Int)

/** The three choices on screen. */
enum class CompressLevel(val label: String, val strength: Strength) {
    SMALLER("Smaller", Strength(120, 0.925, 35, 72)),
    BALANCED("Balanced", Strength(150, 0.95, 45, 82)),
    SHARPER("Sharper", Strength(220, 0.975, 60, 90)),
}

data class CompressOptions(
    val strength: Strength = CompressLevel.BALANCED.strength,
    /** Picture resolution chosen under Advanced; null = the strength's own. */
    val dpi: Int? = null,
    val gray: Boolean = false,
    /** PieceInfo, page thumbnails and other data nobody sees. */
    val removeHidden: Boolean = true,
    val stripMetadata: Boolean = false,
    val flatten: Boolean = false,
    val sanitise: Boolean = false,
    val repair: Boolean = false,
) {
    constructor(level: CompressLevel) : this(level.strength)

    /** The user asked for a change to the document itself, so the result is kept even if it is not smaller. */
    val transforms: Boolean get() = gray || stripMetadata || flatten || sanitise || repair

    fun images() = ImageOptions(
        targetDpi = dpi ?: strength.dpi, quality = strength.maxQuality, gray = gray,
        ssim = strength.ssim, minQuality = strength.minQuality,
    )
}

/** Shrinks a PDF: pictures, duplicate and hidden data, then object streams and Flate through qpdf. */
object PdfCompressor {

    class Result(val bytes: Long, val keptOriginal: Boolean, val stats: ImageStats, val notes: List<String>)

    /** Edits [doc] in place; returns the picture statistics. What the cleaning options did is added to [notes]. */
    fun compress(doc: PDDocument, o: CompressOptions, ctx: TransformCtx = TransformCtx({}, {}), notes: MutableList<String> = ArrayList()): ImageStats {
        if (o.flatten) {
            val r = PdfFlattener.flatten(doc, forms = true, annots = true, ctx = TransformCtx(ctx.checkCancelled) {})
            notes += if (r.fields + r.annotations + r.dropped == 0) "no forms or notes to flatten"
            else "${r.fields} form ${if (r.fields == 1) "field" else "fields"} and ${r.annotations} ${if (r.annotations == 1) "annotation" else "annotations"} baked in" +
                if (r.dropped > 0) "; ${r.dropped} had no appearance and were removed" else ""
        }
        if (o.sanitise) {
            val removed = PdfSanitizer.clean(doc, SanitizeKind.entries.toSet(), TransformCtx(ctx.checkCancelled) {})
            notes += removed.filter { it.value > 0 }.entries.joinToString(" · ") { "${it.value} ${it.key.label.lowercase()} removed" }.ifBlank { "nothing needed sanitising" }
        }
        if (o.gray) {
            PdfGrayscale.convert(doc, ctx = TransformCtx(ctx.checkCancelled) {})
            notes += "black and white"
        }
        if (o.removeHidden) PdfCleanup.removeHiddenData(doc)
        PdfCleanup.extractInlineImages(doc)
        ctx.checkCancelled()
        val stats = PdfImagePass.run(doc, o.images(), TransformCtx(ctx.checkCancelled) { ctx.onProgress(it * 0.85f) })
        ctx.checkCancelled()
        compressStreams(doc)
        if (o.stripMetadata) PdfMetadataEditor.removeAll(doc)
        ctx.onProgress(0.9f)
        return stats // objects nothing refers to any more are simply not written
    }

    /**
     * Writes the compressed form of [input] (a readable, unencrypted working file) to [output], password-protected like
     * the source. Unless [o] changes the document itself, the result is never bigger than [originalBytes].
     */
    fun compressFile(
        input: File, output: File, o: CompressOptions, protection: PdfProtection? = null,
        originalBytes: Long = input.length(), ctx: TransformCtx = TransformCtx({}, {}),
    ): Result {
        val tmp = File(output.parentFile, "c1-${UUID.randomUUID()}.pdf")
        val tmp2 = File(output.parentFile, "c2-${UUID.randomUUID()}.pdf")
        try {
            val notes = ArrayList<String>()
            val stats = (if (o.repair) PdfRepair.open(input) else PdfOps.load(input)).use { doc ->
                if (o.repair) notes += PdfRepair.fix(doc, input, TransformCtx(ctx.checkCancelled) {})
                val s = compress(doc, o, ctx, notes)
                protection?.applyTo(doc)
                doc.save(tmp)
                s
            }
            ctx.checkCancelled()
            var best = tmp
            if (optimise(tmp, tmp2, protection) && tmp2.length() < tmp.length()) best = tmp2
            ctx.onProgress(0.97f)
            if (!o.transforms && best.length() >= originalBytes) {
                // Nothing to gain from the rebuilt document: try the lossless rewrite alone, else keep the original.
                if (protection == null && optimise(input, tmp2, null) && tmp2.length() < originalBytes) best = tmp2
                else {
                    if (protection == null) input.copyTo(output, overwrite = true)
                    else PdfOps.load(input).use { protection.applyTo(it); it.save(output) }
                    return Result(output.length(), true, stats, notes)
                }
            }
            best.copyTo(output, overwrite = true)
            return Result(output.length(), false, stats, notes)
        } finally {
            tmp.delete(); tmp2.delete()
        }
    }

    /** qpdf rewrite; false when the native library is missing or qpdf rejects the file (the PDFBox output stands). */
    private fun optimise(from: File, to: File, protection: PdfProtection?): Boolean =
        runCatching { QpdfOptimizer.optimize(from.path, to.path, linearize = false, password = protection?.userPassword.orEmpty()) }.getOrDefault(false)

    /** Flate-compresses every stream that is stored raw (content streams, forms, uncompressed fonts, ICC profiles). Returns how many. */
    fun compressStreams(doc: PDDocument): Int {
        var n = 0
        for (obj in doc.document.objects.toList()) {
            val s = obj.`object` as? COSStream ?: continue
            if (s.containsKey(COSName.FILTER)) continue
            val type = s.getNameAsString(COSName.TYPE)
            if (type == "XRef" || type == "ObjStm" || type == "Metadata") continue
            if (s.length < 64) continue
            val raw = s.createRawInputStream().use { it.readBytes() }
            s.createOutputStream(COSName.FLATE_DECODE).use { it.write(raw) }
            n++
        }
        return n
    }

    fun isSigned(file: File): Boolean = runCatching { PdfOps.load(file).use { it.signatureDictionaries.isNotEmpty() } }.getOrDefault(false)

    // ---- Estimate and target size ------------------------------------------------------------------------------

    class Estimate(val originalBytes: Long, val estimatedBytes: Long, val images: Int)

    /**
     * Predicts the output size. Everything that isn't a picture is measured exactly (pictures emptied, then rewritten);
     * the biggest pictures are really compressed and their ratio is applied to the rest.
     */
    fun estimate(file: File, originalBytes: Long, o: CompressOptions, maxSamples: Int = 4, ctx: TransformCtx = TransformCtx({}, {})): Estimate {
        val dir = file.absoluteFile.parentFile
        val a = File(dir, "e1-${UUID.randomUUID()}.pdf")
        val b = File(dir, "e2-${UUID.randomUUID()}.pdf")
        try {
            return (if (o.repair) PdfRepair.open(file) else PdfOps.load(file)).use { doc ->
                if (o.removeHidden) PdfCleanup.removeHiddenData(doc)
                PdfCleanup.dedupeStreams(doc)
                val opts = o.images()
                val images = PdfImagePass.images(doc)
                val sample = images.sortedByDescending { PdfImagePass.cost(it.stream) }.take(maxSamples)
                var before = 0L; var after = 0L
                for (image in sample) {
                    ctx.checkCancelled()
                    val cost = PdfImagePass.cost(image.stream)
                    before += cost
                    after += PdfImagePass.process(doc, image, opts)?.let { PdfImagePass.cost(it) } ?: cost
                }
                val total = images.sumOf { PdfImagePass.cost(it.stream) }
                val ratio = if (before > 0) after.toDouble() / before else 1.0
                for (image in images) {
                    (image.stream.getDictionaryObject(COSName.SMASK) as? COSStream)?.let { it.createRawOutputStream().close() }
                    image.stream.createRawOutputStream().close()
                }
                compressStreams(doc)
                if (o.stripMetadata) PdfMetadataEditor.removeAll(doc)
                doc.save(a)
                val rest = if (optimise(a, b, null)) minOf(a.length(), b.length()) else a.length()
                val guess = rest + (total * ratio).toLong()
                Estimate(originalBytes, if (o.transforms) guess else minOf(guess, originalBytes), images.size)
            }
        } finally {
            a.delete(); b.delete()
        }
    }

    /** From best looking to the smallest that can still be read; text is never touched, only pictures. */
    val FIT_STEPS = listOf(
        CompressLevel.SHARPER.strength,
        CompressLevel.BALANCED.strength,
        CompressLevel.SMALLER.strength,
        Strength(105, 0.90, 30, 65),
        Strength(96, 0.87, 26, 55),
        Strength(84, 0.82, 22, 45),
    )

    class Fit(val step: Int, val bytes: Long, val fits: Boolean)

    /** The gentlest step whose estimate is under [targetBytes]; [Fit.fits] false = not even the smallest one is. */
    fun estimateFit(file: File, originalBytes: Long, base: CompressOptions, targetBytes: Long, ctx: TransformCtx = TransformCtx({}, {})): Fit {
        var lo = 0; var hi = FIT_STEPS.lastIndex
        var best: Fit? = null
        val seen = HashMap<Int, Long>()
        fun size(i: Int) = seen.getOrPut(i) { estimate(file, originalBytes, base.copy(strength = FIT_STEPS[i], dpi = null), ctx = ctx).estimatedBytes }
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (size(mid) <= targetBytes) { best = Fit(mid, size(mid), true); hi = mid - 1 } else lo = mid + 1
        }
        return best ?: Fit(FIT_STEPS.lastIndex, size(FIT_STEPS.lastIndex), false)
    }

    /**
     * Compresses so the file fits under [targetBytes], getting stronger until it does. When even the smallest readable
     * step is too big, that result is written and [Fit.fits] is false.
     */
    fun compressToFit(
        input: File, output: File, base: CompressOptions, targetBytes: Long, protection: PdfProtection? = null,
        originalBytes: Long = input.length(), ctx: TransformCtx = TransformCtx({}, {}),
    ): Pair<Result, Fit> {
        var step = estimateFit(input, originalBytes, base, targetBytes, TransformCtx(ctx.checkCancelled) {}).step
        while (true) {
            val r = compressFile(input, output, base.copy(strength = FIT_STEPS[step], dpi = null), protection, originalBytes, ctx)
            if (r.bytes <= targetBytes) return r to Fit(step, r.bytes, true)
            if (step == FIT_STEPS.lastIndex) return r to Fit(step, r.bytes, false)
            step++
        }
    }

    /**
     * Cuts [input] (already compressed, unencrypted) into consecutive page ranges that each fit under [targetBytes].
     * Null when a single page is already too big.
     */
    fun splitUnder(input: File, targetBytes: Long, dir: File, ctx: TransformCtx = TransformCtx({}, {})): List<File>? {
        val source = PdfAssembler(listOf(input))
        val pages = source.pageCount(0)
        val parts = ArrayList<File>()
        var ok = false
        try {
            var start = 0
            while (start < pages) {
                var lo = start + 1; var hi = pages; var best: File? = null; var bestEnd = start
                while (lo <= hi) {
                    ctx.checkCancelled()
                    val end = (lo + hi) / 2
                    val part = writePages(source, start until end, dir)
                    if (part.length() <= targetBytes) { best?.delete(); best = part; bestEnd = end; lo = end + 1 }
                    else { part.delete(); hi = end - 1 }
                }
                parts += best ?: return null
                start = bestEnd
                ctx.onProgress(start.toFloat() / pages)
            }
            ok = true
            return parts
        } finally {
            source.close()
            if (!ok) parts.forEach { it.delete() }
        }
    }

    private fun writePages(source: PdfAssembler, keep: IntRange, dir: File): File {
        val raw = File(dir, "s1-${UUID.randomUUID()}.pdf")
        val out = File(dir, "s2-${UUID.randomUUID()}.pdf")
        raw.outputStream().use { o -> source.write(keep.map { PageSpec.FromSource(0, it) }, o) }
        if (optimise(raw, out, null) && out.length() < raw.length()) { raw.delete(); return out }
        out.delete()
        return raw
    }
}
