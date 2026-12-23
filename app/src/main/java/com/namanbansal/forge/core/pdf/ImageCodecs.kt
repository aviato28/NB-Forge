package com.namanbansal.forge.core.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.namanbansal.forge.core.pdf.codec.MozJpeg
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Encoded picture data ready to become an image stream. */
class Encoded(
    val data: ByteArray,
    val width: Int,
    val height: Int,
    val components: Int,
    val bits: Int,
    val filter: COSName,
    val parms: COSDictionary?,
    val palette: ByteArray? = null,
    /** False when even the best allowed quality did not reach the visual target. */
    val passed: Boolean = true,
)

/** How close two pictures look (structural similarity on slightly blurred brightness, so paper grain doesn't count). */
object ImageQuality {

    fun luma(px: IntArray, w: Int, h: Int): FloatArray {
        val y = FloatArray(px.size) { val p = px[it]; 0.299f * ((p shr 16) and 255) + 0.587f * ((p shr 8) and 255) + 0.114f * (p and 255) }
        val out = FloatArray(y.size)
        for (j in 0 until h) for (i in 0 until w) {
            val row = j * w
            val l = if (i > 0) y[row + i - 1] else y[row + i]
            val r = if (i < w - 1) y[row + i + 1] else y[row + i]
            val u = if (j > 0) y[row - w + i] else y[row + i]
            val d = if (j < h - 1) y[row + w + i] else y[row + i]
            out[row + i] = (4 * y[row + i] + l + r + u + d) / 8f
        }
        return out
    }

    /** Mean and near-worst (2nd percentile) SSIM over 8x8 windows. */
    fun ssim(a: FloatArray, b: FloatArray, w: Int, h: Int): Pair<Double, Double> {
        val c1 = 6.5025; val c2 = 58.5225
        val scores = ArrayList<Double>((w / 8 + 1) * (h / 8 + 1))
        var j = 0
        while (j < h) {
            var i = 0
            while (i < w) {
                var n = 0; var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
                for (y in j until minOf(j + 8, h)) for (x in i until minOf(i + 8, w)) {
                    val p = a[y * w + x].toDouble(); val q = b[y * w + x].toDouble()
                    n++; sa += p; sb += q; saa += p * p; sbb += q * q; sab += p * q
                }
                val ma = sa / n; val mb = sb / n
                val va = saa / n - ma * ma; val vb = sbb / n - mb * mb; val cov = sab / n - ma * mb
                scores += ((2 * ma * mb + c1) * (2 * cov + c2)) / ((ma * ma + mb * mb + c1) * (va + vb + c2))
                i += 8
            }
            j += 8
        }
        scores.sort()
        return scores.average() to scores[(scores.size * 0.02).toInt()]
    }

    private fun passes(score: Pair<Double, Double>, target: Double) = score.first >= target && score.second >= target - 0.12

    fun passes(original: IntArray, candidate: IntArray, w: Int, h: Int, target: Double) = passes(ssim(luma(original, w, h), luma(candidate, w, h), w, h), target)

    /**
     * A few representative tiles of [bmp] (spread out, plus the busiest ones: text and edges) as one small picture,
     * so the quality search doesn't have to encode millions of pixels over and over.
     */
    private fun mosaic(bmp: Bitmap): Bitmap {
        val t = 128
        if (bmp.width.toLong() * bmp.height <= 640_000 || bmp.width < t * 2 || bmp.height < t * 2) return bmp
        val cols = bmp.width / t; val rows = bmp.height / t
        val tile = IntArray(t * t)
        val busy = ArrayList<Pair<Int, Long>>(cols * rows)
        for (r in 0 until rows) for (c in 0 until cols) {
            bmp.getPixels(tile, 0, t, c * t, r * t, t, t)
            var sum = 0L
            for (y in 0 until t step 2) for (x in 1 until t step 2) sum += kotlin.math.abs(((tile[y * t + x] shr 8) and 255) - ((tile[y * t + x - 1] shr 8) and 255))
            busy += (r * cols + c) to sum
        }
        val n = minOf(24, busy.size)
        val picks = LinkedHashSet<Int>()
        busy.sortedByDescending { it.second }.take(n / 2).forEach { picks += it.first }
        var k = 0
        while (picks.size < n && k < busy.size) { picks += (k * busy.size / n + k) % busy.size; k++ }
        val across = minOf(6, picks.size)
        val down = (picks.size + across - 1) / across
        val out = Bitmap.createBitmap(across * t, down * t, Bitmap.Config.ARGB_8888)
        out.eraseColor(android.graphics.Color.WHITE)
        picks.forEachIndexed { i, idx ->
            bmp.getPixels(tile, 0, t, (idx % cols) * t, (idx / cols) * t, t, t)
            out.setPixels(tile, 0, t, (i % across) * t, (i / across) * t, t, t)
        }
        return out
    }

