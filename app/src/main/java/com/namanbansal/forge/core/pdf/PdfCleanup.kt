package com.namanbansal.forge.core.pdf

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import java.security.MessageDigest
import java.util.IdentityHashMap

/** Visits every dictionary, array and stream reachable from some roots, without recursion. */
object CosWalker {
    fun walk(roots: List<COSBase>, seen: IdentityHashMap<COSBase, Boolean> = IdentityHashMap(), skipKeys: Set<COSName> = emptySet(), visit: (COSBase) -> Unit) {
        val stack = ArrayDeque<COSBase>()
        fun push(b: COSBase?) {
            val d = if (b is COSObject) b.getObject() else b
            if ((d is COSDictionary || d is COSArray) && seen.put(d, true) == null) stack.addLast(d!!)
        }
        roots.forEach { push(it) }
        while (stack.isNotEmpty()) {
            val node = stack.removeFirst()
            visit(node)
            if (node is COSDictionary) for (k in node.keySet().toList()) { if (k !in skipKeys) push(node.getItem(k)) }
            else if (node is COSArray) for (i in 0 until node.size()) push(node.get(i))
        }
    }

    /** Points every reference to a key of [map] at its value. */
    fun replace(doc: PDDocument, map: IdentityHashMap<COSStream, COSStream>) {
        if (map.isEmpty()) return
        fun target(b: COSBase?): COSStream? = ((if (b is COSObject) b.getObject() else b) as? COSStream)?.let { map[it] }
        walk(listOf(doc.document.trailer)) { node ->
            if (node is COSDictionary) for (k in node.keySet().toList()) target(node.getItem(k))?.let { node.setItem(k, it) }
            else if (node is COSArray) for (i in 0 until node.size()) target(node.get(i))?.let { node.set(i, it) }
        }
    }
}

/** Lossless tidying: hidden application data, repeated streams and large inline pictures. */
object PdfCleanup {
    private val PIECE = COSName.getPDFName("PieceInfo")
    private val THUMB = COSName.getPDFName("Thumb")
    private val LAST_MODIFIED = COSName.getPDFName("LastModified")
    private val SPIDER = COSName.getPDFName("SpiderInfo")

    /** Removes PieceInfo (private editing data), page thumbnails and per-object XMP. Returns how many entries went. */
    fun removeHiddenData(doc: PDDocument): Int {
        var n = 0
        val catalog = doc.documentCatalog.cosObject
        CosWalker.walk(listOf(doc.document.trailer)) { node ->
            if (node !is COSDictionary) return@walk
            if (node.containsKey(PIECE)) { node.removeItem(PIECE); node.removeItem(LAST_MODIFIED); n++ }
            if (node.containsKey(THUMB)) { node.removeItem(THUMB); n++ }
            // The document's own metadata stays (that is the "remove metadata" choice); copies on pictures and pages go.
            if (node !== catalog && node.containsKey(COSName.METADATA)) { node.removeItem(COSName.METADATA); n++ }
        }
        if (catalog.containsKey(SPIDER)) { catalog.removeItem(SPIDER); n++ }
        return n
    }

    /** Stores identical streams (fonts, colour profiles, pictures, forms) once. Returns how many duplicates were dropped. */
    fun dedupeStreams(doc: PDDocument): Int {
        var total = 0
        repeat(2) { // a second round catches streams that only differed by pointing at different copies
            val streams = ArrayList<COSStream>()
            CosWalker.walk(listOf(doc.document.trailer)) { if (it is COSStream) streams += it }
            val byLength = streams.filter { it.length > 32 }.groupBy { it.length }.filterValues { it.size > 1 }
            val map = IdentityHashMap<COSStream, COSStream>()
            for (group in byLength.values) {
                val first = HashMap<String, COSStream>()
                for (s in group) {
                    val type = s.getCOSName(COSName.TYPE)
                    if (type == COSName.METADATA) continue
                    val key = signature(s)
                    val canonical = first.putIfAbsent(key, s)
                    if (canonical != null) map[s] = canonical
                }
            }
            if (map.isEmpty()) return total
            CosWalker.replace(doc, map)
            total += map.size
        }
        return total
    }

