package com.namanbansal.forge.compress

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Random

/** A fixed-seed corpus that stands in for the kinds of files people compress. Generated, never committed. */
object CompressCorpus {

    private val WORDS = ("the statement balance account transfer salary credit debit interest grocery electricity " +
        "metro rent pharmacy insurance quarterly report total figures approved signed invoice amount due date number " +
        "customer service branch period opening closing reference payment received tax summary details").split(" ")

    private fun line(r: Random, words: Int) = (0 until words).joinToString(" ") { WORDS[r.nextInt(WORDS.size)] }

    private fun jpeg(b: Bitmap, q: Int): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    /** Adds sensor / paper noise in place. */
    private fun noise(b: Bitmap, r: Random, amp: Int) {
        val row = IntArray(b.width)
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            for (x in row.indices) {
                val n = r.nextInt(2 * amp + 1) - amp
                val p = row[x]
                row[x] = Color.rgb((Color.red(p) + n).coerceIn(0, 255), (Color.green(p) + n).coerceIn(0, 255), (Color.blue(p) + n).coerceIn(0, 255))
            }
            b.setPixels(row, 0, b.width, 0, y, b.width, 1)
        }
    }

    /** A scanned A4 page at [dpi]: off-white paper, dark text, a ruled table and a stamp. */
    fun scanPage(seed: Long, dpi: Int = 250): Bitmap {
        val r = Random(seed)
        val w = (8.27f * dpi).toInt(); val h = (11.69f * dpi).toInt()
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(Color.rgb(246, 244, 238))
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(28, 28, 34); textSize = dpi * 0.3f }
        val m = dpi * 0.8f
        c.drawText("Account statement ${seed % 100}", m, m, p)
        p.textSize = dpi * 0.14f
        var y = m + dpi * 0.5f
        while (y < h - m) {
            c.drawText(line(r, 11), m, y, p)
            y += dpi * 0.22f
        }
        p.strokeWidth = dpi / 100f
        for (i in 0..4) c.drawLine(m, h - m + i * dpi * 0.1f, w - m, h - m + i * dpi * 0.1f, p)
        p.style = Paint.Style.STROKE; p.color = Color.rgb(40, 60, 160); p.strokeWidth = dpi / 40f
        c.drawCircle(w - m * 2, h - m * 2.2f, dpi * 0.6f, p)
        noise(b, r, 7)
        return b
    }

    /** Something photo-like: sky gradient, soft blobs, hard-edged shapes and sensor noise. */
    fun photo(seed: Long, w: Int = 3000, h: Int = 2250): Bitmap {
        val r = Random(seed)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), Color.rgb(90, 150, 220), Color.rgb(180, 130, 70), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        repeat(140) {
            val cx = r.nextInt(w).toFloat(); val cy = r.nextInt(h).toFloat(); val rad = 30f + r.nextInt(w / 6)
            val col = Color.argb(200, r.nextInt(256), r.nextInt(256), r.nextInt(256))
            p.shader = RadialGradient(cx, cy, rad, col, col and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, p)
        }
        p.shader = null
        repeat(400) {
            p.color = Color.argb(180, r.nextInt(256), r.nextInt(256), r.nextInt(256))
            val x = r.nextInt(w).toFloat(); val y = r.nextInt(h).toFloat()
            c.drawRect(x, y, x + 4 + r.nextInt(60), y + 4 + r.nextInt(14), p)
        }
        noise(b, r, 6)
        return b
    }

    /** A UI screenshot: flat panels, buttons and text. */
    fun screenshot(seed: Long, w: Int = 1920, h: Int = 1080): Bitmap {
        val r = Random(seed)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(Color.rgb(248, 248, 250))
        p.color = Color.rgb(30, 32, 40); c.drawRect(0f, 0f, 300f, h.toFloat(), p)
        p.color = Color.WHITE; p.textSize = 30f
        for (i in 0 until 12) c.drawText(line(r, 2), 30f, 90f + i * 64f, p)
        for (k in 0 until 3) {
            p.color = Color.WHITE; c.drawRoundRect(340f + k * 520f, 40f, 820f + k * 520f, 300f, 18f, 18f, p)
            p.color = Color.rgb(255, 106, 26); c.drawRoundRect(370f + k * 520f, 220f, 560f + k * 520f, 270f, 12f, 12f, p)
            p.color = Color.rgb(20, 20, 24); p.textSize = 56f; c.drawText("${r.nextInt(9000) + 1000}", 370f + k * 520f, 150f, p)
        }
        p.textSize = 26f
        var y = 370f
        while (y < h - 20) {
            p.color = Color.rgb(226, 226, 230); c.drawRect(340f, y + 14, w - 40f, y + 16, p)
            p.color = Color.rgb(50, 50, 60); c.drawText(line(r, 5), 360f, y, p); c.drawText("${r.nextInt(100000)}", 1600f, y, p)
            y += 48f
        }
        return b
    }

    private fun PDDocument.pageWithImage(img: PDImageXObject, w: Float, h: Float, pageSize: PDRectangle = PDRectangle.A4, heading: String? = null): PDPage {
        val page = PDPage(pageSize); addPage(page)
        PDPageContentStream(this, page).use { cs ->
            cs.drawImage(img, (pageSize.width - w) / 2, (pageSize.height - h) / 2, w, h)
            if (heading != null) { cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 14f); cs.newLineAtOffset(30f, pageSize.height - 30f); cs.showText(heading); cs.endText() }
        }
        return page
    }

    fun scan(dir: File): File = save(dir, "scan.pdf") { doc ->
        repeat(3) { i -> doc.pageWithImage(JPEGFactory.createFromByteArray(doc, jpeg(scanPage(100L + i), 92)), PDRectangle.A4.width, PDRectangle.A4.height) }
    }

    /** The common case the old engine missed: a scan already at about 150 dpi, saved at a high JPEG quality. */
    fun scan150(dir: File): File = save(dir, "scan150.pdf") { doc ->
        repeat(3) { i -> doc.pageWithImage(JPEGFactory.createFromByteArray(doc, jpeg(scanPage(120L + i, 150), 93)), PDRectangle.A4.width, PDRectangle.A4.height) }
    }

    fun photos(dir: File): File = save(dir, "photos.pdf") { doc ->
        repeat(3) { i -> doc.pageWithImage(JPEGFactory.createFromByteArray(doc, jpeg(photo(200L + i), 95)), 555f, 416f, heading = "Holiday ${i + 1}") }
    }

    fun report(dir: File): File = save(dir, "report.pdf") { doc ->
        val r = Random(7)
        val pages = (1..30).map { n ->
            val page = PDPage(PDRectangle.A4); doc.addPage(page)
            PDPageContentStream(doc, page).use { cs ->
                cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 16f); cs.newLineAtOffset(50f, 790f); cs.showText("Section $n"); cs.endText()
                var y = 760f
                while (y > 60f) {
                    cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 10f); cs.newLineAtOffset(50f, y); cs.showText(line(r, 12)); cs.endText()
                    y -= 14f
                }
            }
            repeat(4) { k ->
                val link = PDAnnotationLink().apply { rectangle = PDRectangle(50f, 40f + k * 12, 100f, 10f); action = PDActionURI().apply { uri = "https://example.com/$n/$k" } }
                page.annotations.add(link)
            }
            page
        }
        val outline = PDDocumentOutline(); doc.documentCatalog.documentOutline = outline
        pages.forEachIndexed { i, pg -> outline.addLast(PDOutlineItem().apply { title = "Section ${i + 1}"; destination = PDPageFitDestination().apply { page = pg } }) }
    }

    /** What Illustrator / Acrobat leave behind: private PieceInfo data, page thumbnails, a lossless photo with a soft mask, repeated assets. */
    fun design(dir: File): File = save(dir, "design.pdf") { doc ->
        val r = Random(11)
        val art = photo(300, 1600, 1200)
        val cut = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888)
        Canvas(cut).drawCircle(450f, 450f, 420f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(450f, 450f, 430f, Color.rgb(250, 120, 30), Color.argb(20, 40, 40, 160), Shader.TileMode.CLAMP) })
        repeat(2) { i ->
            val page = doc.pageWithImage(LosslessFactory.createFromImage(doc, art), 500f, 375f, heading = "Brand board ${i + 1}")
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true).use { cs ->
                cs.drawImage(LosslessFactory.createFromImage(doc, cut), 60f, 60f, 200f, 200f)
                repeat(600) {
                    cs.setNonStrokingColor(r.nextInt(256) / 255f, r.nextInt(256) / 255f, r.nextInt(256) / 255f)
                    cs.addRect(300f + r.nextInt(200), 40f + r.nextInt(150), 8f, 8f); cs.fill()
                }
            }
            page.cosObject.setItem(COSName.getPDFName("Thumb"), LosslessFactory.createFromImage(doc, photo(400L + i, 300, 400)).cosObject)
            val private = doc.document.createCOSStream()
            private.createOutputStream(COSName.FLATE_DECODE).use { o -> o.write(ByteArray(250_000).also { r.nextBytes(it) }) }
            val app = COSDictionary().apply { setItem(COSName.getPDFName("Private"), private) }
            page.cosObject.setItem(COSName.getPDFName("PieceInfo"), COSDictionary().apply { setItem(COSName.getPDFName("Illustrator"), app) })
        }
    }

    fun slides(dir: File): File = save(dir, "slides.pdf") { doc ->
        val size = PDRectangle(960f, 540f)
        repeat(4) { i -> doc.pageWithImage(LosslessFactory.createFromImage(doc, screenshot(500L + i)), 960f, 540f, size) }
    }

    fun form(dir: File): File = save(dir, "form.pdf") { doc ->
        val page = doc.pageWithImage(LosslessFactory.createFromImage(doc, screenshot(9, 1200, 400)), 400f, 133f, heading = "Application form")
        val acro = PDAcroForm(doc); doc.documentCatalog.acroForm = acro
        acro.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
        acro.defaultAppearance = "/Helv 0 Tf 0 g"
        repeat(8) { i ->
            val f = PDTextField(acro); f.partialName = "field$i"
            val w: PDAnnotationWidget = f.widgets[0]
            w.rectangle = PDRectangle(60f, 60f + i * 30f, 220f, 22f); w.page = page
            page.annotations.add(w); acro.fields.add(f)
            f.value = "value $i"
        }
    }

    fun all(dir: File): List<File> = listOf(scan(dir), scan150(dir), photos(dir), report(dir), design(dir), slides(dir), form(dir))

    private fun save(dir: File, name: String, build: (PDDocument) -> Unit): File {
        val f = File(dir, name)
        PDDocument().use { build(it); it.save(f) }
        return f
    }
}