    /** Lowest JPEG quality in [min]..[max] that reaches [target]; second = whether it was reached. */
    fun searchQuality(bmp: Bitmap, gray: Boolean, min: Int, max: Int, target: Double): Pair<Int, Boolean> {
        val m = mosaic(bmp)
        val w = m.width; val h = m.height
        val px = IntArray(w * h).also { m.getPixels(it, 0, w, 0, 0, w, h) }
        val reference = luma(px, w, h)
        fun ok(q: Int): Boolean {
            val data = MozJpeg.encode(m, q, gray)
            val back = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return false
            val out = IntArray(w * h).also { back.getPixels(it, 0, w, 0, 0, w, h) }
            back.recycle()
            return passes(ssim(reference, luma(out, w, h), w, h), target)
        }
        var lo = min; var hi = max; var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (ok(mid)) { best = mid; hi = mid - 4 } else lo = mid + 4
        }
        if (m !== bmp) m.recycle()
        return if (best >= 0) best to true else max to false
    }

    /** True when there is (practically) no colour anywhere. */
    fun isNeutral(px: IntArray): Boolean {
        var i = 0
        var coloured = 0
        while (i < px.size) {
            val p = px[i]
            val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
            if (maxOf(r, g, b) - minOf(r, g, b) > 12) coloured++
            i++
        }
        return coloured <= px.size / 5000
    }

    /** Share of pixels identical to their left neighbour: high for screenshots and drawings, near zero for photos and scans. */
    fun flatness(px: IntArray, w: Int, h: Int): Float {
        var same = 0; var n = 0
        for (y in 0 until h step maxOf(1, h / 200)) for (x in 1 until w) { n++; if (px[y * w + x] == px[y * w + x - 1]) same++ }
        return if (n == 0) 0f else same.toFloat() / n
    }
}

/** Flate encodings for flat graphics: palette (exact, or reduced to 256 colours when it still looks the same) or PNG-predicted. */
object LosslessImage {

    fun deflate(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream(data.size / 4 + 64)
        val d = Deflater(9)
        try { DeflaterOutputStream(bos, d).use { it.write(data) } } finally { d.end() }
        return bos.toByteArray()
    }

    fun candidates(px: IntArray, w: Int, h: Int, neutral: Boolean, ssim: Double?): List<Encoded> {
        if (neutral) return listOf(gray(px, w, h))
        val out = ArrayList<Encoded>()
        val colours = HashMap<Int, Int>()
        for (p in px) {
            val k = p and 0xFFFFFF
            colours[k] = (colours[k] ?: 0) + 1
            if (colours.size > 40_000) break
        }
        if (colours.size <= 256) {
            val palette = colours.keys.toIntArray()
            val index = HashMap<Int, Int>().apply { palette.forEachIndexed { i, c -> put(c, i) } }
            out += indexed(IntArray(px.size) { index.getValue(px[it] and 0xFFFFFF) }, palette, w, h)
            return out
        }
        if (ssim != null && colours.size <= 40_000) {
            val (palette, index) = medianCut(colours)
            val idx = IntArray(px.size) { index.getValue(px[it] and 0xFFFFFF) }
            val mapped = IntArray(px.size) { palette[idx[it]] }
            if (ImageQuality.passes(px, mapped, w, h, maxOf(ssim + 0.02, 0.98))) out += indexed(idx, palette, w, h)
        }
        out += rgb(px, w, h)
        return out
    }

    private fun indexed(idx: IntArray, palette: IntArray, w: Int, h: Int): Encoded {
        val bits = when { palette.size <= 2 -> 1; palette.size <= 4 -> 2; palette.size <= 16 -> 4; else -> 8 }
        val stride = (w * bits + 7) / 8
        val data = ByteArray(stride * h)
        for (y in 0 until h) for (x in 0 until w) {
            val at = y * stride + x * bits / 8
            data[at] = (data[at].toInt() or (idx[y * w + x] shl (8 - bits - (x * bits) % 8))).toByte()
        }
        val lut = ByteArray(palette.size * 3).also { b -> palette.forEachIndexed { i, c -> b[3 * i] = (c shr 16).toByte(); b[3 * i + 1] = (c shr 8).toByte(); b[3 * i + 2] = c.toByte() } }
        return Encoded(deflate(data), w, h, 1, bits, COSName.FLATE_DECODE, null, lut)
    }

