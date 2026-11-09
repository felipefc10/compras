package pt.felipe.compras.logic

import java.util.zip.Inflater

/**
 * Reads the printed rows of a text PDF (Continente "talão digital", Intermarché "fatura digital", …) without a
 * PDF library: inflates the page content streams, collects the text drawn with Tj/TJ at each Td/Tm position, and
 * joins pieces on the same line left to right. Text written as glyph numbers (<0012001F…>) is decoded with each
 * font's ToUnicode map, found through the page's font list (also inside compressed object streams).
 * Images and font files are skipped.
 */
object PdfText {
    private data class Piece(val x: Double, val y: Double, val text: String, val size: Double)

    /** A font's code → text map, and how many bytes one code takes (1 for simple fonts, 2 for Identity-H). */
    private class CMap(val bytes: Int, val map: Map<Int, String>)

    private data class Stream(val num: Int?, val dict: String, val data: ByteArray?)

    fun rows(pdf: ByteArray): List<String> {
        val s = String(pdf, Charsets.ISO_8859_1)
        val streams = streams(pdf, s)
        val objects = objects(s, streams)
        val cmaps = fontMaps(objects, streams)
        val pieces = mutableListOf<Piece>()
        for (st in streams) {
            val data = st.data ?: continue
            if ("/Image" in st.dict || "/Length1" in st.dict || "/Subtype" in st.dict || "/ObjStm" in st.dict || "/XRef" in st.dict) continue
            val text = String(data, Charsets.ISO_8859_1)
            if ("begincmap" in text || !text.contains("BT")) continue
            pieces += textPieces(text, cmaps)
        }
        return toRows(pieces)
    }

    /** Text rows straight from a page's content operators (also used by tests). */
    fun rowsFromContent(content: String): List<String> = toRows(textPieces(content, emptyMap()))

    /* ---------- file structure ---------- */

    private val OBJ_HEAD = Regex("""(\d+)\s+\d+\s+obj\b""")

    private fun streams(pdf: ByteArray, s: String): List<Stream> {
        val out = mutableListOf<Stream>()
        var i = 0
        while (true) {
            val k = s.indexOf("stream", i)
            if (k < 0) break
            if (k >= 3 && s.startsWith("end", k - 3)) { i = k + 6; continue }
            val dictStart = s.lastIndexOf("<<", k).coerceAtLeast(0)
            val dict = s.substring(dictStart, k)
            val num = OBJ_HEAD.findAll(s.substring(maxOf(0, dictStart - 40), dictStart + 1)).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
            var start = k + 6
            if (start < s.length && s[start] == '\r') start++
            if (start < s.length && s[start] == '\n') start++
            val end = s.indexOf("endstream", start)
            if (end < 0) break
            val raw = pdf.copyOfRange(start, end)
            val data = if ("FlateDecode" in dict) inflate(raw) else if ("/Filter" in dict) null else raw
            out += Stream(num, dict, data)
            i = end + 9
        }
        return out
    }

