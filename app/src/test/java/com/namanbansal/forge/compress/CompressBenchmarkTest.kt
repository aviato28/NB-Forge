package com.namanbansal.forge.compress

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.test.core.app.ApplicationProvider
import com.namanbansal.forge.core.pdf.PdfImagePass
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.namanbansal.forge.core.RenderProbe
import com.namanbansal.forge.core.pdf.CompressLevel
import com.namanbansal.forge.core.pdf.CompressOptions
import com.namanbansal.forge.core.pdf.ImageQuality
import com.namanbansal.forge.core.pdf.PdfCompressor
import com.namanbansal.forge.core.pdf.codec.NativePdf
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Size and visual-quality floor of the compressor on the fixed corpus. "Before" is what the previous engine produced at its
 * balanced preset (150 dpi, quality 72). Files in docs/compress-samples/ (the owner's own) are run too when present.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CompressBenchmarkTest {
    @get:Rule val tmp = TemporaryFolder()
    @Before fun init() { PDFBoxResourceLoader.init(ApplicationProvider.getApplicationContext()) }

    /** Least saving (share of the input) at Balanced, and the previous engine's output size. */
    private class Goal(val minSaved: Double, val before: Long)

    private val goals = mapOf(
        "scan.pdf" to Goal(0.80, 1_131_027),
        "scan150.pdf" to Goal(0.60, 2_777_280),
        "photos.pdf" to Goal(0.90, 136_010),
        "report.pdf" to Goal(0.40, 85_094),
        "design.pdf" to Goal(0.85, 1_250_441),
        "slides.pdf" to Goal(0.40, 545_600),
        "form.pdf" to Goal(0.40, 23_490),
    )

    /**
     * Mean SSIM of each page's pictures, old against new, as seen on screen (110 dpi of the painted size). Pictures are compared directly because
     * PDFBox-Android's page renderer (the only one available here) draws palettes and some Flate colours wrongly.
     */
    private fun visual(a: File, b: File): Double = PDDocument.load(a).use { da ->
        PDDocument.load(b).use { db ->
            val scores = ArrayList<Double>()
            val xa = PdfImagePass.images(da); val xb = PdfImagePass.images(db)
            fun named(d: PDDocument, page: Int) = d.getPage(page).resources.let { r -> r.xObjectNames.sortedBy { it.name }.mapNotNull { n -> (r.getXObject(n) as? PDImageXObject)?.cosObject } }
            for (p in 0 until minOf(da.numberOfPages, 4)) for ((old, new) in named(da, p).zip(named(db, p))) {
                val placed = xa.first { it.stream === old }
                val w = minOf(old.getInt(COSName.WIDTH), (placed.widthPt / 72f * 110).toInt())
                val h = minOf(old.getInt(COSName.HEIGHT), (placed.heightPt / 72f * 110).toInt())
                val x = PdfImagePass.bitmap(placed, old.getInt(COSName.WIDTH), old.getInt(COSName.HEIGHT)) ?: continue
                val y = PdfImagePass.bitmap(xb.first { it.stream === new }, new.getInt(COSName.WIDTH), new.getInt(COSName.HEIGHT))!!
                fun pixels(bm: Bitmap): IntArray = IntArray(w * h).also { px ->
                    var src = bm
                    while (src.width >= w * 2 && src.height >= h * 2) src = Bitmap.createScaledBitmap(src, src.width / 2, src.height / 2, true)
                    val flat = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(flat).apply { drawColor(-1); drawBitmap(src, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG)) }
                    flat.getPixels(px, 0, w, 0, 0, w, h)
                }
                scores += ImageQuality.ssim(ImageQuality.luma(pixels(x), w, h), ImageQuality.luma(pixels(y), w, h), w, h).first
            }
            if (scores.isEmpty()) 1.0 else scores.average()
        }
    }

    private class Shape(val pages: Int, val links: Int, val fields: List<String>, val bookmarks: Int)

    private fun shape(f: File) = PDDocument.load(f).use { d ->
        var marks = 0
        var item = d.documentCatalog.documentOutline?.firstChild
        while (item != null) { if (item.findDestinationPage(d) != null) marks++; item = item.nextSibling }
        Shape(
            d.numberOfPages, d.pages.sumOf { p -> p.annotations.count { it is PDAnnotationLink } },
            d.documentCatalog.acroForm?.fieldTree?.map { "${it.fullyQualifiedName}=${it.valueAsString}" }.orEmpty(), marks,
        )
    }

    @Test fun nativeLibraryIsUnderTest() = assertTrue("host build of libforgepdf did not load", NativePdf.available)

    @Test fun corpus() {
        val table = StringBuilder("file            input  before(old)    smaller   balanced    sharper  ssim(S/B/Sh)\n")
        val failures = ArrayList<String>()
        for (src in CompressCorpus.all(tmp.newFolder("corpus"))) {
            val goal = goals.getValue(src.name)
            val sizes = ArrayList<Long>(); val scores = ArrayList<Double>()
            for (level in CompressLevel.entries) {
                val out = File(tmp.root, "${level.name}-${src.name}")
                val r = PdfCompressor.compressFile(src, out, CompressOptions(level))
                sizes += r.bytes; scores += visual(src, out)
                assertTrue("${src.name} grew", r.bytes <= src.length())
                val a = shape(src); val b = shape(out)
                assertEquals(src.name, a.pages, b.pages)
                assertEquals("${src.name} links", a.links, b.links)
                assertEquals("${src.name} fields", a.fields, b.fields)
                assertEquals("${src.name} bookmarks", a.bookmarks, b.bookmarks)
                assertEquals("${src.name} text", RenderProbe.text(src), RenderProbe.text(out))
            }
            table.append("%-12s %9d %12d %10d %10d %10d  %.3f/%.3f/%.3f\n".format(src.name, src.length(), goal.before, sizes[0], sizes[1], sizes[2], scores[0], scores[1], scores[2]))
            if (sizes[1] > src.length() * (1 - goal.minSaved)) failures += "${src.name}: balanced ${sizes[1]} of ${src.length()}, wanted ${(goal.minSaved * 100).toInt()}% off"
            if (sizes[0] > sizes[1] || sizes[1] > sizes[2]) failures += "${src.name}: sizes out of order (Smaller, Balanced, Sharper) $sizes"
            if (sizes[1] > goal.before) failures += "${src.name}: worse than the old engine (${sizes[1]} > ${goal.before})"
            if (scores[1] < 0.90) failures += "${src.name}: balanced looks too different (${scores[1]})"
        }
        println(table)
        File("build/compress-benchmark.txt").writeText(table.toString())
        System.getenv("FORGE_BENCHMARK_KEEP")?.let { dir -> tmp.root.walk().filter { it.extension == "pdf" }.forEach { it.copyTo(File(dir, it.name), true) } }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun ownerSamples() {
        val dir = sequenceOf(File("../docs/compress-samples"), File("docs/compress-samples")).firstOrNull { it.isDirectory } ?: return
        for (src in dir.listFiles().orEmpty().filter { it.extension.equals("pdf", true) }) {
            val out = File(tmp.root, "owner.pdf")
            val r = PdfCompressor.compressFile(src, out, CompressOptions(CompressLevel.BALANCED))
            println("owner sample ${src.name}: ${src.length()} -> ${r.bytes}")
            assertTrue(r.bytes <= src.length())
        }
    }

    @Test fun hiddenDataIsRemoved() {
        val src = CompressCorpus.design(tmp.newFolder("d"))
        val out = File(tmp.root, "clean.pdf")
        PdfCompressor.compressFile(src, out, CompressOptions())
        PDDocument.load(out).use { d ->
            for (p in d.pages) {
                assertTrue(!p.cosObject.containsKey(COSName.getPDFName("PieceInfo")))
                assertTrue(!p.cosObject.containsKey(COSName.getPDFName("Thumb")))
            }
        }
    }

    @Test fun fitUnderATargetAndSaysWhenItCannot() {
        val src = CompressCorpus.scan(tmp.newFolder("fit"))
        val out = File(tmp.root, "fit.pdf")
        val (r, fits) = PdfCompressor.compressToFit(src, out, CompressOptions(), 1_000_000)
        assertTrue("${r.bytes}", fits.fits && r.bytes <= 1_000_000)
        val (small, impossible) = PdfCompressor.compressToFit(src, out, CompressOptions(), 20_000)
        assertTrue("${small.bytes}", !impossible.fits && small.bytes > 20_000 && small.bytes < src.length() / 10)
    }

    @Test fun splitMakesPartsUnderTheTarget() {
        val src = CompressCorpus.scan(tmp.newFolder("split"))
        val out = File(tmp.root, "s.pdf")
        val r = PdfCompressor.compressFile(src, out, CompressOptions(CompressLevel.SMALLER))
        val target = r.bytes / 2
        val parts = PdfCompressor.splitUnder(out, target, tmp.newFolder("parts"))!!
        assertTrue(parts.size >= 2 && parts.all { it.length() <= target })
        assertEquals(3, parts.sumOf { p -> PDDocument.load(p).use { it.numberOfPages } })
    }

    @Test fun estimateIsNearTheRealSize() {
        val dir = tmp.newFolder("est")
        for (src in listOf(CompressCorpus.scan150(dir), CompressCorpus.photos(dir), CompressCorpus.report(dir), CompressCorpus.slides(dir))) {
            val out = File(tmp.root, "e.pdf")
            val real = PdfCompressor.compressFile(src, out, CompressOptions()).bytes
            val guess = PdfCompressor.estimate(src, src.length(), CompressOptions()).estimatedBytes
            assertTrue("${src.name}: estimated $guess, real $real", guess in (real * 6 / 10)..(real * 16 / 10))
        }
    }
}