    fun gray(px: IntArray, w: Int, h: Int): Encoded = predicted(ByteArray(w * h) { (px[it] shr 8).toByte() }, w, h, 1)

    private fun rgb(px: IntArray, w: Int, h: Int): Encoded {
        val data = ByteArray(w * h * 3)
        for (i in px.indices) { data[3 * i] = (px[i] shr 16).toByte(); data[3 * i + 1] = (px[i] shr 8).toByte(); data[3 * i + 2] = px[i].toByte() }
        return predicted(data, w, h, 3)
    }

    /** Smaller of plain Flate and Flate with per-row PNG filters. */
    private fun predicted(data: ByteArray, w: Int, h: Int, comps: Int): Encoded {
        val stride = w * comps
        val filtered = ByteArray((stride + 1) * h)
        val rows = Array(5) { ByteArray(stride) }
        for (y in 0 until h) {
            var best = 0; var bestSum = Long.MAX_VALUE
            for (f in 0..4) {
                var sum = 0L
                for (x in 0 until stride) {
                    val cur = data[y * stride + x].toInt() and 255
                    val a = if (x >= comps) data[y * stride + x - comps].toInt() and 255 else 0
                    val b = if (y > 0) data[(y - 1) * stride + x].toInt() and 255 else 0
                    val c = if (x >= comps && y > 0) data[(y - 1) * stride + x - comps].toInt() and 255 else 0
                    val pred = when (f) {
                        0 -> 0
                        1 -> a
                        2 -> b
                        3 -> (a + b) / 2
                        else -> { val p = a + b - c; val pa = kotlin.math.abs(p - a); val pb = kotlin.math.abs(p - b); val pc = kotlin.math.abs(p - c); if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c }
                    }
                    val v = (cur - pred).toByte()
                    rows[f][x] = v
                    sum += kotlin.math.abs(v.toInt())
                }
                if (sum < bestSum) { bestSum = sum; best = f }
            }
            filtered[y * (stride + 1)] = best.toByte()
            rows[best].copyInto(filtered, y * (stride + 1) + 1)
        }
        val withFilter = deflate(filtered)
        val plain = deflate(data)
        return if (plain.size <= withFilter.size) Encoded(plain, w, h, comps, 8, COSName.FLATE_DECODE, null)
        else Encoded(withFilter, w, h, comps, 8, COSName.FLATE_DECODE, COSDictionary().apply {
            setInt(COSName.PREDICTOR, 15); setInt(COSName.COLORS, comps); setInt(COSName.BITS_PER_COMPONENT, 8); setInt(COSName.COLUMNS, w)
        })
    }

    /** Classic median cut to 256 colours; returns the palette and colour -> palette index. */
    private fun medianCut(colours: Map<Int, Int>): Pair<IntArray, Map<Int, Int>> {
        class Box(val items: List<Int>) {
            val shift: Int
            val range: Int
            init {
                var bestShift = 16; var bestRange = -1
                for (s in intArrayOf(16, 8, 0)) {
                    var lo = 255; var hi = 0
                    for (c in items) { val v = (c shr s) and 255; if (v < lo) lo = v; if (v > hi) hi = v }
                    if (hi - lo > bestRange) { bestRange = hi - lo; bestShift = s }
                }
                shift = bestShift; range = bestRange
            }
            val weight = items.sumOf { colours.getValue(it).toLong() }
        }
        val boxes = java.util.PriorityQueue<Box>(256) { a, b -> java.lang.Double.compare(b.range * Math.sqrt(b.weight.toDouble()), a.range * Math.sqrt(a.weight.toDouble())) }
        boxes += Box(colours.keys.toList())
        val done = ArrayList<Box>()
        while (boxes.isNotEmpty() && boxes.size + done.size < 256) {
            val box = boxes.poll()!!
            if (box.items.size < 2) { done += box; continue }
            val sorted = box.items.sortedBy { (it shr box.shift) and 255 }
            var acc = 0L; var cut = 0
            while (cut < sorted.size - 1 && acc < box.weight / 2) { acc += colours.getValue(sorted[cut]); cut++ }
            cut = cut.coerceIn(1, sorted.size - 1)
            boxes += Box(sorted.subList(0, cut)); boxes += Box(sorted.subList(cut, sorted.size))
        }
        done += boxes
        val palette = IntArray(done.size)
        val index = HashMap<Int, Int>(colours.size * 2)
        done.forEachIndexed { i, box ->
            var r = 0L; var g = 0L; var b = 0L; var top = box.items[0]
            for (c in box.items) { val n = colours.getValue(c); r += ((c shr 16) and 255).toLong() * n; g += ((c shr 8) and 255).toLong() * n; b += (c and 255).toLong() * n; index[c] = i; if (n > colours.getValue(top)) top = c }
            // A dominant colour (the page background, the ink) is kept exactly instead of averaged.
            palette[i] = if (colours.getValue(top) * 2 > box.weight) top
            else 0xFF000000.toInt() or ((r / box.weight).toInt() shl 16) or ((g / box.weight).toInt() shl 8) or (b / box.weight).toInt()
        }
        return palette to index
    }
}