    private fun signature(s: COSStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        s.createRawInputStream().use { i -> val buf = ByteArray(32 * 1024); while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        val sb = StringBuilder()
        describe(s, sb, 0)
        md.update(sb.toString().toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun describe(b: COSBase?, sb: StringBuilder, depth: Int) {
        val v = if (b is COSObject) b.getObject() else b
        when {
            v is COSStream && depth > 0 -> sb.append('s').append(System.identityHashCode(v))
            v is COSDictionary -> {
                if (depth > 4) { sb.append('d').append(System.identityHashCode(v)); return }
                sb.append('{')
                for (k in v.keySet().sortedBy { it.name }) if (k != COSName.LENGTH) { sb.append(k.name).append('='); describe(v.getItem(k), sb, depth + 1); sb.append(';') }
                sb.append('}')
            }
            v is COSArray -> { sb.append('['); for (i in 0 until v.size()) { describe(v.get(i), sb, depth + 1); sb.append(' ') }; sb.append(']') }
            else -> sb.append(v.toString())
        }
    }

    // ---- Inline images -----------------------------------------------------------------------------------------

    private const val INLINE_MIN_BYTES = 8 * 1024

    private val KEYS = mapOf("W" to "Width", "H" to "Height", "BPC" to "BitsPerComponent", "CS" to "ColorSpace", "F" to "Filter", "DP" to "DecodeParms", "D" to "Decode", "IM" to "ImageMask", "I" to "Interpolate")
    private val VALUES = mapOf("G" to "DeviceGray", "RGB" to "DeviceRGB", "CMYK" to "DeviceCMYK", "I" to "Indexed", "Fl" to "FlateDecode", "DCT" to "DCTDecode", "AHx" to "ASCIIHexDecode", "A85" to "ASCII85Decode", "LZW" to "LZWDecode", "RL" to "RunLengthDecode", "CCF" to "CCITTFaxDecode")

    private fun expand(v: COSBase): COSBase = when (v) {
        is COSName -> VALUES[v.name]?.let { COSName.getPDFName(it) } ?: v
        is COSArray -> COSArray().also { a -> for (i in 0 until v.size()) a.add(expand(v.get(i))) }
        else -> v
    }

    /** Turns big inline pictures in page content into ordinary pictures, so they can be compressed and shared. */
    fun extractInlineImages(doc: PDDocument): Int {
        var n = 0
        for (page in doc.pages) {
            n += runCatching {
                val parser = PDFStreamParser(page)
                parser.parse()
                val tokens = parser.tokens
                var found = 0
                val resources = page.resources ?: PDResources().also { page.resources = it }
                var at = 0
                while (at < tokens.size) {
                    val i = at++
                    val op = tokens[i] as? Operator ?: continue
                    if (op.name != "BI") continue
                    val data = op.imageData ?: continue
                    val params = op.imageParameters ?: continue
                    if (data.size < INLINE_MIN_BYTES) continue
                    val image = doc.document.createCOSStream()
                    for (k in params.keySet()) {
                        val key = KEYS[k.name]?.let { COSName.getPDFName(it) } ?: k
                        image.setItem(key, expand(params.getItem(k)))
                    }
                    if (image.getBoolean(COSName.IMAGE_MASK, false)) continue
                    val cs = image.getDictionaryObject(COSName.COLORSPACE)
                    if (cs is COSName && !cs.name.startsWith("Device")) {
                        val named = (resources.cosObject.getDictionaryObject(COSName.COLORSPACE) as? COSDictionary)?.getItem(cs) ?: continue
                        image.setItem(COSName.COLORSPACE, named)
                    }
                    image.setItem(COSName.TYPE, COSName.XOBJECT)
                    image.setItem(COSName.SUBTYPE, COSName.IMAGE)
                    image.createRawOutputStream().use { it.write(data) }
                    val name = resources.add(com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject(PDStream(image), resources))
                    tokens[i] = name
                    tokens.add(i + 1, Operator.getOperator("Do"))
                    found++
                }
                if (found > 0) {
                    val stream = PDStream(doc)
                    stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
                    page.setContents(stream)
                }
                found
            }.getOrDefault(0)
        }
        return n
    }
}