    /** Object number → its text (the dictionary part), from the file itself and from compressed object streams. */
    private fun objects(s: String, streams: List<Stream>): Map<Int, String> {
        val out = HashMap<Int, String>()
        for (m in Regex("""(\d+)\s+\d+\s+obj\b([\s\S]*?)(?:endobj|stream)""").findAll(s)) out[m.groupValues[1].toInt()] = m.groupValues[2]
        for (st in streams) {
            if ("/ObjStm" !in st.dict) continue
            val data = String(st.data ?: continue, Charsets.ISO_8859_1)
            val first = Regex("""/First\s+(\d+)""").find(st.dict)?.groupValues?.get(1)?.toInt() ?: continue
            val nums = data.substring(0, first.coerceAtMost(data.length)).trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }.chunked(2).filter { it.size == 2 }
            nums.forEachIndexed { idx, (num, off) ->
                val a = first + off
                val b = if (idx + 1 < nums.size) first + nums[idx + 1][1] else data.length
                if (a in 0..data.length && b in a..data.length) out[num] = data.substring(a, b)
            }
        }
        return out
    }

    private val FONT_LIST = Regex("""/Font\s*<<([^>]*)>>""")
    private val FONT_REF = Regex("""/([A-Za-z0-9_.+-]+)\s+(\d+)\s+\d+\s+R""")

    /** Font resource name ("F1") → its ToUnicode map. */
    private fun fontMaps(objects: Map<Int, String>, streams: List<Stream>): Map<String, CMap> {
        val byNum = streams.filter { it.num != null && it.data != null }.associateBy { it.num!! }
        val out = HashMap<String, CMap>()
        val lists = objects.values.flatMap { FONT_LIST.findAll(it).map { m -> m.groupValues[1] } } +
            // A /Font entry pointing at a separate dictionary object: /Font 12 0 R
            objects.values.flatMap { Regex("""/Font\s+(\d+)\s+\d+\s+R""").findAll(it).mapNotNull { m -> objects[m.groupValues[1].toInt()] } }
        for (list in lists) for (m in FONT_REF.findAll(list)) {
            val name = m.groupValues[1]
            if (name in out) continue
            val font = objects[m.groupValues[2].toInt()] ?: continue
            val ref = Regex("""/ToUnicode\s+(\d+)\s+\d+\s+R""").find(font)?.groupValues?.get(1)?.toInt() ?: continue
            val data = byNum[ref]?.data ?: continue
            parseCMap(String(data, Charsets.ISO_8859_1))?.let { out[name] = it }
        }
        return out
    }

    private fun hex(s: String): String = s.filter { it.isLetterOrDigit() }

    private fun utf16(h: String): String {
        val x = hex(h)
        val sb = StringBuilder()
        var i = 0
        while (i + 4 <= x.length) { sb.append(x.substring(i, i + 4).toInt(16).toChar()); i += 4 }
        if (sb.isEmpty() && x.length == 2) sb.append(x.toInt(16).toChar())
        return sb.toString()
    }

    private fun parseCMap(c: String): CMap? {
        val map = HashMap<Int, String>()
        var bytes = 1
        Regex("""begincodespacerange\s*<([0-9A-Fa-f]+)>""").find(c)?.let { bytes = maxOf(1, it.groupValues[1].length / 2) }
        for (block in Regex("""beginbfchar([\s\S]*?)endbfchar""").findAll(c))
            for (m in Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]*)>""").findAll(block.groupValues[1]))
                map[m.groupValues[1].toInt(16)] = utf16(m.groupValues[2])
        for (block in Regex("""beginbfrange([\s\S]*?)endbfrange""").findAll(c)) {
            for (m in Regex("""<([0-9A-Fa-f]+)>\s*<([0-9A-Fa-f]+)>\s*(<[0-9A-Fa-f]+>|\[[^\]]*])""").findAll(block.groupValues[1])) {
                val lo = m.groupValues[1].toInt(16)
                val hi = m.groupValues[2].toInt(16)
                if (hi - lo > 5000) continue
                val dst = m.groupValues[3]
                if (dst.startsWith("[")) {
                    Regex("""<([0-9A-Fa-f]+)>""").findAll(dst).forEachIndexed { i, d -> map[lo + i] = utf16(d.groupValues[1]) }
                } else {
                    val base = hex(dst)
                    val start = base.toLong(16)
                    for (code in lo..hi) {
                        val v = start + (code - lo)
                        map[code] = utf16(v.toString(16).padStart(base.length, '0'))
                    }
                }
            }
        }
        return if (map.isEmpty()) null else CMap(bytes, map)
    }

    private fun inflate(b: ByteArray): ByteArray? = runCatching {
        val inf = Inflater()
        inf.setInput(b)
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0) { if (inf.needsInput() || inf.needsDictionary()) break }
            out.write(buf, 0, n)
        }
        inf.end()
        out.toByteArray()
    }.getOrNull()

    /* ---------- page text ---------- */

    private val BLOCK = Regex("""\bBT\b([\s\S]*?)\bET\b""")
    private val TD = Regex("""(-?[\d.]+)\s+(-?[\d.]+)\s+T[dD]""")
    private val TM = Regex("""(-?[\d.]+)\s+-?[\d.]+\s+-?[\d.]+\s+(-?[\d.]+)\s+(-?[\d.]+)\s+(-?[\d.]+)\s+Tm""")
    private val TF = Regex("""/([A-Za-z0-9_.+-]+)\s+(-?[\d.]+)\s+Tf""")
    private val SHOW = Regex("""\(((?:\\.|[^\\)])*)\)\s*Tj|<([0-9A-Fa-f\s]*)>\s*Tj|\[((?:\\.|[^\]])*)]\s*TJ""")
    private val STR = Regex("""\(((?:\\.|[^\\)])*)\)|<([0-9A-Fa-f\s]*)>""")

    private fun decode(literal: String?, hexStr: String?, cmap: CMap?): String {
        if (hexStr != null) {
            val h = hex(hexStr)
            val bytes = (cmap?.bytes ?: if (h.length % 4 == 0 && h.length >= 4 && h.startsWith("00")) 2 else 1) * 2
            val sb = StringBuilder()
            var i = 0
            while (i + bytes <= h.length) {
                val code = h.substring(i, i + bytes).toInt(16)
                sb.append(cmap?.map?.get(code) ?: if (code in 32..255) code.toChar().toString() else "")
                i += bytes
            }
            return sb.toString()
        }
        val s = unescape(literal ?: "")
        if (cmap == null || cmap.bytes != 1) return s
        return s.map { ch -> cmap.map[ch.code] ?: ch.toString() }.joinToString("")
    }

    /** Graphics state ops that move text on the page: q/Q (save/restore) and cm, plus the text blocks themselves. */
    private val OPS = Regex("""(?<![\w.])([qQ])(?![\w.])|((?:-?[\d.]+\s+){5}-?[\d.]+)\s+cm\b|\bBT\b([\s\S]*?)\bET\b""")

    private fun textPieces(content: String, cmaps: Map<String, CMap>): List<Piece> {
        // Vertical part of the page transform (y on the page = d * y + f), so flipped pages read top to bottom.
        var d = 1.0; var f = 0.0
        val stack = ArrayDeque<Pair<Double, Double>>()
        var font: String? = null
        var size = 10.0
        val out = mutableListOf<Piece>()
        for (m in OPS.findAll(content)) {
            when {
                m.groupValues[1] == "q" -> { stack.addLast(d to f); continue }
                m.groupValues[1] == "Q" -> { stack.removeLastOrNull()?.let { (a, b) -> d = a; f = b }; continue }
                m.groupValues[2].isNotEmpty() -> {
                    val n = m.groupValues[2].trim().split(Regex("\\s+")).map { it.toDoubleOrNull() ?: 0.0 }
                    // New transform [n] applied before the current one: y' = d*(n3*y + n5) + f
                    f += d * n[5]; d *= n[3]
                    continue
                }
            }
            val b = m.groupValues[3]
            TF.find(b)?.let { font = it.groupValues[1]; size = it.groupValues[2].toDoubleOrNull()?.let(Math::abs) ?: size }
            val cmap = font?.let { cmaps[it] }
            var x = 0.0; var y = 0.0; var scale = 1.0
            TM.find(b)?.let { t -> scale = t.groupValues[1].toDoubleOrNull()?.let(Math::abs)?.takeIf { it > 0 } ?: 1.0; x = t.groupValues[3].toDouble(); y = t.groupValues[4].toDouble() }
                ?: TD.find(b)?.let { t -> x = t.groupValues[1].toDouble(); y = t.groupValues[2].toDouble() }
            val text = SHOW.findAll(b).joinToString("") { t ->
                when {
                    t.value.endsWith("TJ") -> STR.findAll(t.groupValues[3]).joinToString("") { decode(it.groups[1]?.value, it.groups[2]?.value, cmap) }
                    t.groups[2] != null -> decode(null, t.groupValues[2], cmap)
                    else -> decode(t.groupValues[1], null, cmap)
                }
            }
            if (text.isNotBlank()) out += Piece(x, d * y + f, text, size * scale)
        }
        return out
    }

    /** PDF string escapes: \ddd octal, \n \r \t \( \) \\. Byte 0x80 is the euro sign in these receipts. */
    fun unescape(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c != '\\' || i == s.length - 1) { sb.append(c); i++; continue }
            val n = s[i + 1]
            when {
                n in '0'..'7' -> {
                    var j = i + 1
                    var v = 0
                    while (j < s.length && j < i + 4 && s[j] in '0'..'7') { v = v * 8 + (s[j] - '0'); j++ }
                    sb.append(if (v == 0x80) '€' else v.toChar())
                    i = j
                }
                n == 'n' -> { sb.append('\n'); i += 2 }
                n == 'r' -> { sb.append('\r'); i += 2 }
                n == 't' -> { sb.append('\t'); i += 2 }
                else -> { sb.append(n); i += 2 }
            }
        }
        return sb.toString()
    }

    /**
     * Pieces within a fraction of the text height are one printed row; rows top to bottom, pieces left to right.
     * Words drawn one by one are joined with a space; a wider gap (another column) with two.
     */
    private fun toRows(pieces: List<Piece>): List<String> {
        val rows = mutableListOf<MutableList<Piece>>()
        for (p in pieces.sortedByDescending { it.y }) {
            val r = rows.lastOrNull()
            val tol = maxOf(2.0, minOf(r?.first()?.size ?: p.size, p.size) * 0.3)
            if (r != null && kotlin.math.abs(r.first().y - p.y) < tol) r += p else rows += mutableListOf(p)
        }
        return rows.map { r ->
            val sorted = r.sortedBy { it.x }
            val sb = StringBuilder(sorted.first().text.trim())
            for (i in 1 until sorted.size) {
                val prev = sorted[i - 1]
                val end = prev.x + prev.text.length * prev.size * 0.6 // rough width: no font metrics
                val gap = sorted[i].x - end
                sb.append(if (gap < prev.size * 1.2) " " else "  ").append(sorted[i].text.trim())
            }
            sb.toString().trim()
        }.filter { it.isNotEmpty() }
    }
}