/**
 * Reads a picture's samples into ARGB without its mask. PDFBox-Android swaps red and blue for some Flate pictures and
 * misreads palettes, so the common encodings are decoded here; anything else returns null and the picture is left alone.
 */
object ImageDecoder {

    /** [components] is 1 or 3 for a direct colour space; [palette] (ARGB) is set for indexed pictures. */
    class Space(val components: Int, val palette: IntArray? = null)

    fun decode(s: COSStream, space: Space, tw: Int, th: Int): Bitmap? {
        val w = s.getInt(COSName.WIDTH); val h = s.getInt(COSName.HEIGHT)
        val filters = filterNames(s)
        val decode = s.getDictionaryObject(COSName.DECODE) as? COSArray
        val bpc = s.getInt(COSName.BITS_PER_COMPONENT, 8)
        if (filters.lastOrNull() == "DCTDecode") {
            if (filters.size != 1 || space.palette != null) return null
            val raw = s.createRawInputStream().use { it.readBytes() }
            var sample = 1
            while (w / (sample * 2) >= tw && h / (sample * 2) >= th) sample *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888; inMutable = true }
            val b = BitmapFactory.decodeByteArray(raw, 0, raw.size, o) ?: return null
            if (decode != null && decode.size() >= 2 && number(decode, 0) > number(decode, 1)) invert(b)
            return b
        }
        if (filters.any { it == "JPXDecode" || it == "JBIG2Decode" || it == "CCITTFaxDecode" || it == "DCTDecode" }) return null
        if (bpc != 1 && bpc != 2 && bpc != 4 && bpc != 8 && bpc != 16) return null
        val comps = if (space.palette != null) 1 else space.components
        val stride = (w * comps * bpc + 7) / 8
        val max = (1 shl minOf(bpc, 8)) - 1
        // Decode array -> how each component's sample maps to 0..255 (or to a palette index).
        val maps = Array(comps) { c ->
            val lo = if (decode != null && decode.size() >= 2 * comps) number(decode, 2 * c) else 0f
            val hi = if (decode != null && decode.size() >= 2 * comps) number(decode, 2 * c + 1) else if (space.palette != null) max.toFloat() else 1f
            IntArray(max + 1) {
                val v = lo + it * (hi - lo) / max
                if (space.palette != null) v.toInt().coerceIn(0, space.palette.size - 1) else (v * 255f + 0.5f).toInt().coerceIn(0, 255)
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = ByteArray(stride)
        val px = IntArray(w)
        val values = IntArray(comps)
        s.createInputStream().use { input ->
            for (y in 0 until h) {
                var n = 0
                while (n < stride) { val r = input.read(row, n, stride - n); if (r < 0) break; n += r }
                if (n < stride) { if (y == 0) return null; row.fill(0, n) }
                for (x in 0 until w) {
                    for (c in 0 until comps) {
                        val i = x * comps + c
                        val v = when (bpc) {
                            8 -> row[i].toInt() and 255
                            16 -> row[2 * i].toInt() and 255
                            else -> (row[i * bpc / 8].toInt() shr (8 - bpc - (i * bpc) % 8)) and max
                        }
                        values[c] = maps[c][v]
                    }
                    px[x] = when {
                        space.palette != null -> space.palette[values[0]]
                        comps == 1 -> -0x1000000 or (values[0] * 0x010101)
                        else -> -0x1000000 or (values[0] shl 16) or (values[1] shl 8) or values[2]
                    }
                }
                out.setPixels(px, 0, w, 0, y, w, 1)
            }
        }
        return out
    }

    private fun filterNames(s: COSStream): List<String> = when (val f = s.filters) {
        is COSName -> listOf(f.name)
        is COSArray -> (0 until f.size()).mapNotNull { (f.getObject(it) as? COSName)?.name }
        else -> emptyList()
    }

    private fun number(a: COSArray, i: Int) = (a.getObject(i) as? COSNumber)?.floatValue() ?: 0f

    private fun invert(b: Bitmap) {
        val row = IntArray(b.width)
        for (y in 0 until b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            for (x in row.indices) row[x] = row[x] xor 0xFFFFFF
            b.setPixels(row, 0, b.width, 0, y, b.width, 1)
        }
    }
}
